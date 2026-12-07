package org.dynamisengine.meshopt.codec;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.HexFormat;

class FilterTest {
    @Test
    void matchesScalarReferenceInBothDirections() throws Exception {
        try (var stream = getClass().getResourceAsStream("/filters-v1.txt")) {
            var hex = HexFormat.of();
            for (String line :
                    new String(stream.readAllBytes(), java.nio.charset.StandardCharsets.US_ASCII)
                            .lines()
                            .toList()) {
                String[] fields = line.split(" ");
                var filter = MeshoptFilter.valueOf(fields[0]);
                int stride = Integer.parseInt(fields[1]), bits = Integer.parseInt(fields[2]);
                var components =
                        ByteBuffer.wrap(hex.parseHex(fields[4]))
                                .order(ByteOrder.LITTLE_ENDIAN)
                                .asFloatBuffer();
                float[] values = new float[components.remaining()];
                components.get(values);
                byte[] expected = hex.parseHex(fields[5]);
                assertArrayEquals(
                        expected,
                        filter.encode(
                                values,
                                stride,
                                bits,
                                MeshoptFilter.ExponentMode.valueOf(fields[3])),
                        line.substring(0, 20));
                byte[] window = new byte[expected.length + 2];
                System.arraycopy(expected, 0, window, 1, expected.length);
                filter.decode(window, 1, expected.length / stride, stride);
                assertEquals(0, window[0]);
                assertEquals(0, window[window.length - 1]);
                assertArrayEquals(
                        hex.parseHex(fields[6]),
                        java.util.Arrays.copyOfRange(window, 1, window.length - 1));
            }
        }
    }
}
