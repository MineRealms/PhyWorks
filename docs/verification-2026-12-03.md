# PhysX Foundation Verification

Environment: Windows 11 amd64, Java 17.0.18 (Forge) and Java 21.0.8 (NeoForge).
Dates: 2026-12-02 to 2026-12-03, Asia/Shanghai.

## Passed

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

- versions/<target>/build/test-results/test/TEST-*.xml
- versions/<target>/build/reports/tests/test/index.html
- run-smoke/1.20.1/logs/latest.log: PHYWORKS_SMOKE_PASS and PHYWORKS_SERVER_TICK_PASS
- run-smoke/1.21.1/logs/latest.log: the same two markers
- build/distributions/: both 0.1.0 release JARs

Generated logs, test worlds, build outputs, and downloaded reference sources
are ignored by Git. Reproduction commands and required test-directory setup
are documented in README.md.

## Not Yet Verified or Implemented

- Graphical client, Iris/Oculus, connected multiplayer, production FML JAR loading.
- Linux/macOS runtime. Their native artifacts are packaged only.
- PhysicsMod shared-SDK coexistence. Its presence currently disables the scene.
- AssimpLoader/Showcase and RigWorks integration, player collision, production
  terrain updates, JSON/KubeJS profiles, persistent bodies, TACZ, penetration,
  fracture assets and destruction synchronization.

These are functional checks of a small scene, not throughput or FPS benchmarks.
