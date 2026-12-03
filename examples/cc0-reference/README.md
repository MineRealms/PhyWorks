# CC0 PBR Reference Assets

These 1K glTF reference assets are downloaded unchanged from Poly Haven's public
asset API. Geometry and diffuse, OpenGL normal and packed AO/roughness/metallic
maps retain the source files. `tools/download-cc0-reference.ps1` verifies published
MD5 values; this is integrity checking, not a signature.

Sources:

- [Street Lamp 01](https://polyhaven.com/a/street_lamp_01), Josh Dean.
- [Wooden Crate 01](https://polyhaven.com/a/wooden_crate_01).
- [Metal Trash Can](https://polyhaven.com/a/metal_trash_can).
- [Poly Haven CC0 asset license](https://polyhaven.com/license).

The files are visual references. They are not automatically treated as closed
material solids: an artist's render mesh may have open boundaries, overlapping
shells or no wall thickness. Destructible collision needs validated solids with
authored physical thickness. No geometry repair may silently count enclosed air
as metal. Fine authored, validated examples are in the adjacent AssimpLoader
project's `examples/fine-physics-fixtures` directory.
