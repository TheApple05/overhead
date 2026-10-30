"""Opt-in immutable-P22 coarse observations; frozen V6 reports are never relabeled."""
from __future__ import annotations

import hashlib
import json
import os
from pathlib import Path
import zipfile

from early_logical_prefix import class_inventory, validate_logical_prefix_report
from early_ocean_readiness import validate_report_readiness
from early_scene_reset import V3, V4, field_inventory, production_variant

POLICY = 'p22-coarse-ocean-wall-thread-cpu-allocation-v1'
PROPERTY = 'overhead.qa.oceanStageProbe'
PRODUCTION = 'e2888c44b0916f0d771e9eadc7ab1ae4c2f221e4adcda04bed0d1f7722ec0db2'
LEGACY = 'legacy-eight-finals-v1'
TARGET_CLASSES = {
    'dev/overhead/environment/BioluminescentSwarm.class': '76a33125ac8809e4e68934977d70b15b4af15cefcd78eec9bdac692aa42bd29a',
    'dev/overhead/cloud/CloudLayers.class': '3481a8460f7b03c5c2fed3abbbe217c5ddf6325a1a931ee4b37018e04972b53b',
    'dev/overhead/OverheadClient.class': 'b6dc657bbcaccbb402c2595dad17abf7d370a3830b6200d3872c02c00291c66d',
}
FAMILY = 'dev/overhead/qa/OceanStageProbe'
HOOKS = ('OceanStageClientMixin', 'OceanStageSwarmMixin', 'OceanStageCloudMixin')
OLD_HOOKS = ('ProfileWorldRenderMixin', 'ProfileGeometryMixin', 'FixedIrisTimerMixin', 'ProfileFramerateMixin',
             'StageSceneMixin', 'StageEnvironmentMixin', 'StageCloudMixin', 'StageBookMixin', 'StageClientMixin',
             'StageOceanMixin', 'ProfileFrameBoundaryMixin', 'ProfileSubmissionMixin', 'ProfilePackedEmissionMixin',
             'BenchmarkObservationCameraMixin', 'StageCloudPublicationMeshMixin', 'StageCloudPublicationCallsMixin',
             'ShaderMaterialIsolationMixin')
FAMILIES = (FAMILY, FAMILY + 'Abi', *('dev/overhead/qa/mixin/' + name for name in HOOKS))
NEW_CLASSES = {name + '.class' for name in FAMILIES} | {FAMILY + '$Collector.class', FAMILY + '$Stage.class'}
EXISTING = ('dev/overhead/qa/LivingOceanVisualFixture', 'dev/overhead/qa/EarlyOceanEvidenceIdentity',
            'dev/overhead/qa/EarlyOceanQaMixinPlugin')
SOURCES = {name + '.java' for name in (*FAMILIES, *EXISTING)}
CLASSES = NEW_CLASSES | {name + '.class' for name in EXISTING}
STAGES = ('CLIENT_ENVELOPE', 'OCEAN_CORE', 'HABITAT_SELECTION', 'MOVE_AND_EXTRACT',
          'HABITAT_EFFECTS', 'PLANKTON_GLINT_PASS', 'CLOUD_PUBLICATION')
CHILDREN = {'CLIENT_ENVELOPE': ('OCEAN_CORE', 'CLOUD_PUBLICATION'),
            'OCEAN_CORE': ('HABITAT_SELECTION', 'MOVE_AND_EXTRACT'),
            'MOVE_AND_EXTRACT': ('HABITAT_EFFECTS',), 'HABITAT_EFFECTS': ('PLANKTON_GLINT_PASS',)}
METRICS = ('wallNanos', 'threadCpuNanos', 'allocatedBytes')
TARGET_ABI = {'productionJarSha256': PRODUCTION, 'runtimeClassSha256': TARGET_CLASSES,
              'listIteratorCallsites': 3, 'planktonLoopOrdinal': 1, 'loopEndOrdinal': 2,
              'planktonCallInsideLoop': True, 'freshValidationInsideLoop': True, 'surfaceGlintInsideLoop': True}
LEGACY_COUNTS = {'available': False, 'reason': 'selected-production-has-no-satellite-scene-fields'}


def require(value, message):
    if not value:
        raise ValueError('Ocean stage probe rejected: ' + message)


def same(a, b):
    """JSON identity with booleans kept distinct from integer counter values."""
    if type(a) is not type(b): return False
    if isinstance(a, dict): return set(a) == set(b) and all(same(a[k], b[k]) for k in b)
    if isinstance(a, list): return len(a) == len(b) and all(same(x, y) for x, y in zip(a, b))
    return a == b


def selection(requested, *, mode, logical, reset, cloud, surface, production, reference, reference_sha):
    require(type(requested) is bool, 'selection must be an explicit boolean')
    if not requested:
        require(reference is None and reference_sha is None, 'reference options require explicit probe selection')
        return
    require(mode == 'allocation' and logical is True and reset is True and cloud is False and surface is False,
            'only allocation + logical-prefix + v4 without another component probe is supported')
    require(production == PRODUCTION and reference is not None and isinstance(reference_sha, str)
            and len(reference_sha) == 64 and all(c in '0123456789abcdef' for c in reference_sha),
            'the exact immutable P22 and an explicit SHA-pinned prior V6 P22 report are required')


def verify_harness(reference, entries, jar):
    """Required new family, target archives and optional-hook identities before a profile is created."""
    reference = Path(reference); classes = reference / 'build/classes/java/gametest'
    source = reference / 'src/gametest/java'
    norm = lambda path: os.path.normcase(str(Path(path).resolve()))
    require(sum(norm(p) == norm(classes) for p in entries) == 1, 'one explicit QA class root is required')

    def bounded(path):
        require(path.is_file() and not path.is_symlink() and 0 < path.stat().st_size <= 2_000_000,
                'required bounded source/class/resource is unavailable')
        return path.read_bytes()

    require(hashlib.sha256(Path(jar).read_bytes()).hexdigest() == PRODUCTION, 'selected production archive differs')
    with zipfile.ZipFile(jar) as archive:
        target = {name: archive.read(name) for name in TARGET_CLASSES}
        require(production_variant(archive.read('dev/overhead/scene/SceneManager.class')) == LEGACY,
                'selected SceneManager is not the known eight-final shape')
    require({n: hashlib.sha256(v).hexdigest() for n, v in target.items()} == TARGET_CLASSES,
            'selected exact target class bytes differ')
    actual = {p.relative_to(classes).as_posix() for family in FAMILIES
              for p in (classes / family).parent.glob(Path(family).name + '*.class')
              if p.name == Path(family).name + '.class' or p.name.startswith(Path(family).name + '$')}
    require(actual == NEW_CLASSES, 'new runtime family is incomplete or includes unreviewed nested classes')
    sources = {name: bounded(source / name).replace(b'\r\n', b'\n') for name in SOURCES}
    require(all(text.encode() in sources[FAMILY + '.java'] for text in (POLICY, PROPERTY, PRODUCTION)),
            'source constants differ')
    require(all(('"' + name + '"').encode() in sources['dev/overhead/qa/EarlyOceanEvidenceIdentity.java']
                for name in FAMILIES), 'executed identity omits the probe source/class family')
    inventory = {name: bounded(classes / name) for name in CLASSES}
    parsed = {name: class_inventory(data) for name, data in inventory.items()}
    require(all(item[0] + '.class' == name for name, item in parsed.items()), 'runtime class path/name differs')
    constants = field_inventory(inventory[FAMILY + '.class'])
    require(all(constants.get(k, {}).get('constant') == value for k, value in
                (('PROPERTY', PROPERTY), ('POLICY', POLICY), ('PRODUCTION', PRODUCTION))), 'compiled constants differ')
    require({('prepare', '()V'), ('start', '()V'), ('stop', '()V'), ('recording', '()Z'),
             ('enter', '(L' + FAMILY + '$Stage;)V'), ('exit', '(L' + FAMILY + '$Stage;)V'),
             ('column', '(JD)V'), ('report', '()Ljava/util/Map;')} <= parsed[FAMILY + '.class'][1],
            'compiled probe API is incomplete')
    require(('verify', '()Ljava/util/Map;') in parsed[FAMILY + 'Abi.class'][1]
            and all(v in parsed[FAMILY + 'Abi.class'][2] for v in (*TARGET_CLASSES, *TARGET_CLASSES.values())),
            'compiled startup target guard is incomplete')
    require(set(STAGES) <= parsed[FAMILY + '$Stage.class'][2]
            and FAMILY in parsed['dev/overhead/qa/LivingOceanVisualFixture.class'][2]
            and FAMILY in parsed['dev/overhead/qa/EarlyOceanEvidenceIdentity.class'][2]
            and PROPERTY in parsed['dev/overhead/qa/EarlyOceanQaMixinPlugin.class'][2],
            'compiled route, stages, identity or conditional hook selection is absent')
    resources = {}
    for name in ('overhead.qa.mixins.json', 'fabric.mod.json'):
        raw = bounded(reference / 'src/gametest/resources' / name)
        runtime = bounded(reference / 'build/resources/gametest' / name)
        require(json.loads(raw) == json.loads(runtime), 'source/runtime QA resources differ')
        resources[name] = hashlib.sha256(raw.replace(b'\r\n', b'\n')).hexdigest()
        if name == 'overhead.qa.mixins.json':
            config = json.loads(raw)
            require(config.get('plugin') == 'dev.overhead.qa.EarlyOceanQaMixinPlugin'
                    and config.get('client') == list(OLD_HOOKS + HOOKS), 'exact registered old17 + new3 optional hooks differ')
    return {'policy': POLICY, 'verifiedComplete': True, 'expectedSceneResetVariant': LEGACY,
            'targetAbi': TARGET_ABI, 'sourceFiles': {n: hashlib.sha256(v).hexdigest() for n, v in sorted(sources.items())},
            'classFiles': {n: hashlib.sha256(v).hexdigest() for n, v in sorted(inventory.items())},
            'resourceFiles': resources, 'additionalWorldQueries': 0}


def _source_report(report, reset):
    require(isinstance(report, dict) and report.get('allocationOnly') is True
            and report.get('timingOnly') is False and report.get('footageOnly') is False
            and report.get('status') == 'allocation_and_cpu_diagnostic_completed_no_performance_acceptance'
            and report.get('sourceSceneWarmupMode') == reset, 'full allocation source protocol differs')
    identity = report.get('runtimeIdentity', {})
    require(identity.get('modOrigins', {}).get('overhead', {}).get('archiveSha256') == [PRODUCTION],
            'runtime source is not the selected immutable P22')
    phase = report.get('allocationRoute', {})
    require(phase.get('clientTicks') == 640 and phase.get('sampleIntervalTicks') == 4
            and phase.get('routeDistanceBlocks') == 512.0 and phase.get('view') == 'underwater'
            and phase.get('projectedSampling') is False, 'allocation route shape changed')
    rows = phase.get('samples')
    require(isinstance(rows, list) and len(rows) == 160 and all(isinstance(row, dict)
            and type(row.get('tick')) is int and row['tick'] == index * 4
            and row.get('simulationTick') == 140 + index * 4 for index, row in enumerate(rows, 1)),
            'all160 source samples and natural simulation clocks are required')
    validate_logical_prefix_report(report, requested=True, mode='allocation')
    validate_report_readiness(report, 'allocation')
    logical = phase['logicalPrefixObservation']
    require(logical['compactAbi']['available'] is True and all(
        all(v == 0 for k, v in logical['compatibilityCounters'][label].items() if k != 'available')
        for label in ('warmupDelta', 'routeDelta')), 'probe source expanded compact compatibility faces')
    return phase


def reference_receipt(report, sha):
    _source_report(report, V3)
    require('oceanStageProbe' not in report and 'sceneResetMode' not in report,
            'the prior report must remain its original V6/v3 protocol')
    return {'reportSha256': sha, 'productionJarSha256': PRODUCTION, 'sourceSceneWarmupMode': V3,
            'samples': 160, 'runtimeQaSourceSha256': report['runtimeIdentity']['qaHarness']['sourceSha256'],
            'runtimeQaClassSha256': report['runtimeIdentity']['qaHarness']['classSha256']}


def source_audit(before, after):
    """Exact160-row source equivalence, with an explicit old-v3/new-v4 legacy metadata migration."""
    a, b = _source_report(before, V3), _source_report(after, V4)
    for key in ('settings', 'expandedSettings', 'route', 'routeSha256', 'simulationCameraPolicy', 'terrainReadinessPolicy'):
        require(before.get(key) == after.get(key), 'before/after source settings/route/policy differ: ' + key)
    for key in ('versions', 'modOrigins'):
        old = {k: v for k, v in before['runtimeIdentity'][key].items() if k != 'overhead-qa'}
        new = {k: v for k, v in after['runtimeIdentity'][key].items() if k != 'overhead-qa'}
        require(old == new, 'before/after non-QA runtime ' + key + ' differ')
    for old, new in zip(a['samples'], b['samples']):
        require('benchmarkSatelliteCounts' not in old and new.get('benchmarkSatelliteCounts') == LEGACY_COUNTS,
                'only explicit unavailable legacy satellite count metadata may be added')
        require({k: v for k, v in old.items() if k != 'rawRenderCamera'} ==
                {k: v for k, v in new.items() if k not in ('rawRenderCamera', 'benchmarkSatelliteCounts')},
                'source sample changed at tick ' + str(old['tick']))
    require({k: v for k, v in a.items() if k not in ('samples', 'benchmarkControls', 'logicalPrefixObservation')} ==
            {k: v for k, v in b.items() if k not in ('samples', 'benchmarkControls', 'logicalPrefixObservation')},
            'route metadata or between-sample peak counts/reads differ')
    require({k: v for k, v in a['logicalPrefixObservation'].items() if k != 'compatibilityCounters'} ==
            {k: v for k, v in b['logicalPrefixObservation'].items() if k != 'compatibilityCounters'},
            'logical-prefix exact observations differ')
    old, new = a['benchmarkControls'], b['benchmarkControls']
    require(old['camera'] == new['camera'] and old['cameraAbi'] == new['cameraAbi'], 'camera controls differ')
    for label in ('identity', 'reset', 'start', 'end'):
        current = dict(new[label])
        require(current.pop('sceneResetMode', None) == V4 and current.pop('sceneResetVariant', None) == LEGACY,
                'all new reset checkpoints must identify v4 legacy-eight')
        if label == 'identity':
            require(current.pop('mode', None) == V4, 'identity reset mode differs')
            previous = {k: v for k, v in old[label].items() if k != 'mode'}
            require(old[label].get('mode') == V3, 'reference identity is not frozen v3')
        else:
            require(current.pop('satelliteCounts', None) == LEGACY_COUNTS, 'checkpoint unavailable counters differ')
            previous = dict(old[label])
            for key in ('recordedUtc', 'recordedMonotonicNanos'):
                require(key in previous and key in current and type(previous[key]) is type(current[key])
                        and type(current[key]) is (str if key == 'recordedUtc' else int),
                        'checkpoint wall-clock receipts are missing or malformed')
                previous.pop(key); current.pop(key)
        require(previous == current, 'reset/live clock/count checkpoint changed: ' + label)
    for key in ('identity', 'queryAbi'):
        require(old['terrainReadiness'][key] == new['terrainReadiness'][key], 'native loaded-readiness identity differs')
    return {'policy': 'exact160-p22-source-observations-v3-to-v4-legacy-reset-v1', 'matchedSamples': 160,
            'nonQaVersionsAndOriginsMatched': True, 'countsReadsDiagnosticsAndClockMatched': True,
            'settingsAndLoadedReadinessMatched': True, 'rawRenderCameraCompared': False,
            'rawRenderCameraReason': 'unsynchronized render-frame interpolation is not the production simulation camera',
            'checkpointWallClockFieldsCompared': False,
            'checkpointWallClockReason': 'separate launches have different recordedUtc/recordedMonotonicNanos; all production scene ages/time/counts remain exact',
            'resetMigration': {'before': V3, 'after': V4, 'selectedShape': LEGACY,
                               'satelliteCounts': 'explicitly unavailable; never measured zero'},
            'performanceAcceptance': False}


def validate_report(report, *, requested, mode, production, harness=None):
    require(type(requested) is bool and isinstance(report, dict), 'invalid selection/report')
    if not requested:
        require('oceanStageProbe' not in report, 'unrequested observations are present')
        return
    require(mode == 'allocation' and production == PRODUCTION and isinstance(harness, dict)
            and harness.get('verifiedComplete') is True and harness.get('targetAbi') == TARGET_ABI,
            'selected allocation startup proof is absent')
    _source_report(report, V4)
    value = report.get('oceanStageProbe')
    expected = {'rows', 'realClientTicks', 'balancedNestedSpans', 'metricCompleteness', 'additionalWorldQueries',
                'perFaceTimers', 'perColumnTimers', 'allocationInHotCollectorCode', 'schemaVersion', 'policy',
                'productionJarSha256', 'capabilities', 'targetAbi', 'clockScope', 'observerScope', 'loopScope',
                'performanceAcceptance', 'gpuCompletionClaimed'}
    require(isinstance(value, dict) and set(value) == expected and type(value['schemaVersion']) is int and value['schemaVersion'] == 1
            and value['policy'] == POLICY and value['productionJarSha256'] == PRODUCTION and same(value['targetAbi'], TARGET_ABI)
            and value['balancedNestedSpans'] is True and value['performanceAcceptance'] is False
            and value['gpuCompletionClaimed'] is False and value['realClientTicks'] == 640
            and all(type(value[k]) is int and value[k] == 0 for k in ('additionalWorldQueries', 'perFaceTimers', 'perColumnTimers')),
            'probe policy, fixed scope, source identity or complete route is invalid')
    for key in ('clockScope', 'observerScope', 'loopScope', 'allocationInHotCollectorCode'):
        require(isinstance(value[key], str) and value[key], 'measurement limitations must remain explicit')
    runtime = report['runtimeIdentity']['qaHarness']
    require(all(runtime.get('classFiles', {}).get(name) == sha for name, sha in harness['classFiles'].items())
            and all(runtime.get('sourceFiles', {}).get('java/' + name) == sha for name, sha in harness['sourceFiles'].items()),
            'executed source/class identity differs from startup proof')
    caps = value['capabilities']
    require(isinstance(caps, dict) and set(caps) == {'wall', 'threadCpu', 'allocatedBytes'}
            and same(caps['wall'], {'available': True, 'counter': 'System.nanoTime elapsed'}), 'wall counter metadata differs')
    for name, counter in (('threadCpu', 'ThreadMXBean.getCurrentThreadCpuTime'),
                          ('allocatedBytes', 'ThreadMXBean.getThreadAllocatedBytes(owner)')):
        item = caps[name]
        require(isinstance(item, dict) and set(item) == {'available', 'counter', 'reason', 'enabledByProbe'}
                and type(item['available']) is bool and type(item['enabledByProbe']) is bool and item['counter'] == counter
                and isinstance(item['reason'], str) and len(item['reason']) <= 128
                and (item['reason'] == '') == item['available'], 'counter availability/reason must be explicit')
    rows = value['rows']; completeness = value['metricCompleteness']
    require(isinstance(rows, list) and len(rows) == 640 and isinstance(completeness, dict)
            and set(completeness) == set(METRICS), 'bounded tick ledger/completeness missing')
    missing = {m: [0, 0] for m in METRICS}; cloud_calls = 0
    fields = {'calls', *METRICS, *('exclusive' + m[0].upper() + m[1:] for m in METRICS)}
    for tick, row in enumerate(rows, 1):
        require(isinstance(row, dict) and set(row) == {'tick', 'stages', 'cloudPublished', 'columnCalls',
                'habitatHashTimeGroups', 'duplicateHashTimeColumns'} and type(row['tick']) is int and row['tick'] == tick
                and type(row['cloudPublished']) is bool and set(row.get('stages', {})) == set(STAGES),
                'missing/reordered/unbounded tick ledger')
        stages = row['stages']
        for name, stage in stages.items():
            require(isinstance(stage, dict) and set(stage) == fields and type(stage['calls']) is int
                    and stage['calls'] in (0, 1), 'coarse stage inventory/call count differs')
            for index, metric in enumerate(METRICS):
                available = caps[('wall', 'threadCpu', 'allocatedBytes')[index]]['available']
                for side, key in enumerate((metric, 'exclusive' + metric[0].upper() + metric[1:])):
                    measure = stage[key]
                    require(measure is None or type(measure) is int and 0 <= measure <= 2**63 - 1,
                            'counter must be bounded nonnegative integer or explicit null')
                    require(available or measure is None, 'unavailable counter fabricated a zero/value')
                    if measure is None: missing[metric][side] += 1
                    if metric == 'wallNanos': require(measure is not None, 'wall elapsed observation is missing')
                    if available and stage['calls'] == 0: require(measure == 0, 'uncalled stage has a nonzero or missing observation')
        require(stages['CLIENT_ENVELOPE']['calls'] == stages['OCEAN_CORE']['calls'] == 1
                and stages['MOVE_AND_EXTRACT']['calls'] == stages['HABITAT_EFFECTS']['calls']
                == stages['PLANKTON_GLINT_PASS']['calls'] and row['cloudPublished'] == bool(stages['CLOUD_PUBLICATION']['calls']),
                'missing real production tick/loop boundary or cloud tick alignment')
        cloud_calls += stages['CLOUD_PUBLICATION']['calls']
        for metric in METRICS:
            exclusive = 'exclusive' + metric[0].upper() + metric[1:]
            for name in STAGES:
                children = [stages[child][metric] for child in CHILDREN.get(name, ())]
                total = stages[name][metric]; remainder = stages[name][exclusive]
                if total is None or any(child is None for child in children):
                    require(remainder is None, 'unknown child/parent metric must propagate to unknown exclusive')
                else:
                    require(total >= sum(children) and remainder == total - sum(children),
                            'inclusive/exclusive nesting does not reconcile')
        require(all(type(row[k]) is int and 0 <= row[k] <= 4096 for k in
                ('columnCalls', 'habitatHashTimeGroups', 'duplicateHashTimeColumns'))
                and row['columnCalls'] == row['habitatHashTimeGroups'] + row['duplicateHashTimeColumns']
                and row['habitatHashTimeGroups'] <= 64 and (row['columnCalls'] == 0 or stages['PLANKTON_GLINT_PASS']['calls'] == 1),
                'increment-only column/hash-time group counters are inconsistent')
    for index, metric in enumerate(METRICS):
        available = caps[('wall', 'threadCpu', 'allocatedBytes')[index]]['available']
        require(same(completeness[metric], {'counterAvailable': available, 'missingInclusiveValues': missing[metric][0],
                'missingExclusiveValues': missing[metric][1], 'complete': available and missing[metric] == [0, 0]}),
                'counter completeness hides unavailable/negative observations')
    old = report.get('simulationStages', {}).get('stagesInclusive', {})
    require(old.get('OverheadClient.tick', {}).get('calls') == 640
            and old.get('BioluminescentSwarm.tick core', {}).get('calls') == 640
            and old.get('CloudLayers.publish', {}).get('calls') == cloud_calls,
            'old inclusive production ledger disagrees with new tick/cloud call count')
