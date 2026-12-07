import org.dynamisengine.meshopt.codec.MeshoptCodec;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Random;
import java.util.zip.CRC32C;

/** Deterministic stream mutations with distinct backing bytes beyond each tested window. */
class CorruptStreams {
    public static void main(String[] args) throws Exception {
        Path dir = Path.of(args[0]);
        int mutations = 0;
        var rng = new Random(0x5354524d32L);
        for (String line : Files.readAllLines(dir.resolve("manifest.txt"))) {
            var f = line.split(" ");
            var mode = MeshoptCodec.Mode.valueOf(f[0]);
            int count = Integer.parseInt(f[1]), stride = Integer.parseInt(f[2]);
            String suffix = Files.exists(dir.resolve(f[3] + ".encoded")) ? ".encoded" : ".v1-l0";
            byte[] source = Files.readAllBytes(dir.resolve(f[3] + suffix));
            byte[] padded = Arrays.copyOf(source, source.length + 64);
            byte[] output = new byte[count * stride + 2];
            for (int sample = 0; sample < 16; sample++) {
                int cut =
                        switch (sample) {
                            case 0 -> 0;
                            case 1 -> 1;
                            case 2 -> source.length - 1;
                            case 3 -> source.length / 2;
                            default -> rng.nextInt(source.length);
                        };
                if (sample >= 8) {
                    cut = source.length;
                    int flip = rng.nextInt(cut);
                    padded[flip] ^= (byte) (1 << rng.nextInt(8));
                }
                long result = check(mode, padded, cut, count, stride, output);
                // A compact copy has a real Java array boundary at the logical end of stream.
                long compact = check(mode, Arrays.copyOf(padded, cut), cut, count, stride, output);
                if (result != compact)
                    throw new AssertionError(f[3] + " depends on bytes outside the input window");
                System.arraycopy(source, 0, padded, 0, source.length);
                mutations++;
            }
        }
        System.out.println(mutations + " corruption cases matched with compact and padded inputs");
    }

    static long check(
            MeshoptCodec.Mode mode,
            byte[] input,
            int length,
            int count,
            int stride,
            byte[] output) {
        output[0] = 17;
        output[output.length - 1] = 23;
        long result = -1;
        try {
            MeshoptCodec.decode(mode, input, 0, length, output, 1, count, stride);
            var crc = new CRC32C();
            crc.update(output, 1, output.length - 2);
            result = crc.getValue();
        } catch (IllegalArgumentException invalid) {
            // Mutating a stream can give another valid encoding or a controlled format error.
        }
        if (output[0] != 17 || output[output.length - 1] != 23)
            throw new AssertionError("Output window overwritten");
        return result;
    }
}
