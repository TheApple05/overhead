# Bow and arrow art

Overhead includes the **Overhead: Detailed bows and arrows** built-in resource pack.
It is enabled by default and can be disabled or reordered in Minecraft's Resource Packs
screen. It changes local item and projectile rendering. Item data, ammunition choice,
projectile physics, damage, enchantments and inventory contents remain owned by Minecraft.

The pack uses the MIT-licensed models and textures from
[Bray's Better Bow and Arrows](https://github.com/brays-packs/better-bow-and-arrows),
revision `3f3a99cb1afb2b99c3a8edbfc6810613196933d0` (copyright 2026 brays-packs).
Its Real Arrow Tip-compatible bow/crossbow item definitions are mapped directly onto
Minecraft's item IDs, with the two custom property/tint names adapted to Overhead.

The small client property/tint and projectile-overlay ports, plus the two entity textures,
come from [tobinio's Real Arrow Tip](https://tangled.org/tobinio.dev/real-arrow-tip),
revision `e2033a0d81e91a218bb0fce13f2aefc45abe3f6b`, under MIT. Upstream's license contains
`Copyright (c) 2023`; the project is credited to tobinio / Tobias Frischmann.

The current bow uses the actual selected projectile stack; a crossbow uses its first
already charged projectile. Regular, spectral, and potion-tipped model choices therefore
follow the same item data used for the tip color. Multishot uses Bray's corresponding
loaded models. The entity renderer carries the server-provided potion color into a
small cutout tip overlay, including black custom colors. A separately installed
`real-arrow-tip` mod owns this overlay when present, avoiding two Overhead/upstream passes.

The port intentionally omits the upstream call that creates a temporary skeleton
projectile to infer effects: it only reads available projectile item components.
Consequently, mob-specific effects that are absent from the visible item components are
not guessed. Nonstandard arrows use the resource tree's ordinary fallback.

Only the transitive model/texture dependencies of the five bow/crossbow/arrow definitions
are included. The pack does not import Bray's core shader replacements, alternate
configuration textures, Respackopts settings, or unrelated language overrides. The Flame
arrow art uses Minecraft model light emission and an ordinary animated texture. No shader
pack is required.

Provenance and original/packaged SHA-256 values are recorded in
[data/arrow-assets.json](../data/arrow-assets.json). Full licenses and notices ship both in
the mod's `META-INF/licenses/` directory and inside the built-in resource pack. The import
tool is [import_arrow_assets.py](../../tools/import_arrow_assets.py); committed resources
build without downloading either project.

This is an adaptation of selected assets and rendering behavior. It does not bundle or
install another mod, and it does not claim every optional upstream integration.
