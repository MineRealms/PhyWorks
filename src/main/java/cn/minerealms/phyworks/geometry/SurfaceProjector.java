package cn.minerealms.phyworks.geometry;

import java.lang.ref.Cleaner;

/** Resident original-surface BVH. Run attribute transfer only when topology changes, off the tick/render thread. */
public final class SurfaceProjector implements AutoCloseable {
    private static final Cleaner CLEANER = Cleaner.create();
    private static final int BATCH_TRIANGLES = 2048;
    private final float[] positions, normals, uv, colors;
    private final int[] indices;
    private final long handle;
    private final Cleaner.Cleanable cleanable;
    private boolean closed;

    public SurfaceProjector(SurfaceMesh source) {
        if (!NativeGeometry.available()) throw new IllegalStateException("Surface projection requires the C++ geometry kernel");
        positions = source.vertices(); indices = source.triangles(); normals = source.normals();
        uv = source.texCoords(); colors = source.colors();
        handle = NativeGeometry.createMesh(positions, indices);
        long owned = handle;
        cleanable = CLEANER.register(this, () -> NativeGeometry.destroy(owned));
    }

    /** Triangle soup preserves hard interior normals and UV seams without sharing new boundary vertices. */
    public synchronized SurfaceMesh transfer(SolidGeometry.Mesh target) {
        if (closed) throw new IllegalStateException("Surface projector is closed");
        float[] input = target.vertices(); int[] faces = target.triangles();
        if(input.length==0&&faces.length==0&&target.volumeM3()==0)return SurfaceMesh.empty();
        if (input.length < 9 || input.length % 3 != 0 || input.length > 2_250_000
                || faces.length == 0 || faces.length % 3 != 0 || faces.length > 750_000)
            throw new IllegalArgumentException("Invalid target topology budget");
        for (float value : input) if (!Float.isFinite(value) || Math.abs(value) > 8192)
            throw new IllegalArgumentException("Invalid target coordinate");
        for (int index : faces) if (index < 0 || index >= input.length / 3)
            throw new IllegalArgumentException("Invalid target index");
        float[] vertices = new float[faces.length * 3], outputNormals = new float[vertices.length];
        float[] outputUv = uv.length == 0 ? new float[0] : new float[faces.length * 2];
        float[] outputColors = colors.length == 0 ? new float[0] : new float[faces.length * 4];
        int[] outputIndices = new int[faces.length];
        for (int first = 0; first < faces.length / 3; first += BATCH_TRIANGLES) {
            int count = Math.min(BATCH_TRIANGLES, faces.length / 3 - first);
            double[] queries = new double[count * 4 * 6];
            for (int triangle = 0; triangle < count; triangle++) {
                int f = (first + triangle) * 3;
                int a = faces[f] * 3, b = faces[f+1] * 3, c = faces[f+2] * 3;
                double ex = input[b]-input[a], ey = input[b+1]-input[a+1], ez = input[b+2]-input[a+2];
                double fx = input[c]-input[a], fy = input[c+1]-input[a+1], fz = input[c+2]-input[a+2];
                double nx = ey*fz-ez*fy, ny = ez*fx-ex*fz, nz = ex*fy-ey*fx;
                double length = Math.sqrt(nx*nx+ny*ny+nz*nz);
                if (length <= 1e-14) throw new IllegalArgumentException("Degenerate target triangle");
                nx /= length; ny /= length; nz /= length;
                for (int corner = 0; corner < 4; corner++) {
                    int q = (triangle*4+corner)*6;
                    for (int axis = 0; axis < 3; axis++) queries[q+axis] = corner < 3
                            ? input[faces[f+corner]*3+axis] : (input[a+axis]+input[b+axis]+input[c+axis])/3.0;
                    queries[q+3] = nx; queries[q+4] = ny; queries[q+5] = nz;
                }
            }
            double[] projections = new double[count * 4 * 5];
            NativeGeometry.project(handle, queries, projections);
            for (int triangle = 0; triangle < count; triangle++) {
                int centroid = (triangle*4+3)*5;
                int originalTriangle = (int) projections[centroid];
                double[] faceNormal = sourceNormal(originalTriangle);
                int q0 = triangle*4*6;
                boolean exterior = projections[centroid+1] < 1e-10
                        && faceNormal[0]*queries[q0+3]+faceNormal[1]*queries[q0+4]+faceNormal[2]*queries[q0+5] > .99;
                for (int corner = 0; corner < 3; corner++) {
                    int output = (first+triangle)*3+corner, q = (triangle*4+corner)*6, p = (triangle*4+corner)*5;
                    outputIndices[output] = output;
                    for (int axis = 0; axis < 3; axis++) {
                        vertices[output*3+axis] = (float) queries[q+axis];
                        outputNormals[output*3+axis] = (float) queries[q+3+axis];
                    }
                    int sourceTriangle = exterior ? originalTriangle : (int) projections[p];
                    double[] weights = exterior ? barycentric(sourceTriangle, queries[q], queries[q+1], queries[q+2])
                            : new double[]{projections[p+2],projections[p+3],projections[p+4]};
                    if (outputUv.length != 0) interpolate(uv, 2, sourceTriangle, weights, outputUv, output);
                    if (outputColors.length != 0) interpolate(colors, 4, sourceTriangle, weights, outputColors, output);
                    if (exterior && normals.length != 0) {
                        interpolate(normals, 3, sourceTriangle, weights, outputNormals, output);
                        normalize(outputNormals, output*3, queries, q+3);
                    }
                }
            }
        }
        return new SurfaceMesh(vertices, outputIndices, outputNormals, outputUv, outputColors);
    }

    private void interpolate(float[] attribute, int stride, int triangle, double[] weights, float[] target, int output) {
        for (int axis = 0; axis < stride; axis++) {
            double value = 0;
            for (int corner = 0; corner < 3; corner++) value += attribute[indices[triangle*3+corner]*stride+axis]*weights[corner];
            target[output*stride+axis] = (float) value;
        }
    }

    private double[] sourceNormal(int triangle) {
        int a = indices[triangle*3]*3, b = indices[triangle*3+1]*3, c = indices[triangle*3+2]*3;
        double ex=positions[b]-positions[a], ey=positions[b+1]-positions[a+1], ez=positions[b+2]-positions[a+2];
        double fx=positions[c]-positions[a], fy=positions[c+1]-positions[a+1], fz=positions[c+2]-positions[a+2];
        double x=ey*fz-ez*fy, y=ez*fx-ex*fz, z=ex*fy-ey*fx, length=Math.sqrt(x*x+y*y+z*z);
        return new double[]{x/length,y/length,z/length};
    }

    private double[] barycentric(int triangle, double x, double y, double z) {
        int a=indices[triangle*3]*3, b=indices[triangle*3+1]*3, c=indices[triangle*3+2]*3;
        double ex=positions[b]-positions[a], ey=positions[b+1]-positions[a+1], ez=positions[b+2]-positions[a+2];
        double fx=positions[c]-positions[a], fy=positions[c+1]-positions[a+1], fz=positions[c+2]-positions[a+2];
        double px=x-positions[a], py=y-positions[a+1], pz=z-positions[a+2];
        double ee=ex*ex+ey*ey+ez*ez, ff=fx*fx+fy*fy+fz*fz, ef=ex*fx+ey*fy+ez*fz;
        double ep=ex*px+ey*py+ez*pz, fp=fx*px+fy*py+fz*pz, denominator=ee*ff-ef*ef;
        double v=(ff*ep-ef*fp)/denominator, w=(ee*fp-ef*ep)/denominator;
        return new double[]{1-v-w,v,w};
    }

    private static void normalize(float[] values, int offset, double[] fallback, int f) {
        double length=Math.sqrt(values[offset]*values[offset]+values[offset+1]*values[offset+1]+values[offset+2]*values[offset+2]);
        for (int axis=0;axis<3;axis++) values[offset+axis]=(float)(length>1e-12 ? values[offset+axis]/length : fallback[f+axis]);
    }

    @Override public synchronized void close() { if (!closed) { closed=true; cleanable.clean(); } }
}
