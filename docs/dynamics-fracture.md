# Mesh fracture and rigid fragments

PhyWorks separates three representations: frozen fitted cubes for player
collision, the current damaged mesh for bullet entry/exit queries, and simplified
convex hulls for moving rigid-body contact. A visible hole therefore remains a
hole to a bullet, even though the rigid contact hull may bridge that cavity.
MESH mode and an enabled destruction profile are required for mesh fracture.

## Profile

Use a server datapack entry at
`data/<namespace>/phyworks_destruction/<profile-path>.json`. Its resource ID must
match the AssimpLoader collision profile, rather than the block registry ID.

```json
{
  "enabled": true,
  "meshes": ["Wood*"],
  "minDepositedEnergyJ": 1,
  "entryScale": 1,
  "exitScale": 4,
  "maxRadiusM": 0.2,
  "fracture": {
    "anchored": true,
    "toughnessJm2": 1000,
    "minimumEnergyJ": 90,
    "activationEnergyJ": 350,
    "minVolumeM3": 0.000001,
    "maxPieces": 8,
    "maxGeneration": 4,
    "separationEnergyFraction": 0.05
  },
  "loads": {
    "collisionFracture": true,
    "minimumCollisionSpeedMps": 1,
    "collisionEnergyFraction": 0.15,
    "blastCoupling": 0.25
  }
}
```

| Field | Meaning and limits |
| --- | --- |
| `anchored` | Keep the lower first section fixed. When false, the first admitted impact releases the whole mesh as a rigid component even if there is insufficient energy to split it. Default true. |
| `toughnessJm2` | Work per square meter of a newly cut section; greater than 0 and at most 1e9. Default 1000. |
| `minimumEnergyJ` | Minimum work charged for each accepted split; 0 to 1e9. Default 90. |
| `activationEnergyJ` | Initiation threshold for an anchored structure or an already detached component; at least `minimumEnergyJ`, at most 1e9. Defaults to `minimumEnergyJ`. This threshold does not itself consume energy. |
| `minVolumeM3` | Reject split children below this volume; 1e-10 to 100. Default 1e-6. |
| `maxPieces` | Maximum output pieces in one impact transaction; 2 to 16, further limited by mode and remaining region capacity. Default 8. |
| `maxGeneration` | Maximum fragment generation; 1 to 8. Initial detached pieces have generation 1. Default 4. |
| `separationEnergyFraction` | Maximum fraction of this hit's deposited energy available for extra separating motion; 0 to 0.25. Default 0.05. |

The table describes game approximations. Built-in wood, metal, concrete and
glass presets and the example numbers are representative defaults, not measured
ballistic or engineering properties. Assign materials per source mesh/material
in the collision profile. The hit region supplies density, contact properties,
penetration response and effects. Author different fracture profiles when the
structures need different failure behavior.

## Impact and failure

The server resolves projectile velocity, mass, diameter, material thickness,
energy loss, ricochet and momentum transfer. The generic destruction adapter
receives deposited energy and contact impulse; it does not depend on TaCZ types.
A penetrating impact can cut a tapered tunnel. STOP can also load a fracture
policy. Ricochet does not schedule a topology fracture. An accepted impact is
queued for bounded background geometry work; a queued job is not a committed
revision.

For the anchored mesh, each admitted hit uses its own available structural work.
Unspent work is not globally accumulated across unrelated impacts. Committed
holes retain geometric weakening. Once initiation is reached, an oblique plane near the contact separates the
lower anchor from released material. Additional planes split the largest
released piece while work and piece budgets remain. Each accepted section costs
`max(minimumEnergyJ, sectionArea * toughnessJm2)`; both children must satisfy the
volume limit. A detached component uses the
energy of its current hit for further fracture, without accumulating a separate
damage-energy history for that component.

For an unanchored profile, the first admitted impact can release the object
without creating several pieces. Higher deposited energy can fund more splits.
Thus a low-energy hit can knock a loose prop while a stronger hit can break it
apart. The profile's admission threshold, mass and toughness still control the
result; firing a particular gun does not guarantee destruction.

Each fragment receives density-derived mass and a computed center of mass. The
impact impulse is distributed by volume. Optional separating impulses have zero
net added momentum and are bounded by the available separation-energy budget,
including translational and angular work. This is a native plane-cut and rigid
body approximation. It does not implement finite-element stress, wood grain,
resolved plastic denting, pressure waves, or arbitrary material bonding across meshes.
ULTRA local crater, exit spall, rim and work-ledger details are documented in
[ultra-local-damage.md](ultra-local-damage.md).

## Contact and explosion loads

The optional `loads` object enables non-projectile responses through the same
server fracture queue. It requires an enabled general `fracture` policy.

| Field | Meaning and limits |
| --- | --- |
| `collisionFracture` | Allow an existing detached fragment to split after a sufficiently strong collision in ULTRA. Default false. |
| `minimumCollisionSpeedMps` | Minimum approaching contact-point speed; 0.1 to 1000 m/s. Default 1. |
| `collisionEnergyFraction` | Fraction of the conservative contact work budget admitted to fracture; 0 to 1. Default 0.15. |
| `blastCoupling` | Per-profile fraction coupling the radial game-blast scale to this region; 0 to 1. Zero disables it. Default 0. |

ULTRA contact reporting copies the actual PhysX contact point, normal and native
impulse after each completed fixed substep. Contact-point approach speed is
approximated from centers of mass and linear/angular motion sampled before the
substep. It is not the solver's exact contact pre-velocity or a measurement of
dissipated energy. The normal-work budget is capped by both normal impulse work
and normal relative kinetic energy, reduced for restitution, then multiplied by
`collisionEnergyFraction`. When two managed fragments meet, their candidate
energy budgets share that work.

A resting support impulse alone cannot trigger fracture: positive approach
speed must pass the configured threshold and work must reach the profile's
initiation threshold. New pieces have a two-tick grace period and a piece has
a ten-tick contact-load cooldown. Contacts containing a kinematic body currently
have no available pre-substep approach-speed estimate and do not generate work.
Native collection examines at most 512 pairs and copies at most 256 contact
points per advance. The fixed 1 MiB PhysX report stream can overflow before Java
collection; native overflow is logged and can omit reports. The bridge admits
at most 16 contact fracture loads per server tick, deduplicating each body pair
within a fixed substep. Ordinary rigid contact still occurs in NORMAL; its
contact reports do not trigger recursive fracture.

The server's vanilla `ExplosionEvent.Detonate` adapter also covers TaCZ
explosions that use this event path. It uses `1000 * radius^3` joules as an
author-controlled game-work scale, with radius capped to 32 blocks and reach
equal to twice that radius. This scale is not an explosive yield or a measured
pressure model. Each visible region receives a weight based on its projected
area, squared radial falloff and `blastCoupling`. Ray/block checks reject
occluded candidates. Weights are normalized when necessary so one explosion
does not allocate more than its nominal budget across regions.

Of each coupled allocation, 75% is available to the fracture load and 25% bounds
radial impulse energy. The minimum possible released mass conservatively caps
the impulse before output masses are known. Existing moving pieces accept
their impulse; ULTRA may also split them. Initial anchored meshes can fracture
in either mode within the mode's piece limit. At most 128 visible regions are
considered per explosion. Opted-in owner blocks are removed from vanilla's
affected-block removal list so the physics owner and persistent fragment
identity survive; other explosion behavior continues through the normal event.
These bounds and formulas describe the implementation, not a runtime validation
claim for a particular explosive, TaCZ ammo pack, or shader.

## Recursion and synchronization

NORMAL admits up to four pieces per general-fracture impact. Detached pieces
remain physical and can receive holes and impulses, but do not split into
children. ULTRA admits up to sixteen and enables further fracture of a detached
piece within its generation, volume, energy and region budgets. Authored
`support` is a separate single-bond path; `fracture` takes precedence if both are
present. Switching modes does not rebuild source collision assets or reset
existing motion.

Each live fragment has a positive ID, parent ID and generation. ID 0 denotes the
original anchored component. A recursive split replaces its parent with new
child IDs. Their initial poses and velocities inherit the parent's rigid motion;
the new impact adds its response. The server owns this identity and topology.
New-piece impulse work is additionally limited using the actual PhysX mass and
principal inertia. This prevents a hollow/concave fragment's convex contact
approximation from receiving more kinetic work than its solid-based allocation.
Clients receive compressed geometry revisions and per-ID absolute poses,
velocities and sleep state, cache render buffers, and interpolate. Clients do
not independently run authoritative CSG or PhysX from a random seed.

Damage is stored through vanilla SavedData in each dimension's
`data/phyworks_mesh_damage.dat`: instance ID, source fingerprint, mesh part,
revision, compressed anchor/fragment geometry, accumulated energy, and per-ID
poses with linear/angular velocity and sleep state. Restore uses that data
instead of replaying every bullet. Changing a source fingerprint on restart
quarantines incompatible old damage. Resource reload does not reset this
authoritative state. Profile changes activate on a world/server restart.

## Bounds

- At most 32 live fragments per damaged mesh region; at most 16 outputs per
  impact before mode/profile limits.
- At most 8 generations, with smaller configured limits respected.
- Snapshot compression is bounded to 8 MiB and decoded geometry to 64 MiB.
- Active damage geometry is bounded to 128 MiB per dimension; client damage
  surfaces are bounded to 64 MiB and 128 mesh regions.
- Saved damage is bounded to 2048 region entries and 64 MiB of compressed data.
- Terrain contact uses up to 256 shared 4 m cells, each with at most 512 boxes,
  refreshed incrementally from loaded vanilla collision shapes.
- A fragment stops simulation at unloaded terrain or beyond 64 m from its owner.
  Its lifetime and tracking remain tied to the owner block/chunk. Removing that
  owner removes its damage and fragments.

These limits prevent unbounded fracture jobs, geometry, networking and chunk
loading. Fitted player cubes remain frozen and do not follow moving fragments.
Rigid contact uses a single convex approximation per fragment; disconnected or
concave geometry may therefore contact as a larger solid. Runtime multiplayer,
restart and shader evidence must be checked separately from source behavior and
unit tests; see `verification-2026-12-03.md` for the current verified scope.
