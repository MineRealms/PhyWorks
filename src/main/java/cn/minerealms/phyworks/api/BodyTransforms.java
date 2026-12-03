package cn.minerealms.phyworks.api;

/** Converts immutable mesh coordinates to a moving body's frame without involving the renderer. */
public final class BodyTransforms {
    public static Vector3 rotate(Rotation r,Vector3 v){
        Vector3 q=new Vector3(r.x(),r.y(),r.z());
        Vector3 t=cross(q,v).scale(2);
        return v.add(t.scale(r.w())).add(cross(q,t));
    }
    public static Vector3 inverseRotate(Rotation r,Vector3 v){return rotate(new Rotation(-r.x(),-r.y(),-r.z(),r.w()),v);}
    public static Vector3 worldPoint(BodyState pose,Vector3 localCenter,Vector3 localPoint){return pose.position().add(rotate(pose.rotation(),localPoint.subtract(localCenter)));}
    public static Vector3 localPoint(BodyState pose,Vector3 localCenter,Vector3 worldPoint){return localCenter.add(inverseRotate(pose.rotation(),worldPoint.subtract(pose.position())));}
    /** A new component inherits linear and angular motion at its own center of mass. */
    public static BodyState child(BodyState parent,Vector3 oldCenter,Vector3 newCenter){
        Vector3 point=worldPoint(parent,oldCenter,newCenter);
        Vector3 v=parent.velocity().add(cross(parent.angularVelocity(),point.subtract(parent.position())));
        return new BodyState(point,parent.rotation(),v,parent.sleeping(),parent.angularVelocity());
    }
    public static Vector3 cross(Vector3 a,Vector3 b){return new Vector3(a.y()*b.z()-a.z()*b.y(),a.z()*b.x()-a.x()*b.z(),a.x()*b.y()-a.y()*b.x());}
    private BodyTransforms(){}
}
