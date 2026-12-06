package org.dynamisengine.gltf;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;

/**
 * Package-private utility class for glTF/GLB buffer decoding and parsing.
 */
final class GltfBufferOps {
    static final int GLB_MAGIC = 0x46546C67;
    static final int GLB_VERSION_2 = 2;
    static final int GLB_CHUNK_JSON = 0x4E4F534A;
    static final int GLB_CHUNK_BIN = 0x004E4942;

    private GltfBufferOps() {
    }

    record GlbDocument(String json, byte[] binChunk) {
    }

    static void checkExtensions(Map<String, Object> root, List<Map<String, Object>> views) throws IOException {
        for (String field : List.of("extensionsRequired", "extensionsUsed")) {
            if (!(root.getOrDefault(field, List.of()) instanceof List<?> names)) throw new IOException("Expected array for " + field);
            for (Object name : names) {
                rejectMeshopt(name);
                if (field.equals("extensionsRequired") && !"KHR_mesh_quantization".equals(name))
                    throw new IOException("Unsupported required extension " + name);
            }
        }
        for (var view : views) {
            if (view.containsKey("extensions")) {
                for (String name : Fields.asObject(view.get("extensions"), "bufferView.extensions").keySet()) rejectMeshopt(name);
            }
        }
    }

    private static void rejectMeshopt(Object name) throws IOException {
        if ("KHR_meshopt_compression".equals(name) || "EXT_meshopt_compression".equals(name)) {
            throw new IOException("meshopt compression is not supported yet");
        }
    }

    static List<byte[]> decodeBuffers(Map<String, Object> root, ResourceResolver resolver, byte[] embeddedBin, GltfLimits options) throws IOException {
        var buffers = Fields.listOfObjects(root.getOrDefault("buffers", List.of()), "buffers");
        List<byte[]> out = new ArrayList<>(buffers.size());
        long total = 0;
        for (var buffer : buffers) {
            if (buffer.containsKey("extensions")) {
                for (String name : Fields.asObject(buffer.get("extensions"), "buffer.extensions").keySet()) rejectMeshopt(name);
            }
            int length = options.arrayLength(Fields.requiredInt(buffer, "byteLength"), "buffer");
            total += length;
            if (total > options.maxDecodedBytes()) throw new IOException("Buffers exceed decoded byte limit");
            byte[] bytes;
            if (!buffer.containsKey("uri")) {
                if (!out.isEmpty() || embeddedBin == null || embeddedBin.length < length || embeddedBin.length - length > 3)
                    throw new IOException("Invalid embedded BIN buffer");
                bytes = embeddedBin.length == length ? embeddedBin : java.util.Arrays.copyOf(embeddedBin, length);
            } else {
                String uri = Fields.asString(buffer.get("uri"), "uri");
                if (uri.startsWith("data:")) {
                    int comma = uri.indexOf(',');
                    if (comma < 0 || !uri.substring(0, comma).endsWith(";base64")
                            || uri.length() - comma - 1L > 4L * ((length + 2L) / 3))
                        throw new IOException("Invalid data URI or buffer length");
                    bytes = Base64.getDecoder().decode(uri.substring(comma + 1));
                } else {
                    try (var stream = resolver.open(uri)) {
                        if (stream == null) throw new IOException("Missing external buffer " + uri);
                        bytes = stream.readNBytes(length);
                        if (stream.read() != -1) throw new IOException("External buffer length mismatch");
                    }
                }
            }
            if (bytes.length != length) throw new IOException("Buffer byteLength mismatch");
            out.add(bytes);
        }
        return out;
    }

    static GltfAccessorOps.ViewData resolveViewData(List<Map<String, Object>> views, List<byte[]> buffers,
                                                    int index) throws IOException {
        if (index < 0 || index >= views.size()) throw new IOException("Invalid bufferView index " + index);
        var view = views.get(index);
        byte[] source = bufferAt(buffers, Fields.requiredInt(view, "buffer"));
        int offset = Fields.numberAsInt(view.get("byteOffset"), "byteOffset", 0);
        int length = Fields.requiredInt(view, "byteLength");
        checkViewRange(source.length, offset, length);
        int stride = Fields.numberAsInt(view.get("byteStride"), "byteStride", 0);
        if (stride < 0) throw new IOException("Invalid bufferView stride");
        return new GltfAccessorOps.ViewData(source, offset, length, stride);
    }

    static void checkViewRange(int available, int offset, int length) throws IOException {
        if (offset < 0 || length < 0 || (long) offset + length > available) throw new IOException("bufferView range is out of bounds");
    }

    static GlbDocument parseGlb(ByteBuffer input, GltfLimits limits) throws IOException {
        ByteBuffer bb = input.slice().order(ByteOrder.LITTLE_ENDIAN);
        int size = bb.remaining();
        if (size < 12) throw new IOException("Truncated GLB header");
        if (bb.getInt() != GLB_MAGIC) throw new IOException("Invalid GLB magic");
        if (bb.getInt() != GLB_VERSION_2) throw new IOException("Unsupported GLB version");
        if (bb.getInt() != size) throw new IOException("GLB length mismatch");
        String json = null;
        byte[] bin = null;
        int chunk = 0;
        while (bb.hasRemaining()) {
            if (bb.remaining() < 8) throw new IOException("Truncated GLB chunk header");
            int length = bb.getInt(), type = bb.getInt();
            if (length < 0 || length > bb.remaining() || (length & 3) != 0)
                throw new IOException("Invalid GLB chunk length");
            if (chunk == 0 && type != GLB_CHUNK_JSON) throw new IOException("GLB missing initial JSON chunk");
            switch (type) {
                case GLB_CHUNK_JSON -> {
                    if (chunk != 0) throw new IOException("Unexpected GLB JSON chunk");
                    byte[] bytes = new byte[length];
                    bb.get(bytes);
                    json = decodeJsonChunk(bytes);
                }
                case GLB_CHUNK_BIN -> {
                    if (chunk != 1) throw new IOException("Unexpected GLB BIN chunk");
                    bin = new byte[limits.arrayLength(length, "GLB binary chunk")];
                    bb.get(bin);
                }
                default -> bb.position(bb.position() + length);
            }
            chunk++;
        }
        if (json == null) throw new IOException("GLB missing JSON chunk");
        return new GlbDocument(json, bin);
    }

    static String decodeJsonChunk(byte[] jsonChunk) {
        int end = jsonChunk.length;
        while (end > 0) {
            int b = jsonChunk[end - 1] & 0xFF;
            if (b == 0 || b == 0x20 || b == 0x09 || b == 0x0A || b == 0x0D) {
                end--;
            } else {
                break;
            }
        }
        return new String(jsonChunk, 0, end, StandardCharsets.UTF_8);
    }

    static byte[] bufferAt(List<byte[]> buffers, int index) throws IOException {
        if (index < 0 || index >= buffers.size()) {
            throw new IOException("buffer index out of range: " + index);
        }
        return buffers.get(index);
    }
}
