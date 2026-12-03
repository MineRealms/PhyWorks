# Ballistic ray diagnostics

Operator commands (permission level 2):

```text
/phyworks ray
/phyworks ray predict tacz:9mm 400 64
/phyworks ray trace true
/phyworks ray history
/phyworks ray clear
/phyworks ray trace false
```

The simple ray inspects the closest native body, part and assigned material.
Prediction traces a straight initial ray with the selected ammo/gun override,
speed in m/s and range in metres, then follows material penetration or ricochet
up to the configured interaction limit. It reports energy and local thickness.
It never cuts, applies impulse, spawns a bullet or fires runtime script callbacks.
It omits TaCZ gravity, drag, entities and explosive behavior; use real tracing to
diagnose the actual gun path.

Real tracing records the transformed TaCZ adapter's actual segments and final
material responses, including empty-flight/vanilla-block segments. Each operator
gets a separate bounded history (256 records), visible markers within 96 m, and
throttled hit messages. Gray: flight; green: penetration; red: stop; amber:
ricochet; cyan: surface normal. Eight simultaneous watchers maximum; sessions
expire after five minutes. Marker particles share a 128-particle per dimension
per tick budget and are sent only to the requesting operators.

Ricochet uses an approximate plate contact model: configured grazing-angle
envelope, normal kinetic energy versus local plastic work, restitution for the
normal velocity, and Coulomb friction for tangential velocity. Projectile
retention caps outgoing energy. A thin or overpowered plate does not reflect
solely because the angle matches. Impulse is computed from incoming minus
outgoing momentum. This is a bounded game approximation, not calibrated real
weapon/armor data.
