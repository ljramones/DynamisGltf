package org.dynamisengine.gltf;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class ReaderValidationTest {
    @TempDir Path dir;

    private void rejects(String stem, String json, String message) throws IOException {
        var file = Files.writeString(dir.resolve(stem + ".gltf"), json);
        assertTimeoutPreemptively(Duration.ofSeconds(3), () -> {
            var failure = assertThrows(IOException.class, () -> GltfReader.read(file));
            assertTrue(failure.getMessage().contains(file.toString()), failure::getMessage);
            assertTrue(failure.getMessage().contains(message), failure::getMessage);
        });
    }

    @Test void shortViewReportsSource() throws IOException {
        rejects("view", """
            {"buffers":[{"byteLength":3,"uri":"data:application/octet-stream;base64,AAAA"}],
             "bufferViews":[{"buffer":0,"byteLength":4}],"accessors":[{"bufferView":0,"componentType":5121,"type":"VEC3","count":3}],
             "meshes":[{"primitives":[{"attributes":{"POSITION":0}}]}]}
            """, "bufferView range");
    }

    @Test void compressionOnTinyViewReportsSource() throws IOException {
        rejects("view-codec", """
            {"bufferViews":[{"byteLength":12,"extensions":{"KHR_meshopt_compression":{}}}]}
            """, "meshopt compression is not supported yet");
    }

    @Test void requiredCompressionReportsSource() throws IOException {
        rejects("required-codec", "{\"extensionsRequired\":[\"EXT_meshopt_compression\"]}", "meshopt compression is not supported yet");
    }

    @Test void metadataAtFirstDisallowedDepthReportsSource() throws IOException {
        rejects("depth", "{\"extras\":" + "[".repeat(64) + "0" + "]".repeat(64) + "}", "JSON nesting exceeds 64");
    }

    @Test
    void rejectsBufferViewOutsideBuffer() {
        LoaderLimits.rejectsPromptly(36, "bufferView range", () -> GltfBufferOps.checkViewRange(36, 1, 36));
        LoaderLimits.rejectsPromptly(36, "bufferView range", () -> GltfBufferOps.checkViewRange(36, 100, 2147483600));
    }

    @Test
    void rejectsUnsupportedMeshoptViewBeforeAllocation() {
        var view = java.util.Map.<String, Object>of("byteLength", 2_000_000_000, "extensions",
            java.util.Map.of("KHR_meshopt_compression", java.util.Map.of()));
        LoaderLimits.rejectsPromptly(0, "meshopt compression is not supported yet",
            () -> GltfBufferOps.checkExtensions(java.util.Map.of(), List.of(view)));
    }

    @Test
    void rejectsUnsupportedMeshoptExtensionBeforeDecode() {
        var view = java.util.Map.<String, Object>of("byteLength", 2_000_000_000);
        var root = java.util.Map.<String, Object>of("extensionsRequired", List.of("EXT_meshopt_compression"));
        LoaderLimits.rejectsPromptly(0, "meshopt compression is not supported yet",
            () -> GltfBufferOps.checkExtensions(root, List.of(view)));
    }

    @Test
    void rejectsNestingBeyondLimit(@TempDir Path dir) throws IOException {
        String mesh = """
            {"accessors":[{"componentType":5126,"count":3,"type":"VEC3"}],
            "meshes":[{"primitives":[{"attributes":{"POSITION":0}}]}],"extras":%s}
            """;
        var file = dir.resolve("nested.gltf");
        Files.writeString(file, mesh.formatted("[".repeat(63) + "0" + "]".repeat(63)));
        assertEquals(3, GltfReader.read(file).accessors().getFirst().count());
        Files.writeString(file, mesh.formatted("[".repeat(64) + "0" + "]".repeat(64)));
        LoaderLimits.rejectsPromptly((int)Files.size(file), "JSON nesting exceeds 64", () -> GltfReader.read(file));
    }

    @Test
    void externalBufferMustResolveInsideAssetDirectory(@TempDir Path dir) throws IOException {
        var folder = Files.createDirectory(dir.resolve("asset"));
        var sibling = Files.write(dir.resolve("shared.bin"), new byte[36]);
        Files.createSymbolicLink(folder.resolve("buffer.bin"), sibling);
        var file = Files.writeString(folder.resolve("model.gltf"), """
            {"buffers":[{"uri":"buffer.bin","byteLength":36}],
            "bufferViews":[{"buffer":0,"byteLength":36}],
            "accessors":[{"bufferView":0,"componentType":5126,"type":"VEC3","count":3}],
            "meshes":[{"primitives":[{"attributes":{"POSITION":0}}]}]}
            """);
        var ex = assertThrows(IOException.class, () -> GltfReader.read(file));
        assertTrue(ex.getMessage().contains(file.toString()));
        assertTrue(ex.getMessage().contains("outside asset directory"));
    }

}
