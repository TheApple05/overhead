"""Copy only the checked publication tree to a new directory. Never deletes existing data."""
import argparse
from pathlib import Path
import shutil
from publication_policy import PublicationError, collect, load_policy, scan_tree


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--root', type=Path, default=Path(__file__).resolve().parent.parent)
    parser.add_argument('--out', type=Path, required=True)
    args = parser.parse_args()
    root, out = args.root.resolve(), args.out.resolve()
    if out == root or root.is_relative_to(out) or out.exists():
        raise PublicationError('Export requires a new directory separate from the source root')
    policy = load_policy(root)
    errors, _ = scan_tree(root, policy)
    if errors:
        raise PublicationError('Source check failed; run tools/check_publish.py for filename-only diagnostics')
    files = collect(root, policy)
    out.mkdir(parents=True)
    for relative in files:
        target = out / relative
        target.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(root / relative, target)
        target.chmod(0o755 if relative in ('gradlew', '.githooks/pre-push') else 0o644)
    errors, count = scan_tree(out, policy)
    if errors:
        raise PublicationError('Export verification failed')
    print(f'Export verified: {count} files; no excluded runtime/evidence files copied.')


if __name__ == '__main__':
    main()
