"""Pure launch-contract/process-ownership guards; never start Java or native rendering."""
import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest
from unittest.mock import patch
from types import SimpleNamespace

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import run_satellite_ground_v2_qa as launch
from run_shader_compatibility_qa import LaunchPlan


class GroundV2SatelliteLaunchTests(unittest.TestCase):
    def setUp(self):
        self.temporary = tempfile.TemporaryDirectory()
        self.root = Path(self.temporary.name).resolve()
        self.addCleanup(self.temporary.cleanup)

    def original_entries(self):
        return [str(self.root / p) for p in launch.QA_OUTPUTS] + [
            str(self.root / ('dep-%03d.jar' % n)) for n in range(137)] + [
            str(self.root / p) for p in launch.PRODUCTION_OUTPUTS]

    def test_original_ordinary_closure_removes_old_runtime_without_reordering(self):
        original = self.original_entries()
        result, removed = launch.dependency_closure(original, self.root)
        self.assertEqual(result, original[2:139])
        self.assertEqual(removed, original[:2] + original[139:])
        self.assertEqual(len(result), 137)

    def test_photon_prefix_cannot_be_mistaken_for_ordinary_reference(self):
        with self.assertRaises(ValueError):
            launch.dependency_closure(self.original_entries()[2:141], self.root)

    def test_duplicate_unknown_directory_and_missing_old_qa_rejected(self):
        original = self.original_entries()
        mutations = []
        duplicate = original.copy(); duplicate[2] = duplicate[3]; mutations.append(duplicate)
        unknown = original.copy(); unknown[2] = str(self.root / 'other/classes'); mutations.append(unknown)
        missing = original.copy(); missing[0] = str(self.root / 'old-qa.jar'); mutations.append(missing)
        for mutation in mutations:
            with self.subTest(mutation=mutation[:3]), self.assertRaises(ValueError):
                launch.dependency_closure(mutation, self.root)

    def dli_fixture(self):
        deps = [str(self.root / 'common.jar'), str(self.root / 'client.jar')]
        for value in deps: Path(value).write_bytes(b'fixture')
        log = self.root / 'log4j.xml'; log.write_text('<Configuration/>')
        assets = self.root / 'assets'; assets.mkdir()
        groups = os.pathsep.join(str(self.root / p) for p in launch.PRODUCTION_OUTPUTS)
        groups += os.pathsep * 2 + os.pathsep.join(str(self.root / p) for p in launch.QA_OUTPUTS)
        text = ('commonProperties\n\tfabric.development=true\n\tlog4j.configurationFile=' + str(log) +
            '\n\tlog4j2.formatMsgNoLookups=true\n\tfabric.defaultModDistributionNamespace=official'
            '\n\tfabric.defaultMixinRemapType=static\n\tfabric.gameJarPath=' + deps[0] +
            '\n\tfabric.classPathGroups=' + groups + '\nclientArgs\n\t--assetIndex\n\t26.3-34'
            '\n\t--assetsDir\n\t' + str(assets) + '\nclientProperties\n\tfabric.gameJarPath.client=' + deps[1] + '\n')
        pinned = {p: 'a' * 64 for p in deps + [str(log)]}
        return text, deps, pinned

    def test_dli_retains_raw_engine_and_asset_inputs_and_only_replaces_groups(self):
        text, deps, pinned = self.dli_fixture()
        result = launch.rewrite_station_dli(text, self.root, deps, self.root / 'p24.jar', self.root / 'sat.jar', pinned)
        self.assertIn('fabric.gameJarPath=' + deps[0], result)
        self.assertIn('fabric.gameJarPath.client=' + deps[1], result)
        self.assertIn('fabric.classPathGroups=' + str(self.root / 'p24.jar') + os.pathsep * 2 + str(self.root / 'sat.jar'), result)
        self.assertIn('--assetIndex\n\t26.3-34', result)
        self.assertNotIn('build/classes/java', result)

    def test_dli_rejects_auth_injection_and_unpinned_engine_override(self):
        text, deps, pinned = self.dli_fixture()
        for changed in (text.replace('fabric.development=true', 'accessToken=secret'),
                        text.replace(deps[0], str(self.root / 'foreign.jar')),
                        text.replace('--assetIndex', '--accessToken')):
            with self.subTest(changed=changed), self.assertRaises(ValueError):
                launch.rewrite_station_dli(changed, self.root, deps, self.root / 'p24.jar', self.root / 'sat.jar', pinned)

    def plan(self):
        private = self.root / 'launch'; private.mkdir()
        game = self.root / 'game'; game.mkdir()
        evidence = self.root / 'evidence'; evidence.mkdir()
        return LaunchPlan(['owned-java', '-Doverhead.qa.satelliteGround=true', '-Doverhead.qa.satelliteStation=land'],
            game, evidence, private, {}, {'profile': 'unit', 'policy': launch.POLICY, 'stationMode': 'land', 'controllerSourceFiles': {}})

    def test_valid_evidence_never_turns_failed_process_into_clean_exit(self):
        plan = self.plan()
        class Process:
            def wait(self, timeout): return 7
        class Owner:
            def start(self, *args, **kwargs): return Process()
            def close(self): return False
        with patch.object(launch, 'ProcessOwner', Owner), patch.object(launch, 'verify_inputs'), patch.object(launch, 'verify_controller_closure', return_value={}), \
             patch.object(launch, 'read_json', return_value={}), \
             patch.object(launch, 'validate_satellite_report', return_value={'naturalPointsObserved': True}):
            result = launch.execute(plan, 300)
        self.assertTrue(result['renderEvidenceValid'])
        self.assertFalse(result['processLifecycleClean'])
        self.assertEqual(result['status'], 'process_lifecycle_failed')
        self.assertFalse(result['visualAcceptance'])

    def test_timeout_reaps_only_owned_process_and_cannot_pass(self):
        plan = self.plan(); calls = []
        class Process:
            def wait(self, timeout): raise subprocess.TimeoutExpired('owned', timeout)
        class Owner:
            def start(self, *args, **kwargs): calls.append('start'); return Process()
            def stop(self): calls.append('stop'); return True
            def close(self): calls.append('close'); return False
        with patch.object(launch, 'ProcessOwner', Owner), patch.object(launch, 'verify_inputs'), patch.object(launch, 'verify_controller_closure', return_value={}), \
             patch.object(launch, 'read_json', return_value={}), \
             patch.object(launch, 'validate_satellite_report', return_value={}):
            result = launch.execute(plan, 300)
        self.assertEqual(calls, ['start', 'stop', 'close'])
        self.assertTrue(result['forcedTermination'])
        self.assertFalse(result['processLifecycleClean'])
        self.assertEqual(result['status'], 'timed_out')

    def test_existing_execution_is_never_overwritten_or_restarted(self):
        plan = self.plan(); (plan.private / 'console.log').write_text('preserve')
        with patch.object(launch, 'verify_inputs'), patch.object(launch, 'verify_controller_closure', return_value={}), patch.object(launch, 'ProcessOwner') as owner:
            with self.assertRaises(ValueError): launch.execute(plan, 300)
        owner.assert_not_called()
        self.assertEqual((plan.private / 'console.log').read_text(), 'preserve')

    def test_archive_family_admission_does_not_use_prefix_only_matching(self):
        self.assertTrue(launch.family_member('dev/overhead/qa/SatelliteEvidence$Frame.class'))
        for name in ('dev/overhead/qa/SatelliteEvidenceRegression.class',
                     'dev/overhead/qa/OverheadVisualGameTest.class',
                     'dev/overhead/qa/ShaderMaterialDiagnosticFixture.class'):
            self.assertFalse(launch.family_member(name))

    def test_only_explicit_land_or_ocean_modes_are_admitted(self):
        for mode in ('land', 'ocean'):
            self.assertEqual(launch.station_mode(mode), mode)
        for mode in (None, '', 'high', 'LAND', True, '../ocean'):
            with self.subTest(mode=mode), self.assertRaises(ValueError):
                launch.station_mode(mode)

    def test_selected_station_cannot_diverge_from_java_command_or_audit(self):
        plan = self.plan(); launch.verify_station_launch(plan)
        for extra in ('-Doverhead.qa.satelliteStation=ocean', '-Doverhead.qa.satelliteGround=true'):
            plan.command.append(extra)
            with self.subTest(extra=extra), self.assertRaises(ValueError): launch.verify_station_launch(plan)
            plan.command.pop()
        plan.audit['stationMode'] = 'ocean'
        with self.assertRaises(ValueError): launch.verify_station_launch(plan)

    def test_old_high_harness_or_partial_ground_proof_abi_cannot_launch(self):
        parsed = {
            'dev/overhead/qa/SatelliteEvidence.class': ('', set(),
                {launch.POLICY, 'overhead.qa.satelliteGround'}),
            'dev/overhead/qa/SatelliteVisualFixture.class': ('', set(),
                {'overhead.qa.satelliteStation', 'surfaceStation', 'surfaceObservations',
                 'WORLD_SURFACE', 'fixed-loaded-column-no-alternate-search',
                 launch.CLIENT_SEAFLOOR_UNAVAILABLE['reason']})}
        launch.ground_station_abi(parsed)
        for name, (_, _, constants) in parsed.items():
            for constant in tuple(constants):
                constants.remove(constant)
                with self.subTest(missing=constant), self.assertRaises(ValueError): launch.ground_station_abi(parsed)
                constants.add(constant)

    def test_all_twelve_runtime_python_files_must_be_pinned_and_imported_from_frozen_directory(self):
        source = self.root / 'frozen-controller'; source.mkdir()
        pinned = {}; modules = {}
        for name in launch.CONTROLLER_MODULES:
            path = source / name; path.write_bytes(('fixture ' + name).encode())
            pinned[str(path)] = launch.digest(path)
            modules[Path(name).stem] = SimpleNamespace(__file__=str(path))
        actual = launch.verify_controller_closure(pinned, source_root=source, modules=modules)
        self.assertEqual(len(actual), 12)
        self.assertIn('early_scene_reset.py', actual)
        missing = dict(pinned); missing.pop(str(source / 'early_scene_reset.py'))
        with self.assertRaises(ValueError): launch.verify_controller_closure(missing, source_root=source, modules=modules)
        modules['early_scene_reset'] = SimpleNamespace(__file__=str(self.root / 'unfrozen-helper.py'))
        with self.assertRaises(ValueError): launch.verify_controller_closure(pinned, source_root=source, modules=modules)
        modules['early_scene_reset'] = SimpleNamespace(__file__=str(source / 'early_scene_reset.py'))
        (source / 'satellite_ground_v2_evidence.py').write_text('changed after freeze')
        with self.assertRaises(ValueError): launch.verify_controller_closure(pinned, source_root=source, modules=modules)


if __name__ == '__main__': unittest.main()
