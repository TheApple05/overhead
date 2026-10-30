"""Launch one fresh, pinned ordinary-OpenGL land or ocean satellite station.

The explicit workspace owns build/controlled-satellite-ground-v2. No personal launcher,
world, configuration, old QA output or frozen reference is modified.
"""
from __future__ import annotations

import argparse
import hashlib
import io
import importlib.util
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import time
import zipfile

from controlled_process import ProcessOwner
from early_logical_prefix import class_inventory
from run_shader_compatibility_qa import (LaunchPlan, checked_path, digest, mod_metadata,
    pinned_file, read_json, verify_inputs)
from shader_compatibility_evidence import sha256_value
from satellite_ground_v2_evidence import (POLICY, STATUS, CLIENT_SEAFLOOR_UNAVAILABLE,
    validate_satellite_report, measure_satellite_pixels)

PRODUCTION_SHA256 = 'b2852861958af454a099d55b723bff947cfbeeb87d71c9943bd98dd20a099924'
BASE_SPEC_SHA256 = 'efe8374847a5fcc2cd8ad5cc6e624dacf5dad8f8dc0b46015d699bf7a74967c9'
CLIENT_SHA256 = '75183ea63aa3ca8c9e130dccaa36f1669c262031ebbc3916b02a382f485c1394'
COMMON_SHA256 = '36e2f86c21c10a6872bbb7794d5b31a551d0abe5553769e54ee8af788034a40c'
PRODUCTION_OUTPUTS = ('build/classes/java/main', 'build/resources/main',
                      'build/classes/java/client', 'build/resources/client')
QA_OUTPUTS = ('build/classes/java/gametest', 'build/resources/gametest')
CONTROL_OUTPUTS = ('build/classes/java/compatControl', 'build/resources/compatControl')
FAMILIES = tuple('dev/overhead/qa/' + name for name in (
    'SatelliteGameTest', 'SatelliteVisualFixture', 'SatelliteEvidence',
    'SatelliteQaMixinPlugin', 'NativeGameplayRecorder', 'NativePngCompression')) + tuple(
    'dev/overhead/qa/mixin/' + name for name in (
        'SatelliteSceneFilterMixin', 'SatellitePackedMixin', 'SatelliteWorldFrameMixin'))
MIXINS = ['SatelliteSceneFilterMixin', 'SatellitePackedMixin', 'SatelliteWorldFrameMixin']
RESOURCES = {'fabric.mod.json', 'overhead.satellite.qa.mixins.json'}
FORBIDDEN_MODS = {'overhead', 'overhead-qa', 'overhead-compat-control',
                  'sodium', 'iris', 'distanthorizons', 'voxy'}
SAFE_JVM_OPTIONS = {'-XX:StackShadowPages=32', '--sun-misc-unsafe-memory-access=allow',
    '--enable-native-access=ALL-UNNAMED', '-Xms1G', '-Xmx8G', '-Dfile.encoding=UTF-8',
    '-Duser.country=US', '-Duser.language=en', '-Duser.variant'}
LEGACY_FLAGS = ('shaderCompatibility', 'shaderMaterialDiagnostic', 'livingOcean', 'earlyOcean',
    'earlyOceanFootageOnly', 'earlyOceanTimingOnly', 'earlyOceanAllocationOnly',
    'earlyOceanDetailProbe', 'earlyOceanPixelControls', 'surfaceMaterialProbe',
    'cloudPublicationStages', 'logicalPrefixObservation', 'swarm', 'lighting',
    'lightingTopOnly', 'extended', 'events', 'waves', 'clouds', 'lod', 'vivid',
    'particular', 'arrows', 'uncapped', 'measure', 'liveShaderTime')
CONTROLLER_MODULES = ('run_satellite_ground_v2_qa.py', 'satellite_ground_v2_evidence.py',
    'satellite_station_evidence.py', 'controlled_process.py', 'early_logical_prefix.py',
    'run_shader_compatibility_qa.py', 'shader_compatibility_evidence.py', 'early_ocean_pixels.py',
    'compare_ocean_performance.py', 'early_scene_reset.py', 'early_ocean_readiness.py', 'inspect_gameplay_media.py')


def require(value, message):
    if not value:
        raise ValueError('Satellite launch rejected: ' + message)


def tree(values):
    return hashlib.sha256(''.join(k + '\0' + v + '\n'
        for k, v in sorted(values.items())).encode('utf-8')).hexdigest()


def source_digest(value):
    return hashlib.sha256(value.decode('utf-8').replace('\r\n', '\n').encode('utf-8')).hexdigest()


def clean_member(value):
    require(isinstance(value, str) and value and not value.startswith('/')
            and '\\' not in value and ':' not in value
            and all(p not in ('', '.', '..') for p in value.split('/')),
            'unsafe archive/source member')
    return value


def family_member(name):
    return any(name == family + '.class' or name.startswith(family + '$')
               and name.endswith('.class') for family in FAMILIES)


def station_mode(value):
    require(type(value) is str and value in {'land', 'ocean'}, 'explicit known land/ocean station required')
    return value


def ground_station_abi(parsed):
    evidence_strings = parsed['dev/overhead/qa/SatelliteEvidence.class'][2]
    fixture_strings = parsed['dev/overhead/qa/SatelliteVisualFixture.class'][2]
    require(POLICY in evidence_strings and 'overhead.qa.satelliteGround' in evidence_strings | fixture_strings
            and CLIENT_SEAFLOOR_UNAVAILABLE['reason'] in fixture_strings
            and 'overhead.qa.satelliteStation' in fixture_strings
            and {'surfaceStation', 'surfaceObservations', 'WORLD_SURFACE',
                 'fixed-loaded-column-no-alternate-search'} <= fixture_strings,
            'explicit ground/ocean policy, station and loaded-column proof ABI missing')


def verify_station_launch(plan):
    mode = station_mode(plan.audit.get('stationMode'))
    require(plan.audit.get('policy') == POLICY
            and plan.command.count('-Doverhead.qa.satelliteGround=true') == 1
            and [v for v in plan.command if v.startswith('-Doverhead.qa.satelliteStation=')]
                == ['-Doverhead.qa.satelliteStation=' + mode], 'station audit and selected Java mode differ')


def verify_controller_closure(pinned, *, source_root=None, modules=None):
    """Reject imported helper fallbacks outside the complete frozen Python closure."""
    source_root = Path(source_root or Path(__file__).resolve().parent).resolve()
    modules = sys.modules if modules is None else modules
    hashes = {}
    for name in CONTROLLER_MODULES:
        path = checked_path(source_root / name, root=source_root)
        actual = digest(path)
        require(pinned.get(str(path)) == actual, 'runtime controller/helper is not an exact pinned frozen input')
        if name != 'run_satellite_ground_v2_qa.py':
            module = modules.get(Path(name).stem)
            require(module is not None and Path(getattr(module, '__file__', '')).resolve() == path,
                    'runtime imported a helper from outside the frozen closure')
        hashes[name] = actual
    return hashes


def declared_nested_hashes(path):
    """Only metadata-declared nested mod JARs, never an unbounded archive scan."""
    hashes = set()
    def visit(archive, depth):
        require(depth <= 4, 'nested mod archive depth exceeds bound')
        if 'fabric.mod.json' not in archive.namelist(): return
        require(archive.getinfo('fabric.mod.json').file_size <= 2_000_000, 'nested metadata exceeds bound')
        metadata = json.loads(archive.read('fabric.mod.json'))
        declared = metadata.get('jars', [])
        require(isinstance(declared, list) and len(declared) <= 128, 'nested mod list exceeds bound')
        for record in declared:
            require(isinstance(record, dict) and set(record) == {'file'}, 'nested mod declaration differs')
            name = clean_member(record['file'])
            require(name.endswith('.jar') and archive.getinfo(name).file_size <= 32 * 1024 * 1024,
                    'nested archive exceeds bound')
            data = archive.read(name); hashes.add(hashlib.sha256(data).hexdigest())
            require(len(hashes) <= 256, 'nested archive closure exceeds bound')
            with zipfile.ZipFile(io.BytesIO(data)) as child: visit(child, depth + 1)
    with zipfile.ZipFile(path) as archive: visit(archive, 0)
    return hashes


def satellite_qa_contract(manifest_path, pinned, workspace):
    manifest = read_json(manifest_path)
    fields = {'schemaVersion', 'policy', 'productionJarSha256', 'qaJar', 'sourceRoot',
              'sourceFiles', 'classFiles', 'runtimeResources', 'sourceSha256', 'classSha256'}
    require(set(manifest) == fields and type(manifest['schemaVersion']) is int
            and manifest['schemaVersion'] == 1 and manifest['policy'] == POLICY
            and manifest['productionJarSha256'] == PRODUCTION_SHA256, 'SAT-only manifest contract differs')
    source = checked_path(manifest['sourceRoot'], root=workspace / 'build', file=False)
    require(source.is_dir(), 'frozen scoped SAT sources are missing')
    jar = pinned_file(manifest['qaJar'], pinned, root=workspace / 'build')
    for field in ('sourceFiles', 'classFiles', 'runtimeResources'):
        require(isinstance(manifest[field], dict) and manifest[field]
                and len(manifest[field]) <= 128
                and all(sha256_value(v) for v in manifest[field].values()), 'bounded complete QA inventories required')
        for name in manifest[field]: clean_member(name)
    sources, classes, resources = (manifest[k] for k in ('sourceFiles', 'classFiles', 'runtimeResources'))
    require(set(sources) == {'java/' + f + '.java' for f in FAMILIES}
            | {'resources/' + n for n in RESOURCES}
            and set(resources) == RESOURCES, 'minimal nine source families and two resources required')
    require(all(f + '.class' in classes for f in FAMILIES) and all(family_member(n) for n in classes),
            'unscoped/missing SAT runtime class family')
    require(tree(sources) == manifest['sourceSha256'] and tree(classes) == manifest['classSha256'],
            'SAT source/class identity does not cover its complete inventory')
    for name, expected in sources.items():
        path = checked_path(source / name, root=source)
        require(path.stat().st_size <= 2_000_000 and source_digest(path.read_bytes()) == expected,
                'SAT scoped source changed')
        pinned[str(path)] = digest(path)
    with zipfile.ZipFile(jar) as z:
        names = z.namelist()
        require(len(names) == len(set(names)) and set(names) == set(classes) | RESOURCES,
                'dedicated SAT JAR contains old entrypoints, CPU programs or unexpected resources')
        parsed = {}
        for name in names:
            clean_member(name)
            require(z.getinfo(name).file_size <= 2_000_000, 'unbounded QA member')
            data = z.read(name)
            expected = classes[name] if name in classes else resources[name]
            require(hashlib.sha256(data).hexdigest() == expected, 'QA member changed')
            if name in classes:
                parsed[name] = class_inventory(data)
                require(parsed[name][0] + '.class' == name, 'QA class internal name differs')
            else:
                require(source_digest(data) == sources['resources/' + name], 'QA resource source differs')
        metadata = json.loads(z.read('fabric.mod.json'))
        require(metadata.get('id') == 'overhead-qa' and metadata.get('environment') == 'client'
                and metadata.get('mixins') == ['overhead.satellite.qa.mixins.json']
                and metadata.get('entrypoints') == {'fabric-client-gametest': ['dev.overhead.qa.SatelliteGameTest']}
                and 'overhead' in metadata.get('depends', {}), 'dedicated guarded SAT entrypoint differs')
        hooks = json.loads(z.read('overhead.satellite.qa.mixins.json'))
        require(hooks.get('package') == 'dev.overhead.qa.mixin'
                and hooks.get('plugin') == 'dev.overhead.qa.SatelliteQaMixinPlugin'
                and hooks.get('client') == MIXINS and hooks.get('required') is True,
                'SAT-only three-hook/plugin contract differs')
        require(('runTest', '(Lnet/fabricmc/fabric/api/client/gametest/v1/context/ClientGameTestContext;)V')
                in parsed['dev/overhead/qa/SatelliteGameTest.class'][1], 'SAT game-test startup ABI missing')
        require(('shouldApplyMixin', '(Ljava/lang/String;Ljava/lang/String;)Z')
                in parsed['dev/overhead/qa/SatelliteQaMixinPlugin.class'][1]
                and 'overhead.qa.satellites' in parsed['dev/overhead/qa/SatelliteQaMixinPlugin.class'][2],
                'inactive legacy safety guard ABI missing')
        ground_station_abi(parsed)
    return manifest, jar, source


def dependency_closure(entries, reference):
    """Remove exact known output roots, preserving every remaining archive's order."""
    require(isinstance(entries, list) and len(entries) == 143 and all(isinstance(v, str) for v in entries),
            'ordinary V6 must retain all143 original literal entries')
    norm = lambda p: os.path.normcase(str(Path(p).resolve()))
    require(len({norm(v) for v in entries}) == len(entries), 'duplicate original classpath entry')
    required = {norm(reference / p) for p in PRODUCTION_OUTPUTS + QA_OUTPUTS}
    controls = {norm(reference / p) for p in CONTROL_OUTPUTS}
    actual = {norm(v) for v in entries}
    require(required <= actual, 'all four old production and both old QA outputs must be present')
    removed = [v for v in entries if norm(v) in required | controls]
    result = [v for v in entries if norm(v) not in required | controls]
    require(len(removed) == 6 + len(actual & controls) and result
            and all(Path(v).is_absolute() and Path(v).suffix.lower() == '.jar' for v in result),
            'unwanted class/resource/control directory remains on derived classpath')
    return result, removed


def rewrite_station_dli(text, reference, dependencies, production, qa, pinned):
    sections = {}; section = None
    for line in text.splitlines():
        if not line.strip(): continue
        if not line[0].isspace():
            require(line in {'commonProperties', 'clientProperties', 'commonArgs', 'clientArgs'}
                    and line not in sections, 'unknown/duplicate DLI section')
            section = line; sections[section] = []
        else:
            require(section is not None, 'DLI content outside section')
            sections[section].append(line.strip())
    require(set(sections) == {'commonProperties', 'clientProperties', 'clientArgs'}, 'ordinary DLI sections differ')
    allowed = {'fabric.development', 'log4j.configurationFile', 'log4j2.formatMsgNoLookups',
        'fabric.defaultModDistributionNamespace', 'fabric.defaultMixinRemapType', 'fabric.gameJarPath',
        'fabric.gameJarPath.client', 'fabric.classPathGroups'}
    old_groups = {str(reference / p) for p in PRODUCTION_OUTPUTS + QA_OUTPUTS + CONTROL_OUTPUTS}
    seen = set()
    for sec in ('commonProperties', 'clientProperties'):
        for i, line in enumerate(sections[sec]):
            name, sep, value = line.partition('=')
            require(sep and name in allowed and name not in seen, 'unknown/duplicate DLI property')
            seen.add(name)
            if name == 'fabric.classPathGroups':
                groups = value.split(os.pathsep + os.pathsep)
                members = [p for group in groups for p in group.split(os.pathsep)]
                require(len(members) == len(set(members)) and set(members) <= old_groups
                        and {str(reference / p) for p in PRODUCTION_OUTPUTS + QA_OUTPUTS} <= set(members),
                        'DLI groups include non-reference outputs')
                sections[sec][i] = name + '=' + str(production) + os.pathsep * 2 + str(qa)
            elif name in ('fabric.gameJarPath', 'fabric.gameJarPath.client'):
                require(value in dependencies and str(checked_path(value)) in pinned, 'raw Minecraft DLI path differs')
            elif name == 'log4j.configurationFile':
                require(str(checked_path(value)) in pinned, 'original logging configuration must be pinned')
    require(seen == allowed and sections['commonProperties'][0] == 'fabric.development=true',
            'original development/DLI properties are incomplete')
    args = sections['clientArgs']
    require(len(args) == 4 and args[::2] == ['--assetIndex', '--assetsDir']
            and args[1] == '26.3-34' and checked_path(args[3], file=False).is_dir(), 'original asset inputs differ')
    return ''.join(name + '\n' + ''.join('\t' + line + '\n' for line in lines)
                   for name, lines in sections.items())


def prepare(args, workspace):
    station_mode(args.station)
    workspace = Path(workspace).absolute()
    require(workspace == workspace.resolve() and workspace.is_dir(), 'explicit workspace must be a real non-linked directory')
    require(re.fullmatch('[a-z0-9][a-z0-9_-]{0,63}', args.profile) is not None
            and type(args.pixel_controls) is bool and 240 <= args.timeout <= 900 and args.expected_jar_sha256 == PRODUCTION_SHA256,
            'safe fresh profile, bounded timeout and exact frozen P24 required')
    require(not any(os.environ.get(k) for k in ('JAVA_TOOL_OPTIONS', '_JAVA_OPTIONS', 'JDK_JAVA_OPTIONS', 'CLASSPATH')),
            'inherited Java injection is forbidden')
    require(not args.pixel_controls or importlib.util.find_spec('PIL') is not None,
            'optional original-PNG measurement requires an explicitly installed Pillow decoder')
    pinned = {}
    recipe_path = pinned_file({'path': args.recipe, 'sha256': args.expected_recipe_sha256}, pinned, root=workspace / 'build')
    recipe = read_json(recipe_path)
    require(set(recipe) == {'schemaVersion', 'policy', 'workspace', 'baseSpec', 'referenceProject',
                'baseDli', 'baseArgfile', 'dependencies', 'additionalInputs', 'java', 'videoEncoder',
                'qaManifest', 'productionClassSha256', 'station'} and recipe['schemaVersion'] == 1
            and type(recipe['schemaVersion']) is int and recipe['policy'] == POLICY
            and checked_path(recipe['workspace'], file=False) == workspace
            and args.station in {'land', 'ocean'} and recipe['station'] == args.station,
            'new ordinary SAT-only recipe/workspace is incomplete')
    require(recipe['baseSpec']['sha256'] == BASE_SPEC_SHA256, 'original V6 ordinary spec pin differs')
    spec_path = pinned_file(recipe['baseSpec'], pinned, root=workspace / 'build')
    spec = read_json(spec_path)
    reference = checked_path(recipe['referenceProject'], root=workspace / 'build', file=False)
    require(set(spec) == {'jvmArgs', 'classpath', 'mainClass', 'args', 'workingDirectory'}
            and spec['mainClass'] == 'net.fabricmc.devlaunchinjector.Main' and spec['args'] == []
            and Path(spec['workingDirectory']).resolve().is_relative_to(reference / 'build/run'), 'ordinary development spec differs')
    dependencies, removed = dependency_closure(spec['classpath'].split(os.pathsep), reference)
    require(isinstance(recipe['dependencies'], list)
            and [str(pinned_file(r, pinned)) for r in recipe['dependencies']] == dependencies,
            'ordered external dependency closure changed')
    mods = {}; nested_hashes = set()
    for value in dependencies:
        nested_hashes.update(declared_nested_hashes(value))
        mod = mod_metadata(value)
        if mod:
            require(mod['id'] not in FORBIDDEN_MODS and mod['id'] not in mods,
                    'old Overhead/QA/control, shader or LOD archive remains in external closure')
            mods[mod['id']] = mod.get('version')
    for prefix, expected in (('minecraft-clientOnly-', CLIENT_SHA256), ('minecraft-common-', COMMON_SHA256)):
        candidates = [p for p in dependencies if Path(p).name.startswith(prefix)]
        require(len(candidates) == 1 and pinned[candidates[0]] == expected, 'original raw Minecraft archive changed')
    production = pinned_file({'path': args.jar, 'sha256': PRODUCTION_SHA256}, pinned, root=workspace / 'build')
    require(production.stat().st_size == 746123 and mod_metadata(production).get('id') == 'overhead',
            'selected P24 production archive identity differs')
    with zipfile.ZipFile(production) as z:
        names = z.namelist()
        actual = {n: hashlib.sha256(z.read(n)).hexdigest() for n in names if n.startswith('dev/overhead/') and n.endswith('.class')}
        require(len(names) == len(set(names)) and len(actual) == 196
                and actual == recipe['productionClassSha256'] and not any(n.startswith('dev/overhead/qa/') for n in names),
                'selected production class inventory or QA exclusion differs')
    manifest_path = pinned_file(recipe['qaManifest'], pinned, root=workspace / 'build')
    qa, qa_jar, source = satellite_qa_contract(manifest_path, pinned, workspace)
    java = pinned_file(recipe['java'], pinned)
    encoder = pinned_file(recipe['videoEncoder'], pinned)
    require(checked_path(args.java) == java and checked_path(args.video_encoder) == encoder, 'explicit Java/encoder pin differs')
    dli_path = pinned_file(recipe['baseDli'], pinned, root=reference)
    argfile = pinned_file(recipe['baseArgfile'], pinned, root=reference)
    original_configs = [v.partition('=')[2].replace('@@0020', ' ').replace('@@0040', '@')
                        for v in spec['jvmArgs'] if v.startswith('-Dfabric.dli.config=')]
    require(original_configs == [str(dli_path)] and [v[1:] for v in spec['jvmArgs'] if v.startswith('@')] == [str(argfile)],
            'ordinary immutable DLI/argfile source differs')
    for r in recipe['additionalInputs']: pinned_file(r, pinned)
    controller_sources = verify_controller_closure(pinned)
    dli = rewrite_station_dli(dli_path.read_text('utf-8'), reference, dependencies, production, qa_jar, pinned)
    target = checked_path(workspace / 'build/controlled-satellite-ground-v2' / args.profile, root=workspace / 'build', file=False)
    require(not target.exists(), 'profile exists; earlier evidence/worlds are never overwritten')
    private, game, evidence = target / 'launch', target / 'game', target / 'evidence'
    properties = {'fabric.client.gametest': '', 'fabric.client.gametest.testModResourcesPath': str(source / 'resources'),
        'fabric.dli.config': str(private / 'launch.cfg').replace('@', '@@0040').replace(' ', '@@0020'),
        'fabric.dli.env': 'client', 'fabric.dli.main': 'net.fabricmc.loader.impl.launch.knot.KnotClient',
        'overhead.qa.satellites': 'true', 'overhead.qa.satelliteGround': 'true',
        'overhead.qa.satelliteStation': args.station, 'overhead.qa.satellitePixelControls': str(args.pixel_controls).lower(),
        'overhead.qa.profile': args.profile, 'overhead.qa.output': str(evidence),
        'overhead.qa.videoEncoder': str(encoder), 'overhead.qa.evidenceJar': str(production),
        'overhead.qa.satelliteQaManifest': str(manifest_path), 'overhead.qa.harnessSourceRoot': str(source),
        'overhead.qa.backend': 'OPENGL'}
    properties.update({'overhead.qa.' + k: 'false' for k in LEGACY_FLAGS})
    jvm = []
    for value in spec['jvmArgs']:
        require(isinstance(value, str) and '\n' not in value and '\r' not in value, 'invalid source JVM option')
        if value.startswith(('@', '-Dfabric.', '-Doverhead.')): continue
        require(value in SAFE_JVM_OPTIONS and value not in jvm, 'unrecognized/duplicate source JVM option')
        jvm.append(value)
    jvm.extend('-D' + k + ('=' + v if v else '') for k, v in properties.items())
    classpath = [*dependencies, str(production), str(qa_jar)]
    require(len(set(classpath)) == len(classpath), 'duplicate selected production/QA archive')
    command = [str(java), *jvm, '@' + str(private / 'classpath.args'), spec['mainClass'],
        '--username', 'Player0', '--accessToken', '0', '--uuid', '00000000-0000-0000-0000-000000000000',
        '--version', 'Fabric', '--gameDir', str(game), '--graphicsBackend', 'OPENGL', '--width', '1920', '--height', '1080']
    require(os.name != 'nt' or len(subprocess.list2cmdline(command)) < 32767, 'command exceeds native platform limit')
    audit = {'schemaVersion': 1, 'policy': POLICY, 'profile': args.profile, 'stationMode': args.station,
        'productionJarSha256': PRODUCTION_SHA256, 'productionClassSha256': actual,
        'qaJarSha256': qa['qaJar']['sha256'], 'qaSourceSha256': qa['sourceSha256'], 'qaClassSha256': qa['classSha256'],
        'qaSourceFiles': len(qa['sourceFiles']), 'qaRuntimeClasses': len(qa['classFiles']),
        'baseSpecSha256': BASE_SPEC_SHA256, 'baseLiteralClasspathEntries': 143,
        'removedOutputEntries': len(removed), 'externalDependencyEntries': len(dependencies),
        'totalClasspathEntries': len(classpath), 'externalArchiveSha256': [pinned[p] for p in dependencies],
        'nestedArchiveSha256': sorted(nested_hashes), 'expectedExternalVersions': mods,
        'pixelControlsRequested': args.pixel_controls, 'settingsFilesCopied': False,
        'controllerSourceSha256': tree(controller_sources), 'controllerSourceFiles': controller_sources,
        'oldFrozenReferencesModified': False, 'performanceAcceptance': False, 'gpuCompletionClaimed': False,
        'commandSha256': hashlib.sha256(json.dumps(command, separators=(',', ':')).encode()).hexdigest()}
    for p in (private, game, evidence): p.mkdir(parents=True, exist_ok=False)
    (private / 'launch.cfg').write_text(dli, 'utf-8', newline='\n')
    (private / 'classpath.args').write_text('-classpath\n' + json.dumps(os.pathsep.join(classpath)) + '\n', 'utf-8')
    (private / 'launch-audit.json').write_text(json.dumps(audit, indent=2) + '\n', 'utf-8')
    for name in ('launch.cfg', 'classpath.args', 'launch-audit.json'): pinned[str(private / name)] = digest(private / name)
    return LaunchPlan(command, game, evidence, private, pinned, audit)


def execute(plan, timeout):
    verify_station_launch(plan)
    require(verify_controller_closure(plan.pinned) == plan.audit['controllerSourceFiles'],
            'runtime controller/helper closure differs from its prepared audit')
    verify_inputs(plan)
    require(not (plan.private / 'outcome.json').exists() and not (plan.private / 'console.log').exists(),
            'a prepared process may be executed only once')
    owner = ProcessOwner(); code = None; forced = False; descendants = False
    timed_out = False; interrupted = False; start_failure = None; started = time.monotonic()
    try:
        with (plan.private / 'console.log').open('x', encoding='utf-8') as log:
            try:
                process = owner.start(plan.command, cwd=plan.game, stdout=log, stderr=subprocess.STDOUT)
                try: code = process.wait(timeout=timeout)
                except subprocess.TimeoutExpired: timed_out = True; forced = owner.stop()
                except KeyboardInterrupt: interrupted = True; forced = owner.stop()
            except OSError as error: start_failure = type(error).__name__
    finally:
        descendants = owner.close()
    clean = code == 0 and not (forced or descendants or timed_out or interrupted or start_failure)
    result = {'profile': plan.audit['profile'], 'exitCode': code, 'forcedTermination': forced or descendants,
        'elapsedSeconds': time.monotonic() - started, 'processLifecycleClean': clean,
        'renderEvidenceValid': False, 'visualAcceptance': False, 'performanceAcceptance': False,
        'shaderCompatibilityAcceptance': False, 'lodCompatibilityAcceptance': False, 'gpuCompletionClaimed': False}
    try:
        verify_inputs(plan)
        report = read_json(plan.evidence / 'satellite-natural-report.json', limit=32 * 1024 * 1024)
        observed = validate_satellite_report(report, plan.evidence, expected=plan.audit)
        result.update(observed)
        result['renderEvidenceValid'] = True
        require(clean, 'capture evidence exists but process lifecycle did not exit cleanly')
        if observed.get('postFootagePixelControlsCaptured'):
            pixels = measure_satellite_pixels(report, plan.evidence)
            with (plan.evidence / 'satellite-pixel-comparison.json').open('x', encoding='utf-8') as output:
                json.dump(pixels, output, indent=2); output.write('\n')
            result['actualLightPixelsMeasured'] = True
            result['stableChangedPixels'] = pixels['stableChangedPixels']
            result['offDriftPixels'] = pixels['offDriftPixels']
        result['status'] = STATUS
    except (OSError, ValueError, KeyError, TypeError, zipfile.BadZipFile) as error:
        result['status'] = ('process_start_failed' if start_failure else 'interrupted' if interrupted else
            'timed_out' if timed_out else 'process_lifecycle_failed' if not clean else 'evidence_missing_or_invalid')
        result['validationFailureType'] = type(error).__name__
    (plan.private / 'outcome.json').write_text(json.dumps(result, indent=2) + '\n', 'utf-8')
    return result


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    for name in ('workspace', 'recipe', 'jar', 'java', 'video-encoder'):
        parser.add_argument('--' + name, type=Path, required=True)
    for name in ('expected-recipe-sha256', 'expected-jar-sha256', 'profile'):
        parser.add_argument('--' + name, required=True)
    parser.add_argument('--timeout', type=int, default=600)
    parser.add_argument('--station', choices=('land', 'ocean'), required=True)
    parser.add_argument('--pixel-controls', action='store_true')
    parser.add_argument('--dry-run', action='store_true')
    args = parser.parse_args(); plan = prepare(args, args.workspace)
    if args.dry_run:
        print(json.dumps({**plan.audit, 'status': 'prepared_only_no_launch'})); return 0
    result = execute(plan, args.timeout); print(json.dumps(result))
    return 0 if result['status'] == STATUS else 1


if __name__ == '__main__':
    raise SystemExit(main())
