package org.dynamisengine.meshopt.bench;

import org.dynamisengine.meshopt.codec.MeshoptCodec;
import org.openjdk.jmh.annotations.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

@State(Scope.Thread)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@Threads(1)
public class CodecBenchmark {
    @Param({
        "positions-v0",
        "positions-v1",
        "triangles-v0",
        "triangles-v1",
        "sequence-v0",
        "sequence-v1"
    })
    public String stream;

    private byte[] encoded, destination;
    private int count, stride;
    private MeshoptCodec.Mode mode;

    @Setup
    public void setup() throws Exception {
        var dir = Path.of(System.getProperty("codec.corpus"));
        String[] row =
                Files.readAllLines(dir.resolve("manifest.txt")).stream()
                        .map(line -> line.split(" "))
                        .filter(r -> r[3].equals(stream))
                        .findFirst()
                        .orElseThrow();
        mode = MeshoptCodec.Mode.valueOf(row[0]);
        count = Integer.parseInt(row[1]);
        stride = Integer.parseInt(row[2]);
        encoded = Files.readAllBytes(dir.resolve(stream + ".encoded"));
        destination = new byte[Math.multiplyExact(count, stride)];
    }

    @Benchmark
    public byte[] decode() {
        MeshoptCodec.decode(mode, encoded, 0, encoded.length, destination, 0, count, stride);
        return destination;
    }
}
