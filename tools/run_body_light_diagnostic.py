"""Separate six-frame BODY UV2 experiment at two wet camera distances; never compatibility acceptance.

All writes are confined to a fresh build/controlled-body-light profile. Existing upstream
recipes, compatibility policies, inputs, user instances and configurations are never modified.
"""
from __future__ import annotations

import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import time
import zipfile

from controlled_process import ProcessOwner
from run_shader_compatibility_qa import (FABRIC_PROPERTIES, FORBIDDEN_MODS, MAX_INPUT_BYTES,
    SAFE_JVM_OPTIONS, LaunchPlan, assembled_classpath, checked_path, dependency_contract, digest, mod_metadata,
    pinned_file, read_json, rewrite_dli, verify_inputs)
from shader_compatibility_evidence import (INDEPENDENT_CONTROL_SHA256, IRIS_SHA256, IRIS_VERSION,
    SHADER_SHA256, SODIUM_SHA256, UPSTREAM_CLIENT_SHA256, sha256_value)
from body_light_diagnostic_evidence import ROLE_ABI_POLICY, MIDPOINT_POLICY, MIDPOINT_PLAN, validate_body_light_report


RECIPE_POLICY = 'body-light-upstream139-p25-selected-candidate-v1'
MIDPOINT_RECIPE_POLICY = 'body-light-upstream139-p25-midpoint-candidate-v2'
PACK = 'photon_v1.4.zip'
SODIUM = '0.9.2+mc26.3'
CANDIDATE_SHA256 = 'a02fd8fb55be32382ac99dbc30b3150e2fa66bd8a6d489466350d1ee5a658c66'
ORIGINAL_INITIALIZER = 'dev.overhead.qa.ShaderMaterialDiagnosticBootstrap'
MATERIAL_INITIALIZER = 'dev.overhead.qa.BodyLightDiagnosticBootstrap'
ISOLATION_MIXIN = 'ShaderMaterialIsolationMixin'
MATERIAL_HELPERS = {'dev.overhead.qa.ShaderMaterialDiagnosticEvidence', 'dev.overhead.qa.ShaderMaterialDiagnosticFixture',
                    'dev.overhead.qa.ShaderMaterialPlayerAnchor', 'dev.overhead.render.ShaderMaterialDiagnosticRenderer',
                    'dev.overhead.qa.BodyLightDiagnosticEvidence', 'dev.overhead.qa.BodyLightDiagnosticFixture',
                    'dev.overhead.render.BodyLightDiagnosticRenderer'}
RENDERER_FAMILY = 'dev/overhead/render/ShaderMaterialDiagnosticRenderer'
CLIENT_MIXINS = {'ProfileWorldRenderMixin', 'ProfileGeometryMixin', 'FixedIrisTimerMixin', 'ProfileFramerateMixin',
    'StageSceneMixin', 'StageEnvironmentMixin', 'StageCloudMixin', 'StageBookMixin', 'StageClientMixin', 'StageOceanMixin',
    'ProfileFrameBoundaryMixin', 'ProfileSubmissionMixin', 'ProfilePackedEmissionMixin', 'BenchmarkObservationCameraMixin',
    'StageCloudPublicationMeshMixin', 'StageCloudPublicationCallsMixin', 'ShaderMaterialIsolationMixin',
    'PhotonProgramAssignmentMixin', 'PhotonSubmissionContextMixin', 'PhotonCallbacksMixin', 'PhotonSelectedPackedMixin'}
ROLE_CLASSES = ('dev/overhead/render/ShaderMaterialRoles.class',
    'dev/overhead/render/ShaderMaterialRoles$Role.class', 'dev/overhead/render/ShaderMaterialRoles$Layout.class',
    'dev/overhead/render/ShaderMaterialRoles$Span.class', 'dev/overhead/render/SceneGeometry.class',
    'dev/overhead/render/SceneGeometry$Packed.class', 'dev/overhead/render/AmbientSceneSnapshot$Range.class',
    'dev/overhead/render/AmbientSceneSnapshot$MeshGroup.class',
    'dev/overhead/environment/BioluminescentSwarm$VisibleAnimal.class',
    'dev/overhead/environment/BioluminescentSwarm$VisibleEffect.class')


def require(condition, message):
    if not condition:
        raise ValueError('Body light launch rejected: ' + message)


def tree(values):
    return hashlib.sha256(''.join(k + '\0' + v + '\n' for k, v in sorted(values.items())).encode()).hexdigest()


def checked_variant_plan(recipe, midpoint):
    require(type(midpoint) is bool and recipe.get('policy') == (MIDPOINT_RECIPE_POLICY if midpoint else RECIPE_POLICY),
            'explicit mode and recipe policy differ')
    require(recipe.get('variantPlan') == MIDPOINT_PLAN if midpoint else 'variantPlan' not in recipe,
            'explicit midpoint flag/recipe plan must agree; default v1 remains unchanged')


def normalized_source(name, value):
    text = value.decode('utf-8').replace('\r\n', '\n')
    if name == 'resources/fabric.mod.json':
        metadata = json.loads(text); metadata.pop('version', None)
        text = json.dumps(metadata, separators=(',', ':'), ensure_ascii=False)
    return hashlib.sha256(text.encode('utf-8')).hexdigest()


def semantic_candidate(jar, record):
    require(isinstance(record, dict) and set(record) == {'policy', 'classSha256'}
            and record['policy'] == ROLE_ABI_POLICY and isinstance(record['classSha256'], dict)
            and set(record['classSha256']) == set(ROLE_CLASSES)
            and all(sha256_value(value) for value in record['classSha256'].values()),
            'all ten explicit semantic-role producer/packed class pins are required')
    with zipfile.ZipFile(jar) as archive:
        for name, expected in record['classSha256'].items():
            require(name in archive.namelist() and archive.getinfo(name).file_size <= MAX_INPUT_BYTES,
                    'candidate lacks the required semantic roles; legacy P18/P19 archives are unsupported')
            require(hashlib.sha256(archive.read(name)).hexdigest() == expected,
                    'semantic producer/packed role class differs from the selected candidate')


def material_qa_contract(record, pinned, workspace):
    """Local 21-registered-hook/two-client-initializer contract; the ordinary compatibility contract stays intact."""
    fields = {'jar', 'sourceRoot', 'sourceFiles', 'classFiles', 'runtimeResources', 'members',
              'sourceSha256', 'classSha256', 'clientInitializer', 'isolationMixin', 'materialHelpers'}
    require(isinstance(record, dict) and set(record) == fields, 'new frozen material QA manifest is incomplete')
    jar = pinned_file(record['jar'], pinned, root=workspace / 'build')
    source = checked_path(record['sourceRoot'], root=workspace / 'build', file=False)
    require(source.is_dir(), 'immutable material QA sources are missing')
    for name in ('sourceFiles', 'classFiles', 'runtimeResources', 'members'):
        require(isinstance(record[name], dict) and record[name]
                and all(isinstance(k, str) and sha256_value(v) for k, v in record[name].items()), 'complete QA pins required')
    require(tree(record['sourceFiles']) == record['sourceSha256'] and tree(record['classFiles']) == record['classSha256'],
            'material QA source/class identity differs')
    require(set(record['runtimeResources']) == {'resources/fabric.mod.json', 'resources/overhead.qa.mixins.json'},
            'both native QA resources are required')
    initializer, isolation, helpers = record['clientInitializer'], record['isolationMixin'], record['materialHelpers']
    require(initializer == MATERIAL_INITIALIZER and isolation == ISOLATION_MIXIN
            and isinstance(helpers, list) and len(helpers) == len(set(helpers)) == len(MATERIAL_HELPERS)
            and set(helpers) == MATERIAL_HELPERS,
            'explicit guarded material initializer/isolation/helper inventory is required')
    with zipfile.ZipFile(jar) as archive:
        names = archive.namelist()
        require(len(names) == len(set(names)) and set(names) == set(record['members']), 'new QA archive member set differs')
        for name, expected in record['members'].items():
            require(not name.startswith('/') and '..' not in Path(name).parts and '\\' not in name
                    and archive.getinfo(name).file_size <= MAX_INPUT_BYTES
                    and hashlib.sha256(archive.read(name)).hexdigest() == expected, 'QA archive member differs')
        metadata = json.loads(archive.read('fabric.mod.json'))
        require(metadata.get('id') == 'overhead-qa' and metadata.get('environment') == 'client'
                and 'overhead' in metadata.get('depends', {})
                and metadata.get('mixins') == ['overhead.qa.mixins.json']
                and metadata.get('entrypoints', {}).get('fabric-client-gametest') == ['dev.overhead.qa.OverheadVisualGameTest']
                and metadata.get('entrypoints', {}).get('client') == [ORIGINAL_INITIALIZER, initializer], 'new guarded native QA entrypoints differ')
        mixins = json.loads(archive.read('overhead.qa.mixins.json'))
        clients = mixins.get('client')
        require(mixins.get('package') == 'dev.overhead.qa.mixin' and isinstance(clients, list)
                and len(clients) == 21 and set(clients) == CLIENT_MIXINS and isolation in clients
                and all('dev/overhead/qa/mixin/' + name + '.class' in record['classFiles'] for name in clients)
                and mixins.get('plugin', '').replace('.', '/') + '.class' in record['classFiles'],
                'exact21 registered hooks, optional isolation and mixin-plugin scope are required')
        actual_classes = {name for name in names if name.endswith('.class')}
        require(actual_classes == set(record['classFiles']) and all((name.startswith('dev/overhead/qa/')
                or name == RENDERER_FAMILY + '.class' or name.startswith(RENDERER_FAMILY + '$')
                or name == 'dev/overhead/render/BodyLightDiagnosticRenderer.class'
                or name.startswith('dev/overhead/render/BodyLightDiagnosticRenderer' + '$'))
                and not any(word in name for word in ('Regression', 'CloudMeshGolden', 'AmbientPackingGolden'))
                and record['members'][name] == record['classFiles'][name] for name in actual_classes),
                'native material QA contains CPU-only, unscoped or mismatched classes')
        allowed = actual_classes | {name.removeprefix('resources/') for name in record['runtimeResources']} | {'META-INF/MANIFEST.MF'}
        require(set(names) <= allowed, 'unexpected native QA resources')
        for name, expected in record['runtimeResources'].items():
            require(name in record['sourceFiles'] and record['sourceFiles'][name] == expected
                    and normalized_source(name, archive.read(name.removeprefix('resources/'))) == expected,
                    'material QA runtime resource differs from scoped source')
    families = ['dev.overhead.qa.OverheadVisualGameTest', 'dev.overhead.qa.mixin.FixedIrisTimerMixin',
                'dev.overhead.qa.mixin.ProfilePackedEmissionMixin', ORIGINAL_INITIALIZER, initializer,
                'dev.overhead.qa.mixin.' + isolation, *helpers]
    for name in families:
        family = name.replace('.', '/')
        require(family + '.class' in record['classFiles'] and 'java/' + family + '.java' in record['sourceFiles'],
                'executed material helper/initializer/hook source is outside the frozen identity')
    for name, expected in record['sourceFiles'].items():
        path = checked_path(source / name, root=source)
        require(normalized_source(name, path.read_bytes()) == expected, 'material QA scoped source differs')
        pinned[str(path)] = digest(path)
    return jar, source


def prepare(args, workspace):
    workspace = Path(workspace).absolute()
    midpoint = bool(getattr(args, 'midpoint', False))
    require(re.fullmatch('[a-z0-9][a-z0-9_-]{0,63}', args.profile) is not None
            and 30 <= args.timeout <= 600 and sha256_value(args.expected_recipe_sha256)
            and args.expected_jar_sha256 == CANDIDATE_SHA256, 'safe profile, bounded timeout and exact frozen P25 required')
    require(not any(os.environ.get(name) for name in ('JAVA_TOOL_OPTIONS', '_JAVA_OPTIONS', 'JDK_JAVA_OPTIONS', 'CLASSPATH')),
            'inherited Java injection is forbidden')
    pinned = {}
    recipe_path = pinned_file({'path': args.recipe, 'sha256': args.expected_recipe_sha256}, pinned, root=workspace / 'build')
    recipe = read_json(recipe_path)
    require(type(recipe.get('schemaVersion')) is int and recipe['schemaVersion'] == 1
            and recipe.get('policy') == (MIDPOINT_RECIPE_POLICY if midpoint else RECIPE_POLICY)
            and recipe.get('productionJarSha256') == args.expected_jar_sha256,
            'new semantic material recipe and exact selected candidate are required')
    checked_variant_plan(recipe, midpoint)
    production = pinned_file({'path': args.jar, 'sha256': args.expected_jar_sha256}, pinned, root=workspace / 'build')
    metadata = mod_metadata(production)
    require(production.suffix.lower() == '.jar' and isinstance(metadata, dict) and metadata.get('id') == 'overhead'
            and metadata.get('version') == '0.3.0-preview.25-shader+mc26.3',
            'selected semantic candidate is not the explicit Overhead archive')
    semantic_candidate(production, recipe['semanticRoles'])
    upstream = recipe['upstream']
    spec_path = pinned_file(upstream['spec'], pinned, root=workspace / 'build')
    manifest_path = pinned_file(upstream['controlManifest'], pinned, root=workspace / 'build')
    summary_path = pinned_file(upstream['completedSummary'], pinned, root=workspace / 'build')
    spec, manifest, summary = read_json(spec_path), read_json(manifest_path), read_json(summary_path)
    require(set(spec) == {'jvmArgs', 'classpath', 'mainClass', 'args', 'workingDirectory'}
            and spec['mainClass'] == 'net.fabricmc.devlaunchinjector.Main' and spec['args'] == [], 'exact original upstream spec required')
    require(manifest.get('id') == 'overhead-compat-control' and manifest.get('jarSha256') == INDEPENDENT_CONTROL_SHA256
            and manifest.get('clonedSpecSha256') == upstream['spec']['sha256'], 'independent control identity differs')
    control = pinned_file({'path': str(manifest_path.parent / manifest['jar']), 'sha256': INDEPENDENT_CONTROL_SHA256}, pinned)
    entries = [str(pinned_file(record, pinned)) for record in recipe['dependencies']]
    dependency_contract(entries, spec['classpath'].split(os.pathsep), control)
    require(recipe['sodium'] == {'version': SODIUM, 'sha256': SODIUM_SHA256[SODIUM]}
            and recipe['iris'] == {'version': IRIS_VERSION, 'sha256': IRIS_SHA256}
            and recipe['shader']['filename'] == PACK and recipe['shader']['sha256'] == SHADER_SHA256[PACK],
            'material diagnostic is restricted to upstream Sodium092/Iris1.11.7/Photon1.4')
    mods = {}
    for value in entries:
        path = Path(value); require(path.suffix.lower() == '.jar', 'all139 upstream dependencies must stay explicit JARs')
        mod = mod_metadata(path)
        if mod:
            require(mod['id'] not in FORBIDDEN_MODS, 'dependency recipe contains production, control or LOD mods')
            if mod['id'] in ('sodium', 'iris'):
                require(mod['id'] not in mods, 'duplicate companion archive'); mods[mod['id']] = (path, mod)
    require(set(mods) == {'sodium', 'iris'}, 'one exact Sodium and Iris archive required')
    for name, version, expected in (('sodium', SODIUM, SODIUM_SHA256[SODIUM]), ('iris', IRIS_VERSION, IRIS_SHA256)):
        path, mod = mods[name]; require(mod['version'] == version and pinned[str(path)] == expected, 'companion archive differs')
    clients = [Path(path) for path in entries if Path(path).name.startswith('minecraft-clientOnly-')]
    require(len(clients) == 1 and pinned[str(clients[0])] == UPSTREAM_CLIENT_SHA256, 'upstream raw Minecraft must not be substituted')
    rows = [row for row in summary.get('controls', []) if row.get('profile') == upstream['profile']]
    require(len(rows) == 1, 'completed corresponding upstream control missing')
    row = rows[0]
    require(row.get('status') == 'runtime_clean_and_two_basic_fixture_stills_readable'
            and row.get('normalWorldClose') is True and row.get('exitCode') == 0 and row.get('forcedTermination') is False
            and row['dependencyVersions']['sodium'] == SODIUM and row['dependencyVersions']['iris'] == IRIS_VERSION
            and row['shader']['archive'] == PACK and row['shader']['sha256'] == SHADER_SHA256[PACK]
            and row['launchSpecSha256'] == upstream['spec']['sha256']
            and row.get('shaderState') == {'irisPresent': True, 'shaderPackInUse': True, 'packName': PACK,
                                          'fallback': False, 'storedErrorPresent': False}, 'readable exact Photon092 upstream prerequisite required')
    shader = recipe['shader']
    require(manifest.get('shader', {}).get('filename') == PACK
            and manifest['shader'].get('archiveSha256') == SHADER_SHA256[PACK]
            and manifest['shader'].get('initialConfigSha256') == shader['initialIrisPropertiesSha256']
            and manifest.get('sodium', {}).get('archiveSha256') == SODIUM_SHA256[SODIUM]
            and manifest.get('iris', {}).get('archiveSha256') == IRIS_SHA256, 'upstream recipe pins differ')
    qa_jar, source = material_qa_contract(recipe['qa'], pinned, workspace)
    shader_path = pinned_file({'path': shader['path'], 'sha256': shader['sha256']}, pinned, root=workspace / 'build/qa-inputs')
    require(shader_path.name == PACK, 'shader basename differs')
    java = pinned_file({'path': args.java, 'sha256': recipe['javaSha256']}, pinned)
    dli_path = pinned_file({'path': str(workspace / manifest['clonedDliRelativeToWorkspace']),
                            'sha256': manifest['clonedDliSha256']}, pinned, root=workspace / 'build')
    require(dli_path.stat().st_size <= MAX_INPUT_BYTES, 'DLI config exceeds bound')
    original_dli = dli_path.read_text('utf-8')
    dli = rewrite_dli(original_dli, control_jar=control, production_jar=production, qa_jar=qa_jar, dependency_entries=entries)
    for record in recipe.get('additionalInputs', []): pinned_file(record, pinned)
    logs = [line.strip().partition('=')[2] for line in original_dli.splitlines() if line.strip().startswith('log4j.configurationFile=')]
    require(len(logs) == 1 and str(checked_path(logs[0])) in pinned, 'upstream logging configuration must be pinned')
    target = checked_path(workspace / 'build/controlled-body-light' / args.profile, root=workspace / 'build', file=False)
    require(not target.exists(), 'profile exists; preserve all earlier evidence')
    private, game, evidence = target / 'launch', target / 'game', target / 'evidence'
    properties = {'fabric.client.gametest': '', 'fabric.client.gametest.testModResourcesPath': str(source / 'resources'),
        'fabric.dli.config': str(private / 'launch.cfg').replace('@', '@@0040').replace(' ', '@@0020'),
        'fabric.dli.env': 'client', 'fabric.dli.main': 'net.fabricmc.loader.impl.launch.knot.KnotClient',
        'overhead.qa.profile': args.profile, 'overhead.qa.output': str(evidence), 'overhead.qa.backend': 'OPENGL',
        'overhead.qa.shaderPack': PACK, 'overhead.qa.bodyLightDiagnostic': 'true', 'overhead.qa.liveShaderTime': 'true',
        'overhead.qa.bodyLightMidpoint': str(midpoint).lower(),
        'overhead.qa.evidenceJar': str(production), 'overhead.qa.expectedEvidenceJarSha256': args.expected_jar_sha256,
        'overhead.qa.harnessSourceRoot': str(source), 'overhead.qa.interactionsOnly': 'true'}
    for flag in ('shaderMaterialDiagnostic', 'photonPresentation', 'shaderCompatibility', 'livingOcean', 'earlyOcean', 'earlyOceanFootageOnly', 'swarm', 'earlyOceanTimingOnly',
                 'earlyOceanAllocationOnly', 'earlyOceanDetailProbe', 'earlyOceanPixelControls', 'surfaceMaterialProbe',
                 'cloudPublicationStages', 'lighting', 'extended', 'events', 'waves', 'clouds', 'lod', 'vivid', 'particular', 'arrows', 'uncapped'):
        properties['overhead.qa.' + flag] = 'false'
    jvm = []
    for value in spec['jvmArgs']:
        require(isinstance(value, str) and '\n' not in value, 'invalid JVM argument')
        if value.startswith('@') or value.startswith('-Doverhead.compat.'): continue
        if value.startswith('-D') and value[2:].partition('=')[0] in FABRIC_PROPERTIES: continue
        require(value in SAFE_JVM_OPTIONS and value not in jvm, 'unrecognized or duplicate JVM option'); jvm.append(value)
    jvm += ['-D' + name + ('=' + value if value else '') for name, value in properties.items()]
    classpath = assembled_classpath(entries, production, qa_jar)
    require(classpath[:139] == entries and classpath[139:] == [str(production), str(qa_jar)],
            'unchanged upstream139 prefix followed only by candidate and newQA is required')
    command = [str(java), *jvm, '@' + str(private / 'classpath.args'), spec['mainClass'], '--username', 'Player0',
               '--accessToken', '0', '--uuid', '00000000-0000-0000-0000-000000000000', '--version', 'Fabric',
               '--gameDir', str(game), '--graphicsBackend', 'OPENGL', '--width', '1920', '--height', '1080']
    iris_properties = ('enableShaders=true\nshaderPack=' + PACK + '\nallowUnknownShaders=false\ndisableUpdateMessage=true\n').encode()
    require(hashlib.sha256(iris_properties).hexdigest() == shader['initialIrisPropertiesSha256'], 'fresh Iris config pin differs')
    audit = {'schemaVersion': 1, 'profile': args.profile, 'policy': MIDPOINT_RECIPE_POLICY if midpoint else RECIPE_POLICY,
             'midpoint': midpoint, 'productionJarSha256': args.expected_jar_sha256,
             'qaSourceSha256': recipe['qa']['sourceSha256'], 'qaClassSha256': recipe['qa']['classSha256'],
             'qaJarSha256': recipe['qa']['jar']['sha256'], 'semanticRoleClasses': recipe['semanticRoles']['classSha256'],
             'upstreamProfile': upstream['profile'], 'upstreamDependencyEntries': 139, 'totalClasspathEntries': 141,
             'shaderPack': PACK, 'sodiumVersion': SODIUM, 'irisVersion': IRIS_VERSION,
             'initialIrisPropertiesSha256': shader['initialIrisPropertiesSha256'],
             'commandSha256': hashlib.sha256(json.dumps(command, separators=(',', ':')).encode()).hexdigest(),
             'savedUserFilesReadOrWritten': False, 'independentControlsUnchanged': True,
             'compatibilityAcceptance': False, 'performanceAcceptance': False, 'gpuCompletionClaimed': False}
    for path in (private, game, evidence, game / 'config', game / 'shaderpacks'): path.mkdir(parents=True, exist_ok=False)
    shutil.copyfile(shader_path, game / 'shaderpacks' / PACK)
    (game / 'config/iris.properties').write_bytes(iris_properties); (private / 'iris-initial.properties').write_bytes(iris_properties)
    (private / 'launch.cfg').write_text(dli, 'utf-8')
    (private / 'classpath.args').write_text('-classpath\n' + json.dumps(os.pathsep.join(classpath)) + '\n', 'utf-8')
    (private / 'launch-audit.json').write_text(json.dumps(audit, indent=2) + '\n', 'utf-8')
    pinned[str(game / 'shaderpacks' / PACK)] = SHADER_SHA256[PACK]
    for name in ('iris-initial.properties', 'launch.cfg', 'classpath.args', 'launch-audit.json'): pinned[str(private / name)] = digest(private / name)
    return LaunchPlan(command, game, evidence, private, pinned, audit)


def execute(plan, timeout):
    verify_inputs(plan)
    require(digest(plan.game / 'config/iris.properties') == plan.audit['initialIrisPropertiesSha256'], 'initial Iris config changed')
    owner = ProcessOwner(); code = None; forced = False; timed_out = False; interrupted = False; start_failure = None
    started = time.monotonic()
    try:
        with (plan.private / 'console.log').open('w', encoding='utf-8') as log:
            try:
                process = owner.start(plan.command, cwd=plan.game, stdout=log, stderr=subprocess.STDOUT)
                try: code = process.wait(timeout=timeout)
                except subprocess.TimeoutExpired: timed_out = True; forced = owner.stop()
                except KeyboardInterrupt: interrupted = True; forced = owner.stop()
            except OSError as error: start_failure = type(error).__name__
    finally: descendants = owner.close()
    result = {'profile': plan.audit['profile'], 'exitCode': code, 'forcedTermination': forced or descendants,
              'elapsedSeconds': time.monotonic() - started, 'compatibilityAcceptance': False,
              'performanceAcceptance': False, 'gpuCompletionClaimed': False}
    try:
        verify_inputs(plan)
        require(code == 0 and not (forced or descendants or timed_out or interrupted or start_failure), 'process failed normal owned exit')
        report = read_json(plan.evidence / 'body-light-diagnostic-report.json')
        result.update(validate_body_light_report(report, production_sha256=plan.audit['productionJarSha256'],
            qa_source_sha256=plan.audit['qaSourceSha256'], qa_class_sha256=plan.audit['qaClassSha256'],
            requested_shader_pack=PACK, evidence_root=plan.evidence, midpoint=plan.audit.get('midpoint', False)))
    except (OSError, ValueError, KeyError, TypeError, zipfile.BadZipFile) as error:
        result['status'] = ('process_start_failed' if start_failure else 'interrupted' if interrupted else 'timed_out' if timed_out
                            else 'process_failed' if code != 0 or forced or descendants else 'evidence_missing_or_invalid')
        result['validationFailureType'] = type(error).__name__
    (plan.private / 'outcome.json').write_text(json.dumps(result, indent=2) + '\n', 'utf-8')
    return result


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    for name in ('recipe', 'jar', 'java'): parser.add_argument('--' + name, type=Path, required=True)
    for name in ('expected-recipe-sha256', 'expected-jar-sha256', 'profile'): parser.add_argument('--' + name, required=True)
    parser.add_argument('--workspace', type=Path, required=True)
    parser.add_argument('--midpoint', action='store_true', help='Explicit v2 REFERENCE/FLOOR12/FLOOR15 plan; default remains v1 FLOOR8.')
    parser.add_argument('--timeout', type=int, default=360); parser.add_argument('--dry-run', action='store_true')
    args = parser.parse_args(); plan = prepare(args, args.workspace)
    if args.dry_run: print(json.dumps({**plan.audit, 'status': 'prepared_only_no_launch'})); return 0
    result = execute(plan, args.timeout); print(json.dumps(result))
    return 0 if result['status'] == 'constructed_body_light_diagnostic_completed_requires_visual_review' else 1


if __name__ == '__main__':
    raise SystemExit(main())

