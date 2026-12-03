# Local impact work and metric props

## Representations and units

One Minecraft block is treated as one metre. Material density is kg/m3,
projectile mass is kg (JSON authoring uses grams), velocity is m/s, work is J,
strength is MPa and cohesive toughness is J/m2. Mass comes from the oriented
closed material volume, including inward-facing cavity walls. An empty 66 mm
drink can therefore weighs about 14 g in the fine fixture set; it is not a
solid cylinder of aluminium. Incorrect authored scale or closed volume cannot
be corrected by selecting a different gun preset.

AssimpLoader owns source meshes, material assignment and frozen player cubes.
PhyWorks owns material response, native local damage, structural pieces and
replication. Fitted cubes are for player contact; bullet queries use the actual
damaged mesh. Moving rigid contact currently uses convex hulls, which can bridge
a hollow interior. Per-mesh material assignment supports different responses
within one asset, but arbitrary joints between different meshes are not yet
solved: the street-lamp glass is not a bonded child of the steel tube.

## Work ledger

The plate model first decides STOP, penetration or ricochet from projectile
parameters, path thickness and material resistance. `ImpactPlans` partitions
35% of this plate resistance into effective plastic removal work; this explicit
game coefficient avoids charging the full empirical plate resistance again as
both plastic yield and cohesive damage. It is not a measured plastic fraction.

For a live dynamic body, a limited impulse first pays its increase in rigid
kinetic energy, including the contact lever and principal inertia. Immediate
velocity updates ensure another bullet in the same tick sees the changed
motion. The remaining lost projectile energy enters the local C++ kernel:

```
geometryWork + cohesiveWork + ejectaEnergy + heatEnergy + structuralEnergy
    <= incomingProjectileEnergy - outgoingProjectileEnergy - rigidKineticWork
```

A fixed 32-cell radial cohesive approximation resolves the contact core and
logarithmic surrounding rings. Failed cells consume tensile opening work and
fracture energy. This is a bounded axisymmetric approximation, not FEM, a stress
wave calculation, a wood grain model or a calibrated failure criterion.

The stopped crater is a paid cone. Its final widened radius reduces affordable
depth. A penetrating cutter is a narrow cylinder and a separately paid exit
frustum; an underfunded plan cannot force a through hole. Native cutter padding
scales with length so that a tiny wall or stopped crater is not extended by an
arbitrary 2 mm. Cutter geometry is bounded by the profile radius and mesh budget.

Only the explicitly returned structural work can fund additional sections and
separation. Failed local material does not automatically break an entire object:
the remaining cross section and configured toughness must still be paid.
Unspent work is not accumulated in a global fatigue counter across unrelated
hits. Committed holes retain geometric weakening. A loose prop may receive rigid
motion without satisfying the local crack condition; that case cannot split it.
For thin plates, the first failure plane cuts across the face rather than
peeling an entire parallel layer.

## Ejecta, rims and heat

ULTRA sends a small seeded debris recipe after a successful solid commit. Its
mass is capped by the volume actually removed from the current finite solid,
including old holes and clipped edges. Kinetic work is reduced with clipped
mass. A rejected or stale topology job cannot emit its planned removed material.
Ejecta does not depend on creation of a large rigid fragment: ordinary holes
and shallow stopped craters can emit it. SOFT/NONE materials omit rigid spall.
See [ultra-debris.md](ultra-debris.md) for server/client budgets and local settings.

Metal can displace a bounded part of removed volume into a closed raised rim.
The rim is native geometry, included in subsequent rays, snapshots and saves.
Tiny or over-budget rims are omitted. This approximates a burr, not a resolved
plastic stress field. Heat uses the same ledger and material heat capacity.
Temperature is capped at melting onset; latent heat, liquid flow and a molten
fraction are not implemented. Sparks are gated by this response, rather than
being proof that metal melted.

NORMAL retains the basic work ledger and rigid contact at reduced budgets.
Stopped projectiles use their funded crater depth in both modes. NORMAL uses
a narrow funded bore for penetration and omits the detailed exit spall and rim.
ULTRA enables detailed local crater/spall/rim geometry, cosmetic rigid ejecta,
more structural pieces and contact-triggered recursive fracture. Only the server
selects the mode; clients can reduce cosmetic lifetime/count/steps without
changing gameplay. Structural fragment poses remain server authoritative.

## Configuration

`data/<namespace>/phyworks_materials/<id>.json` accepts:

```json
{
  "densityKgM3": 2500,
  "yieldStrengthMPa": 50,
  "damage": {
    "kind": "GLASS",
    "tensileStrengthMPa": 40,
    "fractureEnergyJm2": 8,
    "specificHeatJkgK": 800,
    "meltingKelvin": 1700
  }
}
```

Kinds are `SOFT`, `WOOD`, `STONE`, `GLASS`, `METAL`. These fields are also
available in LookDev Materials and the existing Java/KubeJS material registration
JSON. Values and profiles freeze at server/world start. Resource reload does not
replace server collision or current damage; restart to apply edited definitions.

Gun/ammo overrides supply mass, diameter, penetration factor and ricochet
retention. TaCZ's entity armour-ignore percentage is not a physical steel
penetration factor and is not silently converted. Define an explicit override
for armour-piercing ammunition. Explosive TaCZ projectiles retain their native
explosion path; explosions using the vanilla Detonate event can load enabled
PhyWorks profiles through `blastCoupling`. This is a radius-based game-work
model, not an explosive pressure/chemistry solver.

## Fine fixtures

AssimpShowcase provides `assimploader:showcase_physics_fine_<suffix>`:

| Suffix | Actual dimensions | Approximate mass |
| --- | --- | --- |
| `drink_can` | 66 mm diameter, 122 mm high, 0.11 mm wall | 0.014 kg |
| `pine_slat` | 40 x 20 x 1000 mm | 0.56 kg at 700 kg/m3 |
| `glass_pane` | 280 x 3 x 350 mm | 0.735 kg |
| `steel_plate` | 250 x 1 x 250 mm | 0.491 kg |
| `glass_bottle` | 55 mm diameter, 190 mm high, 2 mm wall | 0.155 kg |
| `street_lamp` | 2.97 m high, 60 mm tube with 2 mm wall | steel 11.45 kg + glass 0.205 kg |

The thin empty can loses only a small part of a penetrating bullet's energy.
A large incoming energy does not imply that all that energy was deposited in
the can. An empty prop need not explode simply because the gun is large.
The older large `physics_wood_column` is an explicitly weakened demonstration
section (70 J/m2 structural cut work and a 50 J initiation gate), not an intact
640 mm timber benchmark. Its settings were retuned for the new structural-work
remainder. The fine pine slat uses its own 250 J/m2 profile.

Opt-in real TaCZ integration check, in an isolated server directory containing
an accepted `eula.txt` and loopback server configuration:

```powershell
.\gradlew.bat :1.21.1-neoforge:runServer -PwithAssimpLoader -PwithTacz -PserverFineSmoke -PserverGameDir=run-smoke/fine-neoforge --offline --console=plain
```

Require `PHYWORKS_FINE_PASS` and no `PHYWORKS_FINE_FAIL`. Forge uses the
`:1.20.1-forge:` target and a separate `run-smoke/fine-forge` directory.
The check first requires a real stopped 9 mm projectile in NORMAL to leave a
shallow crater with steel still blocking its axis. The can check also ray-tests
all saved source-space components to prove both walls are open; a revision
increment alone is insufficient.
The singleplayer client smoke leaves six untouched fine fixtures in a second
row at z=4 alongside the older large examples.
