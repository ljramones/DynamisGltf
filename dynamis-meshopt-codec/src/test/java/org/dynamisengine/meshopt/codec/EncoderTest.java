package org.dynamisengine.meshopt.codec;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import java.util.HexFormat;

class EncoderTest {
    @Test
    void encodesAllFormatsAndLevelsWithinNativeSize() throws Exception {
        var hex = HexFormat.of();
        try (var input = getClass().getResourceAsStream("/native-v1.txt")) {
            for (String row :
                    new String(input.readAllBytes(), java.nio.charset.StandardCharsets.US_ASCII)
                            .lines()
                            .toList()) {
                String[] f = row.split(" ");
                var mode = MeshoptCodec.Mode.valueOf(f[0]);
                int stride = Integer.parseInt(f[1]);
                byte[] raw = hex.parseHex(f[5]);
                byte[] encoded =
                        MeshoptCodec.encode(
                                mode, raw, stride, Integer.parseInt(f[2]), Integer.parseInt(f[3]));
                byte[] decoded = new byte[raw.length];
                MeshoptCodec.decode(
                        mode, encoded, 0, encoded.length, decoded, 0, raw.length / stride, stride);
                assertArrayEquals(raw, decoded);
                assertTrue(encoded.length <= f[4].length() / 2 * 1.05);
            }
        }
    }
}
