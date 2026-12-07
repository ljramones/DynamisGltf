"""Generate lossless codec vectors with the supplied meshoptimizer v1.0 library."""
import ctypes as c
import random
import struct
import sys

lib = c.CDLL(sys.argv[1])
rng = random.Random(0x5354524d32)
def record(mode, stride, version, level, data, encoded):
    count = len(data) // stride
    decoded = c.create_string_buffer(len(data))
    suffix = dict(ATTRIBUTES='VertexBuffer', INDICES='IndexSequence', TRIANGLES='IndexBuffer')[mode]
    decode = getattr(lib, 'meshopt_decode'+suffix)
    assert decode(decoded, count, stride, encoded, len(encoded)) == 0
    print(mode, stride, version, level, encoded.hex(), decoded.raw.hex())

for version in (0, 1):
    lib.meshopt_encodeIndexVersion(version)
    for mode, indices in [('TRIANGLES', [0,1,2,2,1,3,0,2,4,4,2,5,231,49,102,102,49,99]*5),
                          ('INDICES', [3,99,1,100000,41,6,32,127,0]*13)]:
        suffix = 'IndexBuffer' if mode == 'TRIANGLES' else 'IndexSequence'
        data = struct.pack('<%dI'%len(indices), *indices)
        out = c.create_string_buffer(len(data)*3+32)
        size = getattr(lib,'meshopt_encode'+suffix)(out,len(out),data,len(indices))
        assert size
        record(mode,4,version,0,data,out.raw[:size])
    data = b''.join(struct.pack('<fHBB', i/17.0, 127*i%65536, rng.randrange(256), 255) for i in range(273))
    for level in range(4):
        out = c.create_string_buffer(len(data)*3+1024)
        size = lib.meshopt_encodeVertexBufferLevel(out,len(out),data,len(data)//8,8,level,version)
        assert size
        record('ATTRIBUTES',8,version,level,data,out.raw[:size])
