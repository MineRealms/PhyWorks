# Server performance modes

`/phyworks performance` queries the policy. Operators (permission level 2) may
run `/phyworks performance NORMAL` or `/phyworks performance ULTRA`. Console works
as well. The mode is shared by all dimensions and saved using vanilla SavedData
in `world/data/phyworks_performance.dat`. Default: NORMAL.

| Budget | NORMAL | ULTRA |
| --- | --- | --- |
| Integration frequency | 30 Hz | 120 Hz |
| Maximum catch-up substeps | 2 | 8 |
| Contact position/velocity iterations | 4 / 1 | 16 / 4 |
| Damage job admissions/commits per dimension per tick | 1 / 1 | 2 / 2 |
| Terrain collision cell refreshes per dimension per tick | 4 | 8 |
| Active fragment pose updates | 4 Hz | 10 Hz |
| Sleeping fragment pose updates | 1 Hz | 1 Hz |
| General-fracture pieces per impact | Up to 4 | Up to 16 |
| Refracture a detached piece | Disabled | Enabled within profile limits |

Changes apply to existing scenes and bodies without replacing handles, clearing
motion, or regenerating frozen collision assets. CUBE/MESH is a separate,
per-profile representation choice. NORMAL still uses server physics; it is not a
client simulation mode. Bullet traces, material resistance, energy, impulses,
damage topology, fragment collision, and saves remain server authoritative.

LookDev's Debug panel displays the server mode. It cannot change or export that
mode. All clients receive the display state on login and after operator changes.
The `Local impact effects` selector writes only `config/phyworks-client.json`:
FULL, REDUCED (one quarter), MINIMAL (one sixteenth). It changes cosmetic particle
counts only. It never removes a gameplay fragment or changes collision/damage.

The server broadcasts bounded cosmetic initial conditions (effect, point,
normal, speed, count, random seed). Clients generate vanilla particles locally,
so each can lower their visual cost. Clients without this optional channel get
the vanilla particle fallback. No duplicate effect is sent on both paths.
Vanilla particles also provide the renderer/shader fallback.

Gameplay fragments receive absolute server poses, velocities and revision IDs;
clients interpolate at the current packet interval. The clients do not rerun
CSG or PhysX. Independent PhysX simulations cannot be assumed bit identical
across hardware, frame rates and terrain loading. A shared seed alone does not
make authoritative client simulation safe. Cosmetic debris can use seeded local
simulation; interactable, damageable debris must keep server adjudication and
periodic corrections.

General fracture requires an enabled MESH destruction profile with a `fracture`
object. Its `maxPieces`, `maxGeneration`, minimum volume and energy settings can
reduce the limits above. NORMAL fragments still fall, collide, accept impulses
and receive impact holes; they do not split into new rigid components. ULTRA
can replace a hit fragment with children, preserving the parent's motion and
adding the new impact response. IDs, parent IDs, generations, geometry and poses
remain server-owned and replicated in both modes. See
[dynamics-fracture.md](dynamics-fracture.md).

These are implementation budgets and behavior, not measured TPS/FPS gains.
Compilation and unit tests do not establish multiplayer rendering, sustained
shooting performance, or shader compatibility; current runtime evidence belongs
in `verification-2026-12-03.md`.
