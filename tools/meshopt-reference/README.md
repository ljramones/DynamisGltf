# meshoptimizer comparison

Use upstream v1.0, commit `73583c335e541c139821d0de2bf5f12960a04941`. Build the reference library with SIMD, floating-point contraction and fast math disabled. From the upstream checkout on macOS:

```sh
test "$(git rev-parse HEAD)" = 73583c335e541c139821d0de2bf5f12960a04941
c++ -std=c++17 -O3 -DMESHOPTIMIZER_NO_SIMD -ffp-contract=off -fno-fast-math -dynamiclib \
    src/vertexcodec.cpp src/indexcodec.cpp src/vertexfilter.cpp -o libmeshopt-scalar.dylib
```

On Linux use `-shared -fPIC` and a `.so` output. Build gltfpack in Release mode from the same revision. Run `gltfpack -cc -i SOURCE -o ASSET-cc.glb` once per source. Pass that GLB to both the reader and `expand.py LIBRARY DESTINATION FILE...`. The latter expands each compressed view with the scalar library and preserves the file's accessor and primitive definitions.

The scalar library defines the expected filter and MeshData bytes on every JVM. A second build with the default M4 Max NEON settings measures the component difference in quantization steps or float ULPs. The authored file's CRC records what gltfpack changed.

## Run the gates

From the DynamisGltf root, run the reactor tests, then use the paths to the scalar and default native libraries for the following checks. For the M4 Max throughput rows, name the Intel gltfpack output `Sponza-cc.glb`.

```sh
mvn clean verify
python3 tools/meshopt-reference/extract-streams.py "$scalar" "$views" "$assets"/*-cc.glb
codec=dynamis-meshopt-codec/target/classes
java -cp "$codec" tools/meshopt-reference/CompareStreams.java "$views/manifest.txt"
java -cp "$codec" tools/meshopt-reference/EncodeStreams.java "$views"
python3 tools/meshopt-reference/interoperability.py "$scalar" "$views"
java -cp "$codec" tools/meshopt-reference/CorruptStreams.java "$views"
java -cp "$codec:dynamis-gltf/target/classes" tools/meshopt-reference/CorruptDocuments.java "$assets"/*-cc.glb
python3 tools/meshopt-reference/filters.py "$scalar" "$output/filters-v1.txt" --other "$neon"
cmp "$output/filters-v1.txt" dynamis-meshopt-codec/src/test/resources/filters-v1.txt
```

Generate both format versions using the two Intel Sponza streams and the scalar native encoder:

```sh
python3 tools/meshopt-reference/benchmark-inputs.py "$scalar" "$views" "$bench" Sponza-cc-0 Sponza-cc-5
```

Run `benchmark.sh BENCH OUTPUT.csv` under the shared M4 Max benchmark lock. The single-thread JMH rows decode real position, triangle and index-sequence streams into reusable caller-owned arrays. Divide the decoded byte length by mean nanoseconds per operation for decimal GB/s. The sequence row uses the same indices as the triangle row. Filter output uses scalar binary32 arithmetic on every JVM.

For exact MeshData equality use MeshForge's `tools/meshopt-ingest/CompareMeshData.java` with the compressed GLB and the output of `expand.py`. Check the raw attributes, indices, primitive/material ranges, morphs and bounds. The printed CRC is for regression tracking.
