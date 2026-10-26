"""Write a reproducible source ZIP from the verified publication list, without directory scanners."""
from __future__ import annotations

import argparse
import json
from pathlib import Path
import stat
import sys
import tempfile
import zipfile

from publication_policy import PublicationError, assert_local_file, collect, load_policy, scan, scan_archive, sha256


def reject_links(root: Path, path: Path) -> None:
    for parent in (path, *path.parents):
        if parent == root:
            break
        if parent.is_symlink() or (hasattr(parent, 'is_junction') and parent.is_junction()):
            raise PublicationError('Publication input/output cannot traverse links')


def package(root: Path, verified: Path, output: Path) -> int:
    root = root.resolve()
    verified = verified if verified.is_absolute() else root / verified
    reject_links(root, verified)
    verified = verified.resolve()
    if not verified.is_relative_to(root / 'build'):
        raise PublicationError('Verified publication list must be inside build')
    assert_local_file(root, verified.relative_to(root).as_posix())
    output = output if output.is_absolute() else root / output
    reject_links(root, output)
    output = output.resolve()
    if not output.is_relative_to(root / 'build/distributions') or output.suffix.lower() != '.zip':
        raise PublicationError('Source archive output must be a ZIP inside build/distributions')
    policy = load_policy(root)
    paths = collect(root, policy)
    hashes = json.loads(verified.read_text('utf-8'))['files']
    if not isinstance(hashes, dict) or set(hashes) != set(paths):
        raise PublicationError('Verified publication list does not match the current source tree')
    output.parent.mkdir(parents=True, exist_ok=True)
    temporary = None
    try:
        with tempfile.NamedTemporaryFile(dir=output.parent, prefix='.publication-', suffix='.tmp', delete=False) as handle:
            temporary = Path(handle.name)
        total = 0
        # Stored entries avoid compressor-version differences. Order, timestamps, Unix modes,
        # metadata and exact bytes are fixed independently of the host filesystem or Ant rules.
        with zipfile.ZipFile(temporary, 'w', compression=zipfile.ZIP_STORED, allowZip64=False) as archive:
            for relative in paths:
                data = assert_local_file(root, relative).read_bytes()
                if sha256(data) != hashes[relative]:
                    raise PublicationError(f'{relative}: source changed after publication verification')
                errors = scan(relative, data, policy)
                if errors:
                    raise PublicationError(errors[0])
                total += len(data)
                if total > policy['maxTotalBytes']:
                    raise PublicationError('Publication payload exceeds total-size limit')
                info = zipfile.ZipInfo(relative, date_time=(1980, 1, 1, 0, 0, 0))
                info.create_system = 3
                mode = 0o755 if relative in ('gradlew', '.githooks/pre-push') else 0o644
                info.external_attr = (stat.S_IFREG | mode) << 16
                info.compress_type = zipfile.ZIP_STORED
                archive.writestr(info, data)
        errors, count = scan_archive(temporary, policy, set(paths))
        if errors:
            raise PublicationError(errors[0])
        with zipfile.ZipFile(temporary) as archive:
            for relative in paths:
                if sha256(archive.read(relative)) != hashes[relative]:
                    raise PublicationError(f'{relative}: source archive hash mismatch')
        temporary.replace(output)
        return count
    finally:
        if temporary is not None and temporary.exists():
            temporary.unlink()


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--root', type=Path, default=Path(__file__).resolve().parent.parent)
    parser.add_argument('--verified-files', type=Path, default=Path('build/publication-files.json'))
    parser.add_argument('--out', type=Path, required=True)
    args = parser.parse_args()
    try:
        count = package(args.root, args.verified_files, args.out)
    except PublicationError as error:
        print('Source archive creation failed: ' + str(error), file=sys.stderr)
        return 1
    except (OSError, ValueError, KeyError, zipfile.BadZipFile):
        print('Source archive creation failed; no path or payload details are printed.', file=sys.stderr)
        return 1
    print(f'Source archive verified: {count} files; reproducible metadata and exact hashes checked.')
    return 0


if __name__ == '__main__':
    sys.exit(main())
