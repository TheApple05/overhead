# Preview 31 wildlife interpolation correctness checkpoint

Preview 31 constructs eligible wildlife faces with their previous endpoints once. It removes the second set of face records and interpolation lists from successful interpolation. No native run or allocation/timing improvement has been measured for this candidate.

The historical mesh signatures still return current-only meshes. Production provisionally attaches history only for consecutive emissions with matching topology. Existing fresh, fallback and swept validation calls keep their order and read current corners explicitly. A failed swept check removes provisional history through copies before publication.

Emitted `Previous` records hold four immutable coordinate references, without references to old faces or meshes. The temporary construction list cannot escape its immutable copy. A generation may retain its current and previous endpoints; repeated history does not build a chain of old meshes. Submitted snapshots stay immutable. Population, settings, materials, animation formulas and water-read budgets are unchanged. Rejected paths can allocate extra provisional history records, so their cost must be measured too.

The experimental JAR is `0.3.0-preview.31-perf+mc26.3`, 747,808 bytes, SHA256 `5208a4f5065d41b4759ee795cd320c1a4f1db05f9840ec6d103641b22df8a3cf`. It starts from source commit `f7313f2991c70a3d136d800ae5baf267bae15639`, independently of the extraction-scratch candidate.

First-run CPU checks passed:

- 370 unit tests, including eight new interpolation tests; no failures, errors or skips.
- Seven portable guards covering logical faces, packed controls, render-work ABI, camera observation, detail-state copies, loaded-world readiness and inactive shader roles.
- 45 packed-output fixtures through all four emitters and 108 cloud fixtures.

The new tests compare raw current/previous endpoint bits and face attributes with the existing current-only mesh plus `withPrevious` path. They cover retained 32-generation snapshots, missing/mismatched topology, failed-sweep metadata removal, frozen refresh, LOD changes, nonconsecutive/skipped emissions and valid fallback after a rejected candidate. Actual extraction cache-read sequences match a one-actor control using the existing pose/mesh/validation helpers, including cached null, solid cells and exhausted budgets. These are world-less CPU checks, not gameplay visibility or GPU evidence.

The private CPU proof digest is `be2be9f8a6f0bdf67c8c1d08825b09c442719f9a460c55275da9a73633061ec3`. No actual frozen-JAR P31 stream comparison, native lifecycle run, performance gain, shader/LOD certification or 0.3.0 acceptance is claimed. Raw local evidence is excluded from publication.
