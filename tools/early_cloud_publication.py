"""Validate the opt-in, bounded P15 cloud observer; never certifies performance."""
from __future__ import annotations


CLOUD_PUBLICATION_JAR_SHA256 = '91dc48435c03ad3a5337eb60cff541399cde9d57a6e3f449b2b0b96aeedda876'
CLOUD_PUBLICATION_POLICY = 'cloud-publication-outer-call-stages-p15-v1'
CLOUD_PUBLICATION_STATUS = 'separate_instrumented_allocation_diagnostic_no_performance_acceptance'
CLOUD_PUBLICATION_ABI = {
    'verifiedComplete': True,
    'cloudDensityClassSha256': 'f3d30d385af7467e31fcd2ef99261fb002e0d14bea8af6aeaf0d9b664ce066dc',
    'cloudLayersClassSha256': '3481a8460f7b03c5c2fed3abbbe217c5ddf6325a1a931ee4b37018e04972b53b',
    'callSites': {'publishToShapedMesh': 1, 'shapedToCloseDiagonalContacts': 1,
                  'shapedToUnitFaces': 1, 'shapedToColumnDepth': 1},
    'perCornerFaceVoxelHooks': 0,
}
STAGES = ('publish', 'shapedMesh', 'closeDiagonalContacts', 'unitFaces', 'columnDepth')
LEAVES = ('closeDiagonalContacts', 'unitFaces', 'columnDepth')
METRICS = ('wallTimeNs', 'threadCpuTimeNs', 'allocatedBytes')
REPORT_KEYS = {'policy', 'status', 'productionJarSha256', 'abi', 'routeTicks', 'started', 'stopped',
               'balanced', 'invariantViolations', 'observedExceptions', 'spanCapacityPerStage',
               'stages', 'limits', 'counterSupport'}
MAX_LONG = (1 << 63) - 1


def require(condition, message):
    if not condition:
        raise ValueError('Cloud publication diagnostic rejected: ' + message)


def integer(value, low=0, high=MAX_LONG):
    return type(value) is int and low <= value <= high


def exact_typed(value, expected):
    if type(value) is not type(expected):
        return False
    if isinstance(expected, dict):
        return set(value) == set(expected) and all(exact_typed(value[k], v) for k, v in expected.items())
    return value == expected


def validate_distribution(value, calls, supported):
    require(isinstance(value, dict), 'metric distribution must be an object')
    if not supported:
        require(value == {}, 'unsupported metric must have no fabricated distribution')
        return
    require(set(value) == {'total', 'p50', 'p95', 'max'}
            and all(integer(v) for v in value.values()), 'metric totals/percentiles must be nonnegative long integers')
    require(value['p50'] <= value['p95'] <= value['max'] <= value['total']
            and value['total'] <= value['max'] * calls,
            'metric total/percentiles are inconsistent with its call count')


def validate_cloud_publication_report(report, *, requested, mode, production_jar_sha256):
    """Old/default runs need no new ABI. Only an explicit P15 allocation run may supply it."""
    require(type(requested) is bool and isinstance(report, dict), 'report/selection must be explicit')
    if not requested:
        require('cloudPublicationStages' not in report, 'unrequested instrumentation cannot be accepted as an ordinary run')
        return None
    require(mode == 'allocation' and production_jar_sha256 == CLOUD_PUBLICATION_JAR_SHA256,
            'instrumentation requires allocation mode and the exact verified P15 JAR')
    value = report.get('cloudPublicationStages')
    require(isinstance(value, dict) and set(value) == REPORT_KEYS, 'complete observer record is missing or has unknown fields')
    require(value['policy'] == CLOUD_PUBLICATION_POLICY and value['status'] == CLOUD_PUBLICATION_STATUS
            and value['productionJarSha256'] == CLOUD_PUBLICATION_JAR_SHA256,
            'observer policy, diagnostic status or production identity differs')
    require(exact_typed(value['abi'], CLOUD_PUBLICATION_ABI), 'selected P15 outer-call ABI proof differs')
    require(integer(value['routeTicks'], 640, 640) and integer(value['spanCapacityPerStage'], 4096, 4096)
            and value['started'] is True and value['stopped'] is True and value['balanced'] is True
            and integer(value['invariantViolations'], 0, 0) and integer(value['observedExceptions'], 0, 0),
            'observer was inactive, unbalanced, incomplete, failed or outside its bounded live route')
    require(isinstance(value['limits'], str) and 0 < len(value['limits'].strip()) <= 8192,
            'observer scope/limits text is unavailable or unbounded')
    support = value['counterSupport']
    require(isinstance(support, dict) and set(support) == {'threadCpuTime', 'allocatedBytes'}
            and all(type(v) is bool for v in support.values()), 'counter support must be explicit booleans')
    stages = value['stages']
    require(isinstance(stages, dict) and set(stages) == set(STAGES), 'the five outer-call stage summaries are required')
    supported = {'wallTimeNs': True, 'threadCpuTimeNs': support['threadCpuTime'], 'allocatedBytes': support['allocatedBytes']}
    for name in STAGES:
        stage = stages[name]
        require(isinstance(stage, dict) and set(stage) == {'calls', 'inclusive', 'exclusive'}
                and integer(stage['calls'], 1, 4096), 'stage summary/call count is incomplete or outside capacity')
        for kind in ('inclusive', 'exclusive'):
            require(isinstance(stage[kind], dict) and set(stage[kind]) == set(METRICS),
                    'stage must contain exactly the three typed metrics')
            for metric in METRICS:
                validate_distribution(stage[kind][metric], stage['calls'], supported[metric])
        for metric in METRICS:
            if supported[metric]:
                require(stage['exclusive'][metric]['total'] <= stage['inclusive'][metric]['total'],
                        'exclusive total exceeds its inclusive parent')
        if name in LEAVES:
            require(stage['inclusive'] == stage['exclusive'], 'leaf inclusive and exclusive summaries differ')
    publish = stages['publish']['calls']
    require(publish <= 640 and stages['shapedMesh']['calls'] == publish
            and stages['columnDepth']['calls'] == publish
            and stages['closeDiagonalContacts']['calls'] == stages['unitFaces']['calls']
            and stages['unitFaces']['calls'] >= publish, 'stage calls do not follow the verified publication graph')
    for metric in METRICS:
        if supported[metric]:
            total = lambda name, kind: stages[name][kind][metric]['total']
            require(total('shapedMesh', 'exclusive') + sum(total(name, 'inclusive') for name in LEAVES)
                    == total('shapedMesh', 'inclusive')
                    and total('publish', 'exclusive') + total('shapedMesh', 'inclusive')
                    == total('publish', 'inclusive'), 'stage totals do not partition the verified outer-call nesting')
    return {'policy': CLOUD_PUBLICATION_POLICY, 'stageCalls': {name: stages[name]['calls'] for name in STAGES}}
