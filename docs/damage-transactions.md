# Mesh Damage Transactions

`geometry.MeshDamageInstance` is an engine-neutral, per-instance/per-material
damage primitive. It is independent of TaCZ, levels and AssimpLoader. Gameplay,
persistence and replication explicitly adopt its revisions. The optional Assimp
adapter now does this for enabled destruction profiles; see `destruction-profiles.md`.

## Lifetime

1. Create `SurfaceMesh` with model-local positions, outward triangle winding,
   optional normal/UV0/color arrays and a frozen source fingerprint.
2. Create `MeshDamageInstance(fingerprint, source, revisionLimit)` on its owner
   thread. This performs no native allocation or cooking.
3. Call `request(expectedRevision, cut, boundedWorkerExecutor)`. Busy instances,
   stale revisions, exhausted limits and rejected queues return false. Retain
   authoritative commands for retry in the gameplay layer.
4. The worker creates a resident source BVH and solid on first use. Subsequent
   jobs use native copy-on-write candidates. It prepares tapered subtraction,
   attribute transfer, a query BVH and a bounded compressed snapshot before
   publishing a ready result. `restore(revision, encoded, executor)` reconstructs
   saved topology directly, validating the solid's volume before commit.
5. Between physics steps, call `commitReady(install)` on the owner thread. The
   callback prepares collision/render/save/network data before retiring the
   previous collider. Throwing rejects the candidate and preserves old geometry.
6. After commit, `snapshot()` and `exit()` refer to the same revision. Before
   first damage, `exit()` returns NaN so callers use their shared source query.
7. Close on unload. In-flight work releases its own resources on completion;
   unloading does not wait for a Boolean operation.

The install callback owns rollback for external side effects. This primitive
cannot retract sent packets or arbitrary script mutations. Publish after validation.
Installation callbacks cannot reenter commit, close the instance, or admit another
cut before the candidate is committed. This prevents jobs reading stale geometry.

## Attributes and Budgets

ABI 3 adds nearest-surface projection to the C++ BVH, in batches of at most 8192
points. Barycentric weights interpolate source UV/color; normal preference and
stable triangle index resolve coincident-surface ties. Tunnel faces use geometric
normals into the hole. Exterior faces use the nearest matching source face and
interpolated original normals. One projector owns one material region, preventing
cross-material attribute bleed. Triangle soup retains hard normals and UV borders.

Complex coplanar UV seams still require visual verification. Nearest-face
projection is an approximation and cannot guarantee exact atlas preservation for
every asset. Source-provenance attributes are a possible future improvement.

Solids are capped at 250000 triangles. The caller provides a globally bounded
worker queue and budgets active instances, snapshot bytes and network transfer.
Open or inconsistently oriented meshes are rejected; author a closed solid for
thin sheets. PhysX triangle caches now release their cooked mesh and query BVH
when the last user is removed, while retaining data shared by other instances.

## Verification

On 2026-12-03, CTest and 31 Java tests per version passed with no skips. Transaction
tests perform two CSG cuts and install their meshes into real PhysX scenes. Rays
pass through holes while neighboring material remains. Other checks cover delayed
commit, installation rollback, stale revisions, queue rejection, open-mesh failure,
unload during queued work, UV/color transfer, tunnel normals and solid roundtrip.

Dedicated-server tests also perforate real Assimp instances with TaCZ, save and
restart the same world on both loaders. Connected-client rendering, multiplayer
topology delivery and automatic structural fracture remain separate acceptance gates.
