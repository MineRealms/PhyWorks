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

These are acceptance requirements. The implemented subset and runtime evidence
are listed below; the list itself is not a claim that every requirement is done.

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
The current Java/JNI contract is **ABI 5**, confirmed by the fine-fixture server
logs on both loaders. It also exposes the bounded local impact kernel and its
energy ledger: geometry work, cohesive work, ejecta kinetic energy, heat and the
remaining structural budget. The Java fallback uses the same bounded radial
cohesive approximation. It does not solve a volumetric stress field.
`MeshDamageInstance` implements asynchronous preparation and owner-thread revision
commit/rollback. It is integrated with gameplay tunnel/crater candidates, support
and cut-plane fracture, server fragment bodies, collision replacement and saved
damage. See `damage-transactions.md` for the transaction boundary. This is an
implemented bounded pipeline, not the complete physical model in the work packages.

Keep per-object native geometry resident, run expensive topology work in
bounded jobs, and commit the completed revision between physics steps. Retain the
last valid geometry if a job fails. Do not expose raw pointers to scripts.

Prefer authored/baked fragment connectivity for repeated assets, with local runtime
cuts for arbitrary impact positions. Rendering uses cached buffers updated only
when topology changes. Major pieces have server physics; tiny chips are bounded
client effects. Do not create a network entity or rigid body per dust particle.

## Shader Integration

Current ULTRA ejecta uses deterministic recipe expansion, bounded local cosmetic
dynamics and batched faceted solids through Minecraft's ordinary entity render
type, block texture atlas and lighting. Dust and heat-gated sparks/smoke use
vanilla particles. NORMAL retains the smaller particle path. These paths are
implemented and component-tested; their two-client and Iris/Oculus visual
acceptance is still pending. No dedicated shader volume or dynamic-light result
is established by the server checks.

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
- [x] Bounded accumulated support/cut-plane fracture, detachment, gravity, recursive fragment hits, blast and collision fracture in isolated real-TaCZ server checks.
- [x] Convex-body off-center angular impulse, terrain contact and sleeping in component tests.
- [x] Damage persistence and earlier detached-pose restart checks on both loaders; current codecs and persistence tests pass.
- [x] NORMAL stopped-projectile crater and five metric TaCZ fixture cases on both loaders, with zero native errors.
- [x] NeoForge/Iris singleplayer damage rendering, local debris lifetime reduction and PhyWorks Debug page display.
- [ ] Connected multiplayer topology/pose/ejecta acceptance and late-join visual verification.
- [ ] Shader dust/flash path plus Minecraft particle fallback verified with both loaders.
- [ ] Completed LookDev/JSON/Java/KubeJS authoring and exported-pack acceptance scene.
- [ ] Performance measurements under sustained shooting and fragment accumulation.

The completed checks are intermediate evidence, not final acceptance. The latest
full suites contain 100 tests per version, all passing; see
`verification-2026-12-03.md` for exact log locations and runtime limits.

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
`SupportFracture` evaluates authored support planes and remaining cap area;
`FractureEngine` performs energy-limited plane splits with bounded piece counts
and generations. Fragments have stable identities, server bodies, recursive
projectile/contact/blast response and persisted poses. The dynamics server logs
exercise these paths, while client display remains a separate acceptance gate.

The local damage and fracture algorithms are engineering approximations, not
FEM and not experimentally calibrated ballistics. The local cohesive calculation
is bounded in radius and resolution; global fracture uses selected planes and
authored thresholds rather than arbitrary crack propagation or a solved stress
network. Ductile metal denting/tearing, grain-dependent fracture and cross-mesh
structural joints are not established by these tests. Separate glass and steel
meshes do not by themselves create a physical joint.

Metric fixtures use one model metre per Minecraft block. Mass comes from closed
material volume times density, excluding hollow air space, rather than from the
axis-aligned bounds. The fine can is 66 mm wide with a 0.11 mm body wall and an
approximately 14 g aluminum mass; a 1 mm steel coupon and 3 mm glass pane exercise
thin material paths. Response depends on deposited work and momentum transfer,
not the full incoming energy or gun category alone. The street lamp is available
as an authoring fixture, but is not one of the five projectile cases verified here.

The TaCZ adapter now measures exact box or frozen mesh thickness, spends energy
once per layer, and reuses TaCZ's entity/block order for the remaining flight time.
Wood/steel layers, stop and ricochet are checked using actual transformed TaCZ
bullets, not calls to the response math alone. Real TaCZ gameplay cuts now advance
native collider revisions, save compressed damage separately from frozen assets,
and earlier create/restore checks restore two holes on both loaders. Current
fine-fixture runs additionally verify the NORMAL stop crater preserves steel and
both thin can walls are removed along the projectile path, then exercise pine,
glass, steel and bottle responses. These checks do not measure realism, FPS or
cross-client agreement. Tracking snapshots, pose interpolation, client cached-mesh
replacement and ULTRA cosmetic recipes are implemented. NeoForge/Iris and a
vanilla peer displayed the wood-fracture phase, and the singleplayer/Iris smoke
passed. Complete multiplayer final-phase/late-join acceptance, Oculus and shader
switching remain unverified. Player cubes remain the frozen source approximation.
Configuration, limits and known gaps are documented in `destruction-profiles.md`.
