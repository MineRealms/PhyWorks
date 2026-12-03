package cn.minerealms.phyworks.geometry;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Locale;

/** Our geometry kernel, independent of PhysX and its binding library. */
public final class NativeGeometry {
    private static final String STATUS = load();

    private static String load() {
        if (Boolean.getBoolean("phyworks.geometry.java")) return "Java fallback (forced)";
        String os = System.getProperty("os.name").toLowerCase(Locale.ROOT);
        String arch = System.getProperty("os.arch").toLowerCase(Locale.ROOT);
        String platform = (os.contains("win") ? "windows" : os.contains("mac") ? "macos" : "linux")
                + (arch.equals("amd64") || arch.equals("x86_64") ? "-x86_64" : "-arm64");
        String filename = os.contains("win") ? "phyworks_geometry.dll" : os.contains("mac")
                ? "libphyworks_geometry.dylib" : "libphyworks_geometry.so";
        try {
            String override = System.getProperty("phyworks.geometry.library");
            if (override != null) System.load(Path.of(override).toAbsolutePath().toString());
            else try (var input = NativeGeometry.class.getResourceAsStream("/natives/" + platform + "/" + filename)) {
                if (input == null) return "Java fallback (no geometry binary for " + platform + ")";
                Path directory = Files.createTempDirectory("phyworks-geometry-");
                Path library = directory.resolve(filename);
                directory.toFile().deleteOnExit(); library.toFile().deleteOnExit();
                Files.copy(input, library, StandardCopyOption.REPLACE_EXISTING);
                System.load(library.toString());
            }
            if (abi() != 5) return "Java fallback (geometry ABI mismatch)";
            return "C++ geometry ABI 5 (BVH + solid CSG + impact energy ledger)";
        } catch (Exception | LinkageError error) { return "Java fallback (" + error.getClass().getSimpleName() + ")"; }
    }

    public static boolean available() { return STATUS.startsWith("C++"); }
    public static String status() { return STATUS; }
    private static native int abi();
    static native double[] localImpact(double[] input);
    static native long createMesh(float[] vertices, int[] indices);
    static native long createBoxes(float[] bounds);
    static native void query(long handle, double[] rays, double[] output);
    static native void raycast(long handle, double[] rays, double[] output);
    static native void project(long handle, double[] points, double[] output);
    static native void destroy(long handle);
    static native long createSolid(float[] vertices, int[] triangles);
    static native long copySolid(long handle);
    static native double cutTunnel(long handle, double[] parameters);
    static native double raiseRim(long handle, double[] parameters);
    static native double solidVolume(long handle);
    static native float[] exportSolid(long handle);
    static native long[] splitByPlane(long handle, double[] parameters);
    static native void destroySolid(long handle);
    private NativeGeometry() { }
}
