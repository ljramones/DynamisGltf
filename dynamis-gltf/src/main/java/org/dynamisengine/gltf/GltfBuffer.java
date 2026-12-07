package org.dynamisengine.gltf;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

/**
 * Physical buffer, or a meshopt fallback buffer whose decoded windows are materialized on demand.
 */
final class GltfBuffer {
    final int length;
    final byte[] bytes;
    private final List<Part> parts = new ArrayList<>();

    private record Part(int offset, byte[] bytes) {}

    GltfBuffer(int length, byte[] bytes) {
        this.length = length;
        this.bytes = bytes;
    }

    void add(int offset, byte[] data) {
        parts.add(new Part(offset, data));
    }

    ByteBuffer readOnly() {
        if (bytes != null) return ByteBuffer.wrap(bytes).asReadOnlyBuffer();
        byte[] result = new byte[length];
        for (var part : parts)
            System.arraycopy(part.bytes(), 0, result, part.offset(), part.bytes().length);
        return ByteBuffer.wrap(result).asReadOnlyBuffer();
    }
}
