package cn.minerealms.phyworks.geometry;

import cn.minerealms.phyworks.api.Vector3;
import java.util.BitSet;

/** Bounded point-cloud preparation for the backend's existing convex-hull cooker. */
final class ConservativeConvexPoints {
    private static final int MAX_POINTS=4096;
    private static final int CELLS=15, NODES=CELLS+1;

    /**
     * Occupied-cell corners enclose the original points; selecting representatives would erode the hull.
     * At most 16^3 corners are returned. Each added point is within one cell diagonal of a source point,
     * so the convex hull's outward error is bounded by source-bounds diagonal / 15, plus float rounding.
     * The six axis support extrema are unchanged. Render topology, volume, and the supplied COM stay exact.
     */
    static float[] centered(float[] source,Vector3 center){
        if(source.length<=MAX_POINTS*3)return translate(source,center);
        float[] min={Float.POSITIVE_INFINITY,Float.POSITIVE_INFINITY,Float.POSITIVE_INFINITY};
        float[] max={Float.NEGATIVE_INFINITY,Float.NEGATIVE_INFINITY,Float.NEGATIVE_INFINITY};
        for(int i=0;i<source.length;i++){
            min[i%3]=Math.min(min[i%3],source[i]);max[i%3]=Math.max(max[i%3],source[i]);
        }
        float[][] grid=new float[3][NODES];
        for(int axis=0;axis<3;axis++)for(int node=0;node<NODES;node++)
            grid[axis][node]=node==CELLS?max[axis]:(float)(min[axis]+((double)max[axis]-min[axis])*node/CELLS);
        BitSet occupied=new BitSet(NODES*NODES*NODES);
        for(int point=0;point<source.length;point+=3){
            int x=cell(source[point],grid[0]),y=cell(source[point+1],grid[1]),z=cell(source[point+2],grid[2]);
            for(int dx=0;dx<=1;dx++)for(int dy=0;dy<=1;dy++)for(int dz=0;dz<=1;dz++)
                occupied.set(((x+dx)*NODES+y+dy)*NODES+z+dz);
        }
        float[] result=new float[occupied.cardinality()*3];int output=0;
        for(int node=occupied.nextSetBit(0);node>=0;node=occupied.nextSetBit(node+1)){
            result[output++]=(float)(grid[0][node/(NODES*NODES)]-center.x());
            result[output++]=(float)(grid[1][node/NODES%NODES]-center.y());
            result[output++]=(float)(grid[2][node%NODES]-center.z());
        }
        return result;
    }

    private static int cell(float value,float[] grid){
        if(grid[0]==grid[CELLS])return 0;
        int index=Math.min(CELLS-1,Math.max(0,(int)(((double)value-grid[0])/(grid[CELLS]-grid[0])*CELLS)));
        // Use the rounded grid coordinates as the actual partition, including points on a cell boundary.
        while(index>0&&value<grid[index])index--;
        while(index<CELLS-1&&value>grid[index+1])index++;
        return index;
    }

    private static float[] translate(float[] source,Vector3 center){
        float[] result=source.clone();
        for(int i=0;i<result.length;i+=3){
            result[i]=(float)(source[i]-center.x());result[i+1]=(float)(source[i+1]-center.y());result[i+2]=(float)(source[i+2]-center.z());
        }
        return result;
    }
    private ConservativeConvexPoints(){}
}
