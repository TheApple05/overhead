"""P26 resource-overlay and source/class exclusion guards; never launches Java."""
import copy
import json
from pathlib import Path
import sys
import tempfile
import unittest
import zipfile
sys.path.insert(0,str(Path(__file__).resolve().parents[1]))
import run_shader_compatibility_qa as runner
from test_run_photon_presentation_qa import photon_fixture
from test_run_shader_compatibility_qa import tree,digest_bytes

def fixture(root,extra=()):
    record=photon_fixture(root);source=Path(record['sourceRoot'])
    with zipfile.ZipFile(record['jar']['path']) as archive:payloads={name:archive.read(name) for name in archive.namelist()}
    del payloads['overhead.qa.mixins.json'];record['sourceFiles'].pop('resources/overhead.qa.mixins.json')
    metadata=json.loads(payloads['fabric.mod.json']);metadata['mixins']=['overhead.qa.photon26.mixins.json']
    metadata['entrypoints']['client']=['dev.overhead.qa.ShaderMaterialDiagnosticBootstrap','dev.overhead.qa.BodyLightDiagnosticBootstrap']
    payloads['fabric.mod.json']=json.dumps(metadata).encode()
    mixins={'package':'dev.overhead.qa.mixin','plugin':'dev.overhead.qa.EarlyOceanQaMixinPlugin','client':list(runner.PHOTON_BODY_MIXINS)}
    payloads['overhead.qa.photon26.mixins.json']=json.dumps(mixins).encode()
    families=('PhotonBodyMinimumEvidence','EarlyOceanEvidenceIdentity','ShaderMaterialDiagnosticBootstrap','ShaderMaterialDiagnosticEvidence',
        'BodyLightDiagnosticBootstrap','BodyLightDiagnosticEvidence','mixin/PhotonBodyMinimumCallbacksMixin','mixin/PhotonBodyMinimumPackedMixin',*extra)
    for family in families:
        stem='dev/overhead/qa/'+family;payloads[stem+'.class']=stem.encode();record['classFiles'][stem+'.class']=digest_bytes(payloads[stem+'.class'])
        path=source/('java/'+stem+'.java');path.parent.mkdir(parents=True,exist_ok=True);text='// guarded '+family+'\n';path.write_text(text)
        record['sourceFiles']['java/'+stem+'.java']=digest_bytes(text.encode())
    record['runtimeResources']={}
    for name in ('fabric.mod.json','overhead.qa.photon26.mixins.json'):
        payload=payloads[name];(source/'resources'/name).write_bytes(payload);text=payload.decode()
        if name=='fabric.mod.json':value=json.loads(text);value.pop('version');text=json.dumps(value,separators=(',',':'),ensure_ascii=False)
        key='resources/'+name;record['runtimeResources'][key]=record['sourceFiles'][key]=digest_bytes(text.encode())
    with zipfile.ZipFile(record['jar']['path'],'w') as archive:
        for name,payload in payloads.items():archive.writestr(name,payload)
    record['jar']['sha256']=runner.digest(record['jar']['path']);record['members']={name:digest_bytes(payload) for name,payload in payloads.items()}
    record['sourceSha256']=tree(record['sourceFiles']);record['classSha256']=tree(record['classFiles']);return record

class P26RunnerTest(unittest.TestCase):
    def test_separate_overlay_requires_exact23_preserves_original21_prefix_and_cannot_be_p25(self):
        self.assertEqual(runner.PHOTON_BODY_MIXINS[:21],runner.PHOTON_MIXINS)
        with tempfile.TemporaryDirectory() as folder:
            root=Path(folder);record=fixture(root);runner.qa_contract(record,{},root,body_minimum=True)
            with self.assertRaises(ValueError):runner.qa_contract(record,{},root,photon=True)
        with tempfile.TemporaryDirectory() as folder:
            root=Path(folder);record=photon_fixture(root);runner.qa_contract(record,{},root,photon=True)
            with self.assertRaises(ValueError):runner.qa_contract(record,{},root,body_minimum=True)
    def test_missing_callback_emitter_policy_guard_or_cpu_only_class_is_rejected(self):
        for family in ('mixin/PhotonBodyMinimumCallbacksMixin','mixin/PhotonBodyMinimumPackedMixin','PhotonBodyMinimumEvidence','BodyLightDiagnosticBootstrap'):
            with tempfile.TemporaryDirectory() as folder:
                root=Path(folder);record=fixture(root);record['classFiles'].pop('dev/overhead/qa/'+family+'.class');record['classSha256']=tree(record['classFiles'])
                with self.assertRaises(ValueError):runner.qa_contract(record,{},root,body_minimum=True)
        with tempfile.TemporaryDirectory() as folder:
            root=Path(folder);record=fixture(root,('PhotonBodyMinimumRegression',))
            with self.assertRaises(ValueError):runner.qa_contract(record,{},root,body_minimum=True)
    def test_old_candidate_and_policy_constants_remain_exact_and_p26_is_a_distinct_pin(self):
        self.assertEqual(runner.PHOTON_PRODUCTION_SHA,'a02fd8fb55be32382ac99dbc30b3150e2fa66bd8a6d489466350d1ee5a658c66')
        self.assertEqual(runner.PHOTON_BODY_PRODUCTION_SHA,'dcc4c603b8492ef01a11952b7250490a51f9667a0475c9ab15e506710e9ca5be')
        self.assertNotEqual(runner.PHOTON_BODY_RECIPE_POLICY,runner.PHOTON_RECIPE_POLICY)

if __name__=='__main__':unittest.main()
