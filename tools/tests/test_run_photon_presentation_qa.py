"""Small archive/recipe fixtures only; never prepare a real profile or launch Java."""
import copy
import hashlib
import json
from pathlib import Path
import sys
import tempfile
import unittest
import zipfile

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import run_shader_compatibility_qa as runner
from test_run_shader_compatibility_qa import native_qa_fixture, tree, digest_bytes


def photon_fixture(root):
    record = native_qa_fixture(root)
    source = Path(record['sourceRoot']); payloads = {}
    families = {'ShaderCompatibilityEvidence', 'PhotonPresentationEvidence', 'PhotonPoolPublication', 'PhotonPoolConfigSave', 'BioluminescentVisualFixture',
                'LivingOceanVisualFixture', 'OverheadVisualGameTest', 'EarlyOceanQaMixinPlugin',
                *('mixin/' + name for name in runner.PHOTON_MIXINS)}
    record['sourceFiles'] = {}; record['classFiles'] = {}
    for family in sorted(families):
        stem = 'dev/overhead/qa/' + family
        payloads[stem + '.class'] = b'\xca\xfe\xba\xbe' + stem.encode()
        record['classFiles'][stem + '.class'] = digest_bytes(payloads[stem + '.class'])
        text = '// bounded fixture ' + family + '\n'
        path = source / ('java/' + stem + '.java'); path.parent.mkdir(parents=True, exist_ok=True); path.write_text(text)
        record['sourceFiles']['java/' + stem + '.java'] = digest_bytes(text.encode())
    mixins = {'package': 'dev.overhead.qa.mixin', 'plugin': 'dev.overhead.qa.EarlyOceanQaMixinPlugin',
              'client': list(runner.PHOTON_MIXINS)}
    (source / 'resources/overhead.qa.mixins.json').write_text(json.dumps(mixins))
    record['runtimeResources'] = {}
    for name in ('fabric.mod.json', 'overhead.qa.mixins.json'):
        payload = (source / 'resources' / name).read_bytes(); payloads[name] = payload; text = payload.decode()
        if name == 'fabric.mod.json':
            metadata = json.loads(text); metadata.pop('version'); text = json.dumps(metadata, separators=(',', ':'), ensure_ascii=False)
        key = 'resources/' + name
        record['runtimeResources'][key] = record['sourceFiles'][key] = digest_bytes(text.encode())
    with zipfile.ZipFile(record['jar']['path'], 'w') as archive:
        for name, payload in payloads.items(): archive.writestr(name, payload)
    record['jar']['sha256'] = runner.digest(record['jar']['path'])
    record['members'] = {key: digest_bytes(value) for key, value in payloads.items()}
    record['sourceSha256'] = tree(record['sourceFiles']); record['classSha256'] = tree(record['classFiles'])
    return record


class PhotonRunnerTest(unittest.TestCase):
    def test_explicit_new_scope_is_distinct_from_the_preserved_legacy_scope(self):
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder); record = photon_fixture(root); before = copy.deepcopy(record)
            runner.qa_contract(record, {}, root, photon=True); self.assertEqual(record, before)
            with self.assertRaises(ValueError): runner.qa_contract(record, {}, root)
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder); record = native_qa_fixture(root)
            runner.qa_contract(record, {}, root)
            with self.assertRaises(ValueError): runner.qa_contract(record, {}, root, photon=True)

    def test_missing_program_or_selected_callback_class_is_rejected(self):
        for family in ('PhotonProgramAssignmentMixin', 'PhotonCallbacksMixin', 'PhotonSelectedPackedMixin'):
            with self.subTest(family=family), tempfile.TemporaryDirectory() as folder:
                root = Path(folder); record = photon_fixture(root)
                del record['classFiles']['dev/overhead/qa/mixin/' + family + '.class']
                record['classSha256'] = tree(record['classFiles'])
                with self.assertRaises(ValueError): runner.qa_contract(record, {}, root, photon=True)

    def test_new_mode_preserves_139_dependencies_and_appends_only_frozen_production_and_qa(self):
        prefix = ['upstream-%d.jar' % index for index in range(139)]
        assembled = runner.assembled_classpath(prefix, 'frozen-p23.jar', 'new-pinned-qa.jar')
        self.assertEqual(prefix, assembled[:139]); self.assertEqual(['frozen-p23.jar', 'new-pinned-qa.jar'], assembled[139:])
        self.assertEqual('a02fd8fb55be32382ac99dbc30b3150e2fa66bd8a6d489466350d1ee5a658c66', runner.PHOTON_PRODUCTION_SHA)
        self.assertNotEqual(runner.PHOTON_RECIPE_POLICY, runner.RECIPE_POLICY)


if __name__ == '__main__': unittest.main()
