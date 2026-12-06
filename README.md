# DynamisGltf

DynamisGltf reads glTF 2.0 assets for the Dynamis engine. It parses `.gltf` and `.glb` files, resolves
their buffers, and gives typed, read-only access to everything in the document. Other libraries build on
it: MeshForge turns its meshes into `MeshData`, and Animis loads its skins and animations.

It is a Layer 2 library, alongside MeshForge, Animis and DynamisCollision.

## Reading a document

```java
var document = GltfReader.read(Path.of("model.glb"));
var primitive = document.meshes().getFirst().primitives().getFirst();
var positions = document.accessors().get(primitive.attributes().get("POSITION"));
float x = positions.getFloat(0, 0);
```

Pass a `ResourceResolver` to read an external buffer from an archive. A path import resolves
buffers beside the source file. Buffer and stream imports accept a resolver for the same URIs.
The reader leaves the caller's buffer position intact. The caller owns the document stream,
and the reader closes streams opened by the resolver.

## Scope

**Reads:**
- glTF JSON and binary GLB containers.
- Buffers embedded in a GLB, in `data:` URIs, or in external files located through a resolver.
- Compressed buffer views using `EXT_meshopt_compression` and `KHR_meshopt_compression`.
- Accessors, including sparse, normalized and quantized data (`KHR_mesh_quantization`).
- Nodes, scenes, meshes, skins, animations and materials, as typed read-only views.

**Loads from** a `Path`, a `ByteBuffer` or an `InputStream`, with the same results from each.

**Protects against hostile input:**
- Every offset, stride and count is checked against its buffer.
- Decoded sizes are capped by configurable limits.
- Required extensions it does not support are rejected with a clear error.

**Planned:** Draco decompression.

**Not in scope:**

| Task | Library |
|---|---|
| Mesh processing and packing | MeshForge |
| Animation playback | Animis |
| Image decoding and texture compression | DynamisTexture (planned) |
| Rendering | the Dynamis renderer |

## Meshoptimizer codec

The bundle includes the zero-dependency Java module `org.dynamisengine.meshopt.codec` in
`org.dynamisengine:dynamis-meshopt-codec`. Its public entry points are `MeshoptCodec.encode`,
`MeshoptCodec.decode` and `MeshoptFilter`. Triangle streams can rotate the first vertex of each
triangle while preserving winding. Index sequences preserve element order. All buffers use little-endian byte order.

## Coordinates

| | |
|---|---|
| Maven | `org.dynamisengine:dynamis-gltf` |
| Java module | `org.dynamisengine.gltf` |
| Requires | JDK 25, Maven 3.9+ |

Releases ship as GitHub release assets, not on Maven Central. Each release has a Maven repository
bundle (`dynamis-gltf-<version>-maven.zip`) with an `install.sh`, plus `SHA256SUMS`. Consumers download the
bundle, check its pinned SHA-256 and run `install.sh`.

Build from a release commit with `python3 scripts/release-bundle.py COMMIT OUTPUT_DIRECTORY`
after installing the pinned Dynamis parent bundle used by CI. The script stages release
coordinates in a temporary directory and emits the Maven ZIP and `SHA256SUMS`.

## License

Apache License 2.0, like the rest of Dynamis.
