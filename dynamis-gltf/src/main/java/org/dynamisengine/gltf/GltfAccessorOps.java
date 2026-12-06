package org.dynamisengine.gltf;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.List;
import java.util.Map;

/**
 * Package-private utility class for glTF accessor reading and vertex attribute copying.
 */
final class GltfAccessorOps {
    static final int COMPONENT_FLOAT = 5126;
    static final int COMPONENT_UNSIGNED_INT = 5125;
    static final int COMPONENT_UNSIGNED_SHORT = 5123;
    static final int COMPONENT_UNSIGNED_BYTE = 5121;

    private GltfAccessorOps() {
    }

    record ViewData(byte[] data, int offset, int length, int byteStride) {
        ByteBuffer slice() { return ByteBuffer.wrap(data).slice(offset, length).order(ByteOrder.LITTLE_ENDIAN); }
    }

    static GltfAccessor readAccessor(
        List<Map<String, Object>> accessors,
        List<ViewData> bufferViews,
        int accessorIndex,
        GltfLimits options, long[] sparseBudget
    ) throws IOException {
        if (accessorIndex < 0 || accessorIndex >= accessors.size()) {
            throw new IOException("Accessor index out of range: " + accessorIndex);
        }
        Map<String, Object> accessor = accessors.get(accessorIndex);
        Integer count = Fields.numberAsInt(accessor.get("count"), "accessor.count");
        Integer componentType = Fields.numberAsInt(accessor.get("componentType"), "accessor.componentType");
        String type = Fields.asString(accessor.get("type"), "accessor.type");
        Integer viewIndex = Fields.numberAsInt(accessor.get("bufferView"), "accessor.bufferView");
        int accessorByteOffset = Fields.numberAsInt(accessor.get("byteOffset"), "accessor.byteOffset", 0);
        if (count == null || componentType == null) {
            throw new IOException("Accessor is missing required fields");
        }
        if (count < 0) {
            throw new IOException("Accessor count must be >= 0");
        }
        if (accessorByteOffset < 0) {
            throw new IOException("Accessor byteOffset must be >= 0");
        }

        int compCount = componentCount(type);
        int compSize = componentSize(componentType);
        int columns = type.startsWith("MAT") ? type.charAt(3) - '0' : 1;
        int rows = compCount / columns;
        int columnStride = columns == 1 ? rows * compSize : (rows * compSize + 3) & ~3;
        int packedStride = columns * columnStride;
        int elementBytes = (columns - 1) * columnStride + rows * compSize;
        int length = options.arrayLength((long) count * packedStride, "accessor bytes");
        ViewData viewData = viewIndex == null ? null : viewAt(bufferViews, viewIndex);
        if (viewData == null && accessorByteOffset != 0) {
            throw new IOException("Accessor without bufferView has a byteOffset");
        }
        int stride = viewData != null && viewData.byteStride() != 0 ? viewData.byteStride() : packedStride;
        if (stride < packedStride) throw new IOException("Accessor stride is smaller than its element");
        if (viewData != null) {
            ensureAccessorRangeFits(viewData.length(), accessorByteOffset, count, stride, elementBytes);
        }
        ByteBuffer buffer;
        if (accessor.containsKey("sparse")) {
            var sparse = Fields.asObject(accessor.get("sparse"), "sparse");
            int patches = Fields.requiredInt(sparse, "count");
            if (patches < 1 || patches > count) throw new IOException("Invalid sparse count");
            var indices = Fields.asObject(sparse.get("indices"), "sparse.indices");
            var values = Fields.asObject(sparse.get("values"), "sparse.values");
            int typeId = Fields.requiredInt(indices, "componentType");
            if (typeId != 5121 && typeId != 5123 && typeId != 5125) throw new IOException("Invalid sparse index type");
            int width = componentSize(typeId);
            var idx = sparseView(indices, bufferViews, patches, width, width);
            var val = sparseView(values, bufferViews, patches, packedStride, elementBytes);
            int indexStart = idx.position();
            int previous = -1;
            for (int i = 0; i < patches; i++) {
                int vertex = sparseIndex(idx, width);
                if (vertex <= previous || vertex >= count) throw new IOException("Invalid sparse vertex index");
                previous = vertex;
            }
            if (length > sparseBudget[0]) throw new IOException("Sparse accessors exceed decoded byte limit");
            sparseBudget[0] -= length;
            byte[] data = new byte[length];
            buffer = ByteBuffer.wrap(data);
            if (viewData != null) {
                for (int i = 0; i < count; i++) {
                    System.arraycopy(viewData.data(), viewData.offset() + accessorByteOffset + i * stride, data, i * packedStride, elementBytes);
                }
            }
            idx.position(indexStart);
            int valuesStart = val.position();
            for (int i = 0; i < patches; i++) {
                int vertex = sparseIndex(idx, width);
                val.get(valuesStart + i * packedStride, data, vertex * packedStride, elementBytes);
            }
            stride = packedStride;
            accessorByteOffset = 0;
        } else {
            // An accessor with no view and no patches repeats a single zero element.
            buffer = viewData == null ? ByteBuffer.allocate(packedStride) : viewData.slice();
            if (viewData == null) stride = 0;
        }
        boolean normalized = Boolean.TRUE.equals(accessor.get("normalized"));
        if (normalized && (componentType == COMPONENT_FLOAT || componentType == COMPONENT_UNSIGNED_INT))
            throw new IOException("Invalid normalized component type");
        return new GltfAccessor(buffer.order(ByteOrder.LITTLE_ENDIAN), accessorByteOffset, count, componentType,
            type, compCount, compSize, stride, rows, columnStride, normalized);
    }

    private static int sparseIndex(ByteBuffer indices, int width) {
        return switch (width) {
            case 1 -> Byte.toUnsignedInt(indices.get());
            case 2 -> Short.toUnsignedInt(indices.getShort());
            default -> indices.getInt();
        };
    }

    private static ViewData viewAt(List<ViewData> views, int index) throws IOException {
        if (index < 0 || index >= views.size()) throw new IOException("Invalid bufferView index " + index);
        return views.get(index);
    }

    private static ByteBuffer sparseView(Map<String, Object> spec, List<ViewData> views, int count, int stride, int elementBytes) throws IOException {
        var view = viewAt(views, Fields.requiredInt(spec, "bufferView"));
        int offset = Fields.numberAsInt(spec.get("byteOffset"), "sparse.byteOffset", 0);
        if (view.byteStride() != 0 || offset < 0) throw new IOException("Invalid sparse buffer view");
        ensureAccessorRangeFits(view.length(), offset, count, stride, elementBytes);
        return view.slice().position(offset);
    }

    static void ensureAccessorRangeFits(
        int bufferLength,
        int accessorByteOffset,
        int count,
        int stride,
        int packedStride
    ) throws IOException {
        if (count == 0) {
            if (accessorByteOffset > bufferLength) {
                throw new IOException("Accessor byteOffset is out of bounds");
            }
            return;
        }
        long lastOffset = (long) accessorByteOffset + (long) (count - 1) * stride;
        long requiredEnd = lastOffset + packedStride;
        if (requiredEnd > bufferLength) {
            throw new IOException("Accessor range is out of bounds");
        }
    }

    static int componentCount(String type) throws IOException {
        return switch (type) {
            case "SCALAR" -> 1;
            case "VEC2" -> 2;
            case "VEC3" -> 3;
            case "VEC4", "MAT2" -> 4;
            case "MAT3" -> 9;
            case "MAT4" -> 16;
            default -> throw new IOException("Unsupported accessor type: " + type);
        };
    }

    static int componentSize(int componentType) throws IOException {
        return switch (componentType) {
            case 5120, COMPONENT_UNSIGNED_BYTE -> 1;
            case 5122, COMPONENT_UNSIGNED_SHORT -> 2;
            case COMPONENT_UNSIGNED_INT, COMPONENT_FLOAT -> 4;
            default -> throw new IOException("Unsupported accessor componentType: " + componentType);
        };
    }
}
