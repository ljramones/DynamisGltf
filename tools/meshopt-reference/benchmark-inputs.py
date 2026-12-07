"""Build six native benchmark streams from the same corpus vertex and triangle arrays."""
import argparse
import ctypes as c
from pathlib import Path

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument('library', type=Path)
parser.add_argument('views', type=Path)
parser.add_argument('destination', type=Path)
parser.add_argument('vertex_view')
parser.add_argument('triangle_view')
args = parser.parse_args()
lib = c.CDLL(str(args.library.resolve()))
views = {row.split()[3]: row.split() for row in (args.views/'manifest.txt').read_text().splitlines()}
args.destination.mkdir(parents=True, exist_ok=True)
with (args.destination/'manifest.txt').open('w') as manifest:
    for version in range(2):
        lib.meshopt_encodeIndexVersion(version)
        for mode, name in [('ATTRIBUTES','positions'), ('TRIANGLES','triangles'), ('INDICES','sequence')]:
            stem = args.vertex_view if mode == 'ATTRIBUTES' else args.triangle_view
            source_mode, count, stride, _ = views[stem]
            count, stride = int(count), int(stride)
            raw = (args.views/(stem+'.raw')).read_bytes()
            assert len(raw) == count * stride
            if mode == 'ATTRIBUTES':
                assert source_mode == 'ATTRIBUTES'
                size = lib.meshopt_encodeVertexBufferBound(count, stride)
                dst = c.create_string_buffer(size)
                n = lib.meshopt_encodeVertexBufferLevel(dst, size, raw, count, stride, 2, version)
            else:
                assert source_mode == 'TRIANGLES' and stride == 4
                size = count*6+32
                dst = c.create_string_buffer(size)
                encoder = lib.meshopt_encodeIndexBuffer if mode == 'TRIANGLES' else lib.meshopt_encodeIndexSequence
                n = encoder(dst,size,raw,count)
            assert n > 0
            stream = f'{name}-v{version}'
            (args.destination/(stream+'.encoded')).write_bytes(dst.raw[:n])
            print(mode, count, stride, stream, file=manifest)
