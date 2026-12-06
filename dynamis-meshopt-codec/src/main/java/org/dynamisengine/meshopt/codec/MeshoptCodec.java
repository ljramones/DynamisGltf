package org.dynamisengine.meshopt.codec;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.nio.ByteOrder;
import java.util.Objects;

/** Lossless meshoptimizer vertex, triangle and index-sequence streams in little-endian order. */
public final class MeshoptCodec {
    public enum Mode { ATTRIBUTES, TRIANGLES, INDICES }

    static final VarHandle WORD = MethodHandles.byteArrayViewVarHandle(int[].class, ByteOrder.LITTLE_ENDIAN);
    static final VarHandle HALF = MethodHandles.byteArrayViewVarHandle(short[].class, ByteOrder.LITTLE_ENDIAN);

    private MeshoptCodec() {}

    /** Decodes one complete stream. Input and output windows must be disjoint. */
    public static void decode(Mode mode, byte[] source, int offset, int length, byte[] destination,
                              int destinationOffset, int count, int stride) {
        Objects.requireNonNull(mode);
        int size = decodedSize(mode, count, stride);
        range(source.length, offset, length);
        range(destination.length, destinationOffset, size);
        if (source == destination && offset < destinationOffset + size && destinationOffset < offset + length)
            throw new IllegalArgumentException("Overlapping codec windows");
        if (length == 0) throw malformed();
        int header = source[offset] & 255;
        int type = switch (mode) { case ATTRIBUTES -> 0xa0; case TRIANGLES -> 0xe0; case INDICES -> 0xd0; };
        if ((header & 0xfe) != type) throw new IllegalArgumentException("Unsupported meshoptimizer stream header");
        int version = header & 1;
        var input = new Input(source, offset + 1, offset + length);
        switch (mode) {
            case ATTRIBUTES -> VertexCodec.decode(input, destination, destinationOffset, count, stride, version);
            case INDICES -> IndexCodec.sequence(input, destination, destinationOffset, count, stride);
            case TRIANGLES -> IndexCodec.triangles(input, destination, destinationOffset, count, stride, version);
        }
        if (input.position != input.end) throw malformed();
    }

    static int decodedSize(Mode mode, int count, int stride) {
        boolean valid = mode == Mode.ATTRIBUTES ? stride > 0 && stride <= 256 && stride % 4 == 0
                : (stride == 2 || stride == 4) && (mode != Mode.TRIANGLES || count % 3 == 0);
        if (!valid || count < 0 || (long) count * stride > Integer.MAX_VALUE)
            throw new IllegalArgumentException("Invalid meshoptimizer count or stride");
        return count * stride;
    }

    static void range(int available, int offset, int size) {
        if (size < 0 || offset < 0 || offset > available - size) throw malformed();
    }

    static IllegalArgumentException malformed() {
        return new IllegalArgumentException("Invalid meshoptimizer stream or buffer range");
    }

    static int unzig(int x) {
        return (x >>> 1) ^ -(x & 1);
    }

    static final class Input {
        final byte[] bytes;
        int position;
        int end;

        Input(byte[] bytes, int position, int end) {
            this.bytes = bytes;
            this.position = position;
            this.end = end;
        }

        int take(int size) {
            if (size > end - position) throw malformed();
            int start = position;
            position += size;
            return start;
        }

        int trimTail(int size) {
            if (size > end - position) throw malformed();
            end -= size;
            return end;
        }

        int next() {
            return bytes[take(1)] & 255;
        }

        int varint() {
            int v = next();
            if (v < 128) return v;
            int result = v & 127;
            for (int shift = 7; shift <= 28; shift += 7) {
                v = next();
                if (shift == 28 && v > 15) throw malformed();
                result |= (v & 127) << shift;
                if (v < 128) return result;
            }
            throw malformed();
        }
    }
}
