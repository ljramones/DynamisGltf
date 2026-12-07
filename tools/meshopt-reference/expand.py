"""Materialize a GLB's compressed bufferViews with native meshoptimizer v1.0."""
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
args.destination.mkdir(parents=True, exist_ok=True)
lib = c.CDLL(str(args.library.resolve()))
exts = ('EXT_meshopt_compression', 'KHR_meshopt_compression')
decoders = {key: getattr(lib, 'meshopt_decode' + suffix) for key, suffix in
            [('ATTRIBUTES','VertexBuffer'),('TRIANGLES','IndexBuffer'),('INDICES','IndexSequence')]}
filters = {key: getattr(lib, 'meshopt_decodeFilter' + suffix) for key, suffix in
           [('OCTAHEDRAL','Oct'),('QUATERNION','Quat'),('EXPONENTIAL','Exp'),('COLOR','Color')]}
for fn in decoders.values():
    fn.argtypes = [c.c_void_p,c.c_size_t,c.c_size_t,c.c_void_p,c.c_size_t]
    fn.restype = c.c_int
for fn in filters.values():
    fn.argtypes = [c.c_void_p,c.c_size_t,c.c_size_t]
    fn.restype = None

def expand(path):
    raw = path.read_bytes()
    n, typ = struct.unpack_from('<II',raw,12)
    assert typ == 0x4e4f534a
    doc = json.loads(raw[20:20+n])
    binary = raw[28+n:]
    flat = bytearray()
    decoded = 0
    for view in doc['bufferViews']:
        compression = next((view.get('extensions',{}).pop(k) for k in exts if k in view.get('extensions',{})), None)
        if view.get('extensions') == {}: del view['extensions']
        if compression:
            e = compression
            assert e['buffer'] == 0
            count, stride = e['count'], e['byteStride']
            pos = e.get('byteOffset',0)
            stream = binary[pos:pos+e['byteLength']]
            dst = c.create_string_buffer(stride*count)
            assert len(dst) == view['byteLength']
            assert decoders[e['mode']](dst,count,stride,stream,len(stream)) == 0
            if e.get('filter', 'NONE') != 'NONE': filters[e['filter']](dst,count,stride)
            data = dst.raw
            decoded += 1
        else:
            assert view['buffer'] == 0
            pos = view.get('byteOffset',0)
            data = binary[pos:pos+view['byteLength']]
        view['buffer'], view['byteOffset'] = 0, len(flat)
        flat.extend(data)
        flat.extend(bytes(-len(flat)%4))
    assert decoded
    doc['buffers'] = [{'byteLength':len(flat)}]
    for field in ('extensionsRequired','extensionsUsed'):
        if field in doc:
            doc[field] = [x for x in doc[field] if x not in exts]
            if not doc[field]: del doc[field]
    j = json.dumps(doc,separators=(',',':')).encode()
    j += b' '*(-len(j)%4)
    output = args.destination / (path.stem + '-native.glb')
    output.write_bytes(struct.pack('<4sIIII',b'glTF',2,28+len(j)+len(flat),len(j),0x4e4f534a)
                       +j+struct.pack('<II',len(flat),0x004e4942)+flat)
    print(output, decoded, 'native views')

for path in args.files:
    expand(path)
