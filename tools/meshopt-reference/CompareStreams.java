import org.dynamisengine.meshopt.codec.MeshoptCodec;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

/** Compare every element of a decoded view before applying a lossy filter. */
class CompareStreams {
    public static void main(String[] args) throws Exception {
        var manifest = Path.of(args[0]);
        var base = manifest.getParent();
        long bytes = 0;
        int views = 0;
        for (String row : Files.readAllLines(manifest)) {
            String[] fields = row.split(" ");
            var mode = MeshoptCodec.Mode.valueOf(fields[0]);
            int count = Integer.parseInt(fields[1]);
            int stride = Integer.parseInt(fields[2]);
            var encoded = Files.readAllBytes(base.resolve(fields[3] + ".encoded"));
            var expected = Files.readAllBytes(base.resolve(fields[3] + ".raw"));
            var actual = new byte[Math.multiplyExact(count, stride)];
            MeshoptCodec.decode(mode, encoded, 0, encoded.length, actual, 0, count, stride);
            int mismatch = Arrays.mismatch(actual, expected);
            if (mismatch != -1)
                throw new AssertionError(fields[3] + " differs at byte " + mismatch);
            bytes += actual.length;
            views++;
        }
        System.out.println(views + " native streams, " + bytes + " decoded bytes matched");
    }
}
