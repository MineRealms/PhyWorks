# Mesh Destruction Acceptance Target

The target is general physics infrastructure. TaCZ is the first projectile adapter,
not the owner of geometry, materials, damage, fragments, or simulation.

## Required Result

A configured wooden cylinder can be perforated by an appropriate rifle projectile.
The entry aperture is small, the exit aperture can be larger, and a real interior
surface closes the tunnel. Subsequent projectiles use the remaining material.
Sufficient deposited energy can break the supporting cross-section. Detached pieces
receive linear and angular impulse, fall under gravity, collide with terrain, and
settle. Other players see the same topology and rigid-body outcomes.

Gun category alone does not determine a result. Thickness, angle, projectile mass,
speed, diameter, penetration factor, and material response determine the outcome.
An energetic projectile that transfers little energy need not break the structure.

## Responsibilities

| Project | Ownership |
|---|---|
| AssimpLoader | Immutable mesh/attribute access, instance hooks, generic collision/render overrides |
| AssimpShowcase | Example assets, registration examples, acceptance scenes |
| PhyWorks | Material response, damage topology, fragment dynamics, terrain contact, persistence, networking |
| PhyWorks TaCZ adapter | Translate real bullet inputs and update the projectile once |
| RigWorks | Future Unity Rigidbody/Collider/Joint and physical-material import |

## Work Packages

1. **Impact query:** ordered entry/exit intersections per material region, actual
   remaining thickness, swept projectile footprint, energy and momentum accounting,
   and bounded continuation through multiple objects in one game tick.
2. **Damage geometry:** subtract a tapered tunnel from a watertight solid, preserve
   original exterior triangles, produce closed interior faces, and update collision
   from the same damage revision. A decal alone does not satisfy this requirement.
3. **Interior material:** retain original exterior UVs. For new faces, project to
   the nearest original surface triangle and interpolate UV/base color; allow an
   explicit interior material. Exclude unwanted transparent/cross-material sources.
   This is a visual approximation, not a recovered volumetric wood texture.
4. **Structure:** track damaged support and connectivity, not only hit points.
   Anchored connected regions remain static; detached regions become rigid bodies.
   Support cross-section, tensile/shear strength, fracture energy, and grain/anisotropy
   are authored inputs. Repeated hits accumulate damage.
5. **Rigid bodies:** compute fragment volume, mass, center of mass and inertia;
   use convex shapes or bounded compound shapes for moving pieces. Apply impact
   impulse at its contact point, creating torque. Gravity, terrain contact, friction,
   restitution, sleeping and contact sound finish the falling motion.
6. **Terrain:** maintain a bounded, incrementally updated snapshot around active
   pieces; discard unloaded cells. A snapshot that never updates is insufficient.
7. **Replication:** server authority over topology and dynamics; object/fragment IDs,
   revisions, reliable topology updates, tracking snapshots, interpolation, late join,
   dimension changes and unload cleanup. Clients do not independently re-roll breaks.
8. **Persistence:** world damage and surviving pieces are runtime state separate from
   the frozen source asset. Save source hash, material/profile version and damage
   revision. Reconcile an asset mismatch explicitly rather than applying old cuts to
   a changed source mesh.
9. **Effects:** derive dust mass, chips, sparks and flash from material, deposited
   energy and exit spall. A wooden impact does not emit metal sparks or arbitrary
   fire. Cosmetic budgets never change authoritative damage.
10. **Authoring:** JSON, Java and KubeJS configure selection, physical material,
    anchors, damage model, fracture/bake policy, projectile input, effects and budgets.
    LookDev edits and visualizes those same definitions and exports deployable data.

## Native Boundary

Owned C++ code lives in `native/phyworks_geometry`; it is separate from PhysX JNI.
The current kernel contains immutable BVHs, mesh exits, compound interval union,
batch queries, validated handles and deterministic release. ABI 2 adds Manifold
3.5.4 (pinned commit ce50d78021d64507f89e8c9fc2c2e51018117857) for watertight
solids, tapered tunnel subtraction, closed output meshes and plane splits.
ABI 3 adds nearest-surface BVH projection and copy-on-write solid candidates.
`MeshDamageInstance` implements asynchronous preparation and owner-thread revision
commit/rollback; see `damage-transactions.md` for its API and remaining integration.
It does not yet contain the complete damage/fracture pipeline above.

Keep per-object native geometry resident, run expensive topology work in
bounded jobs, and commit the completed revision between physics steps. Retain the
last valid geometry if a job fails. Do not expose raw pointers to scripts.

Prefer authored/baked fragment connectivity for repeated assets, with local runtime
cuts for arbitrary impact positions. Rendering uses cached buffers updated only
when topology changes. Major pieces have server physics; tiny chips are bounded
client effects. Do not create a network entity or rigid body per dust particle.

## Shader Integration

The local shader sources are AssimpLoader's `RocketFlow_Local` /
`ComplementaryRocket_Local` derivatives. The existing program-provider extension is
`ShaderProgramHooks`; rocket state itself belongs to Showcase. Physics effects must
register their own provider, IDs and capability signature rather than reference
rocket simulation classes.

The local fork already owns HDR history and material targets. New effects need a
documented target/uniform allocation, depth rejection, temporal rejection on camera
cuts, bounded emitters, frustum/distance budgets and cleanup on pack reload. Render
passes only sample effect state; they never step physics or spawn another impact.

Use enhanced dust/flash volumes only when the expected shader capability is present.
Otherwise select Minecraft smoke/dust/crit/flame or a suitable textured particle.
Never render both backends for the same event. Emissive particles do not imply that
nearby world surfaces receive dynamic light; that is a separate shader capability.
Test both Iris/NeoForge 1.21.1 and Oculus/Forge 1.20.1, including shaders disabled,
shadow passes, resource reload and shader-pack switching.

## Reference Findings

`../TaCZ-Ballistic` implements remaining vanilla block volume with a local voxel mask,
block scar persistence, clipped quads, bounded network updates and projectile
continuation. It is useful for ordering, cache invalidation and synchronization.
Its vanilla block representation does not provide arbitrary textured Mesh fracture.

`../PhysicsMod-3.0.20-MDK` demonstrates PhysX cooking, mass/inertia, terrain-cell
collision, deferred mutations and bounded fragments. Its realistic/voxel fracture
assets are prebaked fragment sets. It is not a general runtime Mesh Boolean solver.
Study those designs; do not copy restricted module implementation into PhyWorks.

## Acceptance Checklist

- [x] Two version targets compile and execute actual PhysX scenes.
- [x] Frozen per-profile CUBE/MESH geometry and per-mesh material keys.
- [x] Owned C++ geometry kernel and Java fallback queries.
- [x] Actual TaCZ bullet ticks stop, penetrate and ricochet in isolated server checks.
- [x] Multiple material layers and same-tick remaining-segment continuation in isolated actual TaCZ server tests.
- [x] Server gameplay tapered entry/exit tunnel with projected interior attributes and updated native projectile collision.
- [ ] Accumulated structural damage, detachment, angular impulse and terrain settling.
- [ ] Damage persistence, late-join topology and multiplayer visual verification.
- [ ] Shader dust/flash path plus Minecraft particle fallback verified with both loaders.
- [ ] Completed LookDev/JSON/Java/KubeJS authoring and exported-pack acceptance scene.
- [ ] Performance measurements under sustained shooting and fragment accumulation.

The completed checks are intermediate foundations, not final acceptance.

## Current Component Verification

`SolidGeometry` is a resident-solid API, attached to eligible gameplay instances
through opt-in `DestructionProfiles` and the Assimp bridge. Native and Java tests subtract a widening
tunnel, reconstruct its output as a watertight solid, verify a ray through the
hole and a hit on neighboring material, and verify volume conservation after a
plane split. Invalid input preserves the last valid solid. Non-manifold/open
surface meshes are rejected by solid operations; they remain usable as static
triangle colliders and need an authored thickness/solid for destruction.

`ConvexMeshCollider` adds bounded moving fragment shapes to PhysX. Tests apply an
off-center impulse, observe rotation and falling, then check terrain contact and
sleeping. A point cloud with no 3D volume is rejected before native cooking.
Shared convex data is reference-counted and released when its last body is removed.
This is not yet the structural connectivity/automatic fracture system above.

The TaCZ adapter now measures exact box or frozen mesh thickness, spends energy
once per layer, and reuses TaCZ's entity/block order for the remaining flight time.
Wood/steel layers, stop and ricochet are checked using actual transformed TaCZ
bullets, not calls to the response math alone. Real TaCZ gameplay cuts now advance
native collider revisions, save compressed damage separately from frozen assets,
and restore two holes after server restart on both loaders. Tracking snapshots and
client cached-mesh replacement are implemented, but connected-client visuals,
late join and Iris/Oculus still need runtime acceptance. Player cubes remain frozen.
The server emits bounded material particles; shader enhancement remains open.
Configuration, limits and known gaps are documented in `destruction-profiles.md`.
