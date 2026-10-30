import copy
import unittest
import sys
from pathlib import Path
sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from photon_presentation_evidence import (COUNT_KEYS, EXPECTED_POLICY, OPTIONAL_STATE, POLICY,
    PRODUCTION_SHA, ROLE_KEYS, POOL_SAVE_POLICY, validate_photon_presentation, validate_pool_transition_save)
from shader_compatibility_evidence import CHECKPOINTS


def fixture():
    startup = [{'pipeline': 'overhead:pipeline/iris/' + str(index),
                'program': 'ENTITIES_TRANSLUCENT' if index < 4 else 'PARTICLES_TRANSLUCENT' if index < 8 else 'EMISSIVE_ENTITIES',
                'assignmentGeneration': index + 1} for index in range(10)]
    actual = [{**startup[index], 'afterTerrain': False, 'framePolicy': dict(EXPECTED_POLICY), 'optionalState': dict(OPTIONAL_STATE)} for index in (0, 8)]
    counts = dict.fromkeys(COUNT_KEYS, 0); roles = dict.fromkeys(ROLE_KEYS, 0); points = []
    for index, name in enumerate(CHECKPOINTS):
        delta = dict.fromkeys(COUNT_KEYS, 0); role_delta = dict.fromkeys(ROLE_KEYS, 0)
        if index % 2:
            delta.update(selectedCallbacks=2, selectedEntityCalls=2, selectedEntityVertices=9)
            role_delta['ENTITIES_TRANSLUCENT:LIT_BODY'] = 6
            role_delta['EMISSIVE_ENTITIES:ORGANISM_CORE'] = 3
            for key in counts: counts[key] += delta[key]
            for key in roles: roles[key] += role_delta[key]
        points.append({'name': name, 'policy': dict(EXPECTED_POLICY), 'optionalState': dict(OPTIONAL_STATE),
                       'counters': dict(counts), 'phaseDelta': delta, 'programRoleVertices': dict(roles),
                       'programRoleDelta': role_delta, 'actualBindings': [] if index == 0 else copy.deepcopy(actual), 'balanced': True})
    return {'poolTransitionConfigSave': {'policy':POOL_SAVE_POLICY,'maxRetries':3,'minimumClientTickGap':2,'retryCount':0,
        'status':'saved_and_verified','tickCounterDetached':True,'savedSettingsVerifiedInMemory':True,'savedSettingsVerifiedOnDisk':True,
        'failureClass':'','attempts':[{'index':0,'clientTick':0,'exceptionClass':'','succeeded':True,
            'memoryMatches':True,'diskMatches':True,'verificationPerformed':True}]}, 'photonPresentation': {'schemaVersion': 1, 'policy': POLICY,
        'status': 'runtime_observed_requires_natural_visual_review', 'checkpoints': points, 'worldClosedNormally': True,
        'gpuCompletionClaimed': False, 'performanceAcceptance': False, 'startupAssignmentCount': 10,
        'startupBindings': startup, 'completedAssignments': copy.deepcopy(startup), 'productionJarSha256': PRODUCTION_SHA,
        'assignmentFailures': [], 'assignmentFailureObservationValid': True,
        'fieldAbi': {'renderSetupField': 'net.minecraft.client.renderer.rendertype.RenderType.state',
                     'pipelineField': 'net.minecraft.client.renderer.rendertype.RenderSetup.pipeline'}}}


class PhotonEvidenceTest(unittest.TestCase):
    def rejected(self, mutate):
        value = fixture(); mutate(value['photonPresentation'])
        with self.assertRaises(ValueError): validate_photon_presentation(value)

    def test_complete_observations_remain_visual_review_only(self):
        result = validate_photon_presentation(fixture())
        self.assertEqual('runtime_observed_requires_natural_visual_review', result['status'])
        self.assertFalse(result['compatibilityAcceptance']); self.assertFalse(result['performanceAcceptance'])
        self.assertFalse(result['gpuCompletionClaimed'])

    def test_missing_or_forged_program_context_is_rejected(self):
        self.rejected(lambda value: value['checkpoints'][1].update(actualBindings=[]))
        self.rejected(lambda value: value['checkpoints'][1]['actualBindings'][1].update(program='UNKNOWN'))
        self.rejected(lambda value: value['checkpoints'][1]['actualBindings'][1].update(assignmentGeneration=100))
        self.rejected(lambda value: value.update(completedAssignments=[]))

    def test_optional_assignment_failure_or_wrong_readiness_is_rejected(self):
        self.rejected(lambda value: value['checkpoints'][0]['optionalState'].update(emissionReady=False))
        self.rejected(lambda value: value['checkpoints'][0]['policy'].update(emissiveCores=False))
        self.rejected(lambda value: value.update(startupBindings=value['startupBindings'][:8]))
        self.rejected(lambda value: value['completedAssignments'][2].update(assignmentGeneration=4))

    def test_recovered_failures_remain_bounded_class_only_diagnostics(self):
        value = fixture()
        value['photonPresentation']['assignmentFailures'] = [{'pipeline':'overhead:pipeline/iris/core_reverse',
            'program':'EMISSIVE_ENTITIES','exceptionClass':'java.lang.reflect.InvocationTargetException',
            'causeClasses':['java.lang.IllegalStateException'],'attempts':2}]
        self.assertFalse(validate_photon_presentation(value)['compatibilityAcceptance'])
        self.rejected(lambda ledger: ledger.update(assignmentFailures=[{'pipeline':'overhead:pipeline/iris/core_reverse',
            'program':'EMISSIVE_ENTITIES','exceptionClass':'java.lang.IllegalStateException',
            'causeClasses':[],'attempts':1,'message':'private details'}]))

    def test_disposable_save_retry_requires_exact_error_ticks_and_fresh_disk_verification(self):
        value = fixture()['poolTransitionConfigSave']
        denied = {'index':0,'clientTick':0,'exceptionClass':'java.nio.file.AccessDeniedException','succeeded':False,
                  'memoryMatches':False,'diskMatches':False,'verificationPerformed':False}
        value['attempts'][0].update(index=1,clientTick=2)
        value['attempts'].insert(0,denied);value['retryCount']=1
        validate_pool_transition_save(value)
        for key, replacement in (('exceptionClass','java.io.IOException'),('clientTick',True),('verificationPerformed',True)):
            invalid=copy.deepcopy(value);invalid['attempts'][0][key]=replacement
            with self.assertRaises(ValueError):validate_pool_transition_save(invalid)
        for key in ('savedSettingsVerifiedInMemory','savedSettingsVerifiedOnDisk','tickCounterDetached'):
            invalid=copy.deepcopy(value);invalid[key]=False
            with self.assertRaises(ValueError):validate_pool_transition_save(invalid)
        invalid=copy.deepcopy(value);invalid['attempts'][1]['clientTick']=1
        with self.assertRaises(ValueError):validate_pool_transition_save(invalid)
        invalid=copy.deepcopy(value);invalid['attempts'][0]['message']='private path'
        with self.assertRaises(ValueError):validate_pool_transition_save(invalid)

    def test_missing_callback_or_actual_return_coverage_is_rejected(self):
        self.rejected(lambda value: value['checkpoints'][1]['phaseDelta'].update(selectedCallbacks=0))
        self.rejected(lambda value: value['checkpoints'][1]['phaseDelta'].update(selectedEntityVertices=0))
        self.rejected(lambda value: value['checkpoints'][1]['programRoleDelta'].update({'EMISSIVE_ENTITIES:ORGANISM_CORE': 0}))

    def test_wrong_roles_native_lod_shadow_stale_and_imbalanced_counts_are_rejected(self):
        for key in ('selectedNativeVertices', 'legacyLodVertices', 'shadowVertices', 'staleVertices'):
            self.rejected(lambda value, key=key: value['checkpoints'][1]['phaseDelta'].update({key: 3}))
        for key in ('ENTITIES_TRANSLUCENT:SOFT_HALO', 'EMISSIVE_ENTITIES:LIT_BODY', 'PARTICLES_TRANSLUCENT:LEGACY'):
            self.rejected(lambda value, key=key: value['checkpoints'][1]['programRoleDelta'].update({key: 3}))
        self.rejected(lambda value: value['checkpoints'][1]['phaseDelta'].update(selectedEntityCalls=3))

    def test_phase_identity_lifecycle_and_typed_counter_guards(self):
        self.rejected(lambda value: value.update(productionJarSha256='0' * 64))
        self.rejected(lambda value: value.update(worldClosedNormally=False))
        self.rejected(lambda value: value.update(gpuCompletionClaimed=True))
        self.rejected(lambda value: value['checkpoints'][0]['counters'].update(selectedCallbacks=True))
        self.rejected(lambda value: value['checkpoints'][0]['policy'].update(softHalos=True))
        self.rejected(lambda value: value['checkpoints'].reverse())
        self.rejected(lambda value: value.update(assignmentFailureObservationValid=False))
        self.rejected(lambda value: value.update(assignmentFailures=[{'pipeline':'overhead:pipeline/iris/core_reverse',
            'program':'EMISSIVE_ENTITIES','exceptionClass':'C:/private/path','causeClasses':[],'attempts':1}]))
        self.rejected(lambda value: value.update(rejectedCheckpoint={'name':'natural-surface-start'}))


if __name__ == '__main__': unittest.main()
