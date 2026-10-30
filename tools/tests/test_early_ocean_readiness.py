"""Loaded terrain, no-create query and finite-wait evidence guards; no game access."""
import copy
from pathlib import Path
import sys
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from early_ocean_readiness import (TERRAIN_READINESS_POLICY, native_view_contains,
                                   validate_phase_readiness, validate_report_readiness)
import test_controlled_ocean_qa as fixtures


def phase(view='surface', route=None):
    route = route or {'x': .5, 'z': .5, 'seaLevel': 63}
    return {'view': view, 'samples': [{'simulationObservation': {'renderDistance': 192.}}],
            'benchmarkControls': {'terrainReadiness': fixtures.terrain_readiness_fixture(route, view)}}, route


class TerrainReadinessGuardTests(unittest.TestCase):
    def test_complete_native_window_is_copied_and_diagnostics_are_excluded(self):
        value, route = phase(); source = copy.deepcopy(value)
        actual = validate_phase_readiness(value, route)
        self.assertEqual(source['benchmarkControls']['terrainReadiness']['identity'], actual['identity'])
        self.assertEqual(289, len(actual['identity']['requiredChunks']))
        self.assertNotIn('diagnostics', actual)
        self.assertTrue(actual['identity']['readyAtReset'])
        value['benchmarkControls']['terrainReadiness']['identity']['requiredChunks'].clear()
        self.assertEqual(289, len(actual['identity']['requiredChunks']))

    def test_negative_anchor_chunks_and_native_mask_use_floor_and_exact_minecraft_formula(self):
        value, route = phase('underwater', {'x': -.5, 'z': -16.1, 'seaLevel': 63})
        actual = validate_phase_readiness(value, route)['identity']
        self.assertEqual(-1, actual['anchorChunkX']); self.assertEqual(-2, actual['anchorChunkZ'])
        self.assertEqual({'x': -9, 'z': -10}, actual['requiredChunks'][0])
        self.assertEqual({'x': 7, 'z': 6}, actual['requiredChunks'][-1])
        self.assertAlmostEqual(56.2, actual['anchorFoot']['y'])
        self.assertTrue(native_view_contains(8, 8, 12)); self.assertFalse(native_view_contains(10, 10, 12))
        value, route = phase('surface', {'x': 30_000_000., 'z': 0., 'seaLevel': 63})
        with self.assertRaises(ValueError): validate_phase_readiness(value, route)

    def test_missing_unknown_unready_inconsistent_anchor_mask_and_chunk_evidence_reject(self):
        mutations = (
            lambda r: r['identity'].pop('anchorFoot'),
            lambda r: r['identity'].update(policy='camera interpolated chunk'),
            lambda r: r['identity']['anchorFoot'].update(x=.6),
            lambda r: r['identity']['actualFootAtReady'].update(y=64.),
            lambda r: r['identity'].update(anchorChunkX=1),
            lambda r: r['identity'].update(nativeRenderDistanceChunks=11),
            lambda r: r['identity'].update(habitatRadiusBlocks=113),
            lambda r: r['identity'].update(validationMarginBlocks=7),
            lambda r: r['identity'].update(requiredChunkRadius=7),
            lambda r: r['identity'].update(requiredChunkCount=288),
            lambda r: r['identity']['requiredChunks'].reverse(),
            lambda r: r['identity']['requiredChunks'].pop(),
            lambda r: r['identity']['requiredChunks'].__setitem__(1, r['identity']['requiredChunks'][0].copy()),
            lambda r: r['identity']['requiredChunks'][0].update(x=True),
            lambda r: r['identity'].update(requiredChunkSetSha256='0' * 64),
            lambda r: r['identity'].update(nativeViewMaskVerified=False),
            lambda r: r['identity'].update(stableDistinctClientTicks=1),
            lambda r: r['identity'].update(stableDistinctClientTicks=2.0),
            lambda r: r['identity'].update(renderAndLightReady=False),
            lambda r: r['identity'].update(ready=False),
            lambda r: r['identity'].update(readyAtReset=False),
            lambda r: r['identity'].update(readyAtReset=1),
            lambda r: r['identity'].update(unreviewedShortcut=True),
            lambda r: r['queryAbi'].update(createFalseVerified=False),
            lambda r: r['queryAbi'].update(fullStatusVerified=False),
            lambda r: r['queryAbi'].update(chunkQuerySites=2),
            lambda r: r['queryAbi'].update(chunkQuerySites=True),
            lambda r: r['queryAbi'].update(forbiddenWorldQuerySites=1),
            lambda r: r['queryAbi'].pop('verified'),
        )
        for mutate in mutations:
            value, route = phase(); mutate(value['benchmarkControls']['terrainReadiness'])
            with self.subTest(mutation=mutate), self.assertRaises(ValueError): validate_phase_readiness(value, route)

    def test_wait_diagnostics_are_bounded_even_though_not_compared(self):
        changes = ({'polls': 1}, {'polls': 4097}, {'polls': True}, {'waitedClientTicks': 0},
                   {'waitedClientTicks': 401}, {'elapsedMs': float('nan')}, {'elapsedMs': -1},
                   {'elapsedMs': 360001}, {'missingChunksAtFirstPoll': 290},
                   {'missingChunksAtFirstPoll': 3, 'maxMissingChunks': 2}, {'maxMissingChunks': 290})
        for values in changes:
            value, route = phase(); value['benchmarkControls']['terrainReadiness']['diagnostics'].update(values)
            with self.subTest(values=values), self.assertRaises(ValueError): validate_phase_readiness(value, route)
        value, route = phase(); value['benchmarkControls']['terrainReadiness']['diagnostics'].update(
            polls=4096, waitedClientTicks=400, elapsedMs=360000, missingChunksAtFirstPoll=289, maxMissingChunks=289)
        self.assertTrue(validate_phase_readiness(value, route)['identity']['ready'])

    def test_native_distance_matches_every_sampled_production_observation(self):
        for distance in (160., 192.1, True, None):
            value, route = phase(); value['samples'][0]['simulationObservation']['renderDistance'] = distance
            with self.subTest(distance=distance), self.assertRaises(ValueError): validate_phase_readiness(value, route)
        for samples in ([], None, [{'simulationObservation': {}}]):
            value, route = phase(); value['samples'] = samples
            with self.assertRaises(ValueError): validate_phase_readiness(value, route)

    def test_controller_ready_evidence_covers_timing_allocation_and_probe_separately(self):
        fixture = fixtures.ControlledOceanTests()
        for mode in ('timing', 'allocation', 'detail-probe'):
            report = fixture.mode_report(mode)
            self.assertEqual(1 if mode == 'allocation' else 4, len(validate_report_readiness(report, mode)))
            report.pop('terrainReadinessPolicy')
            with self.subTest(mode=mode), self.assertRaises(ValueError): validate_report_readiness(report, mode)
        report = {'terrainReadinessPolicy': TERRAIN_READINESS_POLICY}
        with self.assertRaises(ValueError): validate_report_readiness(report, 'unknown')


if __name__ == '__main__':
    unittest.main()
