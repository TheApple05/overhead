"""Build Overhead's atlas from procedural art and pinned, licensed sprite sources.

Requires Python 3 and Pillow (python -m pip install Pillow). No network is used.
Tile order matches AmbientQuad.Material.slot()/frames(). Imported originals,
their LGPL-3.0-or-later/CC0/MIT licenses and provenance manifests ship with the project/mod.
Run from any directory; the generated result is committed with the mod resources.
"""
from pathlib import Path
import hashlib
import json
import math
from PIL import Image

SIZE, TILE, COLUMNS = 1024, 64, 16
MATERIALS = ('PLAIN', 'FEATHER', 'WING', 'FOAM', 'GLOW', 'CLOUD', 'WATER', 'LEAF', 'BODY',
             'FISH', 'JELLY', 'PLANKTON', 'CURRENT', 'FIN', 'BLOOM')

def clamp(x):
    return max(0., min(1., x))

def noise(x, y, seed=0):
    n = ((x * 374761393 + y * 668265263 + seed * 1442695041) & 0xffffffff)
    n = ((n ^ (n >> 13)) * 1274126177) & 0xffffffff
    return ((n ^ (n >> 16)) & 65535) / 65535

def smooth(x, y, scale, seed=0):
    x, y = x / scale, y / scale
    ix, iy = math.floor(x), math.floor(y)
    tx, ty = x - ix, y - iy
    tx, ty = tx * tx * (3 - 2 * tx), ty * ty * (3 - 2 * ty)
    a = noise(ix, iy, seed) * (1 - tx) + noise(ix + 1, iy, seed) * tx
    b = noise(ix, iy + 1, seed) * (1 - tx) + noise(ix + 1, iy + 1, seed) * tx
    return a * (1 - ty) + b * ty

def pixel(material, x, y):
    u, v = (x + .5) / TILE, (y + .5) / TILE
    grain = noise(x, y, 7)
    shade, alpha = 1., 1.
    if material == 'FEATHER':
        quill = math.exp(-abs(u - .49) * 60)
        barbs = .5 + .5 * math.sin((v * 19 + abs(u - .5) * 9) * math.tau)
        tips = clamp((v - .72) * 4)
        shade = .69 + .22 * barbs + .09 * quill - tips * .20 + grain * .035
    elif material == 'WING':
        edge = min(u, 1-u, v, 1-v)
        veins = abs(math.sin((u * 6 + v * 2.7) * math.pi))
        spot = math.exp(-((u-.63)**2 + (v-.57)**2) / .012)
        shade = (.47 if edge < .045 else .82 + .15 * veins) * (1 - .60 * spot)
        if .006 < ((u-.63)**2 + (v-.57)**2) < .014: shade = 1.
    elif material == 'FOAM':
        field = .57 * smooth(x, y, 8, 1) + .30 * smooth(x, y, 3, 5) + .13 * grain
        edge = math.sin(math.pi * v) ** .35
        bubble = abs(math.sin(u * 79 + math.sin(v*30)) * math.sin(v * 43))
        alpha = clamp((field - .12) * 2.0) * edge * (.65 + .35 * bubble)
        shade = .78 + field * .22
    elif material == 'GLOW':
        r = math.hypot((u-.5)*2, (v-.5)*2)
        alpha = clamp(1-r) ** 1.65
        alpha = max(alpha * .82, math.exp(-r*r*38) * .96)
        shade = .90 + .10 * math.exp(-r*r*12)
    elif material == 'CLOUD':
        billow = .63*smooth(x,y,19,14)+.27*smooth(x,y,7,3)+.10*smooth(x,y,3,9)
        shade = .88 + .12 * billow
        alpha = 1.0
    elif material == 'WATER':
        wave = .5 + .5*math.sin(v*52+math.sin(u*17)*1.7)
        shade = .68 + wave*.32
        alpha = .28 + wave*.48
    elif material == 'LEAF':
        vein = abs(v-.5) < .025 or abs(math.sin((u*9+abs(v-.5)*10)*math.pi)) < .11
        shade = (.95 if vein else .65+.25*smooth(x,y,5,31)) + grain*.04
    elif material == 'BODY':
        row = int(v*10)
        scale_x = (u*12 + (row % 2)*.5) % 1
        scale_y = (v*10) % 1
        rim = math.hypot((scale_x-.5)*1.5, scale_y*.85)
        shade = .66 + .26*clamp(1-rim) + .08*grain
        if .65 < rim < .77: shade = .98
    elif material == 'FISH':
        # Staggered overlapping scales and a lateral photophore line. Geometry supplies
        # each species' color; the atlas keeps its pale flank and darker dorsal edge.
        row = int(v * 12)
        sx, sy = (u * 14 + (row % 2) * .5) % 1, (v * 12) % 1
        scale = math.hypot((sx - .5) * 1.65, sy * .9)
        lateral = math.exp(-((v - .52) / .055) ** 2)
        shade = .48 + .24 * clamp(1 - scale) + .18 * math.sin(v * math.pi) + grain * .06
        if .64 < scale < .78: shade += .13
        shade += lateral * (.14 + .12 * (math.sin(u * 42 * math.pi) ** 14))
    elif material == 'JELLY':
        # Radial canals and a scalloped translucent bell, rather than fish scales.
        px, py = (u - .5) * 2, (v - .5) * 2
        r, angle = math.hypot(px, py), math.atan2(py, px)
        canal = abs(math.cos(angle * 8 + r * .7)) ** 20
        ring = math.exp(-((r - .73 - .035 * math.cos(angle * 8)) / .045) ** 2)
        shade = .59 + .21 * canal + .19 * ring + grain * .025
        alpha = .56 + .28 * canal + .16 * ring
    elif material == 'PLANKTON':
        # One tiny bright organism with a wide, soft falloff and fine peripheral flecks.
        r = math.hypot((u - .5) * 2, (v - .5) * 2)
        core = math.exp(-r * r * 18)
        flecks = (grain ** 22) * math.exp(-r * r * 4) * .23
        alpha = max(core, clamp(1 - r) ** 1.8 * .65, flecks)
        shade = .74 + .26 * core
    elif material == 'CURRENT':
        # Broken filaments have transparent edges so successive short ribbons overlap
        # without outlining a rectangular grid across the ocean.
        edge = math.sin(v * math.pi) ** 1.7
        filament = .5 + .5 * math.sin(v * 55 + math.sin(u * 12) * 2.5)
        broken = .30 + .70 * smooth(x, y, 7, 73)
        alpha = edge * broken * (.25 + .75 * filament)
        shade = .74 + .26 * filament
    elif material == 'FIN':
        rib = abs(math.sin((u * 13 + (v - .5) * 2) * math.pi)) ** 12
        edge = math.sin(v * math.pi) ** .28
        shade = .55 + .35 * rib + .10 * grain
        alpha = (.46 + .54 * rib) * edge
    elif material == 'BLOOM':
        # Periodic porous water light. Adjacent world-space tiles meet without
        # rectangular alpha cuts; the habitat field supplies their broad taper.
        field = (.50 + .18 * math.sin(math.tau * (u * 3 + .3 * math.sin(v * math.tau * 2)))
                 + .16 * math.cos(math.tau * (v * 4 + .2 * math.sin(u * math.tau)))
                 + .12 * math.sin(math.tau * (u * 5 + v * 3)))
        pores = abs(math.sin(u * math.tau * 5 + math.sin(v * math.tau * 2))
                    * math.sin(v * math.tau * 6 + math.sin(u * math.tau * 3)))
        alpha = clamp(.16 + .64 * field) * (.35 + .65 * pores)
        shade = .78 + .22 * field
    value = int(clamp(shade)*255)
    return bytes((value, value, value, int(clamp(alpha)*255)))

def main():
    root = Path(__file__).resolve().parent.parent
    textures = root / 'src/client/resources/assets/overhead/textures'
    source_sets = [(textures / name, json.loads((textures / name / 'manifest.json').read_text('utf-8')))
                   for name in ('particular', 'enchanted_books', 'aaa_particles')]
    for sources, manifest in source_sets:
        if manifest['atlas'] != {'size': SIZE, 'tileSize': TILE, 'columns': COLUMNS,
                                 'minimumTransparentPadding': 1, 'originalMaterialSlots': len(MATERIALS)}:
            raise ValueError(f'Manifest and renderer atlas layouts differ: {sources}')
    atlas = Image.new('RGBA', (SIZE, SIZE))
    for slot, material in enumerate(MATERIALS):
        pixels = b''.join(pixel(material, x, y) for y in range(TILE) for x in range(TILE))
        tile = Image.frombytes('RGBA', (TILE, TILE), pixels)
        atlas.paste(tile, ((slot % COLUMNS) * TILE, (slot // COLUMNS) * TILE))
    occupied = set(range(len(MATERIALS)))
    for sources, manifest in source_sets:
        for entry in manifest['files']:
            original = sources / entry['filename']
            if hashlib.sha256(original.read_bytes()).hexdigest() != entry['sha256']:
                raise ValueError(f'Imported source differs from its committed hash: {original}')
            slot = entry['slot']
            if slot in occupied or not 0 <= slot < COLUMNS ** 2:
                raise ValueError(f'Duplicate or out-of-bounds atlas slot: {slot}')
            occupied.add(slot)
            image = Image.open(original).convert('RGBA')
            if list(image.size) != entry['sourceSize']:
                raise ValueError(f'Unexpected sprite dimensions: {original}')
            if entry.get('resampling') == 'LANCZOS':
                if entry.get('alphaMode') != 'preserve-source-alpha':
                    raise ValueError(f'Unknown soft-sprite alpha adaptation: {original}')
                image = image.resize(tuple(entry['targetSize']), Image.Resampling.LANCZOS)
            else:
                scale = entry['integerScale']
                image = image.resize((image.width * scale, image.height * scale), Image.Resampling.NEAREST)
            x, y = entry['tileOffset']
            if x < 1 or y < 1 or x + image.width >= TILE or y + image.height >= TILE:
                raise ValueError(f'Sprite has no transparent gutter: {original}')
            # Paste RGBA directly, without an alpha mask: applying the mask here would
            # multiply semi-transparent pixels twice and change the original sprite.
            atlas.paste(image, ((slot % COLUMNS) * TILE + x, (slot // COLUMNS) * TILE + y))
    if occupied != set(range(66)):
        raise ValueError('Expected exactly the first 66 occupied atlas slots after all image sources')
    target = root / 'src/client/resources/assets/overhead/textures/misc/materials.png'
    target.parent.mkdir(parents=True, exist_ok=True)
    atlas.save(target, format='PNG', optimize=False, compress_level=9)
    imported = sum(len(manifest['files']) for _, manifest in source_sets)
    print(f'{target}: {target.stat().st_size} bytes; {len(MATERIALS)} original tiles, '
          f'{imported} imported frames from {len(source_sets)} licensed sources')


if __name__ == '__main__':
    main()
