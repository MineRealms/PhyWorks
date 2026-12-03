# PhyWorks LookDev

When AssimpLoader is installed, PhyWorks registers its own **PhyWorks** module in
the shared LookDev header. Its pages are Collision, Materials, Ballistics,
Destruction, and Debug. The registration is logged during client setup.

The four authoring pages edit the selected AssimpLoader workbench project. They
use the same inspector panels and `extensions.phyworks` metadata as the model
editor. The folder button opens that editor; the save icon saves the owning
project. The model editor provides the model viewport, collision wireframe,
undo history, and server datapack export. Settings remain local authoring data
until the exported datapack is installed and the server starts a new session.

Destruction has separate controls for impact tunnels, general **Dynamic
fracture**, and an authored support plane. Dynamic fracture exposes whether the
structure is fixed, fracture toughness, initiation energy, energy per split,
minimum piece volume, pieces per impact, generation limit, and separation-energy
fraction. `activationEnergyJ` is the initiation threshold;
`minimumEnergyJ` is the minimum work charged for each accepted split. The
initiation threshold must be at least that minimum. General fracture takes
precedence when both it and an authored support plane are configured. See
[dynamics-fracture.md](dynamics-fracture.md) and
[support-fracture.md](support-fracture.md) for the physical approximations.

The Destruction page also has an optional **Physical loads** group. Collision
fracture, minimum collision speed, collision-energy fraction and blast coupling
edit the profile's `loads` object. These are server profile inputs; changing the
local form does not enable remote physics until the exported data is installed
and a new world/server session starts. Collision-driven recursive fracture runs
only in ULTRA and requires Dynamic fracture. A zero blast coupling disables the
profile's explosion response.

Debug opens even without a selected model. It displays the server NORMAL/ULTRA
policy, connection state, received collision-snapshot status, and active shader
pipeline. FULL/REDUCED/MINIMAL changes local particles and the retained fraction
of cosmetic debris. Lifetime, active-piece count and integration steps per frame
can also be reduced locally; these controls never remove authoritative fragments
or holes. There is no
client control for changing the authoritative server policy.

The pages share one model project rather than creating another physics-only
project or applying authoring edits to a connected server. Operator ray commands
remain server commands; see `ballistic-debug.md`.
