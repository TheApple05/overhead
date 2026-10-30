"""Strict real-tick satellite evidence; geometry, native pixels and lifecycle stay distinct."""
from __future__ import annotations

import hashlib
import json
import math
from pathlib import Path
import re

from early_ocean_pixels import evidence_path, png_dimensions
from inspect_gameplay_media import inspect_file

POLICY = 'natural-satellite-station-v1'
STATUS = 'natural_satellite_capture_completed_requires_visual_review'
FRAME_BINDING = 'latest-completed-world-return-no-GPU-fence-claim'
READINESS_POLICY = 'stable-native-satellite-camera-before-recording-v1'
SCENE_DEFAULTS = {'birds': True, 'contrails': True, 'aircraft': True, 'meteors': True,
    'activity': 1.0, 'birdDensity': 1.0, 'contrailFrequency': 1.0,
    'rareFrequency': 1.0, 'soundVolume': .12, 'performance': 'BALANCED'}
EXPANDED_DEFAULTS = {name: True for name in ('rainbows', 'meteorShowers', 'auroras',
    'fireflies', 'butterflies', 'fallingLeaves', 'biomeMotes', 'weather', 'windSmoke',
    'waterRipples', 'shoreFoam', 'puddles', 'footprints', 'bubblePop', 'depthWaterTint',
    'bioluminescence', 'layeredClouds', 'bookGlyphs', 'satellites', 'satelliteTrains')}
EXPANDED_DEFAULTS.update(lightShafts=False, depthWaterStrength=.35, atmosphereOwner='AUTO')


def require(value, message):
    if not value: raise ValueError('Satellite evidence rejected: ' + message)


def keys(value, expected, label):
    require(isinstance(value, dict) and set(value) == set(expected), label + ' fields differ')


def number(value, low=-1e12, high=1e12):
    return type(value) in (int, float) and math.isfinite(value) and low <= value <= high


def integer(value, low=0, high=10**12):
    return type(value) is int and low <= value <= high


def sha(value):
    return isinstance(value, str) and re.fullmatch('[0-9a-f]{64}', value) is not None


def position(value):
    keys(value, ('x', 'y', 'z'), 'position')
    require(all(number(v) for v in value.values()), 'position is not finite')
    return tuple(value[k] for k in ('x', 'y', 'z'))


def snapshot_passes(passes):
    require(isinstance(passes, list) and len(passes) <= 3, 'unbounded natural pass list')
    points = trains = singles = 0; ids = set()
    for item in passes:
        keys(item, ('id', 'train', 'lights'), 'original satellite pass')
        require(integer(item['id'], -(2**63), 2**63 - 1) and item['id'] not in ids
                and type(item['train']) is bool and isinstance(item['lights'], list), 'invalid/duplicate pass identity')
        ids.add(item['id'])
        count = len(item['lights'])
        require(8 <= count <= 12 if item['train'] else count == 1, 'partial or over-budget train')
        for light in item['lights']:
            keys(light, ('previous', 'position', 'alpha'), 'original satellite light')
            position(light['previous']); position(light['position'])
            require(number(light['alpha'], 0, 1), 'invalid point opacity')
        points += count; trains += int(item['train']); singles += int(not item['train'])
    require(points <= 14 and trains <= 1 and singles <= 2, 'natural population cap exceeded')
    return points, trains, singles


def backend_attestation(value, caps=None):
    """The actual device is authoritative; the LWJGL library string is not a backend probe."""
    keys(value, ('actualDeviceBackendName', 'renderLibrary', 'rawCapabilityBackend',
        'shaderRoute', 'lodProvider', 'nearbyOnly', 'frame', 'accepted'), 'actual backend attestation')
    require(value['actualDeviceBackendName'] == 'OpenGL'
            and isinstance(value['renderLibrary'], str) and len(value['renderLibrary']) <= 256
            and value['renderLibrary'].startswith('LWJGL version ')
            and value['rawCapabilityBackend'] in {'OPENGL', 'OTHER'}
            and value['shaderRoute'] == 'NONE' and value['lodProvider'] == 'NONE'
            and value['nearbyOnly'] is False and integer(value['frame'], 1) and value['accepted'] is True,
            'actual device is not verified ordinary OpenGL or effective route is unavailable')
    if caps is not None:
        require(value['rawCapabilityBackend'] == caps['backend'] and value['frame'] == caps['frame']
                and value['shaderRoute'] == caps['shaderRoute'] and value['lodProvider'] == caps['lodProvider']
                and value['nearbyOnly'] == caps['nearbyOnly'], 'backend attestation differs from raw production capabilities')


def native_capabilities(caps):
    keys(caps, ('frame', 'backend', 'shaderRoute', 'lodProvider', 'depthConvention',
        'extendedDepth', 'nearbyOnly', 'range', 'fallbackReason'), 'finite effective capabilities')
    require(integer(caps['frame'], 1) and caps['backend'] in {'OPENGL', 'OTHER'} and caps['shaderRoute'] == 'NONE'
            and caps['lodProvider'] == 'NONE' and caps['extendedDepth'] is False
            and caps['nearbyOnly'] is False and caps['range'] == 'unrestricted'
            and isinstance(caps['fallbackReason'], str)
            and caps['depthConvention'] in {'FORWARD_NEGATIVE_ONE_TO_ONE', 'FORWARD_ZERO_TO_ONE',
                'REVERSE_NEGATIVE_ONE_TO_ONE', 'REVERSE_ZERO_TO_ONE'}, 'shader/LOD/unavailable route substituted')


def render_state(value):
    keys(value, ('completedWorldFrames', 'startedWorldFrames', 'nativeEmissionReturns',
        'cumulativeNativeVertices', 'nonNativeEmissionReturns', 'mainDepthRoute',
        'capabilities', 'latestProjection', 'frameBinding', 'otherGeometrySha256', 'backendAttestation'), 'actual render state')
    require(value['otherGeometrySha256'] == '' or sha(value['otherGeometrySha256']),
            'invalid other-geometry control identity')
    for name in ('completedWorldFrames', 'startedWorldFrames', 'nativeEmissionReturns',
                 'cumulativeNativeVertices', 'nonNativeEmissionReturns'):
        require(integer(value[name]), 'invalid cumulative render counter')
    require(value['completedWorldFrames'] >= 2
            and 0 <= value['startedWorldFrames'] - value['completedWorldFrames'] <= 1
            and value['nonNativeEmissionReturns'] == 0
            and value['cumulativeNativeVertices'] % 3 == 0
            and value['mainDepthRoute'] == 'NATIVE' and value['frameBinding'] == FRAME_BINDING,
            'native main-frame binding/return ledger differs')
    caps = value['capabilities']
    native_capabilities(caps)
    backend_attestation(value['backendAttestation'], caps)
    projection = value['latestProjection']
    keys(projection, ('camera', 'cameraSha256', 'projectionSha256', 'logicalPoints',
        'projectedPoints', 'points', 'sourceSceneTimeSeconds', 'sourceSatelliteSha256'), 'completed-frame projection')
    position(projection['camera'])
    require(all(sha(projection[k]) for k in ('cameraSha256', 'projectionSha256', 'sourceSatelliteSha256'))
            and integer(projection['logicalPoints'], 0, 14)
            and integer(projection['projectedPoints'], 0, projection['logicalPoints'])
            and isinstance(projection['points'], list) and len(projection['points']) == projection['projectedPoints']
            and number(projection['sourceSceneTimeSeconds'], 0), 'projection identity/counts differ')
    seen = set()
    for point in projection['points']:
        keys(point, ('passId', 'member', 'x', 'y', 'haloRadiusPixels'), 'projected point')
        identity = (point['passId'], point['member'])
        require(integer(point['passId'], -(2**63), 2**63 - 1) and integer(point['member'], 0, 11)
                and identity not in seen and number(point['x'], 0, 1920) and number(point['y'], 0, 1080)
                and number(point['haloRadiusPixels'], 0, 4096), 'invalid/duplicate projected point')
        seen.add(identity)
    return projection


def window(value):
    keys(value, ('width', 'height', 'iconified', 'presentationEligible', 'vsync', 'configuredFpsLimit'), 'native window')
    require(type(value['width']) is int and value['width'] == 1920 and type(value['height']) is int and value['height'] == 1080
            and value['iconified'] is False and value['presentationEligible'] is True
            and value['vsync'] is False and value['configuredFpsLimit'] == 60, 'hidden/resized/ineligible capture window')


def readiness(value, capture, first_row):
    keys(value, ('policy', 'requiredStableTicks', 'maxDistinctProductionTicks', 'maxPolls', 'polls',
        'distinctProductionTicks', 'productionTickSpan', 'consecutiveStableTicks', 'ready',
        'observations', 'nativeCameraWritten', 'sourceClockReset'), 'native startup readiness')
    require(value['policy'] == READINESS_POLICY and value['requiredStableTicks'] == 10
            and value['maxDistinctProductionTicks'] == 200 and value['maxPolls'] == 400
            and integer(value['polls'], 10, 400) and integer(value['distinctProductionTicks'], 10, 200)
            and integer(value['productionTickSpan'], 9, 200) and value['consecutiveStableTicks'] == 10
            and value['ready'] is True and value['nativeCameraWritten'] is False and value['sourceClockReset'] is False
            and isinstance(value['observations'], list) and len(value['observations']) == value['polls'],
            'readiness omitted startup observations, changed bounds or wrote camera/source clock')
    previous = None; first_time = None; distinct = 0; candidates = []
    last_distinct_time = None; last_distinct_frame = -1; last_signature = None; streak = 0
    reasons = {'native_frame_pending', 'window_invalid', 'eye_mismatch', 'duplicate_tick',
        'inputs_changed', 'production_tick_gap', 'frame_not_advanced', 'stable'}
    for poll, obs in enumerate(value['observations'], 1):
        keys(obs, ('poll', 'productionTimeSeconds', 'completedWorldFrames', 'nativeReady', 'cameraSha256',
            'projectionSha256', 'projectionSceneTimeSeconds', 'projectionCamera', 'playerEye', 'renderCamera', 'window',
            'distinctProductionTick', 'advancingCompletedFrame', 'consecutiveProductionTick', 'stableInputs',
            'qualifying', 'consecutiveStableTicks', 'reason'), 'startup observation')
        require(type(obs['poll']) is int and obs['poll'] == poll and number(obs['productionTimeSeconds'], 0)
                and integer(obs['completedWorldFrames']) and integer(obs['consecutiveStableTicks'], 0, 10)
                and obs['reason'] in reasons
                and all(type(obs[k]) is bool for k in ('nativeReady', 'distinctProductionTick',
                    'advancingCompletedFrame', 'consecutiveProductionTick', 'stableInputs', 'qualifying')),
                'startup clock/frame/flags are invalid')
        time = obs['productionTimeSeconds']
        if first_time is None: first_time = time
        require(last_distinct_time is None or time >= last_distinct_time, 'production clock reversed during readiness')
        is_distinct = last_distinct_time is None or time != last_distinct_time
        require(obs['distinctProductionTick'] is is_distinct, 'startup reused a production tick as distinct')
        distinct += is_distinct
        eye, camera = position(obs['playerEye']), position(obs['renderCamera'])
        keys(obs['window'], ('width', 'height', 'iconified', 'presentationEligible', 'vsync', 'configuredFpsLimit'), 'startup native window')
        require(integer(obs['window']['width'], 0, 16384) and integer(obs['window']['height'], 0, 16384)
                and all(type(obs['window'][k]) is bool for k in ('iconified', 'presentationEligible', 'vsync'))
                and integer(obs['window']['configuredFpsLimit'], 0, 1000), 'startup window fields are invalid')
        available = bool(obs['projectionCamera'])
        if available:
            require(sha(obs['cameraSha256']) and sha(obs['projectionSha256'])
                    and number(obs['projectionSceneTimeSeconds'], 0, time + 1e-8), 'startup projection lacks an actual source/frame identity')
            position(obs['projectionCamera'])
        else:
            require(obs['cameraSha256'] == obs['projectionSha256'] == ''
                    and obs['projectionSceneTimeSeconds'] == 0 and obs['projectionCamera'] == {},
                    'pending startup projection claims native camera data')
        win = obs['window']
        window_valid = (win['presentationEligible'] is True and win['iconified'] is False
            and win['width'] == 1920 and win['height'] == 1080 and win['vsync'] is False and win['configuredFpsLimit'] == 60)
        eye_match = (math.dist(eye, camera) < 1e-4 and available
            and math.dist(eye, position(obs['projectionCamera'])) < 1e-4)
        valid = obs['nativeReady'] and available and window_valid and eye_match
        signature = (obs['cameraSha256'], obs['projectionSha256'], eye, camera,
            tuple(obs['projectionCamera'].items()), tuple(sorted(win.items()))) if valid else None
        # Map iteration order is not semantic. Java's maps keep stable iteration
        # within one process; compare their original scalar values here.
        if valid: signature = signature[:4] + (position(obs['projectionCamera']), signature[-1])
        stable = valid and signature == last_signature
        advancing = obs['completedWorldFrames'] > last_distinct_frame
        consecutive = last_distinct_time is None or abs(time - last_distinct_time - .05) < 1e-8
        qualifying = is_distinct and advancing and valid
        if not valid or is_distinct and not advancing or not is_distinct and not stable: streak = 0
        elif is_distinct: streak = streak + 1 if consecutive and stable and streak > 0 else 1
        reason = ('native_frame_pending' if not obs['nativeReady'] else 'window_invalid' if not window_valid
            else 'eye_mismatch' if not eye_match else 'duplicate_tick' if not is_distinct
            else 'frame_not_advanced' if not advancing else 'production_tick_gap' if not consecutive
            else 'inputs_changed' if not stable else 'stable')
        require(obs['advancingCompletedFrame'] is advancing and obs['consecutiveProductionTick'] is consecutive
                and obs['stableInputs'] is stable and obs['qualifying'] is qualifying
                and obs['consecutiveStableTicks'] == streak and obs['reason'] == reason,
                'startup observations disagree with their actual tick/frame/input progression')
        if obs['qualifying']:
            require(obs['nativeReady'] is True and is_distinct and obs['advancingCompletedFrame'] is True
                    and math.dist(eye, camera) < 1e-4 and math.dist(position(obs['projectionCamera']), eye) < 1e-4
                    and obs['consecutiveStableTicks'] >= 1, 'a pending, duplicate or stale native observation qualified')
            window(obs['window'])
            count = obs['consecutiveStableTicks']
            if count == 1: candidates = [obs]
            else:
                require(candidates and count == len(candidates) + 1
                        and obs['consecutiveProductionTick'] is True and obs['stableInputs'] is True
                        and abs(time - candidates[-1]['productionTimeSeconds'] - .05) < 1e-8
                        and obs['completedWorldFrames'] > candidates[-1]['completedWorldFrames']
                        and all(obs[k] == candidates[-1][k] for k in ('cameraSha256', 'projectionSha256',
                            'projectionCamera', 'playerEye', 'renderCamera', 'window')),
                        'startup streak skipped a real tick/frame or changed native inputs')
                candidates.append(obs)
        else:
            require(previous is None or obs['consecutiveStableTicks'] <= previous['consecutiveStableTicks'],
                    'nonqualifying startup poll increased readiness streak')
            if obs['consecutiveStableTicks'] == 0: candidates = []
            else:
                require(obs['reason'] == 'duplicate_tick' and previous is not None
                        and obs['consecutiveStableTicks'] == previous['consecutiveStableTicks'],
                        'nonqualifying startup poll retained an invalid streak')
        previous = obs; last_signature = signature
        if is_distinct: last_distinct_time = time; last_distinct_frame = obs['completedWorldFrames']
    require(distinct == value['distinctProductionTicks'] and len(candidates) == 10
            and previous['consecutiveStableTicks'] == 10
            and abs((previous['productionTimeSeconds'] - first_time) / .05 - value['productionTickSpan']) < 1e-6
            and capture['sceneTimeStart'] >= previous['productionTimeSeconds'] - 1e-8
            and first_row['renderState']['completedWorldFrames'] > previous['completedWorldFrames'],
            'readiness bound/capture handoff does not preserve the live production clock')
    projection = first_row['renderState']['latestProjection']
    require(previous['cameraSha256'] == projection['cameraSha256']
            and previous['projectionSha256'] == projection['projectionSha256']
            and math.dist(position(previous['playerEye']), position(first_row['playerEye'])) < 1e-6,
            'recording began with a different camera/projection from native readiness')


def image(root, value):
    path = evidence_path(root, value, '.png')
    require(png_dimensions(path) == (1920, 1080), 'original PNG is not full-resolution1920x1080')
    return path


def runtime_identity(value, expected):
    fields = ('productionJarSha256', 'productionClassesMatched', 'productionClassSha256',
        'qaJarSha256', 'qaSourceSha256', 'qaClassSha256', 'qaSourceFiles', 'qaRuntimeClasses', 'versions', 'modOrigins')
    keys(value, fields, 'selected runtime identity')
    for name in ('productionJarSha256', 'qaJarSha256', 'qaSourceSha256', 'qaClassSha256', 'qaSourceFiles', 'qaRuntimeClasses'):
        require(value[name] == expected[name] and type(value[name]) is type(expected[name]), 'executed source/archive identity differs')
    require(integer(value['productionClassesMatched'], 196, 196)
            and value['productionClassSha256'] == expected['productionClassSha256']
            and len(value['productionClassSha256']) == 196, 'not all selected production runtime bytes matched')
    versions, origins = value['versions'], value['modOrigins']
    require(isinstance(versions, dict) and isinstance(origins, dict) and set(versions) == set(origins)
            and all(isinstance(k, str) and isinstance(v, str) for k, v in versions.items()), 'mod origin/version inventory differs')
    require(versions.get('minecraft') == '26.3' and versions.get('fabricloader') == '0.19.5'
            and (versions.get('java') == '25' or versions.get('java', '').startswith('25.'))
            and versions.get('overhead') == '0.3.0-preview.24-sky+mc26.3' and versions.get('overhead-qa') == '1.0.0'
            and not set(versions) & {'iris', 'sodium', 'distanthorizons', 'voxy', 'overhead-compat-control'},
            'ordinary native baseline versions or companion exclusions differ')
    for name, version in expected.get('expectedExternalVersions', {}).items():
        require(versions.get(name) == version, 'external runtime mod version differs')
    allowed = set(expected['externalArchiveSha256']) | set(expected.get('nestedArchiveSha256', []))
    allowed |= {expected['productionJarSha256'], expected['qaJarSha256']}
    for name, origin in origins.items():
        keys(origin, ('kind', 'archiveSha256'), 'actual mod origin')
        require(origin['kind'] in {'PATH', 'NESTED', 'UNKNOWN'} and isinstance(origin['archiveSha256'], list)
                and len(origin['archiveSha256']) <= 4 and all(sha(h) and h in allowed for h in origin['archiveSha256'])
                and len(set(origin['archiveSha256'])) == len(origin['archiveSha256']), 'runtime loaded an unpinned mod origin')
        require(origin['archiveSha256'] or name == 'java', 'non-Java runtime mod has no archive origin')
    for name, field in (('overhead', 'productionJarSha256'), ('overhead-qa', 'qaJarSha256')):
        require(origins[name] == {'kind': 'PATH', 'archiveSha256': [expected[field]]}, 'selected production/QA origin is not exact')


def video(value, root):
    keys(value, ('status', 'video', 'rawFrameDirectory', 'timestamps', 'frames', 'firstRouteDistance',
        'lastRouteDistance', 'durationSeconds', 'maximumFrameGapSeconds', 'timingExclusion', 'pngCompression'), 'native gameplay video')
    require(value['status'] == 'captured_native_framebuffer_and_encoded' and value['frames'] == 1200
            and value['firstRouteDistance'] == value['lastRouteDistance'] == 0
            and number(value['durationSeconds'], 119, 900) and number(value['maximumFrameGapSeconds'], 0, 900),
            'truncated, accelerated or displaced source recording')
    mp4 = evidence_path(root, value['video'], '.mp4')
    inspected = inspect_file(mp4)
    require(inspected['metadata_status'] in {'clean', 'review_required'}, 'native AVC container is malformed')
    timeline_path = evidence_path(root, value['timestamps'], '.json')
    require(timeline_path.stat().st_size <= 2_000_000, 'timestamp ledger exceeds bound')
    timeline = json.loads(timeline_path.read_text('utf-8'))
    keys(timeline, ('startedUtc', 'source', 'method', 'pngCompression', 'frames'), 'original timestamp ledger')
    frames = timeline['frames']
    require(isinstance(frames, list) and len(frames) == 1200 and timeline['pngCompression'] == value['pngCompression'],
            'recording frame ledger/compression receipt differs')
    compression = value['pngCompression']
    require(isinstance(compression, dict) and compression.get('previousGlobalValueRestored') is True
            and compression.get('forcedPngFilter') == 0 and compression.get('requestedStbCompressionLevel') == 1,
            'lossless isolated PNG compression lifetime did not restore')
    directory = timeline_path.parent
    require(Path(value['rawFrameDirectory']).resolve() == directory.resolve(), 'raw frame directory differs')
    seconds = []
    for index, frame in enumerate(frames):
        keys(frame, ('index', 'clientTick', 'routeDistance', 'seconds', 'file'), 'consecutive original frame')
        require(frame['index'] == index and type(frame['index']) is int and frame['clientTick'] == (index + 1) * 2
                and frame['routeDistance'] == 0 and frame['file'] == 'frame-%06d.png' % index
                and number(frame['seconds'], 0, 900), 'recording reordered, dropped or substituted a source frame')
        require(not seconds and frame['seconds'] == 0 or seconds and frame['seconds'] > seconds[-1], 'nonmonotonic frame timestamps')
        seconds.append(frame['seconds']); image(root, str(directory / frame['file']))
    require(abs(seconds[-1] - value['durationSeconds']) <= 1e-8, 'encoded source duration differs from actual timestamps')
    return {'frames': len(frames), 'durationSeconds': seconds[-1], 'containerMetadataStatus': inspected['metadata_status'],
            'encodedVideoSha256': inspected['sha256'], 'visibleContentReviewed': False}


def pixel_controls(value, root, requested, end_points):
    require(isinstance(value, dict), 'optional pixel controls are missing')
    if not requested:
        require(value == {'status': 'not_requested'}, 'unrequested controls cannot change footage workload')
        return False
    if not end_points:
        require(value == {'status': 'skipped_no_natural_points', 'naturalSourceTick': 2400},
                'missing natural source cannot be replaced by constructed positive controls')
        return False
    keys(value, ('status', 'type', 'naturalSourceTick', 'originalSnapshotSha256', 'otherFieldsSha256',
        'frames', 'pixelComparison'), 'post-footage frozen natural pixel controls')
    require(value['status'] == 'captured_requires_visual_review' and value['type'] == 'natural-state-satellites-off-on-off'
            and value['naturalSourceTick'] == 2400 and sha(value['originalSnapshotSha256'])
            and sha(value['otherFieldsSha256']) and isinstance(value['frames'], list) and len(value['frames']) == 3
            and value['pixelComparison'] == {'status': 'not_measured_in_process_original_png_comparison_required'},
            'controls are not the naturally obtained endpoint or claim unmeasured pixels')
    common = None; completed = -1; geometry = None
    for index, frame in enumerate(value['frames']):
        keys(frame, ('name', 'satellitesHidden', 'screenshot', 'renderState', 'originalSnapshotSha256',
            'otherFieldsSha256', 'otherGeometrySha256', 'cameraSha256', 'projectionSha256'), 'OFF/ON/OFF control frame')
        require(frame['name'] == ('satellite-control-off-a', 'satellite-control-on', 'satellite-control-off-b')[index]
                and frame['satellitesHidden'] is (index != 1)
                and frame['originalSnapshotSha256'] == value['originalSnapshotSha256']
                and frame['otherFieldsSha256'] == value['otherFieldsSha256'], 'control order/source changed')
        projection = render_state(frame['renderState'])
        require(sha(frame['otherGeometrySha256'])
                and frame['otherGeometrySha256'] == frame['renderState']['otherGeometrySha256']
                and (geometry is None or geometry == frame['otherGeometrySha256']), 'other ambient geometry changed between controls')
        geometry = frame['otherGeometrySha256']
        require(projection['logicalPoints'] == (0 if index != 1 else end_points), 'SAT-only filter did not hide complete passes')
        signature = (frame['cameraSha256'], frame['projectionSha256'])
        require(all(sha(h) for h in signature) and signature == (projection['cameraSha256'], projection['projectionSha256'])
                and (common is None or common == signature), 'control camera/projection changed')
        common = signature
        require(frame['renderState']['completedWorldFrames'] > completed, 'control reused stale completed frame')
        completed = frame['renderState']['completedWorldFrames']; image(root, frame['screenshot'])
    return True


def rgb_difference_masks(off_a, on, off_b):
    """Pure scalar RGB thresholds used by the read-only original-PNG analyzer."""
    require(len(off_a) == len(on) == len(off_b) and len(on) % 3 == 0, 'RGB buffers differ')
    changed = bytearray(len(on) // 3); drifting = bytearray(len(changed))
    for pixel, offset in enumerate(range(0, len(on), 3)):
        drift = max(abs(off_a[offset + c] - off_b[offset + c]) for c in range(3))
        left = max(abs(on[offset + c] - off_a[offset + c]) for c in range(3))
        right = max(abs(on[offset + c] - off_b[offset + c]) for c in range(3))
        drifting[pixel] = drift > 2
        changed[pixel] = drift <= 2 and left >= 8 and right >= 8
    return changed, drifting


def measure_satellite_pixels(report, root):
    """Decode original OFF/ON/OFF PNGs without writing or changing any media."""
    from PIL import Image, __version__ as pillow_version
    controls = report['pixelControls']
    require(controls['status'] == 'captured_requires_visual_review', 'actual natural controls required before pixel measurement')
    paths = [image(root, f['screenshot']) for f in controls['frames']]
    buffers = []
    for path in paths:
        with Image.open(path) as original:
            require(original.size == (1920, 1080), 'pixel source dimensions differ')
            buffers.append(original.convert('RGB').tobytes())
    changed, drifting = rgb_difference_masks(*buffers)
    point_counts = []
    points = controls['frames'][1]['renderState']['latestProjection']['points']
    for point in points:
        radius = max(2, min(128, math.ceil(point['haloRadiusPixels']) + 2))
        left, right = max(0, math.floor(point['x']) - radius), min(1920, math.ceil(point['x']) + radius + 1)
        top, bottom = max(0, math.floor(point['y']) - radius), min(1080, math.ceil(point['y']) + radius + 1)
        count = sum(sum(changed[y * 1920 + left:y * 1920 + right]) for y in range(top, bottom))
        point_counts.append({'passId': point['passId'], 'member': point['member'], 'stableChangedPixels': count,
            'boxLeft': left, 'boxTop': top, 'boxWidth': right - left, 'boxHeight': bottom - top})
    def digest_file(path):
        with path.open('rb') as stream: return hashlib.file_digest(stream, 'sha256').hexdigest()
    return {'schemaVersion': 1, 'policy': POLICY, 'status': 'original_natural_endpoint_pixels_measured_no_visual_acceptance',
        'sourcePngSha256': [digest_file(p) for p in paths], 'analyzerSourceSha256': digest_file(Path(__file__)),
        'decoder': 'Pillow ' + pillow_version,
        'method': 'Original full-resolution RGB pixels. Stable changed: max channel ON-minus-each-OFF absolute difference >=8 and OFF-to-OFF difference <=2. Drift: OFF difference >2. Per-point boxes use ceil projected halo radius+2 clamped2..128px; no image is edited.',
        'stableChangedPixels': sum(changed), 'offDriftPixels': sum(drifting), 'perProjectedPoint': point_counts,
        'naturalSourceTick': 2400, 'originalSnapshotSha256': controls['originalSnapshotSha256'],
        'otherFieldsSha256': controls['otherFieldsSha256'],
        'otherGeometrySha256': controls['frames'][1]['otherGeometrySha256'],
        'visualAcceptance': False, 'performanceAcceptance': False,
        'limits': ['This stationary endpoint is separate from the120-second natural footage.',
            'Projected geometry is not a pixel count; overlapping point boxes can share changed pixels.',
            'Other moving vanilla/background pixels can remain; drift is reported, not silently removed from the source media.',
            'Light pixels do not certify recognizable trains, extended exploration, shader/LOD compatibility or GPU completion.']}


def validate_satellite_report(report, root, *, expected):
    fields = ('schemaVersion', 'policy', 'status', 'startedUtc', 'finishedUtc', 'rows', 'screenshots',
        'sceneSettings', 'expandedSettings', 'station', 'scope', 'performanceAcceptance', 'visualAcceptance',
        'shaderCompatibilityAcceptance', 'lodCompatibilityAcceptance', 'worldClosedNormally',
        'runtimeIdentity', 'nativeGameplayVideo', 'capture', 'pixelControls', 'backendAttestation', 'backendCapabilities', 'readiness')
    keys(report, fields, 'natural satellite report')
    require(type(report['schemaVersion']) is int and report['schemaVersion'] == 1 and report['policy'] == POLICY
            and report['status'] == STATUS and report['worldClosedNormally'] is True
            and all(report[k] is False for k in ('performanceAcceptance', 'visualAcceptance',
                'shaderCompatibilityAcceptance', 'lodCompatibilityAcceptance')), 'capture status/acceptance scope differs')
    runtime_identity(report['runtimeIdentity'], expected)
    native_capabilities(report['backendCapabilities'])
    backend_attestation(report['backendAttestation'], report['backendCapabilities'])
    require(report['sceneSettings'] == SCENE_DEFAULTS and report['expandedSettings'] == EXPANDED_DEFAULTS,
            'production preferences are not fresh defaults')
    for settings, defaults in ((report['sceneSettings'], SCENE_DEFAULTS), (report['expandedSettings'], EXPANDED_DEFAULTS)):
        require(all(type(settings[k]) is bool for k, value in defaults.items() if type(value) is bool),
                'boolean saved preferences were replaced by numeric counters')
    require(report['station'] == {'foot': {'x': .5, 'y': 384, 'z': .5}, 'yaw': 0, 'pitch': -90,
        'fov': 90, 'worldSeed': '683015', 'worldPreset': 'normal'}, 'station camera/normal-world recipe changed')
    capture = report['capture']
    keys(capture, ('realClientTicks', 'productionTicks', 'sceneTimeStart', 'sceneTimeEnd', 'windowStart',
        'windowEnd', 'defaultEffectsRetained', 'rawEndSnapshotSha256', 'renderStateAtEnd'), 'real production capture')
    require(capture['realClientTicks'] == capture['productionTicks'] == 2400
            and type(capture['realClientTicks']) is int and type(capture['productionTicks']) is int
            and capture['defaultEffectsRetained'] is True and sha(capture['rawEndSnapshotSha256'])
            and number(capture['sceneTimeStart'], 0) and number(capture['sceneTimeEnd'], 120)
            and abs(capture['sceneTimeEnd'] - capture['sceneTimeStart'] - 120) < 1e-7,
            'not exactly2400 real production ticks at ordinary20Hz')
    window(capture['windowStart']); window(capture['windowEnd'])
    rows = report['rows']; require(isinstance(rows, list) and len(rows) == 2400, 'incomplete production-tick ledger')
    readiness(report['readiness'], capture, rows[0])
    last_time = capture['sceneTimeStart']; last_wall = -1; previous = None
    natural = projected = 0; first_eye = None; seen_ids = {}; camera_hashes = set(); projection_hashes = set()
    for tick, row in enumerate(rows, 1):
        keys(row, ('tick', 'sceneTimeSeconds', 'elapsedSeconds', 'satellites', 'totalPoints',
            'trainPasses', 'singlePasses', 'playerEye', 'renderCamera', 'renderState'), 'real client-tick observation')
        require(type(row['tick']) is int and row['tick'] == tick and number(row['sceneTimeSeconds'], 0)
                and abs(row['sceneTimeSeconds'] - last_time - .05) < 1e-8
                and number(row['elapsedSeconds'], 0, 900) and row['elapsedSeconds'] > last_wall,
                'production clock skipped/accelerated or observation reordered')
        last_time = row['sceneTimeSeconds']; last_wall = row['elapsedSeconds']
        counts = snapshot_passes(row['satellites'])
        require(all(type(row[k]) is int for k in ('totalPoints', 'trainPasses', 'singlePasses'))
                and counts == (row['totalPoints'], row['trainPasses'], row['singlePasses']), 'original point counts disagree')
        for item in row['satellites']:
            signature = (item['train'], len(item['lights']))
            require(item['id'] not in seen_ids or seen_ids[item['id']] == signature, 'natural pass membership changed')
            seen_ids[item['id']] = signature
        eye, camera = position(row['playerEye']), position(row['renderCamera'])
        require(abs(eye[0] - .5) < 1e-6 and abs(eye[2] - .5) < 1e-6 and 384 <= eye[1] <= 387
                and math.dist(eye, camera) < 1e-4 and (first_eye is None or math.dist(eye, first_eye) < 1e-6),
                'actual player/camera left the stationary sky view')
        first_eye = eye
        state = row['renderState']; projection = render_state(state)
        require(state['otherGeometrySha256'] == '', 'raw footage unexpectedly performed control hashing/materialization')
        require(math.dist(position(projection['camera']), camera) < 1e-4
                and projection['sourceSceneTimeSeconds'] <= row['sceneTimeSeconds'] + 1e-8,
                'completed native projection is not bound to a prior actual source/camera')
        for key in ('completedWorldFrames', 'startedWorldFrames', 'nativeEmissionReturns', 'cumulativeNativeVertices'):
            require(previous is None or state[key] >= previous[key], 'cumulative return ledger regressed')
        previous = state; camera_hashes.add(projection['cameraSha256']); projection_hashes.add(projection['projectionSha256'])
        natural += counts[0] > 0; projected += projection['projectedPoints'] > 0
    require(abs(last_time - capture['sceneTimeEnd']) < 1e-8 and last_wall >= 119
            and len(camera_hashes) == len(projection_hashes) == 1
            and capture['renderStateAtEnd'] == rows[-1]['renderState'], 'capture endpoint/camera/real duration changed')
    require(report['backendAttestation']['frame'] >= previous['capabilities']['frame'],
            'final backend attestation predates the captured native endpoint')
    require(previous['completedWorldFrames'] > rows[0]['renderState']['completedWorldFrames']
            and previous['nativeEmissionReturns'] > 0 and previous['cumulativeNativeVertices'] > 0,
            'no actual completed native emission positive control')
    screenshots = report['screenshots']; require(isinstance(screenshots, list) and len(screenshots) == 12, 'predetermined stills missing')
    for index, shot in enumerate(screenshots, 1):
        keys(shot, ('scheduledTick', 'triggerTick', 'name', 'screenshot', 'renderState'), 'predetermined native still')
        tick = index * 200
        require(shot['scheduledTick'] == shot['triggerTick'] == tick
                and shot['name'] == 'satellites-natural-t%04d' % tick
                and shot['renderState'] == rows[tick - 1]['renderState'], 'still schedule or native binding changed')
        image(root, shot['screenshot'])
    clip = video(report['nativeGameplayVideo'], root)
    controls = pixel_controls(report['pixelControls'], root, expected['pixelControlsRequested'], rows[-1]['totalPoints'])
    return {'naturalPointsObserved': natural > 0, 'naturalPointTickSamples': natural,
        'projectedPointsObserved': projected > 0, 'projectedPointTickSamples': projected,
        'actualLightPixelsMeasured': False, 'postFootagePixelControlsCaptured': controls,
        'originalVideo': clip, 'realClientTicksValidated': 2400, 'predeterminedStillsValidated': 12,
        'renderEvidenceScope': 'logical and projected points plus actual native returns; visual/pixel acceptance remains separate'}
