package cn.minerealms.phyworks;

import cn.minerealms.phyworks.api.*;
import cn.minerealms.phyworks.backend.physx.PhysXBackend;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class PhysXContactTest {
    private static final PhysXBackend BACKEND = new PhysXBackend();

    @Test void fallingBodyReportsNativeImpactAndSleepingSupportDoesNotInventWork() {
        Vector3 origin = new Vector3(29_000_000, 100, -29_000_000);
        WorldSettings d = WorldSettings.defaults();
        try (PhysicsWorld world = BACKEND.createWorld(new WorldSettings(origin,d.gravity(),d.fixedStepSeconds(),d.maxSubsteps(),d.maxBodies(),d.maxShapes()))) {
            world.contactReporting(true);
            BodyHandle floor = world.addBody(BodyDefinition.box(BodyType.STATIC,origin.add(new Vector3(0,-.5,0)),new Vector3(10,.5,10),1));
            BodyHandle box = world.addBody(BodyDefinition.box(BodyType.DYNAMIC,origin.add(new Vector3(0,4,0)),new Vector3(.5,.5,.5),2));
            double strongestClosing = 0, normalImpulse = 0;int impacts = 0;
            for (int i=0;i<300;i++) {
                world.advance(.05);
                ContactBatch batch = world.drainContacts();
                assertFalse(batch.truncated());
                for (PhysicsContact contact : batch.contacts()) {
                    assertEquals(new HashSet<>(List.of(box,floor)),new HashSet<>(List.of(contact.bodyA(),contact.bodyB())));
                    assertEquals("body",contact.partA());assertEquals("body",contact.partB());
                    assertEquals(origin.x(),contact.position().x(),.51);assertEquals(origin.z(),contact.position().z(),.51);
                    assertEquals(origin.y(),contact.position().y(),.1);
                    Vector3 onBox = contact.normal().scale(contact.bodyA().equals(box)?1:-1);
                    assertTrue(onBox.y()>.99,"Normal must point from body B toward body A");
                    assertEquals(1,contact.normal().length(),1e-4);
                    assertTrue(dot(contact.impulse(),contact.normal())>=-1e-5,"Native impulse must act along the A normal");
                    assertTrue(contact.closingSpeedAvailable());
                    if (contact.closingSpeedMps()>5) {
                        impacts++;strongestClosing=Math.max(strongestClosing,contact.closingSpeedMps());
                        normalImpulse+=dot(contact.impulse(),contact.normal());
                    }
                    assertTrue(contact.step()>0 && contact.step()<=world.stats().steps());
                }
                assertTrue(world.drainContacts().contacts().isEmpty(),"Each batch is consumed once");
            }
            assertTrue(impacts>0,"A falling body must deliver actual native impact contacts");
            assertTrue(strongestClosing>7 && strongestClosing<9);
            assertTrue(normalImpulse>10,"A 2 kg falling box must report substantial stopping impulse");
            assertTrue(world.state(box).sleeping());
            for (int i=0;i<20;i++) {
                world.advance(.05);
                assertTrue(world.drainContacts().contacts().isEmpty(),"Sleeping bodies must not generate fresh impact reports");
            }
            assertEquals(0,world.stats().nativeErrors());
        }
    }

    @Test void rotatingOffsetColliderUsesItsNativeCenterOfMassForClosingSpeed() {
        try (PhysicsWorld world = BACKEND.createWorld(noGravity())) {
            world.contactReporting(true);
            world.addBody(BodyDefinition.box(BodyType.STATIC,new Vector3(0,-.5,0),new Vector3(10,.5,10),1));
            BodyHandle rod = world.addBody(new BodyDefinition(BodyType.DYNAMIC,new Vector3(0,.3,0),Rotation.IDENTITY,
                    List.of(new BoxCollider("offset_rod",new Vector3(1,0,0),new Vector3(1,.2,.3))),SurfaceMaterial.DEFAULT,2));
            world.velocity(rod,Vector3.ZERO,new Vector3(0,0,4),false);
            boolean rotatingContact = false;
            for (int i=0;i<20 && !rotatingContact;i++) {
                BodyState before = world.state(rod);
                world.advance(1.0/60);
                for (PhysicsContact contact : world.drainContacts().contacts()) {
                    if (contact.closingSpeedMps()<1) continue;
                    double angle = 2*Math.atan2(before.rotation().z(),before.rotation().w());
                    Vector3 centerOfMass = before.position().add(new Vector3(Math.cos(angle),Math.sin(angle),0));
                    Vector3 radius = contact.position().subtract(centerOfMass);
                    Vector3 pointVelocity = before.velocity().add(cross(before.angularVelocity(),radius));
                    Vector3 normalOnRod = contact.normal().scale(contact.bodyA().equals(rod)?1:-1);
                    assertEquals(-dot(pointVelocity,normalOnRod),contact.closingSpeedMps(),1e-5);
                    assertTrue(Math.abs(dot(before.velocity(),normalOnRod))<.01,"Rotation must supply this impact's closing motion");
                    assertTrue(contact.closingSpeedAvailable());
                    rotatingContact=true;
                }
            }
            assertTrue(rotatingContact,"A rotating rod must produce a contact with angular closing speed");
            assertEquals(0,world.stats().nativeErrors());
        }
    }

    @Test void kinematicTargetsReportNativeImpulseWithoutInventingAnImpactSpeed() {
        try (PhysicsWorld world = BACKEND.createWorld(noGravity())) {
            world.contactReporting(true);
            BodyHandle platform = world.addBody(BodyDefinition.box(BodyType.KINEMATIC,new Vector3(0,-.5,0),new Vector3(5,.5,5),1));
            BodyHandle box = world.addBody(BodyDefinition.box(BodyType.DYNAMIC,new Vector3(0,.6,0),new Vector3(.5,.5,.5),1));
            world.kinematicTarget(platform,Vector3.ZERO,Rotation.IDENTITY);
            world.advance(.05);
            ContactBatch batch = world.drainContacts();
            assertFalse(batch.contacts().isEmpty(),"A moving kinematic platform must produce real native contact");
            double impulse = 0;
            for (PhysicsContact contact : batch.contacts()) {
                assertFalse(contact.closingSpeedAvailable());assertEquals(0,contact.closingSpeedMps());
                impulse+=contact.impulse().length();
            }
            assertTrue(impulse>0);assertTrue(world.state(box).velocity().y()>0);
            assertEquals(0,world.stats().nativeErrors());
        }
    }

    @Test void twoMovingBodiesReportRelativeApproachAndRemovedBodiesAreNotDelivered() {
        try (PhysicsWorld world = BACKEND.createWorld(noGravity())) {
            world.contactReporting(true);
            BodyHandle left = world.addBody(BodyDefinition.box(BodyType.DYNAMIC,new Vector3(-1,0,0),new Vector3(.5,.5,.5),1));
            BodyHandle right = world.addBody(BodyDefinition.box(BodyType.DYNAMIC,new Vector3(1,0,0),new Vector3(.5,.5,.5),1));
            world.velocity(left,new Vector3(4,0,0),Vector3.ZERO,false);
            world.velocity(right,new Vector3(-4,0,0),Vector3.ZERO,false);
            ContactBatch batch = ContactBatch.EMPTY;
            for (int i=0;i<15 && batch.contacts().isEmpty();i++) {
                world.advance(1.0/60);batch=world.drainContacts();
            }
            assertFalse(batch.contacts().isEmpty());
            for (PhysicsContact contact : batch.contacts()) assertEquals(8,contact.closingSpeedMps(),.1);
            world.velocity(left,new Vector3(4,0,0),Vector3.ZERO,false);
            world.velocity(right,new Vector3(-4,0,0),Vector3.ZERO,false);
            world.advance(1.0/60);
            world.removeBody(right);
            assertTrue(world.drainContacts().contacts().isEmpty(),"Removed body handles must not escape in a delayed batch");
            assertEquals(0,world.stats().nativeErrors());
        }
    }

    @Test void simultaneousContactsStayBoundedAndOverflowDoesNotCarryIntoNextAdvance() {
        try (PhysicsWorld world = BACKEND.createWorld(noGravity())) {
            world.contactReporting(true);
            world.addBody(BodyDefinition.box(BodyType.STATIC,new Vector3(9,-.5,9),new Vector3(12,.5,12),1));
            for (int z=0;z<10;z++) for (int x=0;x<10;x++) {
                BodyHandle box = world.addBody(BodyDefinition.box(BodyType.DYNAMIC,new Vector3(x*2,.55,z*2),new Vector3(.5,.5,.5),1));
                world.velocity(box,new Vector3(0,-10,0),Vector3.ZERO,false);
            }
            world.advance(.05);
            ContactBatch batch = world.drainContacts();
            assertTrue(batch.truncated());assertEquals(ContactBatch.MAX_POINTS,batch.contacts().size());
            assertThrows(UnsupportedOperationException.class,()->batch.contacts().clear());
            assertEquals(ContactBatch.EMPTY,world.drainContacts());
            world.advance(0);
            assertEquals(ContactBatch.EMPTY,world.drainContacts());
            assertEquals(0,world.stats().nativeErrors());
        }
    }

    @Test void defaultDisabledReportingCanToggleExistingNativePairsWithoutChangingQueriesOrContacts() {
        try (PhysicsWorld world = BACKEND.createWorld(WorldSettings.defaults())) {
            BodyHandle floor = world.addBody(BodyDefinition.box(BodyType.STATIC,new Vector3(0,-.5,0),new Vector3(10,.5,10),1));
            BodyHandle box = world.addBody(BodyDefinition.box(BodyType.DYNAMIC,new Vector3(0,2,0),new Vector3(.5,.5,.5),1));
            world.queryLayer(box,2);
            for (int i=0;i<100;i++) {
                world.advance(.05);assertEquals(ContactBatch.EMPTY,world.drainContacts());
            }
            assertEquals(.5,world.state(box).position().y(),.03);
            assertTrue(world.state(box).sleeping(),"Disabling reports must preserve physical contacts and sleeping");
            world.contactReporting(true);
            world.velocity(box,new Vector3(0,-1,0),Vector3.ZERO,false);
            world.advance(.05);
            assertFalse(world.drainContacts().contacts().isEmpty(),"Enabling must refilter an already touching native pair");
            world.advance(.05);
            world.contactReporting(false);
            assertEquals(ContactBatch.EMPTY,world.drainContacts(),"Disabling must discard pending reports");
            BodyHandle addedDisabled = world.addBody(BodyDefinition.box(BodyType.DYNAMIC,new Vector3(2,.55,0),new Vector3(.5,.5,.5),1));
            world.velocity(addedDisabled,new Vector3(0,-10,0),Vector3.ZERO,false);
            world.advance(.05);assertEquals(ContactBatch.EMPTY,world.drainContacts());
            world.contactReporting(true);
            world.velocity(box,new Vector3(0,-1,0),Vector3.ZERO,false);
            world.velocity(addedDisabled,new Vector3(0,-1,0),Vector3.ZERO,false);
            world.advance(.05);
            ContactBatch reenabled = world.drainContacts();
            assertTrue(reenabled.contacts().stream().anyMatch(contact->contact.bodyA().equals(box)||contact.bodyB().equals(box)));
            assertTrue(reenabled.contacts().stream().anyMatch(contact->contact.bodyA().equals(addedDisabled)||contact.bodyB().equals(addedDisabled)));
            BodyHandle addedEnabled = world.addBody(BodyDefinition.box(BodyType.DYNAMIC,new Vector3(-2,.55,0),new Vector3(.5,.5,.5),1));
            world.velocity(addedEnabled,new Vector3(0,-10,0),Vector3.ZERO,false);
            world.advance(.05);
            assertTrue(world.drainContacts().contacts().stream().anyMatch(contact->contact.bodyA().equals(addedEnabled)||contact.bodyB().equals(addedEnabled)),
                    "New shapes must inherit enabled reporting");
            assertEquals(box,world.raycast(new Vector3(0,3,0),new Vector3(0,-2,0),2).orElseThrow().body());
            assertEquals(floor,world.raycast(new Vector3(0,3,0),new Vector3(0,-2,0),1).orElseThrow().body());
            assertEquals(0,world.stats().nativeErrors());
        }
    }

    private static WorldSettings noGravity() {
        WorldSettings d=WorldSettings.defaults();
        return new WorldSettings(d.origin(),Vector3.ZERO,d.fixedStepSeconds(),d.maxSubsteps(),d.maxBodies(),d.maxShapes());
    }
    private static double dot(Vector3 a,Vector3 b) { return a.x()*b.x()+a.y()*b.y()+a.z()*b.z(); }
    private static Vector3 cross(Vector3 a,Vector3 b) { return new Vector3(a.y()*b.z()-a.z()*b.y(),a.z()*b.x()-a.x()*b.z(),a.x()*b.y()-a.y()*b.x()); }
}
