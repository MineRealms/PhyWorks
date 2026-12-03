# Authored support fracture

An optional `support` object defines one failure plane for each selected mesh:

```json
"support": {
  "normal": [0, 1, 0],
  "offsetM": 0.65,
  "toughnessJm2": 12000,
  "minimumEnergyJ": 500,
  "influenceM": 0.4,
  "minVolumeM3": 0.001
}
```

Coordinates use the frozen mesh frame. Only contacts within `influenceM` of the
plane accumulate deposited energy. After the impact tunnel is cut, the native
geometry kernel splits the remaining solid at the authored plane. The bond
breaks when accumulated energy covers both `minimumEnergyJ` and remaining
section area multiplied by `toughnessJm2`. Both halves must satisfy the minimum
volume. These are representative game parameters, not measured material data.

The negative half remains anchored. The positive half becomes a dynamic rigid
body with density-derived mass, a computed center of mass, and the impact
impulse applied at the contact point. A horizontal plane can leave the fragment
resting on its stump; detachment alone does not guarantee toppling. An oblique
plane, off-center impulse, or later impacts can change that result.

This authored bond is useful for predictable joints and break points. It is
separate from general impact fracture in [dynamics-fracture.md](dynamics-fracture.md).
When a profile defines `fracture`, that policy takes precedence over `support`.
Support-only profiles still produce their single authored detached component;
general fracture allows multiple pieces and ULTRA recursion.

Both paths use the shared authoritative fragment storage, poses, replication,
and client buffer caches. Fragments have IDs, parent IDs and generations; saves
retain their geometry and motion. Bullet queries use the damaged mesh while
rigid-body contact uses a simplified convex hull. The original fitted player
collision cubes remain frozen for the world session.

Terrain contact uses bounded caches of loaded vanilla block collision shapes.
The owner block/chunk controls fragment lifetime; simulation stops at unloaded
terrain or 64 m from that owner. No chunks are force-loaded. See the general
fracture document for the current budgets and runtime-verification limits.
