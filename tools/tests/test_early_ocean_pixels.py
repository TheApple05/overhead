"""CPU-only ledger, path and RGB regressions; no Java, GPU or image packages required."""
import copy
import hashlib
import json
from pathlib import Path
import struct
import sys
import tempfile
import unittest
from unittest.mock import patch
import zlib

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from early_ocean_pixels import (CONTROL_TYPE, HELPER, PIXEL_STATUS, canonical_hash, digest,
                                evidence_path, png_dimensions, validate_pixel_controls, validate_pixel_report)
from measure_early_ocean_frames import bright_mask, count_rgb_rows, crop_start, main, measure


def png(width=1920, height=1080):
    def chunk(name, data):
        return struct.pack('>I', len(data)) + name + data + struct.pack('>I', zlib.crc32(name + data))
    return (b'\x89PNG\r\n\x1a\n' + chunk(b'IHDR', struct.pack('>IIBBBBB', width, height, 8, 2, 0, 0, 0))
            + chunk(b'IDAT', zlib.compress(bytes((width * 3 + 1) * height), 1)) + chunk(b'IEND', b''))


CONTROL_PNG = png()
FRAME_PNG = png(2, 2)
WINDOW = {'presentationEligible': True, 'vsync': False, 'configuredFpsLimit': 60, 'effectiveFpsLimit': 60}


def fixture(root):
    harness = {'scope': 'executed-early-route', 'sourceSha256': 'a' * 64, 'classSha256': 'b' * 64,
               'sourceFiles': {'java/' + HELPER + '.java': 'c' * 64,
                               'resources/overhead.qa.mixins.json': 'd' * 64, 'resources/fabric.mod.json': 'e' * 64},
               'classFiles': {HELPER + '.class': 'f' * 64},
               'runtimeResources': {'resources/overhead.qa.mixins.json': 'd' * 64, 'resources/fabric.mod.json': 'e' * 64}}
    origin = {'kind': 'PATH', 'archiveSha256': ['1' * 64], 'directorySha256': [],
              'inaccessibleOrigins': 0, 'readFailureTypes': [], 'coverage': 'hashed'}
    identity = {'identitySchemaVersion': 3, 'versions': {'minecraft': '26.3', 'overhead': 'fixture', 'overhead-qa': 'fixture'},
                'modOrigins': {name: copy.deepcopy(origin) for name in ('minecraft', 'overhead', 'overhead-qa')},
                'qaHarness': harness, 'evidenceJarSha256': '2' * 64}
    route = {'x': .5, 'z': .5, 'dx': 1.0, 'dz': 0.0, 'length': 512, 'seaLevel': 63,
             'terrainSamples': [{'x': 0, 'z': 0, 'seafloorY': 38, 'biome': 'minecraft:deep_ocean'}]}
    result = {'runtimeIdentity': identity, 'route': route, 'routeSha256': canonical_hash(route),
              'status': PIXEL_STATUS, 'footageOnly': True, 'timingPasses': []}
    ledger = {'schemaVersion': 1, 'status': 'completed_controls_verified', 'controlType': CONTROL_TYPE,
              'runtimeIdentitySha256': canonical_hash(identity), 'routeSha256': result['routeSha256'],
              'productionJarSha256': identity['evidenceJarSha256'], 'qaSourceSha256': harness['sourceSha256'],
              'qaClassSha256': harness['classSha256'], 'expectedOffControls': 12, 'expectedOnControls': 6,
              'sceneFreezeRestored': True, 'rendererHideFlagRestored': True, 'pairs': []}
    result['integratedPixelControls'] = ledger
    for view in ('surface', 'underwater'):
        for station in range(3):
            position = {'x': .5 + 256 * station, 'y': 63 + (-6.8 if view == 'underwater' else .7), 'z': .5}
            pair = {'view': view, 'station': station, 'routeDistanceBlocks': 256 * station, 'controlType': CONTROL_TYPE,
                    'terrainSelectedPosition': position, 'frozenDuringPair': True, 'backgroundSettingsPreserved': True,
                    'sceneTimeBefore': 123.5, 'sceneTimeAfter': 123.5}
            for field, suffix, role, hidden in (('offBefore', 'off-before', 'OFF_BEFORE', True),
                                                ('on', 'on', 'ON', False), ('offAfter', 'off-after', 'OFF_AFTER', True)):
                name = f'early-pixels-{view}-s{station}-{suffix}.png'; (root / name).write_bytes(CONTROL_PNG)
                pair[field] = {'file': name, 'role': role, 'meshHidden': hidden, 'suppressedExtractions': 4 if hidden else 0,
                               'visibleExtractions': 0 if hidden else 4, 'nonEmptyExtractions': 0 if hidden else 4,
                               'window': WINDOW.copy(), 'camera': {**position, 'y': position['y'] + 1.62,
                                   'yaw': -90., 'pitch': 1. if view == 'underwater' else 24.},
                               'playerFootPosition': position.copy(), 'playerEyeHeight': 1.62,
                               'width': 1920, 'height': 1080, 'sha256': hashlib.sha256(CONTROL_PNG).hexdigest()}
            ledger['pairs'].append(pair)
    return result


def add_routes(root, report):
    report['coveragePasses'], report['nativeGameplayVideos'] = [], []
    for view in ('surface', 'underwater'):
        directory = root / f'early-native-{view}-frames'; directory.mkdir()
        frames = [{'index': i, 'clientTick': (i + 1) * 2, 'routeDistance': (i + 1) * 1.6,
                   'seconds': i / 10, 'file': f'frame-{i:06d}.png'} for i in range(320)]
        for frame in frames: (directory / frame['file']).write_bytes(CONTROL_PNG)
        (directory / 'timestamps.json').write_text(json.dumps({'frames': frames}), 'utf-8')
        name = f'early-native-{view}.mp4'; (root / name).write_bytes(b'nonexecuting synthetic video fixture')
        report['nativeGameplayVideos'].append({'frames': 320, 'video': name,
            'timestamps': f'{directory.name}/timestamps.json', 'rawFrameDirectory': directory.name})
        report['coveragePasses'].append({'view': view, 'clientTicks': 640, 'routeDistanceBlocks': 512,
                                        'windowAtStart': WINDOW.copy(), 'windowAtEnd': WINDOW.copy()})


class PixelControlTests(unittest.TestCase):
    def test_exact_complete_control_ledger_accepts_twelve_off_and_six_positive_on(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory); report = fixture(root)
            result = validate_pixel_controls(report, root)
            self.assertEqual(12, len(result['off'])); self.assertEqual(6, len(result['on']))
            self.assertEqual((1920, 1080), png_dimensions(result['on'][0]['path']))

    def test_missing_duplicate_controls_or_unverified_restoration_are_rejected(self):
        mutations = (lambda r: r['integratedPixelControls']['pairs'].pop(),
                     lambda r: r['integratedPixelControls']['pairs'].__setitem__(1, copy.deepcopy(r['integratedPixelControls']['pairs'][0])),
                     lambda r: r['integratedPixelControls'].update(sceneFreezeRestored=False),
                     lambda r: r['integratedPixelControls'].update(rendererHideFlagRestored=False),
                     lambda r: r['integratedPixelControls'].update(expectedOffControls=11))
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory); original = fixture(root)
            for mutate in mutations:
                value = copy.deepcopy(original); mutate(value)
                with self.subTest(mutation=mutate), self.assertRaises(ValueError): validate_pixel_controls(value, root)

    def test_pair_freeze_pose_route_background_and_extraction_guards(self):
        mutations = (lambda p: p.update(sceneTimeAfter=123.55), lambda p: p.update(sceneTimeBefore=float('nan')),
                     lambda p: p.update(sceneTimeBefore=True, sceneTimeAfter=True),
                     lambda p: p.update(routeDistanceBlocks=17), lambda p: p['terrainSelectedPosition'].update(x=99),
                     lambda p: p.update(backgroundSettingsPreserved=False), lambda p: p['on'].update(nonEmptyExtractions=0),
                     lambda p: p['on'].update(nonEmptyExtractions=5), lambda p: p['offBefore'].update(suppressedExtractions=2),
                     lambda p: p['offBefore'].update(visibleExtractions=1), lambda p: p['on']['camera'].update(y=0),
                     lambda p: p['offAfter']['window'].update(effectiveFpsLimit=30),
                     lambda p: p['on'].update(role='OFF_BEFORE'), lambda p: p['on'].update(meshHidden=True))
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory); original = fixture(root)
            for mutate in mutations:
                value = copy.deepcopy(original); mutate(value['integratedPixelControls']['pairs'][0])
                with self.subTest(mutation=mutate), self.assertRaises(ValueError): validate_pixel_controls(value, root)

    def test_consistently_wrong_paired_camera_or_player_cannot_claim_fixed_route_station(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory); original = fixture(root)
            for field, wrong in (('x', 512), ('y', 120), ('z', 42), ('yaw', 45), ('pitch', 1)):
                value = copy.deepcopy(original)
                for role in ('offBefore', 'on', 'offAfter'):
                    value['integratedPixelControls']['pairs'][0][role]['camera'][field] = wrong
                with self.subTest(field=field), self.assertRaisesRegex(ValueError, 'Actual camera'): validate_pixel_controls(value, root)
            value = copy.deepcopy(original)
            for role in ('offBefore', 'on', 'offAfter'):
                entry = value['integratedPixelControls']['pairs'][0][role]
                entry['playerFootPosition']['x'] = 42; entry['camera']['x'] = 42
            with self.assertRaisesRegex(ValueError, 'Actual player'): validate_pixel_controls(value, root)

    def test_png_requires_real_crc_valid_complete_raster_and_filter_bytes(self):
        def chunk(name, data):
            return struct.pack('>I', len(data)) + name + data + struct.pack('>I', zlib.crc32(name + data))
        signature = FRAME_PNG[:8]; header = FRAME_PNG[8:33]; end = FRAME_PNG[-12:]
        invalid = [signature + header + end,  # Valid 45-byte header/end, no raster.
                   signature + header + chunk(b'IDAT', b'') + end,
                   signature + header + chunk(b'IDAT', zlib.compress(bytes(13))) + end,  # Expected14 bytes.
                   signature + header + chunk(b'IDAT', zlib.compress(bytes(15))) + end,
                   signature + header + chunk(b'IDAT', zlib.compress(bytes([5]) + bytes(13))) + end,
                   signature + header + chunk(b'IDAT', zlib.compress(bytes(14))[:-1]) + end,
                   signature + header + chunk(b'IDAT', zlib.compress(bytes(14)) + b'trailing') + end,
                   FRAME_PNG[:-13], FRAME_PNG + b'trailing']
        corrupted = bytearray(FRAME_PNG); corrupted[-14] ^= 1; invalid.append(bytes(corrupted))
        with tempfile.TemporaryDirectory() as directory:
            image = Path(directory) / 'fixture.png'
            image.write_bytes(FRAME_PNG); self.assertEqual((2, 2), png_dimensions(image))
            for index, data in enumerate(invalid):
                image.write_bytes(data)
                with self.subTest(index=index), self.assertRaises(ValueError): png_dimensions(image)

    def test_runtime_route_and_executed_helper_identity_cannot_be_rebound_silently(self):
        mutations = (lambda r: r['runtimeIdentity']['versions'].update(minecraft='different'),
                     lambda r: r['runtimeIdentity']['qaHarness']['sourceFiles'].pop('java/' + HELPER + '.java'),
                     lambda r: r['runtimeIdentity']['qaHarness']['classFiles'].pop(HELPER + '.class'),
                     lambda r: r['runtimeIdentity']['qaHarness']['runtimeResources'].update({'resources/fabric.mod.json': 'stale'}),
                     lambda r: r['route'].update(x=99), lambda r: r['integratedPixelControls'].update(qaClassSha256='0' * 64))
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory); original = fixture(root)
            for mutate in mutations:
                value = copy.deepcopy(original); mutate(value)
                with self.subTest(mutation=mutate), self.assertRaises(ValueError): validate_pixel_controls(value, root)

    def test_tampered_missing_extra_or_wrong_size_images_fail(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory); report = fixture(root); entry = report['integratedPixelControls']['pairs'][0]['on']
            image = root / entry['file']; image.write_bytes(CONTROL_PNG + b'tamper')
            with self.assertRaises(ValueError): validate_pixel_controls(report, root)
            image.unlink()
            with self.assertRaises(ValueError): validate_pixel_controls(report, root)
            image.write_bytes(FRAME_PNG); entry['sha256'] = digest(image)
            with self.assertRaises(ValueError): validate_pixel_controls(report, root)
            image.write_bytes(CONTROL_PNG); entry['sha256'] = digest(image)
            (root / 'early-pixels-unledgered.png').write_bytes(CONTROL_PNG)
            with self.assertRaisesRegex(ValueError, 'Unledgered'): validate_pixel_controls(report, root)

    def test_paths_cannot_traverse_or_read_outside_explicit_evidence_root(self):
        with tempfile.TemporaryDirectory() as directory:
            base = Path(directory); root = base / 'evidence'; root.mkdir(); outside = base / 'outside.png'; outside.write_bytes(FRAME_PNG)
            for path in ('../outside.png', str(outside), '..\\outside.png'):
                with self.subTest(path=path), self.assertRaises(ValueError): evidence_path(root, path, '.png')
            (root / 'inside.png').write_bytes(FRAME_PNG)
            self.assertEqual(root / 'inside.png', evidence_path(root, 'inside.png', '.png'))

    def test_linked_image_rejected_even_if_target_is_inside_evidence(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory); target = root / 'real.png'; target.write_bytes(FRAME_PNG)
            try: (root / 'linked.png').symlink_to(target)
            except OSError: self.skipTest('Host does not allow unprivileged symbolic links')
            with self.assertRaisesRegex(ValueError, 'links'): evidence_path(root, 'linked.png', '.png')

    def test_link_guard_runs_before_any_target_file_read_even_without_host_link_permission(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory); image = root / 'linked.png'
            with patch.object(Path, 'is_symlink', side_effect=lambda: True):
                with self.assertRaisesRegex(ValueError, 'links'): evidence_path(root, image, '.png')

    def test_full_pixel_mode_requires_both_contiguous_native_routes(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory); report = fixture(root); add_routes(root, report)
            self.assertEqual(12, len(validate_pixel_report(report, root)['off']))
            ledger = root / report['nativeGameplayVideos'][1]['timestamps']; data = json.loads(ledger.read_text('utf-8'))
            data['frames'][160]['clientTick'] += 1; ledger.write_text(json.dumps(data), 'utf-8')
            with self.assertRaisesRegex(ValueError, 'sequence'): validate_pixel_report(report, root)

    def test_capture_window_and_mode_are_not_replaced_by_control_success(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory); report = fixture(root); add_routes(root, report)
            value = copy.deepcopy(report); value['coveragePasses'][0]['windowAtEnd']['configuredFpsLimit'] = 260
            with self.assertRaisesRegex(ValueError, 'capture boundary'): validate_pixel_report(value, root)
            value = copy.deepcopy(report); value['timingPasses'] = [{'unexpected': 'timing'}]
            with self.assertRaisesRegex(ValueError, 'opt-in'): validate_pixel_report(value, root)

    def test_measurement_uses_all_original_frames_floor_and_separate_positive_controls(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory); report = fixture(root); add_routes(root, report)
            (root / 'early-ocean-report.json').write_text(json.dumps(report), 'utf-8')
            def count(path):
                if '-off-' in path.name: return 9
                if '-on.' in path.name: return 11
                return 12 if int(path.stem.split('-')[-1]) % 2 else 0
            with patch('measure_early_ocean_frames.bright_pixels', side_effect=count) as read:
                result = measure(root)
            self.assertEqual(658, read.call_count); self.assertEqual(10, result['requiredPixels'])
            self.assertTrue(result['allPairedOnControlsAboveFloor'])
            self.assertTrue(all(v['frames'] == 320 and v['lightPresentFraction'] == .5 for v in result['videos']))
            self.assertNotIn(str(root), json.dumps(result))
            self.assertIn('not synchronized moving', result['limits'])

    def test_rgb_boundaries_and_bottom_three_quarters_crop_match_original_measurement(self):
        self.assertTrue(bright_mask(83, 100, 90)); self.assertFalse(bright_mask(84, 100, 90))
        self.assertFalse(bright_mask(0, 99, 255)); self.assertFalse(bright_mask(0, 255, 89))
        self.assertFalse(bright_mask(100, 120, 100)); self.assertTrue(bright_mask(99, 120, 100))
        rows = [[(0, 255, 255)] * 3, [(0, 99, 255), (0, 100, 90), (84, 100, 90)],
                [(83, 100, 90), (100, 120, 100), (99, 120, 100)], [(0, 0, 0)] * 3]
        self.assertEqual(1, crop_start(4)); self.assertEqual(3, count_rgb_rows(rows))

    def test_cli_refuses_existing_report_before_reading_images_and_writes_only_fresh_output(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory); output = root / 'analysis.json'; output.write_text('preserved', 'utf-8')
            with patch.object(sys, 'argv', ['measure', str(root), '--output', str(output)]), patch('measure_early_ocean_frames.measure') as read:
                with self.assertRaisesRegex(ValueError, 'fresh JSON'): main()
                read.assert_not_called()
            self.assertEqual('preserved', output.read_text('utf-8'))
            output.unlink()
            with patch.object(sys, 'argv', ['measure', str(root), '--output', str(output)]), patch('measure_early_ocean_frames.measure', return_value={'safe': True}):
                main()
            self.assertEqual({'safe': True}, json.loads(output.read_text('utf-8')))


if __name__ == '__main__': unittest.main()
