package cn.minerealms.phyworks.minecraft;

import cn.minerealms.phyworks.api.*;
import cn.minerealms.phyworks.PhyWorks;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import java.util.*;

/** Bounded, shared 4m terrain cells. Polling refreshes block edits and unloaded chunks without loading terrain. */
public final class FragmentTerrain {
    private record Cell(int x,int y,int z){}
    private record Cached(List<BoxCollider> boxes,BodyHandle body){}
    private static final class State {final Map<Cell,Cached> cells=new LinkedHashMap<>();int cursor;}
    private static final Map<ServerLevel,State> LEVELS=new IdentityHashMap<>();
    public static void update(ServerLevel level,PhysicsWorld world,Collection<Vector3> centers){
        State state=LEVELS.computeIfAbsent(level,k->new State());Set<Cell> wanted=new LinkedHashSet<>();
        for(var center:centers){if(wanted.size()>254)break;int x=(int)Math.floor(center.x()/4),y=(int)Math.floor(center.y()/4),z=(int)Math.floor(center.z()/4);
            wanted.add(new Cell(x,y-1,z));wanted.add(new Cell(x,y,z));
            for(int dy=-1;dy<=1;dy++)for(int dz=-1;dz<=1;dz++)for(int dx=-1;dx<=1;dx++){
                if(wanted.size()>=256)break;wanted.add(new Cell(x+dx,y+dy,z+dz));
            }}
        var old=state.cells.entrySet().iterator();while(old.hasNext()){var entry=old.next();if(!wanted.contains(entry.getKey())){
            if(entry.getValue().body()!=null)world.removeBody(entry.getValue().body());old.remove();}}
        List<Cell> order=new ArrayList<>(wanted);if(order.isEmpty())return;
        // New cells take priority; existing cells rotate so sleeping fragments still observe terrain edits.
        List<Cell> missing=order.stream().filter(c->!state.cells.containsKey(c)).toList();int budget=ServerPhysics.performance().terrainCellsPerTick();
        for(Cell cell:missing){if(budget--<=0)break;refresh(level,world,state,cell);}
        while(budget-->0){refresh(level,world,state,order.get(Math.floorMod(state.cursor++,order.size())));}
    }
    private static void refresh(ServerLevel level,PhysicsWorld world,State state,Cell cell){
        BlockPos origin=new BlockPos(cell.x()*4,cell.y()*4,cell.z()*4);List<BoxCollider> boxes=new ArrayList<>();
        positions: for(BlockPos pos:BlockPos.betweenClosed(origin,origin.offset(3,3,3))){
            if(!level.hasChunkAt(pos))continue;
            if(net.minecraftforge.fml.ModList.get().isLoaded("assimploader")&&cn.minerealms.phyworks.compat.assimploader.AssimpCollisionBridge.attached(level,pos))continue;
            for(var box:level.getBlockState(pos).getCollisionShape(level,pos).toAabbs()){
                if(box.getXsize()<1e-5||box.getYsize()<1e-5||box.getZsize()<1e-5)continue;
                if(boxes.size()>=512){PhyWorks.LOGGER.warn("Fragment terrain cell shape budget reached at {}",origin);break positions;}
                boxes.add(new BoxCollider("terrain:"+pos.asLong()+":"+boxes.size(),
                        new Vector3(pos.getX()-origin.getX()+(box.minX+box.maxX)*.5,pos.getY()-origin.getY()+(box.minY+box.maxY)*.5,pos.getZ()-origin.getZ()+(box.minZ+box.maxZ)*.5),
                        new Vector3(box.getXsize()*.5,box.getYsize()*.5,box.getZsize()*.5)));
            }
        }
        Cached previous=state.cells.get(cell);if(previous!=null&&previous.boxes().equals(boxes))return;
        BodyHandle next=boxes.isEmpty()?null:world.addBody(new BodyDefinition(BodyType.STATIC,new Vector3(origin.getX(),origin.getY(),origin.getZ()),Rotation.IDENTITY,boxes,SurfaceMaterial.DEFAULT,1));
        if(previous!=null&&previous.body()!=null)world.removeBody(previous.body());
        state.cells.put(cell,new Cached(List.copyOf(boxes),next));
    }
    public static void unload(ServerLevel level,PhysicsWorld world){var state=LEVELS.remove(level);if(state!=null)for(var cell:state.cells.values())if(cell.body()!=null)world.removeBody(cell.body());}
    private FragmentTerrain(){}
}
