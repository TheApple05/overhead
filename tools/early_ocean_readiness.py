"""Check pre-reset loaded-terrain evidence without accessing Minecraft or the world."""
from __future__ import annotations

import copy
import hashlib
import math


TERRAIN_READINESS_POLICY = 'player-chunk-anchored-full-native-window-before-reset-v1'
READINESS_QUERY_ABI = {'verified': True, 'chunkQuerySites': 1, 'fullStatusVerified': True,
                       'createFalseVerified': True, 'forbiddenWorldQuerySites': 0}
IDENTITY_KEYS = {'policy', 'anchorFoot', 'actualFootAtReady', 'anchorChunkX', 'anchorChunkZ',
                 'nativeRenderDistanceChunks', 'habitatRadiusBlocks', 'validationMarginBlocks',
                 'requiredChunkRadius', 'requiredChunkCount', 'requiredChunks', 'requiredChunkSetSha256',
                 'nativeViewMaskVerified', 'stableDistinctClientTicks', 'renderAndLightReady', 'ready', 'readyAtReset'}
DIAGNOSTIC_KEYS = {'polls', 'missingChunksAtFirstPoll', 'maxMissingChunks', 'elapsedMs', 'waitedClientTicks'}


def require(condition, message):
    if not condition:
        raise ValueError('Terrain readiness rejected: ' + message)


def integer(value, low, high):
    return type(value) is int and low <= value <= high


def number(value):
    return type(value) in (int, float) and math.isfinite(value)


def position(value):
    return (isinstance(value, dict) and set(value) == {'x', 'y', 'z'}
            and all(number(v) for v in value.values()))


def native_view_contains(dx, dz, distance):
    return max(0, abs(dx) - 1) ** 2 + max(0, abs(dz) - 1) ** 2 < distance ** 2


def required_chunk_identity(x, z):
    chunks = [{'x': cx, 'z': cz} for cx in range(x - 8, x + 9) for cz in range(z - 8, z + 9)]
    encoded = ''.join(f"{p['x']},{p['z']}\n" for p in chunks).encode('utf-8')
    return chunks, hashlib.sha256(encoded).hexdigest()


def validate_phase_readiness(phase, route):
    """Return identity/query proof only. Poll timing is deliberately excluded."""
    require(isinstance(phase, dict) and phase.get('view') in ('surface', 'underwater'), 'phase view is unavailable')
    require(isinstance(route, dict) and all(number(route.get(k)) for k in ('x', 'z', 'seaLevel')),
            'route origin/seaLevel is incomplete')
    expected = {'x': route['x'], 'y': route['seaLevel'] + (-6.8 if phase['view'] == 'underwater' else .7), 'z': route['z']}
    require(abs(expected['x']) <= 29_999_000 and abs(expected['z']) <= 29_999_000,
            'route anchor is outside the supported world window')
    cx, cz = math.floor(expected['x'] / 16), math.floor(expected['z'] / 16)
    require(integer(cx, -(1 << 31) + 8, (1 << 31) - 9)
            and integer(cz, -(1 << 31) + 8, (1 << 31) - 9), 'route anchor chunk is outside the supported integer range')
    controls = phase.get('benchmarkControls')
    require(isinstance(controls, dict), 'benchmark controls are unavailable')
    readiness = controls.get('terrainReadiness')
    require(isinstance(readiness, dict) and set(readiness) == {'identity', 'diagnostics', 'queryAbi'},
            'complete pre-reset evidence is required')
    identity = readiness['identity']; diagnostics = readiness['diagnostics']; query = readiness['queryAbi']
    require(isinstance(identity, dict) and set(identity) == IDENTITY_KEYS, 'identity fields are incomplete or unknown')
    require(identity['policy'] == TERRAIN_READINESS_POLICY, 'unknown loaded-terrain policy')
    for key in ('anchorFoot', 'actualFootAtReady'):
        value = identity[key]
        require(position(value) and all(abs(value[k] - expected[k]) <= 1e-5 for k in ('x', 'y', 'z')),
                'declared/actual foot differs from the route origin')
    required, digest = required_chunk_identity(cx, cz)
    require(integer(identity['anchorChunkX'], cx, cx) and integer(identity['anchorChunkZ'], cz, cz)
            and integer(identity['nativeRenderDistanceChunks'], 12, 12)
            and number(identity['habitatRadiusBlocks']) and identity['habitatRadiusBlocks'] == 112
            and number(identity['validationMarginBlocks']) and identity['validationMarginBlocks'] == 8
            and integer(identity['requiredChunkRadius'], 8, 8)
            and integer(identity['requiredChunkCount'], 289, 289), 'native window or required radius/count differs')
    actual = identity['requiredChunks']
    require(isinstance(actual, list) and len(actual) == 289
            and all(isinstance(p, dict) and set(p) == {'x', 'z'}
                    and integer(p['x'], -(1 << 31), (1 << 31) - 1)
                    and integer(p['z'], -(1 << 31), (1 << 31) - 1) for p in actual)
            and actual == required and identity['requiredChunkSetSha256'] == digest,
            'required native chunk set/order/hash differs')
    require(all(native_view_contains(p['x'] - cx, p['z'] - cz, 12) for p in required)
            and identity['nativeViewMaskVerified'] is True
            and integer(identity['stableDistinctClientTicks'], 2, 2)
            and identity['renderAndLightReady'] is True and identity['ready'] is True
            and identity['readyAtReset'] is True,
            'native mask or two-distinct-tick render/light readiness is unverified')
    require(isinstance(diagnostics, dict) and set(diagnostics) == DIAGNOSTIC_KEYS
            and integer(diagnostics['polls'], 2, 4096)
            and integer(diagnostics['missingChunksAtFirstPoll'], 0, 289)
            and integer(diagnostics['maxMissingChunks'], diagnostics['missingChunksAtFirstPoll'], 289)
            and number(diagnostics['elapsedMs']) and 0 <= diagnostics['elapsedMs'] <= 360_000
            and integer(diagnostics['waitedClientTicks'], 1, 400), 'poll diagnostics are missing, invalid or timed out')
    require(isinstance(query, dict) and query == READINESS_QUERY_ABI
            and all(type(query[k]) is type(v) for k, v in READINESS_QUERY_ABI.items()),
            'FULL/no-create query proof is incomplete or unsupported')
    samples = phase.get('samples')
    require(isinstance(samples, list) and samples
            and all(isinstance(s, dict) and isinstance(s.get('simulationObservation'), dict)
                    and number(s['simulationObservation'].get('renderDistance'))
                    and s['simulationObservation']['renderDistance'] == identity['nativeRenderDistanceChunks'] * 16
                    for s in samples), 'sampled Observation render distance differs from the native window')
    # Preserve the actual ready foot and full required set for exact before/after
    # comparison. Diagnostic polling counts/times do not identify scene content.
    return {'identity': copy.deepcopy(identity), 'queryAbi': dict(query)}


def validate_report_readiness(report, mode):
    require(mode in ('timing', 'allocation', 'detail-probe'), 'unknown readiness report mode')
    require(isinstance(report, dict) and report.get('terrainReadinessPolicy') == TERRAIN_READINESS_POLICY,
            'top-level loaded-terrain policy is missing or unknown')
    route = report.get('route')
    if mode == 'allocation':
        phase = report.get('allocationRoute')
        require(isinstance(phase, dict) and phase.get('view') == 'underwater', 'allocation route evidence is unavailable')
        phases = [phase]
    else:
        key = 'detailProbePasses' if mode == 'detail-probe' else 'timingPasses'
        phases = report.get(key)
        require(isinstance(phases, list) and len(phases) == 4, 'four loaded-terrain phase records are required')
        require([p.get('view') if isinstance(p, dict) else None for p in phases]
                == ['surface', 'underwater', 'surface', 'underwater'], 'loaded-terrain phase views are incomplete or reordered')
    return [validate_phase_readiness(phase, route) for phase in phases]
