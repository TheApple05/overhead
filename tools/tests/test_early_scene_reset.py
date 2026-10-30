"""Structural reset ABI/mode guards only; no Java process, native benchmark or old-run upgrade."""
import copy
from pathlib import Path
import struct
import sys
import tempfile
import unittest
import zipfile

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import early_scene_reset as reset
import test_controlled_ocean_qa as fixtures
from early_ocean_detail_probe import validate_detail_probe_report


def class_bytes(name, fields=(), methods=(), constants=()):
    pool = []
    def utf(value):
        raw = value.encode(); pool.append(b'\x01' + struct.pack('>H', len(raw)) + raw); return len(pool)
    own = utf(name); pool.append(b'\x07' + struct.pack('>H', own)); own_class = len(pool)
    attrs = []
    for field, descriptor, flags, value in fields:
        n, d = utf(field), utf(descriptor); attribute = None
        if value is not None:
            attribute_name = utf('ConstantValue')
            if type(value) is int:
                pool.append(b'\x05' + struct.pack('>q', value)); index = len(pool); pool.append(None)
            else:
                string = utf(value); pool.append(b'\x08' + struct.pack('>H', string)); index = len(pool)
            attribute = struct.pack('>HIH', attribute_name, 2, index)
        attrs.append((flags, n, d, attribute))
    method_refs = [(utf(n), utf(d)) for n, d in methods]
    for text in constants: utf(text)
    data = b'\xca\xfe\xba\xbe' + struct.pack('>HHH', 0, 69, len(pool) + 1) + b''.join(p for p in pool if p is not None)
    data += struct.pack('>HHHHH', 0x21, own_class, 0, 0, len(attrs))
    for flags, n, d, attr in attrs:
        data += struct.pack('>HHHH', flags, n, d, int(attr is not None)) + (attr or b'')
    data += struct.pack('>H', len(method_refs))
    for n, d in method_refs: data += struct.pack('>HHHH', 0, n, d, 0)
    return data + struct.pack('>H', 0)


def scene_fields(modern=False):
    values = reset.LEGACY_FINALS | (reset.SATELLITE_FINALS if modern else {})
    return [(n, d, 0x12, None) for n, d in values.items()]


def harness(directory, modern=False):
    reference = Path(directory) / 'reference'; source = reference / 'src/gametest/java'; classes = reference / 'build/classes/java/gametest'
    for name in reset.SOURCE_FILES:
        p = source / name; p.parent.mkdir(parents=True, exist_ok=True)
        p.write_text(' '.join([reset.V4, *reset.VARIANTS, '0x536174656c6c6974L']) if name == reset.FAMILY + '.java'
            else '"sceneResetMode" "' + reset.FAMILY + '"', 'utf-8')
    for name in reset.CLASS_FILES:
        fields = []; methods = []; constants = []
        if name == reset.FAMILY + '.class':
            fields = [('MODE', 'Ljava/lang/String;', 0x18, reset.V4), ('SATELLITE_SEED_SALT', 'J', 0x18, reset.SALT),
                ('LEGACY_VARIANT', 'Ljava/lang/String;', 0x18, 'legacy-eight-finals-v1'),
                ('SATELLITE_VARIANT', 'Ljava/lang/String;', 0x18, 'satellite-pair-salted-rng-v1')]
            methods = [('validateSceneFields', '([Ljava/lang/reflect/Field;)[Ljava/lang/reflect/Field;'),
                ('sceneVariant', '([Ljava/lang/reflect/Field;)Ljava/lang/String;'), ('currentSceneVariant', '()Ljava/lang/String;'),
                ('resetScene', '(Ldev/overhead/scene/SceneManager;J[Ljava/lang/reflect/Field;)V'),
                ('resetClient', '()L' + reset.FAMILY + '$Session;')]
        elif name == reset.FAMILY + '$Session.class': methods = [('checkpoint', '(I)Ljava/util/Map;'), ('satelliteCounts', '()Ljava/util/Map;')]; constants = ['sceneResetMode', 'sceneResetVariant']
        elif name == reset.FAMILY + '$TickBoundary.class': methods = [('identity', '()Ljava/util/Map;')]; constants = ['sceneResetMode', 'sceneResetVariant']
        elif name.endswith('LivingOceanVisualFixture.class'): constants = ['sceneResetMode']
        elif name.endswith(('LivingOceanVisualFixture$Driver.class', 'EarlyOceanEvidenceIdentity.class')): constants = [reset.FAMILY, 'benchmarkSatelliteCounts']
        p = classes / name; p.parent.mkdir(parents=True, exist_ok=True); p.write_bytes(class_bytes(name[:-6], fields, methods, constants))
    jar = Path(directory) / 'selected.jar'
    with zipfile.ZipFile(jar, 'w') as z: z.writestr('dev/overhead/scene/SceneManager.class', class_bytes('dev/overhead/scene/SceneManager', scene_fields(modern)))
    return reference, [str(classes)], jar


def v4_metadata(report, mode, variant):
    report['sceneResetMode'] = reset.V4
    if mode != 'detail-probe': report['sourceSceneWarmupMode'] = reset.V4
    phases = [report['allocationRoute']] if mode == 'allocation' else report['detailProbePasses'] if mode == 'detail-probe' else report['timingPasses']
    for phase in phases:
        counts = ({'available': False, 'reason': 'selected-production-has-no-satellite-scene-fields'}
            if variant == 'legacy-eight-finals-v1' else {'available': True, 'passes': 0, 'lights': 0, 'trainPasses': 0, 'singlePasses': 0})
        for key in ('identity', 'reset', 'start', 'end'):
            phase['benchmarkControls'][key].update(sceneResetMode=reset.V4, sceneResetVariant=variant)
            if key == 'identity' and mode != 'detail-probe': phase['benchmarkControls'][key]['mode'] = reset.V4
            if key != 'identity': phase['benchmarkControls'][key]['satelliteCounts'] = counts.copy()
        for sample in phase.setdefault('samples', [{'tick': i * 4} for i in range(1, 6 if mode == 'detail-probe' else 161)]):
            sample['benchmarkSatelliteCounts'] = counts.copy()
    return report


class SceneResetEvidenceTests(unittest.TestCase):
    def test_exact_legacy_and_satellite_field_shapes_have_distinct_variant_tags(self):
        self.assertEqual(reset.production_variant(class_bytes('dev/overhead/scene/SceneManager', scene_fields())), 'legacy-eight-finals-v1')
        self.assertEqual(reset.production_variant(class_bytes('dev/overhead/scene/SceneManager', scene_fields(True))), 'satellite-pair-salted-rng-v1')
        for fields in (scene_fields(True)[:-1], scene_fields() + [('foreignRandom', 'Ljava/util/Random;', 0x12, None)],
            scene_fields() + [('satelliteRandom', 'Ljava/util/Random;', 0x02, None), ('satellitePasses', 'Ljava/util/List;', 0x12, None)],
            scene_fields() + [('satelliteRandom', 'Ljava/util/List;', 0x12, None), ('satellitePasses', 'Ljava/util/List;', 0x12, None)]):
            with self.subTest(fields=fields), self.assertRaises(ValueError):
                reset.production_variant(class_bytes('dev/overhead/scene/SceneManager', fields))

    def test_same_new_harness_preflights_both_known_production_shapes(self):
        for modern in (False, True):
            with tempfile.TemporaryDirectory() as directory:
                reference, entries, jar = harness(directory, modern)
                receipt = reset.verify_scene_reset_v4_harness(reference, entries, jar)
                self.assertEqual(receipt['selectedFinalFields'], 10 if modern else 8)
                self.assertEqual(receipt['satelliteSeedSalt'], reset.SALT)
                self.assertEqual(set(receipt['classFiles']), reset.CLASS_FILES)
                cpu = reference / 'build/classes/java/gametest/dev/overhead/qa/BenchmarkSceneResetRegression.class'
                cpu.write_bytes(b'CPU fixture outside the runtime reset family')
                self.assertEqual(reset.verify_scene_reset_v4_harness(reference, entries, jar), receipt)

    def test_old_mode_wrong_salt_missing_checkpoint_metadata_and_unknown_nested_class_fail_preflight(self):
        for mutation in ('old_mode', 'salt', 'checkpoint', 'nested'):
            with self.subTest(mutation=mutation), tempfile.TemporaryDirectory() as directory:
                reference, entries, jar = harness(directory)
                classes = reference / 'build/classes/java/gametest'
                if mutation == 'nested': (classes / (reset.FAMILY + '$Unknown.class')).write_bytes(b'unknown')
                elif mutation == 'checkpoint':
                    p = classes / (reset.FAMILY + '$Session.class'); p.write_bytes(class_bytes(reset.FAMILY + '$Session', [('unused','I',0,None)]))
                else:
                    p = classes / (reset.FAMILY + '.class'); raw = p.read_bytes()
                    p.write_bytes(raw.replace(reset.V4.encode(), b'x' + reset.V4.encode()[1:]) if mutation == 'old_mode'
                        else raw.replace(struct.pack('>q', reset.SALT), struct.pack('>q', reset.SALT ^ 1)))
                with self.assertRaises(ValueError): reset.verify_scene_reset_v4_harness(reference, entries, jar)

    def test_detail_v3_stays_strict_and_explicit_v4_accepts_both_checkpoint_shapes(self):
        original = fixtures.detail_probe_report(); validate_detail_probe_report(original)
        self.assertNotIn('sceneResetMode', original)
        for variant in reset.VARIANTS:
            value = v4_metadata(copy.deepcopy(original), 'detail-probe', variant)
            self.assertEqual(validate_detail_probe_report(value, scene_reset_v4=True, expected_variant=variant)['rows'], 640)
            with self.assertRaises(ValueError): validate_detail_probe_report(value)
            value['detailProbePasses'][0]['benchmarkControls']['start']['sceneResetVariant'] = 'future-unknown'
            with self.assertRaises(ValueError): validate_detail_probe_report(value, scene_reset_v4=True, expected_variant=variant)

    def test_allocation_requires_exact_selected_variant_and_all_reset_checkpoints(self):
        control = {k: {} for k in ('identity', 'reset', 'start', 'end')}
        value = {'allocationRoute': {'benchmarkControls': control}}
        v4_metadata(value, 'allocation', 'legacy-eight-finals-v1')
        reset.validate_scene_reset_report(value, requested=True, mode='allocation', expected_variant='legacy-eight-finals-v1')
        for key in ('identity', 'reset', 'start', 'end'):
            broken = copy.deepcopy(value); broken['allocationRoute']['benchmarkControls'][key].pop('sceneResetMode')
            with self.assertRaises(ValueError): reset.validate_scene_reset_report(broken, requested=True, mode='allocation', expected_variant='legacy-eight-finals-v1')
        with self.assertRaises(ValueError): reset.validate_scene_reset_report(value, requested=True, mode='allocation', expected_variant='satellite-pair-salted-rng-v1')

    def test_satellite_availability_never_converts_legacy_to_zero_or_modern_to_unknown(self):
        reset.satellite_counts({'available': False, 'reason': 'selected-production-has-no-satellite-scene-fields'}, 'legacy-eight-finals-v1')
        reset.satellite_counts({'available': True, 'passes': 3, 'lights': 14, 'trainPasses': 1, 'singlePasses': 2}, 'satellite-pair-salted-rng-v1')
        for value, variant in [({'available': True, 'passes': 0, 'lights': 0, 'trainPasses': 0, 'singlePasses': 0}, 'legacy-eight-finals-v1'),
            ({'available': False, 'reason': 'selected-production-has-no-satellite-scene-fields'}, 'satellite-pair-salted-rng-v1'),
            ({'available': True, 'passes': 1, 'lights': 7, 'trainPasses': 1, 'singlePasses': 0}, 'satellite-pair-salted-rng-v1')]:
            with self.subTest(value=value), self.assertRaises(ValueError): reset.satellite_counts(value, variant)


if __name__ == '__main__': unittest.main()
