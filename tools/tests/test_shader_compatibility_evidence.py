"""Pure actual-shader report contracts. No Java, client, process or user configuration access."""
import copy
from pathlib import Path
import sys
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from shader_compatibility_evidence import (CAPTURE_STATUS, CHECKPOINTS, CLOCK_POLICY, POLICY,
    SUBMISSION_KEYS, SUBMISSION_POLICY,
    validate_shader_compatibility_report)


PRODUCTION = 'a' * 64
QA_SOURCE = 'b' * 64
QA_CLASS = 'c' * 64
PACK = 'photon_v1.4.zip'
SODIUM = '0.9.2+mc26.3'


def fixtures(pack=PACK, blocked=False):
    checkpoints = []
    counters = {key: 0 for key in SUBMISSION_KEYS}
    phase_start = dict(counters)
    for index, name in enumerate(CHECKPOINTS):
        natural = index < 4
        if index % 2:
            counters['irisEntityCalls'] += 2
            counters['irisEntityVertices'] += 36
            counters['irisParticleCalls'] += 1
            counters['irisParticleVertices'] += 12
        else:
            phase_start = dict(counters)
        delta = {key: counters[key] - phase_start[key] for key in SUBMISSION_KEYS}
        checkpoints.append({'name': name, 'sequence': index, 'phase': 'natural' if natural else 'constructed',
            'populationPolicy': 'production_default_unforced' if natural else 'constructed_accelerated_and_preview_diagnostic',
            'recordedUtc': '2026-10-29T01:00:%02dZ' % index,
            'iris': {'irisPresent': True, 'shaderPackInUse': True, 'packName': pack,
                     'fallback': False, 'storedErrorPresent': False},
            'shaderClock': {'policy': CLOCK_POLICY, 'frameTimeCounter': 100 + index, 'lastFrameTime': .016},
            'submission': {'policy': SUBMISSION_POLICY, 'counters': dict(counters), 'phaseDelta': delta,
                           'nestedReturnsIgnored': 0, 'balanced': True, 'gpuCompletionClaimed': False},
            'ownership': {'saved': {'atmosphereOwner': 'AUTO', 'layeredClouds': natural,
                'depthWaterTint': natural, 'depthWaterStrength': .35, 'activity': 1 if natural else 0,
                'settingsMatchProductionDefaults': natural},
                'effective': {'externalAtmosphere': True, 'cloudControlReplacingVanilla': False,
                              'depthTintEnabled': False, 'nativeCloudSetting': 'FANCY'},
                'fogEvidence': 'source_predicate_only_no_fog_buffer_comparison'}})
    ledger = {'schemaVersion': 1, 'policy': POLICY, 'status': CAPTURE_STATUS,
              'productionJarSha256': PRODUCTION, 'requestedShaderPack': pack,
              'qaSourceSha256': QA_SOURCE, 'qaClassSha256': QA_CLASS, 'clockPolicy': CLOCK_POLICY,
              'upstreamNightPrerequisiteBlocked': blocked, 'checkpoints': checkpoints,
              'naturalBeforeConstructed': True, 'worldClosedNormally': True,
              'timingOrPerformanceAcceptance': False}
    main = {'status': 'shader_captures_completed_requires_visual_review', 'actualBackend': 'OpenGL',
            'worldClosedNormally': True, 'shaderCompatibility': ledger,
            'companionVersions': {'sodium': SODIUM, 'iris': '1.11.7+mc26.3', 'distanthorizons': 'absent', 'voxy': 'absent'}}
    natural = {'status': 'footage_only_coverage_pass_visual_review_required', 'timingPasses': [],
               'timingStatus': 'not_collected_footage_only; 60fps native presentation', 'route': {'length': 512},
               'coveragePasses': [{'view': view, 'routeDistanceBlocks': 512, 'samples': [{}]}
                                  for view in ('surface', 'underwater')],
               'runtimeIdentity': {'evidenceJarSha256': PRODUCTION,
                   'qaHarness': {'sourceSha256': QA_SOURCE, 'classSha256': QA_CLASS}}}
    pool = {'status': 'passed', 'lake': '32 x 32 source-water lake, constructed diagnostic',
            'testScope': 'constructed_pool_accelerated_and_preview_diagnostic_after_natural_ocean',
            'temporalPixelAssertion': 'diagnostic_only_live_shader_history_requires_visual_review',
            'captures': [{'quads': 128, 'visibilityControl': 'diagnostic_only_live_shader_history_requires_visual_review'}]}
    return main, natural, pool


def validate(reports, **overrides):
    return validate_shader_compatibility_report(*reports, **{'production_sha256': PRODUCTION,
        'shader_pack': PACK, 'sodium_version': SODIUM, 'qa_source_sha256': QA_SOURCE,
        'qa_class_sha256': QA_CLASS, 'upstream_night_blocked': False, **overrides})


def emission_route(reports, route, *, constructed=True):
    """Replace the primitive ledger consistently; all other phase evidence stays untouched."""
    counters = {key: 0 for key in SUBMISSION_KEYS}
    start = dict(counters)
    for index, checkpoint in enumerate(reports[0]['shaderCompatibility']['checkpoints']):
        if index % 2:
            if route is not None and (index < 4 or constructed):
                counters[route + 'Calls'] += 1; counters[route + 'Vertices'] += 3
        else:
            start = dict(counters)
        checkpoint['submission']['counters'] = dict(counters)
        checkpoint['submission']['phaseDelta'] = {key: counters[key] - start[key] for key in SUBMISSION_KEYS}
    return reports


class ShaderEvidenceTests(unittest.TestCase):
    def test_complete_separate_phases_are_runtime_evidence_without_acceptance_or_mutation(self):
        reports = fixtures(); before = copy.deepcopy(reports)
        result = validate(reports)
        self.assertEqual(before, reports)
        self.assertEqual('runtime_clean_requires_visual_review', result['status'])
        self.assertIs(False, result['compatibilityAcceptance'])
        self.assertIs(False, result['performanceAcceptance'])

    def test_arc_upstream_night_prerequisite_stays_blocked_after_clean_runtime(self):
        pack = 'Arc_v0.15.2.zip'
        result = validate(fixtures(pack, True), shader_pack=pack, upstream_night_blocked=True)
        self.assertEqual('upstream_night_prerequisite_blocked', result['status'])
        self.assertIs(False, result['compatibilityAcceptance'])
        with self.assertRaises(ValueError): validate(fixtures(pack, True), shader_pack=pack)

    def test_bad_coverage_is_retained_as_a_separate_result_without_a_compatibility_pass(self):
        reports = fixtures(); reports[1]['status'] = 'footage_only_coverage_below_target'
        result = validate(reports)
        self.assertEqual('footage_only_coverage_below_target', result['naturalCoverageStatus'])
        self.assertIs(False, result['compatibilityAcceptance'])

    def test_every_shader_boundary_requires_exact_active_pack_and_typed_no_error_state(self):
        for index in range(6):
            for key, value in [('packName', 'another.zip'), ('fallback', True), ('storedErrorPresent', True),
                               ('irisPresent', False), ('shaderPackInUse', False), ('fallback', 'false'),
                               ('storedErrorPresent', 0)]:
                with self.subTest(index=index, key=key, value=value):
                    reports = fixtures(); reports[0]['shaderCompatibility']['checkpoints'][index]['iris'][key] = value
                    with self.assertRaises(ValueError): validate(reports)

    def test_boundary_order_complete_natural_population_and_strict_keys_are_required(self):
        mutations = [lambda d: d['checkpoints'].pop(), lambda d: d['checkpoints'].reverse(),
            lambda d: d['checkpoints'][0].update(sequence=True),
            lambda d: d['checkpoints'][0].update(populationPolicy='forced_preview'),
            lambda d: d['checkpoints'][0].update(recordedUtc='local time'),
            lambda d: d['checkpoints'][1].update(recordedUtc='2026-10-28T01:00:00Z'),
            lambda d: d['checkpoints'][0].update(debugWorldPath='private'),
            lambda d: d.update(naturalBeforeConstructed=False), lambda d: d.update(worldClosedNormally=False),
            lambda d: d.update(timingOrPerformanceAcceptance=True), lambda d: d.update(schemaVersion=True),
            lambda d: d.update(productionJarSha256='d' * 64), lambda d: d.update(qaClassSha256='d' * 64),
            lambda d: d.update(clockPolicy='fixed20')]
        for index, mutate in enumerate(mutations):
            with self.subTest(mutation=index):
                reports = fixtures(); mutate(reports[0]['shaderCompatibility'])
                with self.assertRaises(ValueError): validate(reports)

    def test_clock_must_progress_without_wrap_reset_or_nonfinite_counter(self):
        for end in (99, 100, -1, float('nan'), float('inf'), True):
            with self.subTest(end=end):
                reports = fixtures(); reports[0]['shaderCompatibility']['checkpoints'][1]['shaderClock']['frameTimeCounter'] = end
                with self.assertRaises(ValueError): validate(reports)
        reports = fixtures(); reports[0]['shaderCompatibility']['checkpoints'][2]['shaderClock']['lastFrameTime'] = -1
        with self.assertRaises(ValueError): validate(reports)

    def test_saved_defaults_and_effective_shader_ownership_are_distinct_and_stable(self):
        mutations = [lambda o: o['saved'].update(settingsMatchProductionDefaults=False),
            lambda o: o['saved'].update(atmosphereOwner='OVERHEAD'),
            lambda o: o['saved'].update(depthWaterStrength=2),
            lambda o: o['effective'].update(externalAtmosphere=False),
            lambda o: o['effective'].update(depthTintEnabled=True),
            lambda o: o['effective'].update(cloudControlReplacingVanilla=True),
            lambda o: o['effective'].update(nativeCloudSetting='OFF'),
            lambda o: o.update(fogEvidence='framebuffer_equal')]
        for index, mutate in enumerate(mutations):
            with self.subTest(mutation=index):
                reports = fixtures(); mutate(reports[0]['shaderCompatibility']['checkpoints'][0]['ownership'])
                with self.assertRaises(ValueError): validate(reports)
        reports = fixtures(); reports[0]['shaderCompatibility']['checkpoints'][1]['ownership']['saved']['layeredClouds'] = False
        with self.assertRaises(ValueError): validate(reports)

    def test_lifecycle_identity_and_both_complete_natural_routes_are_required(self):
        mutations = [lambda r: r[0].update(worldClosedNormally=False), lambda r: r[0].update(actualBackend='Vulkan'),
            lambda r: r[0]['companionVersions'].update(voxy='installed'),
            lambda r: r[0]['companionVersions'].update(iris='other'),
            lambda r: r[1].update(timingPasses=[{'timing': True}]),
            lambda r: r[1]['runtimeIdentity'].update(evidenceJarSha256='e' * 64),
            lambda r: r[1]['runtimeIdentity']['qaHarness'].update(sourceSha256='e' * 64),
            lambda r: r[1]['route'].update(length=16), lambda r: r[1]['coveragePasses'].pop(),
            lambda r: r[1]['coveragePasses'][0].update(routeDistanceBlocks=511),
            lambda r: r[2].update(status='failed'), lambda r: r[2].update(lake='natural ocean'),
            lambda r: r[2].update(testScope='natural_unforced'),
            lambda r: r[2].update(temporalPixelAssertion='stable_pixels_passed'),
            lambda r: r[2]['captures'][0].update(visibilityControl='stable_pixels_passed')]
        for index, mutate in enumerate(mutations):
            with self.subTest(mutation=index):
                reports = fixtures(); mutate(reports)
                with self.assertRaises(ValueError): validate(reports)

    def test_actual_main_iris_entity_or_particle_returns_are_required_for_both_natural_phases(self):
        for route in ('irisEntity', 'irisParticle'):
            with self.subTest(route=route):
                result = validate(emission_route(fixtures(), route, constructed=False))
                self.assertEqual('runtime_clean_requires_visual_review', result['status'])
                self.assertIs(False, result['compatibilityAcceptance'])
        for route in (None, 'shadowIrisEntity', 'shadowIrisParticle', 'native', 'lod'):
            with self.subTest(route=route):
                with self.assertRaises(ValueError): validate(emission_route(fixtures(), route))
        reports = emission_route(fixtures(), 'irisEntity')
        # A completed empty call alone is not positive triangle evidence.
        for checkpoint in reports[0]['shaderCompatibility']['checkpoints']:
            checkpoint['submission']['counters']['irisEntityVertices'] = 0
            checkpoint['submission']['phaseDelta']['irisEntityVertices'] = 0
        with self.assertRaises(ValueError): validate(reports)

    def test_submission_phase_deltas_counter_monotonicity_and_exact_schema_are_mandatory(self):
        mutations = [lambda d: d.pop('submission'),
            lambda d: d['submission'].update(policy='method_head_started_not_completed'),
            lambda d: d['submission'].update(balanced=False),
            lambda d: d['submission'].update(gpuCompletionClaimed=True),
            lambda d: d['submission'].update(gpuCompletionClaimed='false'),
            lambda d: d['submission'].update(nestedReturnsIgnored=-1),
            lambda d: d['submission'].update(nestedReturnsIgnored=1_000_001),
            lambda d: d['submission']['phaseDelta'].update(irisEntityCalls=3),
            lambda d: d['submission']['counters'].update(unverifiedPassCalls=1)]
        for index, mutate in enumerate(mutations):
            with self.subTest(mutation=index):
                reports = fixtures(); mutate(reports[0]['shaderCompatibility']['checkpoints'][1])
                with self.assertRaises(ValueError): validate(reports)
        reports = fixtures()
        reports[0]['shaderCompatibility']['checkpoints'][2]['submission']['counters'] = {key: 0 for key in SUBMISSION_KEYS}
        with self.assertRaises(ValueError): validate(reports)
        reports = fixtures(); reports[0]['shaderCompatibility']['checkpoints'][0]['submission']['phaseDelta']['irisEntityCalls'] = 1
        with self.assertRaises(ValueError): validate(reports)
        reports = fixtures(); reports[0]['shaderCompatibility']['policy'] = 'actual-overhead-iris-natural-then-constructed-v1'
        with self.assertRaises(ValueError): validate(reports)

    def test_submission_numbers_bounds_and_complete_triangle_counts_are_strict(self):
        for key, value in (('irisEntityCalls', -1), ('irisEntityCalls', True), ('irisEntityCalls', 1.0),
                           ('irisEntityCalls', 1_000_001), ('irisEntityVertices', -3),
                           ('irisEntityVertices', 4), ('irisEntityVertices', 1_000_000_000_002),
                           ('irisParticleVertices', float('nan'))):
            for field in ('counters', 'phaseDelta'):
                with self.subTest(key=key, value=value, field=field):
                    reports = fixtures(); reports[0]['shaderCompatibility']['checkpoints'][1]['submission'][field][key] = value
                    with self.assertRaises(ValueError): validate(reports)
        reports = fixtures(); row = reports[0]['shaderCompatibility']['checkpoints'][1]['submission']
        row['counters']['irisEntityCalls'] = 600_000; row['counters']['irisParticleCalls'] = 600_000
        with self.assertRaises(ValueError): validate(reports)


if __name__ == '__main__':
    unittest.main()
