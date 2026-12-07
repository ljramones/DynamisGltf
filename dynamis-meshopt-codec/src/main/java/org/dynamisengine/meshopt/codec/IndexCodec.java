// Port of meshoptimizer v1.0 indexcodec.cpp, MIT, Copyright 2016-2025 Arseny Kapoulkine.
package org.dynamisengine.meshopt.codec;

import static org.dynamisengine.meshopt.codec.MeshoptCodec.*;

import java.util.Arrays;

final class IndexCodec {
    private final int[] first = new int[16], second = new int[16], vertices = new int[16];
    private int edge, vertex;

    IndexCodec() {
        Arrays.fill(first, -1);
        Arrays.fill(second, -1);
        Arrays.fill(vertices, -1);
    }

    void pushEdge(int a, int b) {
        first[edge] = a;
        second[edge] = b;
        edge = (edge + 1) & 15;
    }

    void pushVertex(int a) {
        vertices[vertex] = a;
        vertex = (vertex + 1) & 15;
    }

    static void sequence(Input in, byte[] dst, int pos, int count, int stride) {
        in.trimTail(4);
        if (count > in.end - in.position) throw malformed();
        int[] last = new int[2];
        for (int i = 0; i < count; i++, pos += stride) {
            int value = in.varint();
            int slot = value & 1;
            last[slot] += unzig(value >>> 1);
            put(dst, pos, stride, last[slot]);
        }
    }

    static void triangles(Input in, byte[] dst, int pos, int count, int stride, int version) {
        int table = in.trimTail(16);
        int codes = in.take(count / 3);
        var fifo = new IndexCodec();
        int next = 0, last = 0;
        int max = version == 0 ? 15 : 13;
        for (int t = 0; t < count / 3; t++, pos += 3 * stride) {
            int code = in.bytes[codes + t] & 255;
            int a, b, c;
            if (code < 0xf0) {
                int edge = (fifo.edge - 1 - (code >>> 4)) & 15;
                a = fifo.first[edge];
                b = fifo.second[edge];
                int fc = code & 15;
                if (fc == 0) {
                    c = next++;
                    fifo.pushVertex(c);
                } else if (fc < max) {
                    c = fifo.vertices[(fifo.vertex - 1 - fc) & 15];
                } else {
                    last += fc == 15 ? unzig(in.varint()) : fc - (fc ^ 3);
                    c = last;
                    fifo.pushVertex(c);
                }
            } else {
                boolean explicit = code >= 0xfe;
                int aux = explicit ? in.next() : in.bytes[table + (code & 15)] & 255;
                if (explicit && aux == 0) next = 0;
                int fb = aux >>> 4, fc = aux & 15;
                if (!explicit && (fb == 15 || fc == 15)) throw malformed();
                a = code == 0xff ? (last += unzig(in.varint())) : next++;
                b =
                        fb == 0
                                ? next++
                                : fb == 15
                                        ? (last += unzig(in.varint()))
                                        : fifo.vertices[(fifo.vertex - fb) & 15];
                c =
                        fc == 0
                                ? next++
                                : fc == 15
                                        ? (last += unzig(in.varint()))
                                        : fifo.vertices[(fifo.vertex - fc) & 15];
                fifo.pushVertex(a);
                if (fb == 0 || fb == 15) fifo.pushVertex(b);
                if (fc == 0 || fc == 15) fifo.pushVertex(c);
                fifo.pushEdge(b, a);
            }
            fifo.pushEdge(c, b);
            fifo.pushEdge(a, c);
            put(dst, pos, stride, a);
            put(dst, pos + stride, stride, b);
            put(dst, pos + 2 * stride, stride, c);
        }
    }

    private static final int[] AUX = {
        0, 0x76, 0x87, 0x56, 0x67, 0x78, 0xa9, 0x86, 0x65, 0x89, 0x68, 0x98, 0x01, 0x69, 0, 0
    };

    static byte[] encodeSequence(byte[] raw, int stride, int version) {
        CodecOutput out = new CodecOutput();
        out.write(0xd0 | version);
        int[] last = new int[2];
        int slot = 0;
        for (int i = 0; i < raw.length; i += stride) {
            int index = get(raw, i, stride);
            if (Math.abs(index - last[slot]) >= 30) slot ^= 1;
            int delta = zig(index - last[slot]);
            if (delta < 0) {
                slot ^= 1;
                delta = zig(index - last[slot]);
                if (delta < 0)
                    throw new IllegalArgumentException("Index delta exceeds sequence format range");
            }
            out.varint((delta << 1) | slot);
            last[slot] = index;
        }
        out.reserve(4);
        return out.toByteArray();
    }

    byte[] encodeTriangles(byte[] raw, int stride, int version) {
        CodecOutput out = new CodecOutput();
        out.write(0xe0 | version);
        int count = raw.length / stride;
        int codes = out.reserve(count / 3);
        int last = 0, next = 0, max = version == 0 ? 15 : 13;
        int[] triangle = new int[3];
        for (int i = 0; i < count; i += 3) {
            for (int j = 0; j < 3; j++) triangle[j] = get(raw, (i + j) * stride, stride);
            int match = findEdge(triangle);
            int rotation =
                    match < 0 ? (triangle[1] == next ? 1 : triangle[2] == next ? 2 : 0) : match & 3;
            int a = triangle[rotation],
                    b = triangle[(rotation + 1) % 3],
                    c = triangle[(rotation + 2) % 3];
            int code;
            if (match >= 0) {
                int cached = findVertex(c);
                int fc = cached >= 1 && cached < max ? cached : c == next ? 0 : 15;
                if (fc == 0) next++;
                if (fc == 15 && version == 1) {
                    if (c + 1 == last) fc = 13;
                    else if (c == last + 1) fc = 14;
                }
                if (fc == 15) out.varint(zig(c - last));
                if (fc >= max) last = c;
                if (fc == 0 || fc >= max) pushVertex(c);
                code = ((match >>> 2) << 4) | fc;
            } else {
                boolean reset = version == 1 && a == 0 && b == 1 && c == 2 && next != 0;
                if (reset) {
                    next = 0;
                    Arrays.fill(vertices, -1);
                }
                int fb = findVertex(b), fc = findVertex(c);
                boolean free = a != next;
                if (!free) next++;
                fb = fb >= 0 && fb < 14 ? fb + 1 : b == next ? 0 : 15;
                if (fb == 0) next++;
                fc = fc >= 0 && fc < 14 ? fc + 1 : c == next ? 0 : 15;
                if (fc == 0) next++;
                int aux = (fb << 4) | fc;
                int table = 0;
                while (table < 14 && AUX[table] != aux) table++;
                if (!reset && !free && table < 14) code = 0xf0 | table;
                else {
                    code = free ? 0xff : 0xfe;
                    out.write(aux);
                }
                if (free) {
                    out.varint(zig(a - last));
                    last = a;
                }
                if (fb == 15) {
                    out.varint(zig(b - last));
                    last = b;
                }
                if (fc == 15) {
                    out.varint(zig(c - last));
                    last = c;
                }
                pushVertex(a);
                if (fb == 0 || fb == 15) pushVertex(b);
                if (fc == 0 || fc == 15) pushVertex(c);
                pushEdge(b, a);
            }
            out.bits(codes + i / 3, code);
            pushEdge(c, b);
            pushEdge(a, c);
        }
        for (int value : AUX) out.write(value);
        return out.toByteArray();
    }

    private int findEdge(int[] t) {
        for (int distance = 0; distance < 15; distance++) {
            int slot = (edge - 1 - distance) & 15;
            for (int j = 0; j < 3; j++)
                if (first[slot] == t[j] && second[slot] == t[(j + 1) % 3]) return distance * 4 + j;
        }
        return -1;
    }

    private int findVertex(int index) {
        for (int j = 0; j < 16; j++) if (vertices[(vertex - 1 - j) & 15] == index) return j;
        return -1;
    }

    private static int zig(int d) {
        return (d << 1) ^ (d >> 31);
    }

    private static int get(byte[] raw, int p, int stride) {
        return stride == 2 ? ((short) HALF.get(raw, p)) & 65535 : (int) WORD.get(raw, p);
    }

    static void put(byte[] dst, int pos, int stride, int value) {
        if (stride == 4) WORD.set(dst, pos, value);
        else HALF.set(dst, pos, (short) value);
    }
}
