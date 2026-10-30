"""Synthetic material recipe/lifecycle fixtures; never creates a real build profile or starts Java."""
import copy
import hashlib
import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile
from types import SimpleNamespace
import unittest
from unittest import mock
import zipfile

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import run_shader_material_diagnostic as runner
from test_shader_material_diagnostic_evidence import fixture, QA_SOURCE, QA_CLASS


def qa_fixture(root, *, extra_classes=(), omit_sources=()):
    source = root / 'build/frozen-material/sources'; source.mkdir(parents=True)
    jar = source.parent / 'native-material-qa.jar'
    clients = sorted(runner.CLIENT_MIXINS)
    families = {'dev/overhead/qa/OverheadVisualGameTest', 'dev/overhead/qa/EarlyOceanQaMixinPlugin',
        runner.MATERIAL_INITIALIZER.replace('.', '/'), *(name.replace('.', '/') for name in runner.MATERIAL_HELPERS),
        *('dev/overhead/qa/mixin/' + name for name in clients), *extra_classes}
    metadata = {'id': 'overhead-qa', 'version': 'test', 'environment': 'client', 'depends': {'overhead': '*'},
        'mixins': ['overhead.qa.mixins.json'], 'entrypoints': {'client': [runner.MATERIAL_INITIALIZER],
        'fabric-client-gametest': ['dev.overhead.qa.OverheadVisualGameTest']}}
    mixins = {'package': 'dev.overhead.qa.mixin', 'plugin': 'dev.overhead.qa.EarlyOceanQaMixinPlugin', 'client': clients}
    members = {'fabric.mod.json': json.dumps(metadata).encode(), 'overhead.qa.mixins.json': json.dumps(mixins).encode()}
    source_files = {}; class_files = {}; runtime = {}
    for family in families:
        payload = b'\xca\xfe\xba\xbe' + family.encode(); members[family + '.class'] = payload
        class_files[family + '.class'] = hashlib.sha256(payload).hexdigest()
        if family not in omit_sources:
            name = 'java/' + family + '.java'; text = '// synthetic ' + family + '\n'
            path = source / name; path.parent.mkdir(parents=True, exist_ok=True); path.write_text(text, 'utf-8')
            source_files[name] = hashlib.sha256(text.encode()).hexdigest()
    for name in ('fabric.mod.json', 'overhead.qa.mixins.json'):
        relative = 'resources/' + name; path = source / relative; path.parent.mkdir(parents=True, exist_ok=True)
        path.write_bytes(members[name]); runtime[relative] = source_files[relative] = runner.normalized_source(relative, members[name])
    with zipfile.ZipFile(jar, 'w') as archive:
        for name, payload in members.items(): archive.writestr(name, payload)
    return {'jar': {'path': str(jar), 'sha256': runner.digest(jar)}, 'sourceRoot': str(source),
        'sourceFiles': source_files, 'classFiles': class_files, 'runtimeResources': runtime,
        'members': {name: hashlib.sha256(payload).hexdigest() for name, payload in members.items()},
        'sourceSha256': runner.tree(source_files), 'classSha256': runner.tree(class_files),
        'clientInitializer': runner.MATERIAL_INITIALIZER, 'isolationMixin': runner.ISOLATION_MIXIN,
        'materialHelpers': sorted(runner.MATERIAL_HELPERS)}


class MaterialRecipeTests(unittest.TestCase):
    def test_ten_explicit_semantic_classes_are_required_not_material_uv_fallback(self):
        with tempfile.TemporaryDirectory() as folder:
            jar = Path(folder) / 'semantic.jar'; classes = {}
            with zipfile.ZipFile(jar, 'w') as archive:
                for name in runner.ROLE_CLASSES:
                    payload = b'\xca\xfe\xba\xbe' + name.encode(); archive.writestr(name, payload)
                    classes[name] = hashlib.sha256(payload).hexdigest()
            record = {'policy': runner.ROLE_ABI_POLICY, 'classSha256': classes}
            runner.semantic_candidate(jar, record)
            for mutate in (lambda d: d.update(policy='uv_material_inference'),
                           lambda d: d['classSha256'].pop(runner.ROLE_CLASSES[0]),
                           lambda d: d['classSha256'].update({runner.ROLE_CLASSES[0]: '0' * 64})):
                changed = copy.deepcopy(record); mutate(changed)
                with self.assertRaises(ValueError): runner.semantic_candidate(jar, changed)
            legacy = Path(folder) / 'legacy-p18.jar'
            with zipfile.ZipFile(legacy, 'w') as archive: archive.writestr('fabric.mod.json', '{}')
            with self.assertRaises(ValueError): runner.semantic_candidate(legacy, record)

    def test_only_chosen_frozen_p20_hash_is_admitted_before_any_profile_write(self):
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder)
            for candidate in ('0' * 64, 'a00a534a19abd8e8d7af6658c374369a57f8817139e9991b1723c8e0f25011b7'):
                args = SimpleNamespace(profile='never-created', timeout=60, expected_recipe_sha256='a' * 64,
                    expected_jar_sha256=candidate)
                with self.assertRaises(ValueError): runner.prepare(args, root)
            self.assertEqual([], list(root.iterdir()))

    def test_local_17_hook_contract_includes_exact_guarded_initializer_and_renderer(self):
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder); record = qa_fixture(root); before = copy.deepcopy(record)
            jar, source = runner.material_qa_contract(record, {}, root)
            self.assertEqual(before, record); self.assertEqual('native-material-qa.jar', jar.name)
            self.assertTrue(source.is_dir())
            self.assertIn(runner.RENDERER_FAMILY + '.class', record['classFiles'])

    def test_cpu_only_other_renderer_missing_helper_or_wrong_initializer_is_rejected(self):
        for family in ('dev/overhead/qa/ShaderMaterialInactiveRegression',
                       'dev/overhead/render/ShaderMaterialDiagnosticRegression',
                       'dev/overhead/render/OtherRenderer'):
            with self.subTest(family=family), tempfile.TemporaryDirectory() as folder:
                root = Path(folder); record = qa_fixture(root, extra_classes=(family,))
                with self.assertRaises(ValueError): runner.material_qa_contract(record, {}, root)
        for family in ('dev/overhead/qa/ShaderMaterialDiagnosticEvidence', 'dev/overhead/qa/ShaderMaterialPlayerAnchor', runner.RENDERER_FAMILY,
                       'dev/overhead/qa/mixin/' + runner.ISOLATION_MIXIN):
            with self.subTest(family=family), tempfile.TemporaryDirectory() as folder:
                root = Path(folder); record = qa_fixture(root, omit_sources=(family,))
                with self.assertRaises(ValueError): runner.material_qa_contract(record, {}, root)
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder); record = qa_fixture(root); record['clientInitializer'] = 'dev.overhead.qa.OtherBootstrap'
            with self.assertRaises(ValueError): runner.material_qa_contract(record, {}, root)

    def test_original_upstream139_inventory_is_ordered_and_raw_engine_path_stays_original(self):
        entries = ['raw-dependency-%d.jar' % n for n in range(139)]; control = Path('control.jar')
        runner.dependency_contract(entries, [str(control), *entries], control)
        for changed in (entries[:-1], ['ocean-copy/' + entries[0], *entries[1:]], list(reversed(entries))):
            with self.assertRaises(ValueError): runner.dependency_contract(changed, [str(control), *entries], control)

    def test_assembled_classpath_keeps_the_unchanged139_prefix_then_appends_candidate_and_qa(self):
        entries = ['raw-dependency-%d.jar' % n for n in range(139)]
        candidate, qa = Path('candidate.jar'), Path('native-material-qa.jar')
        result = runner.assembled_classpath(entries, candidate, qa)
        self.assertEqual(entries, result[:139]); self.assertEqual([str(candidate), str(qa)], result[139:])
        self.assertEqual(141, len(result))
        for bad, production, helper in ((entries[:-1], candidate, qa),
                ([entries[0], *entries[1:-1], entries[0]], candidate, qa),
                (entries, Path(entries[0]), qa), (entries, candidate, candidate)):
            with self.assertRaises(ValueError): runner.assembled_classpath(bad, production, helper)

    def test_exact17_hook_set_rejects_same_length_replacement_even_if_fully_fingerprinted(self):
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder); record = qa_fixture(root)
            jar = Path(record['jar']['path'])
            with zipfile.ZipFile(jar) as archive: payloads = {name: archive.read(name) for name in archive.namelist()}
            meta = json.loads(payloads['overhead.qa.mixins.json'])
            meta['client'][meta['client'].index('StageOceanMixin')] = 'OtherHookMixin'
            payloads['overhead.qa.mixins.json'] = json.dumps(meta).encode()
            extra = 'dev/overhead/qa/mixin/OtherHookMixin.class'; payloads[extra] = b'\xca\xfe\xba\xbeOtherHook'
            record['classFiles'][extra] = hashlib.sha256(payloads[extra]).hexdigest()
            record['classSha256'] = runner.tree(record['classFiles'])
            source = Path(record['sourceRoot']); relative = 'java/dev/overhead/qa/mixin/OtherHookMixin.java'
            path = source / relative; path.write_bytes(b'// OtherHook\n')
            record['sourceFiles'][relative] = runner.normalized_source(relative, path.read_bytes())
            resource = 'resources/overhead.qa.mixins.json'; (source / resource).write_bytes(payloads['overhead.qa.mixins.json'])
            record['runtimeResources'][resource] = record['sourceFiles'][resource] = runner.normalized_source(resource, payloads['overhead.qa.mixins.json'])
            record['sourceSha256'] = runner.tree(record['sourceFiles'])
            with zipfile.ZipFile(jar, 'w') as archive:
                for name, value in payloads.items(): archive.writestr(name, value)
            record['members'] = {name: hashlib.sha256(value).hexdigest() for name, value in payloads.items()}
            record['jar']['sha256'] = runner.digest(jar)
            with self.assertRaises(ValueError): runner.material_qa_contract(record, {}, root)


class FakeProcess:
    def __init__(self, code=0, error=None): self.code, self.error = code, error
    def wait(self, timeout):
        if self.error: raise self.error
        return self.code


class FakeOwner:
    def __init__(self, process=None, descendants=False, start_error=False):
        self.process = process or FakeProcess(); self.descendants = descendants; self.start_error = start_error; self.started = False
    def start(self, *args, **kwargs):
        self.started = True
        if self.start_error: raise OSError('synthetic')
        return self.process
    def stop(self): return True
    def close(self): return self.descendants


def plan_fixture(root):
    game, evidence, private = (root / name for name in ('game', 'evidence', 'launch'))
    for path in (game / 'config', evidence, private): path.mkdir(parents=True)
    properties = game / 'config/iris.properties'; properties.write_bytes(b'synthetic private config\n')
    report = fixture(evidence); report['productionJarSha256'] = runner.CANDIDATE_SHA256
    (evidence / 'shader-material-diagnostic-report.json').write_text(json.dumps(report))
    command = ['never-launch-material-fixture']
    audit = {'profile': 'synthetic', 'productionJarSha256': runner.CANDIDATE_SHA256,
        'qaSourceSha256': QA_SOURCE, 'qaClassSha256': QA_CLASS, 'initialIrisPropertiesSha256': runner.digest(properties),
        'commandSha256': hashlib.sha256(json.dumps(command, separators=(',', ':')).encode()).hexdigest()}
    (private / 'launch-audit.json').write_text(json.dumps(audit))
    return runner.LaunchPlan(command, game, evidence, private,
        {str(private / 'launch-audit.json'): runner.digest(private / 'launch-audit.json')}, audit)


class MaterialLifecycleTests(unittest.TestCase):
    def test_completed_six_frame_run_requires_clean_exit_and_remains_constructed_diagnostic(self):
        with tempfile.TemporaryDirectory() as folder:
            plan = plan_fixture(Path(folder)); owner = FakeOwner()
            with mock.patch.object(runner, 'ProcessOwner', return_value=owner): result = runner.execute(plan, 60)
            self.assertTrue(owner.started)
            self.assertEqual('constructed_material_diagnostic_completed_requires_visual_review', result['status'])
            self.assertEqual(6, len(result['images'])); self.assertIs(False, result['gpuCompletionClaimed'])
            self.assertIs(False, result['compatibilityAcceptance']); self.assertIs(False, result['performanceAcceptance'])

    def test_start_timeout_descendant_nonzero_or_incomplete_evidence_never_pass(self):
        for owner in (FakeOwner(start_error=True), FakeOwner(FakeProcess(error=subprocess.TimeoutExpired('synthetic', 60))),
                      FakeOwner(descendants=True), FakeOwner(FakeProcess(code=1))):
            with self.subTest(owner=owner), tempfile.TemporaryDirectory() as folder:
                plan = plan_fixture(Path(folder))
                with mock.patch.object(runner, 'ProcessOwner', return_value=owner): result = runner.execute(plan, 60)
                self.assertNotEqual('constructed_material_diagnostic_completed_requires_visual_review', result['status'])
                self.assertTrue((plan.private / 'outcome.json').is_file())
        with tempfile.TemporaryDirectory() as folder:
            plan = plan_fixture(Path(folder)); (plan.evidence / 'shader-material-diagnostic-report.json').unlink()
            with mock.patch.object(runner, 'ProcessOwner', return_value=FakeOwner()): result = runner.execute(plan, 60)
            self.assertEqual('evidence_missing_or_invalid', result['status'])

    def test_command_input_or_environment_mutation_fails_before_start(self):
        for mutation in ('command', 'audit', 'environment'):
            with self.subTest(mutation=mutation), tempfile.TemporaryDirectory() as folder:
                plan = plan_fixture(Path(folder)); owner = FakeOwner()
                if mutation == 'command': plan.command.append('-javaagent:untrusted')
                elif mutation == 'audit': plan.audit['qaClassSha256'] = 'f' * 64
                extra_environment = {'JAVA_TOOL_OPTIONS': '-javaagent:untrusted'} if mutation == 'environment' else {}
                with mock.patch.object(runner, 'ProcessOwner', return_value=owner), mock.patch.dict(os.environ, extra_environment):
                    with self.assertRaises(ValueError): runner.execute(plan, 60)
                self.assertFalse(owner.started)


if __name__ == '__main__':
    unittest.main()
