"""Finite fixtures exercise protocol guards; they never establish native visibility."""
import copy
import json
from pathlib import Path
import sys
import tempfile
import unittest
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import satellite_station_evidence as evidence


def state(tick):
    eye = {'x': .5, 'y': 385.62, 'z': .5}
    return {'completedWorldFrames': tick + 20, 'startedWorldFrames': tick + 20,
        'nativeEmissionReturns': tick + 20, 'cumulativeNativeVertices': (tick + 20) * 6,
        'nonNativeEmissionReturns': 0, 'mainDepthRoute': 'NATIVE', 'otherGeometrySha256': '',
        'capabilities': {'frame': tick + 20, 'backend': 'OTHER', 'shaderRoute': 'NONE',
            'lodProvider': 'NONE', 'depthConvention': 'FORWARD_NEGATIVE_ONE_TO_ONE',
            'extendedDepth': False, 'nearbyOnly': False, 'range': 'unrestricted', 'fallbackReason': ''},
        'latestProjection': {'camera': eye, 'cameraSha256': 'd' * 64, 'projectionSha256': 'e' * 64,
            'logicalPoints': 0, 'projectedPoints': 0, 'points': [], 'sourceSceneTimeSeconds': .5 + tick * .05,
            'sourceSatelliteSha256': 'f' * 64}, 'frameBinding': evidence.FRAME_BINDING,
        'backendAttestation': {'actualDeviceBackendName': 'OpenGL', 'renderLibrary': 'LWJGL version 3.4.3-snapshot',
            'rawCapabilityBackend': 'OTHER', 'shaderRoute': 'NONE', 'lodProvider': 'NONE',
            'nearbyOnly': False, 'frame': tick + 20, 'accepted': True}}


def readiness_fixture(window):
    eye = {'x': .5, 'y': 385.62, 'z': .5}; observations = []
    for index in range(10):
        observations.append({'poll': index + 1, 'productionTimeSeconds': index * .05,
            'completedWorldFrames': index + 2, 'nativeReady': True, 'cameraSha256': 'd' * 64,
            'projectionSha256': 'e' * 64, 'projectionSceneTimeSeconds': index * .05,
            'projectionCamera': eye.copy(), 'playerEye': eye.copy(), 'renderCamera': eye.copy(), 'window': window.copy(),
            'distinctProductionTick': True, 'advancingCompletedFrame': True, 'consecutiveProductionTick': True,
            'stableInputs': index != 0, 'qualifying': True, 'consecutiveStableTicks': index + 1,
            'reason': 'inputs_changed' if index == 0 else 'stable'})
    return {'policy': evidence.READINESS_POLICY, 'requiredStableTicks': 10, 'maxDistinctProductionTicks': 200,
        'maxPolls': 400, 'polls': 10, 'distinctProductionTicks': 10, 'productionTickSpan': 9,
        'consecutiveStableTicks': 10, 'ready': True, 'observations': observations,
        'nativeCameraWritten': False, 'sourceClockReset': False}


class SatelliteEvidenceTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.temp = tempfile.TemporaryDirectory(); cls.root = Path(cls.temp.name)
        cls.addClassCleanup(cls.temp.cleanup)
        cls.expected = {'productionJarSha256': 'a' * 64, 'qaJarSha256': 'b' * 64,
            'qaSourceSha256': 'c' * 64, 'qaClassSha256': 'd' * 64, 'qaSourceFiles': 11,
            'qaRuntimeClasses': 14, 'productionClassSha256': {'dev/overhead/C%d.class' % n: 'a' * 64 for n in range(196)},
            'externalArchiveSha256': ['e' * 64], 'pixelControlsRequested': False}
        identity = {k: v for k, v in cls.expected.items() if k not in ('externalArchiveSha256', 'pixelControlsRequested')}
        identity.update(productionClassesMatched=196,
            versions={'minecraft': '26.3', 'java': '25', 'fabricloader': '0.19.5',
                'overhead': '0.3.0-preview.24-sky+mc26.3', 'overhead-qa': '1.0.0'},
            modOrigins={name: {'kind': 'PATH', 'archiveSha256': [value]} for name, value in
                [('minecraft', 'e' * 64), ('fabricloader', 'e' * 64), ('overhead', 'a' * 64), ('overhead-qa', 'b' * 64)]})
        identity['modOrigins']['java'] = {'kind': 'UNKNOWN', 'archiveSha256': []}
        rows = []
        for tick in range(1, 2401):
            rows.append({'tick': tick, 'sceneTimeSeconds': .5 + tick * .05, 'elapsedSeconds': tick * .05,
                'satellites': [], 'totalPoints': 0, 'trainPasses': 0, 'singlePasses': 0,
                'playerEye': {'x': .5, 'y': 385.62, 'z': .5}, 'renderCamera': {'x': .5, 'y': 385.62, 'z': .5},
                'renderState': state(tick)})
        shots = []
        for tick in range(200, 2401, 200):
            name = 'satellites-natural-t%04d' % tick; path = cls.root / (name + '.png'); path.write_bytes(b'fixture')
            shots.append({'scheduledTick': tick, 'triggerTick': tick, 'name': name,
                'screenshot': str(path), 'renderState': rows[tick - 1]['renderState']})
        directory = cls.root / 'satellites-natural-night-frames'; directory.mkdir()
        frames = []
        for index in range(1200):
            name = 'frame-%06d.png' % index; (directory / name).write_bytes(b'fixture')
            frames.append({'index': index, 'clientTick': (index + 1) * 2, 'routeDistance': 0,
                'seconds': index * .1, 'file': name})
        compression = {'previousGlobalValueRestored': True, 'forcedPngFilter': 0, 'requestedStbCompressionLevel': 1}
        timestamps = directory / 'timestamps.json'
        timestamps.write_text(json.dumps({'startedUtc': '2026-10-30T00:00:00Z', 'source': 'native fixture',
            'method': 'native fixture', 'pngCompression': compression, 'frames': frames}))
        mp4 = cls.root / 'satellites-natural-night.mp4'; mp4.write_bytes(b'fixture')
        window = {'width': 1920, 'height': 1080, 'iconified': False, 'presentationEligible': True,
            'vsync': False, 'configuredFpsLimit': 60}
        cls.report = {'schemaVersion': 1, 'policy': evidence.POLICY, 'status': evidence.STATUS,
            'startedUtc': '2026-10-30T00:00:00Z', 'finishedUtc': '2026-10-30T00:03:00Z',
            'sceneSettings': evidence.SCENE_DEFAULTS.copy(), 'expandedSettings': evidence.EXPANDED_DEFAULTS.copy(),
            'station': {'foot': {'x': .5, 'y': 384, 'z': .5}, 'yaw': 0, 'pitch': -90,
                'fov': 90, 'worldSeed': '683015', 'worldPreset': 'normal'},
            'scope': 'fixture only', 'runtimeIdentity': identity, 'rows': rows, 'screenshots': shots,
            'performanceAcceptance': False, 'visualAcceptance': False,
            'shaderCompatibilityAcceptance': False, 'lodCompatibilityAcceptance': False, 'worldClosedNormally': True,
            'capture': {'realClientTicks': 2400, 'productionTicks': 2400, 'sceneTimeStart': .5,
                'sceneTimeEnd': 120.5, 'windowStart': window.copy(), 'windowEnd': window.copy(),
                'defaultEffectsRetained': True, 'rawEndSnapshotSha256': 'f' * 64, 'renderStateAtEnd': rows[-1]['renderState']},
            'nativeGameplayVideo': {'status': 'captured_native_framebuffer_and_encoded', 'video': str(mp4),
                'rawFrameDirectory': str(directory), 'timestamps': str(timestamps), 'frames': 1200,
                'firstRouteDistance': 0, 'lastRouteDistance': 0, 'durationSeconds': 119.9,
                'maximumFrameGapSeconds': .1, 'timingExclusion': 'no performance claim', 'pngCompression': compression},
            'pixelControls': {'status': 'not_requested'}, 'backendAttestation': rows[-1]['renderState']['backendAttestation'],
            'backendCapabilities': rows[-1]['renderState']['capabilities'], 'readiness': readiness_fixture(window)}

    def validate(self, report=None, expected=None):
        with patch.object(evidence, 'png_dimensions', return_value=(1920, 1080)), \
             patch.object(evidence, 'inspect_file', return_value={'metadata_status': 'clean', 'sha256': 'f' * 64}):
            return evidence.validate_satellite_report(report or self.report, self.root, expected=expected or self.expected)

    def test_complete_empty_station_is_honest_observation_not_a_visibility_pass(self):
        result = self.validate()
        self.assertEqual(result['realClientTicksValidated'], 2400)
        self.assertFalse(result['naturalPointsObserved'])
        self.assertFalse(result['projectedPointsObserved'])
        self.assertFalse(result['actualLightPixelsMeasured'])

    def test_simulation_points_do_not_become_projected_or_pixel_evidence(self):
        report = copy.deepcopy(self.report)
        light = {'previous': {'x': 1., 'y': 500., 'z': 1.}, 'position': {'x': 2., 'y': 500., 'z': 1.}, 'alpha': .8}
        report['rows'][500].update(satellites=[{'id': 42, 'train': False, 'lights': [light]}], totalPoints=1, singlePasses=1)
        result = self.validate(report)
        self.assertTrue(result['naturalPointsObserved'])
        self.assertFalse(result['projectedPointsObserved'])
        self.assertFalse(result['actualLightPixelsMeasured'])

    def test_truncated_or_accelerated_or_skipped_tick_capture_rejected(self):
        for kind in ('truncated', 'accelerated', 'clock', 'default'):
            report = copy.deepcopy(self.report)
            if kind == 'truncated': report['rows'].pop()
            elif kind == 'accelerated':
                for row in report['rows']: row['elapsedSeconds'] /= 2
            elif kind == 'clock': report['rows'][100]['sceneTimeSeconds'] += .05
            else: report['expandedSettings']['satelliteTrains'] = False
            with self.subTest(kind=kind), self.assertRaises(ValueError): self.validate(report)

    def test_nonfinite_shader_lod_or_unbalanced_native_state_rejected(self):
        for kind in ('nonfinite', 'shader', 'lod', 'unbalanced', 'other'):
            report = copy.deepcopy(self.report); state = report['rows'][20]['renderState']
            if kind == 'nonfinite': state['latestProjection']['camera']['y'] = float('inf')
            elif kind == 'shader': state['capabilities']['shaderRoute'] = 'ENTITIES'
            elif kind == 'lod': state['capabilities']['lodProvider'] = 'VOXY'
            elif kind == 'unbalanced': state['startedWorldFrames'] += 2
            else: state['nonNativeEmissionReturns'] = 1
            with self.subTest(kind=kind), self.assertRaises(ValueError): self.validate(report)

    def test_forged_runtime_origin_or_incomplete_production_classmap_rejected(self):
        for kind in ('foreign', 'classes', 'qa'):
            report = copy.deepcopy(self.report); identity = report['runtimeIdentity']
            if kind == 'foreign': identity['modOrigins']['minecraft']['archiveSha256'] = ['9' * 64]
            elif kind == 'classes': identity['productionClassSha256'].popitem()
            else: identity['modOrigins']['overhead-qa']['kind'] = 'NESTED'
            with self.subTest(kind=kind), self.assertRaises(ValueError): self.validate(report)

    def test_trains_are_never_truncated_to_fit_population_budget(self):
        light = {'previous': {'x': 0., 'y': 500., 'z': 0.}, 'position': {'x': 1., 'y': 500., 'z': 0.}, 'alpha': .8}
        for count in (1, 7, 13, 15):
            with self.subTest(count=count), self.assertRaises(ValueError):
                evidence.snapshot_passes([{'id': 1, 'train': True, 'lights': [light] * count}])
        self.assertEqual(evidence.snapshot_passes([{'id': 1, 'train': True, 'lights': [light] * 12}]), (12, 1, 0))

    def test_original_media_resolution_and_scheduled_bindings_are_required(self):
        report = copy.deepcopy(self.report); report['screenshots'][0]['triggerTick'] += 1
        with self.assertRaises(ValueError): self.validate(report)
        with patch.object(evidence, 'png_dimensions', return_value=(960, 540)), self.assertRaises(ValueError):
            evidence.image(self.root, self.report['screenshots'][0]['screenshot'])

    def test_unrequested_or_constructed_controls_cannot_enter_capture(self):
        report = copy.deepcopy(self.report); report['pixelControls'] = {'status': 'captured_requires_visual_review'}
        with self.assertRaises(ValueError): self.validate(report)
        expected = dict(self.expected, pixelControlsRequested=True)
        report['pixelControls'] = {'status': 'skipped_no_natural_points', 'naturalSourceTick': 2400}
        self.assertFalse(self.validate(report, expected)['postFootagePixelControlsCaptured'])

    def test_pixel_threshold_rejects_background_drift_and_one_sided_changes(self):
        off_a = bytes([10, 10, 10] * 4)
        on = bytes([20, 10, 10, 20, 10, 10, 20, 10, 10, 17, 10, 10])
        off_b = bytes([10, 10, 10, 20, 10, 10, 15, 10, 10, 10, 10, 10])
        changed, drift = evidence.rgb_difference_masks(off_a, on, off_b)
        self.assertEqual(list(changed), [1, 0, 0, 0])
        self.assertEqual(list(drift), [0, 1, 1, 0])

    def test_actual_device_attestation_preserves_other_without_inferring_from_lwjgl(self):
        observed = state(10)
        evidence.render_state(observed)
        self.assertEqual(observed['capabilities']['backend'], 'OTHER')
        self.assertEqual(observed['backendAttestation']['actualDeviceBackendName'], 'OpenGL')
        for raw in ('OTHER', 'OPENGL'):
            changed = copy.deepcopy(observed)
            changed['capabilities']['backend'] = raw
            changed['backendAttestation']['rawCapabilityBackend'] = raw
            evidence.render_state(changed)

    def test_lwjgl_or_raw_opengl_does_not_override_actual_vulkan_uninitialized_shader_or_lod(self):
        for kind in ('device', 'uninitialized', 'shader', 'lod', 'radius', 'frame', 'unaccepted'):
            observed = state(10)
            observed['capabilities']['backend'] = 'OPENGL'
            attested = observed['backendAttestation']; attested['rawCapabilityBackend'] = 'OPENGL'
            if kind == 'device': attested['actualDeviceBackendName'] = 'Vulkan'
            elif kind == 'uninitialized':
                observed['capabilities']['backend'] = 'UNINITIALIZED'; attested['rawCapabilityBackend'] = 'UNINITIALIZED'
            elif kind == 'shader': attested['shaderRoute'] = 'ENTITIES'
            elif kind == 'lod': attested['lodProvider'] = 'VOXY'
            elif kind == 'radius': attested['nearbyOnly'] = True
            elif kind == 'frame': attested['frame'] -= 1
            else: attested['accepted'] = False
            with self.subTest(kind=kind), self.assertRaises(ValueError): evidence.render_state(observed)

    def control_fixture(self):
        controls = {'status': 'captured_requires_visual_review', 'type': 'natural-state-satellites-off-on-off',
            'naturalSourceTick': 2400, 'originalSnapshotSha256': '1' * 64, 'otherFieldsSha256': '2' * 64,
            'frames': [], 'pixelComparison': {'status': 'not_measured_in_process_original_png_comparison_required'}}
        for index, name in enumerate(('satellite-control-off-a', 'satellite-control-on', 'satellite-control-off-b')):
            render = state(2500 + index * 6); render['otherGeometrySha256'] = '3' * 64
            render['latestProjection']['logicalPoints'] = int(index == 1)
            controls['frames'].append({'name': name, 'satellitesHidden': index != 1,
                'screenshot': self.report['screenshots'][index]['screenshot'], 'renderState': render,
                'originalSnapshotSha256': '1' * 64, 'otherFieldsSha256': '2' * 64,
                'otherGeometrySha256': '3' * 64, 'cameraSha256': 'd' * 64, 'projectionSha256': 'e' * 64})
        return controls

    def test_complete_natural_sat_only_controls_preserve_source_and_other_geometry(self):
        with patch.object(evidence, 'png_dimensions', return_value=(1920, 1080)):
            self.assertTrue(evidence.pixel_controls(self.control_fixture(), self.root, True, 1))

    def test_control_camera_or_other_geometry_drift_cannot_be_accepted(self):
        for kind in ('other', 'camera', 'partial'):
            controls = self.control_fixture()
            if kind == 'other':
                controls['frames'][1]['otherGeometrySha256'] = '9' * 64
                controls['frames'][1]['renderState']['otherGeometrySha256'] = '9' * 64
            elif kind == 'camera': controls['frames'][1]['cameraSha256'] = '9' * 64
            else: controls['frames'][1]['renderState']['latestProjection']['logicalPoints'] = 0
            with self.subTest(kind=kind), patch.object(evidence, 'png_dimensions', return_value=(1920, 1080)), self.assertRaises(ValueError):
                evidence.pixel_controls(controls, self.root, True, 1)

    def test_ten_distinct_ticks_and_frames_bind_readiness_to_first_recorded_camera(self):
        readiness = copy.deepcopy(self.report['readiness'])
        evidence.readiness(readiness, self.report['capture'], self.report['rows'][0])
        self.assertEqual(readiness['observations'][-1]['consecutiveStableTicks'], 10)
        self.assertFalse(readiness['sourceClockReset'])

    def test_duplicate_polls_do_not_become_distinct_production_ticks(self):
        readiness = copy.deepcopy(self.report['readiness'])
        repeated = copy.deepcopy(readiness['observations'][3])
        repeated.update(distinctProductionTick=False, advancingCompletedFrame=False,
            consecutiveProductionTick=False, qualifying=False, reason='duplicate_tick')
        readiness['observations'].insert(4, repeated); readiness['polls'] += 1
        for poll, observation in enumerate(readiness['observations'], 1): observation['poll'] = poll
        evidence.readiness(readiness, self.report['capture'], self.report['rows'][0])
        repeated['distinctProductionTick'] = True; repeated['qualifying'] = True
        with self.assertRaises(ValueError): evidence.readiness(readiness, self.report['capture'], self.report['rows'][0])

    def test_projection_slew_stale_frames_hidden_window_and_excess_bounds_rejected(self):
        for kind in ('slew', 'frame', 'window', 'bounds', 'camera_write', 'clock_reset', 'handoff'):
            readiness = copy.deepcopy(self.report['readiness'])
            if kind == 'slew': readiness['observations'][8]['projectionSha256'] = '9' * 64
            elif kind == 'frame': readiness['observations'][8]['completedWorldFrames'] = readiness['observations'][7]['completedWorldFrames']
            elif kind == 'window': readiness['observations'][8]['window']['iconified'] = True
            elif kind == 'bounds': readiness['polls'] = 401
            elif kind == 'camera_write': readiness['nativeCameraWritten'] = True
            elif kind == 'clock_reset': readiness['sourceClockReset'] = True
            else: readiness['observations'][-1]['cameraSha256'] = '9' * 64
            with self.subTest(kind=kind), self.assertRaises(ValueError):
                evidence.readiness(readiness, self.report['capture'], self.report['rows'][0])

    def test_recording_projection_invariance_gate_remains_hard_after_readiness(self):
        report = copy.deepcopy(self.report)
        report['rows'][10]['renderState']['latestProjection']['projectionSha256'] = '9' * 64
        with self.assertRaisesRegex(ValueError, 'capture endpoint/camera/real duration changed'):
            self.validate(report)


if __name__ == '__main__': unittest.main()
