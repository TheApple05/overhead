"""Controlled launcher regressions use fake files/processes and never start Java or Minecraft."""
import argparse
import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest
from unittest.mock import patch
import zipfile

from run_controlled_ocean_qa import (CONTROL_OUTPUTS, ControlledLaunchError, DEVELOPMENT_UUID, PRODUCTION_OUTPUTS,
                                     SAFE_REPORTS, digest, execute, prepare, read_input, scoped)
from controlled_process import ProcessOwner


class ControlledOceanTests(unittest.TestCase):
    def fixture(self, directory):
        root = Path(directory)
        workspace, reference = root / 'project', root / 'reference'
        workspace.mkdir(); reference.mkdir()
        for relative in PRODUCTION_OUTPUTS:
            (reference / relative).mkdir(parents=True)
        qa_classes = reference / 'build/classes/java/gametest'; qa_classes.mkdir(parents=True)
        source = reference / 'src/gametest/resources'; source.mkdir(parents=True)
        runtime = reference / 'build/resources/gametest'; runtime.mkdir(parents=True)
        metadata = {'id': 'overhead-qa', 'version': '1', 'mixins': ['qa.mixins.json'], 'environment': 'client'}
        for base in (source, runtime):
            (base / 'fabric.mod.json').write_text(json.dumps(metadata), 'utf-8')
            (base / 'qa.mixins.json').write_text(json.dumps({'client': ['First', 'Second']}), 'utf-8')
        minecraft = reference / 'minecraft.jar'
        with zipfile.ZipFile(minecraft, 'w') as archive:
            archive.writestr('fixture.txt', 'Minecraft fixture; not executable')
        entries = [str(reference / p) for p in PRODUCTION_OUTPUTS] + [str(qa_classes), str(runtime), str(minecraft)]
        config = reference / 'build/original.cfg'
        config.write_text('commonProperties\n\tfabric.development=true\n\tfabric.classPathGroups='
                          + os.pathsep.join(entries[:4]) + os.pathsep * 2 + os.pathsep.join(entries[4:6])
                          + '\nclientArgs\n\t--assetIndex\n\tfixture\n', 'utf-8')
        argfile = reference / 'build/reference.args'
        argfile.write_text('-classpath\n' + json.dumps(os.pathsep.join(entries)) + '\n', 'utf-8')
        spec = {'jvmArgs': ['-Dfabric.client.gametest', '-Dfabric.dli.config=' + str(config),
                            '-Dfabric.dli.env=client', '-Dfabric.dli.main=net.fabricmc.loader.impl.launch.knot.KnotClient',
                            '-Dfabric.client.gametest.testModResourcesPath=' + str(source),
                            '-Xms1G', '-Xmx2G', '@' + str(argfile)], 'classpath': os.pathsep.join(entries),
                'mainClass': 'net.fabricmc.devlaunchinjector.Main', 'args': [],
                'workingDirectory': str(reference / 'build/run/template')}
        spec_path = root / 'launch-spec.json'; spec_path.write_text(json.dumps(spec), 'utf-8')
        jar = root / 'selected.jar'
        with zipfile.ZipFile(jar, 'w') as archive:
            archive.writestr('fabric.mod.json', json.dumps({'id': 'overhead', 'version': 'fixture'}))
        java = root / 'java'; java.write_bytes(b'fake Java file; never executed')
        args = argparse.Namespace(reference_project=reference, launch_spec=spec_path, jar=jar,
                                  expected_jar_sha256=digest(jar), profile='test-run', mode='timing',
                                  java=java, video_encoder=None)
        return workspace, reference, args, spec, entries, config

    def save(self, args, spec):
        args.launch_spec.write_text(json.dumps(spec), 'utf-8')

    def test_only_production_entries_change_and_original_spec_and_dli_are_preserved(self):
        with tempfile.TemporaryDirectory() as directory:
            workspace, reference, args, spec, entries, original = self.fixture(directory)
            spec_bytes, config_bytes = args.launch_spec.read_bytes(), original.read_bytes()
            plan = prepare(args, workspace)
            import shlex
            changed = shlex.split((plan.private / 'classpath.args').read_text('utf-8'))[1].split(os.pathsep)
            self.assertEqual([str(args.jar), *entries[4:]], changed)
            self.assertEqual(spec_bytes, args.launch_spec.read_bytes())
            self.assertEqual(config_bytes, original.read_bytes())
            clone = (plan.private / 'launch.cfg').read_text('utf-8')
            self.assertIn('fabric.classPathGroups=' + str(args.jar) + os.pathsep * 2 + os.pathsep.join(entries[4:6]), clone)
            self.assertEqual(DEVELOPMENT_UUID, plan.command[plan.command.index('--uuid') + 1])
            self.assertEqual('Player0', plan.command[plan.command.index('--username') + 1])
            self.assertEqual('0', plan.command[plan.command.index('--accessToken') + 1])
            self.assertTrue(plan.game.is_relative_to(workspace / 'build'))
            self.assertTrue(plan.output.is_relative_to(workspace / 'build'))
            self.assertNotIn(str(workspace), json.dumps(plan.audit))
            with self.assertRaisesRegex(ControlledLaunchError, 'already exists'):
                prepare(args, workspace)

    def test_real_authentication_identity_and_personal_game_dirs_are_rejected(self):
        for app in (['--username', 'PersonalPlayer'], ['--accessToken', 'secret-that-must-not-print'],
                    ['--uuid', '11111111-1111-1111-1111-111111111111'], ['--xuid', 'real-account-id']):
            with self.subTest(app=app[0]), tempfile.TemporaryDirectory() as directory:
                workspace, _, args, spec, _, _ = self.fixture(directory); spec['args'] = app; self.save(args, spec)
                with self.assertRaises(ControlledLaunchError) as caught:
                    prepare(args, workspace)
                self.assertNotIn(app[-1], str(caught.exception))
        for field in ('workingDirectory', 'args'):
            with self.subTest(field=field), tempfile.TemporaryDirectory() as directory:
                workspace, _, args, spec, _, _ = self.fixture(directory)
                if field == 'workingDirectory': spec[field] = str(Path(directory) / 'personal-game')
                else: spec[field] = ['--gameDir', str(Path(directory) / 'personal-game')]
                self.save(args, spec)
                with self.assertRaisesRegex(ControlledLaunchError, 'personal|Personal'):
                    prepare(args, workspace)

    def test_stale_processed_qa_mixins_and_metadata_fail_before_java_or_run_creation(self):
        for filename, changed in [('qa.mixins.json', {'client': ['OldOnly']}),
                                  ('fabric.mod.json', {'id': 'overhead-qa', 'mixins': ['other.json']})]:
            with self.subTest(filename=filename), tempfile.TemporaryDirectory() as directory:
                workspace, reference, args, _, _, _ = self.fixture(directory)
                (reference / 'build/resources/gametest' / filename).write_text(json.dumps(changed), 'utf-8')
                with patch('subprocess.Popen') as process:
                    with self.assertRaisesRegex(ControlledLaunchError, 'gametestClasses'):
                        prepare(args, workspace)
                    process.assert_not_called()
                self.assertFalse((workspace / 'build/controlled-ocean').exists())

    def test_incomplete_classpath_and_mixed_dli_group_cannot_drop_qa_or_dependencies(self):
        for case in ('missing', 'mixed'):
            with self.subTest(case=case), tempfile.TemporaryDirectory() as directory:
                workspace, _, args, spec, entries, config = self.fixture(directory)
                if case == 'missing': spec['classpath'] = os.pathsep.join(entries[1:]); self.save(args, spec)
                else: config.write_text(config.read_text().replace(os.pathsep * 2, os.pathsep, 1), 'utf-8')
                with self.assertRaisesRegex(ControlledLaunchError, 'four production|non-production'):
                    prepare(args, workspace)

    def test_exact_unrelated_control_group_is_pruned_only_from_the_cloned_dli(self):
        with tempfile.TemporaryDirectory() as directory:
            workspace, reference, args, _, entries, original = self.fixture(directory)
            group = os.pathsep.join(str(reference / relative) for relative in CONTROL_OUTPUTS)
            original.write_text(original.read_text().replace('\nclientArgs', os.pathsep * 2 + group + '\nclientArgs'), 'utf-8')
            before = original.read_bytes()
            plan = prepare(args, workspace)
            clone = (plan.private / 'launch.cfg').read_text('utf-8')
            self.assertNotIn('compatControl', clone)
            self.assertIn('fabric.classPathGroups=' + str(args.jar) + os.pathsep * 2 + os.pathsep.join(entries[4:6]), clone)
            self.assertEqual(before, original.read_bytes())

    def test_control_group_cannot_be_mixed_partial_active_duplicated_or_outside_reference(self):
        for case in ('one-member', 'mixed-qa', 'mixed-unknown', 'one-present', 'both-present', 'duplicate', 'outside-reference'):
            with self.subTest(case=case), tempfile.TemporaryDirectory() as directory:
                workspace, reference, args, spec, entries, original = self.fixture(directory)
                control = [reference / relative for relative in CONTROL_OUTPUTS]
                if case in ('one-present', 'both-present'):
                    for path in control[:1 if case == 'one-present' else 2]:
                        path.mkdir(parents=True)
                        entries.append(str(path))
                    spec['classpath'] = os.pathsep.join(entries); self.save(args, spec)
                group = os.pathsep.join(map(str, control))
                if case == 'one-member': group = str(control[0])
                if case == 'mixed-qa': group += os.pathsep + entries[4]
                if case == 'mixed-unknown': group += os.pathsep + str(reference / 'build/unknown')
                if case == 'duplicate': group += os.pathsep * 2 + group
                if case == 'outside-reference': group = os.pathsep.join(str(workspace / relative) for relative in CONTROL_OUTPUTS)
                original.write_text(original.read_text().replace('\nclientArgs', os.pathsep * 2 + group + '\nclientArgs'), 'utf-8')
                with self.assertRaisesRegex(ControlledLaunchError, 'control DLI group|outside the explicit classpath'):
                    prepare(args, workspace)

    def test_control_pruning_does_not_accept_other_missing_groups_or_linked_outputs(self):
        for case in ('other-group', 'linked-output'):
            with self.subTest(case=case), tempfile.TemporaryDirectory() as directory:
                workspace, reference, args, _, _, original = self.fixture(directory)
                group = os.pathsep.join(str(reference / relative) for relative in CONTROL_OUTPUTS)
                if case == 'other-group': group = str(reference / 'build/resources/other-test')
                original.write_text(original.read_text().replace('\nclientArgs', os.pathsep * 2 + group + '\nclientArgs'), 'utf-8')
                original_is_symlink = Path.is_symlink
                with patch.object(Path, 'is_symlink', lambda path: (case == 'linked-output' and path.name == 'compatControl') or original_is_symlink(path)):
                    with self.assertRaisesRegex(ControlledLaunchError, 'outside the explicit classpath|cannot traverse links'):
                        prepare(args, workspace)

    def test_classpath_argfile_injection_and_external_jvm_agents_are_rejected(self):
        for malicious in ('-javaagent:untrusted.jar', '-DaccessToken=secret-value', '-Duser.home=elsewhere'):
            with self.subTest(option=malicious.split('=')[0]), tempfile.TemporaryDirectory() as directory:
                workspace, _, args, spec, _, _ = self.fixture(directory)
                spec['jvmArgs'].append(malicious); self.save(args, spec)
                with self.assertRaises(ControlledLaunchError): prepare(args, workspace)
        with tempfile.TemporaryDirectory() as directory:
            workspace, reference, args, _, _, _ = self.fixture(directory)
            (reference / 'build/reference.args').write_text('-javaagent:injected.jar', 'utf-8')
            with self.assertRaisesRegex(ControlledLaunchError, 'classpath argument file'):
                prepare(args, workspace)

    def test_dli_and_direct_fabric_properties_cannot_shadow_owned_paths_or_load_extra_mods(self):
        for name in ('fabric.addMods', 'fabric.modsFolder', 'fabric.gameJarPath', 'fabric.gameDir'):
            with self.subTest(property=name), tempfile.TemporaryDirectory() as directory:
                workspace, _, args, spec, _, _ = self.fixture(directory)
                spec['jvmArgs'].append('-D' + name + '=unapproved'); self.save(args, spec)
                with self.assertRaisesRegex(ControlledLaunchError, 'Alternate Fabric'):
                    prepare(args, workspace)
        for name in ('overhead.qa.output', 'overhead.qa.videoEncoder', 'fabric.gameDir', 'fabric.addMods'):
            with self.subTest(dliProperty=name), tempfile.TemporaryDirectory() as directory:
                workspace, _, args, _, _, config = self.fixture(directory)
                config.write_text(config.read_text().replace('commonProperties\n', 'commonProperties\n\t' + name + '=unapproved\n'), 'utf-8')
                with self.assertRaisesRegex(ControlledLaunchError, 'supported controlled client contract'):
                    prepare(args, workspace)

    def test_dli_minecraft_jar_and_logging_overrides_cannot_escape_reference_inputs(self):
        for name in ('fabric.gameJarPath', 'fabric.gameJarPath.client', 'log4j.configurationFile'):
            with self.subTest(property=name), tempfile.TemporaryDirectory() as directory:
                workspace, _, args, _, _, config = self.fixture(directory)
                external = Path(directory) / ('unapproved.xml' if name.startswith('log4j') else 'unapproved.jar')
                external.write_text('fixture; must not become a runtime input', 'utf-8')
                config.write_text(config.read_text().replace('commonProperties\n', 'commonProperties\n\t' + name + '=' + str(external) + '\n'), 'utf-8')
                with self.assertRaisesRegex(ControlledLaunchError, 'preserved explicit classpath|disposable project boundary'):
                    prepare(args, workspace)

    def test_benign_input_name_cannot_follow_a_link_to_authentication_content(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / 'safe-launch.json'; path.write_text('fixture', 'utf-8')
            original = Path.is_symlink
            with patch.object(Path, 'is_symlink', lambda p: p.name == path.name or original(p)), patch.object(Path, 'read_text') as read:
                with self.assertRaisesRegex(ControlledLaunchError, 'cannot traverse links'):
                    read_input(path)
                read.assert_not_called()

    def test_frozen_spec_classpath_remains_authoritative_over_original_build_time_argfile_paths(self):
        with tempfile.TemporaryDirectory() as directory:
            workspace, reference, args, _, entries, _ = self.fixture(directory)
            original = reference / 'build/reference.args'
            original.write_text('-classpath\n' + json.dumps(str(reference / 'old-build-time-path.jar')) + '\n', 'utf-8')
            before = original.read_bytes(); plan = prepare(args, workspace)
            import shlex
            actual = shlex.split((plan.private / 'classpath.args').read_text('utf-8'))[1].split(os.pathsep)
            self.assertEqual([str(args.jar), *entries[4:]], actual)
            self.assertEqual(before, original.read_bytes())

    def test_profile_traversal_bad_jar_hash_and_authentication_file_input_are_rejected(self):
        for kind in ('profile', 'hash', 'authfile'):
            with self.subTest(kind=kind), tempfile.TemporaryDirectory() as directory:
                workspace, _, args, _, _, _ = self.fixture(directory)
                if kind == 'profile': args.profile = '../outside'
                elif kind == 'hash': args.expected_jar_sha256 = '0' * 64
                else: args.launch_spec = Path(directory) / 'accounts.json'
                with self.assertRaises(ControlledLaunchError): prepare(args, workspace)

    def test_linked_disposable_parent_is_rejected_without_writes(self):
        with tempfile.TemporaryDirectory() as directory:
            workspace, _, _, _, _, _ = self.fixture(directory)
            path = workspace / 'build/controlled-ocean/run'
            original = Path.is_symlink
            with patch.object(Path, 'is_symlink', lambda p: p.name == 'controlled-ocean' or original(p)):
                with self.assertRaisesRegex(ControlledLaunchError, 'links'):
                    scoped(path, workspace / 'build')
            self.assertFalse(path.exists())

    def test_successful_process_requires_the_expected_mode_report_and_never_claims_benchmark_acceptance(self):
        with tempfile.TemporaryDirectory() as directory:
            workspace, _, args, _, _, _ = self.fixture(directory); plan = prepare(args, workspace)
            (plan.output / 'early-ocean-report.json').write_text(json.dumps({'status': SAFE_REPORTS['timing']}), 'utf-8')
            process = FakeProcess()
            with patch.dict(os.environ, {}, clear=True), patch('subprocess.Popen', return_value=process), patch('run_controlled_ocean_qa.ProcessOwner', FakeOwner):
                result = execute(plan, 30)
            self.assertEqual('qa_report_valid_for_mode', result['status'])
            self.assertFalse(result['performanceAcceptance'])
            self.assertFalse(result['forcedTermination'])
            self.assertEqual(0, process.terminations)

    def test_timeout_cleans_only_the_owned_process_and_cannot_pass_even_with_a_success_report(self):
        with tempfile.TemporaryDirectory() as directory:
            workspace, _, args, _, _, _ = self.fixture(directory); plan = prepare(args, workspace)
            (plan.output / 'early-ocean-report.json').write_text(json.dumps({'status': SAFE_REPORTS['timing']}), 'utf-8')
            process = FakeProcess(timeout=True)
            with patch.dict(os.environ, {}, clear=True), patch('subprocess.Popen', return_value=process) as launch, patch('run_controlled_ocean_qa.ProcessOwner', FakeOwner):
                result = execute(plan, 30)
            self.assertEqual('timed_out', result['status']); self.assertTrue(result['forcedTermination'])
            self.assertEqual(1, process.terminations); self.assertEqual(1, launch.call_count)
            self.assertFalse(result['performanceAcceptance'])

    def test_environment_injection_and_already_exited_process_do_not_trigger_unrelated_process_actions(self):
        with tempfile.TemporaryDirectory() as directory:
            workspace, _, args, _, _, _ = self.fixture(directory); plan = prepare(args, workspace)
            with patch.dict(os.environ, {'JAVA_TOOL_OPTIONS': '-javaagent:private'}, clear=True), patch('subprocess.Popen') as process:
                with self.assertRaisesRegex(ControlledLaunchError, 'clean shell'): execute(plan, 30)
                process.assert_not_called()
            exited = FakeProcess(); exited.returncode = 0
            owner = FakeOwner(); owner.process = exited
            self.assertFalse(owner.stop()); self.assertEqual(0, exited.terminations)

    def test_jar_replacement_after_preparation_is_rejected_before_any_process_starts(self):
        with tempfile.TemporaryDirectory() as directory:
            workspace, _, args, _, _, _ = self.fixture(directory); plan = prepare(args, workspace)
            args.jar.write_bytes(b'changed after preparation')
            with patch('subprocess.Popen') as process:
                with self.assertRaisesRegex(ControlledLaunchError, 'changed after launch preparation'):
                    execute(plan, 30)
                process.assert_not_called()

    def test_lingering_owned_encoder_is_cleaned_and_prevents_a_clean_success_claim(self):
        with tempfile.TemporaryDirectory() as directory:
            workspace, _, args, _, _, _ = self.fixture(directory); plan = prepare(args, workspace)
            (plan.output / 'early-ocean-report.json').write_text(json.dumps({'status': SAFE_REPORTS['timing']}), 'utf-8')
            class LingeringOwner(FakeOwner):
                def close(self): return True
            with patch.dict(os.environ, {}, clear=True), patch('subprocess.Popen', return_value=FakeProcess()), patch('run_controlled_ocean_qa.ProcessOwner', LingeringOwner):
                result = execute(plan, 30)
            self.assertEqual('owned_descendants_reaped', result['status'])
            self.assertTrue(result['forcedTermination'])

    def test_windows_job_owns_java_and_descendants_and_closes_after_parent_exit(self):
        process = FakeProcess(); job = FakeJob(); calls = []
        def start(command, **kwargs): calls.append(kwargs); return process
        owner = ProcessOwner(windows=True, job_factory=lambda: job, popen=start)
        self.assertIs(process, owner.start(['fake-java']))
        self.assertIs(process, job.process)
        self.assertTrue(calls[0]['creationflags'] & 0x08000000)
        self.assertTrue(calls[0]['creationflags'] & 0x4, 'Java must be suspended until the ownership job is attached')
        self.assertEqual(['assign', 'resume'], job.events)
        self.assertTrue(owner.stop()); self.assertEqual(1, job.terminations)
        job.alive = True; process.returncode = 0  # Encoder remains after Java exited.
        self.assertTrue(owner.close()); self.assertFalse(job.alive); self.assertEqual(1, job.closes)

    def test_exited_windows_parent_accounting_lag_settles_without_forced_cleanup(self):
        state = {'time': 0., 'sleeps': []}
        def sleep(seconds): state['sleeps'].append(seconds); state['time'] += seconds
        class LagJob(FakeJob):
            def active(self):
                self.alive = state['time'] < .015
                return self.alive
        process, job = FakeProcess(), LagJob()
        owner = ProcessOwner(windows=True, job_factory=lambda: job, popen=lambda *a, **k: process,
                             clock=lambda: state['time'], sleeper=sleep)
        owner.start(['fake-java']); process.returncode = 0
        self.assertFalse(owner.close())
        self.assertGreaterEqual(state['time'], .015)
        self.assertLessEqual(state['time'], .025)
        self.assertEqual(0, job.terminations)
        self.assertEqual(1, job.closes)
        self.assertFalse(owner.close())
        self.assertEqual(1, job.closes)

    def test_exited_windows_parent_with_persistent_child_still_closes_owned_job(self):
        state = {'time': 0., 'polls': 0}
        def sleep(seconds): state['time'] += seconds
        class ActiveJob(FakeJob):
            def active(self): state['polls'] += 1; return self.alive
        process, job = FakeProcess(), ActiveJob()
        owner = ProcessOwner(windows=True, job_factory=lambda: job, popen=lambda *a, **k: process,
                             clock=lambda: state['time'], sleeper=sleep)
        owner.start(['fake-java']); process.returncode = 0
        self.assertTrue(owner.close())
        self.assertAlmostEqual(state['time'], .25)
        self.assertLessEqual(state['polls'], 27)
        self.assertFalse(job.alive)

    def test_live_windows_parent_is_closed_without_a_settle_delay(self):
        process, job = FakeProcess(), FakeJob()
        owner = ProcessOwner(windows=True, job_factory=lambda: job, popen=lambda *a, **k: process,
                             sleeper=lambda _: self.fail('A live parent must not get the accounting settle delay'))
        owner.start(['fake-java'])
        self.assertTrue(owner.close())

    @unittest.skipUnless(os.name == 'nt', 'Actual Windows owned-process job smoke')
    def test_actual_windows_owned_python_exit_is_not_a_lingering_descendant(self):
        owner = ProcessOwner()
        try:
            process = owner.start([sys.executable, '-I', '-S', '-B', '-c', 'pass'],
                                  stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            self.assertEqual(0, process.wait(timeout=10))
            self.assertFalse(owner.close())
        finally:
            owner.close()

    def test_posix_cleanup_targets_only_the_new_owned_process_group(self):
        process = FakeProcess(); process.pid = 12345
        state = {'alive': True}; signals = []; calls = []
        def send(group, value):
            signals.append((group, value))
            if not state['alive']: raise ProcessLookupError()
            if value: state['alive'] = False
        def start(command, **kwargs): calls.append(kwargs); return process
        owner = ProcessOwner(windows=False, popen=start, signal_group=send)
        owner.start(['fake-java']); process.returncode = 0
        self.assertTrue(calls[0]['start_new_session'])
        self.assertTrue(owner.close())
        self.assertTrue(all(group == process.pid for group, _ in signals))


class FakeProcess:
    def __init__(self, timeout=False):
        self.returncode = None; self.timeout = timeout; self.terminations = 0
    def wait(self, timeout):
        if self.timeout and self.terminations == 0:
            raise subprocess.TimeoutExpired('owned fake Java', timeout)
        self.returncode = -15 if self.terminations else 0
        return self.returncode
    def poll(self): return self.returncode
    def terminate(self): self.terminations += 1
    def kill(self): self.terminations += 1


class FakeOwner:
    def start(self, command, **kwargs):
        self.process = subprocess.Popen(command, **kwargs)
        return self.process
    def stop(self):
        if self.process.poll() is not None: return False
        self.process.terminate(); self.process.wait(timeout=10); return True
    def close(self): return False


class FakeJob:
    def __init__(self): self.alive = True; self.terminations = 0; self.closes = 0; self.process = None; self.events = []
    def assign(self, process): self.process = process; self.events.append('assign')
    def resume(self, process): self.events.append('resume')
    def active(self): return self.alive
    def terminate(self): self.terminations += 1; self.alive = False
    def close(self):
        alive = self.alive; self.alive = False; self.closes += 1; return alive


if __name__ == '__main__':
    unittest.main()
