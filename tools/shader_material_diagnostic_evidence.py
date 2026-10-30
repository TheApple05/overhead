"""Six frozen-pose core-route/halo controls; never a shader compatibility or GPU pass."""
from __future__ import annotations

import hashlib
import math
from pathlib import Path

from early_ocean_pixels import png_dimensions
from shader_compatibility_evidence import CLOCK_POLICY, number, sha256_value


POLICY = 'fixed-pool-core-route-halo-control-v1'
ROLE_ABI_POLICY = 'explicit-producer-layout-packed-triangle-v1'
SOURCE_SCOPE = 'complete-visible-animal-meshes-only-unchanged-original-triangles'
COMPOSITING_LIMITATION = 'non_reference_variants_partition_roles_between_render_types_order_may_change'
CORE_SEMANTIC_SCOPE = 'producer_core_includes_luminous_jelly_strands_rim_and_photophores_bell_body_stays_entity'
FRAME_BINDING = 'latest-completed-main-frame-at-capture-no-gpu-fence-claim'
PREP_POLICY = 'first-complete-admitted-topologies-between-production-ticks80-and240-v1'
POPULATION_POLICY = 'constructed-high96-preview-then-low24-production-preparation-v1'
FRAMING_POLICY = 'fixed-eight-block-horizontal-school-view-before-bind-v1'
ANCHOR_POLICY = 'actual-local-player-end-client-tick-anchor-v1'
ANCHOR_COUNTERS = ('endClientTicks', 'immediateApplications', 'poseCorrections')
INITIAL_HOLD_READINESS_POLICY = 'two-distinct-client-tick-and-native-frame-eye-agreement-before-framing-v1'
CLOUD_OPTION_POLICY = 'isolated-vanilla-cloud-fancy-before-capture-and-finally-restore-v1'
ROLES = ('LEGACY', 'LIT_BODY', 'ORGANISM_CORE', 'SOFT_HALO')
ROUTES = ('ENTITIES_TRANSLUCENT', 'PARTICLES_TRANSLUCENT', 'EMISSIVE_ENTITIES')
ROUTE_KEYS = ('entity', 'particle', 'emissive')
TOPOLOGY_MAX_QUADS = {'fish_detailed': 28, 'fish_reduced': 12, 'jelly_detailed': 48, 'jelly_reduced': 12}
FRAMES = tuple('halo-' + halo + '-core-' + core for halo in ('on', 'off')
               for core in ('entity', 'particle', 'emissive'))
MAX_VERTICES = 1_000_000
ROOT_KEYS = {'schemaVersion', 'policy', 'status', 'productionJarSha256', 'qaSourceSha256', 'qaClassSha256',
             'roleAbiPolicy', 'requestedShaderPack', 'clockPolicy', 'worldClosedNormally',
             'compatibilityAcceptance', 'performanceAcceptance', 'gpuCompletionClaimed', 'sourceScope',
             'compositingLimitation', 'coreSemanticScope', 'sourceValidation', 'sourceSelection', 'waterSurfaceIntegrationTested',
             'framing', 'extractionDiagnostics', 'playerAnchor', 'cloudOptionSetup', 'frames'}
FRAME_KEYS = {'name', 'coreRoute', 'haloVisible', 'bodyRoute', 'haloRoute', 'referenceOriginalSingleCallback',
              'payloadSha256', 'roleSha256', 'cameraSha256', 'projectionSha256', 'controlsSha256', 'sourceVertexCounts',
              'irisState', 'shaderClock', 'ownership', 'submission', 'screenshot', 'sourceValidation',
              'sourcePoseSha256', 'sourceRoleSha256', 'playerAnchor'}
SELECTION_KEYS = {'originalSwarmQuadCount', 'originalVisibleAnimals', 'selectedAnimals', 'originalEffectGroups',
                  'excludedEffectQuads', 'excludedBySourceCapAnimalGroups', 'sourcePrefixCap',
                  'originalQuadBudget', 'originalReadBudget', 'originalBlockReads', 'sourceBudgetAppliedBeforeSelection',
                  'topologyCases', 'prepTickCount', 'prepPolicy', 'retainedAnimalCap', 'populationPolicy'}


def require(value, message):
    if not value:
        raise ValueError('Shader material diagnostic rejected: ' + message)


def keys(value, names, label):
    require(isinstance(value, dict) and set(value) == set(names), label + ' fields differ')


def integer(value, minimum=0, maximum=MAX_VERTICES):
    return type(value) is int and minimum <= value <= maximum


def role_counts(value, *, source):
    keys(value, ROLES, 'semantic role counts')
    require(all(integer(count) and count % 3 == 0 for count in value.values())
            and value['LEGACY'] == 0 and sum(value.values()) <= MAX_VERTICES,
            'semantic role counts must be bounded complete original triangles, with no LEGACY fallback')
    if source:
        require(all(value[role] > 0 for role in ROLES[1:]), 'complete body/core/halo source triangles are required')


def ownership(value):
    keys(value, {'saved', 'effective', 'fogEvidence'}, 'ownership')
    saved, effective = value['saved'], value['effective']
    keys(saved, {'atmosphereOwner', 'layeredClouds', 'depthWaterTint', 'depthWaterStrength',
                 'activity', 'settingsMatchProductionDefaults'}, 'saved ownership')
    require(saved['atmosphereOwner'] == 'AUTO' and type(saved['layeredClouds']) is bool
            and type(saved['depthWaterTint']) is bool and number(saved['depthWaterStrength'], 0, 1)
            and number(saved['activity']) and type(saved['settingsMatchProductionDefaults']) is bool,
            'saved atmosphere preferences are unavailable')
    keys(effective, {'externalAtmosphere', 'cloudControlReplacingVanilla', 'depthTintEnabled',
                     'nativeCloudSetting'}, 'effective ownership')
    require(effective == {'externalAtmosphere': True, 'cloudControlReplacingVanilla': False,
                          'depthTintEnabled': False, 'nativeCloudSetting': 'FANCY'}
            and all(type(effective[name]) is bool for name in ('externalAtmosphere',
                      'cloudControlReplacingVanilla', 'depthTintEnabled'))
            and value['fogEvidence'] == 'source_predicate_only_no_fog_buffer_comparison',
            'shader ownership differs or fog-buffer equality was claimed')


def position(value):
    keys(value, {'x', 'y', 'z'}, 'actual framing position')
    require(all(number(v, -float('inf')) for v in value.values()), 'framing position must be a finite scalar')


def framing_evidence(value):
    keys(value, {'policy', 'schoolCenter', 'initial', 'final', 'initialSourcePoseSha256', 'finalSourcePoseSha256',
                 'initialSourceRoleSha256', 'finalSourceRoleSha256', 'horizontalDistance', 'insideKnownPool',
                 'cameraLoadedSourceWater', 'sourceUnchanged', 'noSourceRegenerationAfterSelection',
                 'rawPreHold', 'initialPlayerHold', 'initialHoldReadiness'}, 'before-bind framing')
    require(value['policy'] == FRAMING_POLICY and value['insideKnownPool'] is True
            and value['cameraLoadedSourceWater'] is True and value['sourceUnchanged'] is True
            and value['noSourceRegenerationAfterSelection'] is True
            and number(value['horizontalDistance']) and abs(value['horizontalDistance'] - 8) <= 1e-4,
            'actual before-bind framing policy, fixed distance, loaded water or immutable source evidence differs')
    position(value['schoolCenter'])
    for state in (value['rawPreHold'], value['initial'], value['final']):
        keys(state, {'player', 'eye', 'camera', 'cameraSha256', 'projectionSha256', 'renderFrame'}, 'actual framing state')
        for name in ('player', 'eye', 'camera'): position(state[name])
        require(sha256_value(state['cameraSha256']) and sha256_value(state['projectionSha256'])
                and integer(state['renderFrame'], 1, 10**12), 'actual framing hashes/native frame token missing')
    raw, initial, final = value['rawPreHold'], value['initial'], value['final']
    hold = player_anchor(value['initialPlayerHold'], active=False)
    require(hold['target'] == initial['player'] == raw['player']
            and abs(raw['player']['y'] - initial['player']['y']) <= 1e-6
            and abs(raw['eye']['y'] - initial['eye']['y']) <= 1e-6,
            'closed initial player hold does not preserve the actual original foot/eye pose')
    readiness = value['initialHoldReadiness']
    keys(readiness, {'policy', 'tickLimit', 'polls', 'stableDistinctTicks', 'observations', 'maxCameraEyeDelta'},
         'initial native-camera eye-agreement readiness')
    require(readiness['policy'] == INITIAL_HOLD_READINESS_POLICY and integer(readiness['tickLimit'], 80, 80)
            and integer(readiness['polls'], 1, 160) and integer(readiness['stableDistinctTicks'], 2, 2)
            and number(readiness['maxCameraEyeDelta']) and isinstance(readiness['observations'], list)
            and len(readiness['observations']) == 2, 'initial hold readiness is missing, unbounded or claims another policy')
    observed_deltas = []
    for observed in readiness['observations']:
        keys(observed, {'clientTick', 'renderFrame', 'camera', 'eye'}, 'distinct initial hold observation')
        require(integer(observed['clientTick'], 1, 10**12) and integer(observed['renderFrame'], 1, 10**12),
                'initial hold observation has no actual tick/native frame token')
        position(observed['camera']); position(observed['eye'])
        delta = math.dist(tuple(observed['camera'][axis] for axis in ('x', 'y', 'z')),
                          tuple(observed['eye'][axis] for axis in ('x', 'y', 'z')))
        require(delta <= 1e-4, 'native camera did not naturally agree with the held player eye')
        observed_deltas.append(delta)
    first, second = readiness['observations']
    require(first['clientTick'] < second['clientTick'] <= first['clientTick'] + 80
            and first['renderFrame'] < second['renderFrame']
            and raw['renderFrame'] <= first['renderFrame'] and second['renderFrame'] <= initial['renderFrame']
            and final['renderFrame'] > initial['renderFrame']
            and readiness['maxCameraEyeDelta'] + 1e-12 >= max(observed_deltas)
            and math.dist(tuple(initial['camera'][axis] for axis in ('x', 'y', 'z')),
                          tuple(initial['eye'][axis] for axis in ('x', 'y', 'z'))) <= 1e-4,
            'initial readiness reused a tick/frame, accepted a stale hold, exceeded its limit or did not bind the settled native camera')
    for kind in ('Pose', 'Role'):
        require(sha256_value(value['initialSource' + kind + 'Sha256'])
                and value['initialSource' + kind + 'Sha256'] == value['finalSource' + kind + 'Sha256'],
                'original world-space source pose or producer roles changed while framing')
    center = value['schoolCenter']
    for name, tolerance in (('player', 1e-6), ('eye', 1e-6), ('camera', 1e-4)):
        require(abs(final[name]['y'] - initial[name]['y']) <= tolerance, 'framing changed an actual player/eye/camera height')
    dx, dz = initial['eye']['x'] - center['x'], initial['eye']['z'] - center['z']
    initial_distance = math.hypot(dx, dz)
    require(number(initial_distance) and initial_distance > 1e-9, 'initial school-view direction is undefined')
    expected_x, expected_z = center['x'] + dx / initial_distance * 8, center['z'] + dz / initial_distance * 8
    for name in ('player', 'eye', 'camera'):
        p = final[name]
        require(180 <= p['x'] < 212 and 75 <= p['y'] < 80 and -16 <= p['z'] < 16,
                'final actual player/eye/camera is outside the known source-water pool')
        require(abs(p['x'] - expected_x) <= 1e-4 and abs(p['z'] - expected_z) <= 1e-4,
                'final actual framing did not follow the fixed initial school-view direction')
        if name in ('eye', 'camera'):
            require(abs(math.hypot(p['x'] - center['x'], p['z'] - center['z']) - 8) <= 1e-4,
                    'actual final eye/camera horizontal school distance is not eight blocks')
    return value


def extraction_evidence(value, selection):
    keys(value, {'sourceQuads', 'expectedVertices', 'actualVertices', 'sourceZeroAlphaQuads',
                 'sourceNonfiniteQuads', 'snapshotCounters'}, 'full-source extraction diagnostics')
    require(all(integer(value[name]) for name in ('sourceQuads', 'expectedVertices', 'actualVertices',
                      'sourceZeroAlphaQuads', 'sourceNonfiniteQuads'))
            and 0 < value['sourceQuads'] <= 8192
            and value['sourceQuads'] * 6 == value['expectedVertices'] == value['actualVertices']
            and value['sourceZeroAlphaQuads'] == 0 and value['sourceNonfiniteQuads'] == 0,
            'original source quads were empty, nonfinite or lost during extraction')
    counters = value['snapshotCounters']
    names = {'generation', 'sourcePrefixFaces', 'groupsTested', 'groupsRejected', 'facesRejectedByGroups',
             'unknownBoundsGroups', 'invalidMetadataBatches', 'animalsRejectedBySourceCap', 'animalsRejectedByOutputBudget',
             'facesDeliveredToInterpolation', 'interpolatedVertices', 'staleWorld'}
    keys(counters, names, 'actual snapshot extraction counters')
    require(all(integer(counters[name]) for name in names - {'staleWorld'})
            and counters['staleWorld'] is False and counters['generation'] == 1
            and counters['sourcePrefixFaces'] == value['sourceQuads']
            and counters['groupsTested'] == selection['selectedAnimals']
            and counters['facesDeliveredToInterpolation'] == value['sourceQuads']
            and 0 <= counters['interpolatedVertices'] <= value['sourceQuads'] * 4
            and counters['interpolatedVertices'] % 4 == 0
            and all(counters[name] == 0 for name in ('groupsRejected', 'facesRejectedByGroups', 'unknownBoundsGroups',
                     'invalidMetadataBatches', 'animalsRejectedBySourceCap', 'animalsRejectedByOutputBudget')),
            'snapshot extraction rejected, truncated, miscounted or interpolated incomplete source quads')
    return value


def player_anchor(value, *, active):
    keys(value, {'policy', 'active', 'closed', 'target', 'yaw', 'pitch', 'endClientTicks', 'immediateApplications',
                 'poseCorrections', 'worldOwnershipVerified', 'playerOwnershipVerified', 'ownerThreadVerified',
                 'violations', 'previousPoseSynchronized', 'velocityZero', 'nativeCameraUnmodified',
                 'lastBefore', 'lastAfter', 'maxPositionCorrection', 'maxVelocity'}, 'constructed player anchor')
    require(value['policy'] == ANCHOR_POLICY and value['active'] is active and value['closed'] is (not active)
            and all(value[name] is True for name in ('worldOwnershipVerified', 'playerOwnershipVerified',
                    'ownerThreadVerified', 'previousPoseSynchronized', 'velocityZero', 'nativeCameraUnmodified'))
            and integer(value['violations'], 0, 0)
            and all(integer(value[name], 0, 10_000) for name in ANCHOR_COUNTERS)
            and value['endClientTicks'] + value['immediateApplications'] <= 10_000
            and value['poseCorrections'] <= value['endClientTicks'] + value['immediateApplications']
            and value['endClientTicks'] > 0 and number(value['yaw'], -float('inf'))
            and number(value['pitch'], -float('inf')) and number(value['maxPositionCorrection']) and number(value['maxVelocity']),
            'player anchor was inactive, unclosed, unowned, invalid, unbounded or changed native camera state')
    position(value['target'])
    pose_keys = {'position', 'previousPosition', 'tickPreviousPosition', 'velocity', 'yaw', 'pitch', 'previousYaw', 'previousPitch'}
    for name in ('lastBefore', 'lastAfter'):
        pose = value[name]; keys(pose, pose_keys, 'actual player anchor pose')
        for field in ('position', 'previousPosition', 'tickPreviousPosition', 'velocity'): position(pose[field])
        require(all(number(pose[field], -float('inf')) for field in ('yaw', 'pitch', 'previousYaw', 'previousPitch')),
                'player anchor pose contains nonfinite rotations')
    after = value['lastAfter']
    require(all(after[field] == value['target'] for field in ('position', 'previousPosition', 'tickPreviousPosition'))
            and all(component == 0 for component in after['velocity'].values())
            and after['yaw'] == after['previousYaw'] == value['yaw']
            and after['pitch'] == after['previousPitch'] == value['pitch'],
            'actual player position, both previous poses, velocity or rotations were not synchronized to the anchor')
    return value


def validate_material_report(report, *, production_sha256, qa_source_sha256, qa_class_sha256,
                             requested_shader_pack, evidence_root):
    """Validate retained native captures and completed CPU forwarding, not perceived appearance."""
    keys(report, ROOT_KEYS, 'diagnostic report')
    require(all(sha256_value(value) for value in (production_sha256, qa_source_sha256, qa_class_sha256)),
            'explicit production and frozen QA identities required')
    require(type(report['schemaVersion']) is int and report['schemaVersion'] == 1
            and report['policy'] == POLICY and report['status'] == 'captures_completed_requires_visual_review'
            and report['productionJarSha256'] == production_sha256
            and report['qaSourceSha256'] == qa_source_sha256 and report['qaClassSha256'] == qa_class_sha256
            and report['roleAbiPolicy'] == ROLE_ABI_POLICY
            and report['requestedShaderPack'] == requested_shader_pack
            and report['clockPolicy'] == CLOCK_POLICY and report['worldClosedNormally'] is True
            and report['waterSurfaceIntegrationTested'] is False
            and report['compatibilityAcceptance'] is False and report['performanceAcceptance'] is False
            and report['gpuCompletionClaimed'] is False and report['sourceScope'] == SOURCE_SCOPE
            and report['coreSemanticScope'] == CORE_SEMANTIC_SCOPE
            and report['compositingLimitation'] == COMPOSITING_LIMITATION,
            'diagnostic identity, explicit scope or lifecycle differs')
    cloud = report['cloudOptionSetup']
    keys(cloud, {'policy', 'before', 'configured', 'restored', 'configuredBeforeEvidence', 'restoredFinally'},
         'isolated vanilla cloud setup/cleanup')
    require(cloud['policy'] == CLOUD_OPTION_POLICY and cloud['before'] in ('OFF', 'FAST', 'FANCY')
            and cloud['configured'] == 'FANCY' and cloud['restored'] == cloud['before']
            and cloud['configuredBeforeEvidence'] is True and cloud['restoredFinally'] is True,
            'vanilla FANCY must be configured before evidence and original option restored in finally')
    source_validation = report['sourceValidation']
    keys(source_validation, {'sourceWater', 'checkedVertices', 'checkedCells'}, 'source water validation')
    require(source_validation['sourceWater'] is True and integer(source_validation['checkedVertices'], 1)
            and integer(source_validation['checkedCells'], 1), 'complete source water validation is missing')
    selection = report['sourceSelection']; keys(selection, SELECTION_KEYS, 'bounded complete-animal selection')
    numeric_selection = SELECTION_KEYS - {'sourceBudgetAppliedBeforeSelection', 'topologyCases', 'prepPolicy', 'populationPolicy'}
    require(all(integer(selection[name]) for name in numeric_selection)
            and 80 <= selection['prepTickCount'] <= 240 and selection['prepPolicy'] == PREP_POLICY
            and selection['sourcePrefixCap'] == 8192 and selection['sourceBudgetAppliedBeforeSelection'] is True
            and selection['retainedAnimalCap'] == 24 and selection['populationPolicy'] == POPULATION_POLICY
            and 0 < selection['selectedAnimals'] <= selection['originalVisibleAnimals'] <= 24
            and 0 < selection['originalQuadBudget'] and selection['originalReadBudget'] == 256
            and selection['originalSwarmQuadCount'] <= selection['originalQuadBudget']
            and selection['originalBlockReads'] <= selection['originalReadBudget']
            and selection['excludedEffectQuads'] <= selection['originalSwarmQuadCount']
            and selection['excludedBySourceCapAnimalGroups'] + selection['selectedAnimals'] <= selection['originalVisibleAnimals'],
            'original budgets, source-prefix cap or complete-animal selection evidence differs')
    topology = selection['topologyCases']; keys(topology, TOPOLOGY_MAX_QUADS, 'four retained topology cases')
    topology_counts = {role: 0 for role in ROLES}; topology_animals = 0
    for name, max_quads in TOPOLOGY_MAX_QUADS.items():
        case = topology[name]; keys(case, {'animals', 'roleVertexCounts'}, 'topology case')
        require(integer(case['animals'], 1), 'each detailed/reduced fish/jelly topology must be present')
        counts = case['roleVertexCounts']; role_counts(counts, source=True)
        require(all(value % 6 == 0 for value in counts.values())
                and sum(counts.values()) == case['animals'] * max_quads * 6,
                'topology source does not retain every original producer quad')
        topology_animals += case['animals']
        for role in ROLES: topology_counts[role] += counts[role]
    require(topology_animals == selection['selectedAnimals'], 'selected animal count differs from the four retained topology cases')
    framing = framing_evidence(report['framing'])
    extraction = extraction_evidence(report['extractionDiagnostics'], selection)
    anchor = player_anchor(report['playerAnchor'], active=False)
    require(anchor['target'] == framing['final']['player']
            and abs(anchor['target']['y'] - framing['initial']['player']['y']) <= 1e-6,
            'closed player-anchor target differs from the final actual framing or preserved foot height')
    frames = report['frames']
    require(isinstance(frames, list) and len(frames) == 6, 'exactly six ordered material controls are required')
    root = Path(evidence_root).absolute()
    require(root == root.resolve() and root.is_dir(), 'evidence root must be the isolated real directory')
    identity = None; previous_clock = None; previous_serial = 0; previous_anchor = None; seen = set(); images = []
    for index, frame in enumerate(frames):
        keys(frame, FRAME_KEYS, 'frame')
        route = ROUTES[index % 3]; halo = index < 3
        require(frame['name'] == FRAMES[index] and frame['coreRoute'] == route
                and frame['haloVisible'] is halo and frame['bodyRoute'] == 'ENTITIES_TRANSLUCENT'
                and frame['haloRoute'] == 'ENTITIES_TRANSLUCENT'
                and frame['referenceOriginalSingleCallback'] is (index == 0),
                'core routing, fixed body/halo path, reference callback or halo order differs')
        frame_anchor = player_anchor(frame['playerAnchor'], active=True)
        require(all(frame_anchor[name] == anchor[name] for name in ('target', 'yaw', 'pitch')),
                'actual player anchor target or rotation changed across captures/closure')
        if previous_anchor is not None:
            require(frame_anchor['endClientTicks'] > previous_anchor['endClientTicks']
                    and all(frame_anchor[name] >= previous_anchor[name] for name in ANCHOR_COUNTERS),
                    'player-anchor capture ticks did not advance or its counters reset')
        require(all(frame_anchor[name] <= anchor[name] for name in ANCHOR_COUNTERS),
                'closed player anchor lost previously captured tick/correction counters')
        previous_anchor = frame_anchor
        hashes = tuple(frame[name] for name in ('payloadSha256', 'roleSha256', 'cameraSha256', 'projectionSha256',
                                               'controlsSha256', 'sourcePoseSha256', 'sourceRoleSha256'))
        require(all(sha256_value(value) for value in hashes), 'original pose/role/camera/projection hash missing')
        require(frame['cameraSha256'] == framing['final']['cameraSha256']
                and frame['projectionSha256'] == framing['final']['projectionSha256']
                and frame['sourcePoseSha256'] == framing['finalSourcePoseSha256']
                and frame['sourceRoleSha256'] == framing['finalSourceRoleSha256'],
                'captured frozen source or actual final camera/projection does not match before-bind framing')
        counts = frame['sourceVertexCounts']; role_counts(counts, source=True)
        require(counts == topology_counts, 'frozen packed roles do not retain all four complete topology cases')
        require(sum(counts.values()) == extraction['expectedVertices'] == extraction['actualVertices'],
                'captured role vertices differ from complete original-source extraction')
        require(frame['sourceValidation'] == source_validation
                and all(type(frame['sourceValidation'][name]) is int for name in ('checkedVertices', 'checkedCells'))
                and frame['sourceValidation']['sourceWater'] is True
                and source_validation['checkedVertices'] * 3 == sum(counts.values()) * 2
                and source_validation['checkedCells'] >= sum(counts.values()) // 6
                and sum(counts.values()) <= min(selection['sourcePrefixCap'], selection['originalSwarmQuadCount']) * 6,
                'fresh four-corner source-water validation changed, omitted quads, or exceeds the source prefix')
        ownership(frame['ownership'])
        current_identity = (hashes, counts, frame['ownership'])
        if identity is None: identity = current_identity
        else: require(current_identity == identity, 'source payload, semantic roles, camera, projection or saved/effective ownership changed')
        iris = frame['irisState']
        keys(iris, {'irisPresent', 'shaderPackInUse', 'packName', 'fallback', 'storedErrorPresent'}, 'Iris state')
        require(iris == {'irisPresent': True, 'shaderPackInUse': True, 'packName': requested_shader_pack,
                         'fallback': False, 'storedErrorPresent': False}
                and all(type(iris[name]) is bool for name in ('irisPresent', 'shaderPackInUse', 'fallback', 'storedErrorPresent')),
                'requested shader is inactive, in fallback or has an error')
        clock = frame['shaderClock']; keys(clock, {'policy', 'frameTimeCounter', 'lastFrameTime'}, 'live shader clock')
        require(clock['policy'] == CLOCK_POLICY and number(clock['frameTimeCounter']) and number(clock['lastFrameTime'])
                and (previous_clock is None or clock['frameTimeCounter'] > previous_clock),
                'Iris shader clock froze, reset or was nonfinite')
        previous_clock = clock['frameTimeCounter']
        submission = frame['submission']
        keys(submission, {'frameSerial', 'completedMainCalls', 'completedForwardedVertices', 'completedVertexCounts',
                          'routeCalls', 'routeVertices', 'shadowCalls', 'nativeCalls', 'lodCalls',
                          'gpuCompletionClaimed', 'imageFrameBinding'}, 'completed role forwarding')
        require(integer(submission['frameSerial'], 1, 10**12) and submission['frameSerial'] > previous_serial
                and submission['gpuCompletionClaimed'] is False
                and submission['imageFrameBinding'] == FRAME_BINDING
                and all(integer(submission[name], 0, 0) for name in ('shadowCalls', 'nativeCalls', 'lodCalls')),
                'capture lacks a new completed main frame, mixes routes, or claims GPU completion')
        previous_serial = submission['frameSerial']
        expected_counts = dict(counts)
        if not halo: expected_counts['SOFT_HALO'] = 0
        completed = submission['completedVertexCounts']; role_counts(completed, source=False)
        require(completed == expected_counts and integer(submission['completedForwardedVertices'])
                and submission['completedForwardedVertices'] == sum(expected_counts.values()),
                'completed forwarding changed or truncated body/core/source triangles beyond hidden halo')
        calls = {'entity': 1, 'particle': int(route == ROUTES[1]), 'emissive': int(route == ROUTES[2])}
        vertices = {'entity': counts['LIT_BODY'] + (counts['SOFT_HALO'] if halo else 0), 'particle': 0, 'emissive': 0}
        vertices[ROUTE_KEYS[index % 3]] += counts['ORGANISM_CORE']
        keys(submission['routeCalls'], ROUTE_KEYS, 'completed route calls')
        keys(submission['routeVertices'], ROUTE_KEYS, 'completed route vertices')
        require(all(integer(value, 0, 2) for value in submission['routeCalls'].values())
                and all(integer(value) and value % 3 == 0 for value in submission['routeVertices'].values())
                and submission['routeCalls'] == calls and submission['routeVertices'] == vertices
                and integer(submission['completedMainCalls'], 1, 2)
                and submission['completedMainCalls'] == sum(calls.values()), 'completed route allocation differs from exact semantic source counts')
        require(isinstance(frame['screenshot'], str) and frame['screenshot'], 'actual screenshot path missing')
        path = Path(frame['screenshot'])
        if not path.is_absolute(): path = root / path
        require(not any(p.is_symlink() or getattr(p, 'is_junction', lambda: False)() for p in (path, *path.parents)),
                'capture path traverses a link')
        path = path.resolve()
        require(path.is_relative_to(root) and path.suffix.lower() == '.png' and path not in seen
                and path.is_file() and png_dimensions(path) == (1920, 1080), 'native screenshot is absent, aliased, outside the run or invalid')
        seen.add(path)
        with path.open('rb') as stream: image_sha = hashlib.file_digest(stream, 'sha256').hexdigest()
        images.append({'name': frame['name'], 'file': path.relative_to(root).as_posix(), 'sha256': image_sha})
    return {'status': 'constructed_material_diagnostic_completed_requires_visual_review', 'policy': POLICY,
            'images': images, 'compatibilityAcceptance': False, 'performanceAcceptance': False,
            'gpuCompletionClaimed': False, 'compositingLimitation': COMPOSITING_LIMITATION}
