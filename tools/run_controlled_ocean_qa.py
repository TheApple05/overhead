"""Run an explicitly prepared development ocean test with one verified production JAR swap."""
from __future__ import annotations

import argparse
from dataclasses import dataclass
import hashlib
import json
import os
from pathlib import Path
import re
import shlex
import shutil
import subprocess
import sys
import time
import zipfile
from controlled_process import ProcessOwner
from compare_ocean_performance import BENCHMARK_SCENE_MODE, SIMULATION_CAMERA_POLICY
from early_ocean_detail_probe import DETAIL_PROBE_MODE, DETAIL_PROBE_STATUS, validate_detail_probe_report
from early_ocean_readiness import TERRAIN_READINESS_POLICY, validate_report_readiness
from early_cloud_publication import CLOUD_PUBLICATION_JAR_SHA256, validate_cloud_publication_report
from early_surface_material_probe import SURFACE_PROBE_JAR_SHA256, validate_surface_material_probe_report
from early_logical_prefix import PROPERTY as LOGICAL_PREFIX_PROPERTY, verify_logical_prefix_harness, validate_logical_prefix_report
from early_scene_reset import PROPERTY as SCENE_RESET_PROPERTY, V4 as SCENE_RESET_V4, verify_scene_reset_v4_harness, validate_scene_reset_report
from early_ocean_stage_probe import (PROPERTY as OCEAN_STAGE_PROPERTY, POLICY as OCEAN_STAGE_POLICY,
    selection as select_ocean_stage_probe, verify_harness as verify_ocean_stage_harness,
    reference_receipt as ocean_stage_reference_receipt, source_audit as ocean_stage_source_audit,
    validate_report as validate_ocean_stage_report)


class ControlledLaunchError(ValueError):
    pass


DEVELOPMENT_UUID = '00000000-0000-0000-0000-000000000000'
PRODUCTION_OUTPUTS = ('build/classes/java/main', 'build/classes/java/client',
                      'build/resources/main', 'build/resources/client')
CONTROL_OUTPUTS = ('build/classes/java/compatControl', 'build/resources/compatControl')
AUTH_NAMES = {'accounts.json', 'launcher_accounts.json', 'launcher_profiles.json',
              'credentials.json', 'auth.json', 'tokens.json', '.netrc'}
CONTROLLED_ARGS = {'--username', '--accessToken', '--uuid', '--version', '--gameDir',
                   '--graphicsBackend', '--width', '--height'}
SAFE_REPORTS = {
    'footage': 'footage_only_coverage_pass_visual_review_required',
    'allocation': 'allocation_and_cpu_diagnostic_completed_no_performance_acceptance',
    'timing': 'timing_only_windows_valid_comparative_review_required',
    'pixels': 'early_integrated_pixel_controls_completed_visual_review_required',
    'detail-probe': DETAIL_PROBE_STATUS,
}
FABRIC_JVM_PROPERTIES = {'fabric.client.gametest', 'fabric.client.gametest.testModResourcesPath',
                         'fabric.dli.config', 'fabric.dli.env', 'fabric.dli.main'}
DLI_PROPERTIES = {'fabric.development', 'fabric.classPathGroups', 'fabric.gameJarPath',
                  'fabric.gameJarPath.client', 'fabric.defaultModDistributionNamespace',
                  'fabric.defaultMixinRemapType', 'log4j.configurationFile', 'log4j2.formatMsgNoLookups'}
MAX_INPUT_BYTES = 2_000_000
# Four bounded completed-frame ledgers are much larger than a launch recipe.
# Only final timing/probe reports receive this limit; inputs keep their small bound.
MAX_TIMING_REPORT_BYTES = 128 * 1024 * 1024


def digest(path: Path) -> str:
    with path.open('rb') as stream:
        return hashlib.file_digest(stream, 'sha256').hexdigest()


def reject_auth_file(path: Path) -> None:
    if path.name.lower() in AUTH_NAMES or re.search(r'(?i)(?:account|credential|token|password|auth)[_.-]', path.name):
        raise ControlledLaunchError('Authentication files are not launch inputs')


def read_input(path: Path, *, max_bytes: int = MAX_INPUT_BYTES) -> str:
    reject_auth_file(path)
    for part in (path.absolute(), *path.absolute().parents):
        if part.is_symlink() or (hasattr(part, 'is_junction') and part.is_junction()):
            raise ControlledLaunchError('Launch inputs cannot traverse links')
    reject_auth_file(path.resolve())
    if not path.is_file() or path.stat().st_size > max_bytes:
        raise ControlledLaunchError('A required bounded launch input is unavailable')
    return path.read_text('utf-8-sig')


def scoped(path: Path, base: Path) -> Path:
    if base.resolve() != base.absolute():
        raise ControlledLaunchError('Disposable root cannot traverse links')
    for part in (path, *path.parents):
        if part == base:
            break
        if part.is_symlink() or (hasattr(part, 'is_junction') and part.is_junction()):
            raise ControlledLaunchError('Disposable launch paths cannot traverse links')
    resolved = path.resolve()
    if not resolved.is_relative_to(base.resolve()) or resolved == base.resolve():
        raise ControlledLaunchError('Launch path is outside its disposable project boundary')
    return resolved


def key(path: Path) -> str:
    return os.path.normcase(str(path.resolve()))


def development_args(values: list[str], disposable_roots: tuple[Path, ...]) -> list[str]:
    if not isinstance(values, list) or not all(isinstance(x, str) for x in values) or len(values) % 2:
        raise ControlledLaunchError('Only explicit development argument/value pairs are supported')
    retained = []
    seen = set()
    for flag, value in zip(values[::2], values[1::2]):
        if flag in seen:
            raise ControlledLaunchError('Duplicate development arguments are ambiguous')
        seen.add(flag)
        if flag == '--username' and value != 'Player0':
            raise ControlledLaunchError('Only the Player0 development identity is permitted')
        if flag == '--accessToken' and value != '0':
            raise ControlledLaunchError('Only the zero development access token is permitted')
        if flag == '--uuid' and value != DEVELOPMENT_UUID:
            raise ControlledLaunchError('Only the fixed development UUID is permitted')
        if flag == '--version' and value != 'Fabric':
            raise ControlledLaunchError('The launch must use the Fabric development version')
        if flag == '--gameDir':
            candidate = Path(value)
            if not candidate.is_absolute() or not any(p.resolve() == p.absolute() and candidate.resolve().is_relative_to(p) for p in disposable_roots):
                raise ControlledLaunchError('Personal game directories are not permitted')
        if flag not in CONTROLLED_ARGS | {'--assetsDir', '--assetIndex'}:
            raise ControlledLaunchError('Unsupported application argument; authentication and network launches are forbidden')
        if flag in {'--assetsDir', '--assetIndex'}:
            retained += [flag, value]
    return retained


def swap_classpath(entries: list[str], reference: Path, jar: Path) -> list[str]:
    production = {key(reference / relative) for relative in PRODUCTION_OUTPUTS}
    if any(entries.count(value) != 1 for value in entries):
        raise ControlledLaunchError('Duplicate classpath entries are not supported')
    matches = [key(Path(value)) for value in entries if key(Path(value)) in production]
    if len(matches) != 4 or set(matches) != production:
        raise ControlledLaunchError('The reference classpath must contain exactly four production output entries')
    replacement, inserted = [], False
    for value in entries:
        path = Path(value)
        if not path.is_absolute() or not path.exists() or '*' in value or '\n' in value:
            raise ControlledLaunchError('Classpath entries must be existing explicit absolute paths')
        if key(path) in production:
            if not inserted:
                replacement.append(str(jar)); inserted = True
        else:
            reject_auth_file(path)
            if path.is_file():
                if path.suffix.lower() != '.jar':
                    raise ControlledLaunchError('Unexpected classpath file type')
                with zipfile.ZipFile(path) as archive:
                    if 'fabric.mod.json' in archive.namelist():
                        if json.loads(archive.read('fabric.mod.json'))['id'] == 'overhead':
                            raise ControlledLaunchError('An additional production Overhead JAR is already on the reference classpath')
            replacement.append(value)
    return replacement


def rewrite_dli(text: str, reference: Path, jar: Path, disposable_roots: tuple[Path, ...], entries: list[str]) -> str:
    sections: dict[str, list[str]] = {}
    section = None
    for line in text.splitlines():
        if not line.strip():
            continue
        if not line[0].isspace():
            if line not in {'commonProperties', 'clientProperties', 'commonArgs', 'clientArgs'} or line in sections:
                raise ControlledLaunchError('Unsupported or duplicate DLI section')
            section = line; sections[section] = []
        elif section is None:
            raise ControlledLaunchError('Invalid DLI structure')
        else:
            sections[section].append(line.strip())
    production = {key(reference / relative) for relative in PRODUCTION_OUTPUTS}
    control = {key(scoped(reference / relative, reference)) for relative in CONTROL_OUTPUTS}
    input_keys = {key(Path(value)) for value in entries}
    input_jars = {key(Path(value)) for value in entries if Path(value).is_file() and Path(value).suffix.lower() == '.jar'}
    changed = 0
    pruned_control = False
    development = False
    for section, lines in sections.items():
        if section.endswith('Args'):
            sections[section] = development_args(lines, disposable_roots)
            continue
        for index, line in enumerate(lines):
            name, separator, value = line.partition('=')
            if not separator or re.search(r'(?i)token|password|auth|session|uuid|credential|client.?id|xuid|username', name):
                raise ControlledLaunchError('DLI contains an unsupported identity or property')
            if name not in DLI_PROPERTIES:
                raise ControlledLaunchError('DLI contains a property outside the supported controlled client contract')
            if name in {'fabric.gameJarPath', 'fabric.gameJarPath.client'}:
                if not value or any(not Path(part).is_absolute() or key(Path(part)) not in input_jars for part in value.split(os.pathsep)):
                    raise ControlledLaunchError('DLI Minecraft JAR overrides must belong to the preserved explicit classpath')
            if name == 'log4j.configurationFile':
                config = scoped(Path(value), reference)
                if config.suffix.lower() != '.xml':
                    raise ControlledLaunchError('DLI logging configuration must be a bounded reference XML file')
                read_input(config)
            if name == 'fabric.development':
                development = value == 'true'
            if name != 'fabric.classPathGroups':
                continue
            groups = []
            for group in value.split(os.pathsep * 2):
                parts = group.split(os.pathsep)
                members = {key(Path(x)) for x in parts if x}
                if members & control:
                    # Loom writes all registered mod groups into its shared DLI file.
                    # Only this exact independent, absent two-output group is unrelated
                    # to an ocean run. Never discard a mixed or partially active group.
                    if len(parts) != 2 or members != control or members & input_keys or pruned_control:
                        raise ControlledLaunchError('The independent control DLI group must be exact and wholly absent from the execution classpath')
                    pruned_control = True
                    continue
                if not members <= input_keys:
                    raise ControlledLaunchError('DLI classpath groups contain paths outside the explicit classpath')
                if members & production:
                    if members != production:
                        raise ControlledLaunchError('The production DLI group also contains non-production entries')
                    group = str(jar); changed += 1
                groups.append(group)
            lines[index] = name + '=' + (os.pathsep * 2).join(groups)
    if changed != 1 or not development:
        raise ControlledLaunchError('DLI requires one exact production group and development mode')
    return ''.join(name + '\n' + ''.join('\t' + value + '\n' for value in values) for name, values in sections.items())


def verify_qa_resources(reference: Path, entries: list[str]) -> None:
    source = reference / 'src/gametest/resources'
    runtime = reference / 'build/resources/gametest'
    if sum(key(Path(p)) == key(runtime) for p in entries) != 1:
        raise ControlledLaunchError('The reference must use its processed gametest resources')
    metadata = []
    for base in (source, runtime):
        value = json.loads(read_input(base / 'fabric.mod.json'))
        if value.get('id') != 'overhead-qa':
            raise ControlledLaunchError('The selected resource metadata is not the QA module')
        value.pop('version', None)
        metadata.append(value)
    if metadata[0] != metadata[1]:
        raise ControlledLaunchError('QA source/runtime mod metadata differs; prepare the reference with gametestClasses')
    for item in metadata[0].get('mixins', []):
        name = item if isinstance(item, str) else item['config']
        if not isinstance(name, str) or Path(name).is_absolute() or any(part in ('..', '') for part in name.split('/')) or '\\' in name or ':' in name:
            raise ControlledLaunchError('QA mixin metadata contains an invalid relative path')
        if json.loads(read_input(source / name)) != json.loads(read_input(runtime / name)):
            raise ControlledLaunchError('QA source/runtime mixin configuration differs; run gametestClasses, not only compileGametestJava')


@dataclass(frozen=True)
class LaunchPlan:
    command: list[str]
    game: Path
    output: Path
    private: Path
    jar: Path
    audit: dict


def prepare(args, workspace: Path) -> LaunchPlan:
    workspace = workspace.resolve(); reference = args.reference_project.resolve(); jar = args.jar.resolve()
    cloud_publication_stages = getattr(args, 'cloud_publication_stages', False)
    surface_material_probe = getattr(args, 'surface_material_probe', False)
    logical_prefix_observation = getattr(args, 'logical_prefix_observation', False)
    scene_reset_v4 = getattr(args, 'scene_reset_v4', False)
    ocean_stage_probe = getattr(args, 'ocean_stage_probe', False)
    stage_reference = getattr(args, 'ocean_stage_reference_report', None)
    stage_reference_sha = getattr(args, 'expected_ocean_stage_reference_sha256', None)
    select_ocean_stage_probe(ocean_stage_probe, mode=args.mode, logical=logical_prefix_observation,
        reset=scene_reset_v4, cloud=cloud_publication_stages, surface=surface_material_probe,
        production=args.expected_jar_sha256, reference=stage_reference, reference_sha=stage_reference_sha)
    if type(scene_reset_v4) is not bool or scene_reset_v4 and args.mode not in ('timing', 'allocation', 'detail-probe'):
        raise ControlledLaunchError('Scene reset v4 requires explicit timing/allocation/detail-probe selection')
    if type(logical_prefix_observation) is not bool or logical_prefix_observation and (
            args.mode not in ('timing', 'allocation') or cloud_publication_stages or surface_material_probe):
        raise ControlledLaunchError('Logical prefix observation requires explicit timing/allocation mode without another component probe')
    if type(surface_material_probe) is not bool:
        raise ControlledLaunchError('Surface material probe requires an explicit boolean selection')
    if surface_material_probe and (args.mode != 'pixels' or cloud_publication_stages
            or args.expected_jar_sha256 != SURFACE_PROBE_JAR_SHA256):
        raise ControlledLaunchError('Surface material probe requires pixels mode and the exact verified P15 JAR')
    if type(cloud_publication_stages) is not bool:
        raise ControlledLaunchError('Cloud publication stages require an explicit boolean selection')
    if cloud_publication_stages and (args.mode != 'allocation'
            or args.expected_jar_sha256 != CLOUD_PUBLICATION_JAR_SHA256):
        raise ControlledLaunchError('Cloud publication stages require allocation mode and the exact verified P15 JAR')
    reject_auth_file(jar)
    if jar.suffix.lower() != '.jar':
        raise ControlledLaunchError('The production input must be a JAR')
    if not re.fullmatch(r'[a-z0-9][a-z0-9_-]{0,63}', args.profile):
        raise ControlledLaunchError('Profile must be a short lowercase filesystem-safe label')
    if not re.fullmatch('[0-9a-f]{64}', args.expected_jar_sha256) or digest(jar) != args.expected_jar_sha256:
        raise ControlledLaunchError('The selected production JAR hash does not match')
    with zipfile.ZipFile(jar) as archive:
        if json.loads(archive.read('fabric.mod.json')).get('id') != 'overhead':
            raise ControlledLaunchError('The selected JAR is not Overhead')
    spec = json.loads(read_input(args.launch_spec))
    if set(spec) != {'jvmArgs', 'classpath', 'mainClass', 'args', 'workingDirectory'} or spec['mainClass'] != 'net.fabricmc.devlaunchinjector.Main':
        raise ControlledLaunchError('Expected a local Loom client launch spec with explicit classpath/JVM arguments')
    roots = (reference / 'build/run', workspace / 'build/controlled-ocean')
    original_game = Path(spec['workingDirectory'])
    if not original_game.is_absolute() or not any(p.resolve() == p.absolute() and original_game.resolve().is_relative_to(p) for p in roots):
        raise ControlledLaunchError('The launch spec names a personal game directory')
    app = development_args(spec['args'], roots)
    entries = spec['classpath'].split(os.pathsep)
    classpath = swap_classpath(entries, reference, jar)
    verify_qa_resources(reference, entries)
    logical_prefix_harness = verify_logical_prefix_harness(reference, entries) if logical_prefix_observation else None
    scene_reset_harness = verify_scene_reset_v4_harness(reference, entries, jar) if scene_reset_v4 else None
    stage_harness = verify_ocean_stage_harness(reference, entries, jar) if ocean_stage_probe else None
    stage_source = None
    if ocean_stage_probe:
        read_input(stage_reference)  # Same bounded, no-link local input policy as every launch input.
        stage_source_bytes = stage_reference.read_bytes()
        if hashlib.sha256(stage_source_bytes).hexdigest() != stage_reference_sha:
            raise ControlledLaunchError('The pinned prior P22 V6 allocation report differs')
        stage_source = ocean_stage_reference_receipt(json.loads(stage_source_bytes), stage_reference_sha)
        if scene_reset_harness.get('expectedSceneResetVariant') != 'legacy-eight-finals-v1':
            raise ControlledLaunchError('The coarse P22 probe requires the known legacy-eight selected production shape')
    run = scoped(workspace / 'build/controlled-ocean' / args.profile, workspace / 'build')
    if run.exists():
        raise ControlledLaunchError('The profile already exists; use a new label to preserve previous evidence/worlds')
    private, game, output = run / 'launch', run / 'game', run / 'evidence'
    java = args.java or shutil.which('java')
    java = Path(java).resolve() if java else None
    if not java or not Path(java).is_file():
        raise ControlledLaunchError('Select an existing Java 25 executable with --java or PATH')
    reject_auth_file(Path(java))
    if args.mode in ('footage', 'pixels') and (args.video_encoder is None or not args.video_encoder.is_file()):
        raise ControlledLaunchError('Footage requires an explicit local --video-encoder executable')
    if args.video_encoder is not None:
        reject_auth_file(args.video_encoder.resolve())
    properties = {'overhead.qa.profile': args.profile, 'overhead.qa.output': str(output),
                  'overhead.qa.livingOcean': 'true', 'overhead.qa.earlyOcean': 'true',
                  'overhead.qa.earlyOceanFootageOnly': str(args.mode in ('footage', 'pixels')).lower(),
                  'overhead.qa.earlyOceanPixelControls': str(args.mode == 'pixels').lower(),
                  'overhead.qa.earlyOceanAllocationOnly': str(args.mode == 'allocation').lower(),
                  'overhead.qa.earlyOceanTimingOnly': str(args.mode in ('timing', 'detail-probe')).lower(),
                  'overhead.qa.earlyOceanDetailProbe': str(args.mode == 'detail-probe').lower(),
                  'overhead.qa.cloudPublicationStages': str(cloud_publication_stages).lower(),
                  'overhead.qa.surfaceMaterialProbe': str(surface_material_probe).lower(),
                  'overhead.qa.earlyOceanRepeats': '1', 'overhead.qa.uncapped': str(args.mode not in ('footage', 'pixels')).lower(),
                  'overhead.qa.interactionsOnly': 'true', 'overhead.qa.evidenceJar': str(jar),
                  'overhead.qa.videoEncoder': str(args.video_encoder.resolve()) if args.mode in ('footage', 'pixels') else '',
                  'overhead.qa.backend': 'OPENGL', 'fabric.dli.config': str(private / 'launch.cfg').replace('@', '@@0040').replace(' ', '@@0020')}
    if logical_prefix_observation:
        properties[LOGICAL_PREFIX_PROPERTY] = 'true'
    if scene_reset_v4:
        properties[SCENE_RESET_PROPERTY] = 'true'
    if ocean_stage_probe:
        properties[OCEAN_STAGE_PROPERTY] = 'true'
    jvm, seen, original_config = [], set(), None
    for value in spec['jvmArgs']:
        if not isinstance(value, str) or '\n' in value or '\r' in value:
            raise ControlledLaunchError('Invalid JVM argument')
        if value.startswith('@'):
            path = scoped(Path(value[1:]), reference)
            tokens = shlex.split(read_input(path))
            # A frozen spec can deliberately point at relocated immutable dependencies while
            # Loom's original argfile still names its build-time paths. Only its option shape
            # is relevant: the explicit spec classpath is independently checked and replaces it.
            if len(tokens) != 2 or tokens[0] != '-classpath' or not tokens[1]:
                raise ControlledLaunchError('Only the reference classpath argument file may be replaced')
            continue
        if value.startswith(('-javaagent', '-agent', '-Xrun', '-XX:On', '-cp', '-classpath', '--class-path', '-jar', '--module', '-m')):
            raise ControlledLaunchError('External agents, commands and alternate classpaths are not permitted')
        if value.startswith('-D'):
            name, _, content = value[2:].partition('=')
            if name in seen or re.search(r'(?i)token|password|auth|session|uuid|credential|client.?id|xuid|username', name):
                raise ControlledLaunchError('Duplicate or authentication JVM property')
            seen.add(name)
            if name == LOGICAL_PREFIX_PROPERTY and not logical_prefix_observation:
                raise ControlledLaunchError('An inherited logical prefix property requires its explicit controller option')
            if name == SCENE_RESET_PROPERTY and not scene_reset_v4:
                raise ControlledLaunchError('An inherited scene reset v4 property requires its explicit controller option')
            if name == OCEAN_STAGE_PROPERTY and not ocean_stage_probe:
                raise ControlledLaunchError('An inherited ocean stage property requires its explicit controller option')
            if not (name.startswith(('fabric.', 'overhead.')) or name in {'file.encoding', 'user.country', 'user.language', 'user.variant'}):
                raise ControlledLaunchError('Unsupported JVM property for this development client contract')
            if name.startswith('fabric.') and name not in FABRIC_JVM_PROPERTIES:
                raise ControlledLaunchError('Alternate Fabric loading routes are not permitted')
            if name == 'fabric.client.gametest.testModResourcesPath' and key(Path(content)) != key(reference / 'src/gametest/resources'):
                raise ControlledLaunchError('Gametest source resources must belong to the reference project')
            if name == 'fabric.dli.config':
                original_config = Path(re.sub(r'@@([0-9a-fA-F]{4})', lambda m: chr(int(m[1], 16)), content))
            if name in properties:
                value = '-D' + name + '=' + properties[name]
        elif not value.startswith('@') and not re.fullmatch(
                r'-Xm[sx][0-9]+[mMgG]|-XX:StackShadowPages=[0-9]+|--sun-misc-unsafe-memory-access=allow|--enable-native-access=ALL-UNNAMED', value):
            raise ControlledLaunchError('Unsupported JVM option for the controlled reference runtime')
        jvm.append(value)
    if original_config is None or '-Dfabric.dli.env=client' not in jvm or '-Dfabric.client.gametest' not in jvm or '-Dfabric.dli.main=net.fabricmc.loader.impl.launch.knot.KnotClient' not in jvm:
        raise ControlledLaunchError('The spec must select the development client gametest entry point')
    config = rewrite_dli(read_input(original_config), reference, jar, roots, entries)
    jvm += ['-D' + name + '=' + value for name, value in properties.items() if name not in seen]
    for path in (private, game, output):
        path.mkdir(parents=True, exist_ok=False)
    if logical_prefix_observation:
        (private / 'logical-prefix-reference.json').write_text(json.dumps({'reference': str(reference), 'entries': entries}, indent=2) + '\n', 'utf-8')
    if scene_reset_v4:
        (private / 'scene-reset-v4-reference.json').write_text(json.dumps({'reference': str(reference), 'entries': entries}, indent=2) + '\n', 'utf-8')
    if ocean_stage_probe:
        (private / 'ocean-stage-reference.json').write_text(json.dumps({'reference': str(reference), 'entries': entries}, indent=2) + '\n', 'utf-8')
        (private / 'ocean-stage-prior-report.json').write_bytes(stage_source_bytes)
    (private / 'launch.cfg').write_text(config, 'utf-8', newline='\n')
    cp = os.pathsep.join(classpath).replace('\\', '\\\\').replace('"', '\\"')
    (private / 'classpath.args').write_text('-classpath\n"' + cp + '"\n', 'utf-8', newline='\n')
    command = [str(Path(java).resolve()), *jvm, '@' + str(private / 'classpath.args'), spec['mainClass'], *app,
               '--username', 'Player0', '--accessToken', '0', '--uuid', DEVELOPMENT_UUID, '--version', 'Fabric',
               '--gameDir', str(game), '--graphicsBackend', 'OPENGL', '--width', '1920', '--height', '1080']
    if os.name == 'nt' and len(subprocess.list2cmdline(command)) >= 32767:
        raise ControlledLaunchError('The private launch command exceeds the platform limit')
    audit = {'profile': args.profile, 'mode': args.mode, 'productionJarSha256': args.expected_jar_sha256,
             'sourceSpecSha256': digest(args.launch_spec), 'sourceDliSha256': digest(original_config),
             'javaExecutableSha256': digest(Path(java)), 'dependencyAndQaClasspathEntriesUnchanged': len(entries) - 4,
             'productionEntriesReplaced': 4, 'qaSourceRuntimeResourcesMatched': True, 'preparedOnly': True}
    audit['requestedCloudPublicationStages'] = cloud_publication_stages
    audit['requestedSurfaceMaterialProbe'] = surface_material_probe
    if logical_prefix_observation:
        audit['requestedLogicalPrefixObservation'] = True
        audit['logicalPrefixHarness'] = logical_prefix_harness
    if scene_reset_v4:
        audit['requestedSceneResetV4'] = True
        audit['requestedSceneResetMode'] = SCENE_RESET_V4
        audit['sceneResetHarness'] = scene_reset_harness
    if ocean_stage_probe:
        audit['requestedOceanStageProbe'] = True
        audit['requestedOceanStagePolicy'] = OCEAN_STAGE_POLICY
        audit['oceanStageHarness'] = stage_harness
        audit['oceanStagePriorReport'] = stage_source
    if args.mode in ('timing', 'allocation'):
        audit['requestedSourceSceneWarmupMode'] = SCENE_RESET_V4 if scene_reset_v4 else BENCHMARK_SCENE_MODE
        audit['requestedSimulationCameraPolicy'] = SIMULATION_CAMERA_POLICY
        audit['requestedTerrainReadinessPolicy'] = TERRAIN_READINESS_POLICY
    elif args.mode == 'detail-probe':
        audit['requestedDetailProbeMode'] = DETAIL_PROBE_MODE
        audit['requestedSourceSceneWarmupMode'] = DETAIL_PROBE_MODE
        audit['requestedSimulationCameraPolicy'] = SIMULATION_CAMERA_POLICY
        audit['requestedTerrainReadinessPolicy'] = TERRAIN_READINESS_POLICY
    (private / 'launch-audit.json').write_text(json.dumps(audit, indent=2) + '\n', 'utf-8')
    return LaunchPlan(command, game, output, private, jar, audit)


def execute(plan: LaunchPlan, timeout: int) -> dict:
    if digest(plan.jar) != plan.audit['productionJarSha256']:
        raise ControlledLaunchError('The production JAR changed after launch preparation')
    cloud_publication_stages = plan.audit.get('requestedCloudPublicationStages', False)
    surface_material_probe = plan.audit.get('requestedSurfaceMaterialProbe', False)
    logical_prefix_observation = plan.audit.get('requestedLogicalPrefixObservation', False)
    scene_reset_v4 = plan.audit.get('requestedSceneResetV4', False)
    ocean_stage_probe = plan.audit.get('requestedOceanStageProbe', False)
    prior_stage = plan.audit.get('oceanStagePriorReport')
    select_ocean_stage_probe(ocean_stage_probe, mode=plan.audit['mode'], logical=logical_prefix_observation,
        reset=scene_reset_v4, cloud=cloud_publication_stages, surface=surface_material_probe,
        production=plan.audit['productionJarSha256'], reference=True if prior_stage is not None else None,
        reference_sha=prior_stage.get('reportSha256') if isinstance(prior_stage, dict) else None)
    stage_properties = [v for v in plan.command if v.startswith('-D' + OCEAN_STAGE_PROPERTY + '=')]
    if stage_properties != (['-D' + OCEAN_STAGE_PROPERTY + '=true'] if ocean_stage_probe else []):
        raise ControlledLaunchError('Ocean stage launch property differs from explicit selection')
    if ocean_stage_probe:
        saved = json.loads(read_input(plan.private / 'ocean-stage-reference.json'))
        if (set(saved) != {'reference', 'entries'} or plan.audit.get('requestedOceanStagePolicy') != OCEAN_STAGE_POLICY
                or verify_ocean_stage_harness(Path(saved['reference']), saved['entries'], plan.jar) != plan.audit.get('oceanStageHarness')):
            raise ControlledLaunchError('Ocean stage helper/target/source identity changed after preparation')
        stage_prior_text = read_input(plan.private / 'ocean-stage-prior-report.json')
        if digest(plan.private / 'ocean-stage-prior-report.json') != prior_stage['reportSha256']:
            raise ControlledLaunchError('The copied prior P22 source report changed after preparation')
        stage_prior_report = json.loads(stage_prior_text)
        if ocean_stage_reference_receipt(stage_prior_report, prior_stage['reportSha256']) != prior_stage:
            raise ControlledLaunchError('The recorded prior source protocol differs')
    reset_properties = [v for v in plan.command if v.startswith('-D' + SCENE_RESET_PROPERTY + '=')]
    if type(scene_reset_v4) is not bool or reset_properties != (['-D' + SCENE_RESET_PROPERTY + '=true'] if scene_reset_v4 else []) or (
            scene_reset_v4 and (plan.audit['mode'] not in ('timing', 'allocation', 'detail-probe')
                or plan.audit.get('requestedSceneResetMode') != SCENE_RESET_V4
                or plan.audit.get('requestedSourceSceneWarmupMode') != (DETAIL_PROBE_MODE if plan.audit['mode'] == 'detail-probe' else SCENE_RESET_V4))):
        raise ControlledLaunchError('Scene reset v4 selection/property/audit differs from its controlled contract')
    if scene_reset_v4:
        saved = json.loads(read_input(plan.private / 'scene-reset-v4-reference.json'))
        if set(saved) != {'reference', 'entries'} or verify_scene_reset_v4_harness(Path(saved['reference']), saved['entries'], plan.jar) != plan.audit.get('sceneResetHarness'):
            raise ControlledLaunchError('Scene reset v4 source/classes/selected production shape changed after preparation')
    logical_properties = [value for value in plan.command if value.startswith('-D' + LOGICAL_PREFIX_PROPERTY + '=')]
    if type(logical_prefix_observation) is not bool or logical_properties != (
            ['-D' + LOGICAL_PREFIX_PROPERTY + '=true'] if logical_prefix_observation else []) or (
            logical_prefix_observation and (plan.audit['mode'] not in ('timing', 'allocation')
            or cloud_publication_stages or surface_material_probe)):
        raise ControlledLaunchError('Logical prefix launch selection/property differs from its controlled contract')
    if logical_prefix_observation:
        # Revalidate the small, explicitly recorded helper source/class family before native startup.
        # Full executed QA/dependency identities remain independently recorded by the native report.
        # The source reference is deliberately recorded only in private launch preparation.
        reference_record = plan.private / 'logical-prefix-reference.json'
        saved = json.loads(read_input(reference_record))
        if set(saved) != {'reference', 'entries'} or verify_logical_prefix_harness(Path(saved['reference']), saved['entries']) != plan.audit.get('logicalPrefixHarness'):
            raise ControlledLaunchError('Logical prefix source/classes changed after preparation')
    surface_properties = [value for value in plan.command if value.startswith('-Doverhead.qa.surfaceMaterialProbe=')]
    if type(surface_material_probe) is not bool or surface_properties != [
            '-Doverhead.qa.surfaceMaterialProbe=' + str(surface_material_probe).lower()] or (
            surface_material_probe and (plan.audit['mode'] != 'pixels' or cloud_publication_stages
            or plan.audit['productionJarSha256'] != SURFACE_PROBE_JAR_SHA256)):
        raise ControlledLaunchError('Surface material probe launch selection/property does not match its exact pixels contract')
    cloud_properties = [value for value in plan.command if value.startswith('-Doverhead.qa.cloudPublicationStages=')]
    if type(cloud_publication_stages) is not bool or cloud_properties != [
            '-Doverhead.qa.cloudPublicationStages=' + str(cloud_publication_stages).lower()] or (
            cloud_publication_stages and (plan.audit['mode'] != 'allocation'
            or plan.audit['productionJarSha256'] != CLOUD_PUBLICATION_JAR_SHA256)):
        raise ControlledLaunchError('Cloud publication launch selection/property does not match its exact allocation contract')
    if any(os.environ.get(name) for name in ('JAVA_TOOL_OPTIONS', '_JAVA_OPTIONS', 'JDK_JAVA_OPTIONS', 'CLASSPATH')):
        raise ControlledLaunchError('Java environment option injection is unsupported; use a clean shell')
    started = time.monotonic(); forced = False; interrupted = False; timed_out = False; code = None
    owner = ProcessOwner()
    descendants_reaped = False
    try:
        with (plan.private / 'console.log').open('w', encoding='utf-8') as log:
            process = owner.start(plan.command, cwd=plan.game, stdout=log, stderr=subprocess.STDOUT)
            try:
                code = process.wait(timeout=timeout)
            except subprocess.TimeoutExpired:
                timed_out = True
                forced = owner.stop()
            except KeyboardInterrupt:
                interrupted = True; forced = owner.stop()
            finally:
                if process.poll() is None:
                    forced = owner.stop() or forced
    finally:
        descendants_reaped = owner.close()
    report_path = plan.output / 'early-ocean-report.json'
    try:
        report_limit = MAX_TIMING_REPORT_BYTES if plan.audit['mode'] in ('timing', 'detail-probe') or ocean_stage_probe else MAX_INPUT_BYTES
        qa_report = json.loads(read_input(report_path, max_bytes=report_limit)) if report_path.is_file() else {}
        if not isinstance(qa_report, dict):
            raise ControlledLaunchError('The final QA report must be an object')
        validate_cloud_publication_report(qa_report, requested=cloud_publication_stages,
            mode=plan.audit['mode'], production_jar_sha256=plan.audit['productionJarSha256'])
        validate_surface_material_probe_report(qa_report, requested=surface_material_probe, mode=plan.audit['mode'],
            production_jar_sha256=plan.audit['productionJarSha256'], root=plan.output)
        qa_status = qa_report.get('status')
        if plan.audit['mode'] == 'detail-probe':
            validate_detail_probe_report(qa_report, scene_reset_v4=scene_reset_v4,
                expected_variant=plan.audit.get('sceneResetHarness', {}).get('expectedSceneResetVariant'))
        elif 'detailProbeMode' in qa_report or 'detailProbePasses' in qa_report:
            raise ControlledLaunchError('A passive detail probe cannot be accepted as another QA mode')
        if plan.audit['mode'] in ('timing', 'allocation') and (
                qa_report.get('sourceSceneWarmupMode') != (SCENE_RESET_V4 if scene_reset_v4 else BENCHMARK_SCENE_MODE)
                or qa_report.get('simulationCameraPolicy') != SIMULATION_CAMERA_POLICY):
            raise ControlledLaunchError('The benchmark report lacks the requested loaded/tick-camera controls; older runs remain diagnostics')
        if plan.audit['mode'] in ('timing', 'allocation', 'detail-probe'):
            validate_report_readiness(qa_report, plan.audit['mode'])
        validate_logical_prefix_report(qa_report, requested=logical_prefix_observation, mode=plan.audit['mode'])
        validate_scene_reset_report(qa_report, requested=scene_reset_v4, mode=plan.audit['mode'],
            expected_variant=plan.audit.get('sceneResetHarness', {}).get('expectedSceneResetVariant'))
        validate_ocean_stage_report(qa_report, requested=ocean_stage_probe, mode=plan.audit['mode'],
            production=plan.audit['productionJarSha256'], harness=plan.audit.get('oceanStageHarness'))
        if ocean_stage_probe:
            source_audit = ocean_stage_source_audit(stage_prior_report, qa_report)
            source_audit['beforeReportSha256'] = prior_stage['reportSha256']
            source_audit['afterReportSha256'] = digest(report_path)
            (plan.private / 'ocean-stage-source-audit.json').write_text(json.dumps(source_audit, indent=2) + '\n', 'utf-8')
        if plan.audit['mode'] == 'pixels' and qa_status == SAFE_REPORTS['pixels']:
            from early_ocean_pixels import validate_pixel_report
            validate_pixel_report(qa_report, plan.output)
    except (OSError, ValueError, TypeError, KeyError):
        qa_status = None
    status = ('interrupted' if interrupted else 'timed_out' if timed_out else 'owned_descendants_reaped' if descendants_reaped else 'process_failed' if code != 0
              else 'qa_report_valid_for_mode' if qa_status == SAFE_REPORTS[plan.audit['mode']] else 'qa_report_missing_or_invalid')
    result = {'profile': plan.audit['profile'], 'mode': plan.audit['mode'], 'status': status,
              'exitCode': process.returncode, 'forcedTermination': forced or descendants_reaped,
              'elapsedSeconds': time.monotonic() - started, 'performanceAcceptance': False}
    (plan.private / 'outcome.json').write_text(json.dumps(result, indent=2) + '\n', 'utf-8')
    return result


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    for name in ('reference-project', 'launch-spec', 'jar'):
        parser.add_argument('--' + name, type=Path, required=True)
    parser.add_argument('--expected-jar-sha256', required=True)
    parser.add_argument('--profile', required=True)
    parser.add_argument('--mode', choices=SAFE_REPORTS, required=True)
    parser.add_argument('--java', type=Path)
    parser.add_argument('--video-encoder', type=Path)
    parser.add_argument('--cloud-publication-stages', action='store_true',
                        help='Collect optional bounded cloud substage diagnostics for the exact verified P15 allocation run')
    parser.add_argument('--surface-material-probe', action='store_true',
                        help='Capture12 optional surface Packed material-isolation PNGs for exact P15 pixels mode; no acceptance')
    parser.add_argument('--logical-prefix-observation', action='store_true',
                        help='Use the new shared exact logical-prefix observer for controlled timing/allocation; old QA is rejected before launch')
    parser.add_argument('--scene-reset-v4', action='store_true',
                        help='Explicit current satellite-aware reset for timing/allocation/detail; preflight rejects old or unknown helper/production shapes')
    parser.add_argument('--ocean-stage-probe', action='store_true',
                        help='Exact P22 allocation-only coarse wall/actual-thread-CPU/allocation probe; requires logical-prefix/v4 and pinned prior V6 allocation report')
    parser.add_argument('--ocean-stage-reference-report', type=Path)
    parser.add_argument('--expected-ocean-stage-reference-sha256')
    parser.add_argument('--timeout', type=int, default=360)
    parser.add_argument('--dry-run', action='store_true', help='Prepare private launch files without starting Java')
    args = parser.parse_args()
    try:
        if not 30 <= args.timeout <= 900:
            raise ControlledLaunchError('Timeout must be between 30 and 900 seconds')
        plan = prepare(args, Path(__file__).resolve().parent.parent)
        if args.dry_run:
            print(json.dumps({'profile': args.profile, 'status': 'prepared_only', 'productionJarSha256': args.expected_jar_sha256}))
            return 0
        result = execute(plan, args.timeout)
        print(json.dumps(result))
        return 0 if result['status'] == 'qa_report_valid_for_mode' else 1
    except ControlledLaunchError as error:
        print('Controlled launch rejected: ' + str(error), file=sys.stderr)
    except (OSError, ValueError, KeyError, TypeError, zipfile.BadZipFile, subprocess.SubprocessError):
        print('Controlled launch failed; inspect private build evidence. No arguments, paths or environment values were printed.', file=sys.stderr)
    return 1


if __name__ == '__main__':
    sys.exit(main())
