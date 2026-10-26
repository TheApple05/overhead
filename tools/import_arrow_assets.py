"""Import the pinned MIT bow/arrow art and record every source/target digest.

The committed resources build without these optional reference checkouts. Re-run only
with the exact revisions documented below. No upstream shader or executable is imported.
"""
from pathlib import Path
import hashlib
import json
import zipfile

ROOT = Path(__file__).resolve().parent.parent
SOURCES = {
    'brays': (ROOT / '.tools/references/better-bow-and-arrows', '3f3a99cb1afb2b99c3a8edbfc6810613196933d0',
              'https://github.com/brays-packs/better-bow-and-arrows'),
    'real-arrow-tip': (ROOT / '.tools/references/real-arrow-tip', 'e2033a0d81e91a218bb0fce13f2aefc45abe3f6b',
                       'https://tangled.org/tobinio.dev/real-arrow-tip'),
}
PACK = ROOT / 'src/client/resources/resourcepacks/arrow_art'
NOTICES = ROOT / 'src/main/resources/META-INF/licenses'
records = []

def sha(data):
    return hashlib.sha256(data).hexdigest()

def emit(source_name, relative, target, transform=None):
    source_root, commit, url = SOURCES[source_name]
    source = source_root / relative
    original = source.read_bytes()
    result = transform(original) if transform else original
    destination = PACK / target
    destination.parent.mkdir(parents=True, exist_ok=True)
    destination.write_bytes(result)
    records.append(dict(source=source_name, revision=commit, upstream=str(relative).replace('\\', '/'),
                        target=destination.relative_to(ROOT).as_posix(), sourceSha256=sha(original),
                        targetSha256=sha(result), modified=original != result))

def item_bridge(data):
    text = data.decode('utf-8').replace('real_arrow_tip:charge_type', 'overhead:arrow_charge_type')
    text = text.replace('real_arrow_tip:projectile', 'overhead:arrow_projectile')
    return text.encode('utf-8')

for source, name in [('brays', 'brays-better-bow-and-arrows'), ('real-arrow-tip', 'real-arrow-tip')]:
    NOTICES.mkdir(parents=True, exist_ok=True)
    root, commit, url = SOURCES[source]
    (NOTICES / (name + '.txt')).write_bytes((root / 'LICENSE').read_bytes())
    emit(source, 'LICENSE', f'licenses/{name}.txt')
    (NOTICES / (name + '-notice.txt')).write_text(
        f'{name}\nSource: {url}\nRevision: {commit}\nLicense: MIT (see {name}.txt).\n'
        + ('Art/models by brays-packs, Copyright (c) 2026.\n' if source == 'brays'
           else 'Code/art by tobinio (Tobias Frischmann), upstream license copyright (c) 2023.\n')
        + 'Overhead imports the files listed in docs/data/arrow-assets.json.\n'
        + ('Item definitions are adapted to Overhead property/tint IDs. No shader overrides are included.\n'
           if source == 'brays' else
           'The small client property/tint and arrow overlay ports retain source notices in their Java headers.\n'), encoding='utf-8')

for name in ['bow', 'crossbow']:
    emit('brays', f'assets/real_arrow_tip/items/{name}.json', f'assets/minecraft/items/{name}.json', item_bridge)
for name in ['arrow', 'spectral_arrow', 'tipped_arrow']:
    emit('brays', f'assets/minecraft/items/{name}.json', f'assets/minecraft/items/{name}.json')

# Follow only actual model/texture dependencies. Configuration variants, language names,
# Respackopts settings, logos and all core shader replacements remain outside the pack.
pending = []
seen = set()
textures = set()

def model_id(name):
    return name if ':' in name else 'minecraft:' + name

def walk(node):
    if isinstance(node, list):
        for value in node: walk(value)
    elif isinstance(node, dict):
        for key, value in node.items():
            if key in ('model', 'parent') and isinstance(value, str): pending.append(model_id(value))
            elif key == 'textures' and isinstance(value, dict):
                for texture in value.values():
                    if isinstance(texture, str) and not texture.startswith('#'): textures.add(model_id(texture))
            else: walk(value)

for path in (PACK / 'assets/minecraft/items').glob('*.json'):
    walk(json.loads(path.read_text(encoding='utf-8')))

vanilla_jar = next((ROOT / '.gradle/loom-cache/minecraftMaven/net/minecraft').glob('minecraft-clientOnly-*/26.3/*-26.3.jar'))
with zipfile.ZipFile(vanilla_jar) as vanilla:
    vanilla_files = set(vanilla.namelist())
    while pending:
        identifier = pending.pop()
        if identifier in seen: continue
        seen.add(identifier)
        namespace, name = identifier.split(':', 1)
        relative = f'assets/{namespace}/models/{name}.json'
        path = SOURCES['brays'][0] / relative
        if path.is_file():
            emit('brays', relative, relative)
            walk(json.loads(path.read_text(encoding='utf-8')))
        elif relative not in vanilla_files:
            raise RuntimeError(f'Missing required model: {identifier}')
    for identifier in sorted(textures):
        namespace, name = identifier.split(':', 1)
        relative = f'assets/{namespace}/textures/{name}.png'
        path = SOURCES['brays'][0] / relative
        if path.is_file():
            emit('brays', relative, relative)
            if path.with_suffix('.png.mcmeta').is_file(): emit('brays', relative + '.mcmeta', relative + '.mcmeta')
        elif relative not in vanilla_files:
            raise RuntimeError(f'Missing required texture: {identifier}')

emit('brays', 'assets/minecraft/textures/entity/projectiles/spectral_arrow.png',
     'assets/minecraft/textures/entity/projectiles/spectral_arrow.png')
for name in ['tipped_arrow', 'tipped_arrow_head']:
    emit('real-arrow-tip', f'src/main/resources/assets/real_arrow_tip/textures/entity/projectiles/{name}.png',
         f'assets/overhead/textures/entity/projectiles/{name}.png')

(PACK / 'assets/overhead').mkdir(parents=True, exist_ok=True)
(PACK / 'assets/overhead/arrow_art.marker').write_text('Overhead attributed bow and arrow art\n', encoding='utf-8')
(PACK / 'NOTICE.txt').write_text(
    'Overhead: Detailed bows and arrows\n'
    + '\n'.join((NOTICES / (name + '-notice.txt')).read_text(encoding='utf-8')
                for name in ('brays-better-bow-and-arrows', 'real-arrow-tip')),
    encoding='utf-8')
(PACK / 'pack.mcmeta').write_text(json.dumps({'pack': {'description': 'Overhead: detailed bows and true arrow colors',
    'min_format': [97, 1], 'max_format': [97, 1]}}, indent=2) + '\n', encoding='utf-8')
manifest = {'sources': {key: {'url': url, 'revision': commit, 'license': 'MIT'}
                        for key, (_, commit, url) in SOURCES.items()},
            'method': 'Transitive item-model and texture closure; custom property/tint IDs rewritten; no shader imports.',
            'files': sorted(records, key=lambda r: r['target'])}
target = ROOT / 'docs/data/arrow-assets.json'
target.parent.mkdir(parents=True, exist_ok=True)
target.write_text(json.dumps(manifest, indent=2) + '\n', encoding='utf-8')
print(f'Imported {len(records)} attributed asset files; {len(seen)} model references validated against Minecraft 26.3.')
