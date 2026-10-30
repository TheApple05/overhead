"""Pure manifests, DLI and owned-process fixtures; never invoke Java or prepare real profiles."""
import copy
import hashlib
import json
import os
from pathlib import Path
import subprocess
import struct
import sys
import tempfile
import unittest
from unittest import mock
import zipfile

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import run_shader_compatibility_qa as runner
from test_shader_compatibility_evidence import fixtures, PRODUCTION, QA_SOURCE, QA_CLASS, PACK, SODIUM


def digest_bytes(value):
    return hashlib.sha256(value).hexdigest()


def tree(values):
    return digest_bytes(''.join(k + '\0' + v + '\n' for k, v in sorted(values.items())).encode())


def native_qa_fixture(root, *, extra_classes=(), omit_sources=(), photon=False,
                      body_minimum=False, natural_animals=False, body_maximum=False, natural_arrival=False):
    source_root = root / 'build/frozen-qa/sources'; source_root.mkdir(parents=True)
    jar = root / 'build/frozen-qa/native-qa.jar'
    mixin_names = ['FixedIrisTimerMixin', 'ProfilePackedEmissionMixin'] + ['Stage%dMixin' % i for i in range(1, 15)]
    body = body_minimum or body_maximum or natural_arrival
    resource = ('overhead.qa.photon32-natural-arrival.mixins.json' if natural_arrival else
                'overhead.qa.photon29-natural-animals.mixins.json' if body_maximum else
                'overhead.qa.natural-animals.mixins.json' if natural_animals else
                'overhead.qa.photon26.mixins.json' if body_minimum else 'overhead.qa.mixins.json')
    if photon or body:
        mixin_names = list(runner.NATURAL_ANIMAL_MIXINS if natural_animals else
                           runner.PHOTON_BODY_MIXINS if body else runner.PHOTON_MIXINS)
    families = {'ShaderCompatibilityEvidence', 'BioluminescentVisualFixture', 'LivingOceanVisualFixture',
                'OverheadVisualGameTest', 'EarlyOceanQaMixinPlugin', *('mixin/' + n for n in mixin_names), *extra_classes}
    if photon or body:
        families.update(('PhotonPresentationEvidence', 'PhotonPoolPublication', 'PhotonPoolConfigSave'))
    if body:
        families.update(('PhotonBodyMinimumEvidence', 'EarlyOceanEvidenceIdentity', 'ShaderMaterialDiagnosticBootstrap',
                         'ShaderMaterialDiagnosticEvidence', 'BodyLightDiagnosticBootstrap', 'BodyLightDiagnosticEvidence'))
    if natural_animals: families.update(('NaturalAnimalReceipt', 'NaturalAnimalProjection'))
    metadata = {'id': 'overhead-qa', 'version': 'test', 'mixins': [resource],
                'depends': {'overhead': '*'}, 'entrypoints': {'fabric-client-gametest': ['dev.overhead.qa.OverheadVisualGameTest']}}
    if body: metadata['entrypoints']['client'] = ['dev.overhead.qa.ShaderMaterialDiagnosticBootstrap',
                                                'dev.overhead.qa.BodyLightDiagnosticBootstrap']
    mixins = {'package': 'dev.overhead.qa.mixin', 'plugin': 'dev.overhead.qa.EarlyOceanQaMixinPlugin', 'client': mixin_names}
    resource_bytes = {'fabric.mod.json': json.dumps(metadata).encode(), resource: json.dumps(mixins).encode()}
    source_files = {}; classes = {}; members = {}
    for family in families:
        name = 'dev/overhead/qa/' + family
        payload = b'\xca\xfe\xba\xbe' + name.encode()
        classes[name + '.class'] = digest_bytes(payload); members[name + '.class'] = payload
        if family not in omit_sources:
            path = source_root / ('java/' + name + '.java'); path.parent.mkdir(parents=True, exist_ok=True)
            source_text = '// pure fixture: ' + family + '\n'
            path.write_text(source_text, 'utf-8')
            source_files['java/' + name + '.java'] = digest_bytes(source_text.encode('utf-8'))
    runtime = {}
    for name, payload in resource_bytes.items():
        path = source_root / 'resources' / name; path.parent.mkdir(parents=True, exist_ok=True); path.write_bytes(payload)
        text = payload.decode()
        if name == 'fabric.mod.json':
            value = json.loads(text); value.pop('version'); text = json.dumps(value, separators=(',', ':'), ensure_ascii=False)
        runtime['resources/' + name] = source_files['resources/' + name] = digest_bytes(text.encode())
        members[name] = payload
    with zipfile.ZipFile(jar, 'w') as archive:
        for name, payload in members.items(): archive.writestr(name, payload)
    record = {'jar': {'path': str(jar), 'sha256': runner.digest(jar)}, 'sourceRoot': str(source_root),
              'sourceFiles': source_files, 'classFiles': classes, 'runtimeResources': runtime,
              'members': {name: digest_bytes(payload) for name, payload in members.items()},
              'sourceSha256': tree(source_files), 'classSha256': tree(classes)}
    return record


class ShaderRecipeTests(unittest.TestCase):
    def test_arrival_requires_receipts_and_is_exclusive_with_every_older_target(self):
        self.assertTrue(runner.photon_modes(natural_arrival=True, natural_animals=True))
        for flags in ({'natural_arrival':True}, {'natural_arrival':1, 'natural_animals':True},
                      *({'natural_arrival':True, 'natural_animals':True, old:True}
                        for old in ('photon', 'body_minimum', 'body_maximum'))):
            with self.subTest(flags=flags), self.assertRaises(ValueError): runner.photon_modes(**flags)

    def test_arrival_resource_is_distinct_with_the_same28_hooks_and_cannot_relabel_maximum(self):
        with tempfile.TemporaryDirectory() as folder:
            root=Path(folder); record=native_qa_fixture(root,natural_arrival=True,natural_animals=True)
            before=copy.deepcopy(record)
            runner.qa_contract(record,{},root,natural_arrival=True,natural_animals=True)
            self.assertEqual(before,record)
            with zipfile.ZipFile(record['jar']['path']) as archive:
                self.assertEqual(list(runner.NATURAL_ANIMAL_MIXINS),json.loads(archive.read(
                    'overhead.qa.photon32-natural-arrival.mixins.json'))['client'])
            with self.assertRaises(ValueError):
                runner.qa_contract(record,{},root,body_maximum=True,natural_animals=True)

    def test_arrival_rejects_same_floor_p29_artifact_or_policy_before_profile_writes(self):
        for bad in ('archive','policy'):
            with self.subTest(bad=bad),tempfile.TemporaryDirectory() as folder:
                root=Path(folder);(root/'build').mkdir()
                production=runner.PHOTON_BODY_MAXIMUM_PRODUCTION_SHA if bad=='archive' else runner.NATURAL_ARRIVAL_PRODUCTION_SHA
                recipe={'schemaVersion':1,'productionJarSha256':production,
                        'policy':runner.PHOTON_BODY_MAXIMUM_RECIPE_POLICY if bad=='policy' else runner.NATURAL_ARRIVAL_RECIPE_POLICY}
                path=root/'build/recipe.json';path.write_text(json.dumps(recipe))
                import argparse
                args=argparse.Namespace(recipe=path,expected_recipe_sha256=runner.digest(path),expected_jar_sha256=production,
                    profile='p32-pure-guard',timeout=30,natural_arrival=True,natural_animal_receipts=True)
                with mock.patch.object(runner,'ProcessOwner') as owner,self.assertRaises(ValueError):runner.prepare(args,root)
                owner.assert_not_called();self.assertFalse((root/'build/controlled-shader').exists())

    def test_maximum_scope_is_explicit_exclusive_and_cannot_replace_the_old_minimum_mode(self):
        self.assertFalse(runner.photon_modes())
        self.assertFalse(runner.photon_modes(photon=True))
        self.assertTrue(runner.photon_modes(body_minimum=True))
        self.assertTrue(runner.photon_modes(body_minimum=True, natural_animals=True))
        self.assertTrue(runner.photon_modes(body_maximum=True, natural_animals=True))
        for flags in ({'photon':True, 'body_minimum':True}, {'photon':True, 'body_maximum':True, 'natural_animals':True},
                      {'body_minimum':True, 'body_maximum':True, 'natural_animals':True}, {'body_maximum':True},
                      {'natural_animals':True}, {'body_maximum':1, 'natural_animals':True}):
            with self.subTest(flags=flags), self.assertRaises(ValueError): runner.photon_modes(**flags)

    def test_maximum_and_minimum_keep_their_distinct_resources_with_the_same28_ordered_hooks(self):
        for maximum in (False, True):
            with self.subTest(maximum=maximum), tempfile.TemporaryDirectory() as folder:
                root=Path(folder); record=native_qa_fixture(root, body_minimum=not maximum,
                    body_maximum=maximum, natural_animals=True)
                before=copy.deepcopy(record)
                runner.qa_contract(record, {}, root, body_minimum=not maximum, body_maximum=maximum, natural_animals=True)
                self.assertEqual(before, record)
                expected='overhead.qa.photon29-natural-animals.mixins.json' if maximum else 'overhead.qa.natural-animals.mixins.json'
                self.assertIn('resources/'+expected, record['runtimeResources'])
                with zipfile.ZipFile(record['jar']['path']) as archive:
                    self.assertEqual(json.loads(archive.read(expected))['client'], list(runner.NATURAL_ANIMAL_MIXINS))
                with self.assertRaises(ValueError):
                    runner.qa_contract(record, {}, root, body_minimum=maximum, body_maximum=not maximum, natural_animals=True)

    def test_maximum_requires_the_exact_p29_sha_and_recipe_before_any_profile_write(self):
        for bad in ('archive', 'policy'):
            with self.subTest(bad=bad), tempfile.TemporaryDirectory() as folder:
                root=Path(folder); (root/'build').mkdir()
                production=runner.PHOTON_BODY_PRODUCTION_SHA if bad=='archive' else runner.PHOTON_BODY_MAXIMUM_PRODUCTION_SHA
                recipe={'schemaVersion':1, 'productionJarSha256':production,
                        'policy':runner.NATURAL_ANIMAL_RECIPE_POLICY if bad=='policy' else runner.PHOTON_BODY_MAXIMUM_RECIPE_POLICY}
                path=root/'build/recipe.json';path.write_text(json.dumps(recipe))
                import argparse
                args=argparse.Namespace(recipe=path, expected_recipe_sha256=runner.digest(path), expected_jar_sha256=production,
                    profile='p29-pure-guard', timeout=30, photon_body_maximum=True, natural_animal_receipts=True)
                with mock.patch.object(runner,'ProcessOwner') as owner, self.assertRaises(ValueError): runner.prepare(args,root)
                owner.assert_not_called();self.assertFalse((root/'build/controlled-shader').exists())

    def test_production_and_qa_append_after_the_unchanged_upstream139_prefix(self):
        upstream = ['dependency-%d.jar' % index for index in range(139)]
        result = runner.assembled_classpath(upstream, Path('production.jar'), Path('qa.jar'))
        self.assertEqual(upstream, result[:139])
        self.assertEqual(['production.jar', 'qa.jar'], result[139:])
        self.assertEqual(139, len(upstream))
        for production, qa in ((upstream[0], 'qa.jar'), ('production.jar', 'production.jar')):
            with self.assertRaises(ValueError):
                runner.assembled_classpath(upstream, production, qa)

    def test_dependencies_are_exact_ordered_upstream139_not_same_named_replacements(self):
        control = Path('control.jar'); entries = ['dependency-%d.jar' % n for n in range(139)]
        original = [str(control), *entries]
        runner.dependency_contract(entries, original, control)
        for bad in (entries[:-1], [*entries[:-1], entries[0]], [entries[1], entries[0], *entries[2:]],
                    ['other-path/' + entries[0], *entries[1:]]):
            with self.subTest(first=bad[:2]):
                with self.assertRaises(ValueError): runner.dependency_contract(bad, original, control)
        with self.assertRaises(ValueError): runner.dependency_contract(entries, [*original, str(control)], control)

    def test_dli_changes_only_control_group_preserving_raw_minecraft_and_other_lines(self):
        control, production, qa = map(Path, ('control.jar', 'production.jar', 'qa.jar'))
        text = 'commonProperties\r\n\tfabric.development=true\r\n\tfabric.classPathGroups=control.jar\r\n\tfabric.gameJarPath=raw-common.jar\r\nclientProperties\r\n\tfabric.gameJarPath.client=raw-client.jar\r\n'
        result = runner.rewrite_dli(text, control_jar=control, production_jar=production,
                                   qa_jar=qa, dependency_entries=['raw-common.jar', 'raw-client.jar'])
        self.assertEqual(text.replace('fabric.classPathGroups=control.jar',
             'fabric.classPathGroups=production.jar' + os.pathsep * 2 + 'qa.jar'), result)
        for changed in (text.replace('control.jar', 'unexpected.jar'), text.replace('raw-client.jar', 'ocean-client.jar'),
                        text + '\tfabric.classPathGroups=control.jar\n', text + '\tpassword=secret\n'):
            with self.assertRaises(ValueError):
                runner.rewrite_dli(changed, control_jar=control, production_jar=production,
                    qa_jar=qa, dependency_entries=['raw-common.jar', 'raw-client.jar'])

    def test_native_qa_requires_complete_scoped_sources_resources_and_16_mixins(self):
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder); record = native_qa_fixture(root)
            before = copy.deepcopy(record); pinned = {}
            jar, source = runner.qa_contract(record, pinned, root)
            self.assertEqual(before, record)
            self.assertEqual('native-qa.jar', jar.name); self.assertTrue(source.is_dir())
            self.assertIn(str(jar), pinned)
            record['sourceSha256'] = '0' * 64
            with self.assertRaises(ValueError): runner.qa_contract(record, {}, root)

    def test_cpu_only_or_unscoped_classes_cannot_enter_native_jar(self):
        for family in ('CloudMeshGoldenQA', 'SurfaceMaterialProbeRegression', 'AmbientPackingGolden'):
            with self.subTest(family=family), tempfile.TemporaryDirectory() as folder:
                root = Path(folder); record = native_qa_fixture(root, extra_classes=(family,))
                with self.assertRaises(ValueError): runner.qa_contract(record, {}, root)
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder); record = native_qa_fixture(root, omit_sources=('BioluminescentVisualFixture',))
            with self.assertRaises(ValueError): runner.qa_contract(record, {}, root)
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder); record = native_qa_fixture(root, omit_sources=('mixin/ProfilePackedEmissionMixin',))
            with self.assertRaises(ValueError): runner.qa_contract(record, {}, root)

    def test_missing_mismatched_or_authentication_inputs_fail_without_mutation(self):
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder); file = root / 'plain.json'; file.write_text('{}')
            with self.assertRaises(ValueError): runner.pinned_file({'path': str(file), 'sha256': '0' * 64}, {})
            auth = root / 'accounts.json'; auth.write_text('{}')
            with self.assertRaises(ValueError): runner.read_json(auth)
            with self.assertRaises(ValueError): runner.checked_path(root / 'other', root=root / 'build', file=False)
            self.assertEqual(['accounts.json', 'plain.json'], sorted(p.name for p in root.iterdir()))


class FakeProcess:
    def __init__(self, code=0, error=None, on_wait=None): self.code, self.error, self.on_wait = code, error, on_wait
    def wait(self, timeout):
        if self.on_wait: self.on_wait()
        if self.error: raise self.error
        return self.code


class FakeOwner:
    def __init__(self, process=None, *, descendants=False, start_error=False):
        self.process = process or FakeProcess(); self.descendants = descendants; self.start_error = start_error
        self.stopped = False; self.started = False
    def start(self, command, **kwargs):
        self.started = True
        if self.start_error: raise OSError('fixture')
        return self.process
    def stop(self): self.stopped = True; return True
    def close(self): return self.descendants


def plan_fixture(root, reports=None):
    game, evidence, private = (root / name for name in ('game', 'evidence', 'launch'))
    for path in (game / 'config', evidence, private): path.mkdir(parents=True)
    props = game / 'config/iris.properties'; props.write_bytes(b'fixture disposable Iris config\n')
    command = ['never-launch-java-fixture']
    audit = {'profile': 'pure-fixture', 'productionJarSha256': PRODUCTION, 'shaderPack': PACK,
        'sodiumVersion': SODIUM, 'qaSourceSha256': QA_SOURCE, 'qaClassSha256': QA_CLASS,
        'upstreamNightPrerequisiteBlocked': False, 'initialIrisPropertiesSha256': runner.digest(props),
        'commandSha256': digest_bytes(json.dumps(command, separators=(',', ':')).encode())}
    (private / 'launch-audit.json').write_text(json.dumps(audit))
    main, natural, pool = reports or fixtures()
    for path, value in ((evidence / 'report.json', main), (evidence / 'early-ocean-report.json', natural),
                        (evidence / 'water-safety/bioluminescence-report.json', pool)):
        path.parent.mkdir(parents=True, exist_ok=True); path.write_text(json.dumps(value))
    return runner.LaunchPlan(command, game, evidence, private,
        {str(private / 'launch-audit.json'): runner.digest(private / 'launch-audit.json')}, audit)


class ShaderOwnedExecutionTests(unittest.TestCase):
    def test_arrival_audit_binds_artifact_requested_fade_and_properties_before_launch(self):
        runner.verify_arrival_selection({},['old-command'])
        audit={'naturalArrival':True,'policy':runner.NATURAL_ARRIVAL_RECIPE_POLICY,
            'productionJarSha256':runner.NATURAL_ARRIVAL_PRODUCTION_SHA,'requestedBodyFloor':240,
            'requestedNaturalFadeTicks':12,'naturalAnimalReceipts':True}
        command=['-Doverhead.qa.'+k+'='+v for k,v in (('naturalArrival','true'),('photonBodyMaximum','false'),
            ('photonBodyMinimum','false'),('photonPresentation','false'),('naturalAnimalReceipts','true'))]
        runner.verify_arrival_selection(audit,command)
        for mutation in ('sha','policy','floor','fade','mixed_maximum','missing_property','duplicate_property','inherited','boolean'):
            current=copy.deepcopy(audit);args=command.copy()
            if mutation=='sha':current['productionJarSha256']=runner.PHOTON_BODY_MAXIMUM_PRODUCTION_SHA
            elif mutation=='policy':current['policy']=runner.PHOTON_BODY_MAXIMUM_RECIPE_POLICY
            elif mutation=='floor':current['requestedBodyFloor']=192
            elif mutation=='fade':current['requestedNaturalFadeTicks']=60
            elif mutation=='mixed_maximum':current['photonBodyMaximum']=True
            elif mutation=='missing_property':args.pop()
            elif mutation=='duplicate_property':args.append(args[0])
            elif mutation=='boolean':current['naturalArrival']=1
            else:current={}
            with self.subTest(mutation=mutation),self.assertRaises(ValueError):runner.verify_arrival_selection(current,args)

    def test_arrival_execute_uses_only_arrival_validator_and_arrival_receipt_scope(self):
        with tempfile.TemporaryDirectory() as folder:
            plan=plan_fixture(Path(folder));owner=FakeOwner()
            plan.audit.update(naturalArrival=True,policy=runner.NATURAL_ARRIVAL_RECIPE_POLICY,
                productionJarSha256=runner.NATURAL_ARRIVAL_PRODUCTION_SHA,requestedBodyFloor=240,
                requestedNaturalFadeTicks=12,naturalAnimalReceipts=True)
            plan.command.extend('-Doverhead.qa.'+k+'='+v for k,v in (('naturalArrival','true'),('photonBodyMaximum','false'),
                ('photonBodyMinimum','false'),('photonPresentation','false'),('naturalAnimalReceipts','true')))
            plan.audit['commandSha256']=digest_bytes(json.dumps(plan.command,separators=(',',':')).encode())
            audit_file=plan.private/'launch-audit.json';audit_file.write_text(json.dumps(plan.audit));plan.pinned[str(audit_file)]=runner.digest(audit_file)
            main=runner.read_json(plan.evidence/'report.json');main['naturalAnimalReceipts']={'samples':[]}
            (plan.evidence/'report.json').write_text(json.dumps(main))
            timestamp_file=plan.evidence/'early-native-underwater-frames/timestamps.json';timestamp_file.parent.mkdir()
            timestamp_file.write_text(json.dumps({'frames':[]}))
            with mock.patch.object(runner,'ProcessOwner',return_value=owner), \
                 mock.patch.object(runner,'validate_shader_compatibility_report',return_value={'status':'runtime_clean_requires_visual_review'}), \
                 mock.patch.object(runner,'validate_media_inventory',return_value={}), \
                 mock.patch('natural_arrival_evidence.validate_natural_arrival',return_value={'floor':240}) as arrival, \
                 mock.patch('photon_body_maximum_evidence.validate_photon_body_maximum') as maximum, \
                 mock.patch('photon_body_minimum_evidence.validate_photon_body_minimum') as minimum, \
                 mock.patch('natural_animal_evidence.validate_natural_animal_receipts',return_value={}) as natural:
                result=runner.execute(plan,30)
            self.assertEqual('runtime_clean_requires_visual_review',result['status']);self.assertTrue(owner.started)
            arrival.assert_called_once();maximum.assert_not_called();minimum.assert_not_called()
            self.assertEqual({'natural_arrival':True},natural.call_args.kwargs)
            self.assertEqual({'floor':240},result['photonNaturalArrival']);self.assertNotIn('photonBodyMaximum',result)

    def test_maximum_launch_audit_properties_and_floor_are_bound_without_changing_old_defaults(self):
        runner.verify_maximum_selection({}, ['old-command'])
        audit={'photonBodyMaximum':True, 'policy':runner.PHOTON_BODY_MAXIMUM_RECIPE_POLICY,
               'productionJarSha256':runner.PHOTON_BODY_MAXIMUM_PRODUCTION_SHA, 'requestedBodyFloor':240,
               'naturalAnimalReceipts':True}
        command=['-Doverhead.qa.'+k+'='+v for k,v in (('photonBodyMaximum','true'),('photonBodyMinimum','false'),
                 ('photonPresentation','false'),('naturalAnimalReceipts','true'))]
        runner.verify_maximum_selection(audit,command)
        for mutation in ('floor','sha','policy','missing_receipts','mixed_minimum','missing_property','inherited'):
            with self.subTest(mutation=mutation):
                current=copy.deepcopy(audit);args=command.copy()
                if mutation=='floor':current['requestedBodyFloor']=192
                elif mutation=='sha':current['productionJarSha256']=runner.PHOTON_BODY_PRODUCTION_SHA
                elif mutation=='policy':current['policy']=runner.NATURAL_ANIMAL_RECIPE_POLICY
                elif mutation=='missing_receipts':current['naturalAnimalReceipts']=False
                elif mutation=='mixed_minimum':current['photonBodyMinimum']=True
                elif mutation=='missing_property':args.pop()
                else:current={}
                with self.assertRaises(ValueError):runner.verify_maximum_selection(current,args)

    def test_maximum_execute_dispatches_only_its_validator_and_explicit_maximum_receipt_scope(self):
        with tempfile.TemporaryDirectory() as folder:
            plan=plan_fixture(Path(folder));owner=FakeOwner()
            plan.audit.update(photonBodyMaximum=True,policy=runner.PHOTON_BODY_MAXIMUM_RECIPE_POLICY,
                productionJarSha256=runner.PHOTON_BODY_MAXIMUM_PRODUCTION_SHA,requestedBodyFloor=240,naturalAnimalReceipts=True)
            plan.command.extend('-Doverhead.qa.'+k+'='+v for k,v in (('photonBodyMaximum','true'),('photonBodyMinimum','false'),
                                ('photonPresentation','false'),('naturalAnimalReceipts','true')))
            plan.audit['commandSha256']=digest_bytes(json.dumps(plan.command,separators=(',',':')).encode())
            audit_file=plan.private/'launch-audit.json';audit_file.write_text(json.dumps(plan.audit));plan.pinned[str(audit_file)]=runner.digest(audit_file)
            main=runner.read_json(plan.evidence/'report.json');main['naturalAnimalReceipts']={'samples':[]}
            (plan.evidence/'report.json').write_text(json.dumps(main))
            timestamp_file=plan.evidence/'early-native-underwater-frames/timestamps.json';timestamp_file.parent.mkdir()
            timestamp_file.write_text(json.dumps({'frames':[]}))
            with mock.patch.object(runner,'ProcessOwner',return_value=owner), \
                 mock.patch.object(runner,'validate_shader_compatibility_report',return_value={'status':'runtime_clean_requires_visual_review'}), \
                 mock.patch.object(runner,'validate_media_inventory',return_value={}), \
                 mock.patch('photon_body_maximum_evidence.validate_photon_body_maximum',return_value={'floor':240}) as maximum, \
                 mock.patch('photon_body_minimum_evidence.validate_photon_body_minimum') as minimum, \
                 mock.patch('natural_animal_evidence.validate_natural_animal_receipts',return_value={}) as natural:
                result=runner.execute(plan,30)
            self.assertEqual('runtime_clean_requires_visual_review',result['status']);self.assertTrue(owner.started)
            maximum.assert_called_once();minimum.assert_not_called()
            self.assertEqual({'body_maximum':True},natural.call_args.kwargs)
            self.assertEqual({'floor':240},result['photonBodyMaximum']);self.assertNotIn('photonBodyMinimum',result)

    def test_clean_world_and_owned_process_produce_review_required_not_acceptance(self):
        with tempfile.TemporaryDirectory() as folder:
            plan = plan_fixture(Path(folder)); owner = FakeOwner()
            with mock.patch.object(runner, 'ProcessOwner', return_value=owner), mock.patch.object(runner, 'validate_media_inventory', return_value={}):
                result = runner.execute(plan, 30)
            self.assertTrue(owner.started); self.assertFalse(owner.stopped)
            self.assertEqual('runtime_clean_requires_visual_review', result['status'])
            self.assertFalse(result['compatibilityAcceptance']); self.assertFalse(result['performanceAcceptance'])
            self.assertTrue((plan.private / 'outcome.json').is_file())

    def test_timeout_forced_descendant_start_failure_or_nonzero_exit_cannot_pass(self):
        owners = (FakeOwner(FakeProcess(error=subprocess.TimeoutExpired('fixture', 30))),
                  FakeOwner(descendants=True), FakeOwner(start_error=True), FakeOwner(FakeProcess(code=1)))
        for owner in owners:
            with self.subTest(owner=owner), tempfile.TemporaryDirectory() as folder:
                plan = plan_fixture(Path(folder))
                with mock.patch.object(runner, 'ProcessOwner', return_value=owner): result = runner.execute(plan, 30)
                self.assertNotEqual('runtime_clean_requires_visual_review', result['status'])
                self.assertTrue((plan.private / 'outcome.json').is_file())
                self.assertFalse(result['compatibilityAcceptance'])

    def test_world_close_failure_and_invalid_phase_report_are_preserved_as_failure(self):
        for mutate in (lambda r: r[0].update(worldClosedNormally=False),
                       lambda r: r[0]['shaderCompatibility']['checkpoints'][5]['iris'].update(fallback=True)):
            with tempfile.TemporaryDirectory() as folder:
                reports = fixtures(); mutate(reports); plan = plan_fixture(Path(folder), reports)
                with mock.patch.object(runner, 'ProcessOwner', return_value=FakeOwner()): result = runner.execute(plan, 30)
                self.assertEqual('evidence_missing_or_invalid', result['status'])

    def test_command_audit_or_java_environment_change_is_rejected_before_start(self):
        for mutation in ('command', 'audit', 'environment'):
            with self.subTest(mutation=mutation), tempfile.TemporaryDirectory() as folder:
                plan = plan_fixture(Path(folder)); owner = FakeOwner()
                if mutation == 'command': plan.command.append('-javaagent:untrusted')
                elif mutation == 'audit': plan.audit['shaderPack'] = 'another.zip'
                environment = {'JAVA_TOOL_OPTIONS': '-javaagent:untrusted'} if mutation == 'environment' else {}
                with mock.patch.object(runner, 'ProcessOwner', return_value=owner), mock.patch.dict(os.environ, environment):
                    with self.assertRaises(ValueError): runner.execute(plan, 30)
                self.assertFalse(owner.started)


class ShaderMediaTests(unittest.TestCase):
    def media(self, root):
        plan = plan_fixture(root)
        natural = {'nativeGameplayVideos': []}
        header = b'\x89PNG\r\n\x1a\n\0\0\0\rIHDR' + struct.pack('>II', 1920, 1080)
        for view in ('surface', 'underwater'):
            directory = plan.evidence / (view + '-frames'); directory.mkdir()
            frames = []
            for index in range(2):
                name = 'frame-%06d.png' % index; (directory / name).write_bytes(header)
                frames.append({'index': index, 'file': name})
            timeline = directory / 'timestamps.json'; timeline.write_text(json.dumps({'frames': frames}))
            movie = plan.evidence / (view + '.mp4'); movie.write_bytes(b'x' * 1024)
            natural['nativeGameplayVideos'].append({'status': 'captured_native_framebuffer_and_encoded',
                'frames': 2, 'video': str(movie), 'rawFrameDirectory': str(directory), 'timestamps': str(timeline)})
        pool = plan.evidence / 'water-safety/pool.png'; pool.write_bytes(header)
        return plan, natural, {'captures': [{'screenshot': str(pool)}]}

    def test_retained_media_is_bound_to_each_route_and_separate_pool_without_visual_claim(self):
        with tempfile.TemporaryDirectory() as folder:
            plan, natural, pool = self.media(Path(folder))
            result = runner.validate_media_inventory(plan, natural, pool)
            self.assertEqual(2, len(result['nativeVideos'])); self.assertEqual(1, len(result['constructedImages']))
            self.assertIs(False, result['compatibilityAcceptance'])
            self.assertNotIn(str(plan.evidence), json.dumps(result))

    def test_missing_alias_escape_dimensions_or_unrecorded_frames_are_rejected(self):
        for mutation in ('missing', 'alias', 'escape', 'dimensions', 'extra'):
            with self.subTest(mutation=mutation), tempfile.TemporaryDirectory() as folder:
                plan, natural, pool = self.media(Path(folder)); first = plan.evidence / 'surface-frames/frame-000000.png'
                if mutation == 'missing': first.unlink()
                elif mutation == 'alias': natural['nativeGameplayVideos'][1] = natural['nativeGameplayVideos'][0]
                elif mutation == 'escape': pool['captures'][0]['screenshot'] = str(Path(folder) / 'outside.png')
                elif mutation == 'dimensions': first.write_bytes(b'bad header')
                else: (first.parent / 'unrecorded.png').write_bytes(first.read_bytes())
                with self.assertRaises(ValueError): runner.validate_media_inventory(plan, natural, pool)


if __name__ == '__main__':
    unittest.main()
