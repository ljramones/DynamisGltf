// Port of meshoptimizer v1.0 vertexcodec.cpp, MIT, Copyright 2016-2025 Arseny Kapoulkine.
package org.dynamisengine.meshopt.codec;

import static org.dynamisengine.meshopt.codec.MeshoptCodec.*;

import java.util.Arrays;

final class VertexCodec {
    static final int[][] BITS = {{0, 2, 4, 8}, {0, 1, 2, 4}, {1, 2, 4, 8}};

    static int blockSize(int stride) {
        return Math.min(256, (8192 / stride) & ~15);
    }

    static void decode(Input in, byte[] dst, int start, int count, int stride, int version) {
        int channelBytes = version == 0 ? 0 : stride / 4;
        int seed = in.end - stride - channelBytes;
        in.trimTail(Math.max(stride + channelBytes, version == 0 ? 32 : 24));
        int block = blockSize(stride);
        byte[] deltas = new byte[4 * block];
        int[] previous = new int[stride / 4];
        for (int k = 0; k < previous.length; k++)
            previous[k] = (int) WORD.get(in.bytes, seed + 4 * k);
        for (int offset = 0; offset < count; ) {
            int n = Math.min(block, count - offset);
            int controls = in.take(channelBytes);
            for (int k = 0; k < stride; k += 4) {
                int control = version == 0 ? 0 : in.bytes[controls + k / 4] & 255;
                for (int lane = 0; lane < 4; lane++, control >>>= 2) {
                    int mode = control & 3;
                    int dest = lane * block;
                    switch (mode) {
                        case 2 -> Arrays.fill(deltas, dest, dest + n, (byte) 0);
                        case 3 -> System.arraycopy(in.bytes, in.take(n), deltas, dest, n);
                        default -> unpack(in, deltas, dest, n, BITS[version == 0 ? 0 : mode + 1]);
                    }
                }
                int channel = version == 0 ? 0 : in.bytes[seed + stride + k / 4] & 255;
                previous[k / 4] =
                        apply(
                                deltas,
                                block,
                                n,
                                channel,
                                previous[k / 4],
                                dst,
                                start + offset * stride + k,
                                stride);
            }
            offset += n;
        }
    }

    private static final java.lang.invoke.VarHandle LONG =
            java.lang.invoke.MethodHandles.byteArrayViewVarHandle(
                    long[].class, java.nio.ByteOrder.LITTLE_ENDIAN);
    private static final int[] TWO_BITS = new int[256];

    static {
        for (int b = 0; b < 256; b++)
            for (int j = 0; j < 4; j++) TWO_BITS[b] |= ((b >>> (6 - 2 * j)) & 3) << (8 * j);
    }

    // Spread eight little-endian nibbles into eight bytes; sentinel slots are patched below.
    private static long nibbles(int packed) {
        long x = Integer.toUnsignedLong(packed);
        x = (x | x << 16) & 0x0000ffff0000ffffL;
        x = (x | x << 8) & 0x00ff00ff00ff00ffL;
        return (x | x << 4) & 0x0f0f0f0f0f0f0f0fL;
    }

    private static void unpack(Input in, byte[] out, int dest, int count, int[] widths) {
        int groups = (count + 15) / 16;
        int header = in.take((groups + 3) / 4);
        for (int g = 0; g < groups; g++, dest += 16) {
            int bits = widths[in.bytes[header + g / 4] >>> (2 * (g & 3)) & 3];
            switch (bits) {
                case 0 -> {
                    LONG.set(out, dest, 0L);
                    LONG.set(out, dest + 8, 0L);
                }
                case 8 -> System.arraycopy(in.bytes, in.take(16), out, dest, 16);
                case 1 -> {
                    int masks = ((short) HALF.get(in.bytes, in.take(2))) & 65535;
                    LONG.set(out, dest, 0L);
                    LONG.set(out, dest + 8, 0L);
                    int literals = in.take(Integer.bitCount(masks));
                    while (masks != 0) {
                        out[dest + Integer.numberOfTrailingZeros(masks)] = in.bytes[literals++];
                        masks &= masks - 1;
                    }
                }
                case 2 -> {
                    int p = (int) WORD.get(in.bytes, in.take(4));
                    WORD.set(out, dest, TWO_BITS[p & 255]);
                    WORD.set(out, dest + 4, TWO_BITS[(p >>> 8) & 255]);
                    WORD.set(out, dest + 8, TWO_BITS[(p >>> 16) & 255]);
                    WORD.set(out, dest + 12, TWO_BITS[p >>> 24]);
                    // Put the 2-bit fields in vertex order, then select all 11 sentinels.
                    p = ((p & 0x33333333) << 2) | ((p >>> 2) & 0x33333333);
                    p = ((p & 0x0f0f0f0f) << 4) | ((p >>> 4) & 0x0f0f0f0f);
                    int masks = p & (p >>> 1) & 0x55555555;
                    int literals = in.take(Integer.bitCount(masks));
                    while (masks != 0) {
                        out[dest + (Integer.numberOfTrailingZeros(masks) >>> 1)] =
                                in.bytes[literals++];
                        masks &= masks - 1;
                    }
                }
                case 4 -> {
                    long p = (long) LONG.get(in.bytes, in.take(8));
                    p = ((p & 0x0f0f0f0f0f0f0f0fL) << 4) | ((p >>> 4) & 0x0f0f0f0f0f0f0f0fL);
                    LONG.set(out, dest, nibbles((int) p));
                    LONG.set(out, dest + 8, nibbles((int) (p >>> 32)));
                    long paired = p & (p >>> 1);
                    long masks = paired & (paired >>> 2) & 0x1111111111111111L;
                    int literals = in.take(Long.bitCount(masks));
                    while (masks != 0) {
                        out[dest + (Long.numberOfTrailingZeros(masks) >>> 2)] =
                                in.bytes[literals++];
                        masks &= masks - 1;
                    }
                }
                default -> throw new AssertionError();
            }
        }
    }

    private static int apply(
            byte[] d,
            int block,
            int n,
            int channel,
            int previous,
            byte[] dst,
            int pos,
            int stride) {
        switch (channel & 3) {
            case 0 -> {
                int a = previous, b = previous >>> 8, c = previous >>> 16, e = previous >>> 24;
                for (int i = 0; i < n; i++, pos += stride) {
                    a += unzig(d[i] & 255);
                    b += unzig(d[i + block] & 255);
                    c += unzig(d[i + 2 * block] & 255);
                    e += unzig(d[i + 3 * block] & 255);
                    previous = (a & 255) | (b & 255) << 8 | (c & 255) << 16 | e << 24;
                    WORD.set(dst, pos, previous);
                }
            }
            case 1 -> {
                int a = previous, b = previous >>> 16;
                for (int i = 0; i < n; i++, pos += stride) {
                    a += unzig((d[i] & 255) | (d[i + block] & 255) << 8);
                    b += unzig((d[i + 2 * block] & 255) | (d[i + 3 * block] & 255) << 8);
                    previous = (a & 65535) | b << 16;
                    WORD.set(dst, pos, previous);
                }
            }
            case 2 -> {
                int rot = channel >>> 4;
                for (int i = 0; i < n; i++, pos += stride) {
                    int delta =
                            (d[i] & 255)
                                    | (d[i + block] & 255) << 8
                                    | (d[i + 2 * block] & 255) << 16
                                    | d[i + 3 * block] << 24;
                    previous ^= Integer.rotateRight(delta, rot);
                    WORD.set(dst, pos, previous);
                }
            }
            default -> throw malformed();
        }
        return previous;
    }
}
