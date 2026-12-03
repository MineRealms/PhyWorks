# PhyWorks Geometry Kernel

Owned C++17 code, separate from PhysX JNI. ABI 5 includes:

- Immutable BVHs for directed material exits on original triangle meshes.
- Connected interval unions for fitted compound boxes, including gaps.
- Bounded JNI batches, validated handles and explicit/cleaner release.
- Resident watertight solids using pinned Manifold 3.5.4, commit
  ce50d78021d64507f89e8c9fc2c2e51018117857.
- Tapered closed tunnel subtraction, mesh export and closed plane-split pairs.
- A bounded local impact kernel with 32 radial cohesive cells and a shared
  geometry/fracture/ejecta/heat/structural energy ledger. The JNI result contains
  14 doubles; Java rejects earlier binary ABIs and uses its analytic fallback.

Build from the PhyWorks root on Windows with `./tools/build-geometry.ps1`.
The script runs CTest and stages a statically linked geometry DLL under
`dist/natives/windows-x86_64`. Gradle packages `dist/natives`; it does not run
CMake automatically. Upstream headers, static libraries and CMake install files
in dist are not packaged. The Manifold license is in `../licenses/Manifold-LICENSE.txt`.

The local impact test covers cutter volume/work, low-energy glass failure,
underfunded penetration, material regimes, and energy/radius bounds. This is an
axisymmetric game approximation, not calibrated FEM. Geometry work uses yield
times final cutter volume; only paid cohesive cells activate further structural
work. Temperature stops at melting onset because latent heat is not modeled.

```java
try (SolidGeometry solid = SolidGeometry.mesh(vertices, triangleIndices)) {
    solid.cutTunnel(entry, exit, 0.0045, 0.018, 24);
    SolidGeometry.Mesh changed = solid.snapshot();
    List<SolidGeometry> halves = solid.splitByPlane(new Vector3(0, 1, 0), height);
    try (SolidGeometry first = halves.get(0); SolidGeometry second = halves.get(1)) {
        double massKg = first.volumeM3() * densityKgM3;
    }
}
```

Inputs must be closed and consistently outward-facing; coincident seam vertices
are merged for solid validation. Open skins are rejected. Original static
triangle queries still support open meshes. Solid operations support up to
250,000 triangles and 750,000 property vertices, with 8..64 tunnel sides and
at most 4096 live handles. Invalid operations leave the previous solid intact.
Per-solid operations are serialized; independent solids can run on different jobs.
There is no automatic executor, scheduling/time budget, texture projection,
structural support graph, or Minecraft instance replacement in this API yet.

Snapshot coordinates are local metres. Plane equation is `normal dot position = offset`;
normal and offset are normalized together. Both returned fragments are owned by
the caller; splitting preserves the original. Fragment convex hulls are a separate
collision approximation; they do not preserve a concave tunnel by themselves.

The geometry test checks true holes, unchanged neighboring material, watertight
roundtrip, volume-conserving splits and 32 accumulated cuts. A Windows Release
sample (2026-12-03) took 177,379 microseconds for 32 cuts, ending at 2188 triangles.
This is a small isolated sample, not a server or client performance budget. Topology
operations must be scheduled away from physics/render steps before gameplay use.
