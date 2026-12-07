package org.dynamisengine.gltf;

import java.nio.ByteBuffer;
import java.util.Objects;

/** A validated, read-only accessor. Matrix components are indexed in column-major order. */
public final class GltfAccessor {
    private final ByteBuffer bytes;
    private final int offset, count, componentType, components, width, stride, rows, columnStride;
    private final boolean normalized;
    private final String type;

    GltfAccessor(ByteBuffer bytes, int offset, int count, int componentType, String type,
                 int components, int width, int stride, int rows, int columnStride, boolean normalized) {
        this.bytes = bytes;
        this.offset = offset;
        this.count = count;
        this.componentType = componentType;
        this.type = type;
        this.components = components;
        this.width = width;
        this.stride = stride;
        this.rows = rows;
        this.columnStride = columnStride;
        this.normalized = normalized;
    }

    public int count() { return count; }
    public int components() { return components; }
    public int componentType() { return componentType; }
    public String type() { return type; }
    public boolean normalized() { return normalized; }

    private int offset(int element, int component) {
        Objects.checkIndex(element, count);
        Objects.checkIndex(component, components);
        return offset + element * stride + component / rows * columnStride + component % rows * width;
    }

    /** Returns the stored integer without normalization. Unsigned 32-bit values fit in a long. */
    public long getInteger(int element, int component) {
        return integerAt(offset(element, component));
    }

    private long integerAt(int at) {
        return switch (componentType) {
            case 5120 -> bytes.get(at);
            case 5121 -> Byte.toUnsignedInt(bytes.get(at));
            case 5122 -> bytes.getShort(at);
            case 5123 -> Short.toUnsignedInt(bytes.getShort(at));
            case 5125 -> Integer.toUnsignedLong(bytes.getInt(at));
            default -> throw new IllegalStateException("Expected integer accessor");
        };
    }

    public float getFloat(int element, int component) {
        int at = offset(element, component);
        if (componentType == 5126) return bytes.getFloat(at);
        long value = integerAt(at);
        if (!normalized) return value;
        return switch (componentType) {
            case 5120 -> Math.max(-1f, value / 127f);
            case 5121 -> value / 255f;
            case 5122 -> Math.max(-1f, value / 32767f);
            case 5123 -> value / 65535f;
            default -> throw new IllegalStateException("Invalid normalized accessor");
        };
    }
}
