package org.dynamisengine.gltf;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.*;

class GltfReaderTest {
    @ParameterizedTest
    @ValueSource(strings = {"Box.gltf", "SimpleSkin.gltf", "SimpleSparseAccessor.gltf",
        "TriangleWithoutIndices.gltf", "AnimatedMorphCube.glb", "MeshPrimitiveModes.gltf",
        "NegativeScaleTest.glb", "NormalTangentMirrorTest.glb", "VertexColorTest.glb"})
    void readsEveryKhronosAccessorFromAllSources(String name) throws IOException {
        Path path = Path.of("fixtures", name.split("\\.")[0], name);
        var resolver = ResourceResolver.forAsset(path);
        var fromPath = GltfReader.read(path);
        byte[] bytes = Files.readAllBytes(path);
        var window = ByteBuffer.allocateDirect(bytes.length + 4);
        window.position(2).put(bytes).flip().position(2);
        var input = window.asReadOnlyBuffer();
        var fromBuffer = GltfReader.read(input, resolver);
        var fromStream = GltfReader.read(new ByteArrayInputStream(bytes), resolver);
        assertEquals(2, input.position());
        assertFalse(fromPath.meshes().isEmpty());
        assertFalse(fromPath.accessors().isEmpty());
        for (var doc : List.of(fromBuffer, fromStream)) {
            assertEquals(fromPath.meshes(), doc.meshes());
            assertEquals(fromPath.nodes(), doc.nodes());
            assertEquals(fromPath.animations(), doc.animations());
            assertEquals(fromPath.scenes(), doc.scenes());
            assertEquals(fromPath.skins(), doc.skins());
            assertEquals(fromPath.materials(), doc.materials());
            assertEquals(fromPath.accessors().size(), doc.accessors().size());
            for (int i = 0; i < doc.accessors().size(); i++) {
                var a = fromPath.accessors().get(i);
                var b = doc.accessors().get(i);
                assertEquals(a.type(), b.type());
                assertEquals(a.componentType(), b.componentType());
                assertEquals(a.count(), b.count());
                for (int v = 0; v < a.count(); v++)
                    for (int c = 0; c < a.components(); c++)
                        assertEquals(a.getFloat(v, c), b.getFloat(v, c));
            }
        }
    }

    @Test void sparseAndNormalizedValuesAreReadOnly() throws IOException {
        var doc = GltfReader.read(Path.of("fixtures/SimpleSparseAccessor/SimpleSparseAccessor.gltf"));
        var positions = doc.accessors().get(doc.meshes().getFirst().primitives().getFirst().attributes().get("POSITION"));
        assertEquals(4f, positions.getFloat(12, 1));
        assertThrows(UnsupportedOperationException.class, () -> doc.meshes().clear());
        assertThrows(UnsupportedOperationException.class, () -> doc.meshes().getFirst().primitives().getFirst().attributes().clear());
        var json = """
            {"buffers":[{"uri":"data:application/octet-stream;base64,gH8=","byteLength":2}],
             "bufferViews":[{"buffer":0,"byteLength":2}],
             "accessors":[{"bufferView":0,"componentType":5120,"count":1,"type":"VEC2","normalized":true}]}
            """;
        var a = GltfReader.read(ByteBuffer.wrap(json.getBytes(java.nio.charset.StandardCharsets.UTF_8))).accessors().getFirst();
        assertEquals(-1f, a.getFloat(0, 0));
        assertEquals(1f, a.getFloat(0, 1));
        assertThrows(IndexOutOfBoundsException.class, () -> a.getFloat(1, 0));
    }
}
