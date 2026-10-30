"""Explicit current benchmark reset selection; frozen v3 evidence is never upgraded."""
from __future__ import annotations
import hashlib
import os
from pathlib import Path
import struct
import zipfile
from early_logical_prefix import class_inventory

V3 = 'constructor-seeded-in-place-loaded-real-ticks-eye-camera-v3'
V4 = 'constructor-seeded-in-place-loaded-real-ticks-eye-camera-v4-satellite-aware'
PROPERTY = 'overhead.qa.sceneResetV4'
VARIANTS = {'legacy-eight-finals-v1': 8, 'satellite-pair-salted-rng-v1': 10}
SALT = 0x536174656c6c6974
FAMILY = 'dev/overhead/qa/BenchmarkSceneReset'
FAMILY_CLASSES = {FAMILY + suffix + '.class' for suffix in ('', '$Session', '$TickBoundary', '$TickBoundary$Step')}
SOURCE_FILES = {FAMILY + '.java', 'dev/overhead/qa/LivingOceanVisualFixture.java', 'dev/overhead/qa/EarlyOceanEvidenceIdentity.java'}
CLASS_FILES = FAMILY_CLASSES | {'dev/overhead/qa/LivingOceanVisualFixture.class',
    'dev/overhead/qa/LivingOceanVisualFixture$Driver.class', 'dev/overhead/qa/EarlyOceanEvidenceIdentity.class'}
LEGACY_FINALS = {k: v for k, v in (
    ('random', 'Ljava/util/Random;'), ('groups', 'Ljava/util/List;'), ('passes', 'Ljava/util/List;'),
    ('streaks', 'Ljava/util/List;'), ('arcs', 'Ljava/util/List;'), ('curtains', 'Ljava/util/List;'),
    ('weights', 'Ljava/util/EnumMap;'), ('transitionStart', 'Ljava/util/EnumMap;'))}
SATELLITE_FINALS = {'satelliteRandom': 'Ljava/util/Random;', 'satellitePasses': 'Ljava/util/List;'}


def require(value, message):
    if not value: raise ValueError('Scene reset v4 rejected: ' + message)


def field_inventory(data):
    """Read bounded field descriptors/modifiers/constants after validating the full class."""
    class_inventory(data)
    offset = 8
    def take(count):
        nonlocal offset
        require(0 <= count <= len(data) - offset, 'truncated field inventory')
        result = data[offset:offset + count]; offset += count; return result
    def u2(): return struct.unpack('>H', take(2))[0]
    def u4(): return struct.unpack('>I', take(4))[0]
    pool = [None] * u2(); index = 1
    while index < len(pool):
        tag = take(1)[0]
        if tag == 1: pool[index] = take(u2()).replace(b'\xc0\x80', b'\0').decode('utf-8', 'surrogatepass')
        elif tag in (7, 8, 16, 19, 20): pool[index] = (tag, u2())
        elif tag == 5: pool[index] = struct.unpack('>q', take(8))[0]; index += 1
        elif tag == 6: take(8); index += 1
        elif tag in (3, 4, 9, 10, 11, 12, 17, 18): take(4)
        elif tag == 15: take(3)
        else: raise ValueError('Scene reset v4 rejected: unknown constant tag')
        index += 1
    take(6); take(u2() * 2); fields = {}
    for _ in range(u2()):
        flags, name, descriptor = u2(), pool[u2()], pool[u2()]
        require(name not in fields, 'duplicate declared field')
        constant = None
        for _ in range(u2()):
            attribute, size = pool[u2()], u4()
            if attribute == 'ConstantValue':
                require(size == 2, 'invalid constant-value field')
                constant = pool[u2()]
                if isinstance(constant, tuple) and constant[0] == 8: constant = pool[constant[1]]
            else: take(size)
        fields[name] = {'descriptor': descriptor, 'modifiers': flags, 'constant': constant}
    return fields


def production_variant(data):
    fields = field_inventory(data)
    finals = {k: v['descriptor'] for k, v in fields.items() if v['modifiers'] & 0x10 and not v['modifiers'] & 0x08}
    present = set(fields) & set(SATELLITE_FINALS)
    if present:
        require(present == set(SATELLITE_FINALS) and all(fields[k]['modifiers'] & 0x10
            and not fields[k]['modifiers'] & 0x08 and fields[k]['descriptor'] == v for k, v in SATELLITE_FINALS.items()),
            'satellite fields must be the complete typed nonstatic final pair')
    expected = LEGACY_FINALS | (SATELLITE_FINALS if present else {})
    require(finals == expected, 'unknown/missing/changed production final field shape')
    return 'satellite-pair-salted-rng-v1' if present else 'legacy-eight-finals-v1'


def satellite_counts(value, variant):
    if variant == 'legacy-eight-finals-v1':
        require(value == {'available': False, 'reason': 'selected-production-has-no-satellite-scene-fields'}
                and value.get('available') is False, 'legacy satellite counts must be explicitly unavailable, never measured zero')
        return dict(value)
    require(variant == 'satellite-pair-salted-rng-v1' and isinstance(value, dict)
            and set(value) == {'available', 'passes', 'lights', 'trainPasses', 'singlePasses'}
            and value['available'] is True and all(type(value[k]) is int and 0 <= value[k] <= limit
                for k, limit in (('passes', 3), ('lights', 14), ('trainPasses', 1), ('singlePasses', 2)))
            and value['passes'] == value['trainPasses'] + value['singlePasses']
            and (value['lights'] == value['singlePasses'] if value['trainPasses'] == 0
                 else 8 <= value['lights'] - value['singlePasses'] <= 12), 'invalid or incomplete modern satellite counts')
    return dict(value)


def verify_scene_reset_v4_harness(reference, entries, jar):
    reference = Path(reference); classes = reference / 'build/classes/java/gametest'; source = reference / 'src/gametest/java'
    norm = lambda p: os.path.normcase(str(Path(p).resolve()))
    require(sum(norm(p) == norm(classes) for p in entries) == 1, 'one explicit QA class root is required')
    def bounded(path):
        require(path.is_file() and not path.is_symlink() and 0 < path.stat().st_size <= 2_000_000, 'required source/class input is missing or unbounded')
        return path.read_bytes()
    actual = {p.relative_to(classes).as_posix() for p in (classes / 'dev/overhead/qa').glob('BenchmarkSceneReset*.class')
              if p.name == 'BenchmarkSceneReset.class' or p.name.startswith('BenchmarkSceneReset$')}
    require(actual == FAMILY_CLASSES, 'reset helper runtime family differs')
    sources = {n: bounded(source / n).replace(b'\r\n', b'\n') for n in SOURCE_FILES}
    require(all(v.encode() in sources[FAMILY + '.java'] for v in (V4, *VARIANTS, '0x536174656c6c6974L'))
            and b'"sceneResetMode"' in sources['dev/overhead/qa/LivingOceanVisualFixture.java']
            and b'"' + FAMILY.encode() + b'"' in sources['dev/overhead/qa/EarlyOceanEvidenceIdentity.java'],
            'v4 source mode/variant/salt/driver identity metadata is absent')
    inventory = {n: bounded(classes / n) for n in CLASS_FILES}
    parsed = {n: class_inventory(b) for n, b in inventory.items()}
    require(all(p[0] + '.class' == n for n, p in parsed.items()), 'QA class internal name differs')
    require({('validateSceneFields', '([Ljava/lang/reflect/Field;)[Ljava/lang/reflect/Field;'),
        ('sceneVariant', '([Ljava/lang/reflect/Field;)Ljava/lang/String;'), ('currentSceneVariant', '()Ljava/lang/String;'),
        ('resetScene', '(Ldev/overhead/scene/SceneManager;J[Ljava/lang/reflect/Field;)V'),
        ('resetClient', '()L' + FAMILY + '$Session;')} <= parsed[FAMILY + '.class'][1], 'new reset shape API is absent')
    fields = field_inventory(inventory[FAMILY + '.class'])
    require(fields.get('MODE', {}).get('constant') == V4
            and fields.get('LEGACY_VARIANT', {}).get('constant') == 'legacy-eight-finals-v1'
            and fields.get('SATELLITE_VARIANT', {}).get('constant') == 'satellite-pair-salted-rng-v1'
            and fields.get('SATELLITE_SEED_SALT', {}).get('constant') == SALT
            and fields.get('SATELLITE_SEED_SALT', {}).get('descriptor') == 'J'
            and all(fields.get(k, {}).get('modifiers', 0) & 0x18 == 0x18 for k in ('MODE', 'LEGACY_VARIANT', 'SATELLITE_VARIANT', 'SATELLITE_SEED_SALT')),
            'compiled v4 mode or exact satellite RNG salt differs')
    require(('checkpoint', '(I)Ljava/util/Map;') in parsed[FAMILY + '$Session.class'][1]
            and ('satelliteCounts', '()Ljava/util/Map;') in parsed[FAMILY + '$Session.class'][1]
            and ('identity', '()Ljava/util/Map;') in parsed[FAMILY + '$TickBoundary.class'][1]
            and all('sceneResetMode' in parsed[n][2] and 'sceneResetVariant' in parsed[n][2]
                for n in (FAMILY + '$Session.class', FAMILY + '$TickBoundary.class')),
            'all runtime checkpoint/identity mode and variant metadata is required')
    require('sceneResetMode' in parsed['dev/overhead/qa/LivingOceanVisualFixture.class'][2]
            and FAMILY in parsed['dev/overhead/qa/EarlyOceanEvidenceIdentity.class'][2]
            and FAMILY in parsed['dev/overhead/qa/LivingOceanVisualFixture$Driver.class'][2]
            and 'benchmarkSatelliteCounts' in parsed['dev/overhead/qa/LivingOceanVisualFixture$Driver.class'][2],
            'executed driver/runtime identity does not bind reset helper and actual satellite samples')
    with zipfile.ZipFile(jar) as archive:
        data = archive.read('dev/overhead/scene/SceneManager.class')
    variant = production_variant(data)
    return {'mode': V4, 'verifiedComplete': True, 'expectedSceneResetVariant': variant,
        'selectedFinalFields': VARIANTS[variant], 'satelliteSeedSalt': SALT,
        'productionSceneManagerClassSha256': hashlib.sha256(data).hexdigest(),
        'sourceFiles': {n: hashlib.sha256(v).hexdigest() for n, v in sorted(sources.items())},
        'classFiles': {n: hashlib.sha256(v).hexdigest() for n, v in sorted(inventory.items())}}


def validate_scene_reset_report(report, *, requested, mode, expected_variant=None):
    require(type(requested) is bool, 'selection must be explicit boolean')
    phases = ([report.get('allocationRoute', {})] if mode == 'allocation' else
              report.get('detailProbePasses', []) if mode == 'detail-probe' else report.get('timingPasses', []))
    require(isinstance(phases, list), 'phase list is malformed')
    if not requested:
        require(report.get('sourceSceneWarmupMode') != V4 and 'sceneResetMode' not in report and all(not any(k in point for k in ('sceneResetMode', 'sceneResetVariant'))
            for phase in phases if isinstance(phase, dict) for point in
            ([phase.get('benchmarkControls', {}).get('identity', {})] +
             [phase.get('benchmarkControls', {}).get(k, {}) for k in ('reset', 'start', 'end')]) if isinstance(point, dict)),
            'v4 metadata requires explicit v4 selection; frozen v3 is never upgraded')
        return
    require(mode in ('timing', 'allocation', 'detail-probe') and expected_variant in VARIANTS
            and report.get('sceneResetMode') == V4 and phases, 'exact v4 mode/known selected variant is required')
    require(mode == 'detail-probe' or report.get('sourceSceneWarmupMode') == V4, 'v4 full route warmup mode differs')
    for phase in phases:
        require(isinstance(phase, dict) and isinstance(phase.get('benchmarkControls'), dict), 'v4 phase controls missing')
        control = phase['benchmarkControls']
        for label in ('identity', 'reset', 'start', 'end'):
            point = control.get(label)
            require(isinstance(point, dict) and point.get('sceneResetMode') == V4
                    and point.get('sceneResetVariant') == expected_variant, 'v4 mode/variant differs at reset/warmup/route checkpoint')
            if label != 'identity': satellite_counts(point.get('satelliteCounts'), expected_variant)
        samples = phase.get('samples')
        expected_samples = 5 if mode == 'detail-probe' else 160
        require(isinstance(samples, list) and len(samples) == expected_samples,
                'v4 satellite count observations must cover every four-tick route sample')
        for index, sample in enumerate(samples, 1):
            require(isinstance(sample, dict) and type(sample.get('tick')) is int and sample['tick'] == index * 4,
                    'v4 satellite count samples are missing or reordered')
            satellite_counts(sample.get('benchmarkSatelliteCounts'), expected_variant)
