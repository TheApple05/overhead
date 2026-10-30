# Preview 27 extraction scratch checkpoint

One matched P24/P27 diagnostic pair measured about 22% fewer Java frame allocations. Timings changed little. The 25% CPU and 50% allocation targets were not reached, and full simulation p95 remained above 1 ms. This is an experimental source checkpoint, not 0.3.0 release acceptance.

The candidate reuses two thread-owned ambient queues and their sort arrays. Submitted `Packed` and builder output arrays remain fresh. Nested extraction uses an independent temporary pair; invalidation waits until an active lease returns, and exception paths discard scratch. Reference slots are cleared on return. Geometry, population, settings, water validation, sort ties and materials are unchanged.

The selected production archives were:

- P24: `b2852861958af454a099d55b723bff947cfbeeb87d71c9943bd98dd20a099924`.
- P27: `aaf8f48f8998abe4f5ce7e82a2640787d2caafe221b9b95c91e86ef96ad6972f`, 748,478 bytes.

CPU correctness checks passed: 371 tests including nine new scratch tests; 13 portable verification programs; 45 packed-output and 108 cloud fixtures. A separate actual-P24/P27 oracle passed 125 extraction cases through all four emitters, checking stored attributes, role metadata, selected class origins, retained output, growth through 8,192 source faces, mode changes and invalidation. Those fixtures do not establish native route pixels or shader/LOD compatibility.

The native diagnostic used the same ordinary OpenGL dependencies, Balanced defaults, seed 683015 and fixed 512-block route. Each process ran effects-off/on surface and underwater phases, each with 140 live warmup ticks and 640 route ticks. VSync was disabled, uncapped mode requested, and the framebuffer was 1920 × 1080. Timing excluded video and JFR recording. The shared v4 reset used the same ten-field satellite-aware scene shape and salted RNG; the native identity included the same 45 scoped QA source/resource files and 103 classes.

All 640 measured aggregate rows matched after excluding only the declared diagnostic `rawRenderCamera`, which differed in 639 rows. Production-latched observations, read counts, diagnostics, scene counts and satellite counts matched. Warmup and route compatibility expansion counters stayed at zero. Timing does not record per-face role or geometry streams; the 125-case CPU oracle is separate evidence.

The single active surface pair measured:

- Inner geometry allocation: 131,870.66 → 101,819.27 B/frame (−22.79%).
- Complete owned Java allocation: 132,966.74 → 102,915.94 B/frame (−22.60%).
- Complete owned Java mean/p95 span: 0.14680/0.1809 → 0.14996/0.1863 ms.
- Full simulation p95: 1.6013 → 1.5884 ms.

The single active underwater pair measured:

- Inner geometry allocation: 118,457.88 → 92,214.49 B/frame (−22.15%).
- Complete owned Java allocation: 119,553.88 → 93,310.49 B/frame (−21.95%).
- Complete owned Java mean/p95 span: 0.13454/0.1709 → 0.13341/0.1673 ms.
- Full simulation p95: 1.4676 → 1.4572 ms.

Owned spans cover instrumented Java entry points, not native/GPU allocations or external dispatcher work. GPU on-minus-off estimates were negative for both surface processes and baseline underwater, so they cannot establish the additional GPU budget. Both processes exited normally without forced termination, in 191.922 and 191.828 seconds respectively.

Five interleaved runs, further simulation/CPU/allocation work, visual review and the compatibility matrix remain outstanding. No repeatable frame-time improvement, native per-face parity or GPU/visual/LOD/shader acceptance is claimed.

The first preparation correctly rejected a logging XML path outside the new reference boundary before Java started; it was preserved and corrected in a new reference using an identical local XML copy. Post-run comparator analysis created three Python bytecode cache files after both native runs. Original pinned inputs and raw reports stayed unchanged; future series will use a new clean controller namespace. Raw profiles, logs and media remain private.
