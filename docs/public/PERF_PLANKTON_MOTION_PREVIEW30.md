# Preview 30 plankton motion correctness checkpoint

Preview 30 prepares the four motes' shared motion once per habitat, then reuses it across that habitat's water columns. One small workspace belongs to the current extraction. Band hue/fade, eye-facing corners, fresh water checks, admission order and immutable column storage retain their existing code paths. The original column helper and billboard helper retain their exact source bytes.

The candidate is `overhead-0.3.0-preview.30-perf+mc26.3.jar`, 747,825 bytes, SHA-256 `df6b067907eb6ffaa7d7007ea4354020fcb75a1d257b2b755e7446a4e1acad15`. It starts from committed P24/P22 production at `f7313f2991c70a3d136d800ae5baf267bae15639`; it does not include the separate P27 extraction experiment.

CPU correctness checks passed: 367 unit tests with no failures or skips, including five new motion tests; five relevant portable verification programs; 45 packed-output and 108 cloud fixtures. The new tests compare all corner coordinate bits and face colors against the untouched helper across 1,329 cases, including coincident/vertical cameras and ±30,000,000 coordinates. Sixteen later workspace refills also leave a retained published column unchanged.

Against the frozen P24 archive, changed existing classes are the swarm outer class, its synthetic companion and its `CurrentKnot` record; one motion-workspace class is added. All other production classes, including the renderer and original emitters, are byte-identical.

The motivation is a separate instrumented P22 route: its complete plankton/glint loop averaged 137.56 µs wall time, and 81.68% of column calls repeated common habitat/time inputs. The whole loop was only 11.49% of that route's mean client-tick wall time and included validation, billboards, publication and glints. Those figures are not a measured Preview 30 speedup.

No candidate native route, performance gain, visual or compatibility pass is claimed. Native source/read-count equivalence and matched timing/allocation measurements remain outstanding; the new workspace allocation must remain included. This checkpoint does not satisfy the 0.3.0 release gates.
