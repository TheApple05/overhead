# Compatibility

Overhead targets client-only Fabric Minecraft 26.3 and Java 25. The 0.2.1 baseline
passed isolated Vanilla and Sodium 0.9.2 OpenGL tests. Existing optional Iris, DH
and Voxy adapters are implementation work, not a certification of every current
combination.

The next compatibility work tests DH and Voxy separately, with shader packs that
support the selected LOD provider. Simultaneous active terrain renderers are not
an established composition path. Unsupported depth paths must retain safe nearby
effects and report their limitation without changing another mod's settings.

Iris with DH requires DH's supported OpenGL engine; DH's native Blaze3D engine
with Iris is an upstream incompatibility in the inspected versions. Shader packs
need their own LOD support. See the [Iris DH reference](https://shaders.properties/current/reference/mod-support/distant_horizons/)
and [upstream incompatibility report](https://github.com/IrisShaders/Iris/issues/3098).

Preserve exact companion versions and source/archive hashes in reproducible QA
profiles. Run upstream controls without Overhead before assigning a failure to
Overhead. A retained screenshot followed by a process hang is a rendering-only
result, not a clean complete compatibility pass. Historical DH test shutdown
hangs remain separate from its terrain-occlusion assertions.

Cloud ownership yields to recognized cloud mods. Water tint yields to Bathymetry.
Wakes/Tidal/Cosy Critters ownership checks prevent selected duplicate effects.
These checks do not claim broad modpack compatibility. The built-in bow pack is
independently removable; an external Real Arrow Tip owns its projectile overlay
when installed.
