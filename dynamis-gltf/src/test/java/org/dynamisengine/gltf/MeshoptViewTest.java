package org.dynamisengine.gltf;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

class MeshoptViewTest {
    private static final String POSITIONS =
            "oAAAATwAAAD//wE8AAAAfn0AAAEMAAAA/wEMAAAAfgAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA==";

    private static String document(String extension) {
        return """
        {"extensionsRequired":["%1$s"],"buffers":[
         {"byteLength":67,"uri":"data:application/octet-stream;base64,%2$s"},
         {"byteLength":40,"extensions":{"%1$s":{"fallback":true}}}],
         "bufferViews":[{"buffer":1,"byteOffset":4,"byteStride":12,"byteLength":36,
         "extensions":{"%1$s":{"buffer":0,"byteStride":12,"count":3,"byteLength":67,"mode":"ATTRIBUTES"}}}],
         "accessors":[{"bufferView":0,"componentType":5126,"count":3,"type":"VEC3"}]}
        """
                .formatted(extension, POSITIONS);
    }

    @Test
    void resolvesCompressedViewsAccessorsAndFallbackBuffer() throws Exception {
        for (String extension :
                new String[] {"EXT_meshopt_compression", "KHR_meshopt_compression"}) {
            var doc =
                    GltfReader.read(
                            ByteBuffer.wrap(document(extension).getBytes(StandardCharsets.UTF_8)));
            var view = doc.bufferView(0);
            var buffer = doc.buffer(1);
            assertTrue(view.isReadOnly());
            assertTrue(buffer.isReadOnly());
            assertEquals(0, buffer.getInt(0));
            assertEquals(view, buffer.slice(4, 36));
            assertEquals(1f, view.getFloat(12));
            assertEquals(1f, doc.accessors().getFirst().getFloat(2, 1));
        }
    }

    @Test
    void rejectsInconsistentLengthsAndInvalidModesBeforeDecoding() {
        String json = document("KHR_meshopt_compression");
        for (String malformed :
                new String[] {
                    json.replace("\"count\":3,\"byteLength\":67", "\"count\":4,\"byteLength\":67"),
                    json.replace("\"mode\":\"ATTRIBUTES\"", "\"mode\":\"INDICES\""),
                    json.replace("\"mode\":\"ATTRIBUTES\"", "\"mode\":\"UNKNOWN\""),
                    json.replace(
                            "\"mode\":\"ATTRIBUTES\"",
                            "\"mode\":\"ATTRIBUTES\",\"filter\":\"QUATERNION\"")
                }) {
            assertThrows(
                    IOException.class,
                    () ->
                            GltfReader.read(
                                    ByteBuffer.wrap(malformed.getBytes(StandardCharsets.UTF_8))));
        }
    }
}
