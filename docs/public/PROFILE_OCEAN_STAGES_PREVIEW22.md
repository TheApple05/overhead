# Preview 22 coarse ocean profile

A separate instrumented P22 ocean route completed 640 production ticks and exited normally without forced termination in 68.594 seconds. All 160 four-tick source samples matched the preserved V6 P22 report, including simulation observations, counts, reads and diagnostics. Settings, loaded-terrain readiness and non-QA runtime versions/origins matched. Asynchronous `rawRenderCamera` and checkpoint wall timestamps were explicitly excluded; the new v4 reset identified the same legacy eight-final production shape. Compact compatibility expansion stayed zero during warmup and traversal.

The selected archive was `e2888c44b0916f0d771e9eadc7ab1ae4c2f221e4adcda04bed0d1f7722ec0db2`. Profiling used a new opt-in QA closure; the original V6 source, classes, recipes and results remain separate.

Measured wall spans and allocations were:

- Complete client tick: mean/p95 1.19689/1.9097 ms; mean 860,438 B/tick.
- Ocean inclusive: 0.62349/0.8339 ms; 631,683 B/tick.
- Habitat selection: 0.14931/0.1776 ms; 46,510 B/tick.
- Movement/extraction outside habitat effects: 0.21570/0.2971 ms; 306,160 B/tick.
- Complete plankton/glint loop: 0.13756/0.1885 ms; 180,658 B/tick.

The plankton/glint span includes billboard construction, fresh validation, immutable publication and surface glints. Its 110,073 column calls formed 20,166 consecutive habitat-hash/time groups; 89,907 calls (81.68%) repeated common inputs. Calls that later fail corner validation remain counted. This does not measure pure trigonometry cost, emitted wildlife or potential speedup. The complete span was 22.06% of ocean wall time and 11.49% of full mean client-tick wall time. Movement/extraction outside habitat effects was the larger remaining allocation region, at 48.47% of ocean allocations.

Actual thread CPU and allocation counters were supported with no missing observations. However, every positive CPU delta was exactly 15.625 ms; only 36 of 640 client intervals were nonzero. This granularity cannot rank sub-millisecond stages or assess the 1 ms CPU p95 gate. Wall spans and CPU counters remain distinct.

Cloud publication occurred on 54 ticks. Its conditional mean/p95 wall span was 0.73241/0.9774 ms, with 520,684 B per publication; spread across all ticks, the observed contribution was 0.06180 ms and 43,933 B/tick. Complete client mean/p95 was 1.13249/1.5358 ms without publication and 1.89575/2.6421 ms with publication. Twenty of the 32 ticks at or above the complete-tick p95 included publication. This is conditional correlation; independent p95 values must not be added.

The probe uses bounded primitive storage and coarse nested spans, with no additional world queries or per-face/per-column timers. The complete original production tick/publication remains inside its envelope. In-span QA/wrapper costs remain included, while boundary prologues, counter reads and storage have portions outside their own intervals. No overhead was subtracted. Instrumentation and the changed QA closure prevent a direct speed comparison with the old V6 timers.

This single diagnostic identifies small optimization opportunities. It supplies no candidate performance gain, recognizable-wildlife evidence, GPU result or shader/LOD certification, and it does not close any 0.3.0 release gate.
