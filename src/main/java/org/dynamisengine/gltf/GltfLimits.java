package org.dynamisengine.gltf;

import java.io.IOException;

/** Maximum encoded document size and decoded binary storage, in bytes. */
public record GltfLimits(long maxInputBytes, long maxDecodedBytes) {
    public static final GltfLimits DEFAULT = new GltfLimits(Integer.MAX_VALUE - 8L, 2L << 30);

    public GltfLimits {
        if (maxInputBytes < 0 || maxDecodedBytes < 0) throw new IllegalArgumentException("Negative glTF limit");
    }

    int arrayLength(long bytes, String field) throws IOException {
        if (bytes < 0 || bytes > maxDecodedBytes || bytes > Integer.MAX_VALUE - 8L)
            throw new IOException(field + " exceeds decoded byte limit");
        return (int) bytes;
    }

    int inputLength(long size) throws IOException {
        if (size < 0 || size > maxInputBytes || size > Integer.MAX_VALUE - 8L)
            throw new IOException("glTF document exceeds input byte limit");
        return (int) size;
    }
}
