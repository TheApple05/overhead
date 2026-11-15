"""Same-floor P29/P32 captures remain distinct pinned experiments."""
import copy
from pathlib import Path
import sys
import unittest
sys.path.insert(0,str(Path(__file__).resolve().parents[1]))
from natural_arrival_evidence import PRODUCTION_SHA,PRESENTATION_POLICY,POLICY,RECEIPT_POLICY,validate_natural_arrival
from photon_body_minimum_evidence import validate_photon_body_minimum
from photon_body_maximum_evidence import validate_photon_body_maximum
from natural_animal_evidence import validate_natural_animal_receipts
from test_photon_body_minimum_evidence import fixture as minimum_fixture
from test_photon_body_maximum_evidence import as_maximum
from test_natural_animal_evidence import fixture as natural_fixture

def as_arrival(main):
    as_maximum(main);main['photonPresentation'].update(policy=PRESENTATION_POLICY,productionJarSha256=PRODUCTION_SHA)
    body=main.pop('photonBodyMaximum');body.update(policy=POLICY,productionJarSha256=PRODUCTION_SHA);main['photonNaturalArrival']=body
    if 'naturalAnimalReceipts' in main:main['naturalAnimalReceipts'].update(policy=RECEIPT_POLICY,productionJarSha256=PRODUCTION_SHA)
    return main

class NaturalArrivalEvidenceTest(unittest.TestCase):
    def test_separate_target_preserves_actual240_witness_without_visual_or_age_claim(self):
        result=validate_natural_arrival(as_arrival(minimum_fixture()))
        self.assertEqual(result['actualCapturedBodyFloor'],240);self.assertTrue(result['actualForwardedUv2Observed'])
        self.assertFalse(result['naturalVisualAcceptance']);self.assertFalse(result['gpuCompletionClaimed'])
        self.assertNotIn('actualSchoolAge',result)
    def test_old_minimum_and_maximum_defaults_remain_exact(self):
        validate_photon_body_minimum(minimum_fixture());validate_photon_body_maximum(as_maximum(minimum_fixture()))
        arrival=as_arrival(minimum_fixture())
        for validator in (validate_photon_body_minimum,validate_photon_body_maximum):
            with self.assertRaises(ValueError):validator(arrival)
        for old in (minimum_fixture(),as_maximum(minimum_fixture())):
            with self.assertRaises(ValueError):validate_natural_arrival(old)
    def test_same_floor_does_not_allow_p29_hash_policy_or_witness_key(self):
        from photon_body_maximum_evidence import PRODUCTION_SHA as old_sha,POLICY as old_policy
        for mutate in (lambda m:m['photonNaturalArrival'].update(productionJarSha256=old_sha),
                       lambda m:m['photonNaturalArrival'].update(policy=old_policy),
                       lambda m:m.update(photonBodyMaximum=copy.deepcopy(m['photonNaturalArrival'])),
                       lambda m:m['photonPresentation'].update(productionJarSha256=old_sha)):
            main=as_arrival(minimum_fixture());mutate(main)
            with self.assertRaises(ValueError):validate_natural_arrival(main)
    def test_arrival_still_requires_exact_callback_policy_uv2_and_closed_lifecycle(self):
        for mutate in (lambda m:m['photonNaturalArrival']['checkpoints'][1].update(capturedBodyFloor=192),
                       lambda m:m['photonPresentation']['checkpoints'][1]['policy'].update(bodyBlockLightFloor=192),
                       lambda m:m['photonNaturalArrival']['checkpoints'][1]['forwardedUv2'].update(LIT_BODY={'192,240':6}),
                       lambda m:m['photonNaturalArrival'].update(worldClosedNormally=False)):
            main=as_arrival(minimum_fixture());mutate(main)
            with self.assertRaises(ValueError):validate_natural_arrival(main)
    def test_receipt_geometry_and_limits_are_unchanged_while_identity_is_distinct(self):
        main,timestamps=natural_fixture();samples=copy.deepcopy(main['naturalAnimalReceipts']['samples']);as_arrival(main)
        self.assertEqual(main['naturalAnimalReceipts']['samples'],samples)
        before=copy.deepcopy(main);result=validate_natural_animal_receipts(main,timestamps,natural_arrival=True)
        self.assertEqual(main,before);self.assertEqual(result['samples'],16)
        for flags in ({},{'body_maximum':True},{'body_maximum':True,'natural_arrival':True},{'natural_arrival':1}):
            with self.assertRaises(ValueError):validate_natural_animal_receipts(main,timestamps,**flags)

if __name__=='__main__':unittest.main()
