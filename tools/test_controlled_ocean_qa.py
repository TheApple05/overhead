"""Controlled launcher regressions use fake files/processes and never start Java or Minecraft."""
import argparse
import copy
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


def terrain_readiness_fixture(route, view, candidate=False):
    """Independent fake receipt for a fully loaded pre-reset17x17 native window."""
    import hashlib
    import math
    from early_ocean_readiness import TERRAIN_READINESS_POLICY, READINESS_QUERY_ABI
    foot = {'x': route['x'], 'y': route['seaLevel'] + (-6.8 if view == 'underwater' else .7), 'z': route['z']}
    x, z = math.floor(foot['x'] / 16), math.floor(foot['z'] / 16)
    chunks = [{'x': cx, 'z': cz} for cx in range(x - 8, x + 9) for cz in range(z - 8, z + 9)]
    encoded = ''.join('%d,%d\n' % (p['x'], p['z']) for p in chunks).encode('utf-8')
    return {'identity': {'policy': TERRAIN_READINESS_POLICY, 'anchorFoot': foot.copy(), 'actualFootAtReady': foot.copy(),
             'anchorChunkX': x, 'anchorChunkZ': z, 'nativeRenderDistanceChunks': 12,
             'habitatRadiusBlocks': 112.0, 'validationMarginBlocks': 8.0, 'requiredChunkRadius': 8,
             'requiredChunkCount': 289, 'requiredChunks': chunks,
             'requiredChunkSetSha256': hashlib.sha256(encoded).hexdigest(), 'nativeViewMaskVerified': True,
             'stableDistinctClientTicks': 2, 'renderAndLightReady': True, 'ready': True, 'readyAtReset': True},
             'diagnostics': {'polls': 8 if candidate else 2, 'missingChunksAtFirstPoll': 4 if candidate else 0,
                             'maxMissingChunks': 5 if candidate else 0, 'elapsedMs': 12.5 if candidate else .5,
                             'waitedClientTicks': 7 if candidate else 1}, 'queryAbi': READINESS_QUERY_ABI.copy()}


def detail_probe_report():
    """Small complete fake diagnostic shared by controller and structural guard tests."""
    from early_ocean_detail_probe import BOUNDS, DETAIL_PROBE_MODE, DETAIL_PROBE_STATUS, FIELD_INVENTORY
    from compare_ocean_performance import BENCHMARK_COUNT_KEYS, SIMULATION_CAMERA_ABI, SIMULATION_CAMERA_POLICY
    from early_ocean_readiness import TERRAIN_READINESS_POLICY
    report = {'status': DETAIL_PROBE_STATUS, 'detailProbeMode': DETAIL_PROBE_MODE,
              'sourceSceneWarmupMode': DETAIL_PROBE_MODE, 'simulationCameraPolicy': SIMULATION_CAMERA_POLICY,
              'terrainReadinessPolicy': TERRAIN_READINESS_POLICY,
              'timingOnly': True, 'footageOnly': False, 'allocationOnly': False, 'repeatsPerView': 1,
              'timingPasses': [], 'coveragePasses': [], 'nativeGameplayVideos': [],
              'timingStatus': 'not_collected_passive_diagnostic', 'videoStatus': 'not_collected_passive_diagnostic',
              'route': {'x': .5, 'z': .5, 'dx': 1., 'dz': 0., 'seaLevel': 63, 'length': 512}, 'detailProbePasses': []}
    for index in range(4):
        enabled = index >= 2; view = 'underwater' if index % 2 else 'surface'; y = 57.82 if index % 2 else 65.32
        name = 'timing-' + ('0' if enabled else 'control-off') + '-' + view
        counts = {k: 0 for k in BENCHMARK_COUNT_KEYS}
        if enabled: counts.update(oceanAnimals=1, oceanQuads=12, environmentQuads=12)
        control = {'identity': {'mode': DETAIL_PROBE_MODE, 'simulationCameraPolicy': SIMULATION_CAMERA_POLICY,
                   'terrainReadinessPolicy': TERRAIN_READINESS_POLICY,
                   'sceneSeed': 0x4f76657268656164, 'environmentSeed': 0x4f76657268656164,
                   'warmupTicks': 140, 'routeTicks': 20, 'startCallbacks': 1, 'stopCallbacks': 1},
                   'camera': {'policy': SIMULATION_CAMERA_POLICY, 'simulationTicks': 160, 'positionSubstitutions': 160,
                   'returnedObservations': 160, 'completedTicks': 160, 'invariantViolations': 0, 'stopped': True},
                   'cameraAbi': {**SIMULATION_CAMERA_ABI, 'overheadClientClassSha256': 'a' * 64}}
        control['terrainReadiness'] = terrain_readiness_fixture(report['route'], view)
        for label, age in (('reset', 0), ('start', 140), ('end', 160)):
            control[label] = {'ageTicks': age, 'environmentTicks': age, 'sceneTimeSeconds': age * .05, 'counts': counts.copy()}
        samples = []
        for tick in range(4, 21, 4):
            camera = {'x': .5 + (tick - 1) * .8, 'y': y, 'z': .5}
            samples.append({'tick': tick, 'distance': tick * .8, 'simulationTick': 140 + tick,
                'camera': camera.copy(), 'postStepPlayerEye': {**camera, 'x': .5 + tick * .8}, 'rawRenderCamera': camera.copy(),
                'simulationObservation': {'camera': camera.copy(), 'biome': 'COAST', 'dayFraction': .76, 'rain': 0., 'thunder': 0.,
                    'overworld': True, 'openSky': not index % 2, 'terrainHeight': 38., 'renderDistance': 192.},
                'benchmarkSceneCounts': counts.copy()})
        rows = []
        for tick in range(1, 161):
            p = {'x': .5 + max(0, tick - 141) * .8, 'y': y, 'z': .5}
            actor = {'id': 7, 'position': p.copy(), 'detailPreferred': False, 'previousMeshSize': 12,
                     'emittedAt': tick, 'size': .8, 'jelly': False, 'yaw': 0.}
            head = {'cameraInitialized': True, 'cameraPosition': p.copy(), 'forward': {'x': 1., 'y': 0., 'z': 0.},
                    'up': {'x': 0., 'y': 1., 'z': 0.}, 'fov': 60., 'fovFloatBits': 0x42700000,
                    'cameraYaw': 0., 'cameraPitch': 1., 'playerYaw': 0., 'playerPitch': 1., 'playerEye': p.copy(),
                    'pixelWidth': 1920, 'pixelHeight': 1080, 'configuredFov': 70, 'fovEffectScale': 1.,
                    'cameraType': 'FIRST_PERSON', 'animalsBefore': [copy.deepcopy(actor)] if enabled else []}
            detail = {'known': enabled, 'verticalTangent': 1., 'horizontalTangent': 1.,
                      'verticalRadiusScale': 1., 'horizontalRadiusScale': 1., 'focalPixels': 1000.}
            if enabled: detail.update(camera=p.copy(), forward={'x': 1., 'y': 0., 'z': 0.},
                                      right={'x': 0., 'y': 0., 'z': 1.}, up={'x': 0., 'y': 1., 'z': 0.})
            state = {'detailView': detail, 'animals': [actor] if enabled else [],
                     'visibleAnimals': [{'id': 7, 'center': p.copy(), 'radius': .4, 'jelly': False,
                                         'firstQuad': 0, 'quadCount': 12}] if enabled else [],
                     'reads': 2 if enabled else 0, 'readLimit': 512 if enabled else 0,
                     'oceanTick': tick if enabled else 0, 'wind': {'x': 0., 'y': 0., 'z': 0.},
                     'waterCache': [{'x': 0, 'y': 57, 'z': 0}, {'x': 0, 'y': 57, 'z': 1, 'stateRegistryId': 1}] if enabled else []}
            rows.append({'simulationTick': tick, 'stage': 'warmup' if tick <= 140 else 'route',
                         'routeTick': max(0, tick - 140), 'head': head, 'after': state})
        trace = {'mode': DETAIL_PROBE_MODE, 'phase': name, 'rows': rows, 'warmupTicks': 140, 'routeTicks': 20,
                 'timingOrPerformanceAcceptance': False, 'additionalWorldQueries': 0, 'bounds': BOUNDS.copy(),
                 'abi': {'verifiedComplete': True, 'fieldInventory': FIELD_INVENTORY, 'swarmClassSha256': 'b' * 64,
                         'detailSelectorClassSha256': 'c' * 64, 'readsOrWritesWorldState': False, 'mutatesAnimalOrDetailState': False}}
        report['detailProbePasses'].append({'name': name, 'view': view, 'effectsEnabled': enabled, 'clientTicks': 20,
            'routeDistanceBlocks': 16., 'sampleIntervalTicks': 4, 'projectedSampling': False, 'samples': samples,
            'benchmarkControls': control, 'passiveDetailTrace': trace})
    return report


def cloud_publication_fixture():
    """Bounded synthetic summaries only; this helper never runs production code."""
    from early_cloud_publication import (CLOUD_PUBLICATION_ABI, CLOUD_PUBLICATION_JAR_SHA256,
                                         CLOUD_PUBLICATION_POLICY, CLOUD_PUBLICATION_STATUS)
    def metrics(per_call, calls):
        return {name: {'total': per_call * scale * calls, 'p50': per_call * scale,
                       'p95': per_call * scale, 'max': per_call * scale}
                for name, scale in (('wallTimeNs', 1000), ('threadCpuTimeNs', 500), ('allocatedBytes', 16))}
    stages = {}
    for name, calls, inclusive, exclusive in (('publish', 2, 90, 10), ('shapedMesh', 2, 80, 15),
            ('closeDiagonalContacts', 4, 10, 10), ('unitFaces', 4, 20, 20), ('columnDepth', 2, 5, 5)):
        stages[name] = {'calls': calls, 'inclusive': metrics(inclusive, calls), 'exclusive': metrics(exclusive, calls)}
    return {'policy': CLOUD_PUBLICATION_POLICY, 'status': CLOUD_PUBLICATION_STATUS,
            'productionJarSha256': CLOUD_PUBLICATION_JAR_SHA256, 'abi': copy.deepcopy(CLOUD_PUBLICATION_ABI),
            'routeTicks': 640, 'started': True, 'stopped': True, 'balanced': True,
            'invariantViolations': 0, 'observedExceptions': 0, 'spanCapacityPerStage': 4096,
            'counterSupport': {'threadCpuTime': True, 'allocatedBytes': True},
            'stages': stages, 'limits': 'Synthetic test of bounded client-thread outer spans; no benchmark acceptance.'}


class ControlledOceanTests(unittest.TestCase):
    def mode_report(self, mode):
        from compare_ocean_performance import BENCHMARK_SCENE_MODE, SIMULATION_CAMERA_POLICY
        from early_ocean_readiness import TERRAIN_READINESS_POLICY
        if mode == 'detail-probe': return detail_probe_report()
        report = {'status': SAFE_REPORTS[mode]}
        if mode in ('timing', 'allocation'):
            report.update(sourceSceneWarmupMode=BENCHMARK_SCENE_MODE, simulationCameraPolicy=SIMULATION_CAMERA_POLICY,
                          terrainReadinessPolicy=TERRAIN_READINESS_POLICY,
                          route={'x': .5, 'z': .5, 'dx': 1., 'dz': 0., 'seaLevel': 63, 'length': 512})
            def phase(view):
                return {'view': view, 'benchmarkControls': {'terrainReadiness': terrain_readiness_fixture(report['route'], view)},
                        'samples': [{'simulationObservation': {'renderDistance': 192.}}]}
            if mode == 'timing': report['timingPasses'] = [phase(v) for v in ('surface', 'underwater', 'surface', 'underwater')]
            else: report['allocationRoute'] = phase('underwater')
        return report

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
                                  java=java, video_encoder=None, cloud_publication_stages=False)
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
            (plan.output / 'early-ocean-report.json').write_text(json.dumps(self.mode_report('timing')), 'utf-8')
            process = FakeProcess()
            with patch.dict(os.environ, {}, clear=True), patch('subprocess.Popen', return_value=process), patch('run_controlled_ocean_qa.ProcessOwner', FakeOwner):
                result = execute(plan, 30)
            self.assertEqual('qa_report_valid_for_mode', result['status'])
            self.assertFalse(result['performanceAcceptance'])
            self.assertFalse(result['forcedTermination'])
            self.assertEqual(0, process.terminations)

    def test_logical_prefix_default_preserves_old_launch_without_new_property_or_preflight(self):
        with tempfile.TemporaryDirectory() as directory:
            workspace, _, args, _, _, _ = self.fixture(directory)
            with patch('run_controlled_ocean_qa.verify_logical_prefix_harness') as verify:
                plan = prepare(args, workspace)
            verify.assert_not_called()
            self.assertFalse(any('logicalPrefixObservation' in item for item in plan.command))
            self.assertNotIn('requestedLogicalPrefixObservation', plan.audit)
            self.assertFalse((plan.private / 'logical-prefix-reference.json').exists())

    def test_scene_reset_v4_default_keeps_v3_property_audit_and_preflight_unchanged(self):
        with tempfile.TemporaryDirectory() as directory:
            workspace, _, args, _, _, _ = self.fixture(directory)
            with patch('run_controlled_ocean_qa.verify_scene_reset_v4_harness') as verify:
                plan = prepare(args, workspace)
            verify.assert_not_called()
            self.assertFalse(any('sceneResetV4' in v for v in plan.command))
            self.assertNotIn('requestedSceneResetV4', plan.audit)
            self.assertEqual(plan.audit['requestedSourceSceneWarmupMode'], 'constructor-seeded-in-place-loaded-real-ticks-eye-camera-v3')
            self.assertFalse((plan.private / 'scene-reset-v4-reference.json').exists())

    def test_scene_reset_v4_rejects_old_harness_before_any_profile_or_process(self):
        with tempfile.TemporaryDirectory() as directory:
            workspace, _, args, _, _, _ = self.fixture(directory); args.scene_reset_v4 = True
            with patch('subprocess.Popen') as process, self.assertRaises(ValueError): prepare(args, workspace)
            process.assert_not_called()
            self.assertFalse((workspace / 'build/controlled-ocean' / args.profile).exists())

    def test_scene_reset_v4_only_supports_explicit_controlled_modes(self):
        for mode, selection in (('footage', True), ('pixels', True), ('timing', 'true')):
            with self.subTest(mode=mode), tempfile.TemporaryDirectory() as directory:
                workspace, _, args, _, _, _ = self.fixture(directory); args.mode = mode; args.scene_reset_v4 = selection
                with self.assertRaisesRegex(ControlledLaunchError, 'Scene reset v4'): prepare(args, workspace)

    def test_scene_reset_v4_selection_and_frozen_shape_revalidated_before_start(self):
        from early_scene_reset import V4, PROPERTY
        for mutation in ('property', 'mode', 'warmup', 'helper'):
            with self.subTest(mutation=mutation), tempfile.TemporaryDirectory() as directory:
                workspace, _, args, _, _, _ = self.fixture(directory); args.scene_reset_v4 = True
                receipt = {'mode': V4, 'expectedSceneResetVariant': 'legacy-eight-finals-v1'}
                with patch('run_controlled_ocean_qa.verify_scene_reset_v4_harness', return_value=receipt) as verify:
                    plan = prepare(args, workspace)
                    self.assertEqual(plan.audit['requestedSourceSceneWarmupMode'], V4)
                    if mutation == 'property': plan.command.remove('-D' + PROPERTY + '=true')
                    elif mutation == 'mode': plan.audit['requestedSceneResetMode'] = 'v5'
                    elif mutation == 'warmup': plan.audit['requestedSourceSceneWarmupMode'] = 'v3'
                    else: verify.return_value = {**receipt, 'changed': True}
                    with patch('subprocess.Popen') as process, self.assertRaisesRegex(ControlledLaunchError, 'Scene reset v4'):
                        execute(plan, 30)
                    process.assert_not_called()

    def test_scene_reset_v4_cannot_be_inherited_without_explicit_option(self):
        with tempfile.TemporaryDirectory() as directory:
            workspace, _, args, spec, _, _ = self.fixture(directory)
            spec['jvmArgs'].append('-Doverhead.qa.sceneResetV4=true'); self.save(args, spec)
            with self.assertRaisesRegex(ControlledLaunchError, 'explicit controller option'): prepare(args, workspace)

    def test_scene_reset_v4_detail_keeps_probe_mode_and_explicit_reset_mode_separate(self):
        from early_scene_reset import V4
        from early_ocean_detail_probe import DETAIL_PROBE_MODE
        with tempfile.TemporaryDirectory() as directory:
            workspace, _, args, _, _, _ = self.fixture(directory); args.scene_reset_v4 = True; args.mode = 'detail-probe'
            with patch('run_controlled_ocean_qa.verify_scene_reset_v4_harness', return_value={'mode': V4, 'expectedSceneResetVariant': 'satellite-pair-salted-rng-v1'}):
                plan = prepare(args, workspace)
            self.assertEqual(plan.audit['requestedSceneResetMode'], V4)
            self.assertEqual(plan.audit['requestedSourceSceneWarmupMode'], DETAIL_PROBE_MODE)

    def test_logical_prefix_option_rejects_old_harness_before_profile_creation_or_native_launch(self):
        with tempfile.TemporaryDirectory() as directory:
            workspace, _, args, _, _, _ = self.fixture(directory); args.logical_prefix_observation = True
            with patch('subprocess.Popen') as process:
                with self.assertRaises(ValueError): prepare(args, workspace)
            process.assert_not_called()
            self.assertFalse((workspace / 'build/controlled-ocean' / args.profile).exists())

    def test_logical_prefix_selection_requires_timing_or_allocation_and_no_other_probe(self):
        for mode, value, cloud in (('footage', True, False), ('pixels', True, False), ('detail-probe', True, False),
                                   ('timing', 'true', False), ('allocation', True, True)):
            with self.subTest(mode=mode, value=value, cloud=cloud), tempfile.TemporaryDirectory() as directory:
                workspace, _, args, _, _, _ = self.fixture(directory)
                args.mode=mode;args.logical_prefix_observation=value;args.cloud_publication_stages=cloud
                with self.assertRaisesRegex(ControlledLaunchError, 'Logical prefix'): prepare(args, workspace)

    def test_logical_prefix_property_and_frozen_helper_must_match_before_process_start(self):
        for mutation in ('missing', 'duplicate', 'audit_type', 'changed_helper'):
            with self.subTest(mutation=mutation), tempfile.TemporaryDirectory() as directory:
                workspace, _, args, _, _, _ = self.fixture(directory); args.logical_prefix_observation=True
                with patch('run_controlled_ocean_qa.verify_logical_prefix_harness', return_value={'fixture': 'new-shared-qa'}) as verify:
                    plan=prepare(args,workspace);prop='-Doverhead.qa.logicalPrefixObservation=true'
                    if mutation=='missing':plan.command.remove(prop)
                    elif mutation=='duplicate':plan.command.append(prop)
                    elif mutation=='audit_type':plan.audit['requestedLogicalPrefixObservation']='true'
                    else:verify.return_value={'fixture': 'changed-after-preparation'}
                    with patch('subprocess.Popen') as process:
                        with self.assertRaisesRegex(ControlledLaunchError, 'Logical prefix'): execute(plan,30)
                    process.assert_not_called()

    def test_logical_prefix_cannot_be_inherited_without_explicit_selection(self):
        with tempfile.TemporaryDirectory() as directory:
            workspace, _, args, spec, _, _ = self.fixture(directory)
            spec['jvmArgs'].append('-Doverhead.qa.logicalPrefixObservation=true');self.save(args,spec)
            with self.assertRaisesRegex(ControlledLaunchError, 'explicit controller option'):prepare(args,workspace)

    def test_logical_prefix_success_status_without_new_receipt_remains_invalid(self):
        with tempfile.TemporaryDirectory() as directory:
            workspace, _, args, _, _, _ = self.fixture(directory);args.logical_prefix_observation=True
            with patch('run_controlled_ocean_qa.verify_logical_prefix_harness', return_value={'fixture': 'new-shared-qa'}):
                plan=prepare(args,workspace)
                (plan.output/'early-ocean-report.json').write_text(json.dumps(self.mode_report('timing')),'utf-8')
                with patch.dict(os.environ,{},clear=True),patch('subprocess.Popen',return_value=FakeProcess()),patch('run_controlled_ocean_qa.ProcessOwner',FakeOwner):
                    result=execute(plan,30)
            self.assertEqual(result['status'],'qa_report_missing_or_invalid')

    def test_only_timing_and_probe_reports_receive_the_larger_bounded_ledger_limit(self):
        for mode in ('timing', 'allocation', 'detail-probe'):
            with self.subTest(mode=mode), tempfile.TemporaryDirectory() as directory:
                workspace, _, args, _, _, _ = self.fixture(directory); args.mode = mode
                plan = prepare(args, workspace)
                report = plan.output / 'early-ocean-report.json'
                encoded = json.dumps({**self.mode_report(mode), 'ledger': 'x' * 512})
                report.write_text(encoded, 'utf-8')
                with patch.dict(os.environ, {}, clear=True), patch('subprocess.Popen', return_value=FakeProcess()), \
                        patch('run_controlled_ocean_qa.ProcessOwner', FakeOwner), \
                        patch('run_controlled_ocean_qa.MAX_INPUT_BYTES', 128), \
                        patch('run_controlled_ocean_qa.MAX_TIMING_REPORT_BYTES', len(encoded.encode('utf-8')) + 1):
                    result = execute(plan, 30)
                self.assertEqual('qa_report_valid_for_mode' if mode != 'allocation' else 'qa_report_missing_or_invalid', result['status'])
                # The timing/probe exception cannot bypass a file-size bound.
                with self.assertRaisesRegex(ControlledLaunchError, 'bounded launch input'):
                    read_input(report, max_bytes=128)

    def test_launch_inputs_keep_the_original_small_size_bound(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / 'launch-spec.json'
            path.write_bytes(b' ' * 2_000_001)
            with patch.object(Path, 'read_text') as read:
                with self.assertRaisesRegex(ControlledLaunchError, 'bounded launch input'):
                    read_input(path)
                read.assert_not_called()

    def test_detail_probe_routes_to_its_separate_unmeasured_branch_and_audit(self):
        from early_ocean_detail_probe import DETAIL_PROBE_MODE
        with tempfile.TemporaryDirectory() as directory:
            workspace, _, args, _, _, _ = self.fixture(directory); args.mode = 'detail-probe'
            plan = prepare(args, workspace)
            for key in ('earlyOceanTimingOnly', 'earlyOceanDetailProbe', 'uncapped'):
                self.assertIn('-Doverhead.qa.' + key + '=true', plan.command)
            for key in ('earlyOceanFootageOnly', 'earlyOceanAllocationOnly', 'earlyOceanPixelControls'):
                self.assertIn('-Doverhead.qa.' + key + '=false', plan.command)
            self.assertEqual(DETAIL_PROBE_MODE, plan.audit['requestedDetailProbeMode'])
            self.assertEqual(DETAIL_PROBE_MODE, plan.audit['requestedSourceSceneWarmupMode'])
            (plan.output / 'early-ocean-report.json').write_text(json.dumps(detail_probe_report()), 'utf-8')
            with patch.dict(os.environ, {}, clear=True), patch('subprocess.Popen', return_value=FakeProcess()), \
                    patch('run_controlled_ocean_qa.ProcessOwner', FakeOwner):
                result = execute(plan, 30)
            self.assertEqual('qa_report_valid_for_mode', result['status'])
            self.assertFalse(result['performanceAcceptance'])

    def test_detail_probe_success_label_alone_cannot_pass_or_masquerade_as_timing(self):
        from early_ocean_detail_probe import DETAIL_PROBE_MODE
        for mode in ('detail-probe', 'timing', 'allocation'):
            with self.subTest(mode=mode), tempfile.TemporaryDirectory() as directory:
                workspace, _, args, _, _, _ = self.fixture(directory); args.mode = mode
                plan = prepare(args, workspace)
                report = {'status': SAFE_REPORTS[mode]} if mode == 'detail-probe' else self.mode_report(mode)
                if mode != 'detail-probe': report.update(detailProbeMode=DETAIL_PROBE_MODE, detailProbePasses=[])
                (plan.output / 'early-ocean-report.json').write_text(json.dumps(report), 'utf-8')
                with patch.dict(os.environ, {}, clear=True), patch('subprocess.Popen', return_value=FakeProcess()), \
                        patch('run_controlled_ocean_qa.ProcessOwner', FakeOwner):
                    result = execute(plan, 30)
                self.assertEqual('qa_report_missing_or_invalid', result['status'])
                self.assertFalse(result['performanceAcceptance'])

    def test_existing_modes_explicitly_disable_the_passive_probe(self):
        for mode in ('timing', 'allocation', 'footage', 'pixels'):
            with self.subTest(mode=mode), tempfile.TemporaryDirectory() as directory:
                workspace, _, args, spec, _, _ = self.fixture(directory); args.mode = mode
                spec['jvmArgs'].append('-Doverhead.qa.earlyOceanDetailProbe=true'); self.save(args, spec)
                if mode in ('footage', 'pixels'):
                    args.video_encoder = Path(directory) / 'fake-encoder'; args.video_encoder.write_bytes(b'not executable')
                plan = prepare(args, workspace)
                self.assertEqual(1, plan.command.count('-Doverhead.qa.earlyOceanDetailProbe=false'))
                self.assertNotIn('-Doverhead.qa.earlyOceanDetailProbe=true', plan.command)

    def test_cloud_publication_stages_are_default_off_and_replace_stale_reference_properties(self):
        for mode in SAFE_REPORTS:
            with self.subTest(mode=mode), tempfile.TemporaryDirectory() as directory:
                workspace, _, args, spec, _, _ = self.fixture(directory); args.mode = mode
                spec['jvmArgs'].append('-Doverhead.qa.cloudPublicationStages=true'); self.save(args, spec)
                if mode in ('footage', 'pixels'):
                    args.video_encoder = Path(directory) / 'fake-encoder'; args.video_encoder.write_bytes(b'not executable')
                plan = prepare(args, workspace)
                self.assertEqual(1, plan.command.count('-Doverhead.qa.cloudPublicationStages=false'))
                self.assertNotIn('-Doverhead.qa.cloudPublicationStages=true', plan.command)
                self.assertIs(False, plan.audit['requestedCloudPublicationStages'])

    def test_cloud_publication_selection_requires_allocation_and_the_exact_verified_p15(self):
        from early_cloud_publication import CLOUD_PUBLICATION_JAR_SHA256
        for mode in SAFE_REPORTS:
            with self.subTest(mode=mode), tempfile.TemporaryDirectory() as directory:
                workspace, _, args, _, _, _ = self.fixture(directory)
                args.mode = mode; args.cloud_publication_stages = True
                if mode != 'allocation': args.expected_jar_sha256 = CLOUD_PUBLICATION_JAR_SHA256
                with self.assertRaisesRegex(ControlledLaunchError, 'exact verified P15'):
                    prepare(args, workspace)
                self.assertFalse((workspace / 'build/controlled-ocean').exists())
        with tempfile.TemporaryDirectory() as directory:
            workspace, _, args, spec, _, _ = self.fixture(directory)
            args.mode = 'allocation'; args.cloud_publication_stages = True
            args.expected_jar_sha256 = CLOUD_PUBLICATION_JAR_SHA256
            spec['jvmArgs'].append('-Doverhead.qa.cloudPublicationStages=false'); self.save(args, spec)
            with patch('run_controlled_ocean_qa.digest', return_value=CLOUD_PUBLICATION_JAR_SHA256):
                plan = prepare(args, workspace)
            self.assertEqual(1, plan.command.count('-Doverhead.qa.cloudPublicationStages=true'))
            self.assertNotIn('-Doverhead.qa.cloudPublicationStages=false', plan.command)
            self.assertIs(True, plan.audit['requestedCloudPublicationStages'])

    def test_cloud_publication_property_cannot_disagree_with_the_prepared_audit(self):
        for mutation in ('enable', 'duplicate', 'missing', 'audit_type'):
            with self.subTest(mutation=mutation), tempfile.TemporaryDirectory() as directory:
                workspace, _, args, _, _, _ = self.fixture(directory); plan = prepare(args, workspace)
                prop = '-Doverhead.qa.cloudPublicationStages=false'
                if mutation == 'enable': plan.command[plan.command.index(prop)] = prop[:-5] + 'true'
                elif mutation == 'duplicate': plan.command.append(prop)
                elif mutation == 'missing': plan.command.remove(prop)
                else: plan.audit['requestedCloudPublicationStages'] = 'false'
                with patch('subprocess.Popen') as process:
                    with self.assertRaisesRegex(ControlledLaunchError, 'selection/property'):
                        execute(plan, 30)
                    process.assert_not_called()

    def test_requested_cloud_publication_record_is_required_and_validated_for_the_exact_allocation_run(self):
        from early_cloud_publication import CLOUD_PUBLICATION_JAR_SHA256
        for variant in ('valid', 'missing', 'inactive', 'structure'):
            with self.subTest(variant=variant), tempfile.TemporaryDirectory() as directory:
                workspace, _, args, _, _, _ = self.fixture(directory)
                args.mode = 'allocation'; args.cloud_publication_stages = True
                args.expected_jar_sha256 = CLOUD_PUBLICATION_JAR_SHA256
                with patch('run_controlled_ocean_qa.digest', return_value=CLOUD_PUBLICATION_JAR_SHA256):
                    plan = prepare(args, workspace)
                report = self.mode_report('allocation')
                if variant != 'missing': report['cloudPublicationStages'] = cloud_publication_fixture()
                if variant == 'inactive': report['cloudPublicationStages']['started'] = False
                elif variant == 'structure': report['cloudPublicationStages']['stages'].pop('unitFaces')
                (plan.output / 'early-ocean-report.json').write_text(json.dumps(report), 'utf-8')
                with patch.dict(os.environ, {}, clear=True), patch('subprocess.Popen', return_value=FakeProcess()), \
                        patch('run_controlled_ocean_qa.ProcessOwner', FakeOwner), \
                        patch('run_controlled_ocean_qa.digest', return_value=CLOUD_PUBLICATION_JAR_SHA256):
                    result = execute(plan, 30)
                self.assertEqual('qa_report_valid_for_mode' if variant == 'valid' else 'qa_report_missing_or_invalid', result['status'])
                self.assertFalse(result['performanceAcceptance'])

    def test_unrequested_cloud_publication_record_cannot_masquerade_as_an_ordinary_mode(self):
        for mode in ('allocation', 'timing', 'footage', 'pixels', 'detail-probe'):
            with self.subTest(mode=mode), tempfile.TemporaryDirectory() as directory:
                workspace, _, args, _, _, _ = self.fixture(directory); args.mode = mode
                if mode in ('footage', 'pixels'):
                    args.video_encoder = Path(directory) / 'fake-encoder'; args.video_encoder.write_bytes(b'not executable')
                plan = prepare(args, workspace)
                report = self.mode_report(mode); report['cloudPublicationStages'] = cloud_publication_fixture()
                (plan.output / 'early-ocean-report.json').write_text(json.dumps(report), 'utf-8')
                with patch.dict(os.environ, {}, clear=True), patch('subprocess.Popen', return_value=FakeProcess()), \
                        patch('run_controlled_ocean_qa.ProcessOwner', FakeOwner):
                    result = execute(plan, 30)
                self.assertEqual('qa_report_missing_or_invalid', result['status'])

    def test_benchmark_modes_reject_confounded_or_missing_camera_policy_even_with_success_status(self):
        for mode in ('timing', 'allocation'):
            for change in ('legacy_mode', 'unready_v2', 'missing_mode', 'missing_camera', 'wrong_camera',
                           'missing_terrain', 'unknown_terrain', 'missing_receipt', 'not_ready', 'load_query'):
                with self.subTest(mode=mode, change=change), tempfile.TemporaryDirectory() as directory:
                    workspace, _, args, _, _, _ = self.fixture(directory); args.mode = mode
                    plan = prepare(args, workspace); report = self.mode_report(mode)
                    if change == 'legacy_mode': report['sourceSceneWarmupMode'] = 'constructor-seeded-in-place-real-ticks-v1'
                    elif change == 'unready_v2': report['sourceSceneWarmupMode'] = 'constructor-seeded-in-place-real-ticks-eye-camera-v2'
                    elif change == 'missing_mode': report.pop('sourceSceneWarmupMode')
                    elif change == 'missing_camera': report.pop('simulationCameraPolicy')
                    elif change == 'wrong_camera': report['simulationCameraPolicy'] = 'interpolated-render-camera'
                    elif change == 'missing_terrain': report.pop('terrainReadinessPolicy')
                    elif change == 'unknown_terrain': report['terrainReadinessPolicy'] = 'assume terrain loaded'
                    else:
                        phase = report['timingPasses'][0] if mode == 'timing' else report['allocationRoute']
                        if change == 'missing_receipt': phase['benchmarkControls'].pop('terrainReadiness')
                        elif change == 'not_ready': phase['benchmarkControls']['terrainReadiness']['identity']['ready'] = False
                        else: phase['benchmarkControls']['terrainReadiness']['queryAbi']['createFalseVerified'] = False
                    (plan.output / 'early-ocean-report.json').write_text(json.dumps(report), 'utf-8')
                    with patch.dict(os.environ, {}, clear=True), patch('subprocess.Popen', return_value=FakeProcess()), \
                            patch('run_controlled_ocean_qa.ProcessOwner', FakeOwner):
                        result = execute(plan, 30)
                    self.assertEqual('qa_report_missing_or_invalid', result['status'])
                    self.assertFalse(result['performanceAcceptance'])

    def test_pixels_mode_requires_encoder_and_preserves_separate_capped_footage_branch(self):
        with tempfile.TemporaryDirectory() as directory:
            workspace, _, args, _, _, _ = self.fixture(directory); args.mode = 'pixels'
            with self.assertRaisesRegex(ControlledLaunchError, 'video-encoder'): prepare(args, workspace)
            args.video_encoder = Path(directory) / 'fake-encoder'; args.video_encoder.write_bytes(b'not executable')
            plan = prepare(args, workspace)
            for key in ('earlyOceanFootageOnly', 'earlyOceanPixelControls'):
                self.assertIn('-Doverhead.qa.' + key + '=true', plan.command)
            for key in ('earlyOceanTimingOnly', 'earlyOceanAllocationOnly', 'uncapped'):
                self.assertIn('-Doverhead.qa.' + key + '=false', plan.command)

    def test_surface_material_probe_default_off_replaces_stale_reference_selection(self):
        for mode in SAFE_REPORTS:
            with self.subTest(mode=mode), tempfile.TemporaryDirectory() as directory:
                workspace, _, args, spec, _, _ = self.fixture(directory); args.mode = mode
                spec['jvmArgs'].append('-Doverhead.qa.surfaceMaterialProbe=true'); self.save(args, spec)
                if mode in ('footage', 'pixels'):
                    args.video_encoder = Path(directory) / 'fake-encoder'; args.video_encoder.write_bytes(b'not executable')
                plan = prepare(args, workspace)
                self.assertEqual(1, plan.command.count('-Doverhead.qa.surfaceMaterialProbe=false'))
                self.assertNotIn('-Doverhead.qa.surfaceMaterialProbe=true', plan.command)
                self.assertIs(False, plan.audit['requestedSurfaceMaterialProbe'])

    def test_surface_material_probe_requires_exact_p15_pixels_and_excludes_cloud_stages(self):
        from early_surface_material_probe import SURFACE_PROBE_JAR_SHA256
        for mode in SAFE_REPORTS:
            with self.subTest(mode=mode), tempfile.TemporaryDirectory() as directory:
                workspace, _, args, _, _, _ = self.fixture(directory); args.mode = mode; args.surface_material_probe = True
                if mode != 'pixels': args.expected_jar_sha256 = SURFACE_PROBE_JAR_SHA256
                with self.assertRaisesRegex(ControlledLaunchError, 'exact verified P15'): prepare(args, workspace)
                self.assertFalse((workspace / 'build/controlled-ocean').exists())
        with tempfile.TemporaryDirectory() as directory:
            workspace, _, args, spec, _, _ = self.fixture(directory)
            args.mode = 'pixels'; args.surface_material_probe = True; args.expected_jar_sha256 = SURFACE_PROBE_JAR_SHA256
            args.video_encoder = Path(directory) / 'fake-encoder'; args.video_encoder.write_bytes(b'not executable')
            spec['jvmArgs'].append('-Doverhead.qa.surfaceMaterialProbe=false'); self.save(args, spec)
            with patch('run_controlled_ocean_qa.digest', return_value=SURFACE_PROBE_JAR_SHA256): plan = prepare(args, workspace)
            self.assertEqual(1, plan.command.count('-Doverhead.qa.surfaceMaterialProbe=true'))
            self.assertNotIn('-Doverhead.qa.surfaceMaterialProbe=false', plan.command)
            self.assertIs(True, plan.audit['requestedSurfaceMaterialProbe'])
        with tempfile.TemporaryDirectory() as directory:
            workspace, _, args, _, _, _ = self.fixture(directory)
            args.mode = 'pixels'; args.surface_material_probe = True; args.cloud_publication_stages = True
            args.expected_jar_sha256 = SURFACE_PROBE_JAR_SHA256
            with self.assertRaisesRegex(ControlledLaunchError, 'exact verified P15'): prepare(args, workspace)

    def test_surface_material_property_must_match_prepared_audit_before_process_start(self):
        for mutation in ('enable', 'duplicate', 'missing', 'audit_type'):
            with self.subTest(mutation=mutation), tempfile.TemporaryDirectory() as directory:
                workspace, _, args, _, _, _ = self.fixture(directory); plan = prepare(args, workspace)
                prop = '-Doverhead.qa.surfaceMaterialProbe=false'
                if mutation == 'enable': plan.command[plan.command.index(prop)] = prop[:-5] + 'true'
                elif mutation == 'duplicate': plan.command.append(prop)
                elif mutation == 'missing': plan.command.remove(prop)
                else: plan.audit['requestedSurfaceMaterialProbe'] = 'false'
                with patch('subprocess.Popen') as process:
                    with self.assertRaisesRegex(ControlledLaunchError, 'selection/property'): execute(plan, 30)
                    process.assert_not_called()

    def test_pixels_status_alone_cannot_certify_missing_off_on_evidence(self):
        with tempfile.TemporaryDirectory() as directory:
            workspace, _, args, _, _, _ = self.fixture(directory); args.mode = 'pixels'
            args.video_encoder = Path(directory) / 'fake-encoder'; args.video_encoder.write_bytes(b'not executable')
            plan = prepare(args, workspace)
            (plan.output / 'early-ocean-report.json').write_text(json.dumps({'status': SAFE_REPORTS['pixels']}), 'utf-8')
            with patch.dict(os.environ, {}, clear=True), patch('subprocess.Popen', return_value=FakeProcess()), patch('run_controlled_ocean_qa.ProcessOwner', FakeOwner):
                result = execute(plan, 30)
            self.assertEqual('qa_report_missing_or_invalid', result['status'])
            self.assertFalse(result['performanceAcceptance'])

    def test_new_pixel_ledger_requirement_does_not_broaden_existing_footage_mode(self):
        with tempfile.TemporaryDirectory() as directory:
            workspace, _, args, _, _, _ = self.fixture(directory); args.mode = 'footage'
            args.video_encoder = Path(directory) / 'fake-encoder'; args.video_encoder.write_bytes(b'not executable')
            plan = prepare(args, workspace)
            self.assertIn('-Doverhead.qa.earlyOceanPixelControls=false', plan.command)
            (plan.output / 'early-ocean-report.json').write_text(json.dumps({'status': SAFE_REPORTS['footage']}), 'utf-8')
            with patch.dict(os.environ, {}, clear=True), patch('subprocess.Popen', return_value=FakeProcess()), patch('run_controlled_ocean_qa.ProcessOwner', FakeOwner):
                result = execute(plan, 30)
            self.assertEqual('qa_report_valid_for_mode', result['status'])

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
