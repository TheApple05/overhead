# Publication boundary

`publication-manifest.json` is the explicit source-publication allowlist. The
published tree contains buildable source/tests, portable tools, Gradle wrapper
files, full licenses, attributed original assets and these reviewed public docs.

Historical local QA reports/media, game state, launcher data, third-party JARs and
shader archives remain outside the allowlist. Existing private evidence is not
deleted. Public summaries use versions, hashes and aggregate results rather than
user directories, account data, server addresses or authentication material.

`tools/check_publish.py` checks the approved working tree by default. `--staged`
reads actual Git-index blobs; `--git-history` scans all reachable branch/tag blobs,
including removed files; `--archive` checks a ZIP. Findings print filenames and
rule names, never matched secrets. Checks also require reviewed author/committer
identities throughout reachable history. Checks reject traversal, symlinks/junctions,
forbidden runtime paths, undocumented binaries, private paths, credential patterns,
unreviewed email addresses and excessive sizes. Reviewed public upstream license
attribution is retained. Pattern matching is a screening control, not a guarantee
that arbitrary data cannot contain sensitive information.

The source export and Gradle source archive share the same allowlist. CI scans
the tree, index, history and source archive, runs policy regressions and builds
with Java 25. Action revisions are pinned; workflow permissions are read-only and
checkout does not persist credentials. Native GPU tests run separately in isolated
local runtimes. Do not upload raw native artifacts as CI evidence automatically.

Enable the checked-in pre-push hook locally with `git config core.hooksPath
.githooks`. It checks the index and reachable history before any push. Use
`OVERHEAD_PYTHON` or repository-local `overhead.python` if Python is not on PATH;
the private interpreter path belongs only to local Git configuration. Git author
identity should use the account's GitHub noreply address, set for this repository
without modifying global settings. Never place authentication tokens in remotes,
source, command arguments, reports or chat.
