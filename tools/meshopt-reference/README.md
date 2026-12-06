# meshoptimizer comparison

Use upstream v1.0, commit `73583c335e541c139821d0de2bf5f12960a04941`. Build the reference library with SIMD, floating-point contraction and fast math disabled. From the upstream checkout on macOS:

```sh
test "$(git rev-parse HEAD)" = 73583c335e541c139821d0de2bf5f12960a04941
c++ -std=c++17 -O3 -DMESHOPTIMIZER_NO_SIMD -ffp-contract=off -fno-fast-math -dynamiclib \
    src/vertexcodec.cpp src/indexcodec.cpp src/vertexfilter.cpp -o libmeshopt-scalar.dylib
```

On Linux use `-shared -fPIC` and a `.so` output. Build gltfpack in Release mode from the same revision. Run `gltfpack -cc -i SOURCE -o ASSET-cc.glb` once per source. Pass that GLB to both the reader and `expand.py LIBRARY DESTINATION FILE...`. The latter expands each compressed view with the scalar library and preserves the file's accessor and primitive definitions.

The scalar library defines the expected filter and MeshData bytes on every JVM. A second build with the default M4 Max NEON settings measures the component difference in quantization steps or float ULPs. The authored file's CRC records what gltfpack changed.

