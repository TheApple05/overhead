"""Meaningful guards for matched benchmark evidence; standard-library unittest only."""
import importlib.util
from pathlib import Path
import unittest
import copy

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
            'route': {'x': .5, 'z': .5, 'dx': 1.0, 'dz': 0.0, 'length': 512,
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
        for index, phase in enumerate(value['timingPasses']):
            phase['name'] = f'phase-{index}'
            phase['clientTicks'] = 640
            phase['routeDistanceBlocks'] = 512.0
            counts = {key: 0 for key in module.BENCHMARK_COUNT_KEYS}
            identity = {'mode': module.BENCHMARK_SCENE_MODE, 'sceneSeed': 0x4f76657268656164,
                        'environmentSeed': 0x4f76657268656164, 'warmupTicks': 140, 'routeTicks': 640,
                        'startCallbacks': 1, 'stopCallbacks': 1}
            control = {'identity': identity}
            for name, age in (('reset', 0), ('start', 140), ('end', 780)):
                control[name] = {'ageTicks': age, 'sceneTimeSeconds': age * .05, 'environmentTicks': age,
                                 'counts': counts.copy(), 'recordedUtc': 'before' if not candidate else 'after'}
            phase['benchmarkControls'] = control
            phase['samples'] = [{'tick': tick, 'benchmarkSceneCounts': counts.copy()} for tick in range(4, 641, 4)]
        return value

    def test_controlled_scene_timestamps_can_differ_but_seeds_ticks_and_counts_match(self):
        result = module.compare(self.controlled(), self.controlled(True))
        self.assertTrue(result['benchmarkSceneControls']['matched'])
        self.assertEqual(result['sourceSceneWarmupMode'], module.BENCHMARK_SCENE_MODE)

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
        self.assertTrue(view['earlyBudgetObservations']['geometryAllocationMeanReducedAtLeast50Percent'])
        self.assertIn('not established', result['finalFiveInterleavedReleaseGate'])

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


if __name__ == '__main__':
    unittest.main()
