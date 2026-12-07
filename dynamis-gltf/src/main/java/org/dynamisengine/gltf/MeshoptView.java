package org.dynamisengine.gltf;

import org.dynamisengine.meshopt.codec.MeshoptCodec;
import org.dynamisengine.meshopt.codec.MeshoptFilter;

import java.io.IOException;
import java.util.List;
import java.util.Map;

final class MeshoptView {
    static final String EXT = "EXT_meshopt_compression", KHR = "KHR_meshopt_compression";

    static boolean supported(Object name) {
        return EXT.equals(name) || KHR.equals(name);
    }

    static Map<String, Object> extension(Map<String, Object> object) throws IOException {
        if (!object.containsKey("extensions")) return null;
        var extensions = Fields.asObject(object.get("extensions"), "extensions");
        if (extensions.containsKey(EXT) && extensions.containsKey(KHR))
            throw new IOException("Ambiguous meshopt extensions");
        String key = extensions.containsKey(EXT) ? EXT : KHR;
        return extensions.containsKey(key) ? Fields.asObject(extensions.get(key), key) : null;
    }

    static GltfAccessorOps.ViewData resolve(
            Map<String, Object> view, List<GltfBuffer> buffers, long[] remaining)
            throws IOException {
        var base = GltfBufferOps.bufferAt(buffers, Fields.requiredInt(view, "buffer"));
        int offset = Fields.numberAsInt(view.get("byteOffset"), "byteOffset", 0);
        int length = Fields.requiredInt(view, "byteLength");
        int viewStride = Fields.numberAsInt(view.get("byteStride"), "byteStride", 0);
        GltfBufferOps.checkViewRange(base.length, offset, length);
        if (viewStride < 0) throw new IOException("Invalid bufferView stride");
        var ext = extension(view);
        if (ext == null) {
            if (base.bytes == null)
                throw new IOException("Uncompressed view references a meshopt fallback buffer");
            return new GltfAccessorOps.ViewData(base.bytes, offset, length, viewStride);
        }
        var src = GltfBufferOps.bufferAt(buffers, Fields.requiredInt(ext, "buffer"));
        if (src.bytes == null)
            throw new IOException("Compressed source references a meshopt fallback buffer");
        int start = Fields.numberAsInt(ext.get("byteOffset"), "byteOffset", 0);
        int encodedSize = Fields.requiredInt(ext, "byteLength");
        GltfBufferOps.checkViewRange(src.length, start, encodedSize);
        int stride = Fields.requiredInt(ext, "byteStride"),
                count = Fields.requiredInt(ext, "count");
        var mode = MeshoptCodec.Mode.valueOf(Fields.asString(ext.get("mode"), "mode"));
        var filter =
                MeshoptFilter.valueOf(
                        Fields.asString(ext.getOrDefault("filter", "NONE"), "filter"));
        if (count <= 0
                || stride <= 0
                || (long) count * stride != length
                || (viewStride != 0 && viewStride != stride)
                || !filter.supportsStride(stride)
                || (mode != MeshoptCodec.Mode.ATTRIBUTES && filter != MeshoptFilter.NONE))
            throw new IOException("Invalid meshopt view layout");
        if (filter == MeshoptFilter.COLOR
                && Fields.asObject(view.get("extensions"), "extensions").containsKey(EXT))
            throw new IOException("COLOR requires KHR_meshopt_compression");
        if (length > remaining[0]) throw new IOException("meshopt views exceed decoded byte limit");
        byte[] decoded = MeshoptCodec.decode(mode, src.bytes, start, encodedSize, count, stride);
        remaining[0] -= length;
        filter.decode(decoded, 0, count, stride);
        if (base.bytes == null) base.add(offset, decoded);
        return new GltfAccessorOps.ViewData(decoded, 0, length, viewStride);
    }
}
