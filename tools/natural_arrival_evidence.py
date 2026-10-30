"""Exact P32 archive/receipt target; no observed school-age or visual-acceptance claim."""
from photon_body_minimum_evidence import _validate_body
from photon_presentation_evidence import EXPECTED_POLICY as P25_POLICY

PRODUCTION_SHA='157f7a79eaf1f02b25aa8383bd2315f553282111e60d8007b4fe6041ad133b8b'
PRESENTATION_POLICY='photon-p32-observed-program-natural-arrival-v1'
POLICY='actual-p32-arrival-body-callback-captured-floor-returned-uv2-v1'
RECEIPT_POLICY='p32-natural-arrival-completed-frame-input-receipts-v1'
EXPECTED_POLICY={**P25_POLICY,'bodyBlockLightFloor':240}

def validate_natural_arrival(main):
    return _validate_body(main,body_maximum=False,natural_arrival=True)
