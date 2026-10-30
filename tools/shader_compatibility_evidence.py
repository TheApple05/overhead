"""Strict actual-Overhead shader evidence; runtime completion never certifies compatibility."""
from __future__ import annotations

import math
import re
from datetime import datetime


POLICY = 'actual-overhead-iris-natural-then-constructed-v2'
CLOCK_POLICY = 'live-iris-unmodified-beginFrame-v1'
SUBMISSION_POLICY = 'completed-packed-iris-emission-returns-v1'
SUBMISSION_KEYS = ('nativeCalls', 'nativeVertices', 'lodCalls', 'lodVertices',
                   'irisEntityCalls', 'irisEntityVertices', 'irisParticleCalls', 'irisParticleVertices',
                   'shadowIrisEntityCalls', 'shadowIrisEntityVertices',
                   'shadowIrisParticleCalls', 'shadowIrisParticleVertices')
CALL_KEYS = tuple(key for key in SUBMISSION_KEYS if key.endswith('Calls'))
VERTEX_KEYS = tuple(key for key in SUBMISSION_KEYS if key.endswith('Vertices'))
CAPTURE_STATUS = 'captures_completed_requires_visual_review'
CHECKPOINTS = ('natural-surface-start', 'natural-surface-end', 'natural-underwater-start',
               'natural-underwater-end', 'constructed-pool-start', 'constructed-pool-end')
IRIS_VERSION = '1.11.7+mc26.3'
IRIS_SHA256 = '83ab4d3013dd56ac05ae503a2f596968911001c4ef3d82c59c5c79e64c34dd98'
SODIUM_SHA256 = {
    '0.9.2+mc26.3': '87a5bb39f7e6e41106e77f122f82fc93f9d3bc0b6ebcb746b314172a446a287a',
    '0.9.3-beta.1+mc26.3': '84cdb90d273aadbc00cddbcc82ede6e44fd33ac635f23c1d43fec28cc43b9bd6',
}
SHADER_SHA256 = {
    'photon_v1.4.zip': 'da0929b38f5fd99befaaa8cd141cbf60e1fad05b92d916d0eeeee7c79f86c0fd',
    'Arc_v0.15.2.zip': '7081fa7a8c0156af394a8fa643cbc1b1bef8c19c251fcf210db1e944b01ec1aa',
    'Bliss_v2.1.2_(Chocapic13_Shaders_edit).zip': 'f41db92acc585fe9ffe0cc124d6ecaea27cef9ded91129ebc2a8e60226947b2c',
    'ComplementaryReimagined_r5.9.3.zip': 'fed6c879e732cf7fc7bc6570ebb1def43235aa7e96f62859fbdbdbfa0b484b38',
    'ComplementaryUnbound_r5.9.3.zip': '98ac741dee294d2a3c82d153349148c3bb7fb688c30eb3b49c3b9ac37e968c5a',
    'exposa 5 release new.zip': '8e653c49f5ebdd99616956f014ce373ff237bdd719c668dcb21b0d3e0bceb76a',
    'Fantasy Shaders Reimagined v1.11.zip': '47d120759bbb34fca492635e29f5f1de2712fc3f49b5f15059ccb216b73842a6',
    'Kappa_v5.3.zip': '7748c7884d593fcebc23863bd4bad1fbae9fadb9cebc73165290d4705b89fe9d',
}
INDEPENDENT_CONTROL_SHA256 = 'f58c369221d59101f01e42448502172d23c6fd0cf12347c4e7e570c99e1e459e'
UPSTREAM_CLIENT_SHA256 = 'dda29e6676aebc10dbe878144de59512200cc8458eb2dfd7e39ea79cfb638e68'
LEDGER_KEYS = {'schemaVersion', 'policy', 'status', 'productionJarSha256', 'requestedShaderPack',
               'qaSourceSha256', 'qaClassSha256', 'clockPolicy', 'upstreamNightPrerequisiteBlocked',
               'checkpoints', 'naturalBeforeConstructed', 'worldClosedNormally', 'timingOrPerformanceAcceptance'}


def require(condition, message):
    if not condition:
        raise ValueError('Shader compatibility evidence rejected: ' + message)


def sha256_value(value):
    return isinstance(value, str) and re.fullmatch('[0-9a-f]{64}', value) is not None


def number(value, low=0, high=float('inf')):
    return type(value) in (int, float) and math.isfinite(value) and low <= value <= high


def exact_keys(value, names, label):
    require(isinstance(value, dict) and set(value) == set(names), label + ' fields differ')


def validate_submission_counts(value):
    exact_keys(value, SUBMISSION_KEYS, 'submission counters')
    require(all(type(v) is int and v >= 0 for v in value.values())
            and sum(value[key] for key in CALL_KEYS) <= 1_000_000
            and sum(value[key] for key in VERTEX_KEYS) <= 1_000_000_000_000
            and all(value[key] % 3 == 0 for key in VERTEX_KEYS),
            'submission counters must be bounded nonnegative primitive counts of complete triangles')


def validate_shader_compatibility_report(main, natural, constructed, *, production_sha256,
        shader_pack, sodium_version, qa_source_sha256, qa_class_sha256, upstream_night_blocked):
    """Require all phase/lifecycle boundaries; return categorical evidence without a pass claim."""
    require(all(isinstance(v, dict) for v in (main, natural, constructed)), 'three separate reports are required')
    require(sha256_value(production_sha256) and shader_pack in SHADER_SHA256
            and sodium_version in SODIUM_SHA256 and sha256_value(qa_source_sha256)
            and sha256_value(qa_class_sha256) and type(upstream_night_blocked) is bool,
            'explicit pinned identities are missing')
    require(main.get('status') == 'shader_captures_completed_requires_visual_review'
            and main.get('worldClosedNormally') is True and main.get('actualBackend') == 'OpenGL',
            'normal world close, shader capture status or OpenGL backend missing')
    versions = main.get('companionVersions')
    require(isinstance(versions, dict) and versions.get('sodium') == sodium_version
            and versions.get('iris') == IRIS_VERSION
            and versions.get('distanthorizons') == 'absent' and versions.get('voxy') == 'absent',
            'wrong companion runtime or a LOD provider is present')
    ledger = main.get('shaderCompatibility')
    exact_keys(ledger, LEDGER_KEYS, 'ledger')
    require(type(ledger['schemaVersion']) is int and ledger['schemaVersion'] == 1
            and ledger['policy'] == POLICY and ledger['status'] == CAPTURE_STATUS
            and ledger['productionJarSha256'] == production_sha256
            and ledger['requestedShaderPack'] == shader_pack
            and ledger['qaSourceSha256'] == qa_source_sha256 and ledger['qaClassSha256'] == qa_class_sha256
            and ledger['clockPolicy'] == CLOCK_POLICY
            and ledger['upstreamNightPrerequisiteBlocked'] is upstream_night_blocked
            and ledger['naturalBeforeConstructed'] is True and ledger['worldClosedNormally'] is True
            and ledger['timingOrPerformanceAcceptance'] is False, 'ledger identity, scope or lifecycle differs')
    checkpoints = ledger['checkpoints']
    require(isinstance(checkpoints, list) and len(checkpoints) == len(CHECKPOINTS), 'all six phase boundaries are required')
    saved_pairs = []
    previous_utc = None
    for index, (checkpoint, name) in enumerate(zip(checkpoints, CHECKPOINTS)):
        exact_keys(checkpoint, {'name', 'sequence', 'phase', 'populationPolicy', 'recordedUtc', 'iris',
                               'shaderClock', 'ownership', 'submission'}, 'checkpoint')
        natural_phase = index < 4
        require(checkpoint['name'] == name and type(checkpoint['sequence']) is int
                and checkpoint['sequence'] == index
                and checkpoint['phase'] == ('natural' if natural_phase else 'constructed')
                and checkpoint['populationPolicy'] == ('production_default_unforced' if natural_phase
                      else 'constructed_accelerated_and_preview_diagnostic')
                and isinstance(checkpoint['recordedUtc'], str)
                and re.fullmatch(r'\d{4}-\d\d-\d\dT\d\d:\d\d:\d\d(?:\.\d+)?Z', checkpoint['recordedUtc']),
                'phase order, unforced scope or UTC boundary differs')
        try: recorded = datetime.fromisoformat(checkpoint['recordedUtc'].replace('Z', '+00:00'))
        except ValueError as error: raise ValueError('Shader compatibility evidence rejected: invalid UTC boundary') from error
        require(previous_utc is None or recorded >= previous_utc, 'shader boundary timestamps reversed')
        previous_utc = recorded
        iris = checkpoint['iris']
        exact_keys(iris, {'irisPresent', 'shaderPackInUse', 'packName', 'fallback', 'storedErrorPresent'}, 'Iris')
        require(iris == {'irisPresent': True, 'shaderPackInUse': True, 'packName': shader_pack,
                         'fallback': False, 'storedErrorPresent': False}
                and all(type(iris[k]) is bool for k in ('irisPresent', 'shaderPackInUse', 'fallback', 'storedErrorPresent')),
                'requested shader is inactive, in fallback or has an error')
        clock = checkpoint['shaderClock']
        exact_keys(clock, {'policy', 'frameTimeCounter', 'lastFrameTime'}, 'shader clock')
        require(clock['policy'] == CLOCK_POLICY and number(clock['frameTimeCounter'])
                and number(clock['lastFrameTime']), 'live clock sample missing or nonfinite')
        ownership = checkpoint['ownership']
        exact_keys(ownership, {'saved', 'effective', 'fogEvidence'}, 'ownership')
        require(ownership['fogEvidence'] == 'source_predicate_only_no_fog_buffer_comparison',
                'fog routing is not an observed framebuffer equality')
        saved, effective = ownership['saved'], ownership['effective']
        exact_keys(saved, {'atmosphereOwner', 'layeredClouds', 'depthWaterTint', 'depthWaterStrength',
                           'activity', 'settingsMatchProductionDefaults'}, 'saved ownership')
        require(saved['atmosphereOwner'] == 'AUTO' and type(saved['layeredClouds']) is bool
                and type(saved['depthWaterTint']) is bool and number(saved['depthWaterStrength'], 0, 1)
                and number(saved['activity']) and type(saved['settingsMatchProductionDefaults']) is bool
                and (not natural_phase or saved['settingsMatchProductionDefaults'] is True),
                'saved preferences or production-default natural settings differ')
        exact_keys(effective, {'externalAtmosphere', 'cloudControlReplacingVanilla', 'depthTintEnabled',
                              'nativeCloudSetting'}, 'effective ownership')
        require(effective == {'externalAtmosphere': True, 'cloudControlReplacingVanilla': False,
                              'depthTintEnabled': False, 'nativeCloudSetting': 'FANCY'}
                and all(type(effective[k]) is bool for k in ('externalAtmosphere',
                          'cloudControlReplacingVanilla', 'depthTintEnabled')),
                'shader does not exclusively own overlapping atmosphere')
        saved_pairs.append(saved)
        if index % 2:
            require(saved == saved_pairs[index - 1], 'saved preferences changed within a captured phase')
            require(clock['frameTimeCounter'] > checkpoints[index - 1]['shaderClock']['frameTimeCounter'],
                    'Iris clock was frozen, reset or wrapped within the phase')
        submission = checkpoint['submission']
        exact_keys(submission, {'policy', 'counters', 'phaseDelta', 'nestedReturnsIgnored',
                                'balanced', 'gpuCompletionClaimed'}, 'completed CPU submission')
        require(submission['policy'] == SUBMISSION_POLICY and submission['balanced'] is True
                and submission['gpuCompletionClaimed'] is False
                and type(submission['nestedReturnsIgnored']) is int
                and 0 <= submission['nestedReturnsIgnored'] <= 1_000_000,
                'completed CPU submission policy/lifecycle is invalid or claims GPU completion')
        counters, delta = submission['counters'], submission['phaseDelta']
        validate_submission_counts(counters); validate_submission_counts(delta)
        if index:
            previous = checkpoints[index - 1]['submission']['counters']
            require(all(counters[key] >= previous[key] for key in SUBMISSION_KEYS),
                    'completed submission counters decreased or reset between checkpoints')
        if index % 2:
            start = checkpoints[index - 1]['submission']['counters']
            require(all(delta[key] == counters[key] - start[key] for key in SUBMISSION_KEYS),
                    'completed submission phase delta differs from matching start counters')
            if natural_phase:
                require(delta['irisEntityCalls'] + delta['irisParticleCalls'] > 0
                        and delta['irisEntityVertices'] + delta['irisParticleVertices'] > 0,
                        'natural route emitted no successful main-view Iris triangles')
                require(all(delta[key] == 0 for key in ('nativeCalls', 'nativeVertices', 'lodCalls', 'lodVertices')),
                        'natural shader route used an ordinary native or LOD emitter')
        else:
            require(all(delta[key] == 0 for key in SUBMISSION_KEYS), 'phase-start submission delta must be zero')
    require(natural.get('status') in ('footage_only_coverage_pass_visual_review_required',
                                     'footage_only_coverage_below_target'), 'natural footage report missing')
    require(not natural.get('timingPasses') and isinstance(natural.get('timingStatus'), str)
            and natural['timingStatus'].startswith('not_collected_footage_only;'),
            'shader capture must not contain timing acceptance')
    require(isinstance(natural.get('route'), dict) and number(natural['route'].get('length'), 512, 512),
            'natural terrain route must be the complete 512 blocks')
    coverage = natural.get('coveragePasses')
    require(isinstance(coverage, list) and len(coverage) == 2
            and [row.get('view') for row in coverage] == ['surface', 'underwater']
            and all(number(row.get('routeDistanceBlocks'), 512, 512) and isinstance(row.get('samples'), list)
                    and 0 < len(row['samples']) <= 4096 for row in coverage),
            'both complete natural exploration routes and samples are required')
    identity = natural.get('runtimeIdentity', {})
    harness = identity.get('qaHarness', {})
    require(identity.get('evidenceJarSha256') == production_sha256
            and harness.get('sourceSha256') == qa_source_sha256 and harness.get('classSha256') == qa_class_sha256,
            'natural runtime identity does not match the selected production/harness')
    require(constructed.get('status') == 'passed' and isinstance(constructed.get('lake'), str)
            and '32 x 32' in constructed['lake']
            and constructed.get('testScope') == 'constructed_pool_accelerated_and_preview_diagnostic_after_natural_ocean'
            and constructed.get('temporalPixelAssertion') == 'diagnostic_only_live_shader_history_requires_visual_review',
            'separate constructed pool scope/live-history diagnostics missing')
    captures = constructed.get('captures')
    require(isinstance(captures, list) and 0 < len(captures) <= 128,
            'bounded constructed diagnostic captures are required')
    for capture in captures:
        require(isinstance(capture, dict) and type(capture.get('quads')) is int and capture['quads'] >= 0,
                'constructed capture geometry count is unavailable')
        if capture['quads'] > 0:
            require(capture.get('visibilityControl') == 'diagnostic_only_live_shader_history_requires_visual_review',
                    'live shader history cannot satisfy stable-pixel acceptance')
    return {'status': ('upstream_night_prerequisite_blocked' if upstream_night_blocked
                       else 'runtime_clean_requires_visual_review'),
            'naturalCoverageStatus': natural['status'], 'constructedPoolStatus': 'diagnostic_completed',
            'upstreamNightPrerequisiteBlocked': upstream_night_blocked,
            'compatibilityAcceptance': False, 'performanceAcceptance': False}
