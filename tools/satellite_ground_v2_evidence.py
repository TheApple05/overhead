"""Strict fixed land/ocean station evidence; historical zenith validators stay unchanged."""
from __future__ import annotations

import hashlib
import math
from pathlib import Path
import re

import satellite_station_evidence as zenith
from satellite_station_evidence import (SCENE_DEFAULTS, EXPANDED_DEFAULTS, STATUS,
    FRAME_BINDING, READINESS_POLICY, require, keys, number, integer, sha, position,
    snapshot_passes, backend_attestation, native_capabilities, render_state, window,
    readiness, image, runtime_identity, video, pixel_controls)

POLICY = 'natural-satellite-ground-ocean-station-v2-client-heightmap-availability'
CLIENT_SEAFLOOR_UNAVAILABLE = {
    'available': False,
    'reason': 'minecraft-26.3-OCEAN_FLOOR-LIVE_WORLD-not-transmitted-to-client'}
SURFACE_FRAME_BINDING = 'next-source-matching-extraction-not-png-depth-or-gpu-fence'
SURFACE_KEYS = ('loaded', 'worldSurfaceY', 'seaLevel', 'seafloorY', 'biome', 'ocean',
    'deepOcean', 'waterAtSeaMinus1', 'waterAtSeaMinus8', 'openSky', 'footY', 'blockAtFoot')
OCEAN_ROUTE_PIN = {
    'reportSha256': 'bda8dd54f974d26a805d2aa5a9bdd1dc649b3480399c346a02a22334c43423d1',
    'routeSha256': 'a56c0925aff87eb54d652596cb402d48520f8822a3275a84d8850136b948ba26',
    'station': 0}


def habitat(value, mode, *, client=False):
    keys(value, SURFACE_KEYS, 'loaded surface habitat')
    require(all(type(value[k]) is bool for k in ('loaded', 'ocean', 'deepOcean',
        'waterAtSeaMinus1', 'waterAtSeaMinus8', 'openSky'))
        and value['loaded'] is True and value['openSky'] is True and value['seaLevel'] == 63
        and all(integer(value[k], -64, 320) for k in ('worldSurfaceY', 'seaLevel', 'footY'))
        and isinstance(value['biome'], str) and re.fullmatch(r'minecraft:[a-z0-9_]+', value['biome'])
        and value['blockAtFoot'] == 'minecraft:air', 'unknown, unloaded or obstructed surface column')
    if client:
        require(value['seafloorY'] == CLIENT_SEAFLOOR_UNAVAILABLE
            and value['seafloorY']['available'] is False,
            'client OCEAN_FLOOR must be explicitly unavailable, never a fabricated measured height')
    else:
        require(integer(value['seafloorY'], -64, 320), 'server OCEAN_FLOOR must be an actual finite native height')
    if mode == 'land':
        require(value['ocean'] is False and value['deepOcean'] is False
            and value['footY'] == value['worldSurfaceY'], 'land station is not its fixed first-free surface height')
    else:
        require(mode == 'ocean' and value['ocean'] is True and value['deepOcean'] is True
            and value['biome'] == 'minecraft:deep_ocean' and value['seaLevel'] == value['worldSurfaceY'] == 63
            and (client or value['seafloorY'] == 38) and value['footY'] == 64
            and value['waterAtSeaMinus1'] is True and value['waterAtSeaMinus8'] is True,
            'ocean station differs from pinned deep_ocean sea-level/depth/water column')


def validate_surface_station(value, station, mode):
    require(mode in {'land', 'ocean'}, 'explicit land/ocean launch mode required')
    keys(value, ('mode', 'column', 'heightmap', 'selection', 'server', 'client', 'routePin'), 'fixed surface station')
    column = {'x': -639, 'z': -415} if mode == 'land' else {'x': 0, 'z': 0}
    route = {'status': 'not_applicable_fixed_land_column'} if mode == 'land' else OCEAN_ROUTE_PIN
    require(value['mode'] == mode and value['column'] == column
        and all(type(value['column'][k]) is int for k in ('x', 'z'))
        and value['heightmap'] == 'WORLD_SURFACE'
        and value['selection'] == 'fixed-loaded-column-no-alternate-search'
        and value['routePin'] == route, 'station searched alternate columns or changed pinned recipe')
    habitat(value['server'], mode); habitat(value['client'], mode, client=True)
    shared_server = {k: v for k, v in value['server'].items() if k != 'seafloorY'}
    shared_client = {k: v for k, v in value['client'].items() if k != 'seafloorY'}
    require(shared_server == shared_client, 'available loaded client surface fields differ from integrated server')
    foot = {'x': column['x'] + .5, 'y': value['server']['footY'], 'z': column['z'] + .5}
    require(station == {'foot': foot, 'yaw': 0, 'pitch': -35, 'fov': 90,
        'worldSeed': '683015', 'worldPreset': 'normal'}, 'actual surface station camera or normal world recipe changed')
    require(all(number(station[k]) for k in ('yaw', 'pitch', 'fov')), 'camera preferences are not finite scalar values')
    return position(foot)


def validate_surface_observations(report):
    observations = report['surfaceObservations']
    require(isinstance(observations, list) and len(observations) == 12,
        'all twelve predetermined cloud candidate observations must remain present')
    last_frame = -1
    for index, observed in enumerate(observations, 1):
        keys(observed, ('requestedTick', 'requestedSceneTimeSeconds', 'requestedSatelliteSha256',
            'requestedCameraSha256', 'requestedProjectionSha256', 'status', 'reason',
            'sourceSceneTimeSeconds', 'sourceSatelliteSha256', 'cameraSha256', 'projectionSha256',
            'completedWorldFramesAtExtraction', 'cloudGeometrySha256', 'cloudFaceCount', 'points',
            'terrainOverlap', 'occlusionAcceptance', 'sampleFrameBinding', 'partialTick'), 'scheduled source cloud candidates')
        tick = index * 200; row = report['rows'][tick - 1]
        requested_projection = row['renderState']['latestProjection']
        require(type(observed['requestedTick']) is int and observed['requestedTick'] == tick
            and observed['requestedSceneTimeSeconds'] == row['sceneTimeSeconds']
            and sha(observed['requestedSatelliteSha256'])
            and observed['requestedCameraSha256'] == requested_projection['cameraSha256']
            and observed['requestedProjectionSha256'] == requested_projection['projectionSha256']
            and observed['sampleFrameBinding'] == SURFACE_FRAME_BINDING
            and observed['terrainOverlap'] == {'status': 'unavailable_no_native_terrain_depth_readback',
                'occlusionAcceptance': False}
            and observed['terrainOverlap']['occlusionAcceptance'] is False
            and observed['occlusionAcceptance'] is False,
            'cloud request changed schedule/camera or claims native terrain occlusion')
        require(observed['status'] in {'available', 'unavailable'}
            and isinstance(observed['reason'], str) and len(observed['reason']) <= 256
            and number(observed['sourceSceneTimeSeconds'], 0)
            and integer(observed['completedWorldFramesAtExtraction'])
            and integer(observed['cloudFaceCount'], 0, 4_096)
            and (observed['partialTick'] == -1 or number(observed['partialTick'], 0, 1))
            and isinstance(observed['points'], list) and len(observed['points']) <= 14,
            'cloud observation contains an unknown state or unbounded source')
        for name in ('sourceSatelliteSha256', 'cameraSha256', 'projectionSha256', 'cloudGeometrySha256'):
            require(observed[name] == '' or sha(observed[name]), 'cloud source identity is neither present nor explicitly unavailable')
        if observed['status'] == 'unavailable':
            reason = observed['reason']
            pending = {'next_scheduled_sample_arrived_without_matching_extraction',
                'matching_extraction_not_observed_before_capture_closed'}
            require(reason in pending | {'source_or_camera_changed_before_matching_extraction'}
                and observed['points'] == [] and observed['cloudGeometrySha256'] == ''
                and observed['cloudFaceCount'] == 0,
                'unavailable extraction cannot claim ray overlap candidates')
            if reason in pending:
                require(observed['sourceSceneTimeSeconds'] == 0 and observed['partialTick'] == -1
                    and observed['completedWorldFramesAtExtraction'] == 0
                    and all(observed[k] == '' for k in ('sourceSatelliteSha256', 'cameraSha256', 'projectionSha256')),
                    'unobserved extraction sentinel was replaced by claimed source evidence')
            else:
                require(observed['sourceSceneTimeSeconds'] >= observed['requestedSceneTimeSeconds']
                    and number(observed['partialTick'], 0, 1)
                    and integer(observed['completedWorldFramesAtExtraction'], 1)
                    and all(sha(observed[k]) for k in ('sourceSatelliteSha256', 'cameraSha256', 'projectionSha256'))
                    and any(observed[source] != observed[requested] for source, requested in (
                        ('sourceSceneTimeSeconds', 'requestedSceneTimeSeconds'),
                        ('sourceSatelliteSha256', 'requestedSatelliteSha256'),
                        ('cameraSha256', 'requestedCameraSha256'), ('projectionSha256', 'requestedProjectionSha256'))),
                    'source mismatch receipt does not contain an actual differing extraction')
            continue
        require(observed['reason'] == '' and observed['sourceSceneTimeSeconds'] == observed['requestedSceneTimeSeconds']
            and observed['sourceSatelliteSha256'] == observed['requestedSatelliteSha256']
            and observed['cameraSha256'] == observed['requestedCameraSha256']
            and observed['projectionSha256'] == observed['requestedProjectionSha256']
            and sha(observed['cloudGeometrySha256'])
            and number(observed['partialTick'], 0, 1)
            and observed['completedWorldFramesAtExtraction'] > last_frame,
            'available cloud candidates are bound to a different or stale scene/camera')
        last_frame = observed['completedWorldFramesAtExtraction']
        original = {(item['id'], member): light for item in row['satellites']
            for member, light in enumerate(item['lights'])}
        seen = set()
        for point in observed['points']:
            keys(point, ('passId', 'member', 'position', 'cloudBeforeLightFaces',
                'cloudBehindLightFaces', 'coincidentCloudFaces', 'nearestCloudRayT'), 'source-bound cloud ray candidate')
            identity = (point['passId'], point['member'])
            require(integer(point['passId'], -(2**63), 2**63 - 1) and integer(point['member'], 0, 11)
                and identity in original and identity not in seen
                and all(integer(point[k], 0, observed['cloudFaceCount']) for k in
                    ('cloudBeforeLightFaces', 'cloudBehindLightFaces', 'coincidentCloudFaces'))
                and sum(point[k] for k in ('cloudBeforeLightFaces', 'cloudBehindLightFaces',
                    'coincidentCloudFaces')) <= observed['cloudFaceCount']
                and (point['nearestCloudRayT'] == -1 or number(point['nearestCloudRayT'], 0)),
                'cloud point is not the original bounded natural point/face candidate')
            previous = position(original[identity]['previous']); current = position(original[identity]['position'])
            interpolated = tuple(a + (b - a) * observed['partialTick'] for a, b in zip(previous, current))
            require(math.dist(position(point['position']), interpolated) < 1e-7,
                'cloud candidate position differs from the actual source interpolation')
            hits = sum(point[k] for k in ('cloudBeforeLightFaces', 'cloudBehindLightFaces', 'coincidentCloudFaces'))
            require(point['nearestCloudRayT'] == -1 if hits == 0 else number(point['nearestCloudRayT'], 0),
                'nearest cloud ray candidate disagrees with the observed face counts')
            seen.add(identity)


def measure_satellite_pixels(report, root):
    """Shared raw-PNG thresholds, with this distinct station policy/source identity."""
    result = zenith.measure_satellite_pixels(report, root)
    result['policy'] = POLICY
    result['sharedPixelAnalyzerSourceSha256'] = result['analyzerSourceSha256']
    result['analyzerSourceSha256'] = hashlib.sha256(Path(__file__).read_bytes()).hexdigest()
    return result

def validate_satellite_report(report, root, *, expected):
    fields = ('schemaVersion', 'policy', 'status', 'startedUtc', 'finishedUtc', 'rows', 'screenshots',
        'sceneSettings', 'expandedSettings', 'station', 'scope', 'performanceAcceptance', 'visualAcceptance',
        'shaderCompatibilityAcceptance', 'lodCompatibilityAcceptance', 'worldClosedNormally',
        'runtimeIdentity', 'nativeGameplayVideo', 'capture', 'pixelControls', 'backendAttestation', 'backendCapabilities', 'readiness', 'surfaceStation', 'surfaceObservations')
    keys(report, fields, 'natural satellite report')
    require(type(report['schemaVersion']) is int and report['schemaVersion'] == 2 and report['policy'] == POLICY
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
    foot = validate_surface_station(report['surfaceStation'], report['station'], expected['stationMode'])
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
    validate_surface_observations(report)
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
        require(abs(eye[0] - foot[0]) < 1e-6 and abs(eye[2] - foot[2]) < 1e-6 and abs(eye[1] - foot[1] - 1.6200000047684) < 1e-5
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
