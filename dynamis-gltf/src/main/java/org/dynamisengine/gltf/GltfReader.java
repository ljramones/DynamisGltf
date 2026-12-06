package org.dynamisengine.gltf;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/** Reads glTF JSON and GLB 2.0. Memory and stream inputs are caller-owned.
 * External references on these inputs require an explicit resolver. */
public final class GltfReader {
    private GltfReader() {}

    private static final ResourceResolver NO_EXTERNAL = uri -> {
        throw new IOException("External buffer requires a ResourceResolver: " + uri);
    };

    public static GltfDocument read(Path asset) throws IOException {
        return read(asset, ResourceResolver.forAsset(asset), GltfLimits.DEFAULT);
    }

    public static GltfDocument read(Path asset, ResourceResolver resolver, GltfLimits limits) throws IOException {
        try {
            limits.inputLength(Files.size(asset));
            try (var in = Files.newInputStream(asset)) {
                return read(in, resolver, limits, asset.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".glb"));
            }
        } catch (IOException ex) {
            throw new IOException(asset + ": " + ex.getMessage(), ex);
        }
    }

    public static GltfDocument read(ByteBuffer input) throws IOException {
        return read(input, NO_EXTERNAL);
    }

    public static GltfDocument read(ByteBuffer input, ResourceResolver resolver) throws IOException {
        return read(input, resolver, GltfLimits.DEFAULT, false);
    }

    public static GltfDocument read(InputStream input) throws IOException {
        return read(input, NO_EXTERNAL);
    }

    public static GltfDocument read(InputStream input, ResourceResolver resolver) throws IOException {
        return read(input, resolver, GltfLimits.DEFAULT, false);
    }

    /** When the caller specifies a binary format hint, require a valid GLB header. */
    public static GltfDocument read(InputStream input, ResourceResolver resolver, GltfLimits limits,
                                    boolean requireGlb) throws IOException {
        int limit = (int) Math.min(limits.maxInputBytes(), Integer.MAX_VALUE - 8L);
        byte[] bytes = input.readNBytes(limit);
        if (input.read() != -1) throw new IOException("glTF document exceeds input byte limit");
        return read(ByteBuffer.wrap(bytes), resolver, limits, requireGlb);
    }

    /** Reads the remaining bytes without changing the caller's position, limit or byte order. */
    public static GltfDocument read(ByteBuffer input, ResourceResolver resolver, GltfLimits limits,
                                    boolean requireGlb) throws IOException {
        var bytes = input.slice().order(ByteOrder.LITTLE_ENDIAN);
        limits.inputLength(bytes.remaining());
        try {
            String json;
            byte[] embedded = null;
            if (requireGlb || (bytes.remaining() >= 4 && bytes.getInt(0) == GltfBufferOps.GLB_MAGIC)) {
                var glb = GltfBufferOps.parseGlb(bytes, limits);
                json = glb.json();
                embedded = glb.binChunk();
            } else {
                json = StandardCharsets.UTF_8.newDecoder().decode(bytes).toString();
            }
            var root = MiniJson.parseObject(json);
            if (root.containsKey("asset")) {
                var asset = Fields.asObject(root.get("asset"), "asset");
                if (!"2.0".equals(asset.get("version"))) throw new IOException("Unsupported glTF asset version");
            }
            var views = Fields.listOfObjects(root.getOrDefault("bufferViews", List.of()), "bufferViews");
            GltfBufferOps.checkExtensions(root, views);
            var buffers = GltfBufferOps.decodeBuffers(root, Objects.requireNonNullElse(resolver, NO_EXTERNAL), embedded, limits);
            var resolvedViews = new ArrayList<GltfAccessorOps.ViewData>(views.size());
            for (int i = 0; i < views.size(); i++) resolvedViews.add(GltfBufferOps.resolveViewData(views, buffers, i));
            var definitions = Fields.listOfObjects(root.getOrDefault("accessors", List.of()), "accessors");
            var accessors = new ArrayList<GltfAccessor>(definitions.size());
            long[] remaining = {limits.maxDecodedBytes()};
            for (byte[] buffer : buffers) remaining[0] -= buffer.length;
            for (int i = 0; i < definitions.size(); i++) {
                accessors.add(GltfAccessorOps.readAccessor(definitions, views, buffers, i, limits, remaining));
            }
            return new GltfDocument(root, accessors, buffers, resolvedViews);
        } catch (IllegalArgumentException ex) {
            throw new IOException("Invalid glTF: " + ex.getMessage(), ex);
        }
    }
}
