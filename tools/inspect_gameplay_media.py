#!/usr/bin/env python3
"""Read-only, bounded PNG/AVC-MP4 container metadata inspection; standard library only.

Inputs are explicit files, never directories. No image/video decoding or editing occurs.
Reports contain no metadata values or absolute paths. A metadata-clean container does
not establish that visible pixels or the encoded media payload contain no private data.
"""
import argparse
import hashlib
import json
import os
from pathlib import Path
import stat
import struct
import sys
import zlib

MAX_FILE_BYTES = 512 * 1024 * 1024
MAX_CHUNK_BYTES = 32 * 1024 * 1024
MAX_METADATA_BYTES = 64 * 1024
MAX_ITEMS = 100_000
MAX_DEPTH = 12
PNG_SIGNATURE = b'\x89PNG\r\n\x1a\n'


class Rejected(Exception):
    """Only fixed categorical codes are ever exposed to callers."""


class Inspector:
    def __init__(self, stream, size):
        self.stream, self.size = stream, size
        self.findings = []
        self.review = False
        self.items = 0
        self.seen = {}

    def fail(self, code):
        raise Rejected(code)

    def read(self, offset, length):
        if offset < 0 or length < 0 or offset + length > self.size:
            self.fail('structure.truncated')
        self.stream.seek(offset)
        value = self.stream.read(length)
        if len(value) != length:
            self.fail('structure.truncated')
        return value

    def counted(self):
        self.items += 1
        if self.items > MAX_ITEMS:
            self.fail('structure.too_many_items')

    def digest(self, offset, length):
        digest = hashlib.sha256()
        while length:
            part = self.read(offset, min(length, 256 * 1024))
            digest.update(part)
            offset += len(part)
            length -= len(part)
        return digest.hexdigest()

    def metadata(self, kind, offset, length, review=True):
        if length > MAX_METADATA_BYTES:
            self.fail('metadata.oversized')
        self.findings.append({'type': kind, 'sha256': self.digest(offset, length), 'size_bytes': length})
        self.review |= review

    def png(self):
        offset, header, image, image_closed, ended, image_bytes = 8, False, False, False, False, 0
        known_ancillary = {b'tEXt', b'zTXt', b'iTXt', b'eXIf', b'tIME', b'gAMA', b'sRGB',
                           b'pHYs', b'cHRM', b'sBIT', b'bKGD', b'tRNS', b'sPLT', b'hIST', b'dSIG'}
        while offset < self.size:
            self.counted()
            length, kind = struct.unpack('>I4s', self.read(offset, 8))
            if length > MAX_CHUNK_BYTES:
                self.fail('png.oversized_chunk')
            if not all(65 <= c <= 90 or 97 <= c <= 122 for c in kind) or not 65 <= kind[2] <= 90:
                self.fail('png.invalid_chunk_type')
            start, end = offset + 8, offset + 12 + length
            if end > self.size:
                self.fail('png.truncated_chunk')
            crc, cursor, remaining = zlib.crc32(kind), start, length
            while remaining:
                part = self.read(cursor, min(remaining, 256 * 1024))
                crc = zlib.crc32(part, crc)
                cursor += len(part)
                remaining -= len(part)
            if crc & 0xffffffff != struct.unpack('>I', self.read(start + length, 4))[0]:
                self.fail('png.crc_mismatch')
            if not header and kind != b'IHDR':
                self.fail('png.missing_initial_ihdr')
            if kind == b'IHDR':
                if header or offset != 8 or length != 13:
                    self.fail('png.invalid_ihdr')
                width, height, depth, color, compression, filtering, interlace = struct.unpack('>IIBBBBB', self.read(start, 13))
                if not width or not height or width * height > 64_000_000:
                    self.fail('png.invalid_dimensions')
                if depth != 8 or color not in (2, 6) or compression or filtering or interlace:
                    self.fail('png.unsupported_image_structure')
                header = True
            elif kind == b'IDAT':
                if image_closed:
                    self.fail('png.noncontiguous_idat')
                image, image_bytes = True, image_bytes + length
            elif kind == b'IEND':
                if length or not image or not image_bytes or end != self.size:
                    self.fail('png.invalid_iend')
                ended = True
            else:
                if image:
                    image_closed = True
                if kind not in known_ancillary:
                    self.fail('png.unsupported_chunk')
                category = {b'eXIf': 'exif', b'tEXt': 'text', b'iTXt': 'text',
                            b'zTXt': 'compressed_text', b'tIME': 'timestamp'}.get(kind, 'ancillary')
                self.metadata('png.metadata.' + category, start, length)
            offset = end
        if not header or not image or not ended:
            self.fail('png.incomplete_structure')

    def atoms(self, start, end, parent=b'', depth=0):
        if depth > MAX_DEPTH:
            self.fail('mp4.excessive_nesting')
        offset, children = start, 0
        while offset < end:
            self.counted()
            if end - offset < 8:
                self.fail('mp4.truncated_atom_header')
            length, kind = struct.unpack('>I4s', self.read(offset, 8))
            header = 8
            if length == 1:
                if end - offset < 16:
                    self.fail('mp4.truncated_extended_header')
                length, header = struct.unpack('>Q', self.read(offset + 8, 8))[0], 16
            elif length == 0:
                if parent or kind != b'mdat':
                    self.fail('mp4.unsupported_open_ended_atom')
                length = end - offset
            if length < header or offset + length > end:
                self.fail('mp4.invalid_atom_bounds')
            payload, finish = offset + header, offset + length
            if kind != b'mdat' and length > MAX_CHUNK_BYTES:
                self.fail('mp4.oversized_atom')
            self.atom(kind, payload, finish, parent, depth)
            offset = finish
            children += 1
        return children

    def atom(self, kind, start, end, parent, depth):
        length = end - start
        if kind == b'uuid':
            self.fail('mp4.metadata.uuid')
        personal = {b'\xa9nam', b'\xa9ART', b'\xa9alb', b'\xa9cmt', b'\xa9day', b'\xa9gen', b'\xa9wrt',
                    b'\xa9grp', b'\xa9xyz', b'aART', b'cprt', b'desc', b'ldes', b'loci', b'name',
                    b'auth', b'titl', b'dscp', b'perf', b'xml ', b'bxml', b'XMP_', b'----'}
        if kind in personal:
            self.fail('mp4.metadata.personal_text_or_location')
        parents = {b'moov': {b''}, b'trak': {b'moov'}, b'mdia': {b'trak'}, b'minf': {b'mdia'},
                   b'stbl': {b'minf'}, b'edts': {b'trak'}, b'dinf': {b'minf'}, b'udta': {b'moov',b'trak'},
                   b'meta': {b'udta'}, b'ilst': {b'meta'}, b'mvhd': {b'moov'}, b'tkhd': {b'trak'},
                   b'mdhd': {b'mdia'}, b'hdlr': {b'mdia',b'meta'}, b'dref': {b'dinf'},
                   b'vmhd': {b'minf'}, b'elst': {b'edts'}, b'stsd': {b'stbl'}, b'stts': {b'stbl'},
                   b'ctts': {b'stbl'}, b'stsc': {b'stbl'}, b'stsz': {b'stbl'}, b'stco': {b'stbl'},
                   b'co64': {b'stbl'}, b'stss': {b'stbl'}, b'ftyp': {b''}, b'mdat': {b''}}
        if kind in parents and parent not in parents[kind]:
            self.fail('mp4.unsupported_atom_placement')
        containers = {b'moov', b'trak', b'mdia', b'minf', b'stbl', b'edts', b'dinf', b'udta', b'ilst'}
        if kind in containers:
            if not length:
                self.fail('mp4.empty_container')
            self.seen[kind] = self.seen.get(kind, 0) + 1
            self.atoms(start, end, kind, depth + 1)
        elif kind == b'meta':
            if length < 4 or self.read(start, 4) != b'\0' * 4:
                self.fail('mp4.unsupported_meta_fullbox')
            if not self.atoms(start + 4, end, kind, depth + 1):
                self.fail('mp4.empty_meta')
        elif parent == b'ilst':
            if kind != b'\xa9too':
                self.fail('mp4.metadata.unsupported_tag')
            if self.atoms(start, end, kind, depth + 1) != 1:
                self.fail('mp4.invalid_encoder_tag')
        elif kind == b'data' and parent == b'\xa9too':
            if length < 8 or self.read(start, 4) != b'\0\0\0\1':
                self.fail('mp4.unsupported_encoder_data')
            self.metadata('mp4.metadata.encoder', start + 8, length - 8)
        elif kind == b'ftyp' and not parent:
            if length < 8 or length > MAX_METADATA_BYTES or (length - 8) % 4:
                self.fail('mp4.invalid_ftyp')
            brands = self.read(start, length)
            known = {b'isom', b'iso2', b'iso4', b'iso5', b'iso6', b'mp41', b'mp42', b'avc1'}
            if brands[:4] not in known or any(brands[i:i+4] not in known for i in range(8, length, 4)):
                self.fail('mp4.unsupported_brand')
            self.seen[kind] = self.seen.get(kind, 0) + 1
            self.metadata('mp4.metadata.container_brand', start, length, False)
        elif kind == b'mdat' and not parent:
            if not length:
                self.fail('mp4.empty_media_payload')
            self.seen[kind] = self.seen.get(kind, 0) + 1
        elif kind == b'free':
            if length and any(self.read(start, length)):
                self.fail('mp4.nonzero_padding')
        elif kind in (b'mvhd', b'tkhd', b'mdhd'):
            self.timestamps(kind, start, length)
        elif kind == b'hdlr':
            if length < 24 or self.read(start, 4) != b'\0' * 4:
                self.fail('mp4.invalid_handler')
            if self.read(start + 8, 4) not in (b'vide', b'mdir'):
                self.fail('mp4.unsupported_handler')
            if length > 24 and any(self.read(start + 24, length - 24)):
                self.metadata('mp4.metadata.handler', start + 24, length - 24)
        elif kind == b'dref':
            if length < 8 or self.read(start, 4) != b'\0' * 4 or struct.unpack('>I', self.read(start+4,4))[0] != 1:
                self.fail('mp4.unsupported_data_reference')
            if self.atoms(start + 8, end, kind, depth + 1) != 1:
                self.fail('mp4.invalid_data_reference_count')
        elif kind == b'url ' and parent == b'dref':
            if length != 4 or self.read(start, 4) != b'\0\0\0\1':
                self.fail('mp4.metadata.external_data_reference')
        elif kind == b'stsd':
            if length < 8 or self.read(start, 4) != b'\0' * 4 or struct.unpack('>I', self.read(start+4,4))[0] != 1:
                self.fail('mp4.unsupported_sample_descriptions')
            if self.atoms(start + 8, end, kind, depth + 1) != 1:
                self.fail('mp4.invalid_sample_description_count')
        elif kind == b'avc1' and parent == b'stsd':
            if length < 78:
                self.fail('mp4.truncated_visual_sample')
            name = self.read(start + 42, 32)
            if name[0] > 31 or any(name[name[0]+1:]):
                self.fail('mp4.invalid_compressor_name')
            if name[0]:
                self.metadata('mp4.metadata.encoder', start + 43, name[0])
            self.atoms(start + 78, end, kind, depth + 1)
        elif kind == b'avcC' and parent == b'avc1':
            if length < 7 or self.read(start, 1) != b'\1':
                self.fail('mp4.invalid_avc_configuration')
            self.seen[kind] = self.seen.get(kind, 0) + 1
        elif kind in (b'pasp', b'btrt') and parent == b'avc1':
            if length != (8 if kind == b'pasp' else 12):
                self.fail('mp4.invalid_visual_extension')
        elif kind == b'colr' and parent == b'avc1':
            if (length, self.read(start, min(4,length))) not in ((10,b'nclc'),(11,b'nclx')):
                self.fail('mp4.unsupported_color_metadata')
        elif kind == b'vmhd':
            if length != 12 or self.read(start,4) != b'\0\0\0\1':
                self.fail('mp4.invalid_video_header')
        elif kind in (b'stts', b'ctts', b'stsc', b'stco', b'co64', b'stss', b'elst'):
            self.table(kind, start, length)
        elif kind == b'stsz':
            if length < 12 or self.read(start,4) != b'\0'*4:
                self.fail('mp4.invalid_sample_sizes')
            size, count = struct.unpack('>II', self.read(start+4,8))
            if length != 12 + (count * 4 if size == 0 else 0):
                self.fail('mp4.invalid_sample_sizes')
        else:
            self.fail('mp4.unsupported_atom')

    def timestamps(self, kind, start, length):
        if length < 4:
            self.fail('mp4.truncated_timestamp_header')
        version = self.read(start, 1)[0]
        widths = {0: (4, {b'mvhd':100,b'tkhd':84,b'mdhd':24}),
                  1: (8, {b'mvhd':112,b'tkhd':96,b'mdhd':36})}
        if version not in widths or length != widths[version][1][kind]:
            self.fail('mp4.unsupported_timestamp_header')
        width = widths[version][0]
        if any(self.read(start+4,width*2)):
            self.fail('mp4.metadata.nonzero_creation_or_modification_timestamp')
        self.seen[kind] = self.seen.get(kind, 0) + 1

    def table(self, kind, start, length):
        if length < 8:
            self.fail('mp4.truncated_table')
        version, flags = self.read(start, 1)[0], self.read(start+1,3)
        if flags != b'\0'*3 or version not in ((0,1) if kind in (b'elst',b'ctts') else (0,)):
            self.fail('mp4.unsupported_table_version')
        count = struct.unpack('>I', self.read(start+4,4))[0]
        stride = {b'stts':8,b'ctts':8,b'stsc':12,b'stco':4,b'co64':8,b'stss':4,
                  b'elst':20 if version else 12}[kind]
        if length != 8 + count * stride:
            self.fail('mp4.invalid_table_size')

    def mp4(self):
        self.atoms(0, self.size)
        if self.seen.get(b'ftyp') != 1 or self.seen.get(b'moov') != 1 or not self.seen.get(b'mdat'):
            self.fail('mp4.incomplete_top_level')
        if self.seen.get(b'mvhd') != 1 or not all(self.seen.get(k) for k in (b'trak',b'tkhd',b'mdhd',b'avcC')):
            self.fail('mp4.incomplete_video_structure')
        self.findings.append({'type':'mp4.creation_and_modification_timestamps_zero'})
        self.findings.append({'type':'mp4.encoded_payload_and_visible_pixels_not_inspected'})


def inspect_file(path):
    path = Path(path)
    result = {'basename': path.name, 'sha256': None, 'size_bytes': None,
              'metadata_status': 'rejected', 'findings': []}
    inspector = None
    try:
        if not stat.S_ISREG(path.stat().st_mode):
            raise Rejected('file.not_a_regular_file')
        with path.open('rb') as stream:
            before = os.fstat(stream.fileno())
            if not stat.S_ISREG(before.st_mode):
                raise Rejected('file.not_a_regular_file')
            result['size_bytes'] = before.st_size
            if before.st_size > MAX_FILE_BYTES:
                raise Rejected('file.oversized')
            inspector = Inspector(stream, before.st_size)
            result['sha256'] = inspector.digest(0,before.st_size)
            prefix = inspector.read(0,min(8,before.st_size))
            if prefix == PNG_SIGNATURE:
                inspector.png()
            elif len(prefix) == 8 and prefix[4:] == b'ftyp':
                inspector.mp4()
            else:
                raise Rejected('file.unsupported_format')
            after = os.fstat(stream.fileno())
            if before.st_size != after.st_size or before.st_mtime_ns != after.st_mtime_ns:
                raise Rejected('file.changed_during_inspection')
            result['metadata_status'] = 'review_required' if inspector.review else 'clean'
    except Rejected as error:
        result['findings'].append({'type': str(error)})
    except (OSError, ValueError, struct.error, OverflowError):
        result['findings'].append({'type': 'file.unreadable_or_invalid_structure'})
    if inspector:
        result['findings'] = inspector.findings + result['findings']
    return result


def main(argv=None):
    class SafeParser(argparse.ArgumentParser):
        def error(self, message):
            print('inspection_arguments_invalid',file=sys.stderr)
            raise SystemExit(2)

    parser = SafeParser(prog='inspect_gameplay_media.py',description=__doc__)
    parser.add_argument('inputs', nargs='+', type=Path, help='Explicit PNG/MP4 files; directories are never scanned')
    parser.add_argument('--output', required=True, type=Path, help='JSON report destination')
    args = parser.parse_args(argv)
    # Refuse accidental replacement of any input. Paths are compared locally and never reported.
    try:
        conflict = any(args.output.resolve() == value.resolve()
                       or args.output.exists() and value.exists() and os.path.samefile(args.output,value)
                       for value in args.inputs)
    except (OSError,ValueError):
        print('inspection_output_invalid',file=sys.stderr)
        return 2
    if conflict:
        print('inspection_output_conflicts_with_input',file=sys.stderr)
        return 2
    report = {'schema_version':1,'files':[inspect_file(value) for value in args.inputs]}
    try:
        args.output.parent.mkdir(parents=True,exist_ok=True)
        args.output.write_text(json.dumps(report,indent=2,ensure_ascii=True)+'\n',encoding='utf-8')
    except OSError:
        print('inspection_output_failed',file=sys.stderr)
        return 2
    return 0 if all(value['metadata_status'] == 'clean' for value in report['files']) else 1


if __name__ == '__main__':
    raise SystemExit(main())
