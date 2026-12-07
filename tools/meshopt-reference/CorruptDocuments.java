import org.dynamisengine.gltf.GltfLimits;
import org.dynamisengine.gltf.GltfReader;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Random;

/** Deterministic gltfpack GLB truncations and seeded bit flips, with a decoded storage budget. */
class CorruptDocuments {
    public static void main(String[] args) throws Exception {
        for (String path : args) {
            byte[] bytes = Files.readAllBytes(Path.of(path));
            var input = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
            int binary = 28 + input.getInt(12);
            var limits = new GltfLimits(bytes.length, 256L << 20);
            var original = GltfReader.read(input, null, limits, true);
            if (original.bufferViewCount() == 0) throw new AssertionError("empty source");
            int rejected = 0, valid = 0;
            var random = new Random(0x4d455348L);
            for (int cut :
                    new int[] {
                        0, 4, 11, 12, 19, binary - 1, binary, bytes.length / 2, bytes.length - 1
                    }) {
                if (read(input.slice(0, cut), limits))
                    throw new AssertionError("accepted truncated GLB " + cut);
                rejected++;
            }
            for (int i = 0; i < 40; i++) {
                int position =
                        i < 8
                                ? random.nextInt(binary)
                                : binary + random.nextInt(bytes.length - binary);
                byte mask = (byte) (1 << random.nextInt(8));
                bytes[position] ^= mask;
                if (read(input.duplicate(), limits)) valid++;
                else rejected++;
                bytes[position] ^= mask;
            }
            System.out.printf(
                    "%s controlled rejections=%d valid mutations=%d%n", path, rejected, valid);
        }
    }

    static boolean read(ByteBuffer source, GltfLimits limits) {
        try {
            GltfReader.read(source, null, limits, true);
            return true;
        } catch (IOException invalid) {
            checkBounds(invalid);
            return false;
        }
    }

    static void checkBounds(IOException ex) {
        for (Throwable cause = ex; cause != null; cause = cause.getCause())
            if (cause instanceof IndexOutOfBoundsException
                    || cause instanceof java.nio.BufferUnderflowException)
                throw new AssertionError("read outside supplied input", ex);
    }
}
