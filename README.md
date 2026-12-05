# DynamisGltf

DynamisGltf reads glTF 2.0 assets for the Dynamis engine. It parses `.gltf` and `.glb` files, resolves
their buffers, and gives typed, read-only access to everything in the document. Other libraries build on
it: MeshForge turns its meshes into `MeshData`, and Animis loads its skins and animations.

It is a Layer 2 library, alongside MeshForge, Animis and DynamisCollision.

## Status

Not released yet. The reader is being extracted from MeshForge's glTF loader, together with its
conformance tests, Khronos sample fixtures and hostile-input tests. The first release will be 1.0.0.

## Scope

**Reads:**
- glTF JSON and binary GLB containers.
- Buffers embedded in a GLB, in `data:` URIs, or in external files located through a resolver.
- Accessors, including sparse, normalized and quantized data (`KHR_mesh_quantization`).
- Nodes, scenes, meshes, skins, animations and materials, as typed read-only views.

**Loads from** a `Path`, a `ByteBuffer` or an `InputStream`, with the same results from each.

**Protects against hostile input:**
- Every offset, stride and count is checked against its buffer.
- Decoded sizes are capped by configurable limits.
- Required extensions it does not support are rejected with a clear error.

**Planned:** meshoptimizer (`EXT_meshopt_compression`, `KHR_meshopt_compression`) and Draco
decompression.

**Not in scope:**

| Task | Library |
|---|---|
| Mesh processing and packing | MeshForge |
| Animation playback | Animis |
| Image decoding and texture compression | DynamisTexture (planned) |
| Rendering | the Dynamis renderer |

## Coordinates

| | |
|---|---|
| Maven | `org.dynamisengine:dynamis-gltf` |
| Java module | `org.dynamisengine.gltf` |
| Requires | JDK 25, Maven 3.9+ |

Releases ship as GitHub release assets, not on Maven Central. Each release has a Maven repository
bundle (`dynamis-gltf-<version>-maven.zip`) with an `install.sh`, plus `SHA256SUMS`. Consumers download the
bundle, check its pinned SHA-256 and run `install.sh`.

## License

Apache License 2.0, like the rest of Dynamis.
