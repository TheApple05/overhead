# Preview 35 recovery: defer unused opaque storage

The recovered integrated build now creates opaque vertex arrays only after accepting a finite bird or aircraft triangle. Empty or entirely culled opaque scenes share immutable zero-length arrays. Every extraction still produces a distinct Packed result; nonempty submitted arrays are never pooled or reused.

The historical one- and two-argument Builder constructors retain their eager behavior. The private opaque factory preserves the old initial capacity and subsequent growth as soon as the first triangle is accepted. Admission, interpolation, materials, emitters, populations, settings, shader routing and terrain validation are unchanged.

Focused tests cover empty ownership, exact eager/deferred arrays through growth and vertex caps, retained submitted geometry, rejected nonfinite inputs, repeated finish guards and historical explicit capacities. Frozen packed-output fixtures cover all four emitters, including bird/aircraft geometry and far world coordinates. Cloud fixtures remain unchanged.

The full build passed 418 unit tests with zero failures, errors or skips. Seven relevant portable programs passed, together with all 45 packed-output and 108 cloud fixtures. The packed report is byte-identical to the recovery baseline. Publication checks and the 578-file manifest source archive passed. The candidate JAR SHA-256 is `0e09eaa822ce2733750e693f6c5ffb089b086f23988eee999e8859e2c6ce20f4`.

This avoids the three initial opaque arrays in empty scenes: 6,144 bytes of primitive payload per extraction, excluding array headers. This is a structural allocation reduction, not a measured frame-time, GPU or whole-process performance result. Native timing, fresh gameplay and shader/LOD acceptance remain outstanding for the recovered integration.

An initial repeat of the packed-output task correctly refused to overwrite the recovery baseline report after its fixture comparison passed. The rerun used new preview-specific report paths; the original reports remain intact.
