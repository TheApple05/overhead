# Historical Sodium underwater outlier

The retained **+0.6905 ms GPU mean** result remains unresolved. It belongs to the **0.2.0 ocean-component comparison**, using the old **0.1.0 component under the same current renderer**. It is neither a complete-JAR comparison nor an effects-off control, and supplies no 0.2.1 performance certification. See the [baseline validation scope](VALIDATION.md) and [exact portable observations](HISTORICAL_SODIUM_OUTLIER.json).

The 0.2.0 release JAR SHA-256 is `b5f26228c6208c20d89c77ae78010d9d15e2b5a657262f2224ffb983a6ebada1`; the old component JAR SHA-256 is `444bb91d4d5491cf3c98f019ede0b6537220dc4d30f8c262b93df7ab400df3e1`. Source-report hashes are retained in the JSON; private reports, paths and logs are not published.

Both retained runs used Minecraft 26.3, Fabric Loader 0.19.5, Fabric API 0.161.0+26.3, Java 25 and Sodium 0.9.2+mc26.3, at 1920x1080/OpenGL. Sodium Extra, Iris, shaders, DH and Voxy were absent. The natural cold-ocean route used clear midnight and Balanced defaults: 512 blocks over 640 live client ticks, with 160 projected samples. The earlier r4 and later r5 runs used the same route and settings.

- **r5 underwater component:** GPU world-render mean **0.332008765→1.022500851 ms**, difference **+0.690492085 ms**. Absolute GPU p95 was **0.378880→2.336768 ms**. Accepted timestamp sample counts were **3,669 before / 3,668 after**, following 120 warmup samples.
- **Earlier r4 variation:** GPU mean **0.348788307→0.351924435 ms**, difference **+0.003136128 ms**; absolute p95 **0.565248→0.384000 ms**. This earlier observation is not a later confirmed fix. Replacement-component emitted quad means were 1,591.525 in r4 and 1,596.563 in r5; similar counts cannot establish equal pixel coverage or explain the variation.
- **Separate r5 integrated-default scenario:** GPU mean/p95 **0.343729559/0.360448 ms**. Its lower result does not replace the unfavorable component comparison.

Both boundaries explicitly recorded **VSync enabled and a configured/effective 120 fps limit**, with visible, focused, non-minimized windows. The r5 component's sampled world-frame interval means stayed about 8.44 ms. This capped cadence is not an uncapped performance pass or proof of negligible GPU cost.

The comparator settles for 140 client ticks before movement. Native queries bracket world rendering, excluding presentation; timestamp pairs are consumed only when ready, and unresolved queries defer sampling. The retained schema reports 120 warmup samples but lacks total-world-frame and deferred-query counters. Exact sampling coverage is therefore unknown. Per-phase p95 subtraction must not be presented as an incremental per-frame GPU distribution.

Framebuffer recording and encoding ran in separate traversals **after every timed pass**, with performance measurement off. The retained method supplies no capture-overlap explanation for the outlier. Loaded-chunk streaming and ordinary workstation/driver variation remain within the measurement scope; these aggregate files do not identify a cause.

CPU and lifecycle observations are separate. In r5, world-render CPU mean was **0.292298→0.342437 ms** and geometry extraction mean **0.016135→0.203260 ms**. The integrated-default simulation p95 was **1.6217 ms per tick**, not per frame. Cleared ocean state and saved `passed` reports do not independently establish outer process exit; these reports contain no launcher exit code.

No controlled follow-up establishes a fix. The required Sodium rerun remains open: matched complete-JAR/runtime identities, VSync disabled and uncapped rendering, five interleaved baseline/candidate runs, current query-coverage diagnostics, footage recorded separately, and independent process-exit checks. This historical investigation is not a new performance pass.
