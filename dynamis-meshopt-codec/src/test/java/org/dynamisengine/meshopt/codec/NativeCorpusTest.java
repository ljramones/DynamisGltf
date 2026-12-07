package org.dynamisengine.meshopt.codec;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.HexFormat;
import java.util.Random;

class NativeCorpusTest {
    @Test
    void decodesNativeVectorsAndContainsCorruptionWithinTheInputWindow() throws IOException {
        try (var stream = NativeCorpusTest.class.getResourceAsStream("/native-v1.txt")) {
            for (String row :
                    new String(stream.readAllBytes(), java.nio.charset.StandardCharsets.US_ASCII)
                            .lines()
                            .toList()) {
                String[] fields = row.split(" ");
                var mode = MeshoptCodec.Mode.valueOf(fields[0]);
                int stride = Integer.parseInt(fields[1]);
                byte[] encoded = HexFormat.of().parseHex(fields[4]);
                byte[] expected = HexFormat.of().parseHex(fields[5]);
                byte[] actual = new byte[expected.length];
                int count = actual.length / stride;
                MeshoptCodec.decode(mode, encoded, 0, encoded.length, actual, 0, count, stride);
                assertArrayEquals(expected, actual, fields[0]);
                for (int cut = 0; cut < encoded.length; cut++) {
                    checkMutation(mode, stride, count, encoded, cut);
                }
                var random = new Random(0x5354524d32L);
                for (int sample = 0; sample < 32; sample++) {
                    byte[] flipped = encoded.clone();
                    flipped[random.nextInt(flipped.length)] ^= (byte) (1 << random.nextInt(8));
                    checkMutation(mode, stride, count, flipped, flipped.length);
                }
                assertThrows(
                        IllegalArgumentException.class,
                        () -> MeshoptCodec.decode(mode, encoded, 0, 1, actual, 0, count, stride));
            }
        }
    }

    private static void checkMutation(
            MeshoptCodec.Mode mode, int stride, int count, byte[] data, int size) {
        // Changing surrounding bytes must never affect success, failure or output.
        var standalone = java.util.Arrays.copyOf(data, size);
        byte[] output = new byte[count * stride];
        try {
            MeshoptCodec.decode(mode, standalone, 0, size, output, 0, count, stride);
        } catch (IllegalArgumentException invalid) {
            assertThrows(
                    IllegalArgumentException.class,
                    () -> MeshoptCodec.decode(mode, data, 0, size, output, 0, count, stride));
            return;
        }
        byte[] actual = new byte[output.length];
        MeshoptCodec.decode(mode, data, 0, size, actual, 0, count, stride);
        assertArrayEquals(output, actual);
    }
}
