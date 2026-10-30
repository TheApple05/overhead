"""Meaningful guards for matched benchmark evidence; standard-library unittest only."""
import importlib.util
from pathlib import Path
import unittest
import copy
import json
import sys
import tempfile
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import test_controlled_ocean_qa as fixtures

spec = importlib.util.spec_from_file_location('ocean_compare', Path(__file__).resolve().parents[1] / 'compare_ocean_performance.py')
module = importlib.util.module_from_spec(spec)
spec.loader.exec_module(module)


def origin(hash_='c'):
    return {'kind': 'PATH', 'archiveSha256': [hash_ * 64], 'directorySha256': [],
            'inaccessibleOrigins': 0, 'readFailureTypes': [], 'coverage': 'hashed'}


def report(candidate=False):
    phases = []
    for view in ('surface', 'underwater'):
        for active in (False, True):
            phases.append({'view': view, 'effectsEnabled': active, 'performanceValid': True,
                           'allOceanQuadsRetainedInEnvironment': True,
                           'simulationCpu': {'p95Ms': .8 if candidate else 1.2},
                           'nativeWorldTiming': {
                               'overheadGeometryCpu': {'meanMs': .2 if candidate else .3, 'p95Ms': .3 if candidate else .4},
                               'allWorldFrameGeometry': {'cpu': {'meanMs': .2 if candidate else .3, 'p95Ms': .3 if candidate else .4},
                                                         'allocatedBytes': {'mean': 400 if candidate else 1000}},
                               'gpuWorldRender': {'meanMs': (.7 if candidate else .8) if active else .3,
                                                  'p95Ms': .9 if active else .4},
                               'worldFrameInterval': {'p95Ms': 7 if candidate else 8},
                               'overheadGeometryAllocation': {'available': True, 'bytesPerAcceptedWorldFrame': {'mean': 400 if candidate else 1000}}}})
    return {'routeSha256': 'route-one',
            'route': {'x': .5, 'z': .5, 'dx': 1.0, 'dz': 0.0, 'seaLevel': 63, 'length': 512,
                      'terrainSamples': [{'x': 0, 'z': 0, 'seafloorY': 38, 'biome': 'minecraft:deep_ocean'}]},
            'uncappedRequested': True, 'settings': {'activity': 1},
            'expandedSettings': {'bioluminescence': True},
            'runtimeIdentity': {'identitySchemaVersion': 3,
                                'versions': {'minecraft': '26.3', 'overhead': 'candidate' if candidate else 'baseline',
                                             'overhead-qa': 'candidate-qa' if candidate else 'baseline-qa'},
                                'modOrigins': {'minecraft': origin(), 'overhead': origin('b' if candidate else 'a'),
                                               'overhead-qa': origin('e' if candidate else 'd')},
                                'qaHarness': {'scope': 'executed-early-route', 'sourceSha256': 'f' * 64,
                                              'classSha256': 'a' * 64,
                                              'sourceFiles': {'java/dev/overhead/qa/Driver.java': 'f' * 64,
                                                              'resources/overhead.qa.mixins.json': 'd' * 64,
                                                              'resources/fabric.mod.json': 'e' * 64},
                                              'runtimeResources': {'resources/overhead.qa.mixins.json': 'd' * 64,
                                                                   'resources/fabric.mod.json': 'e' * 64},
                                              'classFiles': {'dev/overhead/qa/Driver.class': 'a' * 64}},
                                'device': 'reference-device', 'evidenceJarSha256': ('b' if candidate else 'a') * 64},
            'timingPasses': phases, 'coverageAcceptance': {'effects': True}}


class OceanComparisonTests(unittest.TestCase):
    @staticmethod
    def controlled(candidate=False):
        value = report(candidate)
        value['timingOnly'] = True
        value['sourceSceneWarmupMode'] = module.BENCHMARK_SCENE_MODE
        value['simulationCameraPolicy'] = module.SIMULATION_CAMERA_POLICY
        value['terrainReadinessPolicy'] = module.TERRAIN_READINESS_POLICY
        value['expandedSettings'] = {key: True for key in module.LEGACY_EXPANDED_KEYS - {'depthWaterStrength'}}
        value['expandedSettings']['depthWaterStrength'] = .35
        for index, phase in enumerate(value['timingPasses']):
            phase['name'] = f'phase-{index}'
            phase['clientTicks'] = 640
            phase['routeDistanceBlocks'] = 512.0
            counts = {key: 0 for key in module.BENCHMARK_COUNT_KEYS}
            identity = {'mode': module.BENCHMARK_SCENE_MODE, 'sceneSeed': 0x4f76657268656164,
                        'environmentSeed': 0x4f76657268656164, 'warmupTicks': 140, 'routeTicks': 640,
                        'startCallbacks': 1, 'stopCallbacks': 1,
                        'simulationCameraPolicy': module.SIMULATION_CAMERA_POLICY,
                        'terrainReadinessPolicy': module.TERRAIN_READINESS_POLICY}
            control = {'identity': identity, 'camera': {'policy': module.SIMULATION_CAMERA_POLICY,
                       'simulationTicks': 780, 'positionSubstitutions': 780, 'returnedObservations': 780,
                       'completedTicks': 780, 'invariantViolations': 0, 'stopped': True},
                       'cameraAbi': {**module.SIMULATION_CAMERA_ABI, 'overheadClientClassSha256': ('b' if candidate else 'a') * 64}}
            control['terrainReadiness'] = fixtures.terrain_readiness_fixture(value['route'], phase['view'], candidate)
            for name, age in (('reset', 0), ('start', 140), ('end', 780)):
                control[name] = {'ageTicks': age, 'sceneTimeSeconds': age * .05, 'environmentTicks': age,
                                 'counts': counts.copy(), 'recordedUtc': 'before' if not candidate else 'after'}
            phase['benchmarkControls'] = control
            phase['samples'] = []
            for tick in range(4, 641, 4):
                distance = tick * .8
                camera = {'x': .5 + distance - .8, 'y': 57.82 if phase['view'] == 'underwater' else 65.32, 'z': .5}
                post_eye = {**camera, 'x': .5 + distance}
                observation = {'camera': camera.copy(), 'biome': 'COAST', 'dayFraction': .76,
                               'rain': 0., 'thunder': 0., 'overworld': True, 'openSky': phase['view'] != 'underwater',
                               'terrainHeight': 38., 'renderDistance': 192.}
                phase['samples'].append({'tick': tick, 'distance': distance, 'simulationTick': 140 + tick,
                                         'camera': camera.copy(), 'postStepPlayerEye': post_eye,
                                         'rawRenderCamera': {**camera, 'x': camera['x'] + (.23 if candidate else .37)},
                                         'simulationObservation': observation, 'benchmarkSceneCounts': counts.copy()})
            for boundary in ('windowAtStart', 'windowAtEnd'):
                phase[boundary] = {'qaThrottleOverride': True, 'throttleReason': 'NONE', 'effectiveFpsLimit': 260,
                                   'configuredFpsLimit': 260, 'inactivityMode': 'MINIMIZED', 'vsync': False,
                                   'iconified': False, 'focused': True, 'exclusiveFullscreen': False,
                                   'sdlWindowFlags': '516', 'sdlHidden': False, 'sdlMinimized': False,
                                   'sdlInputFocus': True, 'presentationEligible': True,
                                   'framebufferWidth': 1920, 'framebufferHeight': 1080,
                                   'capturedNanoTime': 100 if candidate else 1,
                                   'nativeFramePacing': {'p95Ms': 7 if candidate else 8}}
        return value

    @classmethod
    def instrumented(cls, candidate=False, scale=1, setup=None, abi_index=None):
        report = cls.controlled(candidate)
        setup = candidate if setup is None else setup
        for phase in report['timingPasses']:
            active = phase['effectsEnabled']; rows = []
            inclusive = [20_000 if setup else 0, 350_000 if candidate else 450_000,
                         80_000 if candidate else 50_000, (500_000 if candidate else 250_000) if active else 0,
                         (400_000 if candidate else 200_000) if active else 0, 0, 0, 0]
            allocated = [80 if setup else 0, 500 if candidate else 1100, 200 if candidate else 100,
                         (1500 if candidate else 700) if active else 0, (1200 if candidate else 500) if active else 0, 0, 0, 0]
            exclusive = inclusive.copy(); exclusive[3] -= inclusive[4]
            exclusive_bytes = allocated.copy(); exclusive_bytes[3] -= allocated[4]
            calls = [int(setup), 1, 1, int(active), int(active), 0, 0, 0]
            for i in range(5):
                row = [121 + i, sum(exclusive) * scale, sum(exclusive_bytes) * scale, sum(calls)]
                for stage in range(8):
                    row += [inclusive[stage] * scale, exclusive[stage] * scale, allocated[stage] * scale,
                            exclusive_bytes[stage] * scale, calls[stage]]
                rows.append(row)
            def stats(column, time=False):
                values = sorted(row[column] for row in rows); suffix = 'Ms' if time else ''; divisor = 1e6 if time else 1
                return {'mean' + suffix: sum(values) / 5 / divisor, 'p50' + suffix: values[2] / divisor,
                        'p95' + suffix: values[4] / divisor, 'maximum' + suffix: values[4] / divisor}
            components = {}
            for stage_index, stage in enumerate(module.WORK_STAGES):
                offset = 4 + stage_index * 5
                components[stage] = {'cpu': stats(offset, True), 'exclusiveCpu': stats(offset + 1, True),
                                     'allocatedBytes': stats(offset + 2), 'exclusiveAllocatedBytes': stats(offset + 3),
                                     'calls': stats(offset + 4), 'allocationComplete': True, 'missingAllocationIntervals': 0}
            selected_abi = (1 if candidate else 0) if abi_index is None else abi_index
            work = {'schemaVersion': 1, 'scope': module.WORK_SCOPE, 'completeOwnedEntrypoints': True,
                    'samples': 5, 'completedWorldFrames': 125, 'warmupWorldFrames': 120, 'components': components,
                    'combined': {'cpu': stats(1, True), 'allocatedBytes': stats(2), 'calls': stats(3), 'allocationComplete': True},
                    'alignment': {'invariantViolations': 0, 'openSpansAtStop': 0, 'startCallbacks': 1, 'stopCallbacks': 1,
                                  'nestedDistinctSpans': 125 if active else 0, 'discardedNonWorldFrames': 0,
                                  'discardedNonWorldCpuNs': 0, 'firstSampleWorldFrame': 121, 'lastSampleWorldFrame': 125},
                    'frameColumns': module.WORK_COLUMNS.copy(), 'frameRows': rows,
                    'abi': {'verifiedComplete': True, 'frameBoundary': module.WORK_FRAME_BOUNDARY, 'frameSetupPresent': setup,
                            'frameSetupState': 'present_required_per_world_frame' if setup else 'verified_absent_pinned_baseline021',
                            'rendererClassSha256': ('b' if candidate else 'c') * 64 if setup else module.BASELINE_RENDERER_SHA,
                            'queuedCallbacks': {f'lambda$submit${i}': module.CALLBACK_ABIS[selected_abi] for i in range(3)},
                            'packedMethods': module.PACKED_METHODS.copy()},
                    'semantics': 'Same completed warmed-world cohort; exclusive/union counting before statistics.',
                    'limits': 'Owned Java entrypoints; external dispatcher/GPU/simulation excluded.'}
            timing = phase['nativeWorldTiming']; timing['allWorldFrameOverheadWork'] = work
            timing['allWorldFrameGeometry'].update(samples=5, warmupWorldFrames=120)
            timing['gpuQueryCoverage'] = {'observedWorldFrames': 125}
            timing['collectionBoundary'] = {'stoppedAtLiveTickBoundary': True}
            if active:
                for point in ('start', 'end'):
                    phase['benchmarkControls'][point]['counts'].update(oceanAnimals=56, oceanQuads=1700, environmentQuads=1700)
                for sample in phase['samples']:
                    sample['benchmarkSceneCounts'].update(oceanAnimals=56, oceanQuads=1700, environmentQuads=1700)
        return report

    def test_complete_union_gates_do_not_reuse_better_legacy_inner_extract_results(self):
        result = module.compare(self.instrumented(), self.instrumented(True))
        view = result['views']['underwater']; gates = view['earlyBudgetObservations']
        self.assertTrue(result['appearancePreservingOptimizationTargetsApplicable'])
        self.assertLess(view['geometryExtractionMeanMs']['changePercent'], -25)
        self.assertLess(view['geometryAllocatedMeanBytesPerWorldFrame']['changePercent'], -50)
        self.assertAlmostEqual(.75, view['ownedFrameCpuMeanMs']['before'])
        self.assertAlmostEqual(.95, view['ownedFrameCpuMeanMs']['after'])
        self.assertFalse(gates['ownedFrameCpuMeanReducedAtLeast25Percent'])
        self.assertFalse(gates['ownedFrameAllocationMeanReducedAtLeast50Percent'])
        self.assertFalse(gates['ownedFrameCpuP95AtMostHalfMs'])
        self.assertNotIn('geometryAllocationMeanReducedAtLeast50Percent', gates)

    def test_combined_reduction_gates_require_pure_controlled_complete_scope(self):
        baseline, candidate = self.instrumented(scale=4), self.instrumented(True)
        result = module.compare(baseline, candidate)
        gates = result['views']['surface']['earlyBudgetObservations']
        self.assertTrue(gates['ownedFrameCpuMeanReducedAtLeast25Percent'])
        self.assertTrue(gates['ownedFrameAllocationMeanReducedAtLeast50Percent'])
        art = module.compare(baseline, candidate, 'full-production-regression')
        self.assertFalse(art['appearancePreservingOptimizationTargetsApplicable'])
        self.assertNotIn('ownedFrameCpuMeanReducedAtLeast25Percent', art['views']['surface']['earlyBudgetObservations'])
        for value in (baseline, candidate):
            value.pop('sourceSceneWarmupMode')
            value.pop('simulationCameraPolicy')
            value.pop('terrainReadinessPolicy')
            for phase in value['timingPasses']: phase.pop('benchmarkControls')
        historical = module.compare(baseline, candidate)
        self.assertFalse(historical['appearancePreservingOptimizationTargetsApplicable'])
        self.assertNotIn('ownedFrameAllocationMeanReducedAtLeast50Percent', historical['views']['surface']['earlyBudgetObservations'])

    def test_mixed_partial_unbalanced_or_unavailable_work_cannot_fall_back_to_legacy(self):
        mutations = (
            lambda r: r['timingPasses'][0]['nativeWorldTiming'].pop('allWorldFrameOverheadWork'),
            lambda r: [p['nativeWorldTiming'].pop('allWorldFrameOverheadWork') for p in r['timingPasses']],
            lambda r: r['timingPasses'][0]['nativeWorldTiming']['allWorldFrameOverheadWork'].update(scope='partial-other-scope'),
            lambda r: r['timingPasses'][0]['nativeWorldTiming']['allWorldFrameOverheadWork']['components'].pop('emitLod'),
            lambda r: r['timingPasses'][0]['nativeWorldTiming']['allWorldFrameOverheadWork']['components']['submission'].update(allocationComplete=False),
            lambda r: r['timingPasses'][0]['nativeWorldTiming']['allWorldFrameOverheadWork']['combined'].update(allocationComplete=False),
            lambda r: r['timingPasses'][0]['nativeWorldTiming']['allWorldFrameOverheadWork']['abi'].pop('frameBoundary'),
            lambda r: r['timingPasses'][0]['nativeWorldTiming']['allWorldFrameOverheadWork']['abi'].update(frameBoundary='unverified caller INVOKE'),
            lambda r: r['timingPasses'][0]['nativeWorldTiming']['allWorldFrameOverheadWork'].update(warmupWorldFrames=121),
            lambda r: r['timingPasses'][0]['nativeWorldTiming']['allWorldFrameOverheadWork']['alignment'].update(openSpansAtStop=1),
            lambda r: r['timingPasses'][0]['nativeWorldTiming']['allWorldFrameGeometry'].update(samples=4),
            lambda r: r['timingPasses'][0]['nativeWorldTiming']['allWorldFrameOverheadWork']['frameRows'].pop(),
            lambda r: r['timingPasses'][0]['nativeWorldTiming']['allWorldFrameOverheadWork']['frameColumns'].__setitem__(0, 'wrong-frame'),
            lambda r: [p['nativeWorldTiming']['allWorldFrameOverheadWork'].update(limits='different measurement coverage') for p in r['timingPasses']],
        )
        for mutate in mutations:
            candidate = self.instrumented(True); mutate(candidate)
            with self.subTest(mutation=mutate), self.assertRaises(ValueError): module.compare(self.instrumented(), candidate)

    def test_same_frame_rows_and_reported_statistics_are_independently_checked(self):
        mutations = (
            lambda w: w['frameRows'][0].__setitem__(0, 122),
            lambda w: w['frameRows'][0].__setitem__(1, w['frameRows'][0][1] + 1),
            lambda w: w['frameRows'][0].__setitem__(2, w['frameRows'][0][2] + 1),
            lambda w: w['frameRows'][0].__setitem__(3, w['frameRows'][0][3] + 1),
            lambda w: w['frameRows'][0].__setitem__(8, 0),
            lambda w: w['frameRows'][0].__setitem__(29, 1),  # No LOD calls, but a nonzero LOD CPU span.
            lambda w: w['combined']['cpu'].update(meanMs=999),
            lambda w: w['components']['submission']['calls'].update(mean=999),
            lambda w: w['components']['submission'].update(missingAllocationIntervals=1),
        )
        for mutate in mutations:
            candidate = self.instrumented(True); mutate(candidate['timingPasses'][0]['nativeWorldTiming']['allWorldFrameOverheadWork'])
            with self.subTest(mutation=mutate), self.assertRaises(ValueError): module.compare(self.instrumented(), candidate)

    def test_explicit_p5_abi_is_supported_but_extra_callbacks_and_unknown_absence_are_rejected(self):
        result = module.compare(self.instrumented(setup=True, abi_index=2), self.instrumented(True))
        self.assertEqual('complete_owned_entrypoints', result['ownedRenderWorkInstrumentation']['status'])
        for unknown in ('extra-callback', 'unknown-absence', 'setup-on-pinned-class', 'wrong-pinned-signature'):
            baseline = self.instrumented()
            abi = baseline['timingPasses'][0]['nativeWorldTiming']['allWorldFrameOverheadWork']['abi']
            if unknown == 'extra-callback': abi['queuedCallbacks']['lambda$submit$3'] = module.CALLBACK_COMMON
            elif unknown == 'unknown-absence': abi['rendererClassSha256'] = 'd' * 64
            elif unknown == 'setup-on-pinned-class':
                baseline = self.instrumented(setup=True)
                baseline['timingPasses'][0]['nativeWorldTiming']['allWorldFrameOverheadWork']['abi']['rendererClassSha256'] = module.BASELINE_RENDERER_SHA
            else: abi['queuedCallbacks']['lambda$submit$0'] = module.CALLBACK_ABIS[1]
            with self.subTest(case=unknown), self.assertRaises(ValueError): module.compare(baseline, self.instrumented(True))
        candidate = self.instrumented(True)
        candidate['timingPasses'][0]['nativeWorldTiming']['allWorldFrameOverheadWork']['abi']['rendererClassSha256'] = 'd' * 64
        with self.assertRaisesRegex(ValueError, 'within one release process'):
            module.compare(self.instrumented(), candidate)

    def test_validated_work_evidence_is_retained_and_unknown_metadata_is_not_copied(self):
        baseline, candidate = self.instrumented(), self.instrumented(True)
        marker = 'unreviewed-runtime-note'
        for value in (baseline, candidate):
            for phase in value['timingPasses']:
                work = phase['nativeWorldTiming']['allWorldFrameOverheadWork']
                work['abi']['extraNote'] = marker; work['alignment']['extraNote'] = marker; work['limits'] += marker
        result = module.compare(baseline, candidate)
        self.assertNotIn(marker, json.dumps(result))
        phase = result['ownedRenderWorkInstrumentation']['afterPhases']['phase-0']
        saved = copy.deepcopy(phase)
        candidate['timingPasses'][0]['nativeWorldTiming']['allWorldFrameOverheadWork']['frameRows'][0][1] = 99
        candidate['timingPasses'][0]['nativeWorldTiming']['allWorldFrameOverheadWork']['abi']['queuedCallbacks'].clear()
        self.assertEqual(saved, phase)
        self.assertEqual(64, len(phase['frameLedgerSha256']))

    def test_explicit_production_regression_allows_only_content_counts_and_reports_both_series(self):
        baseline, candidate = self.controlled(), self.controlled(True)
        phase = candidate['timingPasses'][0]
        phase['benchmarkControls']['start']['counts']['oceanAnimals'] = 56
        phase['benchmarkControls']['end']['counts']['oceanAnimals'] = 57
        for i, sample in enumerate(phase['samples']):
            sample['benchmarkSceneCounts'].update(oceanAnimals=56, oceanQuads=100 + i)
        original_before, original_after = copy.deepcopy(baseline), copy.deepcopy(candidate)
        with self.assertRaisesRegex(ValueError, 'matching content'): module.compare(baseline, candidate)
        result = module.compare(baseline, candidate, 'full-production-regression')
        self.assertEqual('full-production-regression', result['comparisonKind'])
        self.assertTrue(result['contentChanged']); self.assertFalse(result['appearancePreservingOptimizationTargetsApplicable'])
        scene = result['benchmarkSceneControls']
        self.assertTrue(scene['identityAndClocksMatched']); self.assertFalse(scene['contentCountsRequiredToMatch'])
        self.assertEqual(160, len(scene['beforePhases']['phase-0']['sampleCounts']))
        self.assertEqual(259, scene['afterPhases']['phase-0']['sampleCounts'][-1]['oceanQuads'])
        self.assertEqual(56, scene['afterPhases']['phase-0']['start']['counts']['oceanAnimals'])
        self.assertEqual(57, scene['afterPhases']['phase-0']['end']['counts']['oceanAnimals'])
        self.assertEqual(56, scene['countDistributions']['after']['phase-0']['counts']['oceanAnimals']['median'])
        for view in result['views'].values():
            self.assertNotIn('geometryAllocationMeanReducedAtLeast50Percent', view['earlyBudgetObservations'])
            self.assertNotIn('geometryExtractionMeanReducedAtLeast25Percent', view['earlyBudgetObservations'])
        self.assertIn('whole-production art comparison', result['scope'])
        self.assertEqual(original_before, baseline); self.assertEqual(original_after, candidate)

    def test_regression_rejects_clock_seed_route_tick_callback_or_missing_count_evidence(self):
        mutations = (
            lambda r: r['timingPasses'][0]['benchmarkControls']['identity'].update(sceneSeed=7),
            lambda r: r['timingPasses'][0]['benchmarkControls']['identity'].update(startCallbacks=2),
            lambda r: r['timingPasses'][0]['benchmarkControls']['end'].update(sceneTimeSeconds=39.05),
            lambda r: r['timingPasses'][0]['benchmarkControls']['start'].update(environmentTicks=141),
            lambda r: r['timingPasses'][0].update(clientTicks=641),
            lambda r: r['timingPasses'][0]['samples'][40].update(tick=165),
            lambda r: r['timingPasses'][0]['samples'][40]['benchmarkSceneCounts'].pop('oceanQuads'),
            lambda r: r['timingPasses'][0]['benchmarkControls']['start']['counts'].pop('cloudCells'),
            lambda r: r['timingPasses'][0]['samples'][40]['benchmarkSceneCounts'].update(oceanAnimals=True),
            lambda r: r['timingPasses'][0]['samples'][40]['benchmarkSceneCounts'].update(oceanAnimals=-1),
            lambda r: r['timingPasses'].reverse(),
            lambda r: r['route'].update(x=99),
        )
        for mutate in mutations:
            candidate = self.controlled(True); mutate(candidate)
            with self.subTest(mutation=mutate), self.assertRaises(ValueError):
                module.compare(self.controlled(), candidate, 'full-production-regression')

    def test_regression_does_not_upgrade_legacy_or_mixed_control_records(self):
        for baseline, candidate in ((report(), report(True)), (report(), self.controlled(True)),
                                    (self.controlled(), report(True))):
            with self.assertRaisesRegex(ValueError, 'controlled benchmark scene evidence'):
                module.compare(baseline, candidate, 'full-production-regression')
        legacy = module.compare(report(), report(True))
        self.assertIn('legacy_uncontrolled', legacy['sourceSceneWarmupMode'])
        self.assertIsNone(legacy['contentChanged'])
        self.assertFalse(legacy['appearancePreservingOptimizationTargetsApplicable'])

    def test_regression_requires_matching_raw_windows_runtime_harness_and_settings(self):
        mutations = (
            lambda r: r['timingPasses'][0].pop('windowAtEnd'),
            lambda r: r['timingPasses'][0]['windowAtStart'].update(framebufferWidth=1280),
            lambda r: r['timingPasses'][0]['windowAtStart'].update(vsync=True),
            lambda r: r['timingPasses'][0]['windowAtStart'].update(effectiveFpsLimit=120),
            lambda r: r['timingPasses'][0]['windowAtStart'].update(configuredFpsLimit=260.0),
            lambda r: r['timingPasses'][0].update(performanceValid=False),
            lambda r: r['runtimeIdentity']['versions'].update(minecraft='different'),
            lambda r: r['runtimeIdentity']['modOrigins']['minecraft'].update(archiveSha256=['e' * 64]),
            lambda r: r['runtimeIdentity']['qaHarness'].update(classSha256='e' * 64),
            lambda r: r['runtimeIdentity'].update(device='different-device'),
            lambda r: r['settings'].update(activity=0),
            lambda r: r['settings'].update(activity=True),
        )
        for mutate in mutations:
            candidate = self.controlled(True); mutate(candidate)
            with self.subTest(mutation=mutate), self.assertRaises(ValueError):
                module.compare(self.controlled(), candidate, 'full-production-regression')
        result = module.compare(self.controlled(), self.controlled(True), 'full-production-regression')
        self.assertFalse(result['contentChanged'])
        window = result['timingWindowIdentity']['phases']['phase-0']['windowAtStart']
        self.assertNotIn('capturedNanoTime', window); self.assertNotIn('nativeFramePacing', window)

    def test_both_controlled_modes_require_matching_eligible_start_and_end_windows(self):
        mutations = (
            lambda p, b: p.pop(b),
            lambda p, b: p[b].update(framebufferWidth=1280),
            lambda p, b: p[b].update(framebufferHeight=720),
            lambda p, b: p[b].update(vsync=True),
            lambda p, b: p[b].update(effectiveFpsLimit=120),
            lambda p, b: p[b].update(configuredFpsLimit=120),
            lambda p, b: p[b].update(presentationEligible=False),
        )
        for kind in module.COMPARISON_KINDS:
            for boundary in ('windowAtStart', 'windowAtEnd'):
                for mutate in mutations:
                    candidate = self.instrumented(True)
                    mutate(candidate['timingPasses'][0], boundary)
                    with self.subTest(kind=kind, boundary=boundary, mutation=mutate), self.assertRaises(ValueError):
                        module.compare(self.instrumented(), candidate, kind)
            result = module.compare(self.instrumented(), self.instrumented(True), kind)
            self.assertTrue(result['timingWindowIdentity']['matched'])
            window = result['timingWindowIdentity']['phases']['phase-0']['windowAtEnd']
            self.assertEqual(1920, window['framebufferWidth'])
            self.assertEqual(1080, window['framebufferHeight'])
            self.assertNotIn('capturedNanoTime', window); self.assertNotIn('nativeFramePacing', window)

    def test_pure_mode_retains_both_early_underwater_count_mismatches(self):
        candidate = self.instrumented(True)
        phase = next(p for p in candidate['timingPasses'] if p['view'] == 'underwater' and p['effectsEnabled'])
        for sample in phase['samples']:
            if sample['tick'] in (8, 16):
                sample['benchmarkSceneCounts']['oceanAnimals'] += 1
        with self.assertRaisesRegex(ValueError, 'matching content'):
            module.compare(self.instrumented(), candidate)

    def test_identical_resizes_within_or_between_phases_cannot_match(self):
        for kind in module.COMPARISON_KINDS:
            for changed_boundaries in ((0, ('windowAtEnd',)), (1, ('windowAtStart', 'windowAtEnd'))):
                baseline, candidate = self.instrumented(), self.instrumented(True)
                phase_index, boundaries = changed_boundaries
                for report_ in (baseline, candidate):
                    for boundary in boundaries:
                        report_['timingPasses'][phase_index][boundary].update(framebufferWidth=1280, framebufferHeight=720)
                with self.subTest(kind=kind, changed=changed_boundaries), self.assertRaisesRegex(ValueError, 'remain fixed'):
                    module.compare(baseline, candidate, kind)

    def test_matching_fixed_viewport_is_resolution_agnostic(self):
        # The native launcher selects 1080p. The comparison helper also supports
        # explicitly scoped diagnostics at other fixed resolutions, never mixing them.
        for kind in module.COMPARISON_KINDS:
            baseline, candidate = self.instrumented(), self.instrumented(True)
            for report_ in (baseline, candidate):
                for phase in report_['timingPasses']:
                    for boundary in ('windowAtStart', 'windowAtEnd'):
                        phase[boundary].update(framebufferWidth=1280, framebufferHeight=720)
            result = module.compare(baseline, candidate, kind)
            viewport = result['timingWindowIdentity']['phases']['phase-0']['windowAtStart']
            self.assertEqual((1280, 720), (viewport['framebufferWidth'], viewport['framebufferHeight']))

    def test_reviewed_expanded_settings_migration_is_explicit_and_retains_actual_maps(self):
        baseline, candidate = self.controlled(), self.controlled(True)
        self.assertEqual(19, len(baseline['expandedSettings']))
        candidate['expandedSettings'].update(bookGlyphs=True, atmosphereOwner='AUTO')
        with self.assertRaisesRegex(ValueError, 'must match exactly'): module.compare(baseline, candidate)
        result = module.compare(baseline, candidate, 'full-production-regression')
        migration = result['expandedSettingsMigration']
        self.assertEqual(baseline['expandedSettings'], migration['actual']['before'])
        self.assertEqual(candidate['expandedSettings'], migration['actual']['after'])
        self.assertEqual({'bookGlyphs': True, 'atmosphereOwner': 'AUTO'}, migration['appliedNormalizations']['before'])
        self.assertEqual({}, migration['appliedNormalizations']['after'])
        baseline['expandedSettings']['biomeMotes'] = candidate['expandedSettings']['biomeMotes'] = False
        candidate['expandedSettings']['bookGlyphs'] = False
        normalized = module.compare(baseline, candidate, 'full-production-regression')['expandedSettingsMigration']['normalized']
        self.assertFalse(normalized['bookGlyphs'])

    def test_expanded_migration_rejects_unknown_missing_untyped_or_different_selections(self):
        mutations = (
            lambda v: v.update(bookGlyphs=False), lambda v: v.update(atmosphereOwner='SHADER'),
            lambda v: v.update(unknownEffect=True), lambda v: v.pop('windSmoke'),
            lambda v: v.update(bookGlyphs=1), lambda v: v.update(biomeMotes=1),
            lambda v: v.update(depthWaterStrength=float('nan')), lambda v: v.update(depthWaterStrength=True),
            lambda v: v.update(depthWaterStrength=1.1),
        )
        for mutate in mutations:
            candidate = self.controlled(True); candidate['expandedSettings'].update(bookGlyphs=True, atmosphereOwner='AUTO')
            mutate(candidate['expandedSettings'])
            with self.subTest(mutation=mutate), self.assertRaises(ValueError):
                module.compare(self.controlled(), candidate, 'full-production-regression')

    def test_regression_uses_strict_frame_no_increase_without_claiming_final_acceptance(self):
        candidate = self.controlled(True)
        for phase in candidate['timingPasses']: phase['nativeWorldTiming']['worldFrameInterval']['p95Ms'] = 8.1
        result = module.compare(self.controlled(), candidate, 'full-production-regression')
        self.assertFalse(result['views']['surface']['earlyBudgetObservations']['worldFrameP95NoHigher'])
        self.assertNotIn('worldFrameP95NoMoreThan5PercentHigher', result['views']['surface']['earlyBudgetObservations'])
        self.assertIn('not established', result['finalFiveInterleavedReleaseGate'])

    def test_cli_records_the_explicit_comparison_kind_in_json_and_stdout(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory); before = root / 'before.json'; after = root / 'after.json'; output = root / 'comparison.json'
            before.write_text(json.dumps(self.controlled()), 'utf-8'); after.write_text(json.dumps(self.controlled(True)), 'utf-8')
            with patch.object(sys, 'argv', ['compare', str(before), str(after), '--comparison-kind', 'full-production-regression',
                                          '--output', str(output)]), patch('builtins.print') as printed:
                module.main()
            self.assertEqual('full-production-regression', json.loads(output.read_text('utf-8'))['comparisonKind'])
            self.assertEqual('full-production-regression', json.loads(printed.call_args.args[0])['comparisonKind'])
        with self.assertRaisesRegex(ValueError, 'Unknown ocean comparison kind'):
            module.compare(self.controlled(), self.controlled(True), 'anything-else')

    def test_controlled_scene_timestamps_can_differ_but_seeds_ticks_and_counts_match(self):
        result = module.compare(self.controlled(), self.controlled(True))
        self.assertTrue(result['benchmarkSceneControls']['matched'])
        self.assertEqual(result['sourceSceneWarmupMode'], module.BENCHMARK_SCENE_MODE)

    def test_loaded_window_identity_matches_while_poll_diagnostics_remain_separate(self):
        for kind in module.COMPARISON_KINDS:
            before, after = self.controlled(), self.controlled(True)
            result = module.compare(before, after, kind)
            self.assertEqual(module.TERRAIN_READINESS_POLICY, result['terrainReadinessPolicy'])
            self.assertFalse(result['contentChanged'])
            normalized = module.benchmark_scene_controls(after)['phase-0']['terrainReadiness']
            self.assertNotIn('diagnostics', normalized)
            self.assertEqual(289, len(normalized['identity']['requiredChunks']))
            evidence = result['terrainReadinessEvidence']
            self.assertEqual(2, evidence['before']['phase-0']['diagnostics']['polls'])
            self.assertEqual(8, evidence['after']['phase-0']['diagnostics']['polls'])
            self.assertTrue(evidence['after']['phase-0']['identity']['readyAtReset'])

    def test_terrain_evidence_is_mandatory_and_actual_ready_foot_still_compares_exactly(self):
        mutations = (
            lambda r: r.pop('terrainReadinessPolicy'),
            lambda r: r.update(terrainReadinessPolicy='assume ready'),
            lambda r: r['timingPasses'][0]['benchmarkControls'].pop('terrainReadiness'),
            lambda r: r['timingPasses'][0]['benchmarkControls']['identity'].pop('terrainReadinessPolicy'),
            lambda r: r['timingPasses'][0]['benchmarkControls']['terrainReadiness']['identity'].update(readyAtReset=False),
            lambda r: r['timingPasses'][0]['benchmarkControls']['terrainReadiness']['identity'].update(nativeViewMaskVerified=False),
            lambda r: r['timingPasses'][0]['benchmarkControls']['terrainReadiness']['queryAbi'].update(createFalseVerified=False),
            lambda r: r['timingPasses'][0]['benchmarkControls']['terrainReadiness']['diagnostics'].update(waitedClientTicks=401),
            lambda r: r['timingPasses'][0]['benchmarkControls']['terrainReadiness']['identity']['actualFootAtReady'].update(x=.500001),
            lambda r: r['timingPasses'][0]['samples'][0]['simulationObservation'].update(renderDistance=160.),
        )
        for kind in module.COMPARISON_KINDS:
            for mutate in mutations:
                after = self.controlled(True); mutate(after)
                with self.subTest(kind=kind, mutation=mutate), self.assertRaises(ValueError):
                    module.compare(self.controlled(), after, kind)

    def test_camera_controlled_v2_without_loaded_terrain_proof_cannot_be_upgraded(self):
        for kind in module.COMPARISON_KINDS:
            before, after = self.controlled(), self.controlled(True)
            for value in (before, after):
                value['sourceSceneWarmupMode'] = 'constructor-seeded-in-place-real-ticks-eye-camera-v2'
                value.pop('terrainReadinessPolicy')
                for phase in value['timingPasses']:
                    phase['benchmarkControls']['identity']['mode'] = value['sourceSceneWarmupMode']
                    phase['benchmarkControls']['identity'].pop('terrainReadinessPolicy')
                    phase['benchmarkControls'].pop('terrainReadiness')
            with self.subTest(kind=kind), self.assertRaisesRegex(ValueError, 'terrain-unverified'):
                module.compare(before, after, kind)

    def test_tick_camera_matches_while_interpolated_render_camera_and_release_hash_can_differ(self):
        for kind in module.COMPARISON_KINDS:
            before, after = self.controlled(), self.controlled(True)
            sample = after['timingPasses'][0]['samples'][40]
            sample['rawRenderCamera'] = {'x': -1234.5, 'y': 61.4, 'z': 98.2}
            result = module.compare(before, after, kind)
            self.assertEqual(module.SIMULATION_CAMERA_POLICY, result['simulationCameraPolicy'])
            state = module.benchmark_scene_controls(after)['phase-0']
            self.assertNotIn('rawRenderCamera', state['cameraSamples'][40])
            self.assertEqual(sample['simulationObservation'], state['cameraSamples'][40]['simulationObservation'])
            proof = result['simulationCameraAbiEvidence']
            self.assertEqual('a' * 64, proof['before']['phase-0']['overheadClientClassSha256'])
            self.assertEqual('b' * 64, proof['after']['phase-0']['overheadClientClassSha256'])
            self.assertFalse(result['contentChanged'])

    def test_camera_v1_records_remain_confounded_even_when_both_claim_matching_controls(self):
        for kind in module.COMPARISON_KINDS:
            before, after = self.controlled(), self.controlled(True)
            for value in (before, after):
                value['sourceSceneWarmupMode'] = 'constructor-seeded-in-place-real-ticks-v1'
                value.pop('simulationCameraPolicy')
                for phase in value['timingPasses']:
                    phase['benchmarkControls']['identity']['mode'] = value['sourceSceneWarmupMode']
                    phase['benchmarkControls']['identity'].pop('simulationCameraPolicy')
                    phase['benchmarkControls'].pop('camera')
                    phase['benchmarkControls'].pop('cameraAbi')
            with self.subTest(kind=kind), self.assertRaisesRegex(ValueError, 'v1.*confounded'):
                module.compare(before, after, kind)

    def test_camera_policy_hook_counters_and_exact_callsite_abi_are_required(self):
        mutations = (
            lambda r: r.pop('simulationCameraPolicy'),
            lambda r: r.update(simulationCameraPolicy='last interpolated render frame'),
            lambda r: r['timingPasses'][0]['benchmarkControls']['identity'].pop('simulationCameraPolicy'),
            lambda r: r['timingPasses'][0]['benchmarkControls'].pop('camera'),
            lambda r: r['timingPasses'][0]['benchmarkControls']['camera'].update(positionSubstitutions=779),
            lambda r: r['timingPasses'][0]['benchmarkControls']['camera'].update(returnedObservations=781),
            lambda r: r['timingPasses'][0]['benchmarkControls']['camera'].update(completedTicks=780.0),
            lambda r: r['timingPasses'][0]['benchmarkControls']['camera'].update(invariantViolations=1),
            lambda r: r['timingPasses'][0]['benchmarkControls']['camera'].update(stopped=False),
            lambda r: r['timingPasses'][0]['benchmarkControls'].pop('cameraAbi'),
            lambda r: r['timingPasses'][0]['benchmarkControls']['cameraAbi'].update(cameraPositionInvocations=2),
            lambda r: r['timingPasses'][0]['benchmarkControls']['cameraAbi'].update(tickObserveInvocations=True),
            lambda r: r['timingPasses'][0]['benchmarkControls']['cameraAbi'].update(observeDescriptor='wrong'),
            lambda r: r['timingPasses'][0]['benchmarkControls']['cameraAbi'].update(overheadClientClassSha256='b' * 63),
            lambda r: r['timingPasses'][0]['benchmarkControls']['cameraAbi'].update(overheadClientClassSha256='c' * 64),
        )
        for kind in module.COMPARISON_KINDS:
            for mutate in mutations:
                after = self.controlled(True); mutate(after)
                with self.subTest(kind=kind, mutation=mutate), self.assertRaisesRegex(ValueError, 'Benchmark|benchmark'):
                    module.compare(self.controlled(), after, kind)

    def test_every_simulation_observation_pose_and_sample_boundary_must_match_in_both_modes(self):
        mutations = (
            lambda s: s.pop('simulationObservation'),
            lambda s: s.pop('postStepPlayerEye'),
            lambda s: s.pop('rawRenderCamera'),
            lambda s: s.update(simulationTick=143),
            lambda s: s.update(distance=3.1),
            lambda s: s['rawRenderCamera'].update(x=float('nan')),
            lambda s: s['postStepPlayerEye'].update(x=s['postStepPlayerEye']['x'] + .1),
            lambda s: s['camera'].update(y=s['camera']['y'] + .1),
            lambda s: s['simulationObservation']['camera'].update(x=s['camera']['x'] + .1),
            lambda s: s['simulationObservation'].update(biome='FOREST'),
            lambda s: s['simulationObservation'].update(rain=.1),
            lambda s: s['simulationObservation'].update(terrainHeight=39.),
            lambda s: s['simulationObservation'].update(renderDistance=161.),
            lambda s: s['simulationObservation'].update(dayFraction=float('inf')),
            lambda s: s['simulationObservation'].update(openSky=1),
            lambda s: s['simulationObservation'].update(biome={}),
            lambda s: s['simulationObservation'].update(extraObservedField=True),
        )
        for kind in module.COMPARISON_KINDS:
            for mutate in mutations:
                after = self.controlled(True); mutate(after['timingPasses'][0]['samples'][0])
                with self.subTest(kind=kind, mutation=mutate), self.assertRaisesRegex(ValueError, 'Benchmark|benchmark|Terrain readiness'):
                    module.compare(self.controlled(), after, kind)

    def test_camera_policy_without_complete_scene_controls_cannot_be_reclassified_as_legacy(self):
        before, after = self.controlled(), self.controlled(True)
        for value in (before, after):
            value.pop('sourceSceneWarmupMode')
            for phase in value['timingPasses']: phase.pop('benchmarkControls')
        with self.assertRaisesRegex(ValueError, 'lack an explicit'):
            module.compare(before, after)

    def test_controlled_scene_rejects_rng_clock_extra_tick_or_population_change(self):
        mutations = (
            lambda p: p['benchmarkControls']['identity'].update(sceneSeed=7),
            lambda p: p['benchmarkControls']['end'].update(sceneTimeSeconds=39.05),
            lambda p: p['benchmarkControls']['end'].update(sceneTimeSeconds=float('nan')),
            lambda p: p.update(clientTicks=641),
            lambda p: p['benchmarkControls']['identity'].update(stopCallbacks=2),
            lambda p: p['benchmarkControls']['start']['counts'].update(cloudQuads=12),
            lambda p: p['samples'][40]['benchmarkSceneCounts'].update(birds=1),
            lambda p: p['samples'].append(copy.deepcopy(p['samples'][-1])),
        )
        for mutate in mutations:
            candidate = self.controlled(True); mutate(candidate['timingPasses'][0])
            with self.assertRaisesRegex(ValueError, 'Benchmark|benchmark'):
                module.compare(self.controlled(), candidate)

    def test_legacy_preliminary_reports_are_labelled_and_cannot_mix_with_controlled(self):
        self.assertIn('legacy_uncontrolled', module.compare(report(), report(True))['sourceSceneWarmupMode'])
        with self.assertRaisesRegex(ValueError, 'Benchmark scene controls'):
            module.compare(report(), self.controlled(True))

    def test_matching_release_runs_compare_active_passes_against_off_controls(self):
        result = module.compare(report(), report(True))
        view = result['views']['underwater']
        self.assertAlmostEqual(view['geometryExtractionMeanMs']['changePercent'], -100 / 3)
        self.assertAlmostEqual(view['incrementalEstimates']['after']['gpuMeanDifferenceMs'], .4)
        self.assertEqual(-60, view['geometryAllocatedMeanBytesPerWorldFrame']['changePercent'])
        self.assertNotIn('geometryAllocationMeanReducedAtLeast50Percent', view['earlyBudgetObservations'])
        self.assertEqual('legacy_extraction_only_diagnostic', result['ownedRenderWorkInstrumentation']['status'])
        self.assertIn('not established', result['finalFiveInterleavedReleaseGate'])

    def test_negative_gpu_control_subtraction_cannot_pass_even_when_other_artifact_is_positive(self):
        for invalid_label in ('before', 'after'):
            with self.subTest(invalid_label=invalid_label):
                before, after = report(), report(True)
                selected = before if invalid_label == 'before' else after
                for phase in selected['timingPasses']:
                    if phase['view'] == 'underwater':
                        phase['nativeWorldTiming']['gpuWorldRender']['meanMs'] = .2 if phase['effectsEnabled'] else 1.
                result = module.compare(before, after)
                view = result['views']['underwater']
                estimate = view['incrementalEstimates'][invalid_label]
                self.assertAlmostEqual(estimate['gpuMeanDifferenceMs'], -.8)
                self.assertFalse(estimate['gpuMeanEstimateUsable'])
                self.assertEqual(estimate['gpuMeanEstimateReason'], 'negative_on_minus_off_gpu_mean_difference')
                other = view['incrementalEstimates']['after' if invalid_label == 'before' else 'before']
                self.assertTrue(other['gpuMeanEstimateUsable'])
                self.assertFalse(view['earlyBudgetObservations']['incrementalGpuMeanAtMostHalfMs'])
                self.assertFalse(view['earlyBudgetObservations']['incrementalGpuMeanEstimatesUsable'])
                self.assertEqual(view['earlyBudgetObservations']['incrementalGpuMeanUnusableReasons'],
                                 {invalid_label: 'negative_on_minus_off_gpu_mean_difference'})
                self.assertTrue(result['views']['surface']['earlyBudgetObservations']['incrementalGpuMeanAtMostHalfMs'])
                self.assertEqual(result['status'], 'early_comparison_requires_visual_review_and_final_interleaved_benchmarks')

    def test_invalid_gpu_duration_cannot_create_a_positive_budget_pass(self):
        before, after = report(), report(True)
        for phase in before['timingPasses']:
            if phase['view'] == 'underwater':
                phase['nativeWorldTiming']['gpuWorldRender']['meanMs'] = .2 if phase['effectsEnabled'] else -.1
        result = module.compare(before, after)['views']['underwater']
        self.assertAlmostEqual(result['incrementalEstimates']['before']['gpuMeanDifferenceMs'], .3)
        self.assertEqual(result['incrementalEstimates']['before']['gpuMeanEstimateReason'], 'invalid_gpu_mean_input')
        self.assertFalse(result['earlyBudgetObservations']['incrementalGpuMeanAtMostHalfMs'])

    def test_timing_only_windows_do_not_claim_coverage_or_video(self):
        baseline, candidate = report(), report(True)
        for value in (baseline, candidate):
            value.pop('coverageAcceptance')
            value['timingOnly'] = True
            value['videoStatus'] = 'not_collected_timing_only'
        result = module.compare(baseline, candidate)
        self.assertEqual(result['coverageBefore'], {'status': 'not_collected_timing_only'})
        self.assertEqual(result['coverageAfter'], {'status': 'not_collected_timing_only'})
        self.assertEqual(result['nativeVideos'], {'before': [], 'after': []})

    def test_route_runtime_settings_and_release_identity_must_match(self):
        for mutate in (lambda value: value['route'].update(x=100),
                       lambda value: value['runtimeIdentity']['versions'].update(minecraft='other'),
                       lambda value: value['expandedSettings'].update(bioluminescence=False),
                       lambda value: value['runtimeIdentity'].update(evidenceJarSha256='a' * 64)):
            candidate = report(True); mutate(candidate)
            with self.assertRaises(ValueError): module.compare(report(), candidate)

    def test_complete_route_contents_override_nondeterministic_map_order_not_semantic_changes(self):
        baseline, candidate = report(), report(True)
        candidate['route'] = dict(reversed(list(candidate['route'].items())))
        candidate['route']['terrainSamples'][0] = dict(reversed(list(candidate['route']['terrainSamples'][0].items())))
        candidate['routeSha256'] = 'old-gson-map-order-hash'
        result = module.compare(baseline, candidate)
        self.assertEqual(result['routeSha256'], module.canonical_route_identity(baseline))
        self.assertEqual(result['reportedRouteHashes']['after'], 'old-gson-map-order-hash')
        candidate['route']['terrainSamples'][0]['seafloorY'] = 39
        with self.assertRaisesRegex(ValueError, 'Complete route identity differs'):
            module.compare(baseline, candidate)
        candidate.pop('route')
        with self.assertRaises(ValueError): module.compare(baseline, candidate)

    def test_invalid_window_unavailable_allocation_or_missing_off_control_cannot_pass(self):
        mutations = (
            lambda value: value['timingPasses'][0].update(performanceValid=False),
            lambda value: value['timingPasses'][0]['nativeWorldTiming']['overheadGeometryAllocation'].update(available=False),
            lambda value: value.update(timingPasses=[phase for phase in value['timingPasses'] if phase['effectsEnabled']]),
        )
        for mutate in mutations:
            candidate = report(True); mutate(candidate)
            with self.assertRaises(ValueError): module.compare(report(), candidate)

    def test_reported_dependency_set_must_match_in_both_directions(self):
        for companion_in_before, companion_in_after in ((False, True), (True, False)):
            with self.subTest(companion_in_before=companion_in_before, companion_in_after=companion_in_after):
                baseline, candidate = report(), report(True)
                if companion_in_before:
                    baseline['runtimeIdentity']['versions']['additional-water-mod'] = '1.0'
                if companion_in_after:
                    candidate['runtimeIdentity']['versions']['additional-water-mod'] = '1.0'
                with self.assertRaisesRegex(ValueError, 'dependency set or version differs'):
                    module.compare(baseline, candidate)
        baseline, candidate = report(), report(True)
        for value in (baseline, candidate):
            value['runtimeIdentity']['versions']['additional-water-mod'] = '1.0'
            value['runtimeIdentity']['modOrigins']['additional-water-mod'] = origin()
        self.assertIn('underwater', module.compare(baseline, candidate)['views'])

    def test_same_version_dependency_content_and_executed_harness_must_match(self):
        mutations = (
            lambda value: value['runtimeIdentity']['modOrigins']['minecraft'].update(archiveSha256=['e' * 64]),
            lambda value: value['runtimeIdentity']['modOrigins']['minecraft'].update(directorySha256=['e' * 64]),
            lambda value: value['runtimeIdentity']['qaHarness'].update(sourceSha256='e' * 64),
            lambda value: value['runtimeIdentity']['qaHarness'].update(classSha256='e' * 64),
            lambda value: value['runtimeIdentity']['qaHarness']['classFiles'].update({'dev/overhead/qa/Driver.class': 'e' * 64}),
        )
        for mutate in mutations:
            candidate = report(True); mutate(candidate)
            with self.assertRaisesRegex(ValueError, 'content identity differs|harness source or compiled classes differ'):
                module.compare(report(), candidate)

    def test_origin_machine_paths_are_neither_compared_nor_returned(self):
        baseline, candidate = report(), report(True)
        baseline['runtimeIdentity']['modOrigins']['minecraft']['absolutePath'] = 'C:/private-before/minecraft.jar'
        candidate['runtimeIdentity']['modOrigins']['minecraft']['absolutePath'] = 'D:/private-after/minecraft.jar'
        result = module.compare(baseline, candidate)
        self.assertNotIn('absolutePath', result['dependencyOrigins']['minecraft'])
        self.assertNotIn('private-before', str(result))

    def test_legacy_missing_harness_or_unreadable_archive_cannot_compare(self):
        mutations = (
            lambda value: value['runtimeIdentity'].pop('identitySchemaVersion'),
            lambda value: value['runtimeIdentity']['qaHarness'].pop('classFiles'),
            lambda value: value['runtimeIdentity']['modOrigins']['minecraft'].update(inaccessibleOrigins=1),
        )
        for mutate in mutations:
            candidate = report(True); mutate(candidate)
            with self.assertRaises(ValueError): module.compare(report(), candidate)

    def test_matching_stale_processed_resources_or_legacy_schema_cannot_compare(self):
        baseline, candidate = report(), report(True)
        for value in (baseline, candidate):
            value['runtimeIdentity']['qaHarness']['runtimeResources']['resources/overhead.qa.mixins.json'] = 'old-resource'
        with self.assertRaisesRegex(ValueError, 'Runtime QA resource differs'):
            module.compare(baseline, candidate)
        candidate = report(True)
        candidate['runtimeIdentity']['identitySchemaVersion'] = 2
        with self.assertRaisesRegex(ValueError, 'processed resource identity v3'):
            module.compare(report(), candidate)

    def test_zero_baseline_does_not_claim_a_percentage_reduction(self):
        self.assertIsNone(module.change(0, 0)['changePercent'])
        self.assertFalse(module.reduced_by(module.change(0, 0), 25))

    def test_known_v4_modes_and_same_variants_preserve_actual_label(self):
        from test_early_scene_reset import v4_metadata
        for variant in ('legacy-eight-finals-v1', 'satellite-pair-salted-rng-v1'):
            before = v4_metadata(self.controlled(False), 'timing', variant)
            after = v4_metadata(self.controlled(True), 'timing', variant)
            result = module.compare(before, after)
            self.assertEqual(result['sourceSceneWarmupMode'], module.BENCHMARK_SCENE_MODE_V4)
            self.assertEqual(result['sceneResetProtocol']['variants'], {'before': variant, 'after': variant})

    def test_full_regression_records_known_shape_migration_without_claiming_legacy_satellites(self):
        from test_early_scene_reset import v4_metadata
        before = v4_metadata(self.controlled(False), 'timing', 'legacy-eight-finals-v1')
        after = v4_metadata(self.controlled(True), 'timing', 'satellite-pair-salted-rng-v1')
        for value in (before, after): value['settings'].update(aircraft=True, contrails=False)
        after['expandedSettings'].update(satellites=True, satelliteTrains=False)
        result = module.compare(before, after, 'full-production-regression')
        self.assertEqual(result['sceneResetProtocol']['selectedFinalFieldCounts'], {'before': 8, 'after': 10})
        migration = result['expandedSettingsMigration']
        self.assertNotIn('satellites', migration['actual']['before'])
        self.assertEqual(migration['appliedNormalizations']['before']['satellites'], True)
        self.assertEqual(migration['appliedNormalizations']['before']['satelliteTrains'], False)
        self.assertFalse(migration['legacySatelliteSupportClaimed'])
        self.assertFalse(result['benchmarkSceneControls']['beforePhases']['phase-0']['reset']['satelliteCounts']['available'])
        self.assertTrue(result['benchmarkSceneControls']['afterPhases']['phase-0']['reset']['satelliteCounts']['available'])
        with self.assertRaises(ValueError): module.compare(before, after)

    def test_v4_rejects_mixed_modes_unknown_variants_fields_and_wrong_satellite_migration(self):
        from test_early_scene_reset import v4_metadata
        for mutation in ('mixed', 'variant', 'harness', 'unknown_setting', 'wrong_selector', 'missing_selector'):
            before = v4_metadata(self.controlled(False), 'timing', 'legacy-eight-finals-v1')
            after = v4_metadata(self.controlled(True), 'timing', 'satellite-pair-salted-rng-v1')
            for value in (before, after): value['settings'].update(aircraft=True, contrails=False)
            after['expandedSettings'].update(satellites=True, satelliteTrains=False)
            if mutation == 'mixed': before = self.controlled(False)
            elif mutation == 'variant': after['timingPasses'][1]['benchmarkControls']['start']['sceneResetVariant'] = 'unknown'
            elif mutation == 'harness': after['runtimeIdentity']['qaHarness']['classSha256'] = '9' * 64
            elif mutation == 'unknown_setting': after['expandedSettings']['unreviewedSky'] = True
            elif mutation == 'wrong_selector': after['expandedSettings']['satelliteTrains'] = True
            else: before['settings'].pop('aircraft'); after['settings'].pop('aircraft')
            with self.subTest(mutation=mutation), self.assertRaises(ValueError):
                module.compare(before, after, 'full-production-regression')


if __name__ == '__main__':
    unittest.main()
