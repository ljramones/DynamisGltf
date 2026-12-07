import org.dynamisengine.meshopt.codec.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HexFormat;
import java.util.zip.CRC32C;

class CodecDeterminism {
    public static void main(String[] args) throws Exception {
        var dir = Path.of(args[0]);
        var crc = new CRC32C();
        var hex = HexFormat.of();
        for (String line : Files.readAllLines(dir.resolve("native-v1.txt"))) {
            String[] f = line.split(" ");
            var mode = MeshoptCodec.Mode.valueOf(f[0]);
            int stride = Integer.parseInt(f[1]);
            var raw = hex.parseHex(f[5]);
            var encoded =
                    MeshoptCodec.encode(
                            mode, raw, stride, Integer.parseInt(f[2]), Integer.parseInt(f[3]));
            crc.update(encoded);
            crc.update(
                    MeshoptCodec.decode(
                            mode, encoded, 0, encoded.length, raw.length / stride, stride));
        }
        for (String line : Files.readAllLines(dir.resolve("filters-v1.txt"))) {
            String[] f = line.split(" ");
            var raw = hex.parseHex(f[5]);
            int stride = Integer.parseInt(f[1]);
            MeshoptFilter.valueOf(f[0]).decode(raw, 0, raw.length / stride, stride);
            crc.update(raw);
        }
        System.out.printf("crc32c=%08x%n", crc.getValue());
    }
}
