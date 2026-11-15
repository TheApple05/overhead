"""New guarded recipe scope and owned lifecycle only; never launches Java."""
import copy
import hashlib
import json
from pathlib import Path
import sys
import tempfile
from types import SimpleNamespace
import unittest
from unittest import mock
import zipfile

sys.path.insert(0,str(Path(__file__).resolve().parents[1]))
import run_body_light_diagnostic as runner
from test_body_light_diagnostic_evidence import fixture, QA_SOURCE, QA_CLASS

def qa_fixture(root,extra=()):
    source=root/'build/frozen-body-light/sources';source.mkdir(parents=True)
    jar=source.parent/'body-light-qa.jar'
    families={'dev/overhead/qa/OverheadVisualGameTest','dev/overhead/qa/EarlyOceanQaMixinPlugin',
        runner.ORIGINAL_INITIALIZER.replace('.','/'),runner.MATERIAL_INITIALIZER.replace('.','/'),
        *(x.replace('.','/') for x in runner.MATERIAL_HELPERS),*('dev/overhead/qa/mixin/'+x for x in runner.CLIENT_MIXINS),*extra}
    metadata={'id':'overhead-qa','version':'test','environment':'client','depends':{'overhead':'*'},'mixins':['overhead.qa.mixins.json'],
        'entrypoints':{'client':[runner.ORIGINAL_INITIALIZER,runner.MATERIAL_INITIALIZER],'fabric-client-gametest':['dev.overhead.qa.OverheadVisualGameTest']}}
    mixins={'package':'dev.overhead.qa.mixin','plugin':'dev.overhead.qa.EarlyOceanQaMixinPlugin','client':sorted(runner.CLIENT_MIXINS)}
    members={'fabric.mod.json':json.dumps(metadata).encode(),'overhead.qa.mixins.json':json.dumps(mixins).encode()};sources={};classes={};resources={}
    for family in families:
        name=family+'.class';members[name]=family.encode();classes[name]=hashlib.sha256(members[name]).hexdigest()
        name='java/'+family+'.java';payload=('// '+family+'\n').encode();path=source/name;path.parent.mkdir(parents=True,exist_ok=True);path.write_bytes(payload)
        sources[name]=runner.normalized_source(name,payload)
    for name in ('fabric.mod.json','overhead.qa.mixins.json'):
        relative='resources/'+name;path=source/relative;path.parent.mkdir(parents=True,exist_ok=True);path.write_bytes(members[name]);resources[relative]=sources[relative]=runner.normalized_source(relative,members[name])
    with zipfile.ZipFile(jar,'w') as archive:
        for name,value in members.items():archive.writestr(name,value)
    return {'jar':{'path':str(jar),'sha256':runner.digest(jar)},'sourceRoot':str(source),'sourceFiles':sources,'classFiles':classes,
        'runtimeResources':resources,'members':{name:hashlib.sha256(value).hexdigest() for name,value in members.items()},
        'sourceSha256':runner.tree(sources),'classSha256':runner.tree(classes),'clientInitializer':runner.MATERIAL_INITIALIZER,
        'isolationMixin':runner.ISOLATION_MIXIN,'materialHelpers':sorted(runner.MATERIAL_HELPERS)}

class BodyLightRunnerTest(unittest.TestCase):
    def test_explicit_midpoint_flag_recipe_policy_and_plan_must_agree(self):
        original={'policy':runner.RECIPE_POLICY};midpoint={'policy':runner.MIDPOINT_RECIPE_POLICY,'variantPlan':copy.deepcopy(runner.MIDPOINT_PLAN)}
        runner.checked_variant_plan(original,False);runner.checked_variant_plan(midpoint,True)
        for recipe,mode in ((original,True),(midpoint,False),({'policy':runner.MIDPOINT_RECIPE_POLICY},True)):
            with self.assertRaises(ValueError):runner.checked_variant_plan(recipe,mode)
        midpoint['variantPlan']['minimumBlockFloors']=[0,128,240]
        with self.assertRaises(ValueError):runner.checked_variant_plan(midpoint,True)

    def test_new_scope_has_two_guarded_initializers_exact_21_registered_hooks_and_both_qa_renderer_families(self):
        with tempfile.TemporaryDirectory() as temp:
            root=Path(temp).resolve();record=qa_fixture(root);runner.material_qa_contract(record,{},root)
            self.assertEqual(len(runner.CLIENT_MIXINS),21)
            self.assertIn('dev.overhead.render.BodyLightDiagnosticRenderer',runner.MATERIAL_HELPERS)
    def test_cpu_production_other_renderer_and_missing_helper_remain_excluded(self):
        for extra in ('dev/overhead/render/BodyLightDiagnosticRegression','dev/overhead/render/OverheadRenderer','dev/overhead/render/OtherRenderer'):
            with tempfile.TemporaryDirectory() as temp:
                root=Path(temp).resolve();record=qa_fixture(root,(extra,))
                with self.assertRaises(ValueError):runner.material_qa_contract(record,{},root)
        with tempfile.TemporaryDirectory() as temp:
            root=Path(temp).resolve();record=qa_fixture(root);record['materialHelpers'].pop()
            with self.assertRaises(ValueError):runner.material_qa_contract(record,{},root)
    def test_exact_p25_pin_is_required_before_any_profile_writes(self):
        with tempfile.TemporaryDirectory() as temp:
            root=Path(temp).resolve();args=SimpleNamespace(profile='body-light-test',timeout=360,expected_recipe_sha256='1'*64,expected_jar_sha256='0'*64)
            with self.assertRaises(ValueError):runner.prepare(args,root)
            self.assertFalse((root/'build').exists())
    def test_owned_clean_process_and_strict_six_frame_evidence_are_constructed_only(self):
        with tempfile.TemporaryDirectory() as temp:
            root=Path(temp).resolve();game=root/'game';evidence=root/'evidence';private=root/'launch'
            for path in (game/'config',evidence,private):path.mkdir(parents=True)
            initial=game/'config/iris.properties';initial.write_text('enableShaders=true\n','utf-8')
            report=fixture(evidence);(evidence/'body-light-diagnostic-report.json').write_text(json.dumps(report),'utf-8')
            plan=runner.LaunchPlan(['never-launch'],game,evidence,private,{}, {'profile':'body-light-test','productionJarSha256':runner.CANDIDATE_SHA256,
                'qaSourceSha256':QA_SOURCE,'qaClassSha256':QA_CLASS,'initialIrisPropertiesSha256':runner.digest(initial)})
            for code in (0,1):
                owner=mock.Mock();owner.start.return_value.wait.return_value=code;owner.close.return_value=False
                with mock.patch.object(runner,'verify_inputs'),mock.patch.object(runner,'ProcessOwner',return_value=owner):result=runner.execute(plan,360)
                self.assertEqual(result['status'],'constructed_body_light_diagnostic_completed_requires_visual_review' if code==0 else 'process_failed')
                self.assertFalse(result['compatibilityAcceptance']);self.assertFalse(result['performanceAcceptance'])

if __name__=='__main__':unittest.main()
