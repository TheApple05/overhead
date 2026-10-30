"""Strict, standard-library-only evidence guards for the opt-in integrated mesh pixel controls."""
import hashlib
import json
import math
from pathlib import Path
import re
import struct
import zlib

from compare_ocean_performance import canonical_route_identity, complete_identity

PIXEL_STATUS = 'early_integrated_pixel_controls_completed_visual_review_required'
CONTROL_TYPE = 'stationary-integrated-mesh-off-on-off'
HELPER = 'dev/overhead/qa/IntegratedPixelControl'


def digest(path):
    with path.open('rb') as stream:
        return hashlib.file_digest(stream, 'sha256').hexdigest()


def canonical_hash(value):
    text = json.dumps(value, sort_keys=True, separators=(',', ':'), ensure_ascii=False, allow_nan=False)
    return hashlib.sha256(text.encode('utf-8')).hexdigest()


def evidence_path(root, value, suffix):
    root = Path(root).absolute()
    candidate = Path(value)
    if '..' in candidate.parts or '\\' in str(value) and not candidate.is_absolute():
        raise ValueError('Evidence paths cannot contain traversal or alternate separators')
    candidate = candidate if candidate.is_absolute() else root / candidate
    for part in (candidate, *candidate.parents):
        if part.is_symlink() or hasattr(part, 'is_junction') and part.is_junction():
            raise ValueError('Evidence paths cannot traverse links')
    root = root.resolve(); candidate = candidate.resolve()
    if not candidate.is_relative_to(root) or candidate.suffix.lower() != suffix or not candidate.is_file():
        raise ValueError('Required evidence must be a file under the explicitly selected directory')
    return candidate


def png_dimensions(path):
    """Stream native RGB/RGBA8 PNG chunks, CRCs and bounded decoded scanlines without altering pixels."""
    if not 45 <= path.stat().st_size <= 64 * 1024 * 1024:
        raise ValueError('Native PNG has an invalid bounded file size')
    with path.open('rb') as stream:
        if stream.read(8) != b'\x89PNG\r\n\x1a\n': raise ValueError('Invalid native PNG signature')
        dimensions = None; decoder = None; raster_bytes = 0; expected_bytes = 0; stride = 0
        have_idat = False; idat_ended = False
        while True:
            header = stream.read(8)
            if len(header) != 8: raise ValueError('Native PNG is truncated before IEND')
            length, kind = struct.unpack('>I4s', header)
            if length > 64 * 1024 * 1024 or not re.fullmatch(b'[A-Za-z]{4}', kind):
                raise ValueError('Invalid native PNG chunk')
            if dimensions is None and (kind != b'IHDR' or length != 13): raise ValueError('Missing native PNG IHDR')
            if kind == b'IHDR' and dimensions is not None: raise ValueError('Duplicate native PNG IHDR')
            if kind == b'IDAT':
                if idat_ended: raise ValueError('Native PNG IDAT chunks must be consecutive')
                have_idat = True
            elif have_idat: idat_ended = True
            crc = zlib.crc32(kind); remaining = length; ihdr = bytearray()
            while remaining:
                payload = stream.read(min(remaining, 65536))
                if not payload: raise ValueError('Native PNG chunk payload is truncated')
                remaining -= len(payload); crc = zlib.crc32(payload, crc)
                if kind == b'IHDR': ihdr.extend(payload)
                elif kind == b'IDAT':
                    compressed = payload
                    try:
                        while compressed:
                            decoded = decoder.decompress(compressed, 65536); compressed = decoder.unconsumed_tail
                            if decoder.unused_data: raise ValueError('Native PNG has trailing compressed raster data')
                            for offset in range((-raster_bytes) % stride, len(decoded), stride):
                                if decoded[offset] > 4: raise ValueError('Invalid native PNG scanline filter')
                            raster_bytes += len(decoded)
                            if raster_bytes > expected_bytes: raise ValueError('Native PNG raster exceeds its dimensions')
                    except zlib.error as error: raise ValueError('Native PNG raster is corrupt') from error
            crc_bytes = stream.read(4)
            if len(crc_bytes) != 4 or crc != struct.unpack('>I', crc_bytes)[0]: raise ValueError('Native PNG chunk CRC mismatch')
            if kind == b'IHDR':
                width, height, bits, color, compression, filtering, interlace = struct.unpack('>IIBBBBB', ihdr)
                if not 0 < width <= 1920 or not 0 < height <= 1080 or bits != 8 or color not in (2, 6) or (compression, filtering, interlace) != (0, 0, 0):
                    raise ValueError('Expected native noninterlaced RGB/RGBA8 PNG')
                dimensions = width, height; stride = width * (3 if color == 2 else 4) + 1
                expected_bytes = stride * height; decoder = zlib.decompressobj()
            elif kind == b'IEND':
                if length or not have_idat or not decoder.eof or raster_bytes != expected_bytes or stream.read(1):
                    raise ValueError('Native PNG lacks a complete raster or has trailing content')
                return dimensions
            elif kind not in (b'IDAT', b'PLTE') and kind[0] & 32 == 0:
                raise ValueError('Unknown critical native PNG chunk')


def validate_pixel_controls(report, root):
    """Validate all18 control images and their binding to this exact runtime/route report."""
    complete_identity(report)
    harness = report['runtimeIdentity']['qaHarness']
    if 'java/' + HELPER + '.java' not in harness['sourceFiles'] or HELPER + '.class' not in harness['classFiles']:
        raise ValueError('Executed QA identity lacks integrated pixel-control code')
    ledger = report.get('integratedPixelControls', {})
    expected = {'schemaVersion': 1, 'status': 'completed_controls_verified', 'controlType': CONTROL_TYPE,
                'expectedOffControls': 12, 'expectedOnControls': 6, 'rendererHideFlagRestored': True,
                'sceneFreezeRestored': True, 'runtimeIdentitySha256': canonical_hash(report['runtimeIdentity']),
                'routeSha256': canonical_route_identity(report),
                'productionJarSha256': report['runtimeIdentity']['evidenceJarSha256'],
                'qaSourceSha256': harness['sourceSha256'], 'qaClassSha256': harness['classSha256']}
    if any(ledger.get(k) != v for k, v in expected.items()) or report.get('routeSha256') != expected['routeSha256']:
        raise ValueError('Pixel-control identity, completeness or cleanup does not match the report')
    pairs = ledger.get('pairs', [])
    if len(pairs) != 6:
        raise ValueError('Exactly six paired stationary controls are required')
    seen, images, off, on = set(), set(), [], []
    for pair in pairs:
        key = pair.get('view'), pair.get('station')
        if key in seen or key[0] not in ('surface', 'underwater') or type(key[1]) is not int or key[1] not in (0, 1, 2):
            raise ValueError('Pixel-control station/view pairs must be unique and complete')
        seen.add(key)
        if (pair.get('routeDistanceBlocks') != key[1] * 256 or pair.get('controlType') != CONTROL_TYPE
                or pair.get('frozenDuringPair') is not True or pair.get('backgroundSettingsPreserved') is not True):
            raise ValueError('Pixel controls must retain the fixed route stations and background settings')
        route = report['route']; distance = key[1] * 256
        position = pair.get('terrainSelectedPosition', {})
        expected_position = {'x': route['x'] + route['dx'] * distance,
                             'z': route['z'] + route['dz'] * distance,
                             'y': route['seaLevel'] + (-6.8 if key[0] == 'underwater' else .7)}
        if set(position) != set(expected_position) or any(type(position[k]) not in (int, float)
                or not math.isfinite(position[k]) or abs(position[k] - v) > 1e-6 for k, v in expected_position.items()):
            raise ValueError('Pixel-control position differs from its terrain-selected route station')
        before, after = pair.get('sceneTimeBefore'), pair.get('sceneTimeAfter')
        if type(before) not in (int, float) or not math.isfinite(before) or before != after:
            raise ValueError('Scene animation did not remain frozen throughout a pair')
        cameras = []
        for field, role, hidden, suffix in (('offBefore', 'OFF_BEFORE', True, 'off-before'),
                                             ('on', 'ON', False, 'on'), ('offAfter', 'OFF_AFTER', True, 'off-after')):
            entry = pair.get(field, {})
            filename = f'early-pixels-{key[0]}-s{key[1]}-{suffix}.png'
            if entry.get('file') != filename or entry.get('role') != role or entry.get('meshHidden') is not hidden:
                raise ValueError('Pixel-control roles or native filenames do not match')
            counts = [entry.get(k) for k in ('suppressedExtractions', 'visibleExtractions', 'nonEmptyExtractions')]
            if any(type(v) is not int or v < 0 for v in counts):
                raise ValueError('Pixel-control extraction counters are missing or invalid')
            if hidden and (counts[0] < 3 or counts[1:] != [0, 0]) or not hidden and (counts[0] != 0 or counts[1] < 3 or not 1 <= counts[2] <= counts[1]):
                raise ValueError('OFF suppression or positive ON extraction was not verified after flushing')
            window = entry.get('window', {})
            if (window.get('presentationEligible') is not True or window.get('vsync') is not False
                    or window.get('configuredFpsLimit') != 60 or window.get('effectiveFpsLimit') != 60):
                raise ValueError('Pixel controls require the same visible60fps capture boundary')
            camera = entry.get('camera', {})
            if set(camera) != {'x', 'y', 'z', 'yaw', 'pitch'} or any(type(v) not in (int, float) or not math.isfinite(v) for v in camera.values()):
                raise ValueError('Pixel controls require complete finite camera evidence')
            foot = entry.get('playerFootPosition', {}); eye_height = entry.get('playerEyeHeight')
            if (set(foot) != set(position) or any(type(foot[k]) not in (int, float) or not math.isfinite(foot[k])
                    or abs(foot[k] - v) > 1e-5 for k, v in expected_position.items())
                    or type(eye_height) not in (int, float) or not math.isfinite(eye_height) or not 0 < eye_height < 3):
                raise ValueError('Actual player position differs from its fixed terrain route station')
            yaw = math.degrees(math.atan2(-route['dx'], route['dz']))
            if (abs(camera['x'] - foot['x']) > 1e-5 or abs(camera['z'] - foot['z']) > 1e-5
                    or abs(camera['y'] - foot['y'] - eye_height) > 1e-5
                    or abs((camera['yaw'] - yaw + 180) % 360 - 180) > 1e-4
                    or abs(camera['pitch'] - (1 if key[0] == 'underwater' else 24)) > 1e-4):
                raise ValueError('Actual camera differs from its fixed terrain station/view')
            cameras.append(camera)
            path = evidence_path(root, filename, '.png')
            if path.parent != Path(root).resolve() or path in images or png_dimensions(path) != (1920, 1080):
                raise ValueError('Pixel-control files must be unique original1080p evidence')
            if entry.get('width') != 1920 or entry.get('height') != 1080 or not re.fullmatch('[0-9a-f]{64}', entry.get('sha256', '')) or digest(path) != entry['sha256']:
                raise ValueError('Pixel-control image hash or dimensions differ from its native ledger')
            images.add(path)
            (off if hidden else on).append({'file': filename, 'path': path, 'role': role, 'view': key[0], 'station': key[1]})
        if cameras[0] != cameras[1] or cameras[1] != cameras[2]:
            raise ValueError('Paired stationary pixel cameras differ')
    if seen != {(v, s) for v in ('surface', 'underwater') for s in range(3)} or len(off) != 12 or len(on) != 6:
        raise ValueError('Missing fixed-route OFF/ON controls')
    supplemental = set()
    if 'surfaceMaterialProbe' in report:
        # The optional protocol must validate every declared original before joining
        # the exact inventory. Never ignore a filename pattern or add it to calibration.
        from early_surface_material_probe import validate_surface_material_probe_report
        validate_surface_material_probe_report(report, requested=True, mode='pixels',
            production_jar_sha256=report['runtimeIdentity']['evidenceJarSha256'], root=root)
        supplemental = {evidence_path(root, frame['file'], '.png')
                        for station in report['surfaceMaterialProbe']['stations'] for frame in station['frames']}
        if len(supplemental) != 12 or supplemental & images:
            raise ValueError('Surface material originals must be twelve distinct supplemental images')
    if {p.resolve() for p in Path(root).glob('early-pixels-*.png')} != images | supplemental:
        raise ValueError('Unledgered or missing stationary control images')
    return {'off': off, 'on': on, 'pairs': pairs}


def validate_pixel_report(report, root):
    if report.get('status') != PIXEL_STATUS or report.get('footageOnly') is not True or report.get('timingPasses'):
        raise ValueError('A completed opt-in integrated pixel run is required')
    controls = validate_pixel_controls(report, root)
    videos = report.get('nativeGameplayVideos', [])
    phases = report.get('coveragePasses', [])
    if len(videos) != 2 or len(phases) != 2 or {p.get('view') for p in phases} != {'surface', 'underwater'}:
        raise ValueError('Pixel mode requires both complete natural early-footage routes')
    for video, phase in zip(videos, phases):
        if video.get('frames') != 320 or phase.get('clientTicks') != 640 or phase.get('routeDistanceBlocks') != 512:
            raise ValueError('Natural early-footage route is incomplete')
        for name in ('windowAtStart', 'windowAtEnd'):
            window = phase.get(name, {})
            if (window.get('presentationEligible') is not True or window.get('vsync') is not False
                    or window.get('configuredFpsLimit') != 60 or window.get('effectiveFpsLimit') != 60):
                raise ValueError('Natural routes require the same visible60fps capture boundary')
        video_path = evidence_path(root, video['video'], '.mp4')
        if video_path.name != 'early-native-' + phase['view'] + '.mp4':
            raise ValueError('Native video view differs from its route ledger')
        ledger_path = evidence_path(root, video['timestamps'], '.json')
        frames_root = Path(video['rawFrameDirectory'])
        frames_root = frames_root if frames_root.is_absolute() else Path(root) / frames_root
        for part in (frames_root, *frames_root.parents):
            if part.is_symlink() or hasattr(part, 'is_junction') and part.is_junction():
                raise ValueError('Native frame directories cannot traverse links')
        if (frames_root.resolve() != ledger_path.parent or ledger_path.name != 'timestamps.json'
                or ledger_path.parent.name != 'early-native-' + phase['view'] + '-frames'):
            raise ValueError('Native frame directory and timestamp ledger differ')
        frames = json.loads(ledger_path.read_text('utf-8'))['frames']
        if len(frames) != 320:
            raise ValueError('Expected all320 original native frames')
        last_time = -1
        for i, frame in enumerate(frames):
            distance = frame.get('routeDistance', -1)
            if (frame.get('index') != i or frame.get('clientTick') != 2 * (i + 1)
                    or type(distance) not in (int, float) or not math.isfinite(distance) or abs(distance - (i + 1) * 1.6) > 1e-6
                    or frame.get('file') != f'frame-{i:06d}.png'):
                raise ValueError('Native frame/tick/distance sequence differs from the continuous route')
            time = frame.get('seconds')
            if type(time) not in (int, float) or not math.isfinite(time) or time <= last_time or i == 0 and time != 0:
                raise ValueError('Native frame timestamps are not strictly increasing')
            last_time = time
            if png_dimensions(evidence_path(root, ledger_path.parent / frame['file'], '.png')) != (1920, 1080):
                raise ValueError('Natural route frames must retain native1080p dimensions')
        if {p.name for p in ledger_path.parent.glob('frame-*.png')} != {frame['file'] for frame in frames}:
            raise ValueError('Native frame directory contains unledgered or missing captures')
    return controls
