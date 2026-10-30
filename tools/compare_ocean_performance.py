"""Compare early full-production ocean reports without confusing them with release certification.

Usage: python tools/compare_ocean_performance.py BEFORE AFTER --output build/reports/ocean-comparison.json
Use --comparison-kind full-production-regression for an explicitly controlled whole-production art comparison.
Inputs are early-ocean-report.json files from separate exact-release processes. No image/video edits.
"""
import argparse
import copy
import hashlib
import json
import math
import statistics
from pathlib import Path

from early_ocean_readiness import TERRAIN_READINESS_POLICY, validate_phase_readiness
from early_scene_reset import V4 as BENCHMARK_SCENE_MODE_V4, VARIANTS as SCENE_RESET_VARIANTS, validate_scene_reset_report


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


def gpu_mean_estimate_validity(active, controls, difference):
    """A negative subtraction cannot demonstrate free GPU work; invalid passes cannot hide in a median."""
    values = [nested(phase, ('nativeWorldTiming', 'gpuWorldRender', 'meanMs')) for phase in (*active, *controls)]
    if any(not math.isfinite(value) or value < 0 for value in values):
        return False, 'invalid_gpu_mean_input'
    if not math.isfinite(difference):
        return False, 'nonfinite_gpu_mean_difference'
    if difference < 0:
        return False, 'negative_on_minus_off_gpu_mean_difference'
    return True, 'nonnegative_paired_mean_difference_diagnostic_only'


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
BENCHMARK_SCENE_MODE = 'constructor-seeded-in-place-loaded-real-ticks-eye-camera-v3'
SIMULATION_CAMERA_POLICY = 'actual-local-player-eye-latched-at-production-tick-head-v2'
SIMULATION_CAMERA_ABI = {'verifiedComplete': True,
    'observeDescriptor': '(Lnet/minecraft/client/Minecraft;)Ldev/overhead/scene/Observation;',
    'tickDescriptor': '(Lnet/minecraft/client/Minecraft;)V',
    'cameraPositionInvocations': 1, 'tickObserveInvocations': 1}
OBSERVATION_KEYS = {'camera', 'biome', 'dayFraction', 'rain', 'thunder', 'overworld',
                    'openSky', 'terrainHeight', 'renderDistance'}
OBSERVATION_BIOMES = {'FOREST', 'PLAINS', 'COAST', 'MOUNTAIN', 'COLD', 'OTHER'}
BENCHMARK_COUNT_KEYS = {'birds', 'trails', 'aircraft', 'meteors', 'rainbows', 'auroras', 'cloudCells',
                        'cloudQuads', 'environmentQuads', 'oceanQuads', 'oceanAnimals', 'bookQuads'}
COMPARISON_KINDS = ('pure-optimization', 'full-production-regression')
LEGACY_EXPANDED_KEYS = {'rainbows', 'meteorShowers', 'auroras', 'fireflies', 'butterflies', 'fallingLeaves',
                        'biomeMotes', 'weather', 'windSmoke', 'waterRipples', 'shoreFoam', 'puddles', 'footprints',
                        'bubblePop', 'lightShafts', 'depthWaterTint', 'depthWaterStrength', 'bioluminescence', 'layeredClouds'}
WINDOW_IDENTITY_KEYS = ('qaThrottleOverride', 'throttleReason', 'effectiveFpsLimit', 'configuredFpsLimit',
                        'inactivityMode', 'vsync', 'iconified', 'focused', 'exclusiveFullscreen', 'sdlWindowFlags',
                        'sdlHidden', 'sdlMinimized', 'sdlInputFocus', 'presentationEligible', 'framebufferWidth', 'framebufferHeight')
WORK_SCOPE = 'overhead-owned-java-entrypoints-v1'
WORK_FRAME_BOUNDARY = 'GameRenderer.extract outer WrapMethod before original HEAD injectors'
WORK_STAGES = ('frameSetup', 'extraction', 'submission', 'emission', 'emitNative', 'emitLod', 'emitIrisEntity', 'emitIrisParticle')
WORK_COLUMNS = ['worldFrame', 'combinedCpuNs', 'combinedAllocatedBytes', 'instrumentedCalls'] + [
    stage + suffix for stage in WORK_STAGES for suffix in ('CpuNs', 'ExclusiveCpuNs', 'AllocatedBytes', 'ExclusiveAllocatedBytes', 'Calls')]
BASELINE_RENDERER_SHA = '393d05950238e117bbdb9163527b610b737fb3f5331d40b6b032f193e3291cad'
PACKED_METHODS = ['emit(VertexConsumer)V', 'emitLod(VertexConsumer,Matrix4fc)V',
                  'emitIrisEntity(VertexConsumer)V', 'emitIrisParticle(VertexConsumer)V']
CALLBACK_COMMON = ('boolean,dev.overhead.render.IrisCompat$State,dev.overhead.render.SceneGeometry,org.joml.Matrix4f,'
                   'com.mojang.blaze3d.vertex.PoseStack$Pose,com.mojang.blaze3d.vertex.VertexConsumer')
CALLBACK_ABIS = (CALLBACK_COMMON, 'dev.overhead.render.OverheadRenderer$FrameState,' + CALLBACK_COMMON,
                 'org.joml.Matrix4f,dev.overhead.render.DepthHandle,boolean,dev.overhead.render.IrisCompat$State,'
                 'dev.overhead.render.SceneGeometry,com.mojang.blaze3d.vertex.PoseStack$Pose,com.mojang.blaze3d.vertex.VertexConsumer')


def work_stats(values, time=False):
    values = sorted(values)
    scale = 1e6 if time else 1
    suffix = 'Ms' if time else ''
    return {'mean' + suffix: sum(values) / len(values) / scale, 'p50' + suffix: values[len(values) // 2] / scale,
            'p95' + suffix: values[int(len(values) * .95)] / scale, 'maximum' + suffix: values[-1] / scale}


def verify_work_stats(reported, values, time=False):
    expected = work_stats(values, time)
    if not isinstance(reported, dict) or set(reported) != set(expected):
        raise ValueError('Incomplete owned render-work statistics')
    for key, value in expected.items():
        actual = reported[key]
        if (type(actual) not in (int, float) or not math.isfinite(actual) or actual < 0
                or not math.isclose(actual, value, rel_tol=1e-12, abs_tol=1e-9 if time else 1e-6)):
            raise ValueError('Owned render-work statistics differ from their same-frame ledger')
    return expected


def render_work_evidence(report):
    phases = report['timingPasses']
    present = ['allWorldFrameOverheadWork' in phase['nativeWorldTiming'] for phase in phases]
    if not any(present): return None
    if not all(present): raise ValueError('Partial owned render-work instrumentation across timing phases')
    result = {'phases': {}}
    for phase in phases:
        timing = phase['nativeWorldTiming']; work = timing['allWorldFrameOverheadWork']; name = phase.get('name')
        if (not isinstance(work, dict) or type(work.get('schemaVersion')) is not int or work['schemaVersion'] != 1 or work.get('scope') != WORK_SCOPE
                or work.get('completeOwnedEntrypoints') is not True or work.get('frameColumns') != WORK_COLUMNS
                or not isinstance(name, str) or not name or name in result['phases']):
            raise ValueError('Unknown or incomplete owned render-work scope')
        samples, completed, warmup = (work.get(key) for key in ('samples', 'completedWorldFrames', 'warmupWorldFrames'))
        if (any(type(value) is not int for value in (samples, completed, warmup)) or not 0 < samples <= 65_536
                or warmup != 120 or completed != samples + warmup):
            raise ValueError('Owned render-work completed-frame/warmup cohort is incomplete')
        legacy = timing.get('allWorldFrameGeometry', {}); gpu_coverage = timing.get('gpuQueryCoverage', {})
        boundary = timing.get('collectionBoundary', {})
        if any(not isinstance(value, dict) for value in (legacy, gpu_coverage, boundary)):
            raise ValueError('Missing owned render-work cohort boundary evidence')
        if (type(legacy.get('samples')) is not int or type(legacy.get('warmupWorldFrames')) is not int
                or legacy['samples'] != samples or legacy['warmupWorldFrames'] != warmup
                or gpu_coverage.get('observedWorldFrames') != completed
                or boundary.get('stoppedAtLiveTickBoundary') is not True):
            raise ValueError('Owned render-work and legacy/GPU world-frame cohorts differ')
        alignment = work.get('alignment', {})
        if not isinstance(alignment, dict): raise ValueError('Missing owned render-work alignment')
        required = {'invariantViolations': 0, 'openSpansAtStop': 0, 'startCallbacks': 1, 'stopCallbacks': 1,
                    'firstSampleWorldFrame': 121, 'lastSampleWorldFrame': completed}
        if any(type(alignment.get(key)) is not int or alignment[key] != value for key, value in required.items()):
            raise ValueError('Unbalanced owned render-work callbacks or frame alignment')
        if any(type(alignment.get(key)) is not int or alignment[key] < 0 for key in (
                'nestedDistinctSpans', 'discardedNonWorldFrames', 'discardedNonWorldCpuNs')):
            raise ValueError('Incomplete owned render-work alignment counters')
        if alignment['discardedNonWorldFrames'] == 0 and alignment['discardedNonWorldCpuNs'] != 0:
            raise ValueError('Non-world render-work discard counters disagree')
        abi = work.get('abi', {})
        if not isinstance(abi, dict): raise ValueError('Missing owned render-work ABI evidence')
        setup = abi.get('frameSetupPresent'); callbacks = abi.get('queuedCallbacks', {})
        fingerprint = abi.get('rendererClassSha256')
        if (abi.get('verifiedComplete') is not True or type(setup) is not bool
                or abi.get('frameBoundary') != WORK_FRAME_BOUNDARY
                or abi.get('packedMethods') != PACKED_METHODS
                or not isinstance(callbacks, dict) or set(callbacks) != {'lambda$submit$0', 'lambda$submit$1', 'lambda$submit$2'}
                or any(value not in CALLBACK_ABIS for value in callbacks.values())
                or not isinstance(fingerprint, str) or len(fingerprint) != 64
                or any(c not in '0123456789abcdef' for c in fingerprint)
                or abi.get('frameSetupState') != ('present_required_per_world_frame' if setup else 'verified_absent_pinned_baseline021')
                or setup and fingerprint == BASELINE_RENDERER_SHA
                or not setup and (fingerprint != BASELINE_RENDERER_SHA or any(value != CALLBACK_COMMON for value in callbacks.values()))):
            raise ValueError('Owned render-work ABI coverage is incomplete or unrecognized')
        components = work.get('components', {}); combined = work.get('combined', {})
        if (not isinstance(components, dict) or set(components) != set(WORK_STAGES)
                or not isinstance(combined, dict) or combined.get('allocationComplete') is not True):
            raise ValueError('Partial owned render-work component/allocation coverage')
        rows = work.get('frameRows')
        if not isinstance(rows, list) or len(rows) != samples:
            raise ValueError('Missing owned render-work same-frame rows')
        for index, row in enumerate(rows):
            if (not isinstance(row, list) or len(row) != len(WORK_COLUMNS)
                    or any(type(value) is not int or not 0 <= value <= (1 << 63) - 1 for value in row)
                    or row[0] != 121 + index):
                raise ValueError('Owned render-work rows are incomplete, shifted or invalid')
            cpu, allocated, calls = 0, 0, 0
            for stage_index, stage in enumerate(WORK_STAGES):
                inclusive, exclusive, byte_count, exclusive_bytes, count = row[4 + stage_index * 5:9 + stage_index * 5]
                if (exclusive > inclusive or exclusive_bytes > byte_count or inclusive > row[1] or byte_count > row[2]
                        or count == 0 and any((inclusive, exclusive, byte_count, exclusive_bytes))):
                    raise ValueError('Owned render-work component row contradicts its union')
                cpu += exclusive; allocated += exclusive_bytes; calls += count
            if (cpu != row[1] or allocated != row[2] or calls != row[3]
                    or row[8] != int(setup) or row[13] < 1 or row[18] < 1):
                raise ValueError('Owned render-work union or required entry-point hits differ')
        component_summaries = {}
        for stage_index, stage in enumerate(WORK_STAGES):
            component = components[stage]
            if (not isinstance(component, dict) or component.get('allocationComplete') is not True or type(component.get('missingAllocationIntervals')) is not int
                    or component['missingAllocationIntervals'] != 0):
                raise ValueError('Missing owned render-work component allocation intervals')
            fields = (('cpu', True), ('exclusiveCpu', True), ('allocatedBytes', False), ('exclusiveAllocatedBytes', False), ('calls', False))
            component_summaries[stage] = {field: verify_work_stats(component.get(field),
                (row[4 + stage_index * 5 + offset] for row in rows), time) for offset, (field, time) in enumerate(fields)}
        measured = {field: verify_work_stats(combined.get(field), (row[column] for row in rows), time)
                    for field, column, time in (('cpu', 1, True), ('allocatedBytes', 2, False), ('calls', 3, False))}
        if any(not isinstance(work.get(key), str) or not work[key] for key in ('semantics', 'limits')):
            raise ValueError('Owned render-work measurement semantics and limits are required')
        contract = {'schemaVersion': 1, 'scope': WORK_SCOPE, 'completeOwnedEntrypoints': True,
                    'warmupWorldFrames': warmup, 'frameColumns': list(WORK_COLUMNS),
                    'semanticsSha256': hashlib.sha256(work['semantics'].encode('utf-8')).hexdigest(),
                    'limitsSha256': hashlib.sha256(work['limits'].encode('utf-8')).hexdigest()}
        if 'contract' in result and result['contract'] != contract:
            raise ValueError('Owned render-work instrumentation scope differs across phases')
        result['contract'] = contract
        encoded = json.dumps({'columns': WORK_COLUMNS, 'rows': rows}, separators=(',', ':'), allow_nan=False).encode('utf-8')
        abi_summary = {'verifiedComplete': True, 'frameBoundary': WORK_FRAME_BOUNDARY,
                       'frameSetupPresent': setup, 'frameSetupState': abi['frameSetupState'],
                       'rendererClassSha256': fingerprint, 'queuedCallbacks': dict(callbacks), 'packedMethods': list(PACKED_METHODS)}
        if result['phases'] and next(iter(result['phases'].values()))['abi'] != abi_summary:
            raise ValueError('Owned render-work ABI identity differs within one release process')
        alignment_keys = (*required, 'nestedDistinctSpans', 'discardedNonWorldFrames', 'discardedNonWorldCpuNs')
        result['phases'][name] = {'samples': samples, 'completedWorldFrames': completed, 'combined': measured,
                                 'components': component_summaries, 'alignment': {key: alignment[key] for key in alignment_keys}, 'abi': abi_summary,
                                 'frameLedgerSha256': hashlib.sha256(encoded).hexdigest()}
    return result


def finite_position(value, label):
    if (not isinstance(value, dict) or set(value) != {'x', 'y', 'z'}
            or any(type(v) not in (int, float) or not math.isfinite(v) for v in value.values())):
        raise ValueError(f'Benchmark {label} must be a complete finite position')
    return dict(value)


def simulation_camera_samples(samples, route):
    """Keep the simulation inputs; raw interpolated render positions remain diagnostics."""
    if (not isinstance(route, dict) or any(type(route.get(key)) not in (int, float)
            or not math.isfinite(route[key]) for key in ('x', 'z', 'dx', 'dz', 'length'))
            or route['length'] != 512
            or not math.isclose(math.hypot(route['dx'], route['dz']), 1, rel_tol=0, abs_tol=1e-12)):
        raise ValueError('Benchmark camera needs a complete finite route')
    result = []
    for sample in samples:
        tick = sample['tick']; simulation_tick = sample.get('simulationTick')
        distance = sample.get('distance')
        if (type(simulation_tick) is not int or simulation_tick != 140 + tick
                or type(distance) not in (int, float) or not math.isfinite(distance)
                or not math.isclose(distance, tick * .8, rel_tol=0, abs_tol=1e-8)):
            raise ValueError('Benchmark simulation camera tick or route distance differs')
        camera = finite_position(sample.get('camera'), 'simulation camera')
        post_eye = finite_position(sample.get('postStepPlayerEye'), 'post-step player eye')
        finite_position(sample.get('rawRenderCamera'), 'raw render camera')
        observation = sample.get('simulationObservation')
        if (not isinstance(observation, dict) or set(observation) != OBSERVATION_KEYS
                or finite_position(observation.get('camera'), 'observation camera') != camera
                or type(observation.get('biome')) is not str or observation['biome'] not in OBSERVATION_BIOMES
                or any(type(observation.get(key)) is not bool for key in ('overworld', 'openSky'))
                or any(type(observation.get(key)) not in (int, float) or not math.isfinite(observation[key])
                       for key in ('dayFraction', 'rain', 'thunder', 'terrainHeight', 'renderDistance'))
                or not 0 <= observation['dayFraction'] < 1
                or not 0 <= observation['rain'] <= 1 or not 0 <= observation['thunder'] <= 1
                or observation['renderDistance'] <= 0):
            raise ValueError('Benchmark simulation Observation is missing, invalid or disagrees with its camera')
        # Production END_CLIENT_TICK runs before the QA driver moves the player.
        # The observation therefore uses the preceding route position, not the
        # post-step eye or an interpolated position from the last rendered frame.
        for axis, direction in (('x', 'dx'), ('z', 'dz')):
            if (not math.isclose(post_eye[axis], route[axis] + route[direction] * distance, rel_tol=0, abs_tol=1e-8)
                    or not math.isclose(camera[axis], post_eye[axis] - route[direction] * .8, rel_tol=0, abs_tol=1e-8)):
                raise ValueError('Benchmark simulation camera does not match the actual one-step-lag route pose')
        if not math.isclose(camera['y'], post_eye['y'], rel_tol=0, abs_tol=1e-8):
            raise ValueError('Benchmark simulation and post-step player eye heights differ')
        result.append({'tick': tick, 'simulationTick': simulation_tick, 'distance': distance,
                       'camera': camera, 'postStepPlayerEye': post_eye,
                       'simulationObservation': dict(observation)})
    return result


def benchmark_scene_controls(report):
    mode = report.get('sourceSceneWarmupMode')
    if mode is None:
        if ('simulationCameraPolicy' in report or 'terrainReadinessPolicy' in report
                or any('benchmarkControls' in phase for phase in report['timingPasses'])):
            raise ValueError('Benchmark scene controls lack an explicit source warmup mode')
        return None
    if mode not in (BENCHMARK_SCENE_MODE, BENCHMARK_SCENE_MODE_V4) or report.get('timingOnly') is not True:
        raise ValueError('Unsupported benchmark scene warmup mode; v1/v2 records remain confounded or terrain-unverified diagnostics')
    if report.get('simulationCameraPolicy') != SIMULATION_CAMERA_POLICY:
        raise ValueError('Benchmark simulation camera policy is missing or unsupported')
    if report.get('terrainReadinessPolicy') != TERRAIN_READINESS_POLICY:
        raise ValueError('Terrain readiness policy is missing or unsupported')
    result = {}
    variant = None
    if mode == BENCHMARK_SCENE_MODE_V4:
        phases = report.get('timingPasses', [])
        if phases and isinstance(phases[0], dict):
            variant = phases[0].get('benchmarkControls', {}).get('identity', {}).get('sceneResetVariant')
    validate_scene_reset_report(report, requested=mode == BENCHMARK_SCENE_MODE_V4, mode='timing', expected_variant=variant)
    expected = {'mode': mode, 'sceneSeed': 0x4f76657268656164, 'environmentSeed': 0x4f76657268656164,
                'warmupTicks': 140, 'routeTicks': 640, 'startCallbacks': 1, 'stopCallbacks': 1,
                'simulationCameraPolicy': SIMULATION_CAMERA_POLICY,
                'terrainReadinessPolicy': TERRAIN_READINESS_POLICY}
    if mode == BENCHMARK_SCENE_MODE_V4:
        expected.update(sceneResetMode=BENCHMARK_SCENE_MODE_V4, sceneResetVariant=variant)
    camera_expected = {'policy': SIMULATION_CAMERA_POLICY, 'simulationTicks': 780,
                       'positionSubstitutions': 780, 'returnedObservations': 780,
                       'completedTicks': 780, 'invariantViolations': 0, 'stopped': True}
    client_fingerprint = None
    def counts(value):
        if not isinstance(value, dict) or set(value) != BENCHMARK_COUNT_KEYS or any(type(v) is not int or v < 0 for v in value.values()):
            raise ValueError('Incomplete benchmark population/cloud count evidence')
        return dict(value)
    for phase in report['timingPasses']:
        if type(phase.get('clientTicks')) is not int or phase['clientTicks'] != 640 or phase.get('routeDistanceBlocks') != 512:
            raise ValueError('Benchmark phase contains an incomplete route or extra live ticks')
        control = phase.get('benchmarkControls', {})
        if not isinstance(control, dict):
            raise ValueError('Benchmark controls must contain complete scene and camera evidence')
        identity = control.get('identity', {})
        if identity != expected or any(type(identity[k]) is not type(v) for k, v in expected.items()):
            raise ValueError('Benchmark scene seed, live ticks or callback balance differs')
        camera = control.get('camera')
        if (camera != camera_expected or not isinstance(camera, dict)
                or any(type(camera[k]) is not type(v) for k, v in camera_expected.items())):
            raise ValueError('Benchmark simulation camera hook/tick completion evidence differs')
        abi = control.get('cameraAbi')
        if (not isinstance(abi, dict) or set(abi) != set(SIMULATION_CAMERA_ABI) | {'overheadClientClassSha256'}
                or any(abi.get(k) != v or type(abi.get(k)) is not type(v) for k, v in SIMULATION_CAMERA_ABI.items())):
            raise ValueError('Benchmark simulation camera ABI inventory is incomplete or unsupported')
        fingerprint = abi['overheadClientClassSha256']
        if (not isinstance(fingerprint, str) or len(fingerprint) != 64
                or any(c not in '0123456789abcdef' for c in fingerprint)
                or client_fingerprint is not None and fingerprint != client_fingerprint):
            raise ValueError('Benchmark simulation camera ABI fingerprint is invalid or changes within one release')
        client_fingerprint = fingerprint
        key = phase.get('name')
        if not isinstance(key, str) or not key or key in result:
            raise ValueError('Benchmark phases need unique names')
        if phase.get('view') not in ('surface', 'underwater') or type(phase.get('effectsEnabled')) is not bool:
            raise ValueError('Benchmark phase view or effects-enabled control is invalid')
        state = {'identity': expected, 'view': phase['view'], 'effectsEnabled': phase['effectsEnabled'],
                 'camera': dict(camera), 'cameraAbi': dict(SIMULATION_CAMERA_ABI)}
        for label, age in (('reset', 0), ('start', 140), ('end', 780)):
            point = control.get(label, {})
            time = point.get('sceneTimeSeconds', -1)
            if (type(point.get('ageTicks')) is not int or type(point.get('environmentTicks')) is not int
                    or point['ageTicks'] != age or point['environmentTicks'] != age
                    or type(time) not in (float, int) or not math.isfinite(time) or abs(time - age * .05) > 1e-8):
                raise ValueError('Benchmark scene clock differs from its exact live tick boundary')
            state[label] = {k: point[k] for k in ('ageTicks', 'environmentTicks', 'sceneTimeSeconds')}
            state[label]['counts'] = counts(point.get('counts', {}))
            if mode == BENCHMARK_SCENE_MODE_V4:
                state[label].update(sceneResetMode=point['sceneResetMode'], sceneResetVariant=point['sceneResetVariant'])
                state[label]['satelliteCounts'] = dict(point['satelliteCounts'])
        samples = phase.get('samples', [])
        if (not isinstance(samples, list) or len(samples) != 160
                or any(not isinstance(s, dict) or type(s.get('tick')) is not int for s in samples)
                or [s.get('tick') for s in samples] != list(range(4, 641, 4))):
            raise ValueError('Benchmark count samples do not cover640 contiguous live route ticks')
        state['sampleCounts'] = [counts(s.get('benchmarkSceneCounts', {})) for s in samples]
        if mode == BENCHMARK_SCENE_MODE_V4:
            state['satelliteSampleCounts'] = [dict(s['benchmarkSatelliteCounts']) for s in samples]
        state['cameraSamples'] = simulation_camera_samples(samples, report['route'])
        state['terrainReadiness'] = validate_phase_readiness(phase, report['route'])
        result[key] = state
    return result


def scene_control_identity(phases, *, known_variant_migration=False):
    """Drop only measured counts, retaining every phase/seed/clock and simulation input."""
    return {name: {key: ({k: v for k, v in value.items() if k not in ('counts', 'satelliteCounts')
                            and not (known_variant_migration and k == 'sceneResetVariant')}
                         if key in ('reset', 'start', 'end', 'identity') else value)
                   for key, value in phase.items() if key not in ('sampleCounts', 'satelliteSampleCounts')} for name, phase in phases.items()}


def content_count_identity(phases):
    return {name: {**{label: {k: phase[label][k] for k in ('counts', 'satelliteCounts') if k in phase[label]}
                          for label in ('reset', 'start', 'end')},
                   **{k: phase[k] for k in ('sampleCounts', 'satelliteSampleCounts') if k in phase}}
            for name, phase in phases.items()}


def count_distributions(phases):
    result = {}
    for name, phase in phases.items():
        distributions = {}
        for key in sorted(BENCHMARK_COUNT_KEYS):
            values = sorted(sample[key] for sample in phase['sampleCounts'])
            distributions[key] = {'minimum': values[0], 'p10': values[len(values) // 10],
                                  'median': values[len(values) // 2], 'p95': values[math.ceil(len(values) * .95) - 1],
                                  'maximum': values[-1], 'mean': statistics.mean(values)}
        result[name] = {'samples': len(phase['sampleCounts']), 'counts': distributions}
        if 'satelliteSampleCounts' in phase:
            samples = phase['satelliteSampleCounts']
            if not samples[0]['available']:
                result[name]['satelliteCounts'] = dict(samples[0])
            else:
                measured = {}
                for key in ('passes', 'lights', 'trainPasses', 'singlePasses'):
                    values = sorted(sample[key] for sample in samples)
                    measured[key] = {'minimum': values[0], 'p10': values[len(values) // 10],
                        'median': values[len(values) // 2], 'p95': values[math.ceil(len(values) * .95) - 1],
                        'maximum': values[-1], 'mean': statistics.mean(values)}
                result[name]['satelliteCounts'] = {'available': True, 'samples': len(samples), 'counts': measured}
    return result


def regression_expanded_settings(before, after):
    """Reviewed book/owner and optional ConfigStore satellite-key migrations only."""
    actual, normalized, applied = {}, {}, {}
    satellite_keys = {'satellites', 'satelliteTrains'}
    satellite_migration = any(isinstance(r.get('expandedSettings'), dict)
        and satellite_keys.intersection(r['expandedSettings']) for r in (before, after))
    if satellite_migration and any(r.get('sourceSceneWarmupMode') != BENCHMARK_SCENE_MODE_V4 for r in (before, after)):
        raise ValueError('Satellite setting migration requires the explicit v4 reset protocol on both reports')
    for label, report in (('before', before), ('after', after)):
        value = report.get('expandedSettings')
        if (not isinstance(value, dict) or not LEGACY_EXPANDED_KEYS <= set(value)
                or set(value) - LEGACY_EXPANDED_KEYS - {'bookGlyphs', 'atmosphereOwner'} - satellite_keys):
            raise ValueError('Full-production regression requires all 19 legacy expanded settings and only reviewed migration keys')
        if any(type(value[k]) is not bool for k in LEGACY_EXPANDED_KEYS - {'depthWaterStrength'}):
            raise ValueError('Expanded effect settings must be actual booleans')
        strength = value['depthWaterStrength']
        if type(strength) not in (int, float) or not math.isfinite(strength) or not 0 <= strength <= 1:
            raise ValueError('Expanded depth-water strength must be finite and within 0..1')
        actual[label] = dict(value); normalized[label] = dict(value); applied[label] = {}
        for key, fallback in (('bookGlyphs', value['biomeMotes']), ('atmosphereOwner', 'AUTO')):
            if key not in value:
                normalized[label][key] = fallback; applied[label][key] = fallback
        if type(normalized[label]['bookGlyphs']) is not bool or normalized[label]['atmosphereOwner'] not in ('AUTO', 'SHADER', 'OVERHEAD'):
            raise ValueError('Invalid book-glyph or atmosphere-owner setting')
        if satellite_migration:
            for key, selector in (('satellites', 'aircraft'), ('satelliteTrains', 'contrails')):
                if key not in value:
                    source = report.get('settings', {}).get(selector)
                    if type(source) is not bool:
                        raise ValueError('Satellite migration requires that report actual boolean aircraft/contrails preferences')
                    normalized[label][key] = source; applied[label][key] = source
                if type(normalized[label][key]) is not bool:
                    raise ValueError('Satellite preferences must be actual booleans')
    if normalized['before'] != normalized['after']:
        raise ValueError('Expanded production settings differ after the reviewed constructor migration')
    result = {'actual': actual, 'appliedNormalizations': applied, 'normalized': normalized['before'],
            'contract': 'All 19 legacy keys retained; missing bookGlyphs inherits that report biomeMotes; missing atmosphereOwner becomes AUTO. No other differences allowed.'}
    if satellite_migration:
        result['newFeatureKeysPresentInOriginalReports'] = {label: {k: k in value for k in sorted(satellite_keys)} for label, value in actual.items()}
        result['legacySatelliteSupportClaimed'] = False
        result['contract'] += ' Reviewed ConfigStore migration: only missing satellites inherits that report settings.aircraft; only missing satelliteTrains inherits settings.contrails. Actual original keys remain recorded; normalization does not claim older production supported satellites.'
    return result


def controlled_timing_windows(report):
    result = {}
    viewport = None
    for phase in report['timingPasses']:
        windows = {}
        for boundary in ('windowAtStart', 'windowAtEnd'):
            window = phase.get(boundary, {})
            if not isinstance(window, dict) or any(key not in window for key in WINDOW_IDENTITY_KEYS):
                raise ValueError('Controlled benchmarks require complete raw timing-window identity')
            value = {key: window[key] for key in WINDOW_IDENTITY_KEYS}
            flags = ('qaThrottleOverride', 'vsync', 'iconified', 'focused', 'exclusiveFullscreen', 'sdlHidden',
                     'sdlMinimized', 'sdlInputFocus', 'presentationEligible')
            if (any(type(value[key]) is not bool for key in flags) or value['qaThrottleOverride'] is not True
                    or value['presentationEligible'] is not True or value['vsync'] is not False
                    or value['iconified'] or value['sdlHidden'] or value['sdlMinimized']
                    or value['exclusiveFullscreen'] and not value['focused']
                    or value['configuredFpsLimit'] != 260 or value['effectiveFpsLimit'] != 260
                    or any(type(value[key]) is not int for key in ('configuredFpsLimit', 'effectiveFpsLimit'))
                    or any(type(value[key]) is not int or value[key] <= 0 for key in ('framebufferWidth', 'framebufferHeight'))
                    or any(not isinstance(value[key], str) or not value[key] for key in ('throttleReason', 'inactivityMode'))
                    or not isinstance(value['sdlWindowFlags'], str) or not value['sdlWindowFlags'].isascii()
                    or not value['sdlWindowFlags'].isdigit() or len(value['sdlWindowFlags']) > 20
                    or int(value['sdlWindowFlags']) > (1 << 64) - 1):
                raise ValueError('Controlled benchmarks require eligible uncapped native timing windows')
            actual_viewport = value['framebufferWidth'], value['framebufferHeight']
            if viewport is None:
                viewport = actual_viewport
            elif actual_viewport != viewport:
                raise ValueError('Controlled benchmark framebuffer dimensions must remain fixed across all phase boundaries')
            windows[boundary] = value
        if phase.get('performanceValid') is not True:
            raise ValueError('Invalid native timing window')
        result[phase['name']] = windows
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


def compare(before, after, comparison_kind='pure-optimization'):
    if comparison_kind not in COMPARISON_KINDS:
        raise ValueError('Unknown ocean comparison kind')
    regression = comparison_kind == 'full-production-regression'
    route_identity = canonical_route_identity(before)
    if before['route'] != after.get('route') or route_identity != canonical_route_identity(after):
        raise ValueError('Complete route identity differs; these are not matching before/after traversals')
    if not before.get('uncappedRequested') or not after.get('uncappedRequested'):
        raise ValueError('Both reports must request uncapped timing with VSync disabled')
    for key in ('settings',):
        if before[key] != after[key]:
            raise ValueError(f'Production default settings differ: {key}')
    if not regression:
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
    if before_scene is not None and after_scene is not None and before.get('sourceSceneWarmupMode') != after.get('sourceSceneWarmupMode'):
        raise ValueError('Benchmark reset mode differs; v3 and v4 runs cannot be compared or relabeled')
    expanded_migration = window_identity = None
    if regression:
        if not before_scene or not after_scene:
            raise ValueError('Full-production regression requires controlled benchmark scene evidence; legacy records cannot be upgraded')
        if (before.get('uncappedRequested') is not True or after.get('uncappedRequested') is not True
                or json.dumps(before['settings'], sort_keys=True, allow_nan=False) != json.dumps(after['settings'], sort_keys=True, allow_nan=False)):
            raise ValueError('Full-production regression requires exact settings and actual uncapped opt-in flags')
        migration = before.get('sourceSceneWarmupMode') == BENCHMARK_SCENE_MODE_V4
        if list(before_scene) != list(after_scene) or scene_control_identity(before_scene, known_variant_migration=migration) != scene_control_identity(after_scene, known_variant_migration=migration):
            raise ValueError('Benchmark scene identity, phases, clocks or simulation Observation/pose sequences differ; only measured content counts may differ')
        expanded_migration = regression_expanded_settings(before, after)
    else:
        if before_scene != after_scene:
            raise ValueError('Benchmark scene controls or population/cloud count sequence differ; pure-optimization comparison requires matching content')
        if before_scene is not None and before.get('expandedSettings') != after.get('expandedSettings'):
            raise ValueError('Controlled pure-optimization expanded settings must match exactly; migrations require explicit regression mode')
    if before_scene is not None and after_scene is not None:
        window_identity = controlled_timing_windows(before)
        if window_identity != controlled_timing_windows(after):
            raise ValueError('Native timing-window identity differs across the production comparison')
    content_changed = content_count_identity(before_scene) != content_count_identity(after_scene) if before_scene is not None and after_scene is not None else None
    scene_evidence = ({'matched': True, 'phases': before_scene} if before_scene is not None else {
        'matched': False, 'scope': 'Historical preliminary reports did not control ambient RNG or phase age; not retroactively certified'})
    if regression:
        scene_evidence = {'identityAndClocksMatched': True, 'contentCountsRequiredToMatch': False,
                          'phaseOrder': list(before_scene),
                          'beforePhases': before_scene, 'afterPhases': after_scene,
                          'countDistributions': {'before': count_distributions(before_scene), 'after': count_distributions(after_scene)},
                          'countDistributionScope': '160 four-tick samples per phase; p10 floor index, upper median, nearest-rank p95; reset/start/end counts retained separately.'}
    before_work, after_work = render_work_evidence(before), render_work_evidence(after)
    if (before_work is None) != (after_work is None):
        raise ValueError('Mixed complete owned render-work and legacy extraction-only instrumentation')
    if before_work is not None and before_work['contract'] != after_work['contract']:
        raise ValueError('Owned render-work instrumentation scope differs across releases')
    complete_work = before_work is not None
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
        'comparisonKind': comparison_kind,
        'contentChanged': content_changed,
        'contentChangedScope': 'Measured population/cloud/quad counts only; equal counts do not establish equal artwork or appearance.',
        'appearancePreservingOptimizationTargetsApplicable': not regression and before_scene is not None and complete_work,
        'routeSha256': route_identity,
        'reportedRouteHashes': {'before': before.get('routeSha256'), 'after': after.get('routeSha256')},
        'routeIdentityMethod': 'Complete parsed route objects must match, including every terrain sample; SHA256 uses recursively sorted keys and compact UTF-8 JSON. Original reports remain unchanged.',
        'baselineJarSha256': before['runtimeIdentity']['evidenceJarSha256'],
        'candidateJarSha256': after['runtimeIdentity']['evidenceJarSha256'],
        'dependencyVersions': dependencies,
        'dependencyOrigins': before_origins,
        'qaHarness': {key: before_harness[key] for key in ('scope', 'sourceSha256', 'classSha256', 'runtimeResources')},
        'sourceSceneWarmupMode': before['sourceSceneWarmupMode'] if before_scene is not None else 'legacy_uncontrolled_ambient_rng_and_age',
        'simulationCameraPolicy': SIMULATION_CAMERA_POLICY if before_scene is not None else 'historical_camera_not_controlled',
        'terrainReadinessPolicy': TERRAIN_READINESS_POLICY if before_scene is not None else 'historical_terrain_not_verified',
        'terrainReadinessEvidence': ({'before': {p['name']: copy.deepcopy(p['benchmarkControls']['terrainReadiness']) for p in before['timingPasses']},
                                      'after': {p['name']: copy.deepcopy(p['benchmarkControls']['terrainReadiness']) for p in after['timingPasses']},
                                      'comparisonScope': 'Complete loaded-window identity and no-create query proof must match; polling/wait diagnostics are retained but excluded from scene identity.'}
                                     if before_scene is not None else None),
        'simulationCameraAbiEvidence': ({'before': {p['name']: dict(p['benchmarkControls']['cameraAbi']) for p in before['timingPasses']},
                                        'after': {p['name']: dict(p['benchmarkControls']['cameraAbi']) for p in after['timingPasses']},
                                        'comparisonScope': 'Exact call-site inventory must match; actual production OverheadClient class hashes may change between releases and remain constant within each release.'}
                                       if before_scene is not None else None),
        'benchmarkSceneControls': scene_evidence,
        'scope': 'Median repeated-pass summaries on the same route and runtime. Candidate minus effects-off controls estimates incremental GPU cost; negative or invalid estimates make that view\'s paired GPU budget observation unusable. Percentile subtraction is not a measured distribution of per-frame incremental GPU cost, and partial timestamp coverage does not certify every frame. This early milestone does not certify the full compatibility/performance release gates.',
        'views': {},
        'coverageBefore': before.get('coverageAcceptance', {'status': 'not_collected_timing_only'}),
        'coverageAfter': after.get('coverageAcceptance', {'status': 'not_collected_timing_only'}),
        'newPopulationCapsAllowedWithinMeasuredBudget': True,
        'finalFiveInterleavedReleaseGate': 'not established by separate early baseline/candidate reports',
        'nativeVideos': {'before': before.get('nativeGameplayVideos', []), 'after': after.get('nativeGameplayVideos', [])},
        'recognizableAnimalReview': {'status': 'required', 'minimumIdentifiableUnderwaterFraction': .8,
                                    'method': 'Review the same 16 predetermined midpoint frames from each unedited underwater route; count identifiable fish bodies or jelly bell/tentacle structure, not halo-only pixels'},
    }
    result['ownedRenderWorkInstrumentation'] = ({'status': 'complete_owned_entrypoints', 'contract': before_work['contract'],
        'beforePhases': before_work['phases'], 'afterPhases': after_work['phases'],
        'limits': 'Elapsed Java-thread spans and Java allocated bytes for owned setup/extraction/submission/callback/emission code. External dispatcher setup, GPU/native allocations, simulation and GUI are excluded. Ledger hashes bind validated original rows; rows remain in the source reports.'}
        if complete_work else {'status': 'legacy_extraction_only_diagnostic',
            'limits': 'Only historical inner SceneGeometry.extract metrics are available. Combined owned-work CPU/allocation budgets and25/50 optimization gates are not established.'})
    result['extractionOnlyMetricsScope'] = 'Existing geometryExtraction/geometryAllocated metrics retain their inner-extract meaning; they do not certify complete owned frame work.'
    if before.get('sourceSceneWarmupMode') == BENCHMARK_SCENE_MODE_V4:
        result['contentChangedScope'] += ' V4 also retains satellite-count availability; unavailable legacy counters are never measured zeros.'
        variants = {label: next(iter(phases.values()))['identity']['sceneResetVariant']
                    for label, phases in (('before', before_scene), ('after', after_scene))}
        result['sceneResetProtocol'] = {'mode': BENCHMARK_SCENE_MODE_V4,
            'variants': variants, 'selectedFinalFieldCounts': {k: SCENE_RESET_VARIANTS[v] for k, v in variants.items()},
            'sameExecutedHarnessRequired': True,
            'scope': 'Known reset shape tags are preserved. Full-production regression may compare legacy-eight and satellite-pair shapes; pure optimization requires identical variants and all measured content.'}
    if regression:
        result['scope'] += ' Explicit whole-production art comparison: measured content counts may differ. This mode does not evaluate the appearance-preserving 25 percent extraction or 50 percent allocation targets.'
        result['expandedSettingsMigration'] = expanded_migration
    if window_identity is not None:
        result['timingWindowIdentity'] = {'matched': True, 'phases': window_identity,
                                          'ignoredMeasurementFields': ['capturedNanoTime', 'nativeFramePacing']}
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
        if complete_work:
            work_reports = {'before': before_work, 'after': after_work}
            def work_metric(label, phases, path):
                return statistics.median(nested(work_reports[label]['phases'][phase['name']]['combined'], path) for phase in phases)
            for name, path in (('ownedFrameCpuMeanMs', ('cpu', 'meanMs')), ('ownedFrameCpuP95Ms', ('cpu', 'p95Ms')),
                               ('ownedFrameAllocatedMeanBytes', ('allocatedBytes', 'mean'))):
                compared[name] = change(work_metric('before', groups['before'][1], path), work_metric('after', groups['after'][1], path))
        incremental = {}
        for label, (controls, active) in groups.items():
            incremental[label] = {
                'gpuMeanDifferenceMs': median_metric(active, metrics['worldGpuMeanMs']) - median_metric(controls, metrics['worldGpuMeanMs']),
                'gpuP95DifferenceEstimateMs': median_metric(active, metrics['worldGpuP95Ms']) - median_metric(controls, metrics['worldGpuP95Ms']),
                'geometryMeanDifferenceMs': median_metric(active, metrics['geometryExtractionMeanMs']) - median_metric(controls, metrics['geometryExtractionMeanMs']),
            }
            usable, reason = gpu_mean_estimate_validity(active, controls, incremental[label]['gpuMeanDifferenceMs'])
            incremental[label]['gpuMeanEstimateUsable'] = usable
            incremental[label]['gpuMeanEstimateReason'] = reason
            if complete_work:
                incremental[label]['ownedFrameCpuMeanDifferenceMs'] = work_metric(label, active, ('cpu', 'meanMs')) - work_metric(label, controls, ('cpu', 'meanMs'))
        candidate = groups['after'][1]
        gpu_estimates_usable = all(value['gpuMeanEstimateUsable'] for value in incremental.values())
        compared['earlyBudgetObservations'] = {
            'fullSimulationP95AtMost1Ms': compared['fullSimulationP95Ms']['after'] <= 1,
            'incrementalGpuMeanAtMostHalfMs': gpu_estimates_usable and incremental['after']['gpuMeanDifferenceMs'] <= .5,
            'incrementalGpuMeanEstimatesUsable': gpu_estimates_usable,
            'incrementalGpuMeanUnusableReasons': {label: value['gpuMeanEstimateReason'] for label, value in incremental.items()
                                                if not value['gpuMeanEstimateUsable']},
            'allOceanQuadsRetained': all(phase.get('allOceanQuadsRetainedInEnvironment') for phase in candidate),
        }
        if complete_work:
            compared['earlyBudgetObservations']['ownedFrameCpuP95AtMostHalfMs'] = compared['ownedFrameCpuP95Ms']['after'] <= .5
        if regression:
            compared['earlyBudgetObservations']['worldFrameP95NoHigher'] = (
                compared['worldFrameIntervalP95Ms']['after'] <= compared['worldFrameIntervalP95Ms']['before'])
        else:
            compared['earlyBudgetObservations']['worldFrameP95NoMoreThan5PercentHigher'] = compared['worldFrameIntervalP95Ms']['after'] <= compared['worldFrameIntervalP95Ms']['before'] * 1.05
            if result['appearancePreservingOptimizationTargetsApplicable']:
                compared['earlyBudgetObservations'].update({
                    'ownedFrameAllocationMeanReducedAtLeast50Percent': reduced_by(compared['ownedFrameAllocatedMeanBytes'], 50),
                    'ownedFrameCpuMeanReducedAtLeast25Percent': reduced_by(compared['ownedFrameCpuMeanMs'], 25)})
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
    parser.add_argument('--comparison-kind', choices=COMPARISON_KINDS, default='pure-optimization')
    args = parser.parse_args()
    before, after = read(args.before), read(args.after)
    result = compare(before, after, args.comparison_kind)
    result['recognizableAnimalReview']['beforeFrames'] = review_frames(before)
    result['recognizableAnimalReview']['afterFrames'] = review_frames(after)
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(json.dumps(result, indent=2) + '\n', encoding='utf-8')
    print(json.dumps({'report': str(args.output), 'status': result['status'], 'comparisonKind': result['comparisonKind'],
                      'baselineJarSha256': result['baselineJarSha256'], 'candidateJarSha256': result['candidateJarSha256']}, indent=2))


if __name__ == '__main__':
    main()
