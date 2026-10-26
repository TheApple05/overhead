"""Retain native asset-update evidence unchanged; validate the client-only release.

Usage: python tools/retain_asset_update_qa.py --vanilla <report-dir> --sodium <report-dir> --jar <jar>
The report directories must contain successful parent, sprite, arrow and cloud reports.
Original screenshots are copied byte-for-byte, with a SHA-256 ledger. No image editing.
"""
import argparse
import hashlib
import json
from pathlib import Path
import shutil
import struct
import xml.etree.ElementTree as ET
import zipfile

ROOT = Path(__file__).resolve().parent.parent
DEST = ROOT / 'docs/data/asset-update'


def digest(data):
    return hashlib.sha256(data).hexdigest()


def resolve(value):
    path = (ROOT / value).resolve()
    path.relative_to(ROOT)
    return path


def read(path):
    return json.loads(path.read_text('utf-8'))


def retain(source, target):
    target.parent.mkdir(parents=True, exist_ok=True)
    shutil.copyfile(source, target)
    original, copied = source.read_bytes(), target.read_bytes()
    if original != copied:
        raise ValueError(f'Copy differs: {source}')
    return {'path': str(target.relative_to(ROOT)).replace('\\', '/'),
            'bytes': len(copied), 'sha256': digest(copied)}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--vanilla', required=True)
    parser.add_argument('--sodium', required=True)
    parser.add_argument('--jar', required=True)
    args = parser.parse_args()
    jar = resolve(args.jar)
    suites = [ET.parse(path).getroot() for path in (ROOT / 'build/test-results/test').glob('TEST-*.xml')]
    units = {key: sum(int(suite.get(key, 0)) for suite in suites)
             for key in ('tests', 'failures', 'errors', 'skipped')}
    if units['tests'] < 156 or any(units[key] for key in ('failures', 'errors', 'skipped')):
        raise ValueError(f'Unit test results are incomplete or failing: {units}')
    with zipfile.ZipFile(jar) as archive:
        names = archive.namelist()
        metadata = json.loads(archive.read('fabric.mod.json'))
        if metadata['environment'] != 'client' or any('dev/overhead/qa/' in name for name in names):
            raise ValueError('Release contains QA classes or is not client-only')
        atlas = archive.read('assets/overhead/textures/misc/materials.png')
        if struct.unpack('>II', atlas[16:24]) != (1024, 1024):
            raise ValueError('Release atlas dimensions differ from renderer')
        imported = 0
        for folder in ('particular', 'enchanted_books', 'aaa_particles'):
            base = f'assets/overhead/textures/{folder}/'
            manifest = json.loads(archive.read(base + 'manifest.json'))
            for entry in manifest['files']:
                if digest(archive.read(base + entry['filename'])) != entry['sha256']:
                    raise ValueError(f'Packaged original hash differs: {entry["filename"]}')
                imported += 1
            license_data = archive.read(manifest['license']['packagedPath'])
            if digest(license_data) != manifest['license']['sha256']:
                raise ValueError(f'Packaged license differs: {folder}')
        if imported != 51:
            raise ValueError(f'Expected 51 sprite originals, found {imported}')
        for required in ('META-INF/licenses/real-arrow-tip.txt', 'META-INF/licenses/brays-better-bow-and-arrows.txt',
                         'resourcepacks/arrow_art/pack.mcmeta'):
            if required not in names:
                raise ValueError(f'Release is missing {required}')
        arrow_manifest = read(ROOT / 'docs/data/arrow-assets.json')
        for entry in arrow_manifest['files']:
            target = entry['target'].removeprefix('src/client/resources/').removeprefix('src/main/resources/')
            if digest(archive.read(target)) != entry['targetSha256']:
                raise ValueError(f'Packaged arrow asset hash differs: {target}')
    summary = {'release': {'file': str(jar.relative_to(ROOT)), 'version': metadata['version'],
                           'sha256': digest(jar.read_bytes()), 'bytes': jar.stat().st_size,
                           'clientOnly': True, 'qaClasses': False, 'spriteOriginals': imported,
                           'arrowAssetFiles': len(arrow_manifest['files'])},
               'units': units, 'profiles': {},
               'scope': 'Controlled native sprite, book, arrow and cloud diagnostics. Prior ocean coverage/performance belong to the recorded 0.2.0 revision.'}
    for profile, directory in (('vanilla-opengl', args.vanilla), ('sodium-opengl', args.sodium)):
        source = resolve(directory)
        parent = read(source / 'report.json')
        if parent.get('status') != 'passed':
            raise ValueError(f'Parent native report did not pass: {source}')
        if profile.startswith('sodium') == (parent.get('sodiumVersion', 'absent') == 'absent'):
            raise ValueError(f'Unexpected Sodium state: {source}')
        children = {}
        for filename in ('particular-report.json', 'arrows/arrow-visual-report.json', 'cloud-report.json'):
            data = read(source / filename)
            if 'pass' not in data.get('status', '').lower() or data.get('failure'):
                raise ValueError(f'Child native report did not pass: {source / filename}')
            children[filename] = data
        target = DEST / profile
        ledger = []
        for path in sorted(source.rglob('*')):
            if path.is_file() and path.suffix in ('.json', '.png'):
                ledger.append(retain(path, target / path.relative_to(source)))
        (target / 'retained-files.json').write_text(json.dumps(ledger, indent=2), 'utf-8')
        summary['profiles'][profile] = {'parent': parent, 'children': children, 'files': ledger}
    summary['productionSources'] = {str(path.relative_to(ROOT)).replace('\\', '/'): digest(path.read_bytes())
                                    for base in ('src/main', 'src/client')
                                    for path in sorted((ROOT / base).rglob('*')) if path.is_file()}
    DEST.mkdir(parents=True, exist_ok=True)
    (DEST / 'summary.json').write_text(json.dumps(summary, indent=2), 'utf-8')
    print(json.dumps({'summary': str(DEST / 'summary.json'), 'version': metadata['version'],
                      'tests': units, 'jarSha256': summary['release']['sha256']}, indent=2))


if __name__ == '__main__':
    main()
