"""Extract compressed views and independent lossless meshoptimizer v1.0 decodes from gltfpack GLBs."""
import argparse
import ctypes as c
import json
import struct
from pathlib import Path

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument('library', type=Path)
parser.add_argument('destination', type=Path)
parser.add_argument('files', type=Path, nargs='+')
args = parser.parse_args()
lib = c.CDLL(str(args.library.resolve()))
decoders = {mode: getattr(lib, 'meshopt_decode' + name) for mode, name in
            [('ATTRIBUTES','VertexBuffer'), ('TRIANGLES','IndexBuffer'), ('INDICES','IndexSequence')]}
for decode in decoders.values():
    decode.argtypes = [c.c_void_p, c.c_size_t, c.c_size_t, c.c_void_p, c.c_size_t]
    decode.restype = c.c_int

args.destination.mkdir(parents=True, exist_ok=True)
with (args.destination / 'manifest.txt').open('w') as manifest:
    for path in args.files:
        raw = path.read_bytes()
        size, tag = struct.unpack_from('<II', raw, 12)
        assert tag == 0x4e4f534a
        root = json.loads(raw[20:20 + size])
        blob = memoryview(raw)[28 + size:]
        for index, view in enumerate(root['bufferViews']):
            extensions = view.get('extensions', {})
            ext = extensions.get('EXT_meshopt_compression') or extensions.get('KHR_meshopt_compression')
            if ext is None:
                continue
            assert ext['buffer'] == 0
            mode, count, stride = ext['mode'], ext['count'], ext['byteStride']
            offset = ext.get('byteOffset', 0)
            encoded = bytes(blob[offset:offset + ext['byteLength']])
            assert len(encoded) == ext['byteLength'] and count * stride == view['byteLength']
            data = c.create_string_buffer(view['byteLength'])
            if decoders[mode](data, count, stride, encoded, len(encoded)):
                raise ValueError(f'{path}, view {index}: native decode failed')
            stem = f'{path.stem}-{index}'
            (args.destination / (stem + '.encoded')).write_bytes(encoded)
            (args.destination / (stem + '.raw')).write_bytes(data.raw)
            print(mode, count, stride, stem, file=manifest)
            # Sequence benchmark uses the identical index values as the triangle benchmark.
            if mode == 'TRIANGLES' and stride == 4:
                seq = c.create_string_buffer(count * 5 + 5)
                n = lib.meshopt_encodeIndexSequence(seq, len(seq), data, count)
                assert n > 0
                name = stem + '-sequence'
                (args.destination / (name + '.encoded')).write_bytes(seq.raw[:n])
                (args.destination / (name + '.raw')).write_bytes(data.raw)
                print('INDICES', count, stride, name, file=manifest)
