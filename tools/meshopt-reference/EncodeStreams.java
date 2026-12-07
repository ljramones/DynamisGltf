import org.dynamisengine.meshopt.codec.MeshoptCodec;

import java.nio.file.Files;
import java.nio.file.Path;

/** Writes Java encodings for the external native decode and compression-ratio gate. */
class EncodeStreams {
    public static void main(String[] args) throws Exception {
        Path dir = Path.of(args[0]);
        for (String row : Files.readAllLines(dir.resolve("manifest.txt"))) {
            String[] f = row.split(" ");
            var mode = MeshoptCodec.Mode.valueOf(f[0]);
            byte[] raw = Files.readAllBytes(dir.resolve(f[3] + ".raw"));
            for (int version = 0; version <= 1; version++) {
                int levels = mode == MeshoptCodec.Mode.ATTRIBUTES ? 4 : 1;
                for (int level = 0; level < levels; level++) {
                    byte[] encoded =
                            MeshoptCodec.encode(mode, raw, Integer.parseInt(f[2]), version, level);
                    Files.write(dir.resolve(f[3] + ".v" + version + "-l" + level), encoded);
                }
            }
        }
    }
}
