// Port of meshoptimizer v1.0 vertexcodec.cpp, MIT, Copyright 2016-2025 Arseny Kapoulkine.
package org.dynamisengine.meshopt.codec;

import static org.dynamisengine.meshopt.codec.MeshoptCodec.*;
import static org.dynamisengine.meshopt.codec.VertexCodec.*;

import java.util.Arrays;

final class VertexEncoder {
    static byte[] encode(byte[] raw, int stride, int version, int level) {
        int count = raw.length / stride;
        int block = blockSize(stride);
        byte[] lane = new byte[block];
        byte[] channels = new byte[version == 0 ? 0 : stride / 4];
        if (version != 0 && level > 1 && count > 1) {
            for (int k = 0; k < stride; k += 4)
                channels[k / 4] = (byte) channel(raw, stride, k, level, block, lane);
        }
        var out = new CodecOutput();
        out.write(0xa0 | version);
        for (int base = 0; base < count; ) {
            int n = Math.min(block, count - base);
            int groups = (n + 15) / 16;
            int header = out.reserve(channels.length);
            for (int k = 0; k < stride; k++) {
                int channel = version == 0 ? 0 : channels[k / 4];
                deltas(raw, stride, base, n, k, channel, lane);
                int control = version == 0 ? 0 : control(lane, groups, n, level);
                if (version != 0) out.bits(header + k / 4, control << (2 * (k & 3)));
                if (control == 3) out.write(lane, 0, n);
                else if (control != 2)
                    pack(out, lane, groups, BITS[version == 0 ? 0 : 1 + control]);
            }
            base += n;
        }
        int tail = stride + channels.length;
        out.reserve(Math.max(0, (version == 0 ? 32 : 24) - tail));
        if (count == 0) out.reserve(stride);
        else out.write(raw, 0, stride);
        out.writeBytes(channels);
        return out.toByteArray();
    }

    private static void deltas(
            byte[] raw, int stride, int base, int n, int k, int channel, byte[] dst) {
        int width = 1 << (channel & 3);
        int aligned = k & -width;
        int shift = (k - aligned) * 8;
        int pos = base * stride + aligned;
        int previous = word(raw, base == 0 ? pos : pos - stride, width);
        for (int i = 0; i < n; i++, pos += stride) {
            int v = word(raw, pos, width);
            int diff = v - previous;
            int delta =
                    switch (width) {
                        case 1 -> ((byte) diff << 1) ^ ((byte) diff >> 7);
                        case 2 -> ((short) diff << 1) ^ ((short) diff >> 15);
                        default -> Integer.rotateLeft(v ^ previous, channel >>> 4);
                    };
            dst[i] = (byte) (delta >>> shift);
            previous = v;
        }
        Arrays.fill(dst, n, (n + 15) & ~15, (byte) 0);
    }

    private static int word(byte[] raw, int p, int width) {
        return switch (width) {
            case 1 -> raw[p];
            case 2 -> (short) HALF.get(raw, p);
            default -> (int) WORD.get(raw, p);
        };
    }

    private static int length(byte[] data, int base, int bits) {
        if (bits == 8) return 16;
        int mask = (1 << bits) - 1, size = bits * 2;
        if (bits == 0) {
            for (int i = 0; i < 16; i++) if (data[base + i] != 0) return 1000;
        } else {
            for (int i = 0; i < 16; i++) if ((data[base + i] & 255) >= mask) size++;
        }
        return size;
    }

    private static int control(byte[] lane, int groups, int n, int level) {
        boolean zero = true;
        int size0 = (groups + 3) / 4, size1 = size0;
        for (int i = 0; i < groups * 16; i += 16) {
            int z = length(lane, i, 0);
            zero &= z == 0;
            if (level != 0) {
                int common =
                        Math.min(
                                length(lane, i, 1),
                                Math.min(length(lane, i, 2), length(lane, i, 4)));
                size0 += Math.min(z, common);
                size1 += Math.min(16, common);
            }
        }
        if (zero) return 2;
        if (level == 0) return 1;
        if (Math.min(size0, size1) >= n) return 3;
        return size0 < size1 ? 0 : 1;
    }

    private static void pack(CodecOutput out, byte[] lane, int groups, int[] widths) {
        int header = out.reserve((groups + 3) / 4);
        int previous = -1;
        for (int g = 0; g < groups; g++) {
            int start = g * 16, best = 3, size = length(lane, start, widths[3]);
            for (int j = 0; j < 3; j++) {
                int candidate = length(lane, start, widths[j]);
                if (candidate < size
                        || (candidate == size && widths[j] == previous && widths[best] != 8)) {
                    best = j;
                    size = candidate;
                }
            }
            previous = widths[best];
            out.bits(header + g / 4, best << (2 * (g & 3)));
            if (previous == 8) out.write(lane, start, 16);
            else if (previous != 0) {
                int bits = previous, mask = (1 << bits) - 1, per = 8 / bits;
                for (int i = 0; i < 16; i += per) {
                    int packed = 0;
                    for (int j = 0; j < per; j++) {
                        int v = Math.min(mask, lane[start + i + j] & 255);
                        packed |= v << (bits == 1 ? j : 8 - (j + 1) * bits);
                    }
                    out.write(packed);
                }
                for (int i = start; i < start + 16; i++)
                    if ((lane[i] & 255) >= mask) out.write(lane[i]);
            }
        }
    }

    private static int channel(byte[] raw, int stride, int k, int level, int block, byte[] lane) {
        int count = raw.length / stride;
        int rotation = level >= 3 ? rotation(raw, stride, k) : 0;
        int best = 0;
        long bestSize = Long.MAX_VALUE;
        for (int c = 0; c < (level >= 3 ? 3 : 2); c++) {
            long size = 0;
            int mode = c == 2 ? c | (rotation << 4) : c;
            for (int base = 0; base < count; base += block * 3) {
                int n = Math.min(block, count - base);
                for (int j = 0; j < 4; j++) {
                    deltas(raw, stride, base, n, k + j, mode, lane);
                    for (int i = 0; i < n; i += 16)
                        size +=
                                Math.min(
                                        16,
                                        Math.min(
                                                length(lane, i, 1),
                                                Math.min(length(lane, i, 2), length(lane, i, 4))));
                }
            }
            if (size < bestSize) {
                bestSize = size;
                best = mode;
            }
        }
        return best;
    }

    private static int rotation(byte[] raw, int stride, int k) {
        long[] sizes = new long[8];
        int previous = (int) WORD.get(raw, k);
        int count = raw.length / stride;
        for (int i = 0; i < count; i += 16) {
            int changed = 0;
            for (int j = i; j < Math.min(count, i + 16); j++) {
                int value = (int) WORD.get(raw, j * stride + k);
                changed |= value ^ previous;
                previous = value;
            }
            for (int r = 0; r < 8; r++) {
                int bits = Integer.rotateLeft(changed, r);
                for (int j = 0; j < 4; j++, bits >>>= 8) {
                    int v = bits & 255;
                    sizes[r] += v == 0 ? 0 : v <= 3 ? 2 : v <= 15 ? 4 : 8;
                }
            }
        }
        int best = 0;
        for (int i = 1; i < 8; i++) if (sizes[i] < sizes[best]) best = i;
        return best;
    }
}
