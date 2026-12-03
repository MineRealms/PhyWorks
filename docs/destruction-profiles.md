# Mesh Destruction Profiles

Destruction is opt-in, per Assimp collision profile, and currently requires
`physicsMode: "MESH"` and a consistently oriented, closed source solid. CUBE mode
keeps its simple collision/ballistic behavior. Thin/open surfaces remain valid
static colliders but need an authored thickness/solid before Boolean destruction.

For a collision profile `example:props/wood_column`, add
`data/example/phyworks_destruction/props/wood_column.json` to the server datapack:

```json
{
  "enabled": true,
  "meshes": ["Wood*"],
  "minDepositedEnergyJ": 1,
  "entryScale": 1,
  "exitScale": 4,
  "maxRadiusM": 0.25,
  "segments": 16,
  "maxRevisions": 256,
  "maxPendingCuts": 16
}
```

Mesh selectors use case-sensitive `*` globs. Unselected meshes remain intact.
The entry radius is half the projectile diameter times `entryScale`, clamped to
1 mm through `maxRadiusM`. The exit radius multiplies that by
`1 + material.spallFactor * exitScale`, with the same upper cap. These are authored
geometric approximations; they are not a finite-element fracture prediction.
Only penetrating hits meeting the deposited-energy threshold enqueue a cut.
Existing holes no longer consume projectile energy on a subsequent clear ray.

| Field | Allowed range |
|---|---|
| meshes | 1-64 selectors, each 1-256 characters |
| minDepositedEnergyJ | 0-1e9 J |
| entryScale | 0.1-100 |
| exitScale | 0-100 |
| maxRadiusM | 0.001-1 m |
| segments | 8-64 integer |
| maxRevisions | 1-4096 integer |
| maxPendingCuts | 1-64 integer per material region |

## Java and KubeJS

Java startup callers can register either a `DestructionProfiles.Policy` or a JSON
string through `DestructionProfiles.register(profileId, policyOrJson)`.
KubeJS startup scripts use the same registry and validation:

```javascript
const DestructionProfiles = Java.loadClass(
  'cn.minerealms.phyworks.minecraft.DestructionProfiles'
)
DestructionProfiles.register('example:props/wood_column', JSON.stringify({
  enabled: true,
  meshes: ['Wood*'],
  entryScale: 1,
  exitScale: 4,
  maxRevisions: 256
}))
```

Datapacks override Java/script registrations at the next server start. Rules,
materials and source colliders remain frozen throughout that server session.
`/reload` and client resource reload do not regenerate active geometry. Singleplayer
refreshes on world re-entry. Script execution itself still needs interactive KubeJS
acceptance on each supported version.

LookDev's PhyWorks **Destruction** panel edits the same fields. Its physics datapack
and package exports include the policy under the collision profile ID. Export
rejects enabled destruction in CUBE mode. GUI export still needs client acceptance.

## State, Save and Network Ownership

AssimpLoader persists a stable UUID in the model BlockEntity's ordinary NBT.
PhyWorks stores committed damage in each dimension's vanilla SavedData file
`data/phyworks_mesh_damage.dat`, separate from frozen source-collider assets.
Each entry includes position, stable instance UUID, profile, source fingerprint,
material-region identity, revision and a compressed topology/attribute snapshot.
A replacement object at the same position receives a different UUID. A changed
source fingerprint quarantines the old saved damage and logs the mismatch.
Removing/replacing a loaded owner removes its saved damage; chunk unload retains it.

CSG, attribute projection and compression run on a bounded worker. The server
installs a completed native collider between physics steps, then saves/publishes
that revision. Failed candidates retain the preceding geometry. Only committed
revisions are durable: queued/in-flight cuts can be lost on chunk unload or server
stop; this version does not journal admitted impact commands.

Tracking clients receive server snapshots in 24 KiB fragments, with four fragments
per dimension/tick and at most one per player/tick. Delivery rotates players and
periodically refreshes completed snapshots. Client assembly and decompression are
bounded; no client reruns CSG or material decisions. Render buffers rebuild only
when topology or the visual source scene changes. Unload/dimension change releases
generated meshes and both ordinary and shader-compatible buffer caches.

| Budget | Current cap |
|---|---|
| Source/active damage regions | 128 per dimension |
| Damage worker | 1 running, 8 waiting jobs |
| Admissions / commits | 2 / 2 per dimension/tick |
| Compressed revision | 8 MiB |
| Saved damage | 2048 regions / 64 MiB per dimension |
| Active source / revision arrays | 64 / 128 MiB per dimension |
| Client assembly | 8 transfers / 32 MiB, 15 s without progress |
| Client generated surfaces | 128 regions / 64 MiB |

## Verification Boundary

On both Forge 1.20.1 and NeoForge 1.21.1, isolated dedicated-server runs tick real
TaCZ bullets through a Showcase sphere, commit two separate holes, verify empty
hole rays and intact neighboring material, stop/save, then restart the same world
and verify both holes and their revision/UUID again. This proves gameplay collider
replacement and ordinary disk persistence in those runs.

Connected-client textures, late join, two-player synchronization and Iris/Oculus
rendering remain unverified. Player movement still uses the original frozen fitted
cubes; bullet holes do not yet remove those cubes. Structural support, detached
fragments, dynamic fragment persistence and shader dust/flash remain separate work.
