"""Compare Java streams with independent C encodes and decodes of the same inputs."""
import argparse
import array
import ctypes as c
import sys
from pathlib import Path

parser=argparse.ArgumentParser(description=__doc__)
parser.add_argument('library',type=Path)
parser.add_argument('corpus',type=Path)
args=parser.parse_args()
lib=c.CDLL(str(args.library.resolve()))
for line in (args.corpus/'manifest.txt').read_text().splitlines():
    mode, count, stride, name=line.split()
    count, stride=int(count),int(stride)
    raw=(args.corpus/(name+'.raw')).read_bytes()
    assert len(raw)==count*stride
    native_input=raw
    if mode!='ATTRIBUTES' and stride==2:
        narrow=array.array('H',raw)
        if sys.byteorder!='little': narrow.byteswap()
        native_input=array.array('I',narrow).tobytes()
    suffix={'ATTRIBUTES':'VertexBuffer','TRIANGLES':'IndexBuffer','INDICES':'IndexSequence'}[mode]
    for version in range(2):
        lib.meshopt_encodeIndexVersion(version)
        for level in range(4 if mode=='ATTRIBUTES' else 1):
            if mode=='ATTRIBUTES':
                bound=lib.meshopt_encodeVertexBufferBound(count,stride)
                dst=c.create_string_buffer(bound)
                n=lib.meshopt_encodeVertexBufferLevel(dst,bound,raw,count,stride,level,version)
            else:
                bound=32+count*6
                dst=c.create_string_buffer(bound)
                n=getattr(lib,'meshopt_encode'+suffix)(dst,bound,native_input,count)
            assert n
            encoded=(args.corpus/(name+f'.v{version}-l{level}')).read_bytes()
            decode=getattr(lib,'meshopt_decode'+suffix)
            actual=c.create_string_buffer(len(raw))
            assert decode(actual,count,stride,encoded,len(encoded))==0
            if mode=='TRIANGLES':
                # Reference triangle streams may cyclically rotate each oriented triangle.
                expected=c.create_string_buffer(len(raw))
                assert decode(expected,count,stride,dst,n)==0
                result=actual.raw
                if result!=expected.raw:
                    for i in range(0,len(raw),3*stride):
                        tri=raw[i:i+3*stride]
                        assert any(result[i:i+3*stride]==tri[r:]+tri[:r] for r in (0,stride,2*stride))
            else:
                assert actual.raw==raw, (name,version,level)
            ratio=n/len(encoded)
            assert abs(ratio-1)<=0.05, (name,version,level,ratio)
            print(name,mode,version,level,n,len(encoded),f'{ratio:.7f}',flush=True)
