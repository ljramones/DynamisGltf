package org.dynamisengine.meshopt.codec;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.nio.ByteOrder;
import java.util.Objects;

/** Lossless meshoptimizer vertex, triangle and index-sequence streams in little-endian order. */
public final class MeshoptCodec {
    public enum Mode {
        ATTRIBUTES,
        TRIANGLES,
        INDICES
    }

    static final VarHandle WORD =
            MethodHandles.byteArrayViewVarHandle(int[].class, ByteOrder.LITTLE_ENDIAN);
    static final VarHandle HALF =
            MethodHandles.byteArrayViewVarHandle(short[].class, ByteOrder.LITTLE_ENDIAN);

    private MeshoptCodec() {}

    /**
     * Allocates a destination after checking the declared layout against the minimum encoded
     * length.
     */
    public static byte[] decode(
            Mode mode, byte[] source, int offset, int length, int count, int stride) {
        int size = decodedSize(mode, count, stride);
        range(source.length, offset, length);
        if (length == 0) throw malformed();
        int header = source[offset] & 255;
        int version = header & 1;
        long minimum =
                switch (mode) {
                    case INDICES -> 5L + count;
                    case TRIANGLES -> 17L + count / 3;
                    case ATTRIBUTES -> {
                        int block = VertexCodec.blockSize(stride);
                        long blocks = (count + (long) block - 1) / block;
                        int channels = version == 0 ? 0 : stride / 4;
                        long controls =
                                version == 0 ? ((count + 63L) / 64) * stride : blocks * channels;
                        yield 1L + Math.max(stride + channels, version == 0 ? 32 : 24) + controls;
                    }
                };
        if (length < minimum) throw new IllegalArgumentException("Truncated meshoptimizer stream");
        int expected =
                switch (mode) {
                    case ATTRIBUTES -> 0xa0;
                    case TRIANGLES -> 0xe0;
                    case INDICES -> 0xd0;
                };
        if ((header & 0xfe) != expected) throw malformed();
        byte[] destination = new byte[size];
        decode(mode, source, offset, length, destination, 0, count, stride);
        return destination;
    }

    /** Decodes one complete stream. Input and output windows must be disjoint. */
    public static void decode(
            Mode mode,
            byte[] source,
            int offset,
            int length,
            byte[] destination,
            int destinationOffset,
            int count,
            int stride) {
        Objects.requireNonNull(mode);
        int size = decodedSize(mode, count, stride);
        range(source.length, offset, length);
        range(destination.length, destinationOffset, size);
        if (source == destination
                && offset < destinationOffset + size
                && destinationOffset < offset + length)
            throw new IllegalArgumentException("Overlapping codec windows");
        if (length == 0) throw malformed();
        int header = source[offset] & 255;
        int type =
                switch (mode) {
                    case ATTRIBUTES -> 0xa0;
                    case TRIANGLES -> 0xe0;
                    case INDICES -> 0xd0;
                };
        if ((header & 0xfe) != type)
            throw new IllegalArgumentException("Unsupported meshoptimizer stream header");
        int version = header & 1;
        var input = new Input(source, offset + 1, offset + length);
        switch (mode) {
            case ATTRIBUTES ->
                    VertexCodec.decode(
                            input, destination, destinationOffset, count, stride, version);
            case INDICES ->
                    IndexCodec.sequence(input, destination, destinationOffset, count, stride);
            case TRIANGLES ->
                    IndexCodec.triangles(
                            input, destination, destinationOffset, count, stride, version);
        }
        if (input.position != input.end) throw malformed();
    }

    /**
     * Encodes little-endian elements. Triangle streams preserve winding and may rotate a triangle's
     * first index.
     */
    public static byte[] encode(Mode mode, byte[] raw, int stride, int version, int level) {
        Objects.requireNonNull(mode);
        if (version < 0
                || version > 1
                || level < 0
                || level > 3
                || stride <= 0
                || raw.length % stride != 0)
            throw new IllegalArgumentException("Invalid meshoptimizer encoding parameters");
        decodedSize(mode, raw.length / stride, stride);
        return switch (mode) {
            case ATTRIBUTES -> VertexEncoder.encode(raw, stride, version, level);
            case TRIANGLES -> new IndexCodec().encodeTriangles(raw, stride, version);
            case INDICES -> IndexCodec.encodeSequence(raw, stride, version);
        };
    }

    static int decodedSize(Mode mode, int count, int stride) {
        boolean valid =
                mode == Mode.ATTRIBUTES
                        ? stride > 0 && stride <= 256 && stride % 4 == 0
                        : (stride == 2 || stride == 4)
                                && (mode != Mode.TRIANGLES || count % 3 == 0);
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
