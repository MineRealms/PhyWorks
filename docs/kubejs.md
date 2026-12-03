# KubeJS integration

Optional bindings are available in startup and server scripts on Forge 1.20.1
and NeoForge 1.21.1. No KubeJS classes load when the mod is absent. A complete
example is in `examples/kubejs/phyworks.js`. Build/run with `-PwithKubeJS` to load
the pinned development integration.

| Binding | Purpose |
| --- | --- |
| `PhyWorks.material(id, JSON.stringify(data))` | Contact, density, penetration and effect parameters |
| `PhyWorks.projectile(ammoOrGunId, JSON.stringify(data))` | Mass, diameter, penetration and ricochet retention |
| `PhyWorks.ballistics(JSON.stringify(data))` | Ballistic limits and feature flags |
| `PhyWorks.destruction(profileId, JSON.stringify(data))` | Mesh selectors, tunnels, support bonds and general fracture |
| `PhyWorks.beforeImpact(id, callback)` | Bounded response adjustments on the server |
| `PhyWorks.afterImpact(id, callback)` | Observe the finalized hit and whether destruction was queued |
| `PhyWorks.performanceMode()` | Read the server performance policy |

Registration definitions are pending authoring inputs. They freeze at server
start, with precedence: builtins, Java, startup scripts, server scripts, datapack.
Reloading scripts updates pending definitions, not active materials, meshes,
collisions or damage profiles. Removed script entries clear at the next binding
reload. A world/server restart activates pending inputs.

Impact callbacks are runtime server behavior and are replaced when their script
scope reloads. Java code can use `ImpactHooks` directly. IDs must be resource-style
strings; each hook stage is capped at 64 listeners. Before callbacks can set
`resistanceScale(.1..10)`, `impulseScale(0..1)` and `destruction(boolean)`; they
cannot inject a client result, new energy, or arbitrary topology. Adjustments are
locked after the callback. A failed before callback rolls back its adjustments
and disables that listener. Failed after listeners are disabled. Keep callbacks
short: they run synchronously on the authoritative server thread.

Contact provides the server level, projectile UUID, ammo/gun IDs, ray hit,
velocity in m/s, thickness in m, and incoming joules. The after result includes
STOP/PENETRATE/RICOCHET, outgoing velocity, impulse and remaining energy. A queued
cut is asynchronous: `destructionQueued` does not assert that it has committed.

Performance mode has no script binding setter or client request. Operators use
`/phyworks performance NORMAL|ULTRA`. LookDev is display-only for that policy.
AssimpLoader's separate `AssimpCollision` binding configures CUBE/MESH, per-mesh
voxel sizes and inclusion/exclusion; PhyWorks consumes its frozen output.

`examples/kubejs/fracture.js` registers fixed wood and a loose prop using general
fracture settings. Its `activationEnergyJ` initiation threshold is separate from
the `minimumEnergyJ` cost floor for each accepted section. The same JSON fields
work in datapacks, Java registration, and KubeJS; see `dynamics-fracture.md`.
The example also includes `loads.collisionFracture`,
`minimumCollisionSpeedMps`, `collisionEnergyFraction`, and `blastCoupling`.
Contact loads require ULTRA and a general fracture policy; explosion coupling
uses a bounded radial game-work scale. These settings freeze with the profile,
so a script reload changes pending configuration for the next world/server
session rather than rebuilding active physical regions.
