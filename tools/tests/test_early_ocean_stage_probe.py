"""Coarse-ledger/source-equivalence guards; synthetic data never starts Java or proves performance."""
import copy
import hashlib
import json
from pathlib import Path
import sys
import tempfile
import unittest
from unittest.mock import patch
import zipfile

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import early_ocean_stage_probe as probe
from early_logical_prefix import COUNTERS, POLICY as LOGICAL_POLICY
from early_scene_reset import LEGACY_FINALS, V3, V4
import test_controlled_ocean_qa as controller_fixtures
from test_early_scene_reset import class_bytes


def reports(cpu=True, allocation=True):
    """An independent fixed arithmetic example: no observed timings are invented as real evidence."""
    harness = {'verifiedComplete': True, 'policy': probe.POLICY, 'targetAbi': copy.deepcopy(probe.TARGET_ABI),
               'classFiles': {n: 'c' * 64 for n in probe.CLASSES}, 'sourceFiles': {n: 'd' * 64 for n in probe.SOURCES}}
    route = {'x': .5, 'z': .5, 'dx': 1., 'dz': 0., 'seaLevel': 63, 'length': 512}
    control = {'identity': {'mode': V3, 'sceneSeed': 5725875518300316004, 'warmupTicks': 140, 'routeTicks': 640},
               'camera': {'simulationTicks': 780}, 'cameraAbi': {'overheadClientClassSha256': 'a' * 64},
               'terrainReadiness': controller_fixtures.terrain_readiness_fixture(route, 'underwater')}
    for name, tick in (('reset', 0), ('start', 140), ('end', 780)):
        control[name] = {'ageTicks': tick, 'environmentTicks': tick, 'sceneTimeSeconds': tick * .05,
                         'counts': {'oceanAnimals': 20}, 'recordedUtc': '2026-10-30T00:00:00Z',
                         'recordedMonotonicNanos': 1000 + tick}
    counters = {k: {'available': True, **{n: 0 for n in COUNTERS}} for k in
                ('beforeReset', 'afterWarmup', 'routeEnd', 'warmupDelta', 'routeDelta')}
    logical = {'policy': LOGICAL_POLICY, 'completePrefixSemantics': True, 'checks': 640, 'comparedFaces': 640,
               'rawComparisons': 0, 'sharedImmutableColumnComparisons': 640, 'scalarComparisons': 0,
               'failedChecks': 0, 'additionalWorldQueries': 0, 'scope': 'synthetic exact prefix observations',
               'compactAbi': {'available': True, 'listType': 'dev.overhead.render.AmbientFaceList',
                 'columnType': 'dev.overhead.render.PlanktonColumn', 'completeScalarCursorAndCounters': True,
                 'initialization': 'before-reset-warmup-and-measurement'}, 'compatibilityCounters': counters}
    phase = {'clientTicks': 640, 'routeDistanceBlocks': 512., 'sampleIntervalTicks': 4, 'view': 'underwater',
             'projectedSampling': False, 'benchmarkControls': control, 'logicalPrefixObservation': logical,
             'samples': [{'tick': t, 'simulationTick': 140 + t, 'distance': t * .8, 'activeAnimals': 20,
                'blockReads': 512, 'diagnostics': {'planktonQuads': 855}, 'rawRenderCamera': {'x': t - .1},
                'simulationObservation': {'renderDistance': 192.}} for t in range(4, 641, 4)]}
    before = {'status': 'allocation_and_cpu_diagnostic_completed_no_performance_acceptance', 'allocationOnly': True,
              'timingOnly': False, 'footageOnly': False, 'sourceSceneWarmupMode': V3,
              'logicalPrefixObservationPolicy': LOGICAL_POLICY, 'settings': {'density': 1.}, 'expandedSettings': {},
              'route': route, 'routeSha256': '1' * 64, 'simulationCameraPolicy': 'fixed-example-policy',
              'terrainReadinessPolicy': control['terrainReadiness']['identity']['policy'], 'allocationRoute': phase,
              'runtimeIdentity': {'versions': {'overhead': 'P22', 'overhead-qa': 'old', 'java': '25'},
                'modOrigins': {'overhead': {'archiveSha256': [probe.PRODUCTION]}, 'java': {'kind': 'builtin'},
                               'overhead-qa': {'archiveSha256': ['a' * 64]}},
                'qaHarness': {'sourceSha256': 'b' * 64, 'classSha256': 'a' * 64}}}
    after = copy.deepcopy(before); after.update(sourceSceneWarmupMode=V4, sceneResetMode=V4)
    after['runtimeIdentity']['qaHarness'].update(classFiles=harness['classFiles'],
        sourceFiles={'java/' + k: v for k, v in harness['sourceFiles'].items()})
    after['runtimeIdentity']['versions']['overhead-qa'] = 'new'
    for label in ('identity', 'reset', 'start', 'end'):
        point = after['allocationRoute']['benchmarkControls'][label]
        point.update(sceneResetMode=V4, sceneResetVariant=probe.LEGACY)
        if label == 'identity': point['mode'] = V4
        else:
            point['satelliteCounts'] = copy.deepcopy(probe.LEGACY_COUNTS)
            point['recordedUtc'] = '2026-10-30T01:00:00Z'; point['recordedMonotonicNanos'] += 1000
    for row in after['allocationRoute']['samples']: row['benchmarkSatelliteCounts'] = copy.deepcopy(probe.LEGACY_COUNTS)
    caps = {'wall': {'available': True, 'counter': 'System.nanoTime elapsed'},
            'threadCpu': {'available': cpu, 'counter': 'ThreadMXBean.getCurrentThreadCpuTime',
                          'reason': '' if cpu else 'unsupported', 'enabledByProbe': False},
            'allocatedBytes': {'available': allocation, 'counter': 'ThreadMXBean.getThreadAllocatedBytes(owner)',
                               'reason': '' if allocation else 'unsupported', 'enabledByProbe': False}}
    wall = dict(zip(probe.STAGES, (200, 150, 10, 90, 60, 30, 10)))
    actual_cpu = dict(zip(probe.STAGES, (100, 75, 5, 45, 30, 15, 5)))
    actual_bytes = dict(zip(probe.STAGES, (1024, 768, 32, 512, 256, 128, 64)))
    rows = []
    for tick in range(1, 641):
        cloud = tick % 2 == 1; stages = {}
        for name in probe.STAGES:
            stages[name] = {'calls': int(cloud) if name == 'CLOUD_PUBLICATION' else 1}
            for metric, values, available in zip(probe.METRICS, (wall, actual_cpu, actual_bytes), (True, cpu, allocation)):
                counts = dict(values); counts['CLOUD_PUBLICATION'] = values['CLOUD_PUBLICATION'] if cloud else 0
                stages[name][metric] = counts[name] if available else None
                stages[name]['exclusive' + metric[0].upper() + metric[1:]] = (counts[name] -
                    sum(counts[child] for child in probe.CHILDREN.get(name, ()))) if available else None
        rows.append({'tick': tick, 'stages': stages, 'cloudPublished': cloud,
                     'columnCalls': 3, 'habitatHashTimeGroups': 1, 'duplicateHashTimeColumns': 2})
    after['oceanStageProbe'] = {'schemaVersion': 1, 'policy': probe.POLICY, 'productionJarSha256': probe.PRODUCTION,
        'targetAbi': copy.deepcopy(probe.TARGET_ABI), 'capabilities': caps, 'rows': rows, 'realClientTicks': 640,
        'balancedNestedSpans': True, 'additionalWorldQueries': 0, 'perFaceTimers': 0, 'perColumnTimers': 0,
        'performanceAcceptance': False, 'gpuCompletionClaimed': False, 'allocationInHotCollectorCode': 'bounded primitive arrays',
        'clockScope': 'wall separate from actual CPU', 'observerScope': 'all observer costs retained',
        'loopScope': 'whole loop including validation, not pure trig',
        'metricCompleteness': {m: {'counterAvailable': available, 'missingInclusiveValues': 0 if available else 4480,
            'missingExclusiveValues': 0 if available else 4480, 'complete': available}
            for m, available in zip(probe.METRICS, (True, cpu, allocation))}}
    after['simulationStages'] = {'stagesInclusive': {'OverheadClient.tick': {'calls': 640},
        'BioluminescentSwarm.tick core': {'calls': 640}, 'CloudLayers.publish': {'calls': 320}}}
    return before, after, harness


class OceanStageProbeTests(unittest.TestCase):
    def validate(self, report, harness):
        probe.validate_report(report, requested=True, mode='allocation', production=probe.PRODUCTION, harness=harness)

    def test_complete_nested_actual_cpu_ledger_and160_sources_are_distinct_from_performance_pass(self):
        before, after, harness = reports(); self.validate(after, harness)
        self.assertEqual(probe.source_audit(before, after)['matchedSamples'], 160)
        self.assertFalse(probe.source_audit(before, after)['performanceAcceptance'])
        self.assertEqual(after['oceanStageProbe']['rows'][0]['stages']['CLIENT_ENVELOPE']['threadCpuNanos'], 100)
        self.assertEqual(after['oceanStageProbe']['rows'][0]['stages']['CLIENT_ENVELOPE']['wallNanos'], 200)

    def test_unsupported_counters_remain_null_and_incomplete(self):
        _, after, harness = reports(False, False); self.validate(after, harness)
        broken = copy.deepcopy(after); broken['oceanStageProbe']['rows'][0]['stages']['OCEAN_CORE']['threadCpuNanos'] = 0
        with self.assertRaisesRegex(ValueError, 'fabricated'): self.validate(broken, harness)

    def test_negative_or_missing_counter_is_explicitly_incomplete_not_clamped(self):
        _, after, harness = reports(); value = after['oceanStageProbe']
        value['rows'][0]['stages']['CLIENT_ENVELOPE'].update(threadCpuNanos=None, exclusiveThreadCpuNanos=None)
        value['metricCompleteness']['threadCpuNanos'].update(missingInclusiveValues=1, missingExclusiveValues=1, complete=False)
        self.validate(after, harness)
        value['metricCompleteness']['threadCpuNanos']['complete'] = True
        with self.assertRaisesRegex(ValueError, 'completeness'): self.validate(after, harness)

    def test_missing_tick_stage_cloud_marker_or_exclusive_arithmetic_is_rejected(self):
        for mutate in ('tick', 'missing_stage', 'cloud', 'exclusive', 'per_face', 'column', 'target'):
            with self.subTest(mutate=mutate):
                _, after, harness = reports(); value = after['oceanStageProbe']; row = value['rows'][0]
                if mutate == 'tick': row['tick'] = 2
                elif mutate == 'missing_stage': row['stages']['OCEAN_CORE']['calls'] = 0
                elif mutate == 'cloud': row['cloudPublished'] = False
                elif mutate == 'exclusive': row['stages']['OCEAN_CORE']['exclusiveAllocatedBytes'] += 1
                elif mutate == 'per_face': value['perFaceTimers'] = 1
                elif mutate == 'column': row['duplicateHashTimeColumns'] += 1
                else: value['targetAbi']['planktonLoopOrdinal'] = 0
                with self.assertRaises(ValueError): self.validate(after, harness)

    def test_zero_expansion_and_executed_class_identity_are_required(self):
        for change in ('expansion', 'class', 'source', 'cloud_count'):
            with self.subTest(change=change):
                _, after, harness = reports()
                if change == 'expansion':
                    for key in ('routeEnd', 'routeDelta'):
                        after['allocationRoute']['logicalPrefixObservation']['compatibilityCounters'][key]['cacheArrays'] = 1
                elif change == 'cloud_count': after['simulationStages']['stagesInclusive']['CloudLayers.publish']['calls'] -= 1
                else:
                    key = 'classFiles' if change == 'class' else 'sourceFiles'
                    after['runtimeIdentity']['qaHarness'][key] = dict(after['runtimeIdentity']['qaHarness'][key])
                    first = next(iter(after['runtimeIdentity']['qaHarness'][key]))
                    after['runtimeIdentity']['qaHarness'][key][first] = 'f' * 64
                with self.assertRaises(ValueError): self.validate(after, harness)

    def test_before_after_never_ignores_counts_reads_diagnostics_settings_or_dependency_origins(self):
        for change in ('count', 'read', 'diagnostic', 'settings', 'origins', 'unknown_row_key', 'missing_row', 'shape'):
            with self.subTest(change=change):
                before, after, _ = reports(); row = after['allocationRoute']['samples'][0]
                if change == 'count': row['activeAnimals'] += 1
                elif change == 'read': row['blockReads'] -= 1
                elif change == 'diagnostic': row['diagnostics']['planktonQuads'] -= 1
                elif change == 'settings': after['settings']['density'] = 2.
                elif change == 'origins': after['runtimeIdentity']['modOrigins']['java']['kind'] = 'changed'
                elif change == 'unknown_row_key': row['unexpected'] = 1
                elif change == 'missing_row': after['allocationRoute']['samples'].pop()
                else: after['allocationRoute']['benchmarkControls']['end']['sceneResetVariant'] = 'satellite-pair-salted-rng-v1'
                with self.assertRaises(ValueError): probe.source_audit(before, after)

    def test_raw_render_interpolation_and_known_unavailable_reset_metadata_are_explicit(self):
        before, after, _ = reports(); after['allocationRoute']['samples'][0]['rawRenderCamera'] = {'x': -99.}
        audit = probe.source_audit(before, after)
        self.assertFalse(audit['rawRenderCameraCompared']); self.assertEqual(audit['resetMigration']['selectedShape'], probe.LEGACY)
        after['allocationRoute']['samples'][0]['benchmarkSatelliteCounts'] = {'available': True, 'lights': 0}
        with self.assertRaisesRegex(ValueError, 'unavailable'): probe.source_audit(before, after)

    def test_default_old_report_is_not_reclassified_and_probe_requires_its_explicit_flag(self):
        before, after, _ = reports()
        probe.validate_report(before, requested=False, mode='allocation', production=probe.PRODUCTION)
        self.assertNotIn('oceanStageProbe', before); self.assertEqual(before['sourceSceneWarmupMode'], V3)
        with self.assertRaises(ValueError): probe.validate_report(after, requested=False, mode='allocation', production=probe.PRODUCTION)

    def test_selection_rejects_timing_wrong_artifact_missing_reset_and_inherited_reference_options(self):
        options = dict(mode='allocation', logical=True, reset=True, cloud=False, surface=False,
                       production=probe.PRODUCTION, reference=Path('prior.json'), reference_sha='a' * 64)
        probe.selection(True, **options)
        for key, value in (('mode', 'timing'), ('logical', False), ('reset', False), ('cloud', True),
                           ('surface', True), ('production', '0' * 64), ('reference', None), ('reference_sha', 'bad')):
            with self.subTest(key=key), self.assertRaises(ValueError): probe.selection(True, **{**options, key: value})
        with self.assertRaises(ValueError): probe.selection(False, **options)
        probe.selection(False, **{**options, 'reference': None, 'reference_sha': None})

    def test_missing_probe_selection_fails_before_profile_creation_and_never_starts_java(self):
        import run_controlled_ocean_qa as controller
        with tempfile.TemporaryDirectory() as directory:
            workspace, _, args, _, _, _ = controller_fixtures.ControlledOceanTests().fixture(directory)
            args.ocean_stage_probe = True
            with patch('subprocess.Popen') as native, self.assertRaises(ValueError): controller.prepare(args, workspace)
            native.assert_not_called(); self.assertFalse((workspace / 'build/controlled-ocean').exists())


def synthetic_harness(directory):
    """Classfile inventories only; neither these bytes nor the selected fake archive can run."""
    reference = Path(directory) / 'reference'; source = reference / 'src/gametest/java'
    classes = reference / 'build/classes/java/gametest'
    targets = {name: class_bytes(name[:-6]) for name in probe.TARGET_CLASSES}
    jar = Path(directory) / 'fake-not-executable.jar'
    with zipfile.ZipFile(jar, 'w') as archive:
        for name, raw in targets.items(): archive.writestr(name, raw)
        archive.writestr('dev/overhead/scene/SceneManager.class', class_bytes('dev/overhead/scene/SceneManager',
            [(n, d, 0x12, None) for n, d in LEGACY_FINALS.items()]))
    sha = hashlib.sha256(jar.read_bytes()).hexdigest(); pins = {n: hashlib.sha256(v).hexdigest() for n, v in targets.items()}
    for name in probe.SOURCES:
        path = source / name; path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(' '.join((probe.POLICY, probe.PROPERTY, sha, *('"' + n + '"' for n in probe.FAMILIES))), 'utf-8')
    for name in probe.CLASSES:
        fields, methods, constants = [], [], []
        if name == probe.FAMILY + '.class':
            fields = [(n, 'Ljava/lang/String;', 0x18, v) for n, v in
                      (('PROPERTY', probe.PROPERTY), ('POLICY', probe.POLICY), ('PRODUCTION', sha))]
            methods = [('prepare', '()V'), ('start', '()V'), ('stop', '()V'), ('recording', '()Z'),
                       ('enter', '(L' + probe.FAMILY + '$Stage;)V'), ('exit', '(L' + probe.FAMILY + '$Stage;)V'),
                       ('column', '(JD)V'), ('report', '()Ljava/util/Map;')]
        elif name == probe.FAMILY + 'Abi.class': methods = [('verify', '()Ljava/util/Map;')]; constants = [*pins, *pins.values()]
        elif name == probe.FAMILY + '$Stage.class': constants = list(probe.STAGES)
        else: constants = [probe.FAMILY, probe.PROPERTY]
        path = classes / name; path.parent.mkdir(parents=True, exist_ok=True)
        path.write_bytes(class_bytes(name[:-6], fields, methods, constants))
    for base in (reference / 'src/gametest/resources', reference / 'build/resources/gametest'):
        base.mkdir(parents=True)
        (base / 'fabric.mod.json').write_text(json.dumps({'id': 'overhead-qa'}), 'utf-8')
        (base / 'overhead.qa.mixins.json').write_text(json.dumps({'plugin': 'dev.overhead.qa.EarlyOceanQaMixinPlugin',
            'client': list(probe.OLD_HOOKS + probe.HOOKS)}), 'utf-8')
    return reference, [str(classes)], jar, sha, pins


class OceanStagePreflightTests(unittest.TestCase):
    def test_new_complete_family_preflight_is_create_free_and_covers_every_source_and_class(self):
        with tempfile.TemporaryDirectory() as directory:
            reference, entries, jar, sha, pins = synthetic_harness(directory)
            with patch.multiple(probe, PRODUCTION=sha, TARGET_CLASSES=pins):
                proof = probe.verify_harness(reference, entries, jar)
            self.assertEqual(set(proof['classFiles']), probe.CLASSES)
            self.assertEqual(set(proof['sourceFiles']), probe.SOURCES)
            self.assertEqual(proof['expectedSceneResetVariant'], probe.LEGACY)
            self.assertFalse((reference / 'build/controlled-ocean').exists())

    def test_missing_source_runtime_unknown_nested_stale_constants_and_hook_order_are_rejected(self):
        for mutation in ('source', 'class', 'unknown_nested', 'constant', 'hook_order', 'duplicate_root'):
            with self.subTest(mutation=mutation), tempfile.TemporaryDirectory() as directory:
                reference, entries, jar, sha, pins = synthetic_harness(directory)
                classes = reference / 'build/classes/java/gametest'
                if mutation == 'source': (reference / 'src/gametest/java' / (probe.FAMILY + '.java')).unlink()
                elif mutation == 'class': (classes / (probe.FAMILY + '$Collector.class')).unlink()
                elif mutation == 'unknown_nested': (classes / (probe.FAMILY + '$Unknown.class')).write_bytes(b'not approved')
                elif mutation == 'constant':
                    path = classes / (probe.FAMILY + '.class')
                    path.write_bytes(path.read_bytes().replace(probe.POLICY.encode(), ('x' + probe.POLICY[1:]).encode()))
                elif mutation == 'duplicate_root': entries += entries
                else:
                    for base in ('src/gametest/resources', 'build/resources/gametest'):
                        path = reference / base / 'overhead.qa.mixins.json'; value = json.loads(path.read_text())
                        value['client'][0], value['client'][1] = value['client'][1], value['client'][0]
                        path.write_text(json.dumps(value))
                with patch.multiple(probe, PRODUCTION=sha, TARGET_CLASSES=pins), self.assertRaises(ValueError):
                    probe.verify_harness(reference, entries, jar)


if __name__ == '__main__': unittest.main()
