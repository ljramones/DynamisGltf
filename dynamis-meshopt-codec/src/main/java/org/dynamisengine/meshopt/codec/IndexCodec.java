// Port of meshoptimizer v1.0 indexcodec.cpp, MIT, Copyright 2016-2025 Arseny Kapoulkine.
package org.dynamisengine.meshopt.codec;

import java.util.Arrays;
import static org.dynamisengine.meshopt.codec.MeshoptCodec.*;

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
                b = fb == 0 ? next++ : fb == 15 ? (last += unzig(in.varint())) : fifo.vertices[(fifo.vertex - fb) & 15];
                c = fc == 0 ? next++ : fc == 15 ? (last += unzig(in.varint())) : fifo.vertices[(fifo.vertex - fc) & 15];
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

    static void put(byte[] dst, int pos, int stride, int value) {
        if (stride == 4) WORD.set(dst, pos, value);
        else HALF.set(dst, pos, (short) value);
    }
}
