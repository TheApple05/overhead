"""Explicit P26 synthetic UV2 witnesses; old P25 fixture/entry remains independently required."""
import copy
from pathlib import Path
import sys
import unittest
sys.path.insert(0,str(Path(__file__).resolve().parents[1]))
from photon_body_minimum_evidence import (PRODUCTION_SHA, PRESENTATION_POLICY, POLICY, EXPECTED_POLICY, COUNTERS, ROLES, validate_photon_body_minimum)
from photon_presentation_evidence import validate_photon_presentation
from test_photon_presentation_evidence import fixture as p25_fixture

def fixture():
    main=p25_fixture();base=main['photonPresentation'];base['productionJarSha256']=PRODUCTION_SHA;base['policy']=PRESENTATION_POLICY
    totals=dict.fromkeys(COUNTERS,0);points=[];phases=0
    for index,point in enumerate(base['checkpoints']):
        point['policy']=dict(EXPECTED_POLICY)
        for binding in point['actualBindings']:binding['framePolicy']=dict(EXPECTED_POLICY)
        delta=dict.fromkeys(COUNTERS,0)
        if index%2:
            phases+=1;delta.update(bodyCallbacks=1,bodyCallbackReturns=1,bodyEmitterReturns=1,uv2Calls=6,bodyVertices=6)
            for key in COUNTERS:totals[key]+=delta[key]
        def bins(kind,count):
            body=({'0,240':3*count,'240,240':3*count} if kind=='source' else {'192,240':3*count,'240,240':3*count}
                  if kind=='forwarded' else {'0':3*count,'192':3*count}) if count else {}
            return {role:dict(body) if role=='LIT_BODY' else {} for role in ROLES}
        points.append({'name':point['name'],'counters':dict(totals),'phaseDelta':delta,'capturedBodyFloor':192,
            'sourceUv2':bins('source',phases),'forwardedUv2':bins('forwarded',phases),'blockDeltas':bins('deltas',phases),
            'sourceUv2Delta':bins('source',1 if index%2 else 0),'forwardedUv2Delta':bins('forwarded',1 if index%2 else 0),
            'blockDeltasDelta':bins('deltas',1 if index%2 else 0)})
    main['photonBodyMinimum']={'schemaVersion':1,'policy':POLICY,'status':'actual_body_floor_observed_requires_natural_visual_review',
        'productionJarSha256':PRODUCTION_SHA,'checkpoints':points,'worldClosedNormally':True,'gpuCompletionClaimed':False,'performanceAcceptance':False}
    return main

class PhotonBodyMinimumTest(unittest.TestCase):
    def rejected(self,mutate):
        main=fixture();mutate(main)
        with self.assertRaises(ValueError):validate_photon_body_minimum(main)
    def test_p26_actual_returned_uv2_is_additional_evidence_not_a_visual_or_gpu_pass(self):
        result=validate_photon_body_minimum(fixture())
        self.assertTrue(result['actualForwardedUv2Observed']);self.assertEqual(result['actualCapturedBodyFloor'],192)
        self.assertFalse(result['naturalVisualAcceptance']);self.assertFalse(result['gpuCompletionClaimed'])
    def test_p25_and_p26_are_explicit_and_cannot_relabel_each_others_evidence(self):
        validate_photon_presentation(p25_fixture())
        with self.assertRaises(ValueError):validate_photon_presentation(fixture())
        with self.assertRaises(ValueError):validate_photon_body_minimum(p25_fixture())
        self.rejected(lambda m:m['photonPresentation'].update(productionJarSha256='a02fd8fb55be32382ac99dbc30b3150e2fa66bd8a6d489466350d1ee5a658c66'))
    def test_captured_policy_actual_callback_floor_and_positive_new_returns_are_required(self):
        self.rejected(lambda m:m['photonPresentation']['checkpoints'][1]['policy'].update(bodyBlockLightFloor=128))
        self.rejected(lambda m:m['photonPresentation']['checkpoints'][1]['actualBindings'][0]['framePolicy'].update(bodyBlockLightFloor=128))
        self.rejected(lambda m:m['photonBodyMinimum']['checkpoints'][1].update(capturedBodyFloor=128))
        for key in ('bodyCallbacks','bodyCallbackReturns','bodyEmitterReturns','uv2Calls','bodyVertices'):
            self.rejected(lambda m,key=key:m['photonBodyMinimum']['checkpoints'][1]['phaseDelta'].update({key:0}))
    def test_actual_source_floor_brighter_eye_original_sky_and_nonbody_contract_is_exact(self):
        for light in ({'128,240':3,'240,240':3},{'192,224':3,'240,240':3},{'192,240':6}):
            self.rejected(lambda m,light=light:m['photonBodyMinimum']['checkpoints'][1]['forwardedUv2'].update(LIT_BODY=light))
        self.rejected(lambda m:m['photonBodyMinimum']['checkpoints'][1]['blockDeltas'].update(LIT_BODY={'192':6}))
        self.rejected(lambda m:m['photonBodyMinimum']['checkpoints'][1]['forwardedUv2'].update(ORGANISM_CORE={'240,240':3}))
    def test_phase_counts_histograms_callback_lifetime_and_program_totals_reconcile(self):
        self.rejected(lambda m:m['photonBodyMinimum']['checkpoints'][1]['sourceUv2Delta'].update(LIT_BODY={'0,240':6}))
        self.rejected(lambda m:m['photonBodyMinimum']['checkpoints'][3]['counters'].update(bodyVertices=3))
        self.rejected(lambda m:m['photonBodyMinimum']['checkpoints'].reverse())
        for key in ('shadowCallbacks','staleCallbacks','failedStreams'):
            self.rejected(lambda m,key=key:m['photonBodyMinimum']['checkpoints'][1]['phaseDelta'].update({key:1}))
        self.rejected(lambda m:m['photonBodyMinimum']['checkpoints'][1]['counters'].update(uv2Calls=True))
        self.rejected(lambda m:m['photonBodyMinimum'].update(worldClosedNormally=False))
        self.rejected(lambda m:m['photonBodyMinimum'].update(gpuCompletionClaimed=True))
        self.rejected(lambda m:m.pop('photonBodyMinimum'))

if __name__=='__main__':unittest.main()
