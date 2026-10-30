"""Validate a bounded, passive ocean-state diagnostic; no performance acceptance."""
from __future__ import annotations

import math
import struct

from compare_ocean_performance import (SIMULATION_CAMERA_ABI, SIMULATION_CAMERA_POLICY,
                                       simulation_camera_samples)
from early_ocean_readiness import TERRAIN_READINESS_POLICY, validate_phase_readiness
from early_scene_reset import V4 as SCENE_RESET_V4, validate_scene_reset_report


DETAIL_PROBE_MODE = 'passive-loaded-ocean-detail-probe-140warm20route-v2'
DETAIL_PROBE_STATUS = 'detail_probe_completed_unmeasured_no_acceptance'
FIELD_INVENTORY = ('Swarm animals/blocks/reads/readLimit/ticks/wind/detailView; '
                   'Animal id/position/detailPreferred/previousMesh/emittedAt/size/jelly/yaw; '
                   'immutable View camera/basis/projection scalars')
BOUNDS = {'phases': 4, 'ticksPerPhase': 160, 'cacheCellsPerTick': 512, 'animalsPerTick': 96}
FORBIDDEN_MEASUREMENTS = {'nativeWorldTiming', 'simulationCpu', 'performanceValid',
    'performanceBoundaryChecksPassed', 'performanceAcceptance', 'performanceComparable',
    'allWorldFrameOverheadWork', 'allWorldFrameGeometry', 'overheadGeometryCpu',
    'overheadGeometryAllocation', 'gpuWorldRender', 'renderCpu'}
COUNT_KEYS = {'birds', 'trails', 'aircraft', 'meteors', 'rainbows', 'auroras', 'cloudCells',
              'cloudQuads', 'environmentQuads', 'oceanQuads', 'oceanAnimals', 'bookQuads'}


def require(condition, message):
    if not condition:
        raise ValueError('Detail probe rejected: ' + message)


def integer(value, low, high):
    return type(value) is int and low <= value <= high


def number(value):
    return type(value) in (int, float) and math.isfinite(value)


def record(value, required, optional=()):
    return isinstance(value, dict) and set(required) <= set(value) <= set(required) | set(optional)


def position(value):
    return record(value, ('x', 'y', 'z')) and all(number(v) for v in value.values())


def fingerprint(value):
    return isinstance(value, str) and len(value) == 64 and all(c in '0123456789abcdef' for c in value)


def reject_measurements(report):
    # Iterative traversal also bounds otherwise unrelated report metadata. The
    # declared maximum actor/cache payload occupies fewer than five million nodes.
    pending = [report]; visited = 0
    while pending:
        value = pending.pop(); visited += 1
        require(visited <= 5_000_000, 'report metadata exceeds the bounded diagnostic structure')
        if isinstance(value, dict):
            require(not FORBIDDEN_MEASUREMENTS.intersection(value), 'performance measurements are forbidden')
            pending.extend(value.values())
        elif isinstance(value, list):
            pending.extend(value)


def actor_list(actors):
    require(isinstance(actors, list) and len(actors) <= BOUNDS['animalsPerTick'], 'actor bound exceeded')
    ids = []
    for actor in actors:
        require(record(actor, ('id', 'position', 'detailPreferred', 'previousMeshSize', 'emittedAt', 'size', 'jelly', 'yaw')),
                'incomplete actor record')
        require(integer(actor['id'], -(1 << 63), (1 << 63) - 1)
                and position(actor['position']) and type(actor['detailPreferred']) is bool
                and integer(actor['previousMeshSize'], 0, 2048)
                and integer(actor['emittedAt'], -(1 << 63), (1 << 63) - 1)
                and number(actor['size']) and actor['size'] > 0
                and type(actor['jelly']) is bool and number(actor['yaw']), 'invalid actor values')
        # Existing production IDs may collide across neighboring schools. Preserve
        # every ordered actor rather than silently treating the ID as a primary key.
        ids.append(actor['id'])
    return ids


def head_record(head):
    require(record(head, ('cameraInitialized', 'cameraPosition', 'forward', 'up', 'fov', 'fovFloatBits',
                         'cameraYaw', 'cameraPitch', 'playerYaw', 'playerPitch', 'playerEye', 'pixelWidth',
                         'pixelHeight', 'configuredFov', 'fovEffectScale', 'cameraType', 'animalsBefore')),
            'incomplete tick HEAD record')
    require(type(head['cameraInitialized']) is bool
            and all(position(head[k]) for k in ('cameraPosition', 'forward', 'up', 'playerEye'))
            and all(number(head[k]) for k in ('fov', 'cameraYaw', 'cameraPitch', 'playerYaw', 'playerPitch', 'fovEffectScale'))
            and integer(head['fovFloatBits'], -(1 << 31), (1 << 31) - 1)
            and integer(head['pixelWidth'], 1, 32768) and integer(head['pixelHeight'], 1, 32768)
            and integer(head['configuredFov'], 1, 179) and 0 <= head['fovEffectScale'] <= 1
            and head['cameraType'] in ('FIRST_PERSON', 'THIRD_PERSON_BACK', 'THIRD_PERSON_FRONT'),
            'invalid tick HEAD camera/input values')
    try:
        bits = struct.unpack('!i', struct.pack('!f', head['fov']))[0]
    except (OverflowError, struct.error):
        raise ValueError('Detail probe rejected: FOV cannot be represented by its declared float bits') from None
    require(bits == head['fovFloatBits'], 'FOV float bits disagree with the recorded value')
    return len(actor_list(head['animalsBefore']))


def state_record(state):
    require(record(state, ('detailView', 'animals', 'visibleAnimals', 'reads', 'readLimit', 'oceanTick', 'wind', 'waterCache')),
            'incomplete tick RETURN record')
    view = state['detailView']
    vectors = ('camera', 'forward', 'right', 'up')
    scalars = ('verticalTangent', 'horizontalTangent', 'verticalRadiusScale', 'horizontalRadiusScale', 'focalPixels')
    require(record(view, ('known', *scalars), vectors) and type(view['known']) is bool
            and all(number(view[k]) for k in scalars), 'invalid detail-view record')
    # Gson may omit declared null map values. Only an unknown view permits that.
    require(all(position(view.get(k)) if view['known'] else view.get(k) is None or position(view[k]) for k in vectors),
            'known detail view lacks finite camera/basis vectors')
    ids = actor_list(state['animals'])
    visible = state['visibleAnimals']
    require(isinstance(visible, list) and len(visible) <= BOUNDS['animalsPerTick'], 'visible-actor bound exceeded')
    for actor in visible:
        require(record(actor, ('id', 'center', 'radius', 'jelly', 'firstQuad', 'quadCount')),
                'incomplete visible-actor record')
        require(integer(actor['id'], -(1 << 63), (1 << 63) - 1) and actor['id'] in ids
                and position(actor['center'])
                and number(actor['radius']) and actor['radius'] > 0 and type(actor['jelly']) is bool
                and integer(actor['firstQuad'], 0, 2048) and integer(actor['quadCount'], 1, 2048)
                and actor['firstQuad'] + actor['quadCount'] <= 2048, 'invalid visible-actor values')
    require(integer(state['reads'], 0, 512) and integer(state['readLimit'], 0, 512)
            and state['reads'] <= state['readLimit'] and integer(state['oceanTick'], 0, 160)
            and position(state['wind']), 'invalid tick clock/read values')
    cache = state['waterCache']
    require(isinstance(cache, list) and len(cache) <= min(BOUNDS['cacheCellsPerTick'], state['reads']),
            'water-cache bound or read count exceeded')
    previous = None
    for cell in cache:
        require(record(cell, ('x', 'y', 'z'), ('stateRegistryId',))
                and all(integer(cell[k], -(1 << 31), (1 << 31) - 1) for k in ('x', 'y', 'z'))
                and (cell.get('stateRegistryId') is None or integer(cell['stateRegistryId'], 0, (1 << 31) - 1)),
                'invalid existing water-cache cell')
        key = (cell['x'], cell['y'], cell['z'])
        require(previous is None or previous < key, 'water-cache cells are duplicated or unsorted')
        previous = key
    return len(cache), len(ids), len(visible)


def validate_detail_probe_report(report, *, scene_reset_v4=False, expected_variant=None):
    """Return scalar counts only, without retaining any source maps or actor lists."""
    require(isinstance(report, dict), 'report must be an object')
    validate_scene_reset_report(report, requested=scene_reset_v4, mode='detail-probe', expected_variant=expected_variant)
    reject_measurements(report)
    require(report.get('status') == DETAIL_PROBE_STATUS and report.get('detailProbeMode') == DETAIL_PROBE_MODE
            and report.get('sourceSceneWarmupMode') == DETAIL_PROBE_MODE
            and report.get('simulationCameraPolicy') == SIMULATION_CAMERA_POLICY
            and report.get('terrainReadinessPolicy') == TERRAIN_READINESS_POLICY
            and report.get('timingOnly') is True and report.get('allocationOnly') is False
            and report.get('footageOnly') is False and integer(report.get('repeatsPerView'), 1, 1),
            'probe routing/status identity is incomplete')
    require(all(report.get(k) == [] for k in ('timingPasses', 'coveragePasses', 'nativeGameplayVideos')),
            'probe must have no timing, coverage or video passes')
    require(report.get('timingStatus') == 'not_collected_passive_diagnostic'
            and report.get('videoStatus') == 'not_collected_passive_diagnostic', 'probe claims a measured/captured route')
    phases = report.get('detailProbePasses')
    require(isinstance(phases, list) and len(phases) == BOUNDS['phases'], 'four complete diagnostic phases are required')
    summary = {'phases': 4, 'rows': 0, 'cacheCells': 0, 'actorsBefore': 0, 'actorsAfter': 0, 'visibleActors': 0,
               'additionalWorldQueries': 0, 'timingOrPerformanceAcceptance': False}
    production_abi = passive_abi = None
    for index, phase in enumerate(phases):
        require(isinstance(phase, dict), 'phase must be an object')
        enabled = index >= 2; view = 'underwater' if index % 2 else 'surface'
        name = 'timing-' + ('0' if enabled else 'control-off') + '-' + view
        require(phase.get('name') == name and phase.get('view') == view and phase.get('effectsEnabled') is enabled
                and integer(phase.get('clientTicks'), 20, 20) and number(phase.get('routeDistanceBlocks'))
                and abs(phase['routeDistanceBlocks'] - 16) <= 1e-8
                and integer(phase.get('sampleIntervalTicks'), 4, 4) and phase.get('projectedSampling') is False,
                'short diagnostic phase identity differs')
        control = phase.get('benchmarkControls')
        require(isinstance(control, dict), 'missing diagnostic live-tick controls')
        identity = {'mode': DETAIL_PROBE_MODE, 'simulationCameraPolicy': SIMULATION_CAMERA_POLICY,
                    'terrainReadinessPolicy': TERRAIN_READINESS_POLICY,
                    'sceneSeed': 0x4f76657268656164, 'environmentSeed': 0x4f76657268656164,
                    'warmupTicks': 140, 'routeTicks': 20, 'startCallbacks': 1, 'stopCallbacks': 1}
        if scene_reset_v4:
            identity.update(sceneResetMode=SCENE_RESET_V4, sceneResetVariant=expected_variant)
        require(control.get('identity') == identity and all(type(control['identity'][k]) is type(v) for k, v in identity.items()),
                'diagnostic reset/tick callback identity differs')
        camera = {'policy': SIMULATION_CAMERA_POLICY, 'simulationTicks': 160, 'positionSubstitutions': 160,
                  'returnedObservations': 160, 'completedTicks': 160, 'invariantViolations': 0, 'stopped': True}
        require(control.get('camera') == camera and all(type(control['camera'][k]) is type(v) for k, v in camera.items()),
                'diagnostic camera hooks did not cover exactly160 live ticks')
        camera_abi = control.get('cameraAbi')
        require(record(camera_abi, (*SIMULATION_CAMERA_ABI, 'overheadClientClassSha256'))
                and all(camera_abi[k] == v and type(camera_abi[k]) is type(v) for k, v in SIMULATION_CAMERA_ABI.items())
                and fingerprint(camera_abi['overheadClientClassSha256']), 'camera ABI inventory is incomplete')
        if production_abi is None: production_abi = camera_abi['overheadClientClassSha256']
        require(production_abi == camera_abi['overheadClientClassSha256'], 'camera ABI changed between diagnostic phases')
        for label, age in (('reset', 0), ('start', 140), ('end', 160)):
            point = control.get(label)
            require(isinstance(point, dict) and integer(point.get('ageTicks'), age, age)
                    and integer(point.get('environmentTicks'), age, age) and number(point.get('sceneTimeSeconds'))
                    and abs(point['sceneTimeSeconds'] - age * .05) <= 1e-8, 'diagnostic clocks differ')
            counts = point.get('counts')
            require(record(counts, COUNT_KEYS) and all(integer(v, 0, (1 << 31) - 1) for v in counts.values()),
                    'diagnostic population counts are incomplete')
        samples = phase.get('samples')
        require(isinstance(samples, list) and len(samples) == 5
                and all(isinstance(s, dict) and integer(s.get('tick'), 4 * (i + 1), 4 * (i + 1)) for i, s in enumerate(samples)),
                'diagnostic samples do not cover the five short-route boundaries')
        simulation_camera_samples(samples, report.get('route'))
        validate_phase_readiness(phase, report.get('route'))
        trace = phase.get('passiveDetailTrace')
        require(record(trace, ('mode', 'phase', 'rows', 'abi', 'warmupTicks', 'routeTicks',
                               'timingOrPerformanceAcceptance', 'additionalWorldQueries', 'bounds'))
                and trace['mode'] == DETAIL_PROBE_MODE and trace['phase'] == name
                and integer(trace['warmupTicks'], 140, 140) and integer(trace['routeTicks'], 20, 20)
                and trace['timingOrPerformanceAcceptance'] is False and integer(trace['additionalWorldQueries'], 0, 0)
                and trace['bounds'] == BOUNDS and all(type(trace['bounds'][k]) is int for k in BOUNDS),
                'trace mode, bounds or non-measurement promise differs')
        abi = trace['abi']
        require(record(abi, ('verifiedComplete', 'fieldInventory', 'swarmClassSha256', 'detailSelectorClassSha256',
                             'readsOrWritesWorldState', 'mutatesAnimalOrDetailState'))
                and abi['verifiedComplete'] is True and abi['fieldInventory'] == FIELD_INVENTORY
                and all(fingerprint(abi[k]) for k in ('swarmClassSha256', 'detailSelectorClassSha256'))
                and abi['readsOrWritesWorldState'] is False and abi['mutatesAnimalOrDetailState'] is False,
                'passive field ABI inventory is incomplete')
        if passive_abi is None: passive_abi = (abi['swarmClassSha256'], abi['detailSelectorClassSha256'])
        require(passive_abi == (abi['swarmClassSha256'], abi['detailSelectorClassSha256']),
                'passive field ABI changed between diagnostic phases')
        rows = trace['rows']
        require(isinstance(rows, list) and len(rows) == BOUNDS['ticksPerPhase'], 'trace is truncated or exceeds160 rows')
        for tick, row in enumerate(rows, 1):
            require(record(row, ('simulationTick', 'stage', 'routeTick', 'head', 'after'))
                    and integer(row['simulationTick'], tick, tick)
                    and row['stage'] == ('warmup' if tick <= 140 else 'route')
                    and integer(row['routeTick'], max(0, tick - 140), max(0, tick - 140)),
                    'trace rows are missing, duplicated or reordered')
            summary['actorsBefore'] += head_record(row['head'])
            cells, actors, visible = state_record(row['after'])
            summary['cacheCells'] += cells; summary['actorsAfter'] += actors; summary['visibleActors'] += visible
            summary['rows'] += 1
    return summary
