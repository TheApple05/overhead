"""Strict optional logical-prefix profiling evidence; old frozen QA remains a separate contract."""
from __future__ import annotations

import hashlib
import os
from pathlib import Path
import struct

POLICY = 'logical-ocean-prefix-no-compatibility-expansion-v1'
PROPERTY = 'overhead.qa.logicalPrefixObservation'
FAMILY = 'dev/overhead/qa/BenchmarkLogicalFaces'
FAMILY_CLASSES = {FAMILY + suffix + '.class' for suffix in ('', '$Access', '$Session', '$Reader', '$Counter', '$ReflectiveAccess')}
SOURCE_FILES = {FAMILY + '.java', 'dev/overhead/qa/LivingOceanVisualFixture.java', 'dev/overhead/qa/EarlyOceanEvidenceIdentity.java'}
CLASS_FILES = FAMILY_CLASSES | {'dev/overhead/qa/LivingOceanVisualFixture.class',
    'dev/overhead/qa/LivingOceanVisualFixture$Driver.class', 'dev/overhead/qa/EarlyOceanEvidenceIdentity.class'}
COUNTERS = ('faces', 'cornerVectors', 'cacheArrays', 'cacheReferenceSlots')


def require(value, message):
    if not value:
        raise ValueError('Logical prefix evidence rejected: ' + message)


def class_inventory(data):
    """Bounded class-file name/method inventory, not a bytecode execution or test substitute."""
    position = 0

    def take(count):
        nonlocal position
        require(0 <= count <= len(data) - position, 'truncated class file')
        result = data[position:position + count]; position += count
        return result

    def u2(): return struct.unpack('>H', take(2))[0]
    def u4(): return struct.unpack('>I', take(4))[0]
    require(take(4) == b'\xca\xfe\xba\xbe', 'class magic is missing')
    take(4); count = u2(); pool = [None] * count; index = 1
    while index < count:
        tag = take(1)[0]
        if tag == 1: pool[index] = take(u2()).replace(b'\xc0\x80', b'\0').decode('utf-8', 'surrogatepass')
        elif tag in (7, 8, 16, 19, 20): pool[index] = u2()
        elif tag in (3, 4, 9, 10, 11, 12, 17, 18): take(4)
        elif tag in (5, 6): take(8); index += 1
        elif tag == 15: take(3)
        else: raise ValueError('Unknown class constant tag')
        index += 1
    take(2); name = pool[pool[u2()]]; take(2); take(u2() * 2)

    def attributes():
        for _ in range(u2()): take(2); take(u4())

    for _ in range(u2()): take(6); attributes()
    methods = set()
    for _ in range(u2()):
        take(2); methods.add((pool[u2()], pool[u2()])); attributes()
    attributes(); require(position == len(data), 'trailing class data')
    return name, methods, {value for value in pool if isinstance(value, str)}


def verify_logical_prefix_harness(reference, entries):
    """Require the new source/class family and exact method descriptors before any native launch."""
    reference = Path(reference)
    classes = reference / 'build/classes/java/gametest'
    norm = lambda value: os.path.normcase(str(Path(value).resolve()))
    require(sum(norm(value) == norm(classes) for value in entries) == 1, 'one exact QA class root is required')
    source = reference / 'src/gametest/java'

    def bounded(path):
        require(path.is_file() and not path.is_symlink() and 0 < path.stat().st_size <= 2_000_000, 'required bounded source/class file is absent')
        return path.read_bytes()

    actual = {p.relative_to(classes).as_posix() for p in (classes / 'dev/overhead/qa').glob('BenchmarkLogicalFaces*.class')
              if p.name == 'BenchmarkLogicalFaces.class' or p.name.startswith('BenchmarkLogicalFaces$')}
    require(actual == FAMILY_CLASSES, 'new helper runtime family is incomplete or includes unreviewed classes')
    sources = {name: bounded(source / name).replace(b'\r\n', b'\n') for name in SOURCE_FILES}
    require(POLICY.encode() in sources[FAMILY + '.java'] and PROPERTY.encode() in sources[FAMILY + '.java'], 'helper source policy/property differ')
    require(b'"dev/overhead/qa/BenchmarkLogicalFaces"' in sources['dev/overhead/qa/EarlyOceanEvidenceIdentity.java'], 'executed source identity omits the helper family')
    inventory = {name: bounded(classes / name) for name in CLASS_FILES}
    try:
        parsed = {name: class_inventory(value) for name, value in inventory.items()}
    except (IndexError, TypeError, UnicodeDecodeError, struct.error) as error:
        raise ValueError('Malformed logical-prefix class ABI') from error
    require(all(value[0] + '.class' == name for name, value in parsed.items()), 'class name differs from its scoped path')
    require({('prepare', '()L' + FAMILY + '$Session;'), ('discover', '(Ljava/lang/ClassLoader;)L' + FAMILY + '$Access;')}
            <= parsed[FAMILY + '.class'][1], 'new helper preparation ABI is missing')
    require({('beforeReset', '()V'), ('afterWarmup', '()V'), ('finish', '()V'), ('report', '()Ljava/util/Map;'),
             ('prefixEquals', '(Ljava/util/List;Ljava/util/List;)Z')} <= parsed[FAMILY + '$Session.class'][1], 'new helper session ABI is missing')
    driver = parsed['dev/overhead/qa/LivingOceanVisualFixture$Driver.class']
    require(('enableLogicalPrefixObservation', '()V') in driver[1] and FAMILY + '$Session' in driver[2], 'executed driver cannot call the new observer')
    require(FAMILY in parsed['dev/overhead/qa/EarlyOceanEvidenceIdentity.class'][2], 'runtime identity omits the helper family')
    return {'policy': POLICY, 'verifiedComplete': True, 'sourceFiles': {k: hashlib.sha256(v).hexdigest() for k, v in sorted(sources.items())},
            'classFiles': {k: hashlib.sha256(v).hexdigest() for k, v in sorted(inventory.items())},
            'scope': 'new helper family, executed Driver and source identity; full frozen QA identity is recorded by the native report'}


def _counter(value):
    require(isinstance(value, dict) and type(value.get('available')) is bool, 'counter availability is not explicit')
    if not value['available']:
        require(value == {'available': False}, 'unavailable counters must not present invented measured zeros')
        return None
    require(set(value) == {'available', *COUNTERS} and all(type(value[k]) is int and 0 <= value[k] <= 2**63-1 for k in COUNTERS)
            and value['cornerVectors'] == value['faces'] * 4, 'invalid observed cumulative counters')
    return {k: value[k] for k in COUNTERS}


def validate_logical_prefix_report(report, *, requested, mode):
    require(type(requested) is bool and isinstance(report, dict), 'invalid controller selection/report')
    phases = [report.get('allocationRoute')] if mode == 'allocation' else report.get('timingPasses', [])
    require(isinstance(phases, list), 'invalid phase inventory')
    if not requested:
        require('logicalPrefixObservationPolicy' not in report and all(not isinstance(p, dict) or 'logicalPrefixObservation' not in p for p in phases),
                'unrequested logical observer evidence is present')
        return
    require(mode in ('allocation', 'timing') and report.get('logicalPrefixObservationPolicy') == POLICY,
            'explicit controlled timing/allocation policy is missing')
    require(len(phases) == (1 if mode == 'allocation' else 4), 'controlled phase count changed')
    for phase in phases:
        require(isinstance(phase, dict) and phase.get('clientTicks') == 640, 'logical observer needs all640 live route ticks')
        value = phase.get('logicalPrefixObservation')
        expected = {'policy', 'completePrefixSemantics', 'checks', 'comparedFaces', 'rawComparisons', 'sharedImmutableColumnComparisons',
                    'scalarComparisons', 'failedChecks', 'additionalWorldQueries', 'compactAbi', 'compatibilityCounters', 'scope'}
        require(isinstance(value, dict) and set(value) == expected and value['policy'] == POLICY
                and value['completePrefixSemantics'] is True and type(value['checks']) is int and value['checks'] == 640
                and type(value['failedChecks']) is int and value['failedChecks'] == 0
                and type(value['additionalWorldQueries']) is int and value['additionalWorldQueries'] == 0
                and isinstance(value['scope'], str) and value['scope'], 'incomplete logical prefix comparison evidence')
        counts = ('comparedFaces', 'rawComparisons', 'sharedImmutableColumnComparisons', 'scalarComparisons')
        require(all(type(value[k]) is int and 0 <= value[k] <= 640 * 2048 for k in counts)
                and value['comparedFaces'] == sum(value[k] for k in counts[1:]), 'logical descriptor counts do not balance')
        abi = value['compactAbi']; require(isinstance(abi, dict) and type(abi.get('available')) is bool, 'compact ABI availability missing')
        require(abi == {'available': False, 'reason': 'selected-production-has-no-compact-list-class'} if not abi['available'] else
                abi == {'available': True, 'listType': 'dev.overhead.render.AmbientFaceList', 'columnType': 'dev.overhead.render.PlanktonColumn',
                        'completeScalarCursorAndCounters': True, 'initialization': 'before-reset-warmup-and-measurement'}, 'unknown compact observation ABI')
        counters = value['compatibilityCounters']; names = ('beforeReset', 'afterWarmup', 'routeEnd', 'warmupDelta', 'routeDelta')
        require(isinstance(counters, dict) and set(counters) == set(names), 'reset/warmup/route counters are incomplete')
        parsed = {name: _counter(counters[name]) for name in names}
        require(all((v is not None) == abi['available'] for v in parsed.values()), 'counter and ABI availability differ')
        if abi['available']:
            for start, end, delta in (('beforeReset', 'afterWarmup', 'warmupDelta'), ('afterWarmup', 'routeEnd', 'routeDelta')):
                require(all(parsed[end][k] >= parsed[start][k] and parsed[delta][k] == parsed[end][k] - parsed[start][k] for k in COUNTERS),
                        'cumulative expansion counters or reported deltas differ')
        elif value['sharedImmutableColumnComparisons'] or value['scalarComparisons']:
            raise ValueError('Legacy-only observer reported compact comparisons')
