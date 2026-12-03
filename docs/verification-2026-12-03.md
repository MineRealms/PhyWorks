# PhysX Foundation Verification

Environment: Windows 11 amd64, Java 17.0.18 (Forge) and Java 21.0.8 (NeoForge).
Dates: 2026-12-02 to 2026-12-03, Asia/Shanghai.

## Passed

### Current Extension Checks

Both targets now pass 31 JUnit tests with 0 failures, 0 errors and 0 skipped
cases. This includes native static meshes/material identity/cache sharing,
dynamic convex fragment contact and sleeping, off-center angular impulse,
material box exits, owned C++ solid JNI, packet codecs and glTF roundtrip.
New snapshot tests cover compression bounds/corruption, SavedData identity,
restored native revisions, fragment ordering, metadata consistency, memory caps
and progress-based transfer expiration.
New checks cover surface UV/color projection, closed tunnel normals, asynchronous
damage candidates, installation rollback and callback reentrancy protection.
`buildAndCollect` and release-native checks pass on both targets.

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

CMake/CTest passes for the owned C++ ABI 3. The native solid test checks a tapered
through hole, a closed-mesh roundtrip, unchanged neighboring material,
volume-conserving plane splits, rejected invalid operations and accumulated cuts.
A small Release sample of 32 cuts took 177,379 microseconds with 2188 final
triangles. This is not a server/client benchmark. Topology operations are
now attached to opt-in gameplay instances. `MeshDamageInstance` provides the
explicit background-job and owner-thread commit boundary.

After the attribute/transaction changes, both releaseNativeSmoke targets load ABI 3
from their packaged artifacts. The NeoForge Assimp bridge check was rerun after
triangle cache reference counting: shared source meshes stay resident until the
last instance is removed, then cookedMeshes and cookedTriangles both return to zero.
AssimpLoader's generated static meshes, replacement hook and per-mesh buffer
retirement compile and pass tests on both targets; shader-pack visuals have not
been exercised in a connected client.

### Foundation Baseline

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

Generated logs, test worlds, build outputs, and downloaded reference sources
are ignored by Git. Reproduction commands and required test-directory setup
are documented in README.md.
Each smoke mode overwrites latest.log; previous runs are retained in the rotated
logs. A later Assimp smoke log therefore need not contain the earlier TaCZ marker.

## Not Yet Verified or Implemented

- Graphical client, Iris/Oculus, connected multiplayer, production FML JAR loading.
- Linux/macOS runtime. Their native artifacts are packaged only.
- PhysicsMod shared-SDK coexistence. Its presence currently disables the scene.
- RigWorks physics-component import, moving-body player collision, production
  terrain updates, structural fracture and persistent detached fragments.
- Client visuals/texture seams and multiplayer delivery of implemented damage snapshots.
- LookDev GUI export and KubeJS script execution in an interactive game. Their
  shared Java/configuration/geometry paths compile and have component tests.
- Shader-enhanced dust/flash, Iris/Oculus visuals and sustained shooting/debris
  performance. Current impact effects use bounded vanilla particles only.

These are functional checks of a small scene, not throughput or FPS benchmarks.
