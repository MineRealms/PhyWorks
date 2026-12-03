# Physics Verification

Environment: Windows 11 amd64, Java 17.0.18 (Forge) and Java 21.0.8 (NeoForge).
Dates: 2026-12-02 to 2026-12-03, Asia/Shanghai.
Latest evidence refresh: 2026-12-03 local. Runtime checks below distinguish
earlier foundation/dynamics evidence from the current fine-fixture and full-test
runs. NeoForge singleplayer/Iris checks pass; the two-client run has partial
phase evidence, not a completed final acceptance result.

## Passed

### Current Extension Checks

Both targets now pass **100 JUnit tests across 28 suites each**, with 0 failures,
0 errors and 0 skipped cases, including the final `buildAndCollect` run.
This includes native static meshes/material identity/cache sharing,
dynamic convex fragment contact and sleeping, off-center angular impulse,
material box exits, owned C++ solid JNI, packet codecs and glTF roundtrip.
New snapshot tests cover compression bounds/corruption, SavedData identity,
restored native revisions, fragment ordering, metadata consistency, memory caps
and progress-based transfer expiration.
Checks also cover surface UV/color projection, closed tunnel normals, asynchronous
damage candidates, installation rollback, callback reentrancy, local impact work
budgets/native parity, bounded support/plane fracture, recursive identities,
blast/contact work, replication expectations, impulse energy and ULTRA debris.
Debris tests include mass/linear-plus-angular kinetic budgets, recipe determinism,
packet corruption, local settings preservation and ground sleep across four
materials and five sizes. These are component tests, not graphical acceptance.

| Current Full Suite | Tests | Failures / Errors / Skips |
|---|---|---|
| Forge 1.20.1 | 100 | 0 / 0 / 0 |
| NeoForge 1.21.1 | 100 | 0 / 0 / 0 |

The actual TaCZ server test passes on Forge 1.20.1 and NeoForge 1.21.1:

```text
PHYWORKS_TACZ_PASS realBulletTick STOP/PENETRATE/RICOCHET, remaining-time multilayer continuation, no double charge
TACZ impacts=5, stopped=1, penetrated=3, ricochet=1
```

This checks transformed TaCZ classes, material energy loss and two ordered
wood/steel contacts in one tick. The adapter is injected after TaCZ's cancelable
event; explicit cancellation and damage to an intervening living entity have not
been exercised by this harness. It has no connected client.
The Assimp dedicated-server check verifies MESH and CUBE together, glass/steel
submesh rays, two instances sharing cooked data and complete instance removal.

CMake/CTest's recorded run at 19:44 passes both `geometry.queries` and
`impact.energy`. The native solid test checks a tapered
through hole, a closed-mesh roundtrip, unchanged neighboring material,
volume-conserving plane splits, rejected invalid operations and accumulated cuts.
A small Release sample of 32 cuts took 176,716 microseconds with 2188 final
triangles. This is not a server/client benchmark. Topology operations are
now attached to opt-in gameplay instances. `MeshDamageInstance` provides the
explicit background-job and owner-thread commit boundary.

The current Java/JNI geometry contract is **ABI 5**, and both new fine-fixture
server logs confirm it loaded. ABI 5 includes the local impact energy ledger;
the native impact test checks ledger bounds, complete cutter-volume work, local
glass damage and underfunded penetration. This bounded cohesive surface response
and the structural plane splitter are engineering approximations, not FEM or
experimentally calibrated bullet/material predictions.

The current `buildAndCollect` passes on both targets. Each `releaseNativeSmoke`
executes the packaged PhysX bindings and ABI 5 geometry from its release JAR and
reports `PHYWORKS_RELEASE_NATIVE_PASS` and `PHYWORKS_RELEASE_GEOMETRY_PASS`.
This verifies packaged native loading, not production-FML discovery.
The NeoForge Assimp bridge check was rerun after
triangle cache reference counting: shared source meshes stay resident until the
last instance is removed, then cookedMeshes and cookedTriangles both return to zero.
AssimpLoader's generated static meshes, replacement hook and per-mesh buffer
retirement compile and pass tests on both targets. Connected NeoForge/Iris
display and singleplayer checks are described below; Oculus is not yet exercised.

### Client Rendering and LookDev

At 22:33, the NeoForge 1.21.1 singleplayer client with Iris and
`ComplementaryRocket_Local` reports:

```text
PHYWORKS_CLIENT_CONTACT_PASS
PHYWORKS_CLIENT_DEBRIS_PASS received=1 movingSteps=5 retired=true topologyRevision=2
PHYWORKS_CLIENT_PASS modeSync=true effects=FULL/MINIMAL ultraDebrisMotion=true debrisLifetimeReduction=true damageSnapshot=true realTaCZFracture=true lookdev=true shaders=true
```

This exercises actual TaCZ projectile ticks, detached rotation/fall/terrain
contact, received damage replacement, NORMAL/ULTRA synchronization, local effect
reduction, moving cosmetic debris and immediate retirement with lifetime zero.
The authoritative topology revision remains unchanged by that local setting.
All five PhyWorks pages are registered and the Debug page opens without a model
project. The world and LookDev screenshots were inspected and are nonblank.
This does not verify editing/exporting every authoring field.

Evidence is under `run-client-smoke/dynamics-1.21.1/`: `logs/latest.log`,
`phyworks-client-result.json`, `screenshots/phyworks-client-scene.png`, and
`screenshots/phyworks-lookdev.png`. The earlier world contained heavily damaged
objects; the fixture driver now waits for `prepare()` before touching them.
Repeated cuts on a legacy revision also demonstrated a degenerate-triangle
rollback preserving the prior revision. Unlimited successful cutting is not
established by this run.

At 22:13, two distinct clients connected to the dedicated server. Session
`b8bf5823-8d7f-4235-b265-c41b53f56b2f` completed phases 1 and 2 on both clients:
the low-energy wood hole and actual 50 BMG wood fracture. Both decoded the same
revision-2 geometry hash `460955006`, fragment IDs 1 and 2, and four samples from
ordinary pose delivery. Sent debris recipe ticks, seeds and initial-state hashes
also matched. Client A used Iris/`ComplementaryRocket_Local`; B used vanilla
rendering. Both phase-2 screenshots visibly show detached wood pieces.

The final metal-can phase did not complete: its old assertion demanded two
pieces from a 2.45 kg metal shell which instead perforated and moved as one body.
The harness now distinguishes can-wall penetration/motion from brittle fracture
and additionally targets the fine glass bottle. That revised final phase was
not rerun; the user requested switching to one singleplayer client. There is no
`PHYWORKS_REPLICATION_PASS` claim. Full late-join, unload and complete final-phase
acceptance remain pending.

### Historical Foundation Baseline

This earlier baseline is retained as evidence of the original foundation. Its
eight-test counts and packaged artifacts do not replace the current 100-test
results or establish that a newly packaged ABI 5 JAR was loaded through FML.

| Check | Forge 1.20.1 / 47.1.3 | NeoForge 1.21.1 / 21.1.259 |
|---|---|---|
| buildAndCollect | Pass | Pass |
| Native JUnit + fixed-step tests | 8 tests, 0 failures | 8 tests, 0 failures |
| Packaged JAR native execution | Pass | Pass |
| Development dedicated-server startup | Pass | Pass |
| Server event tick integration | 80 ticks / 240 physics steps | 80 ticks / 240 physics steps |
| Terrain snapshot / dynamic contact | 324 terrain boxes + 1 dynamic box | 324 terrain boxes + 1 dynamic box |
| Final dynamic state | Sleeping, velocity zero | Sleeping, velocity zero |
| Native error count | 0 | 0 |
| Scene and SDK release on stop | Pass | Pass |

The standalone contact check settled a unit box at y=0.499999m. An upward
8 N*s impulse on the 2 kg body produced approximately 3.500325m/s after
three further physics steps, including gravity/damping.

The JUnit cases cover compound gaps and mesh-part identity, repeated queries,
nearest hits across more than ten collinear bodies, cross-world/stale handles,
thread confinement, independent scene lifetimes, kinematic motion, far-world
coordinates with a local origin, resource budgets, and bounded catch-up.

releaseNativeSmoke executes the release JAR's native resources and extracted
nested binding JAR without the development native JARs on its classpath.
This checks native packaging and ABI use; it does not test production FML
discovery of the release artifact.

The dedicated-server smoke also spawns the transient vanilla BlockDisplay,
checks its server-side position against the native body, then cleans it up.
There was no connected graphical client or screenshot, so rendered appearance
and client tracking are not established by that check.

## Evidence and Reproduction

### Current Metric Projectile Checks

`run-smoke/fine-forge/logs/latest.log` and
`run-smoke/fine-neoforge/logs/latest.log` both finish with:

```text
PHYWORKS_NORMAL_STOP_PASS realTaCZ=true shallowCraterM=0.019001899287104607 remainingSteel=true
PHYWORKS_FINE_PASS realTaCZ=true cases=5 nativeErrors=0
```

NeoForge completed at 21:26:50; Forge completed at 21:28:26 on 2026-12-03.
The first check fires an actual 9 mm TaCZ projectile at 200 m/s into the original
20 mm steel fixture in NORMAL mode. It confirms a finite crater while a ray still
hits steel rather than a through-hole. The five subsequent cases run in ULTRA:

| Fine Fixture / Actual Projectile | Forge Pieces / Revision | NeoForge Pieces / Revision |
|---|---|---|
| 66 mm drink can, 0.11 mm wall / 9 mm at 400 m/s | 1 / 2 | 1 / 2 |
| 40 x 20 x 1000 mm pine slat / 5.56 at 920 m/s | 2 / 2 | 2 / 3 |
| 280 x 350 mm glass pane, 3 mm thick / 9 mm at 400 m/s | 18 / 3 | 17 / 2 |
| 250 x 250 mm steel coupon, 1 mm thick / .50 BMG at 850 m/s | 3 / 1 | 3 / 1 |
| 55 x 190 mm bottle, 2 mm glass wall / .50 BMG at 850 m/s | 31 / 2 | 31 / 2 |

The harness requires real TaCZ hits and committed damage revisions, checks both
can-wall openings against the saved geometry, requires the configured minimum
number of server bodies, bounds linear/angular velocity, and rejects native
errors. A single can body means release of the pierced shell, not a claim that
9 mm shatters a can into multiple pieces. The street lamp is a registered asset
but is not fired upon in this five-case harness. Counts above are observed run
outcomes, not calibrated material predictions or a determinism guarantee.

Mass uses closed material volume times density; hollow air is excluded. The
14 g can and millimetre walls test realistic scale conventions, but those facts
alone do not establish realistic damage. This run does not measure FPS, client
rendering, exact cross-client trajectories or long-term settling.

### Structural Dynamics and Scripts

Earlier same-day dedicated runs in `run-smoke/dynamics-1.20.1/logs/latest.log`
and `run-smoke/dynamics-1.21.1/logs/latest.log` contain:

```text
PHYWORKS_DYNAMICS_PROJECTILE_PASS realTaCZ=true lowEnergyHole=true highEnergyFracture=true recursiveHit=true gravity=true
PHYWORKS_DYNAMICS_BLAST_PASS vanillaExplosion=true
PHYWORKS_DYNAMICS_CONTACT_PASS releasedWithZeroImpulse=true gravityDrop=true
PHYWORKS_DYNAMICS_PASS realTaCZ=true recursiveHit=true gravity=true blast=true contactFracture=true nativeErrors=0
```

These establish a bounded server pipeline for detachment, later hits on moving
fragments, gravity, explosion loads and collision fracture. Earlier detached-pose
restore runs are retained in Forge `2026-12-03-2.log.gz` and NeoForge
`2026-12-03-3.log.gz` in those directories: both report revision 2, four restored
poses, stable IDs, saved motion and zero native errors. They predate the latest
local-impact model changes, so a current-version restart acceptance run
remains useful; no connected-client display follows from those restore logs.

The KubeJS dedicated runs in `run-smoke/kubejs-1.20.1` and
`run-smoke/kubejs-1.21.1` record `PHYWORKS_KUBEJS_PASS before=5 after=5
activeScriptMaterial=true` alongside real TaCZ response checks. Script hooks and
the configured material execute on both loaders. Interactive LookDev pack export
is a separate pending check.

### Gameplay Damage and Restart

The dedicated-server create/restore pair passes with actual TaCZ bullets on both
Forge 1.20.1 and NeoForge 1.21.1. Create commits two holes on one Showcase sphere,
checks that another shot through the first hole adds no hit/energy charge, and
saves the world. Restore starts another JVM using that same world and verifies
revision 2, both empty ray paths and the stable instance/source identity.

```text
PHYWORKS_DAMAGE_CREATE_PASS actualTaCZ=true revision=2 realOpenings=2 ... compressedBytes=17839
PHYWORKS_DAMAGE_RESTORE_PASS revision=2 openings=2 sourceFingerprintAndInstanceIdMatch=true
```

The damaged region ends with 436 collision triangles in these runs. Snapshots are
compressed off-thread, stored through vanilla SavedData and reconstructed without
replaying the cut history. This is a small deterministic collision/persistence
check, not a network throughput or client rendering benchmark. The new runServer
gate requires the phase-specific success marker and rejects any damage FAIL marker.

- versions/<target>/build/test-results/test/TEST-*.xml
- versions/<target>/build/reports/tests/test/index.html
- run-smoke/1.20.1/logs/latest.log: PHYWORKS_SMOKE_PASS and PHYWORKS_SERVER_TICK_PASS
- run-smoke/1.21.1/logs/latest.log: the same two markers
- build/distributions/: both 0.1.0 release JARs
- run-smoke/<version>/logs/: create/restore damage markers (latest.log or rotated log)
- run-smoke/fine-forge/logs/latest.log and fine-neoforge/logs/latest.log: current NORMAL stop and five fine-fixture passes
- run-smoke/dynamics-<version>/logs/: earlier projectile, gravity, blast, contact and detached-pose restore markers
- native/phyworks_geometry/build/Testing/Temporary/LastTest.log: recorded native query/solid and impact-energy checks

Generated logs, test worlds, build outputs, and downloaded API metadata
are ignored by Git. The selected CC0 reference models are tracked under
`examples/cc0-reference/`. Reproduction commands and required test-directory setup
are documented in README.md.
Each smoke mode overwrites latest.log; previous runs are retained in the rotated
logs. A later Assimp smoke log therefore need not contain the earlier TaCZ marker.

## Remaining Acceptance and Limits

- Complete two-client topology/pose/ejecta acceptance and late-join visuals.
  Phases 1/2 and the NeoForge Iris/vanilla screenshots passed; the revised final
  phase, Oculus display and shader switching/reload remain unverified.
- Production FML release-JAR discovery/loading. ABI 5 packaging and native
  execution already pass the fresh `buildAndCollect` checks on both targets.
- Linux/macOS runtime. Their native artifacts are packaged only.
- PhysicsMod shared-SDK coexistence. Its presence currently disables the scene.
- RigWorks physics-component import, moving-body player collision, complex
  cross-mesh joints and broad production-world terrain/contact coverage. Bounded
  plane fracture and detached-pose persistence are already implemented and tested
  as described above; arbitrary stress-network fracture is not.
- Client texture seams, interactive LookDev/exported-pack acceptance, unload,
  resource reload and shader-pack switching behavior in the full visual workflow.
- Dedicated shader dust/flash volumes, dynamic-light effects and sustained
  shooting/debris performance measurements. Current ULTRA faceted debris uses
  the ordinary entity shader pipeline and bounded vanilla dust/heat accents;
  the NeoForge rendering and local-lifetime path was exercised above.
- True FEM, plastic metal deformation, unrestricted crack propagation and
  experimentally calibrated terminal ballistics. Current local damage and
  structural splitting are bounded engineering approximations.

These are functional checks of a small scene, not throughput or FPS benchmarks.
