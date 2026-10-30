"""Bounds and mode separation for passive diagnostics; no game or world access."""
import copy
from pathlib import Path
import sys
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from early_ocean_detail_probe import DETAIL_PROBE_MODE, DETAIL_PROBE_STATUS, validate_detail_probe_report
import test_controlled_ocean_qa as fixtures


class DetailProbeGuardTests(unittest.TestCase):
    def test_four_phases_cover_640_rows_and_return_only_scalar_counts(self):
        report = fixtures.detail_probe_report(); original = copy.deepcopy(report)
        summary = validate_detail_probe_report(report)
        self.assertEqual(4, summary['phases']); self.assertEqual(640, summary['rows'])
        self.assertEqual(640, summary['cacheCells']); self.assertEqual(320, summary['actorsAfter'])
        self.assertFalse(summary['timingOrPerformanceAcceptance'])
        self.assertEqual(0, summary['additionalWorldQueries'])
        self.assertEqual(original, report)
        self.assertTrue(all(type(v) in (int, bool) for v in summary.values()))
        report['detailProbePasses'][2]['passiveDetailTrace']['rows'].clear()
        self.assertEqual(640, summary['rows'])

    def test_maximum_per_tick_actor_and_cache_bounds_remain_valid(self):
        report = fixtures.detail_probe_report(); row = report['detailProbePasses'][2]['passiveDetailTrace']['rows'][0]
        actor = row['after']['animals'][0]
        actors = [{**copy.deepcopy(actor), 'id': i} for i in range(96)]
        row['head']['animalsBefore'] = copy.deepcopy(actors); row['after']['animals'] = actors
        row['after']['visibleAnimals'] = [{'id': i, 'center': actor['position'].copy(), 'radius': .4,
                                          'jelly': False, 'firstQuad': i * 12, 'quadCount': 12} for i in range(96)]
        row['after']['waterCache'] = [{'x': i, 'y': 57, 'z': 0, 'stateRegistryId': 1} for i in range(512)]
        row['after']['reads'] = 512
        self.assertEqual(1150, validate_detail_probe_report(report)['cacheCells'])

    def test_unknown_view_and_cell_nulls_may_be_explicit_or_omitted(self):
        report = fixtures.detail_probe_report()
        for row in report['detailProbePasses'][0]['passiveDetailTrace']['rows']:
            row['after']['detailView'].update(camera=None, forward=None, right=None, up=None)
        report['detailProbePasses'][2]['passiveDetailTrace']['rows'][0]['after']['waterCache'][0]['stateRegistryId'] = None
        self.assertEqual(640, validate_detail_probe_report(report)['rows'])

    def test_existing_colliding_actor_ids_are_preserved_as_separate_ordered_records(self):
        report = fixtures.detail_probe_report(); row = report['detailProbePasses'][2]['passiveDetailTrace']['rows'][0]
        other = copy.deepcopy(row['after']['animals'][0]); other['position']['x'] += 1
        row['head']['animalsBefore'].append(copy.deepcopy(other)); row['after']['animals'].append(other)
        visible = copy.deepcopy(row['after']['visibleAnimals'][0]); visible['center'] = other['position'].copy(); visible['firstQuad'] = 12
        row['after']['visibleAnimals'].append(visible)
        summary = validate_detail_probe_report(report)
        self.assertEqual(321, summary['actorsBefore']); self.assertEqual(321, summary['actorsAfter'])
        self.assertEqual(321, summary['visibleActors'])

    def test_phase_row_actor_cache_and_unknown_field_overruns_are_rejected(self):
        mutations = (
            lambda r: r['detailProbePasses'].pop(),
            lambda r: r['detailProbePasses'].append(copy.deepcopy(r['detailProbePasses'][0])),
            lambda r: r['detailProbePasses'][0]['passiveDetailTrace']['rows'].pop(),
            lambda r: r['detailProbePasses'][0]['passiveDetailTrace']['rows'].append(copy.deepcopy(r['detailProbePasses'][0]['passiveDetailTrace']['rows'][0])),
            lambda r: r['detailProbePasses'][0]['passiveDetailTrace']['rows'][0].update(simulationTick=2),
            lambda r: r['detailProbePasses'][0]['passiveDetailTrace']['rows'][140].update(stage='warmup'),
            lambda r: r['detailProbePasses'][2]['passiveDetailTrace']['rows'][0]['after'].update(waterCache=[{'x': i, 'y': 57, 'z': 0} for i in range(513)]),
            lambda r: r['detailProbePasses'][2]['passiveDetailTrace']['rows'][0]['after'].update(animals=[r['detailProbePasses'][2]['passiveDetailTrace']['rows'][0]['after']['animals'][0]] * 97),
            lambda r: r['detailProbePasses'][2]['passiveDetailTrace']['rows'][0]['head'].update(animalsBefore=[r['detailProbePasses'][2]['passiveDetailTrace']['rows'][0]['head']['animalsBefore'][0]] * 97),
            lambda r: r['detailProbePasses'][2]['passiveDetailTrace']['rows'][0]['after'].update(visibleAnimals=[r['detailProbePasses'][2]['passiveDetailTrace']['rows'][0]['after']['visibleAnimals'][0]] * 97),
            lambda r: r['detailProbePasses'][0]['passiveDetailTrace']['bounds'].update(ticksPerPhase=161),
            lambda r: r['detailProbePasses'][0]['passiveDetailTrace'].update(additionalWorldQueries=1),
            lambda r: r['detailProbePasses'][0]['passiveDetailTrace']['rows'][0]['head'].update(fovFloatBits=0),
            lambda r: r['detailProbePasses'][2]['passiveDetailTrace']['rows'][0]['after']['detailView'].pop('camera'),
            lambda r: r['detailProbePasses'][2]['passiveDetailTrace']['rows'][0]['after']['waterCache'].reverse(),
            lambda r: r['detailProbePasses'][2]['passiveDetailTrace']['rows'][0]['after']['waterCache'][1].update(stateRegistryId=True),
        )
        for mutate in mutations:
            report = fixtures.detail_probe_report(); mutate(report)
            with self.subTest(mutation=mutate), self.assertRaises(ValueError):
                validate_detail_probe_report(report)

    def test_probe_must_not_contain_or_claim_timing_even_nested_in_metadata(self):
        for key in ('nativeWorldTiming', 'simulationCpu', 'performanceValid', 'allWorldFrameOverheadWork'):
            report = fixtures.detail_probe_report(); report['extraMetadata'] = {'nested': {key: {}}}
            with self.subTest(key=key), self.assertRaisesRegex(ValueError, 'performance measurements'):
                validate_detail_probe_report(report)
        for mutate in (
            lambda r: r.update(status='timing_only_windows_valid_comparative_review_required'),
            lambda r: r.update(sourceSceneWarmupMode='constructor-seeded-in-place-real-ticks-eye-camera-v2'),
            lambda r: r.update(detailProbeMode='passive-ocean-detail-probe-140warm20route-v1'),
            lambda r: r.pop('terrainReadinessPolicy'),
            lambda r: r['detailProbePasses'][0]['benchmarkControls'].pop('terrainReadiness'),
            lambda r: r.update(timingPasses=[{}]),
            lambda r: r['detailProbePasses'][0]['benchmarkControls']['camera'].update(simulationTicks=780),
            lambda r: r['detailProbePasses'][0]['benchmarkControls']['identity'].update(routeTicks=640),
            lambda r: r['detailProbePasses'][0]['passiveDetailTrace'].update(timingOrPerformanceAcceptance=True),
        ):
            report = fixtures.detail_probe_report(); mutate(report)
            with self.subTest(mutation=mutate), self.assertRaises(ValueError): validate_detail_probe_report(report)
        with self.assertRaises(ValueError):
            validate_detail_probe_report({'status': DETAIL_PROBE_STATUS, 'detailProbeMode': DETAIL_PROBE_MODE})


if __name__ == '__main__':
    unittest.main()
