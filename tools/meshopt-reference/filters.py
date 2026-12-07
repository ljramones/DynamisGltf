"""Write scalar filter vectors. Optionally compare a second native build, per component."""
import argparse
import array
import ctypes as c
import math
import random
import struct
from pathlib import Path

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument('scalar', type=Path)
parser.add_argument('vectors', type=Path)
parser.add_argument('--other', type=Path)
args = parser.parse_args()
libs = [c.CDLL(str(x.resolve())) for x in (args.scalar, args.other) if x]
rng = random.Random(0x4d4f5054)
modes = ['SEPARATE','SHARED_VECTOR','SHARED_COMPONENT','CLAMPED']
filters = {'OCTAHEDRAL':'Oct','QUATERNION':'Quat','EXPONENTIAL':'Exp','COLOR':'Color'}
maxima = {}
with args.vectors.open('w') as out:
    for kind, suffix in filters.items():
        for stride in {'Oct':[4,8], 'Quat':[8], 'Exp':[12], 'Color':[4,8]}[suffix]:
            for bits in {'Oct':[2,7,8] if stride==4 else [9,12,16], 'Quat':[4,12,16],
                         'Exp':[2,12,24], 'Color':[2,7,8] if stride==4 else [10,13,16]}[suffix]:
                for expmode in (range(4) if suffix=='Exp' else [0]):
                    values = []
                    for i in range(37):
                        v = [rng.uniform(-1,1) for _ in range(4)]
                        if suffix in ('Oct','Quat'):
                            length = 3 if suffix=='Oct' else 4
                            norm = math.sqrt(sum(x*x for x in v[:length]))
                            v[:length] = [x/norm for x in v[:length]]
                        elif suffix=='Color':
                            v = [abs(x) for x in v]
                        else:
                            v = [v[j]*2**(j*7-5) for j in range(3)]
                        values.extend(v)
                    src = struct.pack('<%df'%len(values), *values)
                    dst = c.create_string_buffer(37*stride)
                    fn = getattr(libs[0],'meshopt_encodeFilter'+suffix)
                    extra = [expmode] if suffix=='Exp' else []
                    fn(dst,37,stride,bits,src,*extra)
                    outputs = []
                    for lib in libs:
                        tmp = c.create_string_buffer(dst.raw)
                        getattr(lib,'meshopt_decodeFilter'+suffix)(tmp,37,stride)
                        outputs.append(tmp.raw[:37*stride])
                    print(kind,stride,bits,modes[expmode],src.hex(),dst.raw.hex(),outputs[0].hex(),file=out)
                    if len(outputs)==2:
                        fmt = ('I' if suffix=='Exp' else ('b' if stride==4 else 'h') if suffix!='Color' else ('B' if stride==4 else 'H'))
                        a,b = (array.array(fmt, raw) for raw in outputs)
                        if suffix=='Exp':
                            def ordered(bits): return (0x80000000-(bits & 0x7fffffff) if bits>>31 else bits+0x80000000)
                            a,b = ([ordered(x) for x in seq] for seq in (a,b))
                        key=(kind,stride)
                        maxima[key]=max(maxima.get(key,0),max(abs(x-y) for x,y in zip(a,b)))
for (kind,stride),value in maxima.items():
    print(kind, stride, value, 'ULPs' if kind=='EXPONENTIAL' else 'quantization steps')
