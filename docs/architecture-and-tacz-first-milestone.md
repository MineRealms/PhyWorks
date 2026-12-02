# PhyWorks Architecture and TaCZ First Milestone

Research date: 2026-12-02

Implementation update (2026-12-03): PhysX bodies, Assimp CUBE/MESH integration,
material/ballistic configuration and the optional TaCZ adapter are implemented.
Actual bullet tests cover stop, ricochet and same-tick multilayer penetration on
both targets. An owned C++ BVH/CSG module and dynamic convex fragment API are
component-tested. Runtime topology, structural destruction and full replication
are unfinished. See [current scope](../README.md) and [acceptance checklist](mesh-destruction.md).

Follow-up: prioritize a PhysX + upstream physx-jni integration spike. The local Loader declares physx-jni 2.2.2; the Windows PhysX DLL file/product metadata says 5.2.1.0, although the bundled NOTICE says PhysX 5.1. Use matched, traceable upstream bindings and natives. This supersedes the original Jolt-first preference below; it is not a measured performance comparison. See research-report.zh-CN.md for the current plan.

## Executive Summary

PhyWorks should be a standalone, server-authoritative physics mod and reusable simulation library. Its first gameplay adapter should be TaCZ, but the core must not depend on TaCZ classes or encode TaCZ-specific bullet rules.

Recommended runtime:

- C++ PhysX through upstream physx-jni for rigid-body simulation, collision detection, constraints, sleeping, and high-speed collision support. Jolt remains a comparison option.
- A narrow JNI boundary. Java owns Minecraft integration, registries, entity lifecycle, permissions, saved data, KubeJS, and networking. Native code owns the hot simulation step and batches bodies and contacts across JNI.
- Pre-authored fracture data plus real-time rigid-body motion. Use live collision and penetration calculations to decide what breaks; do not run general mesh Boolean fracture and create hundreds of networked bodies on every shot.
- A standalone compat/tacz adapter as the first consumer of the generic projectile-impact API.
- Unity import data supplied by RigWorks, immutable mesh geometry and collider assets supplied by AssimpLoader, and runtime simulation owned by PhyWorks.

This report is an architecture investigation, not a claim that physics values have been calibrated or that an implementation has been tested.

## Repository Boundaries

| Project | Owns | Does not own |
|---|---|---|
| PhyWorks | Fixed-step worlds; rigid bodies; joints; material/contact data; projectile impact response; perforation and damage state; fracture graphs; debris budgets; server authority; synchronization; KubeJS API; optional integrations | Unity archive parsing; Assimp model rendering; TaCZ firearm behavior when TaCZ is absent |
| AssimpLoader | Model/mesh import; stable node and mesh identities; cached geometry; mesh raycasts and collider fitting; rendering; generic registration/query hooks; Showcase examples | Rigid-body world ownership; material fracture rules; TaCZ bullet logic; the Unity package parser |
| RigWorks | Safe .unitypackage extraction; Unity YAML/prefab graph resolution; conversion of supported serialized Unity physics components into a versioned, engine-neutral physics manifest | Runtime server simulation; executing Unity scripts; direct native Jolt calls |
| AssimpShowcase | Example code showing a model/entity registering fitted collision and a generic physics profile, then receiving impacts | Required engine API or TaCZ dependency |
| PhyWorks compat/tacz | Mapping TaCZ ammo and projectile state to generic impact inputs; optional event/mixin bridge; TaCZ-specific defaults and tests | The generic solver or globally hardcoded material behavior |

Do not turn AssimpLoader into a second physics mod. It already has a per-avatar Bullet-based BulletCharacterPhysics backend, but its class documentation explicitly excludes ownership of game worlds, entities, and server authority. Its ModelCollision exposes bounded ray queries, not a general contact solver. The recent mesh-fitted collision profiles produce immutable cube unions cached as world data; they do not currently retain per-cell material strength, projectile tunnels, or fracture topology.

AssimpLoader already has cached mesh GPU buffers and shader-pack-aware paths. Physics fragment rendering should use that type of integration or ordinary Minecraft render layers, and must preserve Iris/Oculus ownership of shader passes. The existing Showcase source set remains the place for a small end-to-end example.

RigWorks already reads Unity package archives and resolves nested prefab operations into effective objects without executing scripts. It classifies PhysicMaterial assets as settings, but its current avatar conversion does not export general Rigidbody/Collider/Joint data. Its UnitySecondaryPhysicsAuthor currently synthesizes bounded hair/skirt secondary physics for avatar rigs; it is not a general Unity rigid-body importer.

## Engine Choice

### Original Comparison: Jolt Physics

Jolt is a C++ game and VR physics library with rigid bodies, compound and mesh shapes, continuous collision detection, constraints, character bodies, deterministic-simulation options, and soft bodies. Its design supports multithreaded simulation and background preparation/batched insertion of many bodies. It is MIT licensed. Those features fit a native server simulation and the occasional batch of fracture bodies without binding the PhyWorks API to a single mod integration. [Jolt repository and features](https://github.com/jrouwe/JoltPhysics), [Jolt architecture](https://github.com/jrouwe/JoltPhysics/blob/master/Docs/Architecture.md), [Jolt license](https://github.com/jrouwe/JoltPhysics/blob/master/LICENSE).

Jolt is a solver, not a complete destruction authoring system. It will not automatically produce convincing concrete spall, metal petals, or wood fibers. Those effects need material response rules, pre-authored fracture geometry, and controlled presentation.

### Other Options Considered

| Option | Assessment |
|---|---|
| NVIDIA PhysX | Strong native rigid-body SDK and used by the examined PhysicsMod. Local binding version is 2.2.2; Windows DLL metadata is 5.2.1.0 while the bundled notice says PhysX 5.1 and includes BSD-3-Clause terms. Verify each platform and the license for the exact pinned source/binary release. |
| Existing AssimpLoader Bullet | Keep for its current avatar-specific role. Reusing it as the PhyWorks world backend would entangle a client pose modifier with server world, entity, persistence, and synchronization lifecycles. |
| Hand-written C++ solver | Not recommended. Maintaining broadphase, CCD, contact manifolds, stable constraints, sleeping, and platform tuning would postpone the requested gameplay while increasing correctness risk. |

Jolt's determinism is conditional on identical API operation order and binary configuration. It is useful for repeatable tests but should not be used as a reason to replicate only shot inputs and assume every client will simulate the same result. The server should remain authoritative and send resulting state.

Native code is not automatically faster just because it is C++. Use it for measured hot loops. Cross the Java/native boundary once per fixed step or with bounded batches, not once per vertex, collider, or fragment. Ship tested native artifacts for the supported operating systems and architectures. If a native library fails to load, PhyWorks should report the exact platform/library error and disable its simulation cleanly instead of crashing Minecraft.

## What the Local PhysicsMod MDK Teaches

PhysicsMod-3.0.20-MDK is a recovered/decompiled Forge 1.20.1 project, not the original author's source repository. Its own LICENSE_physicsmod says “All Rights Reserved”. Use it to study behavior and architecture; do not copy its recovered mod code into PhyWorks without a separate rights basis.

Useful implementation observations:

- DynamicsWorld keeps a fixed-step accumulator, queues mutations between native steps, runs a CPU dispatcher, and applies a per-update time budget.
- The visible world collision path batches neighboring block AABBs into chunk rigid bodies instead of adding one native body for every block box.
- Fracture presentation uses pre-existing realistic/voxel OBJ variants, then creates box or convex bodies and applies spawn forces. The assets are prepared ahead of impact; the hit path is not a general run-time mesh cutting solver.
- Rendered physical debris is not the same workload as a server-authoritative gameplay body. PhyWorks should limit and network only the subset that needs actual collision.
- The CUDA path is explicitly hard-disabled in StarterClient. Treat optional GPU features as optional, and benchmark the default CPU path.
- Server block collapse is a separate server class from the client's PhysX scene. Keep simulation authority explicit rather than assuming the client solver is authoritative in multiplayer.

These are design references only. The local implementation runs a 40 Hz simulation step and its structure is useful to compare, but PhyWorks should select its own step rate, thread budget, and catch-up cap using server benchmarks.

## Unity Authoring and Import Contract

Unity's built-in physics fields do not describe bullet penetration. Unity PhysicMaterial supplies surface friction and bounciness; Unity Rigidbody supplies mass and related body settings; colliders and joints define collision geometry and constraints. Material yield strength, hardness, spall, and fracture thresholds need PhyWorks-authored metadata in addition to Unity's built-in fields. [Unity Physics Material reference](https://docs.unity.com/en-us/engine/6000.5/manual/physics-section/physics-overview/collision-section/collider-surfaces/class-physics-material), [Unity YAML class IDs](https://docs.unity3d.com/2022.3/Documentation/Manual/ClassIDReference.html).

Useful serialized Unity class IDs include Rigidbody 54, Collider 56, MeshCollider 64, BoxCollider 65, PhysicMaterial 134, SphereCollider 135, CapsuleCollider 136, FixedJoint 138, SpringJoint 145, and ConfigurableJoint 153. Import these only when their object references, prefab overrides, transforms, and mesh references resolve. Preserve source GUID/fileID provenance and report unsupported or unresolved components.

Recommended conversion contract:

1. RigWorks resolves effective prefab objects, converts supported native Unity component fields, and writes a versioned phyworks.json beside the converted model. It never executes MonoBehaviour code.
2. A documented PhyWorks Unity component/schema can add density, strength, fracture profile, and projectile response. A custom serialized component is read as data by its known schema/script GUID; arbitrary script behavior is not imported.
3. AssimpLoader provides the converted model's node/mesh identity, transforms, immutable geometry, fitted collision, and ray-hit triangle/material slot. It does not decide whether the asset is wood or concrete.
4. PhyWorks binds the manifest to the model instance, compiles colliders and mass properties once, and applies runtime material profiles and damage.

Prefer engine-neutral JSON with meters/kg/seconds and a stable model hash. Map Unity's meters to the PhyWorks world scale explicitly. The manifest should support static, kinematic, and dynamic bodies; mass or density; center of mass; inertia override; gravity; damping; constraints; collider type; trigger/layer filters; friction/restitution; material ID; per-node overrides; and a destruction/fracture asset reference.

Unity PhysicMaterial should map only to contact friction/restitution. It must not silently be treated as a complete metal/wood/concrete penetration model. For dynamic concave assets, use compound convex colliders or bounded voxel compounds. Triangle meshes are appropriate for static query/collision geometry, not arbitrary dynamic concave rigid bodies.

## Ballistic and Damage Model

The common PhyWorks projectile input should contain:

- Stable projectile/ammo ID and owner.
- Position, direction, and calibrated velocity.
- Projectile mass and diameter/caliber.
- Projectile construction/type such as ball, hollow point, AP, slug, or HE.
- Remaining kinetic/explosive energy and optional fuse/arming data.
- Hit instance, mesh/node/material, surface normal, incidence angle, and material thickness along the shot path.

Use an explicit unit contract. A useful internal convention is meters, kilograms, seconds, and joules, with one Minecraft block mapped to a configured world distance. Derive velocity from the live projectile state and tick scale; do not trust TaCZ BulletData.speed as a physical speed field. The inspected TaCZ source labels that field obsolete for live motion and creates projectile velocity through its gun-property calculation. Calibrate the adapter against the supported gunpack/version and expose a velocity/world-scale multiplier.

For a first-order kinetic response, calculate incoming energy from calibrated mass and velocity, estimate path thickness and angle through the collision representation, subtract material work/energy loss, then choose one outcome: stop/deform, perforate with residual velocity, deflect, ricochet, fracture, or disintegrate. Treat equations as a tunable game model, not lab-grade terminal ballistics. Damage points are not joules. If an ammo pack has no physical mass, require an explicit profile or use a documented fallback instead of silently deriving mass from damage.

Material presets should separate:

- Rigid-body contact: density, static/dynamic friction, restitution, damping.
- Projectile response: penetration resistance, yield/hardness scale, toughness, shear/spall factor, ricochet threshold/retention, and supported projectile classes.
- Fracture: break threshold, bond toughness, fragment count/size distribution, impulse transfer, and visual effects.

Ricochet should be decided from material, incidence angle, speed/energy, projectile construction, and remaining integrity, with a deterministic server-side random seed if the configured profile calls for chance. Wood and concrete exit cratering should be represented as a rear-face spall rule tied to transmitted energy and thickness, not inferred from the front impact alone. Explosive rounds should use TaCZ's native explosion once, then let PhyWorks apply configured impulse/fracture to eligible bodies. Prevent a compatibility path from creating a second explosion.

The desired can example is attainable as a data-driven gameplay response: assign low mass/thickness to the can; a small round dents or perforates it with some residual energy; a high-energy round may exceed its fracture threshold and spawn a bounded fragment set. The result comes from authored mass, thickness, material, projectile, and break profiles rather than a special case for the word “can”.

## Destruction and Performance Model

Use a hybrid of authored fracture and real-time simulation:

- Bake a hierarchy of render chunks, collision hulls, centers of mass, and bonds for destructible assets. Assets may have coarse, medium, and fine fracture levels or per-zone alternatives.
- On impact, run server-side ray/thickness/material response and accumulate damage on affected cells/bonds.
- Keep intact portions static or kinematic. When a bond threshold is exceeded, split a connected component and batch-create only the gameplay-relevant dynamic bodies.
- Near the player, a small configured count of larger fragments may have real rigid-body collisions. Use client-rendered, short-lived particles/animated shards for the rest. Distance, body-count, and lifetime budgets must be explicit.
- For bullet tunnels, store a sparse damaged-cell/segment overlay and derive collision/render updates from it. Keep the original baked collider immutable. Do not serialize a fresh expanded triangle mesh for every impact.
- Use fixed steps, a maximum catch-up/substep budget, sleeping, broadphase filters, chunk-local static geometry, batched body insertion/removal, and per-dimension/body budgets. Profile on a dedicated server and a client with Iris/Oculus before increasing budgets.
- Keep the server authoritative for impacts, energy loss, holes, fractures, and fragment body state. Send compact changed-state packets to players tracking the affected chunk/entity and interpolate visual motion on clients.

The target is high performance, not an unmeasured FPS promise. Benchmarks should record simulation time per server tick, active/sleeping bodies, contact pairs, memory/native memory, packet bytes, fracture cost, and CPU cost at several concurrent-player/projectile loads. Choose acceptance budgets from these measurements before widening the feature.

## TaCZ Integration Findings

The local TACZ checkout is at 9fda291e on the 1.20.1 Forge 1.1.8 series. The upstream repository also exposes the maintained TaCZ 1.2.0 Forge 1.20.1 and NeoForge 1.21.1 lines. The 1.21.1 port is NeoForge and has a server-side AmmoHitBlockEvent; do not assume a single loader binary covers both targets. [TaCZ repository and supported lines](https://github.com/MCModderAnchor/TACZ), [TaCZ 1.2.0 release details](https://github.com/MCModderAnchor/TACZ/releases), [1.21.1 bullet implementation](https://github.com/MCModderAnchor/TACZ/blob/neoforge/1.21.1/src/main/java/com/tacz/guns/entity/EntityKineticBullet.java).

The API/event is a useful optional entry point, but it is not enough by itself to guarantee through-and-through model penetration. TaCZ's bullet performs server-side block and entity path tests, then calls the block-hit event and normal impact path. Penetration needs to update remaining energy/velocity and continue the remaining segment while excluding only the already-processed collision volume. That requires an adapter hook around the hit/raycast flow or a narrowly scoped optional mixin. Do not cancel the event and leave the projectile at the same collision point; that can make it hit repeatedly.

Do not implement TaCZ-specific server rules in AssimpLoader. The compat/tacz module should read the live ammo ID, velocity, damage, explosive state, and hit result; map them into the generic impact request; then return an explicit decision that the adapter can apply. Keep explosion, entity damage, bullet-hole particles/sounds, and projectile continuation under a single owner per hit. TaCZ versions and optional mods may change this call path, so test both supported TaCZ lines and the no-TaCZ startup.

## TaCZ-Ballistic Review

The repository was cloned to H:\MinecraftMods\TaCZ-Ballistic at commit 0c12116d8e16c86e913a6cd4f90a5a6f896253d4. Its implementation is a useful prototype for local voxel damage, persistent holes, block-shape subtraction, chunk-watch synchronization, client-side baked hole surfaces, chip particles, and continuing a bullet after it passes a block.

Its current implementation uses a fixed 16x16x16 block grid, block hardness and TaCZ damage/ammo-name multipliers to estimate whether a shot passes through, and tracks local surface damage in a small set of patches. The scanned code does not model projectile mass/caliber in SI units, does not contain a generic material registry/KubeJS API, and does not contain ricochet logic. This is a focused 1.21.1 NeoForge block-hole mod, not a general rigid-body engine. It is best treated as a behavior/prototype reference, not as PhyWorks' foundation.

Its LICENSE is GPL-3.0, while its neoforge.mods.toml currently says All Rights Reserved. Resolve that metadata inconsistency and the GPL distribution obligations before copying or linking code. The recommended approach is to independently implement the useful concepts behind PhyWorks' own contracts. [TaCZ-Ballistic repository](https://github.com/b121918/TaCZ-Ballistic), [license file](https://github.com/b121918/TaCZ-Ballistic/blob/main/LICENSE).

If TaCZ-Ballistic is installed alongside PhyWorks, both mods may intercept TaCZ's block-hit path. Add an explicit integration/ownership policy and test the combined installation. Never let both adapters consume energy, carve the same collider, or trigger explosions for one impact.

## KubeJS and Datapack Configuration

KubeJS should configure declarative profiles and bounded event hooks, not run the solver in JavaScript every physics step. Resolve selectors and compile rules on startup/reload into immutable lookup tables.

Suggested authoring surface:

| Configuration | Examples |
|---|---|
| Material presets | phyworks:wood, phyworks:concrete, phyworks:steel, custom aluminum/glass; contact friction/bounce plus density, penetration resistance, toughness, spall, and ricochet data |
| Mesh/entity assignment | model ID/hash; mesh/node glob; entity/block/item ID; material preset; body type; collider and fracture profile |
| Projectile profiles | TaCZ ammo ID; mass; diameter; velocity scale; construction (ball/AP/HP/slug/HE); penetration/ricochet modifiers; fuse and explosion/fracture policy |
| Fracture assets | chunk hierarchy, bonds, hit zones, collision hulls, fragment mass ratios, max active fragments, small-debris visual-only mode |
| Runtime budgets | fixed step, solver iterations, catch-up cap, per-dimension active-body cap, max debris, radius/age, network rate, maximum impact operations |
| Events | before impact (ignore/override material/scale response); after impact (read-only outcome for sound, particles, scoring); fracture event (cap or replace a visual response) |

Provide JSON data-pack profiles as the portable/server-default authoring format. KubeJS should register/override the same Java profile objects, with a documented precedence rule and strict validation. Java callers should use the same registry/API. Bound file size, number of rules, selector length, body and fragment counts, and numeric ranges. Do not allow scripts to create unlimited bodies or force a full mesh rebuild from a bullet-hit callback.

Separate lifetimes:

- Fitted source geometry/collider assets are immutable world-session data and retain the established AssimpLoader cache behavior: a resource reload does not silently replace the active world's collider. Recompute on next singleplayer world entry or dedicated-server start.
- Per-instance holes, broken bonds, and removed portions are authoritative saved world/chunk state. A multiplayer client receives the new snapshot when it begins tracking the relevant chunk/entity.
- A material/projectile rule reload may affect future hits after the server compiles the new rule table. Existing rigid bodies should retain a versioned material/profile snapshot until explicitly rebuilt, to avoid a half-reloaded world.

## Suggested Project Layout

    H:/MinecraftMods/PhyWorks
      src/main/java/.../api/              engine-neutral bodies, materials, impacts
      src/main/java/.../core/             rules, damage state, budgets, registries
      src/main/cpp/jolt_bridge/           Jolt wrapper and batch JNI API
      src/main/java/.../minecraft/        server worlds, persistence, packets
      src/main/java/.../compat/tacz/      optional TaCZ adapter
      src/main/resources/data/phyworks/   default materials and fracture assets
      src/test/                           solver-independent response and codec tests
      stonecutter.gradle                  Forge 1.20.1 / NeoForge 1.21.1

Keep the native Jolt wrapper behind a small Java PhysicsBackend interface. Keep Minecraft event APIs behind the target-specific Stonecutter source so native physics and material math do not inherit loader mappings.

## First Milestone and Acceptance

1. Establish standalone PhyWorks project and Stonecutter build/test targets for Forge 1.20.1 and NeoForge 1.21.1.
2. Integrate Jolt through a small batch JNI API; build/package supported platform natives; verify clean load, disposal, world unload, and native failure behavior.
3. Implement server-owned static/kinematic/dynamic bodies, fitted compound mesh collider registration, material contacts, fixed step, sleep, and bounded state synchronization. Showcase this from AssimpShowcase.
4. Add the material/projectile profile registry and KubeJS/datapack validation.
5. Add the TaCZ adapter for ordinary kinetic bullets first. Then add perforation/continuation for a configured static model and a small authored fracture graph. Add HE and APHE after single-owner explosion behavior is verified.
6. Add a controlled in-game test asset: thin can-like shell, wood panel, concrete panel, and steel plate, each with known thickness/material. Test low/high energy rounds, normal/grazing impacts, penetration, exit spall, ricochet, fracture, and explosion.
7. Run multiplayer server/client tests: only the server decides; late tracking clients receive the current damage state; restart restores it; /reload does not alter active collider geometry; client interpolation and Iris/Oculus rendering do not corrupt other render passes.
8. Capture benchmark baselines before and after with no shots, repeated shots, and concurrent debris. Report dedicated-server tick time, client frame time, active bodies, native memory, and network traffic. Set caps from observed headroom.

Do not call the first milestone a general physical simulation engine until it has stable lifecycle/ownership, rigid-body contacts, persistence, network authority, bounded performance, and a real runtime test on both supported Minecraft targets. The first visible win should be a TaCZ round interacting with an AssimpLoader model through generic PhyWorks materials and a bounded real-time fracture response.

## Sources and Inspected Code

- Local PhysicsMod MDK: H:\MinecraftMods\PhysicsMod-3.0.20-MDK\README.md, PHYSICS_ENGINE_ANALYSIS.md, src/main/java/net/diebuddies/physics/DynamicsWorld.java, PhysicsWorld.java, PhysicsMod.java, StarterClient.java, and src/main/resources/LICENSE_physicsmod.
- Local TaCZ: H:\MinecraftMods\TACZ, branch history and EntityKineticBullet.java, ModernKineticGunScriptAPI.java, api/event/server/AmmoHitBlockEvent.java, resource/pojo/data/gun/BulletData.java.
- TaCZ-Ballistic clone: H:\MinecraftMods\TaCZ-Ballistic, especially Impacts.java, Grid.java, BlockScar.java, NativeBulletMixin.java, ArmySight.java, client/Mesh.java, and client/HoleModel.java.
- Local AssimpLoader: H:\MinecraftMods\AssimpLoader, especially collision/MeshCollisionFitter.java, MeshCollisionWorldData.java, ModelCollision.java, character/physics/BulletCharacterPhysics.java, rendering/CachedMeshRenderer.java, and the Showcase source set.
- Local RigWorks: H:\MinecraftMods\RigWorks, especially unity/archive/UnityPackageReader.java, unity/graph/UnityYamlReader.java, UnityAssetGraph.java, UnityPrefabResolver.java, and unity/importing/UnityAvatarConverter.java.
- Upstream references: [Jolt](https://github.com/jrouwe/JoltPhysics), [PhysX SDK license/source](https://github.com/NVIDIA-Omniverse/PhysX), [NVIDIA Blast destruction concepts](https://nvidia-omniverse.github.io/PhysX/blast/index.html), [Unity Rigidbody](https://docs.unity3d.com/2022.3/Documentation/Manual/class-Rigidbody.html), [Unity PhysicMaterial](https://docs.unity3d.com/2022.3/Documentation/Manual/class-PhysicMaterial.html), [TaCZ](https://github.com/MCModderAnchor/TACZ), [TaCZ-Ballistic](https://github.com/b121918/TaCZ-Ballistic).
