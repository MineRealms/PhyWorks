# ULTRA impact ejecta

ULTRA sends tiny three-dimensional wood splinters, stone/concrete chips, glass
shards and metal chips for applicable projectile impacts. A local fracture or
whole-object split is not required. Entry ejecta travels backward in a bounded
cone; a penetrating hit sends most brittle ejecta forward from the exit. Soft,
NONE and zero-spall materials produce no ejecta. Metal sparks and a small smoke
accent require sufficient local heat; metal does not always burn or flash.

The impact model supplies ejecta mass and energy. The server clamps that recipe
to 48 pieces, 0.25 kg, 80 m/s and 800 J, and sends a single packet containing the
seed, category, initial conditions, game tick and an absolute six-second expiry.
Translation plus a conservative rotational-energy bound remains below the
recipe energy budget. Fragment shapes preserve their material volume and use
small faceted solids rather than flying block cubes. These are engineering
approximations and do not replace a calibrated fracture or plasticity solver.

The server allows 24 bursts/384 visual pieces per dimension per tick and 192
pieces per nearby player per tick. Recipients must be within 96 blocks. Unknown
clients receive a small vanilla particle fallback. Once enhanced effects are
selected, the full ordinary impact particle burst is suppressed. None of these
cosmetic pieces is a server ray target, changes damage, or contributes energy
to later impacts. Authoritative structural fragments continue using ordinary
server topology and pose replication.

## Local Limits

LookDev's PhyWorks Debug page exposes these machine-local settings. The server
NORMAL/ULTRA policy remains read-only there.

```json
{
  "impactEffects": "FULL",
  "debrisLifetimeSeconds": 4.0,
  "debrisMaxFragments": 256,
  "debrisStepBudget": 1536
}
```

The file is `config/phyworks-client.json`. Saves preserve other keys. Lifetime
accepts 0-8 seconds but never extends the server's expiry; zero removes local
debris. Active count accepts 0-512 and integration work 32-4096 steps per frame.
REDUCED keeps one in four stable fragment IDs and MINIMAL one in sixteen, with
proportionally smaller active limits and particle accents. Reducing these values
does not remove replicated holes or structural fragments.

The client uses fixed 60 Hz gravity, drag, loaded vanilla block collision,
inelastic bounce and sleep. Work and accumulated time are bounded; it may lose
simulation time under severe frame overload. Packets more than one second late,
expired effects, unloaded locations and distant fragments are dropped. Leaving
the level clears local state. Initial fragment states are deterministic for an
identical recipe. Later trajectories may differ with loaded collision data,
client work limits and received settings; exact cross-client physics is not
promised for cosmetics.

Eight-face mesh templates are reused and batched into one ordinary Minecraft
entity render type using the block texture atlas and standard light. Minecraft
owns the streaming GPU buffer; no per-fragment VBO or custom GL shader program
is created. This follows the Iris/Oculus entity pipeline, with no extra shadow
pass rendering. NeoForge 1.21.1 with Iris/`ComplementaryRocket_Local` and a
vanilla-rendering peer have rendered the current path; Oculus and shader-pack
switching/reload still need a runtime check.

## Verification

`UltraDebrisTest` checks packet size, seed preservation, truncation, bounds,
deterministic expansion, material volume, combined kinetic budget, material
selection, local gravity/bounce/sleep and preference merging. Both version
targets compile and run the test.

The opt-in single-player client smoke additionally checks receipt, actual local
motion, immediate retirement after reducing lifetime, and unchanged replicated
topology. The dedicated replication client smoke records seeds and initial-state
hashes from ordinary TaCZ impacts. The server records only recipes sent by the
ordinary delivery path; each client must match those tick/seed/count/state-hash
expectations. It also requires local motion and nonempty submitted render
batches. Phase screenshots use unique session names. The later cosmetic poses
need not match. Protocol 8 carries the bounded verification metadata; it never
mutates gameplay. These smoke extensions must be run in a game to establish
runtime and shader acceptance. The 2026-12-03 singleplayer NeoForge/Iris run
passed receipt, motion, lifetime-zero retirement and unchanged topology; the
dedicated two-client run passed the wood-fracture phase, including recipe and
pose comparisons. Its revised final phase remains unrun. See
[verification-2026-12-03.md](verification-2026-12-03.md) for the exact scope.
