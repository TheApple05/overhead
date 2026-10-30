"""Separate exact P29 floor240 contrast; cannot relabel P26 floor192 evidence."""
from photon_body_minimum_evidence import _validate_body
from photon_presentation_evidence import EXPECTED_POLICY as P25_POLICY

PRODUCTION_SHA='25e034f332d4b5b2e989293a854c2533cd16bfaa361c792f54b20f4f5038a56c'
PRESENTATION_POLICY='photon-p29-observed-program-selected-body-maximum-v1'
POLICY='actual-p29-body-callback-captured-floor-returned-uv2-v1'
RECEIPT_POLICY='p29-natural-ordered-animal-completed-frame-input-receipts-v1'
EXPECTED_POLICY={**P25_POLICY,'bodyBlockLightFloor':240}

def validate_photon_body_maximum(main):
    return _validate_body(main,body_maximum=True)
