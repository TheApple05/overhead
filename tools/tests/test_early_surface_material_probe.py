"""Synthetic surface isolation contracts only; never start Java, Minecraft or a GPU."""
import copy
import hashlib
from pathlib import Path
import struct
import sys
import tempfile
import unittest
import zlib

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from early_surface_material_probe import (CLASS_HASHES, MODES, SURFACE_PROBE_JAR_SHA256,
    SURFACE_PROBE_POLICY, SURFACE_PROBE_STATUS, validate_surface_material_probe_report)
from early_ocean_pixels import canonical_hash, validate_pixel_controls
from test_early_ocean_pixels import fixture as ordinary_pixel_fixture


def png():
    def chunk(name, data):
        return struct.pack('>I', len(data)) + name + data + struct.pack('>I', zlib.crc32(name + data))
    return (b'\x89PNG\r\n\x1a\n' + chunk(b'IHDR', struct.pack('>IIBBBBB', 1920, 1080, 8, 2, 0, 0, 0))
            + chunk(b'IDAT', zlib.compress(bytes((1920 * 3 + 1) * 1080), 1)) + chunk(b'IEND', b''))


PNG = png()


def fixture(root):
    helper = 'dev/overhead/qa/SurfaceMaterialProbe'
    identity = {'evidenceJarSha256': SURFACE_PROBE_JAR_SHA256, 'qaHarness': {
        'sourceSha256': 'a' * 64, 'classSha256': 'b' * 64,
        'sourceFiles': {'java/' + helper + '.java': 'c' * 64}, 'classFiles': {helper + '.class': 'd' * 64}}}
    ledger = {'schemaVersion': 1, 'policy': SURFACE_PROBE_POLICY, 'status': SURFACE_PROBE_STATUS,
        'productionJarSha256': SURFACE_PROBE_JAR_SHA256, 'qaSourceSha256': 'a' * 64, 'qaClassSha256': 'b' * 64,
        'abi': {'policy': SURFACE_PROBE_POLICY, 'productionJarSha256': SURFACE_PROBE_JAR_SHA256,
                'classSha256': CLASS_HASHES.copy(), 'verifiedComplete': True, 'readsOrWritesWorldState': False},
        'expectedStations': 3, 'expectedAdditionalPngs': 12, 'timingOrPerformanceAcceptance': False,
        'additionalWorldQueries': 0, 'forcedActors': 0, 'normalControlRecordsPreserved': True,
        'sceneFreezeRestored': True, 'filterRestored': True, 'scope': 'Diagnostic material associations only; no acceptance.', 'stations': []}
    report = {'runtimeIdentity': identity, 'integratedPixelControls': {'pairs': []}, 'surfaceMaterialProbe': ledger}
    for index in range(3):
        camera = {'x': index * 256., 'y': 65., 'z': .5, 'yaw': -90., 'pitch': 24.}
        foot = {'x': index * 256., 'y': 63.38, 'z': .5}
        pair = {'station': index, 'view': 'surface', 'routeDistanceBlocks': index * 256.,
                'sceneTimeBefore': 90., 'sceneTimeAfter': 90., 'on': {'camera': camera,
                'playerFootPosition': foot, 'playerEyeHeight': 1.62}}
        report['integratedPixelControls']['pairs'].append(pair)
        station = {'station': index, 'view': 'surface', 'routeDistanceBlocks': index * 256.,
            'sceneTimeBefore': 90., 'sceneTimeAfter': 90., 'sourceSurfaceStable': True,
            'settingsUnchanged': True, 'normalPairRecordsPreserved': True, 'sourceSurfaceSha256': '1' * 64, 'frames': []}
        ledger['stations'].append(station)
        for mi, mode in enumerate(MODES):
            source = '1' * 64; submitted = source if mode == 'ALL' else str(mi + 2) * 64
            filename = f'early-pixels-surface-s{index}-material-{mode.lower()}.png'
            (root / filename).write_bytes(PNG)
            count = 25 if mode == 'FIFTH_ONLY' else 12 if mode == 'QUARTER_ONLY' else 40
            frame = {'policy': SURFACE_PROBE_POLICY, 'mode': mode, 'role': mode, 'selectionGeneration': index * 4 + mi + 1,
                'observedExtractions': 3, 'solidAndTranslucentIdentityPreserved': True, 'sourceArraysNeverWritten': True,
                'originalExtractionCountersPreserved': True, 'shaderLightNullPreserved': True,
                'solidSha256': '2' * 64, 'translucentSha256': '3' * 64, 'sourceSurfaceSha256': source,
                'submittedSurfaceSha256': submitted, 'fifthQuads': 25, 'quarterQuads': 12, 'foamQuads': 1,
                'otherMaterialQuads': 2, 'sourceQuads': 40, 'submittedQuads': count, 'removedQuads': 40 - count,
                'sourceSurfaceVertices': 240, 'submittedSurfaceVertices': count * 6,
                'sourceSolidVertices': 3, 'sourceTranslucentVertices': 3,
                'materialTileQuads': {'14': 37, '3': 1, '4': 1, '6': 1}, 'width': 1920, 'height': 1080,
                'sceneTime': 90., 'camera': copy.deepcopy(camera), 'playerFootPosition': copy.deepcopy(foot),
                'playerEyeHeight': 1.62, 'window': {'presentationEligible': True, 'vsync': False,
                'configuredFpsLimit': 60, 'effectiveFpsLimit': 60}, 'file': filename,
                'sha256': hashlib.sha256(PNG).hexdigest()}
            for prefix, surface in (('source', source), ('submitted', submitted)):
                frame[prefix + 'GeometrySha256'] = hashlib.sha256(('2' * 64 + '3' * 64 + surface).encode('ascii')).hexdigest()
            station['frames'].append(frame)
    return report


def validate(report, root, **overrides):
    return validate_surface_material_probe_report(report, **{'requested': True, 'mode': 'pixels',
        'production_jar_sha256': SURFACE_PROBE_JAR_SHA256, 'root': root, **overrides})


def combined_fixture(root):
    """Portable actual-protocol shape: ordinary18 plus declared4x3 originals, no live report input."""
    ordinary = ordinary_pixel_fixture(root)
    supplemental = fixture(root)
    ordinary['runtimeIdentity']['evidenceJarSha256'] = SURFACE_PROBE_JAR_SHA256
    harness = ordinary['runtimeIdentity']['qaHarness']
    harness['sourceFiles'].update(supplemental['runtimeIdentity']['qaHarness']['sourceFiles'])
    harness['classFiles'].update(supplemental['runtimeIdentity']['qaHarness']['classFiles'])
    controls = ordinary['integratedPixelControls']
    controls['productionJarSha256'] = SURFACE_PROBE_JAR_SHA256
    controls['runtimeIdentitySha256'] = canonical_hash(ordinary['runtimeIdentity'])
    ledger = supplemental['surfaceMaterialProbe']
    ledger['qaSourceSha256'], ledger['qaClassSha256'] = harness['sourceSha256'], harness['classSha256']
    for station in ledger['stations']:
        pair = next(p for p in controls['pairs'] if p['view'] == 'surface' and p['station'] == station['station'])
        station['sceneTimeBefore'], station['sceneTimeAfter'] = pair['sceneTimeBefore'], pair['sceneTimeAfter']
        station['routeDistanceBlocks'] = pair['routeDistanceBlocks']
        for frame in station['frames']:
            frame['sceneTime'] = pair['sceneTimeBefore']
            for field in ('camera', 'playerFootPosition', 'playerEyeHeight'):
                frame[field] = copy.deepcopy(pair['on'][field])
    ordinary['surfaceMaterialProbe'] = ledger
    return ordinary


class SurfaceMaterialGuardTests(unittest.TestCase):
    def test_exact_ordinary_and_fully_validated_supplemental_union_keeps_calibration18(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory); report = combined_fixture(root); before = copy.deepcopy(report)
            actual = validate_pixel_controls(report, root)
            self.assertEqual((12, 6, 6), (len(actual['off']), len(actual['on']), len(actual['pairs'])))
            self.assertEqual(18, len({p['path'] for p in actual['off'] + actual['on']}))
            self.assertEqual(30, len(list(root.glob('early-pixels-*.png'))))
            self.assertEqual(before, report)

    def test_union_does_not_ignore_unknown_missing_or_unrequested_supplemental_images(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory); report = combined_fixture(root)
            extra = root / 'early-pixels-unledgered.png'; extra.write_bytes(PNG)
            with self.assertRaisesRegex(ValueError, 'Unledgered'): validate_pixel_controls(report, root)
            extra.unlink()
            missing_ledger = copy.deepcopy(report); missing_ledger.pop('surfaceMaterialProbe')
            with self.assertRaisesRegex(ValueError, 'Unledgered'): validate_pixel_controls(missing_ledger, root)
            with self.assertRaisesRegex(ValueError, 'unrequested'): validate(report, root, requested=False)
            (root / report['surfaceMaterialProbe']['stations'][1]['frames'][2]['file']).unlink()
            with self.assertRaises(ValueError): validate_pixel_controls(report, root)

    def test_union_requires_the_complete_strict_supplemental_ledger(self):
        mutations = [lambda r: r['surfaceMaterialProbe']['stations'].pop(),
            lambda r: r['surfaceMaterialProbe']['stations'][0]['frames'].pop(),
            lambda r: r['surfaceMaterialProbe']['stations'][0]['frames'][1].update(mode='ALL'),
            lambda r: r['surfaceMaterialProbe']['stations'][0]['frames'][1].update(sourceSurfaceSha256='f' * 64),
            lambda r: r['surfaceMaterialProbe']['stations'][0]['frames'][1].update(sha256='f' * 64),
            lambda r: r['surfaceMaterialProbe']['stations'][0]['frames'][1].update(submittedGeometrySha256='f' * 64),
            lambda r: r['surfaceMaterialProbe']['abi'].update(verifiedComplete=False)]
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory); report = combined_fixture(root)
            for mutate in mutations:
                altered = copy.deepcopy(report); mutate(altered)
                with self.subTest(mutation=mutate), self.assertRaises(ValueError): validate_pixel_controls(altered, root)

    def test_complete_originals_are_read_only_and_do_not_grant_acceptance(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory); report = fixture(root); before = copy.deepcopy(report)
            self.assertIsNone(validate(report, root)); self.assertEqual(before, report)
            self.assertTrue(all(p.read_bytes() == PNG for p in root.iterdir()))
            self.assertFalse(report['surfaceMaterialProbe']['timingOrPerformanceAcceptance'])

    def test_missing_or_unrequested_or_wrong_mode_cannot_masquerade(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory); report = fixture(root)
            for change in ({'requested': False}, {'mode': 'timing'}, {'mode': 'allocation'}, {'mode': 'footage'},
                           {'mode': 'detail-probe'}, {'production_jar_sha256': 'f' * 64}, {'requested': 'false'}):
                with self.subTest(change=change), self.assertRaises(ValueError): validate(report, root, **change)
            report.pop('surfaceMaterialProbe')
            with self.assertRaises(KeyError): validate(report, root)
            self.assertIsNone(validate(report, root, requested=False))

    def test_protocol_identity_restoration_and_scope_are_strict(self):
        changes = [('status', 'running'), ('expectedAdditionalPngs', 9), ('timingOrPerformanceAcceptance', True),
            ('additionalWorldQueries', 1), ('forcedActors', 1), ('sceneFreezeRestored', False), ('filterRestored', False),
            ('normalControlRecordsPreserved', False), ('qaClassSha256', 'f' * 64)]
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory); report = fixture(root)
            for key, value in changes:
                altered = copy.deepcopy(report); altered['surfaceMaterialProbe'][key] = value
                with self.subTest(key=key), self.assertRaises(ValueError): validate(altered, root)
            for key in CLASS_HASHES:
                altered = copy.deepcopy(report); altered['surfaceMaterialProbe']['abi']['classSha256'][key] = '0' * 64
                with self.subTest(class_name=key), self.assertRaises(ValueError): validate(altered, root)

    def test_selection_source_digest_counts_pose_and_whole_quads_are_strict(self):
        changes = [('mode', 'ALL'), ('selectionGeneration', 1), ('observedExtractions', 2),
            ('sourceArraysNeverWritten', False), ('originalExtractionCountersPreserved', False),
            ('shaderLightNullPreserved', False), ('sourceSurfaceSha256', 'f' * 64),
            ('sourceGeometrySha256', 'f' * 64), ('submittedGeometrySha256', 'f' * 64),
            ('submittedQuads', 24), ('submittedSurfaceVertices', 149), ('removedQuads', 0),
            ('fifthQuads', 26), ('sceneTime', 91.), ('file', '../outside.png'), ('width', 960), ('sha256', 'f' * 64)]
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory); report = fixture(root)
            for key, value in changes:
                altered = copy.deepcopy(report); altered['surfaceMaterialProbe']['stations'][0]['frames'][1][key] = value
                with self.subTest(key=key), self.assertRaises(ValueError): validate(altered, root)
            for key in ('camera', 'playerFootPosition'):
                altered = copy.deepcopy(report); altered['surfaceMaterialProbe']['stations'][0]['frames'][1][key]['x'] += 1
                with self.subTest(key=key), self.assertRaises(ValueError): validate(altered, root)
            altered = copy.deepcopy(report); altered['surfaceMaterialProbe']['stations'][0]['frames'][1]['window']['presentationEligible'] = False
            with self.assertRaises(ValueError): validate(altered, root)
            altered = copy.deepcopy(report); altered['surfaceMaterialProbe']['stations'][0]['frames'][1]['materialTileQuads']['14'] += 1
            with self.assertRaises(ValueError): validate(altered, root)
            (root / report['surfaceMaterialProbe']['stations'][0]['frames'][0]['file']).unlink()
            with self.assertRaises(ValueError): validate(report, root)


if __name__ == '__main__': unittest.main()
