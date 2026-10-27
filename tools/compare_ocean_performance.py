"""Compare early full-production ocean reports without confusing them with release certification.

Usage: python tools/compare_ocean_performance.py BEFORE AFTER --output build/reports/ocean-comparison.json
Inputs are early-ocean-report.json files from separate exact-release processes. No image/video edits.
"""
import argparse
import hashlib
import json
import math
import statistics
from pathlib import Path


def read(path):
    return json.loads(Path(path).read_text(encoding='utf-8'))


def nested(value, keys):
    for key in keys:
        value = value[key]
    return float(value)


def median_metric(phases, path):
    return statistics.median(nested(phase, path) for phase in phases)


def change(before, after):
    return {'before': before, 'after': after, 'delta': after - before,
            'changePercent': None if before == 0 else (after - before) / before * 100}


def reduced_by(metric, percent):
    return metric['changePercent'] is not None and metric['changePercent'] <= -percent


def canonical_route_identity(report):
    route = report.get('route')
    if not isinstance(route, dict) or not route:
        raise ValueError('Complete route contents are required; a reported hash alone is insufficient')
    canonical = json.dumps(route, sort_keys=True, separators=(',', ':'), ensure_ascii=False, allow_nan=False)
    return hashlib.sha256(canonical.encode('utf-8')).hexdigest()


COMPARISON_MOD_EXCLUSIONS = {'overhead', 'overhead-qa'}
ORIGIN_IDENTITY_FIELDS = ('kind', 'archiveSha256', 'directorySha256', 'inaccessibleOrigins',
                          'readFailureTypes', 'coverage')
HARNESS_IDENTITY_FIELDS = ('scope', 'sourceSha256', 'classSha256', 'sourceFiles', 'classFiles', 'runtimeResources')
BENCHMARK_SCENE_MODE = 'constructor-seeded-in-place-real-ticks-v1'
BENCHMARK_COUNT_KEYS = {'birds', 'trails', 'aircraft', 'meteors', 'rainbows', 'auroras', 'cloudCells',
                        'cloudQuads', 'environmentQuads', 'oceanQuads', 'oceanAnimals', 'bookQuads'}


def benchmark_scene_controls(report):
    mode = report.get('sourceSceneWarmupMode')
    if mode is None:
        if any('benchmarkControls' in phase for phase in report['timingPasses']):
            raise ValueError('Benchmark scene controls lack an explicit source warmup mode')
        return None
    if mode != BENCHMARK_SCENE_MODE or not report.get('timingOnly'):
        raise ValueError('Unsupported benchmark scene warmup mode')
    result = {}
    expected = {'mode': mode, 'sceneSeed': 0x4f76657268656164, 'environmentSeed': 0x4f76657268656164,
                'warmupTicks': 140, 'routeTicks': 640, 'startCallbacks': 1, 'stopCallbacks': 1}
    def counts(value):
        if set(value) != BENCHMARK_COUNT_KEYS or any(type(v) is not int or v < 0 for v in value.values()):
            raise ValueError('Incomplete benchmark population/cloud count evidence')
        return value
    for phase in report['timingPasses']:
        if phase.get('clientTicks') != 640 or phase.get('routeDistanceBlocks') != 512:
            raise ValueError('Benchmark phase contains an incomplete route or extra live ticks')
        control = phase.get('benchmarkControls', {})
        if control.get('identity') != expected:
            raise ValueError('Benchmark scene seed, live ticks or callback balance differs')
        key = phase.get('name')
        if not key or key in result:
            raise ValueError('Benchmark phases need unique names')
        state = {'identity': expected, 'view': phase['view'], 'effectsEnabled': phase['effectsEnabled']}
        for label, age in (('reset', 0), ('start', 140), ('end', 780)):
            point = control.get(label, {})
            time = point.get('sceneTimeSeconds', -1)
            if (point.get('ageTicks') != age or point.get('environmentTicks') != age
                    or not isinstance(time, (float, int)) or not math.isfinite(time) or abs(time - age * .05) > 1e-8):
                raise ValueError('Benchmark scene clock differs from its exact live tick boundary')
            state[label] = {k: point[k] for k in ('ageTicks', 'environmentTicks', 'sceneTimeSeconds')}
            state[label]['counts'] = counts(point.get('counts', {}))
        samples = phase.get('samples', [])
        if len(samples) != 160 or [s.get('tick') for s in samples] != list(range(4, 641, 4)):
            raise ValueError('Benchmark count samples do not cover640 contiguous live route ticks')
        state['sampleCounts'] = [counts(s.get('benchmarkSceneCounts', {})) for s in samples]
        result[key] = state
    return result


def complete_identity(report):
    identity = report['runtimeIdentity']
    if identity.get('identitySchemaVersion') != 3:
        raise ValueError('Complete loaded-mod/archive, early QA harness and processed resource identity v3 is required')
    versions = {id_: version for id_, version in identity['versions'].items()
                if id_ not in COMPARISON_MOD_EXCLUSIONS}
    reported_origins = identity.get('modOrigins', {})
    if set(reported_origins) != set(identity['versions']):
        raise ValueError('Every loaded mod must have reported origin coverage')
    origins = {}
    for id_ in versions:
        origin = reported_origins[id_]
        if any(field not in origin for field in ORIGIN_IDENTITY_FIELDS):
            raise ValueError(f'Incomplete dependency origin identity: {id_}')
        # Only portable content identity participates. Debug paths must never be
        # compared or copied into a result intended for sanitized publication.
        origins[id_] = {field: origin[field] for field in ORIGIN_IDENTITY_FIELDS}
        if origin['inaccessibleOrigins'] or origin['readFailureTypes']:
            raise ValueError(f'Cannot compare an unreadable dependency origin: {id_}')
    harness = identity.get('qaHarness', {})
    if any(not harness.get(field) for field in HARNESS_IDENTITY_FIELDS):
        raise ValueError('Both source and compiled-class identity of the executed early QA harness are required')
    for name in ('resources/overhead.qa.mixins.json', 'resources/fabric.mod.json'):
        if harness['runtimeResources'].get(name) != harness['sourceFiles'].get(name):
            raise ValueError('Runtime QA resource differs from the executed harness source')
    return versions, origins, {field: harness[field] for field in HARNESS_IDENTITY_FIELDS}


def compare(before, after):
    route_identity = canonical_route_identity(before)
    if before['route'] != after.get('route') or route_identity != canonical_route_identity(after):
        raise ValueError('Complete route identity differs; these are not matching before/after traversals')
    if not before.get('uncappedRequested') or not after.get('uncappedRequested'):
        raise ValueError('Both reports must request uncapped timing with VSync disabled')
    for key in ('settings',):
        if before[key] != after[key]:
            raise ValueError(f'Production default settings differ: {key}')
    for key, value in before.get('expandedSettings', {}).items():
        if value != after.get('expandedSettings', {}).get(key):
            raise ValueError(f'Existing expanded production setting differs: {key}')
    before_dependencies = {id_: version for id_, version in before['runtimeIdentity']['versions'].items()
                           if id_ not in COMPARISON_MOD_EXCLUSIONS}
    after_dependencies = {id_: version for id_, version in after['runtimeIdentity']['versions'].items()
                          if id_ not in COMPARISON_MOD_EXCLUSIONS}
    if before_dependencies != after_dependencies:
        raise ValueError('Runtime dependency set or version differs; only Overhead may change')
    dependencies, before_origins, before_harness = complete_identity(before)
    _, after_origins, after_harness = complete_identity(after)
    if before_origins != after_origins:
        raise ValueError('Runtime dependency archive or directory content identity differs')
    if before_harness != after_harness:
        raise ValueError('Executed early QA harness source or compiled classes differ')
    if before['runtimeIdentity']['device'] != after['runtimeIdentity']['device']:
        raise ValueError('Native graphics device/driver/backend identity differs')
    if before['runtimeIdentity']['evidenceJarSha256'] == after['runtimeIdentity']['evidenceJarSha256']:
        raise ValueError('Before and after identify the same release; this is not a candidate comparison')
    before_scene, after_scene = benchmark_scene_controls(before), benchmark_scene_controls(after)
    if before_scene != after_scene:
        raise ValueError('Benchmark scene controls or population/cloud count sequence differ; pure-optimization comparison requires matching content')
    metrics = {
        'fullSimulationP95Ms': ('simulationCpu', 'p95Ms'),
        'geometryExtractionMeanMs': ('nativeWorldTiming', 'allWorldFrameGeometry', 'cpu', 'meanMs'),
        'geometryExtractionP95Ms': ('nativeWorldTiming', 'allWorldFrameGeometry', 'cpu', 'p95Ms'),
        'worldGpuMeanMs': ('nativeWorldTiming', 'gpuWorldRender', 'meanMs'),
        'worldGpuP95Ms': ('nativeWorldTiming', 'gpuWorldRender', 'p95Ms'),
        'worldFrameIntervalP95Ms': ('nativeWorldTiming', 'worldFrameInterval', 'p95Ms'),
        'geometryAllocatedMeanBytesPerWorldFrame': ('nativeWorldTiming', 'allWorldFrameGeometry', 'allocatedBytes', 'mean'),
    }
    result = {
        'status': 'early_comparison_requires_visual_review_and_final_interleaved_benchmarks',
        'routeSha256': route_identity,
        'reportedRouteHashes': {'before': before.get('routeSha256'), 'after': after.get('routeSha256')},
        'routeIdentityMethod': 'Complete parsed route objects must match, including every terrain sample; SHA256 uses recursively sorted keys and compact UTF-8 JSON. Original reports remain unchanged.',
        'baselineJarSha256': before['runtimeIdentity']['evidenceJarSha256'],
        'candidateJarSha256': after['runtimeIdentity']['evidenceJarSha256'],
        'dependencyVersions': dependencies,
        'dependencyOrigins': before_origins,
        'qaHarness': {key: before_harness[key] for key in ('scope', 'sourceSha256', 'classSha256', 'runtimeResources')},
        'sourceSceneWarmupMode': BENCHMARK_SCENE_MODE if before_scene is not None else 'legacy_uncontrolled_ambient_rng_and_age',
        'benchmarkSceneControls': {'matched': True, 'phases': before_scene} if before_scene is not None else {
            'matched': False, 'scope': 'Historical preliminary reports did not control ambient RNG or phase age; not retroactively certified'},
        'scope': 'Median repeated-pass summaries on the same route and runtime. Candidate minus effects-off controls estimates incremental GPU cost; percentile subtraction is not a measured distribution of per-frame incremental GPU cost. This early milestone does not certify the full compatibility/performance release gates.',
        'views': {},
        'coverageBefore': before.get('coverageAcceptance', {'status': 'not_collected_timing_only'}),
        'coverageAfter': after.get('coverageAcceptance', {'status': 'not_collected_timing_only'}),
        'newPopulationCapsAllowedWithinMeasuredBudget': True,
        'finalFiveInterleavedReleaseGate': 'not established by separate early baseline/candidate reports',
        'nativeVideos': {'before': before.get('nativeGameplayVideos', []), 'after': after.get('nativeGameplayVideos', [])},
        'recognizableAnimalReview': {'status': 'required', 'minimumIdentifiableUnderwaterFraction': .8,
                                    'method': 'Review the same 16 predetermined midpoint frames from each unedited underwater route; count identifiable fish bodies or jelly bell/tentacle structure, not halo-only pixels'},
    }
    for view in ('surface', 'underwater'):
        groups = {}
        for label, report in (('before', before), ('after', after)):
            selected = [phase for phase in report['timingPasses'] if phase['view'] == view]
            if not selected or any(not phase.get('performanceValid') for phase in selected):
                raise ValueError(f'Missing or invalid native timing windows: {label} {view}')
            if any(not phase['nativeWorldTiming']['overheadGeometryAllocation']['available'] for phase in selected):
                raise ValueError(f'Allocation attribution unavailable: {label} {view}')
            controls = [phase for phase in selected if not phase['effectsEnabled']]
            active = [phase for phase in selected if phase['effectsEnabled']]
            if not controls or not active:
                raise ValueError(f'Missing effects-off control or active timing passes: {label} {view}')
            groups[label] = (controls, active)
        compared = {name: change(median_metric(groups['before'][1], keys), median_metric(groups['after'][1], keys))
                    for name, keys in metrics.items()}
        incremental = {}
        for label, (controls, active) in groups.items():
            incremental[label] = {
                'gpuMeanDifferenceMs': median_metric(active, metrics['worldGpuMeanMs']) - median_metric(controls, metrics['worldGpuMeanMs']),
                'gpuP95DifferenceEstimateMs': median_metric(active, metrics['worldGpuP95Ms']) - median_metric(controls, metrics['worldGpuP95Ms']),
                'geometryMeanDifferenceMs': median_metric(active, metrics['geometryExtractionMeanMs']) - median_metric(controls, metrics['geometryExtractionMeanMs']),
            }
        candidate = groups['after'][1]
        compared['earlyBudgetObservations'] = {
            'fullSimulationP95AtMost1Ms': compared['fullSimulationP95Ms']['after'] <= 1,
            'geometryExtractionP95AtMostHalfMs': compared['geometryExtractionP95Ms']['after'] <= .5,
            'incrementalGpuMeanAtMostHalfMs': incremental['after']['gpuMeanDifferenceMs'] <= .5,
            'geometryAllocationMeanReducedAtLeast50Percent': reduced_by(compared['geometryAllocatedMeanBytesPerWorldFrame'], 50),
            'geometryExtractionMeanReducedAtLeast25Percent': reduced_by(compared['geometryExtractionMeanMs'], 25),
            'worldFrameP95NoMoreThan5PercentHigher': compared['worldFrameIntervalP95Ms']['after'] <= compared['worldFrameIntervalP95Ms']['before'] * 1.05,
            'allOceanQuadsRetained': all(phase.get('allOceanQuadsRetainedInEnvironment') for phase in candidate),
        }
        compared['incrementalEstimates'] = incremental
        compared['activePasses'] = {label: len(active) for label, (_, active) in groups.items()}
        result['views'][view] = compared
    return result


def review_frames(report):
    frames = []
    for video in report.get('nativeGameplayVideos', []):
        if 'underwater' not in str(video.get('video', '')):
            continue
        timestamps = Path(video['timestamps'])
        data = read(timestamps)
        sequence = data['frames']
        if not sequence:
            raise ValueError('Empty underwater recording timestamp ledger')
        for index in range(16):
            frame = sequence[min(len(sequence) - 1, int((index + .5) * len(sequence) / 16))]
            frames.append({'sample': index, 'clientTick': frame['clientTick'], 'routeDistance': frame['routeDistance'],
                           'frame': str(timestamps.parent / frame['file'])})
    return frames


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('before')
    parser.add_argument('after')
    parser.add_argument('--output', type=Path, required=True)
    args = parser.parse_args()
    before, after = read(args.before), read(args.after)
    result = compare(before, after)
    result['recognizableAnimalReview']['beforeFrames'] = review_frames(before)
    result['recognizableAnimalReview']['afterFrames'] = review_frames(after)
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(json.dumps(result, indent=2) + '\n', encoding='utf-8')
    print(json.dumps({'report': str(args.output), 'status': result['status'],
                      'baselineJarSha256': result['baselineJarSha256'], 'candidateJarSha256': result['candidateJarSha256']}, indent=2))


if __name__ == '__main__':
    main()
