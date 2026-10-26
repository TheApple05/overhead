"""Regression tests for the publication boundary; no service credentials are used."""
import copy
import importlib.util
import io
import json
import os
from pathlib import Path
import stat
import tempfile
import unittest
from unittest.mock import patch
import zipfile
from publication_policy import PublicationError, allowed, assert_local_file, collect, normalized, scan, scan_archive, scan_staged, scan_history, sha256
from package_public_source import package


def policy():
    return {'schemaVersion': 1, 'files': ['README.md'], 'trees': ['src'], 'exclude': ['**/__pycache__/**'],
            'binaryFiles': {}, 'textExtensions': ['.md', '.java', '.json', '.txt'], 'extensionlessTextFiles': [],
            'maxFileBytes': 1024, 'maxTotalBytes': 4096, 'maxHistoryObjects': 100}


class PublicationTests(unittest.TestCase):
    def package_fixture(self, root):
        p = policy()
        p['files'] += ['.gitignore', '.gitattributes', '.github/workflows/verify.yml', '.githooks/pre-push',
                       'gradlew', 'publication-manifest.json']
        p['extensionlessTextFiles'] += ['.gitignore', '.gitattributes', '.githooks/pre-push', 'gradlew']
        p['textExtensions'] += ['.yml']
        p['maxFileBytes'] = 8192; p['maxTotalBytes'] = 32768
        original = b'original asset\x00bytes'
        p['binaryFiles']['src/original.png'] = sha256(original)
        payload = {'README.md': b'public\n', '.gitignore': b'build/\r\n', '.gitattributes': b'*.java text eol=lf\n',
                   '.github/workflows/verify.yml': b'name: check\n', '.githooks/pre-push': b'#!/bin/sh\nexit 0\n',
                   'gradlew': b'#!/bin/sh\nexit 0\n', 'src/Required.java': b'class Required {}\n',
                   'src/original.png': original, 'publication-manifest.json': json.dumps(p).encode()}
        for relative, data in payload.items():
            path = root / relative; path.parent.mkdir(parents=True, exist_ok=True); path.write_bytes(data)
        (root / 'build').mkdir(exist_ok=True)
        verified = root / 'build/publication-files.json'
        verified.write_text(json.dumps({'files': {relative: sha256(data) for relative, data in payload.items()}}), 'utf-8')
        return p, payload, verified

    def test_traversal_and_absolute_paths_are_rejected(self):
        for name in ('../README.md', '/README.md', 'src/../private.json', 'src//x.java', 'src\\x.java', 'drive:x.java'):
            with self.subTest(name=name), self.assertRaises(PublicationError):
                normalized(name)

    def test_runtime_and_unknown_payloads_are_not_allowed(self):
        p = policy()
        for name in ('build/private.json', 'docs/data/raw.json', 'src/logs/latest.json', 'src/accounts.json', 'src/servers.dat'):
            with self.subTest(name=name):
                self.assertFalse(allowed(name, p))
        self.assertTrue(allowed('src/main/java/Example.java', p))
        self.assertTrue(scan('src/unexpected.jar', b'not a reviewed archive', p))

    def test_secret_findings_do_not_contain_the_matched_value(self):
        fake = 'gh' + 'p_' + 'z' * 36
        errors = scan('README.md', fake.encode(), policy())
        self.assertTrue(any('github-token' in error for error in errors))
        self.assertTrue(all(fake not in error for error in errors))
        private_path = chr(67) + ':/' + 'Users' + '/example/private'
        self.assertTrue(any('private-user-path' in error for error in scan('README.md', private_path.encode(), policy())))

    def test_changed_binary_requires_an_explicit_reviewed_hash(self):
        p = policy(); p['binaryFiles']['src/art.png'] = sha256(b'reviewed image')
        self.assertEqual([], scan('src/art.png', b'reviewed image', p))
        self.assertTrue(any('binary differs' in error for error in scan('src/art.png', b'changed image', p)))
        p['reviewedHistoricalBinaryHashes'] = {'src/art.png': [sha256(b'previously reviewed')]}
        self.assertEqual([], scan('src/art.png', b'previously reviewed', p, historical=True))
        self.assertTrue(scan('src/art.png', b'previously reviewed', p))

    def test_index_scans_the_staged_blob_instead_of_safe_working_content(self):
        secret = ('gh' + 'p_' + 'q' * 36).encode()
        def fake_git(root, *args):
            if args == ('ls-files', '--stage', '-z'): return b'100644 abcd 0\tREADME.md\x00'
            if args[:2] == ('cat-file', '-s'): return str(len(secret)).encode()
            if args[:2] == ('cat-file', 'blob'): return secret
            raise AssertionError(args)
        with patch('publication_policy.git', fake_git):
            errors, count = scan_staged(Path('.'), policy())
        self.assertEqual(1, count)
        self.assertTrue(any('github-token' in error for error in errors))

    def test_deleted_historical_files_and_personal_commit_identity_are_rejected(self):
        email = 'private' + '@' + 'example.invalid'
        def fake_git(root, *args):
            if args == ('rev-list', '--objects', '--all'): return b'abcd docs/data/private.json\n'
            if args[0] == 'log': return f'commit\tPersonal Name\t{email}\tPersonal Name\t{email}\n'.encode()
            if args[:2] == ('cat-file', '-t'): return b'blob\n'
            if args[:2] == ('cat-file', '-s'): return b'2\n'
            if args[:2] == ('cat-file', 'blob'): return b'{}'
            raise AssertionError(args)
        with patch('publication_policy.git', fake_git):
            errors, count = scan_history(Path('.'), policy())
        self.assertEqual(1, count)
        self.assertTrue(any('forbidden publication path' in error for error in errors))
        self.assertTrue(any('unreviewed commit identity' in error for error in errors))
        self.assertTrue(all(email not in error for error in errors))

    def test_third_party_attribution_is_preserved_without_allowing_credentials(self):
        email = ('author' + '@' + 'upstream.example').encode()
        path = 'src/main/resources/META-INF/licenses/upstream.txt'
        self.assertEqual([], scan(path, email, policy()))
        self.assertTrue(scan('README.md', email, policy()))
        private_key = ('-----BEGIN ' + 'PRIVATE KEY-----').encode()
        self.assertTrue(scan(path, private_key, policy()))

    def test_export_collects_only_explicit_source_and_document_paths(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory); (root / 'src').mkdir(); (root / 'docs/data').mkdir(parents=True)
            (root / 'README.md').write_text('public'); (root / 'src/Example.java').write_text('class Example {}')
            (root / 'docs/data/raw.json').write_text('private evidence')
            self.assertEqual(['README.md', 'src/Example.java'], collect(root, policy()))

    def test_symlink_cannot_escape_or_enter_the_export(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory); (root / 'src').mkdir(); (root / 'outside.java').write_text('data')
            try:
                (root / 'src/link.java').symlink_to(root / 'outside.java')
            except (OSError, NotImplementedError):
                # Windows may deny unprivileged symlink creation. Exercise the
                # same OS-reported link boundary without requiring elevation.
                (root / 'src/link.java').write_text('data')
                with patch.object(Path, 'is_symlink', lambda p: p.name == 'link.java'):
                    with self.assertRaises(PublicationError):
                        assert_local_file(root, 'src/link.java')
                return
            with self.assertRaises(PublicationError):
                assert_local_file(root, 'src/link.java')

    def test_archive_checks_member_paths_duplicates_and_sizes(self):
        with tempfile.TemporaryDirectory() as directory:
            archive = Path(directory) / 'source.zip'
            with zipfile.ZipFile(archive, 'w') as z:
                z.writestr('README.md', 'public'); z.writestr('src/Big.java', 'x' * 1025)
            errors, count = scan_archive(archive, policy())
            self.assertEqual(2, count)
            self.assertTrue(any('size' in error for error in errors))
            with zipfile.ZipFile(archive, 'w') as z:
                entry = zipfile.ZipInfo('src/link.java'); entry.external_attr = (stat.S_IFLNK | 0o777) << 16
                z.writestr(entry, '../outside')
            errors, _ = scan_archive(archive, policy())
            self.assertTrue(any('symlink' in error for error in errors))

    def test_archive_requires_explicit_hidden_nested_and_reviewed_binary_files(self):
        p = policy()
        p['files'] += ['.gitignore', '.gitattributes', '.github/workflows/verify.yml', 'docs/data/provenance.json']
        p['extensionlessTextFiles'] += ['.gitignore', '.gitattributes']
        p['textExtensions'] += ['.yml']
        p['binaryFiles']['src/art.png'] = sha256(b'reviewed image')
        payload = {'README.md': b'public', '.gitignore': b'build/', '.gitattributes': b'*.java text eol=lf',
                   '.github/workflows/verify.yml': b'name: check', 'docs/data/provenance.json': b'{}',
                   'src/art.png': b'reviewed image'}
        with tempfile.TemporaryDirectory() as directory:
            archive = Path(directory) / 'source.zip'
            for missing in payload:
                with self.subTest(missing=missing):
                    with zipfile.ZipFile(archive, 'w') as z:
                        for relative, data in payload.items():
                            if relative != missing: z.writestr(relative, data)
                    errors, _ = scan_archive(archive, p)
                    self.assertIn(f'{missing}: required publication file is missing from archive', errors)

    def test_current_export_archive_must_match_the_full_collected_member_set(self):
        with tempfile.TemporaryDirectory() as directory:
            archive = Path(directory) / 'source.zip'
            expected = {'README.md', 'src/Required.java'}
            with zipfile.ZipFile(archive, 'w') as z:
                z.writestr('README.md', 'public'); z.writestr('src/Extra.java', 'class Extra {}')
            errors, _ = scan_archive(archive, policy(), expected)
            self.assertIn('src/Required.java: required publication file is missing from archive', errors)
            self.assertIn('src/Extra.java: unexpected archive member for current publication tree', errors)
            with zipfile.ZipFile(archive, 'w') as z:
                z.writestr('README.md', 'public'); z.writestr('src/Required.java', 'class Required {}')
            self.assertEqual(([], 2), scan_archive(archive, policy(), expected))

    def test_source_packager_preserves_hidden_files_exact_bytes_modes_and_deterministic_roundtrip(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory); p, payload, verified = self.package_fixture(root)
            first = root / 'build/distributions/first.zip'
            self.assertEqual(len(payload), package(root, verified, first))
            for relative in payload:
                os.utime(root / relative, (1700000000, 1700000000))
            second = root / 'build/distributions/second.zip'
            self.assertEqual(len(payload), package(root, verified, second))
            self.assertEqual(first.read_bytes(), second.read_bytes())
            with zipfile.ZipFile(first) as archive:
                self.assertEqual(sorted(payload), archive.namelist())
                self.assertEqual(b'', archive.comment)
                for relative, data in payload.items():
                    entry = archive.getinfo(relative)
                    self.assertEqual(data, archive.read(relative))
                    self.assertEqual((1980, 1, 1, 0, 0, 0), entry.date_time)
                    self.assertEqual(3, entry.create_system)
                    self.assertEqual(0o755 if relative in ('gradlew', '.githooks/pre-push') else 0o644,
                                     stat.S_IMODE(entry.external_attr >> 16))
                clean = root / 'roundtrip'; archive.extractall(clean)
            self.assertEqual(([], len(payload)), scan_archive(first, p, set(payload)))
            (clean / 'build').mkdir(); (clean / 'build/publication-files.json').write_bytes(verified.read_bytes())
            rebuilt = clean / 'build/distributions/rebuilt.zip'
            package(clean, clean / 'build/publication-files.json', rebuilt)
            self.assertEqual(first.read_bytes(), rebuilt.read_bytes())

    def test_source_packager_rejects_stale_hashes_and_incomplete_lists_without_replacing_artifacts(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory); _, _, verified = self.package_fixture(root)
            archive = root / 'build/distributions/source.zip'; archive.parent.mkdir()
            archive.write_bytes(b'previous artifact')
            (root / '.gitignore').write_bytes(b'changed after verification')
            with self.assertRaisesRegex(PublicationError, 'source changed after publication verification'):
                package(root, verified, archive)
            self.assertEqual(b'previous artifact', archive.read_bytes())
            hashes = json.loads(verified.read_text()); del hashes['files']['.gitattributes']
            verified.write_text(json.dumps(hashes), 'utf-8')
            with self.assertRaisesRegex(PublicationError, 'does not match'):
                package(root, verified, archive)
            self.assertEqual(b'previous artifact', archive.read_bytes())
            self.assertEqual([], list(archive.parent.glob('.publication-*.tmp')))

    def test_source_packager_output_is_scoped_to_build_distributions(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory); _, _, verified = self.package_fixture(root)
            with self.assertRaisesRegex(PublicationError, 'inside build/distributions'):
                package(root, verified, root / 'outside.zip')
            self.assertFalse((root / 'outside.zip').exists())


if __name__ == '__main__':
    unittest.main()
