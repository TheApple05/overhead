"""Separate guarded actual-Overhead/Iris captures from a pinned upstream dependency recipe.

Preparation and execution write only a new disposable build/controlled-shader profile.
This module never imports a launcher configuration or weakens independent controls.
"""
from __future__ import annotations

import argparse
from dataclasses import dataclass
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import struct
import subprocess
import time
import zipfile

from controlled_process import ProcessOwner
from shader_compatibility_evidence import (INDEPENDENT_CONTROL_SHA256, IRIS_SHA256, IRIS_VERSION,
    SHADER_SHA256, SODIUM_SHA256, UPSTREAM_CLIENT_SHA256, sha256_value,
    validate_shader_compatibility_report)


RECIPE_POLICY = 'overhead-iris-upstream-dependencies-v1'
PHOTON_RECIPE_POLICY = 'overhead-photon-production-semantic-v1'
PHOTON_PRODUCTION_SHA = 'a02fd8fb55be32382ac99dbc30b3150e2fa66bd8a6d489466350d1ee5a658c66'
PHOTON_BODY_RECIPE_POLICY = 'overhead-photon-p26-captured-body-floor-v1'
PHOTON_BODY_PRODUCTION_SHA = 'dcc4c603b8492ef01a11952b7250490a51f9667a0475c9ab15e506710e9ca5be'
PHOTON_BODY_MAXIMUM_RECIPE_POLICY = 'overhead-p29-natural-animal-body-maximum-v1'
PHOTON_BODY_MAXIMUM_PRODUCTION_SHA = '25e034f332d4b5b2e989293a854c2533cd16bfaa361c792f54b20f4f5038a56c'
NATURAL_ARRIVAL_RECIPE_POLICY = 'overhead-p32-natural-arrival-receipts-v1'
NATURAL_ARRIVAL_PRODUCTION_SHA = '157f7a79eaf1f02b25aa8383bd2315f553282111e60d8007b4fe6041ad133b8b'
PHOTON_MIXINS = ('ProfileWorldRenderMixin', 'ProfileGeometryMixin', 'FixedIrisTimerMixin', 'ProfileFramerateMixin',
    'StageSceneMixin', 'StageEnvironmentMixin', 'StageCloudMixin', 'StageBookMixin', 'StageClientMixin', 'StageOceanMixin',
    'ProfileFrameBoundaryMixin', 'ProfileSubmissionMixin', 'ProfilePackedEmissionMixin', 'BenchmarkObservationCameraMixin',
    'StageCloudPublicationMeshMixin', 'StageCloudPublicationCallsMixin', 'ShaderMaterialIsolationMixin',
    'PhotonProgramAssignmentMixin', 'PhotonSubmissionContextMixin', 'PhotonCallbacksMixin', 'PhotonSelectedPackedMixin')
PHOTON_BODY_MIXINS = PHOTON_MIXINS + ('PhotonBodyMinimumCallbacksMixin', 'PhotonBodyMinimumPackedMixin')
NATURAL_ANIMAL_RECIPE_POLICY = 'overhead-p26-natural-animal-input-receipts-v1'
NATURAL_ANIMAL_MIXINS = PHOTON_BODY_MIXINS + ('NaturalAnimalPublicationMixin', 'NaturalAnimalGeometryMixin',
    'NaturalAnimalBuilderMixin', 'NaturalAnimalFrameMixin', 'NaturalAnimalRenderStateMixin')
NATURAL_ANIMAL_REPORT_BYTES = 8 * 1024 * 1024
MAX_INPUT_BYTES = 2_000_000
SAFE_JVM_OPTIONS = {'-XX:StackShadowPages=32', '--sun-misc-unsafe-memory-access=allow',
                   '--enable-native-access=ALL-UNNAMED', '-Xms1G', '-Xmx4G', '-Dfile.encoding=UTF-8',
                   '-Duser.country=US', '-Duser.language=en', '-Duser.variant'}
FABRIC_PROPERTIES = {'fabric.client.gametest', 'fabric.client.gametest.testModResourcesPath',
                     'fabric.dli.config', 'fabric.dli.env', 'fabric.dli.main'}
FORBIDDEN_MODS = {'overhead', 'overhead-qa', 'overhead-compat-control', 'distanthorizons', 'voxy'}
AUTH_NAMES = {'accounts.json', 'launcher_accounts.json', 'launcher_profiles.json', 'credentials.json',
              'auth.json', 'tokens.json', '.netrc'}


def require(condition, message):
    if not condition:
        raise ValueError('Shader QA launch rejected: ' + message)


def digest(path):
    with Path(path).open('rb') as stream:
        return hashlib.file_digest(stream, 'sha256').hexdigest()


def checked_path(value, *, root=None, file=True):
    require(isinstance(value, (str, Path)), 'path must be explicit')
    path = Path(value).absolute()
    require(path.name.lower() not in AUTH_NAMES and not re.search(
        r'(?i)(?:account|credential|token|password|auth)[_.-]', path.name), 'authentication is not an input')
    require(not any(p.is_symlink() or getattr(p, 'is_junction', lambda: False)()
                    for p in (path, *path.parents)), 'paths must not traverse links')
    path = path.resolve()
    if root is not None:
        base = Path(root).absolute()
        require(base == base.resolve() and path.is_relative_to(base) and path != base,
                'path escapes its explicit project boundary')
    if file:
        require(path.is_file(), 'required input file is unavailable')
    return path


def read_json(path, *, limit=MAX_INPUT_BYTES):
    path = checked_path(path)
    require(path.stat().st_size <= limit, 'JSON input exceeds its bound')
    value = json.loads(path.read_text('utf-8-sig'))
    require(isinstance(value, dict), 'JSON input must be an object')
    return value


def pinned_file(record, pinned, *, root=None):
    require(isinstance(record, dict) and set(record) == {'path', 'sha256'}
            and sha256_value(record['sha256']), 'input file pin is incomplete')
    path = checked_path(record['path'], root=root)
    require(digest(path) == record['sha256'], 'input archive or recipe hash differs')
    previous = pinned.setdefault(str(path), record['sha256'])
    require(previous == record['sha256'], 'one input has conflicting hashes')
    return path


def mod_metadata(path):
    with zipfile.ZipFile(path) as archive:
        if 'fabric.mod.json' not in archive.namelist():
            return None
        require(archive.getinfo('fabric.mod.json').file_size <= MAX_INPUT_BYTES, 'mod metadata is unbounded')
        value = json.loads(archive.read('fabric.mod.json'))
        require(isinstance(value, dict) and isinstance(value.get('id'), str), 'invalid Fabric metadata')
        return value


def dependency_contract(entries, original_entries, control_jar):
    """Pure ordered inventory check; do not replace raw Minecraft archives by basename."""
    require(isinstance(entries, list) and len(entries) == 139
            and all(isinstance(v, str) for v in entries) and len(set(entries)) == 139,
            'exactly 139 distinct ordered upstream dependency entries are required')
    require(isinstance(original_entries, list) and len(original_entries) == 140
            and original_entries.count(str(control_jar)) == 1,
            'upstream recipe must contain its one independent control JAR')
    require(entries == [p for p in original_entries if p != str(control_jar)],
            'dependencies differ from the original upstream 139 entries')


def assembled_classpath(entries, production_jar, qa_jar):
    require(isinstance(entries, list) and len(entries) == 139 and all(isinstance(value, str) for value in entries),
            'the upstream dependency prefix is incomplete')
    result = [*entries, str(production_jar), str(qa_jar)]
    require(len(set(result)) == 141, 'production and QA must be distinct appended archives')
    return result


def rewrite_dli(text, *, control_jar, production_jar, qa_jar, dependency_entries):
    """Change only the one control classpath group; preserve raw engine/library paths."""
    lines = text.splitlines(keepends=True)
    found = 0
    for index, line in enumerate(lines):
        stripped = line.strip()
        if stripped.startswith('fabric.classPathGroups='):
            require(stripped.split('=', 1)[1] == str(control_jar), 'unexpected upstream DLI classpath groups')
            prefix = line[:len(line) - len(line.lstrip())]
            newline = '\r\n' if line.endswith('\r\n') else '\n'
            lines[index] = prefix + 'fabric.classPathGroups=' + str(production_jar) + os.pathsep * 2 + str(qa_jar) + newline
            found += 1
        if stripped.startswith(('fabric.gameJarPath=', 'fabric.gameJarPath.client=')):
            require(stripped.split('=', 1)[1] in dependency_entries, 'raw Minecraft DLI path is outside upstream dependencies')
        require(not re.search(r'(?i)(?:token|password|credential|session|username|client.?id)=', stripped),
                'upstream DLI contains an identity or unsupported secret field')
    require(found == 1, 'one exact original control classpath group is required')
    return ''.join(lines)


def photon_modes(*, photon=False, body_minimum=False, body_maximum=False, natural_animals=False, natural_arrival=False):
    require(all(type(v) is bool for v in (photon, body_minimum, body_maximum, natural_animals, natural_arrival))
            and sum((photon, body_minimum, body_maximum, natural_arrival)) <= 1, 'explicit exclusive Photon QA scope required')
    require(not natural_animals or body_minimum or body_maximum or natural_arrival, 'natural receipts require an explicit body mode')
    require(not body_maximum or natural_animals, 'maximum body observation requires natural animal receipts')
    require(not natural_arrival or natural_animals, 'natural arrival observation requires passive receipts')
    return body_minimum or body_maximum or natural_arrival


def qa_contract(record, pinned, workspace, *, photon=False, body_minimum=False, natural_animals=False, body_maximum=False, natural_arrival=False):
    body = photon_modes(photon=photon, body_minimum=body_minimum, body_maximum=body_maximum,
                        natural_animals=natural_animals, natural_arrival=natural_arrival)
    mixin_resource = ('overhead.qa.photon32-natural-arrival.mixins.json' if natural_arrival else
                      'overhead.qa.photon29-natural-animals.mixins.json' if body_maximum else
                      'overhead.qa.natural-animals.mixins.json' if natural_animals else
                      'overhead.qa.photon26.mixins.json' if body_minimum else 'overhead.qa.mixins.json')
    required = {'jar', 'sourceRoot', 'sourceFiles', 'classFiles', 'runtimeResources', 'members',
                'sourceSha256', 'classSha256'}
    require(isinstance(record, dict) and set(record) == required, 'frozen dependent-QA manifest is incomplete')
    jar = pinned_file(record['jar'], pinned, root=workspace / 'build')
    source_root = checked_path(record['sourceRoot'], root=workspace / 'build', file=False)
    require(source_root.is_dir() and sha256_value(record['sourceSha256'])
            and sha256_value(record['classSha256']), 'frozen QA sources/identity missing')
    for field in ('sourceFiles', 'classFiles', 'runtimeResources', 'members'):
        require(isinstance(record[field], dict) and record[field]
                and all(isinstance(k, str) and sha256_value(v) for k, v in record[field].items()),
                'frozen QA inventory is incomplete')
    require(set(record['runtimeResources']) == {'resources/fabric.mod.json', 'resources/' + mixin_resource},
            'both scoped native QA resources are required')
    def tree(values):
        data = ''.join(k + '\0' + v + '\n' for k, v in sorted(values.items()))
        return hashlib.sha256(data.encode('utf-8')).hexdigest()
    require(tree(record['sourceFiles']) == record['sourceSha256']
            and tree(record['classFiles']) == record['classSha256'], 'frozen QA identity does not cover its inventory')
    with zipfile.ZipFile(jar) as archive:
        names = archive.namelist()
        require(len(names) == len(set(names)) and set(names) == set(record['members']), 'QA archive members differ')
        for name, expected in record['members'].items():
            require(not name.startswith('/') and '..' not in Path(name).parts
                    and archive.getinfo(name).file_size <= MAX_INPUT_BYTES,
                    'unsafe or unbounded QA archive member')
            require(hashlib.sha256(archive.read(name)).hexdigest() == expected, 'QA member hash differs')
        metadata = json.loads(archive.read('fabric.mod.json'))
        require(metadata.get('id') == 'overhead-qa' and 'overhead' in metadata.get('depends', {})
                and metadata.get('mixins') == [mixin_resource]
                and metadata.get('entrypoints', {}).get('fabric-client-gametest') == ['dev.overhead.qa.OverheadVisualGameTest'],
                'QA must be the separate production-dependent native entry point')
        require(not body or metadata.get('entrypoints', {}).get('client') == ['dev.overhead.qa.ShaderMaterialDiagnosticBootstrap',
                'dev.overhead.qa.BodyLightDiagnosticBootstrap'], 'body overlay must retain the two inactive guarded diagnostic initializers')
        mixins = json.loads(archive.read(mixin_resource))
        require(mixins.get('package') == 'dev.overhead.qa.mixin' and isinstance(mixins.get('client'), list)
                and len(mixins['client']) == len(set(mixins['client'])) == (28 if natural_animals else 23 if body else 21 if photon else 16)
                and 'ProfilePackedEmissionMixin' in mixins['client']
                and all('dev/overhead/qa/mixin/' + name + '.class' in record['classFiles'] for name in mixins['client'])
                and mixins.get('plugin', '').replace('.', '/') + '.class' in record['classFiles'],
                'all exact native QA mixin/plugin classes must be inventoried')
        require(not photon or mixins['client'] == list(PHOTON_MIXINS), 'the exact pinned Photon hook scope/order is required')
        require(not body or mixins['client'] == list(NATURAL_ANIMAL_MIXINS if natural_animals else PHOTON_BODY_MIXINS),
                'body observation requires the exact original hook prefix and explicitly selected witness overlay')
        for name, expected in record['classFiles'].items():
            require(name in record['members'] and record['members'][name] == expected
                    and (name.startswith('dev/overhead/qa/') or (photon or body) and (
                        name == 'dev/overhead/render/ShaderMaterialDiagnosticRenderer.class'
                        or name.startswith('dev/overhead/render/ShaderMaterialDiagnosticRenderer$'))
                        or body and (name == 'dev/overhead/render/BodyLightDiagnosticRenderer.class'
                        or name.startswith('dev/overhead/render/BodyLightDiagnosticRenderer$')))
                    and name.endswith('.class')
                    and not any(word in name for word in ('Regression', 'CloudMeshGolden', 'AmbientPackingGolden')),
                    'CPU-only or unknown class entered native QA scope')
        require({name for name in names if name.endswith('.class')} == set(record['classFiles']),
                'native QA has unscoped executable classes')
        allowed = set(record['classFiles']) | {name.removeprefix('resources/') for name in record['runtimeResources']} | {'META-INF/MANIFEST.MF'}
        require(set(names) <= allowed, 'native QA archive has unexpected resources or executable inputs')
    for name, expected in record['sourceFiles'].items():
        path = checked_path(source_root / name, root=source_root)
        text = path.read_text('utf-8').replace('\r\n', '\n')
        if name == 'resources/fabric.mod.json':
            value = json.loads(text); value.pop('version', None)
            text = json.dumps(value, separators=(',', ':'), ensure_ascii=False)
        require(hashlib.sha256(text.encode('utf-8')).hexdigest() == expected, 'frozen scoped QA source differs')
        pinned[str(path)] = digest(path)
    families = ('ShaderCompatibilityEvidence', 'BioluminescentVisualFixture', 'LivingOceanVisualFixture',
                'OverheadVisualGameTest', 'mixin/FixedIrisTimerMixin', 'mixin/ProfilePackedEmissionMixin')
    if photon or body:
        families += ('PhotonPresentationEvidence', 'PhotonPoolPublication', 'PhotonPoolConfigSave', 'mixin/PhotonProgramAssignmentMixin',
                     'mixin/PhotonSubmissionContextMixin', 'mixin/PhotonCallbacksMixin', 'mixin/PhotonSelectedPackedMixin')
    if body:
        families += ('PhotonBodyMinimumEvidence', 'EarlyOceanEvidenceIdentity', 'ShaderMaterialDiagnosticBootstrap', 'ShaderMaterialDiagnosticEvidence',
                     'BodyLightDiagnosticBootstrap', 'BodyLightDiagnosticEvidence', 'mixin/PhotonBodyMinimumCallbacksMixin', 'mixin/PhotonBodyMinimumPackedMixin')
    if natural_animals:
        families += ('NaturalAnimalReceipt', 'NaturalAnimalProjection', 'mixin/NaturalAnimalPublicationMixin',
                     'mixin/NaturalAnimalGeometryMixin', 'mixin/NaturalAnimalBuilderMixin', 'mixin/NaturalAnimalFrameMixin',
                     'mixin/NaturalAnimalRenderStateMixin')
    require(all('java/dev/overhead/qa/' + name + '.java' in record['sourceFiles']
                and 'dev/overhead/qa/' + name + '.class' in record['classFiles'] for name in families),
            'actual natural, pool, clock or shader helper is absent from QA identity')
    for name, expected in record['runtimeResources'].items():
        require(name.startswith('resources/') and name[len('resources/'):] in record['members'],
                'runtime QA resource absent from archive')
        path = source_root / name
        require(record['sourceFiles'].get(name) == expected, 'QA runtime resource does not match normalized source')
        with zipfile.ZipFile(jar) as archive:
            text = archive.read(name[len('resources/'):]).decode('utf-8').replace('\r\n', '\n')
        if name == 'resources/fabric.mod.json':
            value = json.loads(text); value.pop('version', None); text = json.dumps(value, separators=(',', ':'), ensure_ascii=False)
        require(hashlib.sha256(text.encode()).hexdigest() == expected, 'QA runtime resource hash differs')
    return jar, source_root


@dataclass
class LaunchPlan:
    command: list[str]
    game: Path
    evidence: Path
    private: Path
    pinned: dict[str, str]
    audit: dict


def prepare(args, workspace):
    workspace = Path(workspace).absolute()
    require(re.fullmatch('[a-z0-9][a-z0-9_-]{0,63}', args.profile) is not None, 'profile must be a short safe label')
    require(30 <= args.timeout <= 900 and sha256_value(args.expected_recipe_sha256)
            and sha256_value(args.expected_jar_sha256), 'bounded timeout and explicit archive/recipe hashes required')
    require(not any(os.environ.get(k) for k in ('JAVA_TOOL_OPTIONS', '_JAVA_OPTIONS', 'JDK_JAVA_OPTIONS', 'CLASSPATH')),
            'inherited Java options or classpath can change the recipe')
    pinned = {}
    recipe_path = pinned_file({'path': args.recipe, 'sha256': args.expected_recipe_sha256}, pinned, root=workspace / 'build')
    recipe = read_json(recipe_path)
    photon = getattr(args, 'photon_presentation', False)
    body_minimum = getattr(args, 'photon_body_minimum', False)
    body_maximum = getattr(args, 'photon_body_maximum', False)
    natural_animals = getattr(args, 'natural_animal_receipts', False)
    natural_arrival = getattr(args, 'natural_arrival', False)
    body = photon_modes(photon=photon, body_minimum=body_minimum, body_maximum=body_maximum,
                        natural_animals=natural_animals, natural_arrival=natural_arrival)
    expected_policy = (NATURAL_ARRIVAL_RECIPE_POLICY if natural_arrival else
                       PHOTON_BODY_MAXIMUM_RECIPE_POLICY if body_maximum else NATURAL_ANIMAL_RECIPE_POLICY if natural_animals
                       else PHOTON_BODY_RECIPE_POLICY if body_minimum else PHOTON_RECIPE_POLICY if photon else RECIPE_POLICY)
    require(type(recipe.get('schemaVersion')) is int and recipe['schemaVersion'] == 1
            and recipe.get('policy') == expected_policy
            and recipe.get('productionJarSha256') == args.expected_jar_sha256, 'unsupported recipe or chosen production hash')
    require(not photon or args.expected_jar_sha256 == PHOTON_PRODUCTION_SHA, 'Photon presentation requires its immutable P25 archive')
    require(not body_minimum or args.expected_jar_sha256 == PHOTON_BODY_PRODUCTION_SHA, 'P26 body observation requires its exact immutable floor192 archive')
    require(not body_maximum or args.expected_jar_sha256 == PHOTON_BODY_MAXIMUM_PRODUCTION_SHA,
            'P29 maximum body observation requires its exact immutable floor240 archive')
    require(not natural_arrival or args.expected_jar_sha256 == NATURAL_ARRIVAL_PRODUCTION_SHA,
            'P32 natural arrival requires its exact immutable floor240/fade12 archive')
    production = pinned_file({'path': args.jar, 'sha256': args.expected_jar_sha256}, pinned, root=workspace / 'build')
    production_metadata = mod_metadata(production)
    require(production.suffix == '.jar' and isinstance(production_metadata, dict)
            and production_metadata.get('id') == 'overhead', 'chosen archive is not Overhead')
    require(not photon or production_metadata.get('version') == '0.3.0-preview.25-shader+mc26.3',
            'the new one-shot assignment fix requires its separate immutable P25 artifact')
    require(not body_minimum or production_metadata.get('version') == '0.3.0-preview.26-shader+mc26.3', 'P26 version differs')
    require(not body_maximum or production_metadata.get('version') == '0.3.0-preview.29-shader+mc26.3', 'P29 version differs')
    require(not natural_arrival or production_metadata.get('version') == '0.3.0-preview.32-shader+mc26.3', 'P32 version differs')
    upstream = recipe['upstream']
    spec_path = pinned_file(upstream['spec'], pinned, root=workspace / 'build')
    manifest_path = pinned_file(upstream['controlManifest'], pinned, root=workspace / 'build')
    summary_path = pinned_file(upstream['completedSummary'], pinned, root=workspace / 'build')
    spec, manifest, summary = read_json(spec_path), read_json(manifest_path), read_json(summary_path)
    require(set(spec) == {'jvmArgs', 'classpath', 'mainClass', 'args', 'workingDirectory'}
            and spec['mainClass'] == 'net.fabricmc.devlaunchinjector.Main' and spec['args'] == [],
            'upstream must be its exact independent development launch spec')
    require(manifest.get('id') == 'overhead-compat-control' and manifest.get('jarSha256') == INDEPENDENT_CONTROL_SHA256
            and manifest.get('clonedSpecSha256') == upstream['spec']['sha256'], 'independent upstream control identity differs')
    control = pinned_file({'path': str(manifest_path.parent / manifest['jar']), 'sha256': INDEPENDENT_CONTROL_SHA256}, pinned)
    entries = [str(pinned_file(record, pinned)) for record in recipe['dependencies']]
    dependency_contract(entries, spec['classpath'].split(os.pathsep), control)
    sodium = recipe['sodium']; iris = recipe['iris']; shader = recipe['shader']
    require(not (photon or body) or sodium.get('version') == '0.9.2+mc26.3' and shader.get('filename') == 'photon_v1.4.zip',
            'first production presentation recipe is restricted to Photon092')
    require(sodium.get('version') in SODIUM_SHA256 and sodium.get('sha256') == SODIUM_SHA256[sodium['version']]
            and iris == {'version': IRIS_VERSION, 'sha256': IRIS_SHA256}
            and shader.get('filename') in SHADER_SHA256 and shader.get('sha256') == SHADER_SHA256[shader['filename']],
            'unsupported exact Sodium/Iris/shader configuration')
    mods = {}
    for value in entries:
        path = Path(value); require(path.suffix.lower() == '.jar', 'upstream dependencies must stay explicit JARs')
        metadata = mod_metadata(path)
        if metadata:
            require(metadata['id'] not in FORBIDDEN_MODS, 'upstream139 contains a production, control or LOD mod')
            if metadata['id'] in ('sodium', 'iris'):
                require(metadata['id'] not in mods, 'duplicate Sodium/Iris archive'); mods[metadata['id']] = (path, metadata)
    require(set(mods) == {'sodium', 'iris'}, 'one Sodium and one Iris archive required')
    for name, expected in (('sodium', sodium), ('iris', iris)):
        path, metadata = mods[name]
        require(metadata['version'] == expected['version'] and pinned[str(path)] == expected['sha256'], 'companion archive differs')
    clients = [Path(p) for p in entries if Path(p).name.startswith('minecraft-clientOnly-')]
    require(len(clients) == 1 and pinned[str(clients[0])] == UPSTREAM_CLIENT_SHA256,
            'must preserve upstream raw Minecraft; ocean fixture raw archive is not identical')
    matches = [row for row in summary.get('controls', []) if row.get('profile') == upstream['profile']]
    require(len(matches) == 1, 'completed corresponding upstream control is missing')
    row = matches[0]
    blocked = row.get('status') == 'runtime_clean_night_visual_prerequisite_blocked'
    require(row.get('status') in ('runtime_clean_night_visual_prerequisite_blocked', 'runtime_clean_and_two_basic_fixture_stills_readable')
            and row.get('normalWorldClose') is True and row.get('exitCode') == 0 and row.get('forcedTermination') is False
            and row['shader']['archive'] == shader['filename'] and row['shader']['sha256'] == shader['sha256']
            and row['dependencyVersions']['sodium'] == sodium['version'] and row['dependencyVersions']['iris'] == IRIS_VERSION
            and row['launchSpecSha256'] == upstream['spec']['sha256'], 'upstream prerequisite does not match the selected recipe')
    require(row.get('shaderState') == {'irisPresent': True, 'shaderPackInUse': True,
             'packName': shader['filename'], 'fallback': False, 'storedErrorPresent': False},
            'completed upstream shader state is not the exact active, error-free pack')
    require(manifest.get('shader', {}).get('filename') == shader['filename']
            and manifest['shader'].get('archiveSha256') == shader['sha256']
            and manifest['shader'].get('initialConfigSha256') == shader['initialIrisPropertiesSha256']
            and manifest.get('sodium', {}).get('version') == sodium['version']
            and manifest['sodium'].get('archiveSha256') == sodium['sha256']
            and manifest.get('iris', {}).get('archiveSha256') == IRIS_SHA256,
            'corresponding immutable upstream manifest differs from the chosen configuration')
    require(blocked == (shader['filename'] == 'Arc_v0.15.2.zip'), 'upstream night prerequisite classification differs')
    require(not blocked or args.allow_upstream_night_blocked, 'Arc night prerequisite is blocked; explicit exploratory opt-in required')
    qa_options = dict(photon=photon, body_minimum=body_minimum, natural_animals=natural_animals)
    if body_maximum: qa_options['body_maximum'] = True
    if natural_arrival: qa_options['natural_arrival'] = True
    qa_jar, source_root = qa_contract(recipe['qa'], pinned, workspace, **qa_options)
    shader_path = pinned_file({'path': shader['path'], 'sha256': shader['sha256']}, pinned, root=workspace / 'build/qa-inputs')
    require(shader_path.name == shader['filename'], 'shader basename differs')
    java = pinned_file({'path': args.java, 'sha256': recipe['javaSha256']}, pinned)
    encoder = pinned_file({'path': args.video_encoder, 'sha256': recipe['videoEncoderSha256']}, pinned)
    dli_path = pinned_file({'path': str(workspace / manifest['clonedDliRelativeToWorkspace']),
                            'sha256': manifest['clonedDliSha256']}, pinned, root=workspace / 'build')
    require(dli_path.stat().st_size <= MAX_INPUT_BYTES, 'upstream DLI config is unbounded')
    original_dli = dli_path.read_text('utf-8')
    dli = rewrite_dli(original_dli, control_jar=control, production_jar=production,
                      qa_jar=qa_jar, dependency_entries=entries)
    for record in recipe.get('additionalInputs', []): pinned_file(record, pinned)
    logs = [line.strip().partition('=')[2] for line in original_dli.splitlines()
            if line.strip().startswith('log4j.configurationFile=')]
    require(len(logs) == 1 and str(checked_path(logs[0])) in pinned,
            'the upstream logging configuration must be explicitly pinned too')
    target = checked_path(workspace / 'build/controlled-shader' / args.profile, root=workspace / 'build', file=False)
    require(not target.exists(), 'profile already exists; preserve earlier evidence')
    private, game, evidence = target / 'launch', target / 'game', target / 'evidence'
    properties = {'fabric.client.gametest': '', 'fabric.client.gametest.testModResourcesPath': str(source_root / 'resources'),
        'fabric.dli.config': str(private / 'launch.cfg').replace('@', '@@0040').replace(' ', '@@0020'),
        'fabric.dli.env': 'client', 'fabric.dli.main': 'net.fabricmc.loader.impl.launch.knot.KnotClient',
        'overhead.qa.profile': args.profile, 'overhead.qa.output': str(evidence), 'overhead.qa.backend': 'OPENGL',
        'overhead.qa.shaderPack': shader['filename'], 'overhead.qa.shaderCompatibility': 'true',
        'overhead.qa.liveShaderTime': 'true', 'overhead.qa.upstreamNightPrerequisiteBlocked': str(blocked).lower(),
        'overhead.qa.evidenceJar': str(production), 'overhead.qa.expectedEvidenceJarSha256': args.expected_jar_sha256,
        'overhead.qa.harnessSourceRoot': str(source_root), 'overhead.qa.videoEncoder': str(encoder),
        'overhead.qa.earlyOceanRepeats': '1'}
    if photon: properties['overhead.qa.photonPresentation'] = 'true'
    if body_minimum:
        properties['overhead.qa.photonPresentation'] = 'false'
        properties['overhead.qa.photonBodyMinimum'] = 'true'
    if body_maximum:
        properties['overhead.qa.photonPresentation'] = 'false'
        properties['overhead.qa.photonBodyMinimum'] = 'false'
        properties['overhead.qa.photonBodyMaximum'] = 'true'
    if natural_arrival:
        properties['overhead.qa.photonPresentation'] = 'false'
        properties['overhead.qa.photonBodyMinimum'] = 'false'
        properties['overhead.qa.photonBodyMaximum'] = 'false'
        properties['overhead.qa.naturalArrival'] = 'true'
    if natural_animals: properties['overhead.qa.naturalAnimalReceipts'] = 'true'
    for name in ('livingOcean', 'earlyOcean', 'earlyOceanFootageOnly', 'swarm', 'interactionsOnly'):
        properties['overhead.qa.' + name] = 'true'
    for name in ('earlyOceanTimingOnly', 'earlyOceanAllocationOnly', 'earlyOceanDetailProbe',
                 'earlyOceanPixelControls', 'surfaceMaterialProbe', 'cloudPublicationStages', 'lighting',
                 'extended', 'events', 'waves', 'clouds', 'lod', 'vivid', 'particular', 'arrows', 'uncapped'):
        properties['overhead.qa.' + name] = 'false'
    jvm = []
    for value in spec['jvmArgs']:
        require(isinstance(value, str) and '\n' not in value, 'invalid upstream JVM argument')
        if value.startswith('@') or value.startswith('-Doverhead.compat.'): continue
        if value.startswith('-D') and value[2:].partition('=')[0] in FABRIC_PROPERTIES: continue
        require(value in SAFE_JVM_OPTIONS, 'unrecognized JVM argument; agents and injected settings forbidden')
        require(value not in jvm, 'duplicate JVM argument'); jvm.append(value)
    jvm += ['-D' + name + ('=' + value if value else '') for name, value in properties.items()]
    classpath = assembled_classpath(entries, production, qa_jar)
    require(len(classpath) == 141 and len(set(classpath)) == 141, 'exact production + QA +139 classpath required')
    command = [str(java), *jvm, '@' + str(private / 'classpath.args'), spec['mainClass'],
               '--username', 'Player0', '--accessToken', '0', '--uuid', '00000000-0000-0000-0000-000000000000',
               '--version', 'Fabric', '--gameDir', str(game), '--graphicsBackend', 'OPENGL', '--width', '1920', '--height', '1080']
    iris_properties = ('enableShaders=true\nshaderPack=' + shader['filename']
                       + '\nallowUnknownShaders=false\ndisableUpdateMessage=true\n').encode('utf-8')
    require(hashlib.sha256(iris_properties).hexdigest() == shader['initialIrisPropertiesSha256'], 'fresh Iris config hash differs')
    audit = {'schemaVersion': 1, 'profile': args.profile, 'policy': expected_policy,
             'upstreamProfile': upstream['profile'], 'upstreamDependencyEntries': 139, 'totalClasspathEntries': 141,
             'productionJarSha256': args.expected_jar_sha256, 'qaJarSha256': recipe['qa']['jar']['sha256'],
             'qaSourceSha256': recipe['qa']['sourceSha256'], 'qaClassSha256': recipe['qa']['classSha256'],
             'sodiumVersion': sodium['version'], 'irisVersion': IRIS_VERSION, 'shaderPack': shader['filename'],
             'upstreamNightPrerequisiteBlocked': blocked, 'savedUserFilesReadOrWritten': False,
             'independentControlsUnchanged': True, 'initialIrisPropertiesSha256': shader['initialIrisPropertiesSha256'],
             'javaExecutableSha256': recipe['javaSha256'], 'videoEncoderSha256': recipe['videoEncoderSha256'],
             'commandSha256': hashlib.sha256(json.dumps(command, separators=(',', ':')).encode('utf-8')).hexdigest(),
             'performanceAcceptance': False}
    if photon: audit['photonPresentation'] = True
    if body_minimum: audit['photonBodyMinimum'] = True
    if body_maximum:
        audit['photonBodyMaximum'] = True
        audit['requestedBodyFloor'] = 240
    if natural_arrival:
        audit['naturalArrival'] = True
        audit['requestedBodyFloor'] = 240
        audit['requestedNaturalFadeTicks'] = 12
    if natural_animals: audit['naturalAnimalReceipts'] = True
    # All recipes/artifacts are validated before the first write. No user instance is copied.
    for path in (private, game, evidence, game / 'config', game / 'shaderpacks'): path.mkdir(parents=True, exist_ok=False)
    shutil.copyfile(shader_path, game / 'shaderpacks' / shader['filename'])
    (game / 'config/iris.properties').write_bytes(iris_properties)
    (private / 'iris-initial.properties').write_bytes(iris_properties)
    (private / 'launch.cfg').write_text(dli, 'utf-8')
    (private / 'classpath.args').write_text('-classpath\n' + json.dumps(os.pathsep.join(classpath)) + '\n', 'utf-8')
    (private / 'launch-audit.json').write_text(json.dumps(audit, indent=2) + '\n', 'utf-8')
    pinned[str(game / 'shaderpacks' / shader['filename'])] = shader['sha256']
    # Iris may normalize its disposable config on normal shutdown. Preserve the exact initial
    # bytes separately; runtime active-pack/fallback/error snapshots are authoritative afterward.
    for generated in ('iris-initial.properties', 'launch.cfg', 'classpath.args', 'launch-audit.json'):
        pinned[str(private / generated)] = digest(private / generated)
    return LaunchPlan(command, game, evidence, private, pinned, audit)


def verify_maximum_selection(audit, command):
    """The new P29 route cannot be enabled by an inherited property or a different archive."""
    selected = audit.get('photonBodyMaximum', False)
    require(type(selected) is bool, 'maximum body audit selection must be an explicit boolean')
    values = lambda name: [v for v in command if v.startswith('-Doverhead.qa.' + name + '=')]
    if not selected:
        require(not values('photonBodyMaximum') and 'requestedBodyFloor' not in audit,
                'maximum body property/metadata requires its explicit P29 selection')
        return
    require(audit.get('policy') == PHOTON_BODY_MAXIMUM_RECIPE_POLICY
            and audit.get('productionJarSha256') == PHOTON_BODY_MAXIMUM_PRODUCTION_SHA
            and type(audit.get('requestedBodyFloor')) is int and audit['requestedBodyFloor'] == 240
            and audit.get('naturalAnimalReceipts') is True
            and audit.get('photonBodyMinimum') is not True and audit.get('photonPresentation') is not True,
            'maximum body audit must select its exact P29 archive, floor240 and receipt scope')
    for name, expected in (('photonBodyMaximum', 'true'), ('photonBodyMinimum', 'false'),
                           ('photonPresentation', 'false'), ('naturalAnimalReceipts', 'true')):
        require(values(name) == ['-Doverhead.qa.' + name + '=' + expected],
                'maximum body properties disagree with its selected scope')


def verify_arrival_selection(audit, command):
    """P32 has the same floor as P29 but a separate immutable artifact and arrival policy."""
    selected = audit.get('naturalArrival', False)
    require(type(selected) is bool, 'natural arrival selection must be an explicit boolean')
    values = lambda name: [v for v in command if v.startswith('-Doverhead.qa.' + name + '=')]
    if not selected:
        require(not values('naturalArrival') and 'requestedNaturalFadeTicks' not in audit,
                'arrival properties/metadata require explicit P32 selection')
        return
    require(audit.get('policy') == NATURAL_ARRIVAL_RECIPE_POLICY
            and audit.get('productionJarSha256') == NATURAL_ARRIVAL_PRODUCTION_SHA
            and type(audit.get('requestedBodyFloor')) is int and audit['requestedBodyFloor'] == 240
            and type(audit.get('requestedNaturalFadeTicks')) is int and audit['requestedNaturalFadeTicks'] == 12
            and audit.get('naturalAnimalReceipts') is True
            and all(audit.get(k) is not True for k in ('photonBodyMinimum', 'photonBodyMaximum', 'photonPresentation')),
            'arrival audit must select the exact P32 archive, floor240, requested fade12 and passive receipts')
    for name, expected in (('naturalArrival', 'true'), ('photonBodyMaximum', 'false'),
                           ('photonBodyMinimum', 'false'), ('photonPresentation', 'false'),
                           ('naturalAnimalReceipts', 'true')):
        require(values(name) == ['-Doverhead.qa.' + name + '=' + expected],
                'arrival properties disagree with the selected P32 scope')


def verify_inputs(plan):
    verify_arrival_selection(plan.audit, plan.command)
    if not plan.audit.get('naturalArrival', False):
        verify_maximum_selection(plan.audit, plan.command)
    require(not any(os.environ.get(k) for k in ('JAVA_TOOL_OPTIONS', '_JAVA_OPTIONS', 'JDK_JAVA_OPTIONS', 'CLASSPATH')),
            'Java environment changed after preparation')
    require(all(digest(path) == expected for path, expected in plan.pinned.items()), 'pinned input changed during the run')
    require(read_json(plan.private / 'launch-audit.json') == plan.audit
            and hashlib.sha256(json.dumps(plan.command, separators=(',', ':')).encode('utf-8')).hexdigest()
                == plan.audit['commandSha256'], 'prepared command/audit changed')


def media_path(root, value, suffix, *, file=True):
    require(isinstance(value, str) and value, 'capture media path missing')
    candidate = Path(value)
    if not candidate.is_absolute(): candidate = root / candidate
    path = checked_path(candidate, root=root, file=file)
    require(not suffix or path.suffix.lower() == suffix, 'unexpected capture media type')
    return path


def png_header(path):
    with path.open('rb') as stream: header = stream.read(24)
    require(len(header) == 24 and header[:8] == b'\x89PNG\r\n\x1a\n'
            and header[8:16] == b'\0\0\0\rIHDR' and struct.unpack('>II', header[16:24]) == (1920, 1080),
            'original 1920x1080 native PNG header is missing')


def validate_media_inventory(plan, natural, constructed):
    """Actual retained media, checked only after the owned Java/encoder processes exit."""
    videos = natural.get('nativeGameplayVideos')
    require(isinstance(videos, list) and len(videos) == 2, 'both surface and underwater native videos are required')
    video_rows = []; all_paths = set()
    for video in videos:
        require(isinstance(video, dict) and video.get('status') == 'captured_native_framebuffer_and_encoded'
                and type(video.get('frames')) is int and 2 <= video['frames'] <= 4096,
                'complete bounded native recording metadata is missing')
        movie = media_path(plan.evidence, video.get('video'), '.mp4')
        require(1024 <= movie.stat().st_size <= 1024 ** 3, 'encoded native video is absent or outside its bound')
        timeline = media_path(plan.evidence, video.get('timestamps'), '.json')
        directory = media_path(plan.evidence, video.get('rawFrameDirectory'), '', file=False)
        require(directory.is_dir() and timeline.parent == directory, 'native timeline escaped its raw sequence')
        ledger = read_json(timeline); frames = ledger.get('frames')
        require(isinstance(frames, list) and len(frames) == video['frames'], 'raw frame sequence count differs')
        frame_paths = []
        for index, frame in enumerate(frames):
            require(isinstance(frame, dict) and type(frame.get('index')) is int and frame['index'] == index
                    and frame.get('file') == 'frame-%06d.png' % index, 'raw sequence indices/names differ')
            path = media_path(directory, frame['file'], '.png'); png_header(path); frame_paths.append(path)
        require({p.name for p in directory.glob('*.png')} == {p.name for p in frame_paths},
                'raw sequence has missing or unrecorded PNGs')
        require(not ({movie, timeline, *frame_paths} & all_paths), 'natural captures reused another route’s media')
        all_paths.update((movie, timeline, *frame_paths))
        video_rows.append({'file': movie.relative_to(plan.evidence).as_posix(), 'sha256': digest(movie),
            'frames': len(frames), 'timelineSha256': digest(timeline),
            'firstRawFrameSha256': digest(frame_paths[0]), 'lastRawFrameSha256': digest(frame_paths[-1])})
    pool_images = []
    for capture in constructed['captures']:
        for key in ('screenshot', 'effectsOffBefore', 'effectsOffAfter'):
            if key not in capture: continue
            path = media_path(plan.evidence, capture[key], '.png')
            require(path.is_relative_to(plan.evidence / 'water-safety') and path not in all_paths,
                    'constructed pool media is missing, aliased or outside its separate directory')
            all_paths.add(path); png_header(path)
            pool_images.append({'file': path.relative_to(plan.evidence).as_posix(), 'sha256': digest(path)})
        require('screenshot' in capture, 'constructed capture has no actual PNG')
    require(pool_images, 'constructed pool captured no images')
    return {'nativeVideos': video_rows, 'constructedImages': pool_images,
            'pngInspection': 'Signature/IHDR dimensions only; no metadata or visual correctness claim',
            'compatibilityAcceptance': False, 'performanceAcceptance': False}


def execute(plan, timeout):
    verify_inputs(plan)
    require(digest(plan.game / 'config/iris.properties') == plan.audit['initialIrisPropertiesSha256'],
            'disposable initial Iris settings changed before launch')
    owner = ProcessOwner(); code = None; forced = False; timed_out = False; interrupted = False
    start_failure = None
    started = time.monotonic()
    try:
        with (plan.private / 'console.log').open('w', encoding='utf-8') as log:
            try:
                process = owner.start(plan.command, cwd=plan.game, stdout=log, stderr=subprocess.STDOUT)
                try: code = process.wait(timeout=timeout)
                except subprocess.TimeoutExpired: timed_out = True; forced = owner.stop()
                except KeyboardInterrupt: interrupted = True; forced = owner.stop()
            except OSError as error:
                start_failure = type(error).__name__
    finally:
        descendants = owner.close()
    result = {'profile': plan.audit['profile'], 'exitCode': code, 'forcedTermination': forced or descendants,
              'elapsedSeconds': time.monotonic() - started, 'performanceAcceptance': False,
              'compatibilityAcceptance': False, 'upstreamNightPrerequisiteBlocked': plan.audit['upstreamNightPrerequisiteBlocked']}
    try:
        verify_inputs(plan)
        require(code == 0 and not (forced or descendants or timed_out or interrupted or start_failure), 'process lifecycle did not close cleanly')
        main = read_json(plan.evidence / 'report.json', limit=MAX_INPUT_BYTES + NATURAL_ANIMAL_REPORT_BYTES
                         if plan.audit.get('naturalAnimalReceipts') is True else MAX_INPUT_BYTES)
        natural = read_json(plan.evidence / 'early-ocean-report.json')
        pool = read_json(plan.evidence / 'water-safety/bioluminescence-report.json')
        result.update(validate_shader_compatibility_report(main, natural, pool,
            production_sha256=plan.audit['productionJarSha256'], shader_pack=plan.audit['shaderPack'],
            sodium_version=plan.audit['sodiumVersion'], qa_source_sha256=plan.audit['qaSourceSha256'],
            qa_class_sha256=plan.audit['qaClassSha256'], upstream_night_blocked=plan.audit['upstreamNightPrerequisiteBlocked']))
        if plan.audit.get('photonPresentation') is True:
            from photon_presentation_evidence import validate_photon_presentation
            result['photonPresentation'] = validate_photon_presentation(main)
        if plan.audit.get('photonBodyMinimum') is True:
            from photon_body_minimum_evidence import validate_photon_body_minimum
            result['photonBodyMinimum'] = validate_photon_body_minimum(main)
        if plan.audit.get('photonBodyMaximum') is True:
            from photon_body_maximum_evidence import validate_photon_body_maximum
            result['photonBodyMaximum'] = validate_photon_body_maximum(main)
        if plan.audit.get('naturalArrival') is True:
            from natural_arrival_evidence import validate_natural_arrival
            result['photonNaturalArrival'] = validate_natural_arrival(main)
        result['mediaInventory'] = validate_media_inventory(plan, natural, pool)
        if plan.audit.get('naturalAnimalReceipts') is True:
            from natural_animal_evidence import validate_natural_animal_receipts
            timestamps = read_json(plan.evidence / 'early-native-underwater-frames/timestamps.json')
            result['naturalAnimalReceipts'] = (validate_natural_animal_receipts(main, timestamps, natural_arrival=True)
                if plan.audit.get('naturalArrival') is True else validate_natural_animal_receipts(main, timestamps, body_maximum=True)
                if plan.audit.get('photonBodyMaximum') is True else validate_natural_animal_receipts(main, timestamps))
            result['naturalAnimalReceipts']['originalFrameSha256'] = {
                row['file']:digest(checked_path(plan.evidence / row['file'],root=plan.evidence))
                for row in main['naturalAnimalReceipts']['samples']}
    except (OSError, ValueError, KeyError, TypeError, zipfile.BadZipFile) as error:
        result['status'] = ('process_start_failed' if start_failure else 'interrupted' if interrupted else 'timed_out' if timed_out else
                            'process_failed' if code != 0 or forced or descendants else 'evidence_missing_or_invalid')
        result['validationFailureType'] = type(error).__name__
        if start_failure: result['processStartFailureType'] = start_failure
    (plan.private / 'outcome.json').write_text(json.dumps(result, indent=2) + '\n', 'utf-8')
    return result


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    for name in ('recipe', 'jar', 'java', 'video-encoder'):
        parser.add_argument('--' + name, type=Path, required=True)
    for name in ('expected-recipe-sha256', 'expected-jar-sha256', 'profile'):
        parser.add_argument('--' + name, required=True)
    parser.add_argument('--timeout', type=int, default=600)
    parser.add_argument('--allow-upstream-night-blocked', action='store_true')
    parser.add_argument('--dry-run', action='store_true')
    parser.add_argument('--photon-presentation', action='store_true')
    parser.add_argument('--photon-body-minimum', action='store_true')
    parser.add_argument('--photon-body-maximum', action='store_true')
    parser.add_argument('--natural-arrival', action='store_true')
    parser.add_argument('--natural-animal-receipts', action='store_true')
    parser.add_argument('--workspace', type=Path, help='Explicit project boundary for an isolated frozen Photon controller')
    args = parser.parse_args()
    require(args.workspace is None or args.photon_presentation or args.photon_body_minimum or args.photon_body_maximum or args.natural_arrival,
            'explicit controller workspace is restricted to a pinned Photon mode')
    plan = prepare(args, args.workspace if args.workspace is not None else Path(__file__).resolve().parents[1])
    if args.dry_run:
        print(json.dumps({**plan.audit, 'status': 'prepared_only_no_launch'})); return 0
    result = execute(plan, args.timeout); print(json.dumps(result))
    return 0 if result['status'] == 'runtime_clean_requires_visual_review' else 2 if result['status'] == 'upstream_night_prerequisite_blocked' else 1


if __name__ == '__main__':
    raise SystemExit(main())
