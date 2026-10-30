"""Pure six-image material contracts. Never starts Java, shaders or a graphics context."""
import copy
from functools import lru_cache
import json
from pathlib import Path
import struct
import sys
import tempfile
import unittest
import zlib

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from shader_compatibility_evidence import CLOCK_POLICY
from shader_material_diagnostic_evidence import (ANCHOR_POLICY, COMPOSITING_LIMITATION, CORE_SEMANTIC_SCOPE, FRAME_BINDING, FRAMES, FRAMING_POLICY,
    INITIAL_HOLD_READINESS_POLICY,
    POLICY, POPULATION_POLICY, PREP_POLICY, ROLE_ABI_POLICY, ROLES, ROUTES, SOURCE_SCOPE, validate_material_report)


PRODUCTION = '1' * 64
QA_SOURCE = '2' * 64
QA_CLASS = '3' * 64
PACK = 'photon_v1.4.zip'


def anchor_snapshot(ticks, *, active):
    target = {'x': 196.5, 'y': 76.7, 'z': -8}
    after = {'position': dict(target), 'previousPosition': dict(target), 'tickPreviousPosition': dict(target),
             'velocity': {'x': 0, 'y': 0, 'z': 0}, 'yaw': 0, 'pitch': 8, 'previousYaw': 0, 'previousPitch': 8}
    before = copy.deepcopy(after); before['position']['y'] -= .01; before['velocity']['y'] = -.02
    return {'policy': ANCHOR_POLICY, 'active': active, 'closed': not active, 'target': target, 'yaw': 0, 'pitch': 8,
            'endClientTicks': ticks, 'immediateApplications': 2, 'poseCorrections': ticks,
            'worldOwnershipVerified': True, 'playerOwnershipVerified': True, 'ownerThreadVerified': True,
            'violations': 0, 'previousPoseSynchronized': True, 'velocityZero': True, 'nativeCameraUnmodified': True,
            'lastBefore': before, 'lastAfter': after, 'maxPositionCorrection': .01, 'maxVelocity': .02}


def initial_hold_snapshot():
    value = anchor_snapshot(4, active=False); value['target']['z'] = -5.5
    value['yaw'] = 45; value['pitch'] = 12
    for name in ('position', 'previousPosition', 'tickPreviousPosition'): value['lastAfter'][name] = dict(value['target'])
    value['lastAfter'].update(yaw=45, previousYaw=45, pitch=12, previousPitch=12)
    value['lastBefore'] = copy.deepcopy(value['lastAfter'])
    value['lastBefore']['position']['y'] -= .01; value['lastBefore']['velocity']['y'] = -.02
    return value


@lru_cache(maxsize=1)
def png_bytes():
    def chunk(kind, payload):
        return struct.pack('>I', len(payload)) + kind + payload + struct.pack('>I', zlib.crc32(kind + payload))
    header = struct.pack('>IIBBBBB', 1920, 1080, 8, 2, 0, 0, 0)
    pixels = (b'\0' + b'\x10\x20\x30' * 1920) * 1080
    return b'\x89PNG\r\n\x1a\n' + chunk(b'IHDR', header) + chunk(b'IDAT', zlib.compress(pixels)) + chunk(b'IEND', b'')


def fixture(root):
    topology = {name: {'animals': 1, 'roleVertexCounts': {'LEGACY': 0, 'LIT_BODY': body,
                'ORGANISM_CORE': core, 'SOFT_HALO': halo}} for name, body, core, halo in
                (('fish_detailed', 144, 12, 12), ('fish_reduced', 48, 12, 12),
                 ('jelly_detailed', 240, 24, 24), ('jelly_reduced', 48, 12, 12))}
    counts = {'LEGACY': 0, 'LIT_BODY': 480, 'ORGANISM_CORE': 60, 'SOFT_HALO': 60}
    water = {'sourceWater': True, 'checkedVertices': 400, 'checkedCells': 128}
    owner = {'saved': {'atmosphereOwner': 'AUTO', 'layeredClouds': False, 'depthWaterTint': False,
             'depthWaterStrength': .35, 'activity': 0, 'settingsMatchProductionDefaults': False},
             'effective': {'externalAtmosphere': True, 'cloudControlReplacingVanilla': False,
                           'depthTintEnabled': False, 'nativeCloudSetting': 'FANCY'},
             'fogEvidence': 'source_predicate_only_no_fog_buffer_comparison'}
    frames = []
    for index, name in enumerate(FRAMES):
        visible = index < 3; route = index % 3; submitted = dict(counts)
        if not visible: submitted['SOFT_HALO'] = 0
        route_vertices = {'entity': counts['LIT_BODY'] + (counts['SOFT_HALO'] if visible else 0), 'particle': 0, 'emissive': 0}
        route_vertices[('entity', 'particle', 'emissive')[route]] += counts['ORGANISM_CORE']
        path = root / (name + '.png'); path.write_bytes(png_bytes())
        frames.append({'name': name, 'coreRoute': ROUTES[route], 'haloVisible': visible,
            'bodyRoute': 'ENTITIES_TRANSLUCENT', 'haloRoute': 'ENTITIES_TRANSLUCENT',
            'referenceOriginalSingleCallback': index == 0, 'payloadSha256': 'a' * 64, 'roleSha256': 'b' * 64,
            'cameraSha256': 'c' * 64, 'projectionSha256': 'd' * 64, 'sourceVertexCounts': dict(counts),
            'controlsSha256': 'e' * 64, 'sourcePoseSha256': '4' * 64, 'sourceRoleSha256': '5' * 64,
            'playerAnchor': anchor_snapshot(20 + index * 24, active=True),
            'sourceValidation': dict(water), 'ownership': copy.deepcopy(owner),
            'irisState': {'irisPresent': True, 'shaderPackInUse': True, 'packName': PACK, 'fallback': False, 'storedErrorPresent': False},
            'shaderClock': {'policy': CLOCK_POLICY, 'frameTimeCounter': 100 + index, 'lastFrameTime': .016},
            'submission': {'frameSerial': 10 + index, 'completedMainCalls': 1 if route == 0 else 2,
                'completedForwardedVertices': sum(submitted.values()), 'completedVertexCounts': submitted,
                'routeCalls': {'entity': 1, 'particle': int(route == 1), 'emissive': int(route == 2)},
                'routeVertices': route_vertices, 'shadowCalls': 0, 'nativeCalls': 0, 'lodCalls': 0,
                'gpuCompletionClaimed': False, 'imageFrameBinding': FRAME_BINDING}, 'screenshot': str(path)})
    return {'schemaVersion': 1, 'policy': POLICY, 'status': 'captures_completed_requires_visual_review',
        'productionJarSha256': PRODUCTION, 'qaSourceSha256': QA_SOURCE, 'qaClassSha256': QA_CLASS,
        'roleAbiPolicy': ROLE_ABI_POLICY, 'requestedShaderPack': PACK, 'clockPolicy': CLOCK_POLICY,
        'worldClosedNormally': True, 'compatibilityAcceptance': False, 'performanceAcceptance': False,
        'cloudOptionSetup': {'policy': 'isolated-vanilla-cloud-fancy-before-capture-and-finally-restore-v1',
            'before': 'OFF', 'configured': 'FANCY', 'restored': 'OFF', 'configuredBeforeEvidence': True, 'restoredFinally': True},
        'gpuCompletionClaimed': False, 'waterSurfaceIntegrationTested': False, 'sourceScope': SOURCE_SCOPE,
        'playerAnchor': anchor_snapshot(160, active=False),
        'compositingLimitation': COMPOSITING_LIMITATION, 'coreSemanticScope': CORE_SEMANTIC_SCOPE, 'sourceValidation': water,
        'framing': {'policy': FRAMING_POLICY, 'schoolCenter': {'x': 196.5, 'y': 77.2, 'z': 0},
            'rawPreHold': {'player': {'x': 196.5, 'y': 76.7, 'z': -5.5}, 'eye': {'x': 196.5, 'y': 78.32, 'z': -5.5},
                           'camera': {'x': 196.5, 'y': 78.317084, 'z': -5.5}, 'cameraSha256': '7' * 64,
                           'projectionSha256': '9' * 64, 'renderFrame': 10},
            'initial': {'player': {'x': 196.5, 'y': 76.7, 'z': -5.5}, 'eye': {'x': 196.5, 'y': 78.32, 'z': -5.5},
                        'camera': {'x': 196.5, 'y': 78.32, 'z': -5.5}, 'cameraSha256': '8' * 64,
                        'projectionSha256': '9' * 64, 'renderFrame': 12},
            'final': {'player': {'x': 196.5, 'y': 76.7, 'z': -8}, 'eye': {'x': 196.5, 'y': 78.32, 'z': -8},
                      'camera': {'x': 196.5, 'y': 78.32, 'z': -8}, 'cameraSha256': 'c' * 64,
                      'projectionSha256': 'd' * 64, 'renderFrame': 52},
            'initialPlayerHold': initial_hold_snapshot(),
            'initialHoldReadiness': {'policy': INITIAL_HOLD_READINESS_POLICY, 'tickLimit': 80, 'polls': 4,
                'stableDistinctTicks': 2, 'maxCameraEyeDelta': .002916,
                'observations': [{'clientTick': tick, 'renderFrame': frame,
                    'camera': {'x': 196.5, 'y': 78.32, 'z': -5.5}, 'eye': {'x': 196.5, 'y': 78.32, 'z': -5.5}}
                    for tick, frame in ((11, 11), (12, 12))]},
            'initialSourcePoseSha256': '4' * 64, 'finalSourcePoseSha256': '4' * 64,
            'initialSourceRoleSha256': '5' * 64, 'finalSourceRoleSha256': '5' * 64,
            'horizontalDistance': 8, 'insideKnownPool': True, 'cameraLoadedSourceWater': True,
            'sourceUnchanged': True, 'noSourceRegenerationAfterSelection': True},
        'extractionDiagnostics': {'sourceQuads': 100, 'expectedVertices': 600, 'actualVertices': 600,
            'sourceZeroAlphaQuads': 0, 'sourceNonfiniteQuads': 0, 'snapshotCounters': {'generation': 1,
            'sourcePrefixFaces': 100, 'groupsTested': 4, 'groupsRejected': 0, 'facesRejectedByGroups': 0,
            'unknownBoundsGroups': 0, 'invalidMetadataBatches': 0, 'animalsRejectedBySourceCap': 0,
            'animalsRejectedByOutputBudget': 0, 'facesDeliveredToInterpolation': 100,
            'interpolatedVertices': 0, 'staleWorld': False}},
        'sourceSelection': {'originalSwarmQuadCount': 110, 'originalVisibleAnimals': 4, 'selectedAnimals': 4,
            'originalEffectGroups': 2, 'excludedEffectQuads': 10, 'excludedBySourceCapAnimalGroups': 0,
            'sourcePrefixCap': 8192, 'originalQuadBudget': 4096, 'originalReadBudget': 256,
            'originalBlockReads': 64, 'sourceBudgetAppliedBeforeSelection': True, 'topologyCases': topology,
            'prepTickCount': 80, 'prepPolicy': PREP_POLICY, 'retainedAnimalCap': 24,
            'populationPolicy': POPULATION_POLICY}, 'frames': frames}


def validate(report, root):
    return validate_material_report(report, production_sha256=PRODUCTION, qa_source_sha256=QA_SOURCE,
        qa_class_sha256=QA_CLASS, requested_shader_pack=PACK, evidence_root=root)


class ShaderMaterialEvidenceTests(unittest.TestCase):
    def test_isolated_cloud_setup_configures_fancy_and_restores_original_option(self):
        for original in ('OFF', 'FAST', 'FANCY'):
            with self.subTest(original=original), tempfile.TemporaryDirectory() as folder:
                root = Path(folder); report = fixture(root)
                report['cloudOptionSetup'].update(before=original, restored=original)
                validate(report, root)
        mutations = [lambda r: r.pop('cloudOptionSetup'),
            lambda r: r['cloudOptionSetup'].update(configured='OFF'),
            lambda r: r['cloudOptionSetup'].update(restored='FANCY'),
            lambda r: r['cloudOptionSetup'].update(configuredBeforeEvidence=False),
            lambda r: r['cloudOptionSetup'].update(restoredFinally=False),
            lambda r: r['cloudOptionSetup'].update(policy='persistent_shader_settings_override'),
            lambda r: r['frames'][0]['ownership']['effective'].update(nativeCloudSetting='OFF')]
        for index, mutate in enumerate(mutations):
            with self.subTest(mutation=index), tempfile.TemporaryDirectory() as folder:
                root = Path(folder); report = fixture(root); mutate(report)
                with self.assertRaises(ValueError): validate(report, root)

    def test_all_six_same_source_role_camera_projection_images_are_diagnostic_only(self):
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder); report = fixture(root); before = copy.deepcopy(report)
            result = validate(report, root)
            self.assertEqual(before, report); self.assertEqual(6, len(result['images']))
            self.assertIs(False, result['compatibilityAcceptance']); self.assertIs(False, result['performanceAcceptance'])
            self.assertIs(False, result['gpuCompletionClaimed'])
            self.assertNotIn(str(root), json.dumps(result))

    def test_order_reference_body_halo_and_core_routes_are_exact(self):
        mutations = [lambda r: r['frames'].reverse(), lambda r: r['frames'].pop(),
            lambda r: r['frames'][0].update(referenceOriginalSingleCallback=False),
            lambda r: r['frames'][1].update(referenceOriginalSingleCallback=True),
            lambda r: r['frames'][1].update(coreRoute='ENTITIES_TRANSLUCENT'),
            lambda r: r['frames'][1].update(bodyRoute='EMISSIVE_ENTITIES'),
            lambda r: r['frames'][1].update(haloRoute='PARTICLES_TRANSLUCENT'),
            lambda r: r['frames'][3].update(haloVisible=True)]
        for index, mutate in enumerate(mutations):
            with self.subTest(mutation=index), tempfile.TemporaryDirectory() as folder:
                root = Path(folder); report = fixture(root); mutate(report)
                with self.assertRaises(ValueError): validate(report, root)

    def test_original_payload_semantics_pose_projection_and_preferences_stay_identical(self):
        for key in ('payloadSha256', 'roleSha256', 'cameraSha256', 'projectionSha256', 'controlsSha256',
                    'sourcePoseSha256', 'sourceRoleSha256'):
            with self.subTest(key=key), tempfile.TemporaryDirectory() as folder:
                root = Path(folder); report = fixture(root); report['frames'][5][key] = 'f' * 64
                with self.assertRaises(ValueError): validate(report, root)
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder); report = fixture(root); report['frames'][5]['ownership']['saved']['activity'] = 1
            with self.assertRaises(ValueError): validate(report, root)

    def test_completed_forwarding_is_exact_source_triangles_except_hidden_halo(self):
        mutations = [lambda f: f['submission'].update(completedMainCalls=1),
            lambda f: f['submission'].update(completedForwardedVertices=0),
            lambda f: f['submission']['completedVertexCounts'].update(ORGANISM_CORE=3),
            lambda f: f['submission']['completedVertexCounts'].update(LIT_BODY=0),
            lambda f: f['submission']['routeCalls'].update(particle=0),
            lambda f: f['submission']['routeVertices'].update(particle=0),
            lambda f: f['submission']['routeVertices'].update(entity=24),
            lambda f: f['submission'].update(shadowCalls=1), lambda f: f['submission'].update(nativeCalls=1),
            lambda f: f['submission'].update(lodCalls=1), lambda f: f['submission'].update(gpuCompletionClaimed=True),
            lambda f: f['submission'].update(imageFrameBinding='GPU_fence_completed'),
            lambda f: f['submission'].update(frameSerial=10)]
        for index, mutate in enumerate(mutations):
            with self.subTest(mutation=index), tempfile.TemporaryDirectory() as folder:
                root = Path(folder); report = fixture(root); mutate(report['frames'][1])
                with self.assertRaises(ValueError): validate(report, root)
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder); report = fixture(root); report['frames'][3]['submission']['completedVertexCounts']['SOFT_HALO'] = 6
            with self.assertRaises(ValueError): validate(report, root)

    def test_legacy_fallback_partial_nontriangle_or_invalid_counts_are_rejected(self):
        for role, value in (('LEGACY', 3), ('LIT_BODY', 0), ('ORGANISM_CORE', 4), ('SOFT_HALO', -3),
                            ('LIT_BODY', True), ('LIT_BODY', 12.0), ('ORGANISM_CORE', 1_000_002)):
            with self.subTest(role=role, value=value), tempfile.TemporaryDirectory() as folder:
                root = Path(folder); report = fixture(root); report['frames'][0]['sourceVertexCounts'][role] = value
                with self.assertRaises(ValueError): validate(report, root)

    def test_source_water_and_preselection_budget_proof_cannot_be_replaced_by_surface_claims(self):
        mutations = [lambda r: r.update(waterSurfaceIntegrationTested=True),
            lambda r: r['sourceValidation'].update(sourceWater=False),
            lambda r: r['sourceValidation'].update(checkedCells=0),
            lambda r: r['frames'][5]['sourceValidation'].update(checkedVertices=25),
            lambda r: r['sourceSelection'].update(sourcePrefixCap=8193),
            lambda r: r['sourceSelection'].update(sourceBudgetAppliedBeforeSelection=False),
            lambda r: r['sourceSelection'].update(selectedAnimals=0),
            lambda r: r['sourceSelection'].update(originalReadBudget=1),
            lambda r: r['sourceSelection'].update(originalQuadBudget=1)]
        for index, mutate in enumerate(mutations):
            with self.subTest(mutation=index), tempfile.TemporaryDirectory() as folder:
                root = Path(folder); report = fixture(root); mutate(report)
                with self.assertRaises(ValueError): validate(report, root)

    def test_exact_active_pack_live_clock_and_shader_ownership_remain_required(self):
        mutations = [lambda f: f['irisState'].update(fallback=True), lambda f: f['irisState'].update(storedErrorPresent=True),
            lambda f: f['irisState'].update(packName='other.zip'), lambda f: f['irisState'].update(shaderPackInUse=False),
            lambda f: f['shaderClock'].update(frameTimeCounter=100), lambda f: f['shaderClock'].update(lastFrameTime=float('nan')),
            lambda f: f['shaderClock'].update(policy='frozen20'),
            lambda f: f['ownership']['effective'].update(depthTintEnabled=True),
            lambda f: f['ownership']['effective'].update(cloudControlReplacingVanilla=True)]
        for index, mutate in enumerate(mutations):
            with self.subTest(mutation=index), tempfile.TemporaryDirectory() as folder:
                root = Path(folder); report = fixture(root); mutate(report['frames'][1])
                with self.assertRaises(ValueError): validate(report, root)

    def test_all_four_topologies_are_retained_with_exact_sums_and_original_producer_caps(self):
        mutations = [lambda cases: cases.pop('fish_reduced'), lambda cases: cases['jelly_detailed'].update(animals=0),
            lambda cases: cases['fish_detailed']['roleVertexCounts'].update(LIT_BODY=6),
            lambda cases: cases['fish_reduced']['roleVertexCounts'].update(LIT_BODY=3),
            lambda cases: cases['fish_reduced']['roleVertexCounts'].update(LIT_BODY=72),
            lambda cases: cases['jelly_reduced'].update(animals=2)]
        for index, mutate in enumerate(mutations):
            with self.subTest(mutation=index), tempfile.TemporaryDirectory() as folder:
                root = Path(folder); report = fixture(root); mutate(report['sourceSelection']['topologyCases'])
                with self.assertRaises(ValueError): validate(report, root)

    def test_incomplete_producer_counts_and_incomplete_four_corner_or_cell_validation_fail(self):
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder); report = fixture(root)
            # Keep the claimed topology/packed totals equal while silently omitting one full quad.
            report['sourceSelection']['topologyCases']['fish_detailed']['roleVertexCounts']['LIT_BODY'] -= 6
            for frame in report['frames']: frame['sourceVertexCounts']['LIT_BODY'] -= 6
            with self.assertRaises(ValueError): validate(report, root)
        for checked_vertices, checked_cells in ((399, 128), (401, 128), (400, 99)):
            with self.subTest(vertices=checked_vertices, cells=checked_cells), tempfile.TemporaryDirectory() as folder:
                root = Path(folder); report = fixture(root)
                changed = {'sourceWater': True, 'checkedVertices': checked_vertices, 'checkedCells': checked_cells}
                report['sourceValidation'] = dict(changed)
                for frame in report['frames']: frame['sourceValidation'] = dict(changed)
                with self.assertRaises(ValueError): validate(report, root)

    def test_bounded_first_complete_topology_preparation_records_80_delayed120_and240(self):
        for ticks in (80, 120, 240):
            with self.subTest(ticks=ticks), tempfile.TemporaryDirectory() as folder:
                root = Path(folder); report = fixture(root); report['sourceSelection']['prepTickCount'] = ticks
                result = validate(report, root)
                self.assertEqual('constructed_material_diagnostic_completed_requires_visual_review', result['status'])
                self.assertIs(False, result['compatibilityAcceptance'])
                self.assertIs(False, result['performanceAcceptance'])

    def test_preparation_outside_bound_wrong_type_policy_missing_or_failed_cannot_pass(self):
        mutations = [lambda s: s.update(prepTickCount=79), lambda s: s.update(prepTickCount=241),
            lambda s: s.update(prepTickCount=False), lambda s: s.update(prepTickCount=80.0),
            lambda s: s.update(prepPolicy='best-looking-frame-after240'), lambda s: s.update(prepPolicy=False),
            lambda s: s.pop('prepTickCount'), lambda s: s.pop('prepPolicy')]
        for index, mutate in enumerate(mutations):
            with self.subTest(mutation=index), tempfile.TemporaryDirectory() as folder:
                root = Path(folder); report = fixture(root); mutate(report['sourceSelection'])
                with self.assertRaises(ValueError): validate(report, root)
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder); report = fixture(root); report['status'] = 'failed'
            with self.assertRaises(ValueError): validate(report, root)

    def test_actual_low_read_and_population_caps_are_exact_and_never_labeled_natural(self):
        mutations = [lambda s: s.update(originalReadBudget=768), lambda s: s.update(originalReadBudget=512),
            lambda s: s.update(originalBlockReads=257), lambda s: s.update(retainedAnimalCap=96),
            lambda s: s.update(retainedAnimalCap=True), lambda s: s.update(originalVisibleAnimals=25),
            lambda s: s.update(selectedAnimals=25), lambda s: s.pop('retainedAnimalCap'),
            lambda s: s.pop('populationPolicy'), lambda s: s.update(populationPolicy='natural_unforced_default'),
            lambda s: s.update(populationPolicy=False)]
        for index, mutate in enumerate(mutations):
            with self.subTest(mutation=index), tempfile.TemporaryDirectory() as folder:
                root = Path(folder); report = fixture(root); mutate(report['sourceSelection'])
                with self.assertRaises(ValueError): validate(report, root)

    def test_actual_fixed_eight_block_framing_preserves_height_source_and_loaded_pool(self):
        mutations = [lambda f: f.update(policy='automatic_best_view_search'),
            lambda f: f.update(horizontalDistance=7.9), lambda f: f.update(horizontalDistance=True),
            lambda f: f.update(insideKnownPool=False), lambda f: f.update(cameraLoadedSourceWater=False),
            lambda f: f.update(sourceUnchanged=False), lambda f: f.update(noSourceRegenerationAfterSelection=False),
            lambda f: f.update(finalSourcePoseSha256='f' * 64), lambda f: f.update(finalSourceRoleSha256='f' * 64),
            lambda f: f['final']['player'].update(y=76.71), lambda f: f['final']['eye'].update(y=78.33),
            lambda f: f['final']['camera'].update(y=78.33), lambda f: f['final']['camera'].update(x=212),
            lambda f: f['final']['eye'].update(z=-7.9), lambda f: f['final']['eye'].update(z=8),
            lambda f: f['initial']['eye'].update(z=0), lambda f: f['schoolCenter'].update(x=float('nan')),
            lambda f: f['final']['camera'].update(z=float('inf'))]
        for index, mutate in enumerate(mutations):
            with self.subTest(mutation=index), tempfile.TemporaryDirectory() as folder:
                root = Path(folder); report = fixture(root); mutate(report['framing'])
                with self.assertRaises(ValueError): validate(report, root)

    def test_all_frames_bind_the_final_actual_camera_projection_and_original_world_source(self):
        for field, final_key in (('cameraSha256', 'cameraSha256'), ('projectionSha256', 'projectionSha256')):
            with self.subTest(field=field), tempfile.TemporaryDirectory() as folder:
                root = Path(folder); report = fixture(root)
                # Stable wrong hashes across all frames still cannot bind to another final camera.
                for frame in report['frames']: frame[field] = 'f' * 64
                with self.assertRaises(ValueError): validate(report, root)
        for field in ('sourcePoseSha256', 'sourceRoleSha256'):
            with self.subTest(field=field), tempfile.TemporaryDirectory() as folder:
                root = Path(folder); report = fixture(root)
                for frame in report['frames']: frame[field] = 'f' * 64
                with self.assertRaises(ValueError): validate(report, root)

    def test_complete_source_extraction_rejects_every_loss_and_preserves_real_interpolation_counts(self):
        mutations = [lambda e: e.update(actualVertices=594), lambda e: e.update(expectedVertices=594),
            lambda e: e.update(sourceQuads=99), lambda e: e.update(sourceZeroAlphaQuads=1),
            lambda e: e.update(sourceNonfiniteQuads=1), lambda e: e['snapshotCounters'].update(generation=2),
            lambda e: e['snapshotCounters'].update(sourcePrefixFaces=99), lambda e: e['snapshotCounters'].update(groupsTested=3),
            lambda e: e['snapshotCounters'].update(groupsRejected=1), lambda e: e['snapshotCounters'].update(facesRejectedByGroups=1),
            lambda e: e['snapshotCounters'].update(unknownBoundsGroups=1), lambda e: e['snapshotCounters'].update(invalidMetadataBatches=1),
            lambda e: e['snapshotCounters'].update(animalsRejectedBySourceCap=1),
            lambda e: e['snapshotCounters'].update(animalsRejectedByOutputBudget=1),
            lambda e: e['snapshotCounters'].update(facesDeliveredToInterpolation=99),
            lambda e: e['snapshotCounters'].update(interpolatedVertices=399),
            lambda e: e['snapshotCounters'].update(interpolatedVertices=404), lambda e: e['snapshotCounters'].update(staleWorld=True)]
        for index, mutate in enumerate(mutations):
            with self.subTest(mutation=index), tempfile.TemporaryDirectory() as folder:
                root = Path(folder); report = fixture(root); mutate(report['extractionDiagnostics'])
                with self.assertRaises(ValueError): validate(report, root)
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder); report = fixture(root)
            report['extractionDiagnostics']['snapshotCounters']['interpolatedVertices'] = 400
            self.assertEqual('constructed_material_diagnostic_completed_requires_visual_review', validate(report, root)['status'])

    def test_player_anchor_is_active_at_every_capture_owned_and_closed_afterward(self):
        for field in ('worldOwnershipVerified', 'playerOwnershipVerified', 'ownerThreadVerified',
                      'previousPoseSynchronized', 'velocityZero', 'nativeCameraUnmodified'):
            for where in ('top', 'frame'):
                with self.subTest(field=field, where=where), tempfile.TemporaryDirectory() as folder:
                    root = Path(folder); report = fixture(root)
                    anchor = report['playerAnchor'] if where == 'top' else report['frames'][0]['playerAnchor']
                    anchor[field] = False
                    with self.assertRaises(ValueError): validate(report, root)
        mutations = [lambda r: r.pop('playerAnchor'), lambda r: r['playerAnchor'].update(active=True),
            lambda r: r['playerAnchor'].update(closed=False), lambda r: r['frames'][0]['playerAnchor'].update(active=False),
            lambda r: r['frames'][0]['playerAnchor'].update(closed=True),
            lambda r: r['playerAnchor'].update(violations=1),
            lambda r: r['playerAnchor'].update(policy='camera_override_or_nogravity')]
        for index, mutate in enumerate(mutations):
            with self.subTest(mutation=index), tempfile.TemporaryDirectory() as folder:
                root = Path(folder); report = fixture(root); mutate(report)
                with self.assertRaises(ValueError): validate(report, root)

    def test_player_anchor_synchronizes_actual_and_both_previous_poses_without_camera_writes(self):
        mutations = [lambda a: a['lastAfter']['position'].update(y=76.71),
            lambda a: a['lastAfter']['previousPosition'].update(x=196.6),
            lambda a: a['lastAfter']['tickPreviousPosition'].update(z=-7.9),
            lambda a: a['lastAfter']['velocity'].update(y=.01), lambda a: a['lastAfter'].update(yaw=1),
            lambda a: a['lastAfter'].update(previousYaw=1), lambda a: a['lastAfter'].update(pitch=9),
            lambda a: a['lastAfter'].update(previousPitch=9), lambda a: a['lastBefore']['position'].update(y=float('nan')),
            lambda a: a['lastBefore']['velocity'].update(y=float('inf')), lambda a: a.update(maxPositionCorrection=-1),
            lambda a: a.update(maxVelocity=float('nan'))]
        for index, mutate in enumerate(mutations):
            with self.subTest(mutation=index), tempfile.TemporaryDirectory() as folder:
                root = Path(folder); report = fixture(root); mutate(report['frames'][0]['playerAnchor'])
                with self.assertRaises(ValueError): validate(report, root)

    def test_player_anchor_target_angles_counters_and_final_framing_are_consistent(self):
        mutations = [lambda r: r['frames'][1]['playerAnchor'].update(endClientTicks=20),
            lambda r: r['frames'][0]['playerAnchor'].update(endClientTicks=0),
            lambda r: r['frames'][0]['playerAnchor'].update(endClientTicks=True),
            lambda r: r['playerAnchor'].update(endClientTicks=139),
            lambda r: r['frames'][0]['playerAnchor'].update(immediateApplications=10001),
            lambda r: r['frames'][0]['playerAnchor'].update(poseCorrections=-1),
            lambda r: r['frames'][1]['playerAnchor'].update(poseCorrections=19),
            lambda r: r['frames'][0]['playerAnchor'].update(poseCorrections=23),
            lambda r: r['playerAnchor'].update(endClientTicks=9999),
            lambda r: r['playerAnchor'].update(endClientTicks=10001)]
        for index, mutate in enumerate(mutations):
            with self.subTest(mutation=index), tempfile.TemporaryDirectory() as folder:
                root = Path(folder); report = fixture(root); mutate(report)
                with self.assertRaises(ValueError): validate(report, root)
        for where in ('top', 'frame'):
            with self.subTest(where=where), tempfile.TemporaryDirectory() as folder:
                root = Path(folder); report = fixture(root)
                value = report['playerAnchor'] if where == 'top' else report['frames'][1]['playerAnchor']
                value['target']['x'] += .01
                for field in ('position', 'previousPosition', 'tickPreviousPosition'): value['lastAfter'][field] = dict(value['target'])
                with self.assertRaises(ValueError): validate(report, root)
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder); report = fixture(root); value = report['frames'][1]['playerAnchor']; value['yaw'] = 1
            value['lastAfter']['yaw'] = value['lastAfter']['previousYaw'] = 1
            with self.assertRaises(ValueError): validate(report, root)

    def test_closed_original_player_hold_preserves_raw_camera_lag_before_a_separate_final_anchor(self):
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder); report = fixture(root); framing = report['framing']
            self.assertNotEqual(framing['rawPreHold']['camera']['y'], framing['rawPreHold']['eye']['y'])
            self.assertNotEqual(framing['initialPlayerHold']['yaw'], report['playerAnchor']['yaw'])
            self.assertNotEqual(framing['initialPlayerHold']['target'], report['playerAnchor']['target'])
            self.assertEqual('constructed_material_diagnostic_completed_requires_visual_review', validate(report, root)['status'])
        for field, value in (('active', True), ('closed', False), ('endClientTicks', 0)):
            with self.subTest(field=field), tempfile.TemporaryDirectory() as folder:
                root = Path(folder); report = fixture(root); report['framing']['initialPlayerHold'][field] = value
                with self.assertRaises(ValueError): validate(report, root)
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder); report = fixture(root)
            report['framing']['initialPlayerHold'] = copy.deepcopy(report['playerAnchor'])
            with self.assertRaises(ValueError): validate(report, root)

    def test_initial_hold_readiness_requires_distinct_tick_frame_eye_agreement_and_bounded_wait(self):
        mutations = [lambda f: f['initialHoldReadiness'].update(policy='forced_camera_pose'),
            lambda f: f['initialHoldReadiness'].update(tickLimit=81),
            lambda f: f['initialHoldReadiness'].update(polls=161),
            lambda f: f['initialHoldReadiness'].update(stableDistinctTicks=1),
            lambda f: f['initialHoldReadiness']['observations'][1].update(clientTick=11),
            lambda f: f['initialHoldReadiness']['observations'][1].update(renderFrame=11),
            lambda f: f['initialHoldReadiness']['observations'][1].update(clientTick=92),
            lambda f: f['initialHoldReadiness']['observations'][0]['camera'].update(y=78.321),
            lambda f: f['rawPreHold']['player'].update(y=76.71),
            lambda f: f['rawPreHold']['eye'].update(y=78.33),
            lambda f: f['initial'].update(renderFrame=11), lambda f: f['final'].update(renderFrame=12),
            lambda f: f['rawPreHold'].update(renderFrame=0),
            lambda f: f['initial']['camera'].update(y=78.319)]
        for index, mutate in enumerate(mutations):
            with self.subTest(mutation=index), tempfile.TemporaryDirectory() as folder:
                root = Path(folder); report = fixture(root); mutate(report['framing'])
                with self.assertRaises(ValueError): validate(report, root)

    def test_missing_aliased_outside_corrupt_or_wrong_size_pngs_are_rejected(self):
        for mutation in ('missing', 'alias', 'outside', 'corrupt'):
            with self.subTest(mutation=mutation), tempfile.TemporaryDirectory() as folder:
                root = Path(folder); report = fixture(root); first = Path(report['frames'][0]['screenshot'])
                if mutation == 'missing': first.unlink()
                elif mutation == 'alias': report['frames'][1]['screenshot'] = str(first)
                elif mutation == 'outside': report['frames'][0]['screenshot'] = str(root.parent / 'outside.png')
                else: first.write_bytes(b'not a PNG')
                with self.assertRaises((ValueError, OSError)): validate(report, root)

    def test_wrong_identity_lifecycle_extra_fields_or_any_acceptance_claim_fails(self):
        mutations = [lambda r: r.update(worldClosedNormally=False), lambda r: r.update(compatibilityAcceptance=True),
            lambda r: r.update(performanceAcceptance=True), lambda r: r.update(gpuCompletionClaimed=True),
            lambda r: r.update(roleAbiPolicy='material_uv_inference'), lambda r: r.update(productionJarSha256='f' * 64),
            lambda r: r.update(debugPrivatePath='private'), lambda r: r.update(sourceScope='partial_faces'),
            lambda r: r.update(coreSemanticScope='only_photophores_no_luminous_strands'),
            lambda r: r.update(compositingLimitation='unchanged_everywhere')]
        for index, mutate in enumerate(mutations):
            with self.subTest(mutation=index), tempfile.TemporaryDirectory() as folder:
                root = Path(folder); report = fixture(root); mutate(report)
                with self.assertRaises(ValueError): validate(report, root)


if __name__ == '__main__':
    unittest.main()
