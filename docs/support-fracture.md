# Support fracture and detached bodies

A destruction profile can define one authored support plane per mesh:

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

Coordinates are in the frozen mesh frame. Nearby hits accumulate deposited
energy. The native geometry kernel cuts the current damaged solid along the
plane; fracture requires energy above both the minimum and remaining section
area times toughness. The negative half remains anchored. The positive half
becomes a dynamic convex rigid body, with density-derived mass, computed center
of mass, and contact impulse. This is an authored bond approximation, not a
finite-element stress solver or a general crack graph.

The server owns physics, cuts, revisions and world saves. Compressed mesh
snapshots include the detached surface and accumulated support damage. Saves
also retain its world pose, linear/angular velocity and sleep state. Clients
cache render buffers and interpolate authoritative pose updates. Render bounds
expand through AssimpLoader's generic bounds hook.

Terrain collision is cached in bounded shared cells using loaded vanilla block
collision shapes. Cells refresh incrementally after block changes. Simulation
stops at unloaded terrain or 64 m from the owner; it does not force-load chunks.
The fragment lifetime remains attached to its owner block/chunk.

Current limits: one detached component per mesh, one convex collision hull
(concave cavities are approximated), no recursive fragment cutting, and the
original player cube collision remains frozen. These limits must not be confused
with general recursive destruction. Unit/integration tests verify native split,
off-center rotation, falling/contact/sleep, packet bounds and save restoration;
real client rendering and multiplayer verification are separate runtime gates.
