package org.dynamisengine.meshopt.codec;

import java.io.ByteArrayOutputStream;

/** A sequential output stream whose reserved control bytes can be filled after their payload. */
final class CodecOutput extends ByteArrayOutputStream {
    int reserve(int bytes) {
        int position = size();
        for (int i = 0; i < bytes; i++) write(0);
        return position;
    }

    void bits(int position, int value) {
        buf[position] |= (byte) value;
    }

    void varint(int value) {
        while ((value & ~127) != 0) {
            write(value | 128);
            value >>>= 7;
        }
        write(value);
    }
}
