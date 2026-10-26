"""Shared allowlist and privacy checks for source publication. Standard library only."""
from __future__ import annotations

import fnmatch
import hashlib
import json
import os
from pathlib import Path, PurePosixPath
import re
import stat
import subprocess
import zipfile


class PublicationError(ValueError):
    pass


# Diagnostics deliberately name files/rules, never the matching content.
RULES = (
    ('private-user-path', re.compile(r'(?i)(?:[a-z]:[/\\]+(?:users|documents and settings)[/\\]+|/(?:home|users)/)[^\s"<>]+')),
    ('private-network-address', re.compile(r'(?<![\w.])(?:10\.\d{1,3}\.\d{1,3}\.\d{1,3}|192\.168\.\d{1,3}\.\d{1,3}|172\.(?:1[6-9]|2\d|3[01])\.\d{1,3}\.\d{1,3})(?![\w.])')),
    ('private-key', re.compile(r'-----BEGIN (?:RSA |EC |DSA |OPENSSH |PGP )?PRIVATE KEY-----')),
    ('github-token', re.compile(r'\b(?:gh[pousr]_[A-Za-z0-9]{30,255}|github_pat_[A-Za-z0-9_]{40,255})\b')),
    ('service-token', re.compile(r'\b(?:sk-(?:proj-|svcacct-)?[A-Za-z0-9_-]{32,255}|xox[baprs]-[A-Za-z0-9-]{24,255}|sk_(?:live|test)_[A-Za-z0-9]{24,255})\b')),
    ('cloud-access-key', re.compile(r'\b(?:AKIA|ASIA)[A-Z0-9]{16}\b')),
    ('credential-assignment', re.compile(r'''(?ix)["']?(?:access[_-]?token|refresh[_-]?token|client[_-]?secret|api[_-]?key|password|authorization)["']?\s*[:=]\s*["'](?:bearer\s+)?[A-Za-z0-9_+/=.\-]{16,}["']''')),
    ('credential-url', re.compile(r'(?i)https?://[^\s/@:]+:[^\s/@]+@')),
)
EMAIL = re.compile(r'(?i)(?<![\w.+-])[\w.+-]+@[\w.-]+\.[a-z]{2,}\b')
FORBIDDEN_PARTS = {'.git', '.gradle', '.tools', '.local', '.idea', '__pycache__', 'build', 'run', 'runs',
                   'logs', 'saves', 'backups', 'screenshots', 'shaderpacks', 'server-resource-packs'}
FORBIDDEN_NAMES = {'accounts.json', 'launcher_accounts.json', 'servers.dat', 'options.txt', 'session.lock',
                   'usercache.json', 'whitelist.json', 'ops.json', 'banned-players.json', 'banned-ips.json'}


def sha256(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def normalized(path: str) -> str:
    if '\\' in path or ':' in path or any(ord(c) < 32 for c in path):
        raise PublicationError('Invalid publication path')
    p = PurePosixPath(path)
    if p.is_absolute() or not path or any(part in ('', '.', '..') for part in path.split('/')):
        raise PublicationError('Invalid publication path')
    return p.as_posix()


def load_policy(root: Path) -> dict:
    policy = json.loads((root / 'publication-manifest.json').read_text('utf-8'))
    if policy.get('schemaVersion') != 1:
        raise PublicationError('Unsupported publication manifest')
    for path in policy['files'] + policy['trees'] + list(policy['binaryFiles']):
        normalized(path)
    return policy


def allowed(path: str, policy: dict) -> bool:
    path = normalized(path)
    parts = path.split('/')
    if any(part.lower() in FORBIDDEN_PARTS for part in parts) or parts[-1].lower() in FORBIDDEN_NAMES:
        return False
    if any(fnmatch.fnmatchcase(path, pattern) for pattern in policy['exclude']):
        return False
    return path in policy['files'] or any(path.startswith(tree + '/') for tree in policy['trees'])


def assert_local_file(root: Path, relative: str) -> Path:
    path = root / normalized(relative)
    if not path.resolve().is_relative_to(root.resolve()):
        raise PublicationError(f'{relative}: path escapes publication root')
    for part in (path, *path.parents):
        if part == root.parent:
            break
        if part.is_symlink() or (hasattr(part, 'is_junction') and part.is_junction()):
            raise PublicationError(f'{relative}: symbolic links/junctions are forbidden')
    if not path.is_file():
        raise PublicationError(f'{relative}: required file is missing')
    return path


def collect(root: Path, policy: dict) -> list[str]:
    result = set(policy['files'])
    for tree in policy['trees']:
        base = root / tree
        if not base.is_dir():
            raise PublicationError(f'{tree}: required directory is missing')
        for current, directories, files in os.walk(base, followlinks=False):
            for name in list(directories):
                child = Path(current) / name
                relative = child.relative_to(root).as_posix()
                if child.is_symlink() or (hasattr(child, 'is_junction') and child.is_junction()):
                    raise PublicationError(f'{relative}: symbolic links/junctions are forbidden')
                if not allowed(relative + '/placeholder', policy):
                    directories.remove(name)
            for name in files:
                relative = (Path(current) / name).relative_to(root).as_posix()
                if allowed(relative, policy):
                    result.add(relative)
    for relative in sorted(result):
        if not allowed(relative, policy):
            raise PublicationError(f'{relative}: forbidden publication path')
        assert_local_file(root, relative)
    return sorted(result)


def scan(relative: str, data: bytes, policy: dict, historical: bool = False) -> list[str]:
    relative = normalized(relative)
    errors = []
    if not allowed(relative, policy):
        return [f'{relative}: forbidden publication path']
    if len(data) > policy['maxFileBytes']:
        return [f'{relative}: exceeds publication file-size limit']
    expected = policy['binaryFiles'].get(relative)
    if expected:
        reviewed = {expected}
        if historical:
            reviewed.update(policy.get('reviewedHistoricalBinaryHashes', {}).get(relative, []))
        if sha256(data) not in reviewed:
            errors.append(f'{relative}: binary differs from reviewed manifest hash')
        # Metadata-bearing originals are retained byte-for-byte; inspect their
        # printable bytes too. Provenance/licensing is never removed to pass a scan.
        text = data.decode('latin-1')
    else:
        suffix = PurePosixPath(relative).suffix.lower()
        if suffix not in policy['textExtensions'] and relative not in policy['extensionlessTextFiles']:
            return [f'{relative}: undocumented binary or file type']
        try:
            text = data.decode('utf-8')
        except UnicodeDecodeError:
            return [f'{relative}: expected UTF-8 text']
        if '\x00' in text:
            errors.append(f'{relative}: binary content in text file')
    for name, pattern in RULES:
        if pattern.search(text):
            errors.append(f'{relative}: {name}')
    # Public third-party license attribution is an explicit exception. Noreply
    # commit identity is also safe; any other email needs deliberate review.
    if not (relative.startswith('src/main/resources/META-INF/licenses/') or '/licenses/' in relative):
        if any(not match.group().lower().endswith('@users.noreply.github.com')
               and match.group().lower() != 'noreply@github.com' for match in EMAIL.finditer(text)):
            errors.append(f'{relative}: unreviewed email address')
    return errors


def scan_tree(root: Path, policy: dict) -> tuple[list[str], int]:
    files = collect(root, policy)
    errors, total = [], 0
    for relative in files:
        data = assert_local_file(root, relative).read_bytes()
        total += len(data)
        errors.extend(scan(relative, data, policy))
    if total > policy['maxTotalBytes']:
        errors.append('Publication payload exceeds total-size limit')
    return errors, len(files)


def git(root: Path, *args: str) -> bytes:
    result = subprocess.run(['git', '-C', str(root), *args], capture_output=True, check=False)
    if result.returncode:
        raise PublicationError('Git inspection failed; no credential or command output is printed')
    return result.stdout


def scan_staged(root: Path, policy: dict) -> tuple[list[str], int]:
    records = git(root, 'ls-files', '--stage', '-z').split(b'\x00')
    errors, count, total = [], 0, 0
    for record in filter(None, records):
        header, raw_path = record.split(b'\t', 1)
        mode, oid, stage = header.decode('ascii').split()
        relative = raw_path.decode('utf-8')
        count += 1
        if mode not in ('100644', '100755') or stage != '0':
            errors.append(f'{relative}: non-regular or unmerged index entry')
            continue
        size = int(git(root, 'cat-file', '-s', oid))
        total += size
        if count > policy['maxHistoryObjects'] or total > policy['maxTotalBytes']:
            raise PublicationError('Git index exceeds bounded publication size limits')
        if size > policy['maxFileBytes']:
            errors.append(f'{relative}: exceeds publication file-size limit')
            continue
        errors.extend(scan(relative, git(root, 'cat-file', 'blob', oid), policy))
    if not count:
        errors.append('No staged/tracked files found')
    return errors, count


def scan_history(root: Path, policy: dict) -> tuple[list[str], int]:
    # Scan all reachable branches/tags, including removed files in older commits.
    # This is deliberately stricter than only checking the current working tree.
    records = git(root, 'rev-list', '--objects', '--all').decode('utf-8').splitlines()
    if len(records) > policy['maxHistoryObjects']:
        raise PublicationError('History is too large for the bounded publication scan')
    errors, count, total = [], 0, 0
    identities = policy.get('allowedCommitIdentities', [])
    for entry in git(root, 'log', '--all', '--format=%H%x09%an%x09%ae%x09%cn%x09%ce').decode('utf-8').splitlines():
        fields = entry.split('\t')
        if len(fields) != 5:
            errors.append('Unparseable commit identity metadata')
            continue
        oid, author, email, committer, commit_email = fields
        if {'name': author, 'email': email} not in identities or {'name': committer, 'email': commit_email} not in identities:
            errors.append(f'{oid[:12]}: unreviewed commit identity; personal values are not printed')
    for record in records:
        oid, _, relative = record.partition(' ')
        if not relative or git(root, 'cat-file', '-t', oid).strip() != b'blob':
            continue
        count += 1
        size = int(git(root, 'cat-file', '-s', oid))
        total += size
        if total > policy.get('maxHistoryBytes', 268435456):
            raise PublicationError('Git history exceeds bounded publication size limits')
        if size > policy['maxFileBytes']:
            errors.append(f'{relative}: historical object exceeds file-size limit')
            continue
        errors.extend(scan(relative, git(root, 'cat-file', 'blob', oid), policy, historical=True))
    if not count:
        errors.append('No committed history found')
    return errors, count


def scan_archive(path: Path, policy: dict, expected_files: set[str] | None = None) -> tuple[list[str], int]:
    errors, count, total = [], 0, 0
    with zipfile.ZipFile(path) as archive:
        seen = set()
        for entry in archive.infolist():
            if entry.is_dir():
                continue
            relative = normalized(entry.filename)
            count += 1
            if relative in seen:
                errors.append(f'{relative}: duplicate archive member')
                continue
            seen.add(relative)
            mode = entry.external_attr >> 16
            if stat.S_ISLNK(mode):
                errors.append(f'{relative}: archive symlink is forbidden')
                continue
            total += entry.file_size
            if entry.file_size > policy['maxFileBytes'] or total > policy['maxTotalBytes']:
                errors.append(f'{relative}: archive exceeds publication size limits')
                continue
            errors.extend(scan(relative, archive.read(entry), policy))
    # Every standalone archive must retain required build files, licenses and reviewed assets.
    # A current-source export additionally has to match the full collected member set exactly.
    required = set(policy['files']) | set(policy['binaryFiles'])
    expected = required if expected_files is None else required | set(expected_files)
    for relative in sorted(expected - seen):
        errors.append(f'{relative}: required publication file is missing from archive')
    if expected_files is not None:
        for relative in sorted(seen - expected):
            errors.append(f'{relative}: unexpected archive member for current publication tree')
    if not count:
        errors.append('Archive contains no files')
    return errors, count
