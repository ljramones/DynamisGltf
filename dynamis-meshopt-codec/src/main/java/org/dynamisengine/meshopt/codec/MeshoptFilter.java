// Port of meshoptimizer v1.0 vertexfilter.cpp, MIT, Copyright 2016-2025 Arseny Kapoulkine.
package org.dynamisengine.meshopt.codec;

import static org.dynamisengine.meshopt.codec.MeshoptCodec.*;

import java.util.Arrays;

/** Attribute filters using the scalar reference's binary32 arithmetic and rounding. */
public enum MeshoptFilter {
    NONE,
    OCTAHEDRAL,
    QUATERNION,
    EXPONENTIAL,
    COLOR;

    public enum ExponentMode {
        SEPARATE,
        SHARED_VECTOR,
        SHARED_COMPONENT,
        CLAMPED
    }

    public boolean supportsStride(int stride) {
        return switch (this) {
            case NONE -> stride > 0;
            case OCTAHEDRAL, COLOR -> stride == 4 || stride == 8;
            case QUATERNION -> stride == 8;
            case EXPONENTIAL -> stride > 0 && stride <= 256 && stride % 4 == 0;
        };
    }

    /** Applies the filter in place to one decoded attribute view. */
    public void decode(byte[] data, int offset, int count, int stride) {
        if (!supportsStride(stride) || count < 0 || (long) count * stride > Integer.MAX_VALUE)
            throw new IllegalArgumentException("Invalid filter layout");
        range(data.length, offset, count * stride);
        if (this == NONE) return;
        int end = offset + count * stride;
        if (this == EXPONENTIAL) {
            for (int i = offset; i < end; i += 4) {
                int v = (int) WORD.get(data, i);
                float decoded = power(v >> 24) * (v << 8 >> 8);
                WORD.set(data, i, Float.floatToRawIntBits(decoded));
            }
            return;
        }
        int width = stride / 4;
        int max = (1 << (width * 8)) - 1;
        for (int i = offset; i < end; i += stride) {
            int x = component(data, i, width), y = component(data, i + width, width);
            int z = component(data, i + 2 * width, width),
                    w = component(data, i + 3 * width, width);
            switch (this) {
                case OCTAHEDRAL -> {
                    z -= Math.abs(x) + Math.abs(y);
                    int t = Math.min(0, z);
                    x += x >= 0 ? t : -t;
                    y += y >= 0 ? t : -t;
                    float length = sqrt((float) x * x + (float) y * y + (float) z * z);
                    float scale = (max >>> 1) / length;
                    put(data, i, width, round(x * scale));
                    put(data, i + width, width, round(y * scale));
                    put(data, i + 2 * width, width, round(z * scale));
                }
                case QUATERNION -> {
                    float s = w | 3;
                    float ww = s * s * 2f - (float) x * x - (float) y * y - (float) z * z;
                    float scale = (32767f / sqrt(2f)) / s;
                    put(data, i + ((w + 1) & 3) * 2, 2, round(x * scale));
                    put(data, i + ((w + 2) & 3) * 2, 2, round(y * scale));
                    put(data, i + ((w + 3) & 3) * 2, 2, round(z * scale));
                    put(data, i + (w & 3) * 2, 2, round(sqrt(Math.max(0f, ww)) * scale));
                }
                case COLOR -> {
                    int alpha = w & max;
                    int mask = (Integer.highestOneBit(alpha) << 1) - 1;
                    x &= max;
                    float scale = (float) max / mask;
                    put(data, i, width, (int) ((x + y - z) * scale + 0.5f));
                    put(data, i + width, width, (int) ((x + z) * scale + 0.5f));
                    put(data, i + 2 * width, width, (int) ((x - y - z) * scale + 0.5f));
                    put(
                            data,
                            i + 3 * width,
                            width,
                            (int) ((((alpha << 1) & mask) | (alpha & 1)) * scale + 0.5f));
                }
                default -> throw new AssertionError();
            }
        }
    }

    /** Encodes XYZW normals, quaternions, RGBA colours, or stride/4 floating-point components. */
    public byte[] encode(float[] values, int stride, int bits, ExponentMode exponentMode) {
        if (this == NONE || !supportsStride(stride))
            throw new IllegalArgumentException("Invalid encoding filter or stride");
        int components = this == EXPONENTIAL ? stride / 4 : 4;
        int min = this == EXPONENTIAL ? 1 : this == QUATERNION ? 4 : 2;
        int max = this == EXPONENTIAL ? 24 : stride * 2;
        if (bits < min || bits > max || values.length % components != 0)
            throw new IllegalArgumentException("Invalid filter precision or component count");
        for (float value : values)
            if (!Float.isFinite(value))
                throw new IllegalArgumentException("Nonfinite filter input");
        byte[] dst = new byte[Math.multiplyExact(values.length / components, stride)];
        if (this == EXPONENTIAL) {
            encodeExponents(values, dst, components, bits, exponentMode);
            return dst;
        }
        int width = stride / 4;
        for (int j = 0, p = 0; j < values.length; j += 4, p += stride) {
            float x = values[j], y = values[j + 1], z = values[j + 2], w = values[j + 3];
            int a, b, c, d;
            switch (this) {
                case OCTAHEDRAL -> {
                    float sum = Math.abs(x) + Math.abs(y) + Math.abs(z);
                    float scale = sum == 0 ? 0 : 1f / sum;
                    x *= scale;
                    y *= scale;
                    a = snorm(z >= 0 ? x : (1f - Math.abs(y)) * (x >= 0 ? 1 : -1), bits);
                    b = snorm(z >= 0 ? y : (1f - Math.abs(x)) * (y >= 0 ? 1 : -1), bits);
                    c = snorm(1, bits);
                    d = snorm(w, width * 8);
                }
                case QUATERNION -> {
                    int largest = 0;
                    for (int k = 1; k < 4; k++)
                        if (Math.abs(values[j + k]) > Math.abs(values[j + largest])) largest = k;
                    float scale = values[j + largest] < 0 ? -sqrt(2f) : sqrt(2f);
                    a = snorm(values[j + ((largest + 1) & 3)] * scale, bits);
                    b = snorm(values[j + ((largest + 2) & 3)] * scale, bits);
                    c = snorm(values[j + ((largest + 3) & 3)] * scale, bits);
                    d = (snorm(1, bits) & ~3) | largest;
                }
                case COLOR -> {
                    int r = unorm(x, bits), g = unorm(y, bits), blue = unorm(z, bits);
                    b = (r - blue) / 2;
                    int tmp = blue + b;
                    c = (g - tmp) / 2;
                    a = tmp + c;
                    d = unorm(w, bits - 1) | (1 << (bits - 1));
                }
                default -> throw new AssertionError();
            }
            put(dst, p, width, a);
            put(dst, p + width, width, b);
            put(dst, p + 2 * width, width, c);
            put(dst, p + 3 * width, width, d);
        }
        return dst;
    }

    private static void encodeExponents(
            float[] values, byte[] dst, int components, int bits, ExponentMode mode) {
        java.util.Objects.requireNonNull(mode);
        int[] shared = new int[components];
        Arrays.fill(shared, -100);
        if (mode == ExponentMode.SHARED_COMPONENT) {
            for (int i = 0; i < values.length; i++)
                shared[i % components] = Math.max(shared[i % components], exponent(values[i]));
        }
        for (int j = 0; j < values.length; j += components) {
            int vector = -100;
            if (mode == ExponentMode.SHARED_VECTOR)
                for (int k = 0; k < components; k++)
                    vector = Math.max(vector, exponent(values[j + k]));
            for (int k = 0; k < components; k++) {
                float v = values[j + k];
                int e =
                        switch (mode) {
                            case SEPARATE -> Math.max(-100, exponent(v));
                            case CLAMPED -> Math.max(0, exponent(v));
                            case SHARED_COMPONENT -> shared[k];
                            case SHARED_VECTOR -> vector;
                        };
                e -= bits - 1;
                WORD.set(dst, (j + k) * 4, (round(v * power(-e)) & 0xffffff) | (e << 24));
            }
        }
    }

    private static int exponent(float v) {
        return v == 0 ? 0 : ((Float.floatToRawIntBits(v) >>> 23) & 255) - 126;
    }

    private static float power(int e) {
        return Float.intBitsToFloat((e + 127) << 23);
    }

    private static float sqrt(float v) {
        return (float) Math.sqrt(v);
    }

    private static int round(float v) {
        return (int) (v + (v >= 0 ? 0.5f : -0.5f));
    }

    private static int snorm(float v, int bits) {
        return round(Math.clamp(v, -1f, 1f) * ((1 << (bits - 1)) - 1));
    }

    private static int unorm(float v, int bits) {
        return (int) (Math.clamp(v, 0f, 1f) * ((1 << bits) - 1) + 0.5f);
    }

    private static int component(byte[] data, int i, int width) {
        return width == 1 ? data[i] : (short) HALF.get(data, i);
    }

    private static void put(byte[] data, int i, int width, int v) {
        if (width == 1) data[i] = (byte) v;
        else HALF.set(data, i, (short) v);
    }
}
