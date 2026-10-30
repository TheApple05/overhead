"""P29 is a new exact contrast, never a reinterpretation of P26 floor192."""
import copy
from pathlib import Path
import sys
import unittest
sys.path.insert(0,str(Path(__file__).resolve().parents[1]))
from photon_body_maximum_evidence import PRODUCTION_SHA,PRESENTATION_POLICY,POLICY,RECEIPT_POLICY,EXPECTED_POLICY,validate_photon_body_maximum
from photon_body_minimum_evidence import floor_contract,validate_photon_body_minimum
from natural_animal_evidence import validate_natural_animal_receipts
from test_photon_body_minimum_evidence import fixture as minimum_fixture
from test_natural_animal_evidence import fixture as natural_fixture

def as_maximum(main):
    base=main['photonPresentation'];base.update(policy=PRESENTATION_POLICY,productionJarSha256=PRODUCTION_SHA)
    for point in base['checkpoints']:
        point['policy']=dict(EXPECTED_POLICY)
        for binding in point['actualBindings']:binding['framePolicy']=dict(EXPECTED_POLICY)
    ledger=main.pop('photonBodyMinimum');main['photonBodyMaximum']=ledger
    ledger.update(policy=POLICY,productionJarSha256=PRODUCTION_SHA)
    for point in ledger['checkpoints']:
        point['capturedBodyFloor']=240
        for suffix in ('','Delta'):
            count=sum(point['sourceUv2'+suffix]['LIT_BODY'].values())//6
            point['forwardedUv2'+suffix]['LIT_BODY']={'240,240':6*count} if count else {}
            point['blockDeltas'+suffix]['LIT_BODY']={'0':3*count,'240':3*count} if count else {}
    if 'naturalAnimalReceipts' in main:main['naturalAnimalReceipts'].update(policy=RECEIPT_POLICY,productionJarSha256=PRODUCTION_SHA)
    return main

class PhotonBodyMaximumTest(unittest.TestCase):
    def test_exact_maximum_actual_stream_is_not_a_visual_or_gpu_pass(self):
        result=validate_photon_body_maximum(as_maximum(minimum_fixture()))
        self.assertEqual(result['actualCapturedBodyFloor'],240);self.assertTrue(result['actualForwardedUv2Observed'])
        self.assertFalse(result['naturalVisualAcceptance']);self.assertFalse(result['gpuCompletionClaimed'])
    def test_old_minimum_default_remains_exact_and_cross_candidate_relabels_reject(self):
        validate_photon_body_minimum(minimum_fixture())
        with self.assertRaises(ValueError):validate_photon_body_maximum(minimum_fixture())
        with self.assertRaises(ValueError):validate_photon_body_minimum(as_maximum(minimum_fixture()))
        for field,value in (('policy','actual-p26-body-callback-captured-floor-returned-uv2-v1'),('productionJarSha256','0'*64)):
            main=as_maximum(minimum_fixture());main['photonBodyMaximum'][field]=value
            with self.assertRaises(ValueError):validate_photon_body_maximum(main)
    def test_actual_policy_callback_and_forwarded_floor_must_all_equal240(self):
        for mutate in (lambda m:m['photonPresentation']['checkpoints'][1]['policy'].update(bodyBlockLightFloor=192),
                       lambda m:m['photonBodyMaximum']['checkpoints'][1].update(capturedBodyFloor=192),
                       lambda m:m['photonBodyMaximum']['checkpoints'][1]['forwardedUv2'].update(LIT_BODY={'192,240':3,'240,240':3})):
            main=as_maximum(minimum_fixture());mutate(main)
            with self.assertRaises(ValueError):validate_photon_body_maximum(main)
    def test_sky_legacy_core_and_already_bright_inputs_stay_exact(self):
        source={'LEGACY':{'16,48':3},'LIT_BODY':{'0,240':3,'240,240':3},'ORGANISM_CORE':{'48,80':3},'SOFT_HALO':{}}
        forwarded={**copy.deepcopy(source),'LIT_BODY':{'240,240':6}}
        deltas={'LEGACY':{'0':3},'LIT_BODY':{'240':3,'0':3},'ORGANISM_CORE':{'0':3},'SOFT_HALO':{}}
        floor_contract(source,forwarded,deltas,floor=240)
        for role,value in (('LEGACY',{'240,48':3}),('LIT_BODY',{'240,224':6}),('ORGANISM_CORE',{'240,80':3})):
            altered=copy.deepcopy(forwarded);altered[role]=value
            with self.assertRaises(ValueError):floor_contract(source,altered,deltas,floor=240)
    def test_passive_receipts_have_new_exact_identity_with_all_original_limits(self):
        main,timestamps=natural_fixture();as_maximum(main)
        result=validate_natural_animal_receipts(main,timestamps,body_maximum=True);self.assertEqual(result['samples'],16)
        with self.assertRaises(ValueError):validate_natural_animal_receipts(main,timestamps)
        main['naturalAnimalReceipts']['policy']='p26-natural-ordered-animal-completed-frame-input-receipts-v1'
        with self.assertRaises(ValueError):validate_natural_animal_receipts(main,timestamps,body_maximum=True)

if __name__=='__main__':unittest.main()
