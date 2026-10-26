"""Synthetic container fixtures exercise privacy output and fail-closed parsing without media decoding."""
import contextlib
import hashlib
import importlib.util
import io
import json
import os
from pathlib import Path
import struct
import tempfile
import unittest
import zlib

spec = importlib.util.spec_from_file_location('gameplay_media', Path(__file__).resolve().parents[1] / 'inspect_gameplay_media.py')
module = importlib.util.module_from_spec(spec)
spec.loader.exec_module(module)


def chunk(kind, payload=b''):
    return struct.pack('>I',len(payload))+kind+payload+struct.pack('>I',zlib.crc32(kind+payload)&0xffffffff)


def png(extra=b''):
    header = struct.pack('>IIBBBBB',2,1,8,6,0,0,0)
    return module.PNG_SIGNATURE+chunk(b'IHDR',header)+extra+chunk(b'IDAT',zlib.compress(b'\0'+b'\0'*8))+chunk(b'IEND')


def atom(kind, payload=b'', extended=False):
    return (struct.pack('>I4sQ',1,kind,len(payload)+16) if extended else struct.pack('>I4s',len(payload)+8,kind))+payload


def full_header(kind, timestamp=0, version=0):
    sizes = {b'mvhd':(100,112),b'tkhd':(84,96),b'mdhd':(24,36)}
    data = bytearray(sizes[kind][version])
    data[0] = version
    width = 8 if version else 4
    data[4:4+width] = timestamp.to_bytes(width,'big')
    return atom(kind,data)


def mp4(metadata=b'', timestamp=0, version=0, compressor=b'', handler=b''):
    visual = bytearray(78)
    visual[6:8] = b'\0\1'
    visual[42] = len(compressor)
    visual[43:43+len(compressor)] = compressor
    visual += atom(b'avcC',b'\1\x64\0\x28\xff\xe0\0')+atom(b'pasp',struct.pack('>II',1,1))
    stsd = atom(b'stsd',b'\0'*4+struct.pack('>I',1)+atom(b'avc1',visual))
    tables = stsd+b''.join(atom(kind,b'\0'*8) for kind in (b'stts',b'stsc',b'stco'))+atom(b'stsz',b'\0'*12)
    data_ref = atom(b'dinf',atom(b'dref',b'\0'*4+struct.pack('>I',1)+atom(b'url ',b'\0\0\0\1')))
    hdlr = atom(b'hdlr',b'\0'*8+b'vide'+b'\0'*12+handler)
    minf = atom(b'minf',atom(b'vmhd',b'\0\0\0\1'+b'\0'*8)+data_ref+atom(b'stbl',tables))
    mdia = atom(b'mdia',full_header(b'mdhd',timestamp,version)+hdlr+minf)
    moov = atom(b'moov',full_header(b'mvhd',timestamp,version)+atom(b'trak',full_header(b'tkhd',timestamp,version)+mdia)+metadata)
    return atom(b'ftyp',b'isom'+b'\0'*4+b'isomiso2avc1mp41')+atom(b'free')+moov+atom(b'mdat',b'encoded-payload')


class GameplayMediaTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)

    def inspect(self, content, name='frame.png'):
        path = self.root/name
        path.write_bytes(content)
        original = path.read_bytes()
        result = module.inspect_file(path)
        self.assertEqual(original,path.read_bytes(),'Inspection must never alter input bytes')
        self.assertEqual(hashlib.sha256(original).hexdigest(),result['sha256'])
        self.assertEqual(len(original),result['size_bytes'])
        return result

    @staticmethod
    def types(result):
        return [value['type'] for value in result['findings']]

    def test_clean_generated_png_and_split_idat_crc(self):
        self.assertEqual('clean',self.inspect(png())['metadata_status'])
        image = zlib.compress(b'\0'+b'\0'*8)
        split = module.PNG_SIGNATURE+chunk(b'IHDR',struct.pack('>IIBBBBB',2,1,8,6,0,0,0))
        split += chunk(b'IDAT',image[:3])+chunk(b'IDAT',image[3:])+chunk(b'IEND')
        self.assertEqual('clean',self.inspect(split)['metadata_status'])

    def test_png_text_and_exif_are_hash_only_and_require_review(self):
        secret = b'Creator\0private-name '+str(self.root/'fixture-world').encode('utf-8')
        for kind, category in ((b'tEXt','text'),(b'iTXt','text'),(b'zTXt','compressed_text'),(b'eXIf','exif')):
            result = self.inspect(png(chunk(kind,secret)))
            self.assertEqual('review_required',result['metadata_status'])
            self.assertIn('png.metadata.'+category,self.types(result))
            serialized = json.dumps(result)
            self.assertNotIn('private-name',serialized)
            self.assertNotIn('fixture-world',serialized)
            self.assertNotIn(str(self.root),serialized)
            self.assertEqual(hashlib.sha256(secret).hexdigest(),result['findings'][0]['sha256'])

    def test_png_truncation_crc_unknown_chunk_and_trailing_bytes_reject(self):
        broken = bytearray(png()); broken[-1] ^= 1
        cases = ((png()[:-2],'png.truncated_chunk'),(bytes(broken),'png.crc_mismatch'),
                 (png(chunk(b'abCD',b'unknown')),'png.unsupported_chunk'),
                 (png()+b'extra','png.invalid_iend'),
                 (module.PNG_SIGNATURE+struct.pack('>I4s',module.MAX_CHUNK_BYTES+1,b'IDAT'),'png.oversized_chunk'))
        for content, code in cases:
            result = self.inspect(content)
            self.assertEqual('rejected',result['metadata_status'])
            self.assertIn(code,self.types(result))

    def test_png_missing_idat_and_noncontiguous_idat_reject(self):
        header = module.PNG_SIGNATURE+chunk(b'IHDR',struct.pack('>IIBBBBB',2,1,8,6,0,0,0))
        for content in (header+chunk(b'IEND'),header+chunk(b'IDAT',b'a')+chunk(b'tEXt',b'a\0b')+chunk(b'IDAT',b'b')+chunk(b'IEND')):
            self.assertEqual('rejected',self.inspect(content)['metadata_status'])

    def test_clean_mp4_zero_timestamps_and_extended_size(self):
        for version in (0,1):
            result = self.inspect(mp4(version=version),'gameplay.mp4')
            self.assertEqual('clean',result['metadata_status'])
            self.assertIn('mp4.creation_and_modification_timestamps_zero',self.types(result))
        content = mp4()+atom(b'free',extended=True)
        self.assertEqual('clean',self.inspect(content,'gameplay.mp4')['metadata_status'])

    def test_mp4_encoder_handler_and_meta_fullbox_never_emit_values(self):
        secret = b'private-machine-name '+str(self.root/'fixture-world').encode('utf-8')
        meta = atom(b'udta',atom(b'meta',b'\0'*4+atom(b'ilst',atom(b'\xa9too',atom(b'data',b'\0\0\0\1'+b'\0'*4+secret)))))
        result = self.inspect(mp4(metadata=meta,compressor=b'private-name',handler=secret+b'\0'),'gameplay.mp4')
        self.assertEqual('review_required',result['metadata_status'])
        self.assertEqual(2,self.types(result).count('mp4.metadata.encoder'))
        self.assertIn('mp4.metadata.handler',self.types(result))
        for forbidden in ('private-machine','private-name','fixture-world',str(self.root)):
            self.assertNotIn(forbidden,json.dumps(result))

    def test_mp4_uuid_personal_tags_and_nonzero_creation_dates_reject(self):
        for extra, code in ((atom(b'uuid',b'secret'),'mp4.metadata.uuid'),
                            (atom(b'udta',atom(b'\xa9nam',b'secret')),'mp4.metadata.personal_text_or_location')):
            result = self.inspect(mp4(metadata=extra),'gameplay.mp4')
            self.assertEqual('rejected',result['metadata_status'])
            self.assertIn(code,self.types(result))
        for version in (0,1):
            result = self.inspect(mp4(timestamp=123,version=version),'gameplay.mp4')
            self.assertEqual('rejected',result['metadata_status'])
            self.assertIn('mp4.metadata.nonzero_creation_or_modification_timestamp',self.types(result))

    def test_mp4_unknown_truncated_oversized_and_unsupported_meta_reject(self):
        cases = (mp4()[:-1],mp4()+atom(b'zzzz'),mp4()+b'\0\0',
                 mp4(metadata=atom(b'udta',atom(b'meta',b'\1\0\0\0'))),
                 mp4()+struct.pack('>I4s',module.MAX_CHUNK_BYTES+1,b'free'))
        for content in cases:
            self.assertEqual('rejected',self.inspect(content,'gameplay.mp4')['metadata_status'])

    def test_cli_writes_sanitized_json_and_never_overwrites_inputs(self):
        source, output = self.root/'frame.png',self.root/'audit.json'
        source.write_bytes(png())
        self.assertEqual(0,module.main([str(source),'--output',str(output)]))
        report = json.loads(output.read_text())
        self.assertEqual('frame.png',report['files'][0]['basename'])
        self.assertNotIn(str(self.root),output.read_text())
        with contextlib.redirect_stderr(io.StringIO()):
            self.assertEqual(2,module.main([str(source),'--output',str(source)]))
        self.assertEqual(png(),source.read_bytes())
        alias = self.root/'hardlink.json'
        try:
            os.link(source,alias)
        except OSError:
            return
        with contextlib.redirect_stderr(io.StringIO()):
            self.assertEqual(2,module.main([str(source),'--output',str(alias)]))
        self.assertEqual(png(),source.read_bytes())

    def test_missing_inputs_and_directories_return_fixed_codes_without_paths(self):
        for path in (self.root/'private-name.png',self.root):
            result = module.inspect_file(path)
            self.assertEqual('rejected',result['metadata_status'])
            self.assertNotIn(str(self.root),json.dumps(result))


if __name__ == '__main__':
    unittest.main()
