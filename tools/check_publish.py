"""Check the explicit public tree, Git index/history or a ZIP. Prints no matched data."""
import argparse
import json
from pathlib import Path
import sys
from publication_policy import PublicationError, collect, load_policy, scan_archive, scan_history, scan_staged, scan_tree, sha256


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--root', type=Path, default=Path(__file__).resolve().parent.parent)
    parser.add_argument('--file-list', type=Path, help='Write verified relative paths/hashes under the ignored build directory')
    group = parser.add_mutually_exclusive_group()
    group.add_argument('--tree', action='store_true')
    group.add_argument('--staged', action='store_true')
    group.add_argument('--git-history', action='store_true')
    group.add_argument('--archive', type=Path)
    args = parser.parse_args()
    try:
        root = args.root.resolve()
        policy = load_policy(root)
        if args.archive:
            errors, count = scan_archive(args.archive, policy, set(collect(root, policy)))
        elif args.git_history:
            errors, count = scan_history(root, policy)
        elif args.staged:
            errors, count = scan_staged(root, policy)
        else:
            errors, count = scan_tree(root, policy)
    except (PublicationError, OSError, ValueError) as error:
        print('Publication check failed: ' + str(error), file=sys.stderr)
        return 1
    if errors:
        for error in sorted(set(errors)):
            print(error, file=sys.stderr)
        print('Publication check failed; matched content was not printed.', file=sys.stderr)
        return 1
    if args.file_list:
        destination = (root / args.file_list).resolve()
        if not destination.is_relative_to((root / 'build').resolve()) or args.archive or args.staged or args.git_history:
            print('Verified file-list output requires tree mode and a destination inside build.', file=sys.stderr)
            return 1
        destination.parent.mkdir(parents=True, exist_ok=True)
        destination.write_text(json.dumps({'files': {path: sha256((root / path).read_bytes())
                                                    for path in collect(root, policy)}}, indent=2) + '\n', 'utf-8')
    print(f'Publication check passed: {count} reviewed files/objects.')
    return 0


if __name__ == '__main__':
    sys.exit(main())
