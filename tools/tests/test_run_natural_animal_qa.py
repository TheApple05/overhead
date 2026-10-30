"""New passive overlay cannot widen or relabel either frozen Photon functional recipe."""
import json
from pathlib import Path
import sys
import tempfile
import unittest
import zipfile
sys.path.insert(0,str(Path(__file__).resolve().parents[1]))
import run_shader_compatibility_qa as runner
from test_run_photon_body_minimum_qa import fixture as p26_fixture
from test_run_shader_compatibility_qa import tree,digest_bytes

def fixture(root,extra=()):
    names=('NaturalAnimalReceipt','NaturalAnimalProjection','mixin/NaturalAnimalPublicationMixin','mixin/NaturalAnimalGeometryMixin',
        'mixin/NaturalAnimalBuilderMixin','mixin/NaturalAnimalFrameMixin','mixin/NaturalAnimalRenderStateMixin',*extra)
    record=p26_fixture(root,names);source=Path(record['sourceRoot'])
    with zipfile.ZipFile(record['jar']['path']) as archive:payloads={name:archive.read(name) for name in archive.namelist()}
    del payloads['overhead.qa.photon26.mixins.json'];record['sourceFiles'].pop('resources/overhead.qa.photon26.mixins.json')
    metadata=json.loads(payloads['fabric.mod.json']);metadata['mixins']=['overhead.qa.natural-animals.mixins.json']
    payloads['fabric.mod.json']=json.dumps(metadata).encode()
    payloads['overhead.qa.natural-animals.mixins.json']=json.dumps({'package':'dev.overhead.qa.mixin',
        'plugin':'dev.overhead.qa.EarlyOceanQaMixinPlugin','client':list(runner.NATURAL_ANIMAL_MIXINS)}).encode()
    record['runtimeResources']={}
    for name in ('fabric.mod.json','overhead.qa.natural-animals.mixins.json'):
        payload=payloads[name];(source/'resources'/name).write_bytes(payload);text=payload.decode()
        if name=='fabric.mod.json':value=json.loads(text);value.pop('version');text=json.dumps(value,separators=(',',':'),ensure_ascii=False)
        key='resources/'+name;record['runtimeResources'][key]=record['sourceFiles'][key]=digest_bytes(text.encode())
    with zipfile.ZipFile(record['jar']['path'],'w') as archive:
        for name,payload in payloads.items():archive.writestr(name,payload)
    record['jar']['sha256']=runner.digest(record['jar']['path']);record['members']={name:digest_bytes(payload) for name,payload in payloads.items()}
    record['sourceSha256']=tree(record['sourceFiles']);record['classSha256']=tree(record['classFiles']);return record

class NaturalRunnerTest(unittest.TestCase):
    def test_original23_prefix_and_new28_are_explicit_separate_scopes(self):
        self.assertEqual(runner.NATURAL_ANIMAL_MIXINS[:23],runner.PHOTON_BODY_MIXINS)
        with tempfile.TemporaryDirectory() as folder:
            root=Path(folder);record=fixture(root);runner.qa_contract(record,{},root,body_minimum=True,natural_animals=True)
            with self.assertRaises(ValueError):runner.qa_contract(record,{},root,body_minimum=True)
            with self.assertRaises(ValueError):runner.qa_contract(record,{},root,natural_animals=True)
        with tempfile.TemporaryDirectory() as folder:
            root=Path(folder);record=p26_fixture(root);runner.qa_contract(record,{},root,body_minimum=True)
            with self.assertRaises(ValueError):runner.qa_contract(record,{},root,body_minimum=True,natural_animals=True)
    def test_every_exact_observer_is_required_and_cpu_helpers_remain_excluded(self):
        for family in ('NaturalAnimalReceipt','NaturalAnimalProjection','mixin/NaturalAnimalBuilderMixin','mixin/NaturalAnimalFrameMixin'):
            with tempfile.TemporaryDirectory() as folder:
                root=Path(folder);record=fixture(root);record['classFiles'].pop('dev/overhead/qa/'+family+'.class');record['classSha256']=tree(record['classFiles'])
                with self.assertRaises(ValueError):runner.qa_contract(record,{},root,body_minimum=True,natural_animals=True)
        with tempfile.TemporaryDirectory() as folder:
            root=Path(folder);record=fixture(root,('NaturalAnimalReceiptRegression',))
            with self.assertRaises(ValueError):runner.qa_contract(record,{},root,body_minimum=True,natural_animals=True)
    def test_new_policy_does_not_change_the_old_recipe_pin_or_input_bound(self):
        self.assertNotEqual(runner.NATURAL_ANIMAL_RECIPE_POLICY,runner.PHOTON_BODY_RECIPE_POLICY)
        self.assertEqual(runner.MAX_INPUT_BYTES,2_000_000)
        self.assertEqual(runner.NATURAL_ANIMAL_REPORT_BYTES,8*1024*1024)
    def test_only_explicit_new_report_mode_uses_compact_output_default_writer_remains_exact(self):
        source=(Path(__file__).resolve().parents[2]/'src/gametest/java/dev/overhead/qa/OverheadVisualGameTest.java').read_text()
        self.assertIn('Boolean.getBoolean(NaturalAnimalReceipt.PROPERTY)',source)
        self.assertIn('? NaturalAnimalReceipt.compactFinalReport(report) : new GsonBuilder().setPrettyPrinting().create().toJson(report)',source)

if __name__=='__main__':unittest.main()
