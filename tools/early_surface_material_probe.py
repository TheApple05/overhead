"""Strict validation for optional P15 submitted-surface isolation; no acceptance claims."""
from __future__ import annotations

import hashlib
import math
import re

SURFACE_PROBE_JAR_SHA256 = '91dc48435c03ad3a5337eb60cff541399cde9d57a6e3f449b2b0b96aeedda876'
SURFACE_PROBE_POLICY = 'surface-packed-material-isolation-p15-v1'
SURFACE_PROBE_STATUS = 'completed_isolation_captures_no_acceptance'
MODES = ('ALL', 'FIFTH_ONLY', 'QUARTER_ONLY', 'ALL_BLOOM_CENTER_UV')
CLASS_HASHES = {
    'dev/overhead/render/SceneGeometry': '4801aeac1de89ef81c02802275b6190b74eaf384296f8fd7fba784041a7d70f6',
    'dev/overhead/render/SceneGeometry$Packed': '7ed2e3807493350649bebd93bd1c8fab3e44e16f2e37ea256918516ca0342f6a',
    'dev/overhead/render/SceneGeometry$Builder': '14bc6f02b134a9ffd40e9809e9d3169ecf3d7a2d8a8fbdac70dc85eaca45d792',
    'dev/overhead/render/MaterialAtlas': '0344abdaf5d4a1333ff1cb97dadf765f8af7d3d4acf482e9c33defc190536eb4',
    'dev/overhead/environment/BioluminescentSwarm': 'f7eadfdafdc1c0ebc6e109115c11d80f71177e0bfbf102fb8719da8edc1abd78',
}


def require(value, message):
    if not value:
        raise ValueError('Surface material probe: ' + message)


def integer(value, maximum=65_520):
    require(type(value) is int and 0 <= value <= maximum, 'invalid bounded integer')
    return value


def hash_value(value):
    require(isinstance(value, str) and re.fullmatch('[0-9a-f]{64}', value), 'missing SHA256')
    return value


def finite(value):
    require(type(value) in (int, float) and math.isfinite(value), 'nonfinite numeric control')
    return value


def full_digest(frame, surface_key):
    text = hash_value(frame['solidSha256']) + hash_value(frame['translucentSha256']) + hash_value(frame[surface_key])
    return hashlib.sha256(text.encode('ascii')).hexdigest()


def validate_surface_material_probe_report(report, *, requested, mode, production_jar_sha256, root):
    require(type(requested) is bool, 'selection must be boolean')
    if not requested:
        require('surfaceMaterialProbe' not in report, 'unrequested diagnostic record')
        return
    require(mode == 'pixels' and production_jar_sha256 == SURFACE_PROBE_JAR_SHA256,
            'requires pixels mode and exact P15 JAR')
    require('cloudPublicationStages' not in report and 'detailProbeMode' not in report,
            'conflicting diagnostic')
    ledger = report['surfaceMaterialProbe']
    require(ledger['schemaVersion'] == 1 and ledger['policy'] == SURFACE_PROBE_POLICY
            and ledger['status'] == SURFACE_PROBE_STATUS, 'unknown/incomplete protocol')
    identity = report['runtimeIdentity']
    require(identity['evidenceJarSha256'] == ledger['productionJarSha256'] == production_jar_sha256,
            'runtime/JAR identity mismatch')
    harness = identity['qaHarness']
    require(hash_value(ledger['qaSourceSha256']) == harness['sourceSha256']
            and hash_value(ledger['qaClassSha256']) == harness['classSha256'], 'QA identity mismatch')
    helper = 'dev/overhead/qa/SurfaceMaterialProbe'
    require('java/' + helper + '.java' in harness['sourceFiles'] and helper + '.class' in harness['classFiles'],
            'executed helper absent from QA identity')
    abi = ledger['abi']
    require(abi['policy'] == SURFACE_PROBE_POLICY and abi['productionJarSha256'] == production_jar_sha256
            and abi['classSha256'] == CLASS_HASHES and abi['verifiedComplete'] is True
            and abi['readsOrWritesWorldState'] is False, 'unverified production ABI')
    require(ledger['expectedStations'] == 3 and ledger['expectedAdditionalPngs'] == 12
            and ledger['timingOrPerformanceAcceptance'] is False
            and type(ledger['additionalWorldQueries']) is int and ledger['additionalWorldQueries'] == 0
            and type(ledger['forcedActors']) is int and ledger['forcedActors'] == 0
            and ledger['normalControlRecordsPreserved'] is True and ledger['sceneFreezeRestored'] is True
            and ledger['filterRestored'] is True, 'scope/restoration changed')
    require(isinstance(ledger.get('scope'), str) and bool(ledger['scope']), 'missing diagnostic limitations')
    stations = ledger['stations']
    require(isinstance(stations, list) and len(stations) == 3, 'requires three stations')
    normal = {p['station']: p for p in report['integratedPixelControls']['pairs'] if p['view'] == 'surface'}
    require(set(normal) == {0, 1, 2}, 'ordinary surface controls missing')
    seen_files = set()
    previous_generation = 0
    from early_ocean_pixels import evidence_path, png_dimensions, digest
    for index, station in enumerate(stations):
        require(type(station['station']) is int and station['station'] == index and station['view'] == 'surface',
                'station identity/order changed')
        pair = normal[index]
        require(finite(station['routeDistanceBlocks']) == finite(pair['routeDistanceBlocks']), 'station route changed')
        time = finite(station['sceneTimeBefore'])
        require(time == finite(station['sceneTimeAfter']) == finite(pair['sceneTimeBefore']) == finite(pair['sceneTimeAfter']),
                'scene time advanced')
        require(station['sourceSurfaceStable'] is True and station['settingsUnchanged'] is True
                and station['normalPairRecordsPreserved'] is True, 'source/settings/control preservation failed')
        source_hash = hash_value(station['sourceSurfaceSha256'])
        frames = station['frames']
        require(isinstance(frames, list) and len(frames) == 4, 'requires all four diagnostic frames')
        counts = None
        for expected_mode, frame in zip(MODES, frames):
            require(frame['mode'] == frame['role'] == expected_mode and frame['policy'] == SURFACE_PROBE_POLICY,
                    'mode/label order mismatch')
            generation = integer(frame['selectionGeneration'], 1_000_000)
            require(generation > previous_generation and integer(frame['observedExtractions'], 1_000_000) >= 3,
                    'mode was not observed for its selection generation')
            previous_generation = generation
            require(frame['solidAndTranslucentIdentityPreserved'] is True and frame['sourceArraysNeverWritten'] is True
                    and frame['originalExtractionCountersPreserved'] is True and frame['shaderLightNullPreserved'] is True,
                    'mesh ownership/counters/light changed')
            require(hash_value(frame['sourceSurfaceSha256']) == source_hash, 'source surface differs between modes')
            require(hash_value(frame['sourceGeometrySha256']) == full_digest(frame, 'sourceSurfaceSha256')
                    and hash_value(frame['submittedGeometrySha256']) == full_digest(frame, 'submittedSurfaceSha256'),
                    'full-geometry digest binding changed')
            fq, qq, foam, other, total, submitted, removed = [integer(frame[name], 10_920) for name in
                ('fifthQuads', 'quarterQuads', 'foamQuads', 'otherMaterialQuads', 'sourceQuads', 'submittedQuads', 'removedQuads')]
            require(total > 0 and total == fq + qq + foam + other and submitted + removed == total,
                    'quad accounting mismatch')
            require(integer(frame['sourceSurfaceVertices']) == total * 6
                    and integer(frame['submittedSurfaceVertices']) == submitted * 6
                    and integer(frame['sourceSolidVertices'], 12_288) % 3 == 0
                    and integer(frame['sourceTranslucentVertices']) % 3 == 0
                    and frame['sourceTranslucentVertices'] + frame['sourceSurfaceVertices'] <= 65_520,
                    'vertex bounds/counts mismatch')
            tiles = frame['materialTileQuads']
            require(isinstance(tiles, dict) and all(isinstance(k, str) and k.isdecimal() and str(int(k)) == k
                    and 0 <= int(k) < 256 and type(v) is int and 0 < v <= 10_920 for k, v in tiles.items())
                    and sum(tiles.values()) == total and tiles.get('14', 0) == fq + qq and tiles.get('3', 0) == foam,
                    'material accounting mismatch')
            source_counts = (fq, qq, foam, other, total, tiles)
            if counts is None: counts = source_counts
            require(counts == source_counts, 'source category counts differ between modes')
            expected_count = fq if expected_mode == 'FIFTH_ONLY' else qq if expected_mode == 'QUARTER_ONLY' else total
            require(submitted == expected_count, 'filter retained wrong categories')
            if expected_mode == 'ALL':
                require(frame['sourceSurfaceSha256'] == frame['submittedSurfaceSha256']
                        and frame['sourceGeometrySha256'] == frame['submittedGeometrySha256'], 'ALL changed packed bytes')
            require(frame['width'] == 1920 and frame['height'] == 1080, 'unexpected native dimensions')
            require(finite(frame['sceneTime']) == time, 'frame scene time changed')
            for key in ('camera', 'playerFootPosition', 'playerEyeHeight'):
                require(frame[key] == pair['on'][key], 'fixed camera/player pose changed')
            for pose in (frame['camera'], frame['playerFootPosition']):
                require(isinstance(pose, dict) and bool(pose), 'missing pose')
                for value in pose.values(): finite(value)
            finite(frame['playerEyeHeight'])
            window = frame['window']
            require(window.get('presentationEligible') is True and window.get('configuredFpsLimit') == 60 and window.get('effectiveFpsLimit') == 60
                    and window.get('vsync') is False, 'capture boundary changed')
            filename = f'early-pixels-surface-s{index}-material-{expected_mode.lower()}.png'
            require(frame['file'] == filename and filename not in seen_files, 'duplicate/unexpected evidence filename')
            seen_files.add(filename)
            path = evidence_path(root, filename, '.png')
            require(png_dimensions(path) == (1920, 1080) and digest(path) == hash_value(frame['sha256']),
                    'native original image hash/dimensions mismatch')
    require(len(seen_files) == 12, 'incomplete evidence')
