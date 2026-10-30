"""Measure native early-route light pixels using strict integrated mesh OFF/ON controls.

Pillow and NumPy are needed only when reading images, never to validate evidence or run guard tests.
No image/video is modified. Stationary calibration is not a synchronized moving OFF traversal.
"""
import argparse
import json
from pathlib import Path

from early_ocean_pixels import digest, evidence_path, validate_pixel_report


def bright_mask(red, green, blue):
    return (green >= 100) & (blue >= 90) & (green * 5 > red * 6)


def crop_start(height):
    return height // 4


def count_rgb_rows(rows):
    """Tiny CPU fixtures exercise exactly the crop and scalar RGB predicate used by the array path."""
    return sum(bool(bright_mask(*pixel)) for row in rows[crop_start(len(rows)):] for pixel in row)


def bright_pixels(path):
    import numpy as np
    from PIL import Image
    with Image.open(path) as image:
        pixels = np.asarray(image.convert('RGB'), dtype=np.int16)
    water = pixels[crop_start(pixels.shape[0]):]
    return int(np.count_nonzero(bright_mask(water[:, :, 0], water[:, :, 1], water[:, :, 2])))


def distribution(values):
    values = sorted(values)
    return {'minimum': values[0], 'p10': values[len(values) // 10], 'median': values[len(values) // 2], 'maximum': values[-1]}


def measure(root):
    root = root.absolute()
    report_path = evidence_path(root, 'early-ocean-report.json', '.json')
    report = json.loads(report_path.read_text('utf-8'))
    controls = validate_pixel_report(report, root)
    off = {x['file']: bright_pixels(x['path']) for x in controls['off']}
    required = max(8, max(off.values()) + 1)
    on = [{'file': x['file'], 'brightCyanPixels': bright_pixels(x['path']), 'view': x['view'], 'station': x['station']} for x in controls['on']]
    for row in on:
        row['lightAboveStationaryBackgroundFloor'] = row['brightCyanPixels'] >= required
    videos = []
    for video in report['nativeGameplayVideos']:
        ledger_path = evidence_path(root, video['timestamps'], '.json')
        timeline = json.loads(ledger_path.read_text('utf-8'))['frames']
        samples = []; longest_gap = 0.; gap_start = None
        for frame in timeline:
            count = bright_pixels(evidence_path(root, ledger_path.parent / frame['file'], '.png'))
            present = count >= required
            if not present and gap_start is None: gap_start = frame['seconds']
            if present and gap_start is not None:
                longest_gap = max(longest_gap, frame['seconds'] - gap_start); gap_start = None
            samples.append({'frame': frame['index'], 'clientTick': frame['clientTick'], 'routeDistance': frame['routeDistance'],
                            'seconds': frame['seconds'], 'brightCyanPixels': count, 'lightPresent': present})
        if gap_start is not None: longest_gap = max(longest_gap, timeline[-1]['seconds'] - gap_start)
        videos.append({'video': Path(video['video']).name, 'frames': len(samples),
                       'lightPresentFraction': sum(s['lightPresent'] for s in samples) / len(samples),
                       'longestEmptyGapSeconds': longest_gap,
                       'brightCyanPixelDistribution': distribution([s['brightCyanPixels'] for s in samples]), 'samples': samples})
    return {'schemaVersion': 1, 'status': 'native_light_pixels_measured_recognizable_anatomy_not_measured',
            'sourceReportSha256': digest(report_path), 'productionJarSha256': report['runtimeIdentity']['evidenceJarSha256'],
            'qaSourceSha256': report['runtimeIdentity']['qaHarness']['sourceSha256'],
            'qaClassSha256': report['runtimeIdentity']['qaHarness']['classSha256'], 'routeSha256': report['routeSha256'],
            'method': 'Every original native PNG; bottom75percent water crop; green>=100,blue>=90,green*5>red*6; required count=max(8,max12 stationary meshOFF counts+1). Images and videos are read-only.',
            'limits': 'Stationary OFF/ON/OFF frames calibrate native water/background particles at three fixed terrain stations per view. They are not synchronized moving off-control footage. The hide switch changes only submitted Overhead mesh; the existing scene freeze clears Overhead-owned ambient particles (native and soft replacements) equally for ON and OFF. Vanilla/background particles, tint and fog remain. Light pixels do not prove recognizable fish/jellyfish or exact effect counts.',
            'offControls': off, 'pairedOnControls': on, 'allPairedOnControlsAboveFloor': all(x['lightAboveStationaryBackgroundFloor'] for x in on),
            'requiredPixels': required, 'videos': videos}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('evidence_directory', type=Path)
    parser.add_argument('--output', type=Path, required=True)
    args = parser.parse_args()
    output = args.output.absolute()
    if output.suffix.lower() != '.json' or not output.parent.is_dir() or output.exists():
        raise ValueError('Choose a fresh JSON report in an existing explicit directory')
    for part in (output, *output.parents):
        if part.is_symlink() or hasattr(part, 'is_junction') and part.is_junction():
            raise ValueError('Output cannot traverse links')
    result = measure(args.evidence_directory)
    with output.open('x', encoding='utf-8') as stream: json.dump(result, stream, indent=2); stream.write('\n')
    print('Native early light-pixel report written; stationary controls do not establish recognizable anatomy.')


if __name__ == '__main__':
    main()
