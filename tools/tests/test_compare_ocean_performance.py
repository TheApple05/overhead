"""Meaningful guards for matched benchmark evidence; standard-library unittest only."""
import copy
import importlib.util
from pathlib import Path
import unittest

spec = importlib.util.spec_from_file_location('ocean_compare', Path(__file__).resolve().parents[1] / 'compare_ocean_performance.py')
module = importlib.util.module_from_spec(spec)
spec.loader.exec_module(module)


def report(candidate=False):
    phases = []
    for view in ('surface', 'underwater'):
        for active in (False, True):
            phases.append({'view': view, 'effectsEnabled': active, 'performanceValid': True,
                           'allOceanQuadsRetainedInEnvironment': True,
                           'simulationCpu': {'p95Ms': .8 if candidate else 1.2},
                           'nativeWorldTiming': {
                               'overheadGeometryCpu': {'meanMs': .2 if candidate else .3, 'p95Ms': .3 if candidate else .4},
                               'gpuWorldRender': {'meanMs': (.7 if candidate else .8) if active else .3,
                                                  'p95Ms': .9 if active else .4},
                               'worldFrameInterval': {'p95Ms': 7 if candidate else 8},
                               'overheadGeometryAllocation': {'available': True, 'bytesPerAcceptedWorldFrame': {'mean': 400 if candidate else 1000}}}})
    return {'routeSha256': 'route-one', 'uncappedRequested': True, 'settings': {'activity': 1},
            'expandedSettings': {'bioluminescence': True},
            'runtimeIdentity': {'versions': {'minecraft': '26.3', 'overhead': 'candidate' if candidate else 'baseline'},
                                'device': 'reference-device', 'evidenceJarSha256': ('b' if candidate else 'a') * 64},
            'timingPasses': phases, 'coverageAcceptance': {'effects': True}}


class OceanComparisonTests(unittest.TestCase):
    def test_matching_release_runs_compare_active_passes_against_off_controls(self):
        result = module.compare(report(), report(True))
        view = result['views']['underwater']
        self.assertAlmostEqual(view['geometryExtractionMeanMs']['changePercent'], -100 / 3)
        self.assertAlmostEqual(view['incrementalEstimates']['after']['gpuMeanDifferenceMs'], .4)
        self.assertTrue(view['earlyBudgetObservations']['geometryAllocationMeanReducedAtLeast50Percent'])
        self.assertIn('not established', result['finalFiveInterleavedReleaseGate'])

    def test_route_runtime_settings_and_release_identity_must_match(self):
        for mutate in (lambda value: value.update(routeSha256='different-route'),
                       lambda value: value['runtimeIdentity']['versions'].update(minecraft='other'),
                       lambda value: value['expandedSettings'].update(bioluminescence=False),
                       lambda value: value['runtimeIdentity'].update(evidenceJarSha256='a' * 64)):
            candidate = report(True); mutate(candidate)
            with self.assertRaises(ValueError): module.compare(report(), candidate)

    def test_invalid_window_unavailable_allocation_or_missing_off_control_cannot_pass(self):
        mutations = (
            lambda value: value['timingPasses'][0].update(performanceValid=False),
            lambda value: value['timingPasses'][0]['nativeWorldTiming']['overheadGeometryAllocation'].update(available=False),
            lambda value: value.update(timingPasses=[phase for phase in value['timingPasses'] if phase['effectsEnabled']]),
        )
        for mutate in mutations:
            candidate = report(True); mutate(candidate)
            with self.assertRaises(ValueError): module.compare(report(), candidate)

    def test_zero_baseline_does_not_claim_a_percentage_reduction(self):
        self.assertIsNone(module.change(0, 0)['changePercent'])
        self.assertFalse(module.reduced_by(module.change(0, 0), 25))


if __name__ == '__main__':
    unittest.main()
