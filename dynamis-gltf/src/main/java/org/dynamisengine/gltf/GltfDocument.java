package org.dynamisengine.gltf;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.dynamisengine.gltf.Fields.*;

/** Immutable views in glTF array order. Optional references are null. The source tree
 * also preserves unknown properties, extras, extensions and asset metadata. */
public final class GltfDocument {
    public record Primitive(Map<String, Integer> attributes, Integer indices, Integer material,
                            int mode, List<Map<String, Integer>> targets, Integer skin) {}
    public record Mesh(String name, List<Primitive> primitives, List<String> targetNames, List<Float> weights) {}
    public record Node(String name, Integer mesh, Integer skin, List<Integer> children, List<Float> matrix,
                       List<Float> translation, List<Float> rotation, List<Float> scale, List<Float> weights) {}
    public record Scene(String name, List<Integer> nodes) {}
    public record Skin(String name, List<Integer> joints, Integer inverseBindMatrices, Integer skeleton) {}
    public record Sampler(int input, int output, String interpolation) {}
    public record Channel(int sampler, Integer node, String path) {}
    public record Animation(String name, List<Channel> channels, List<Sampler> samplers) {}
    public record TextureInfo(int index, int texCoord) {}
    public record Material(String name, List<Float> baseColorFactor, float metallicFactor, float roughnessFactor,
                           TextureInfo baseColorTexture, TextureInfo metallicRoughnessTexture,
                           TextureInfo normalTexture, TextureInfo occlusionTexture, TextureInfo emissiveTexture,
                           List<Float> emissiveFactor, String alphaMode, float alphaCutoff, boolean doubleSided) {}

    private final Map<String, Object> source;
    private final List<GltfAccessor> accessors;
    private final List<Mesh> meshes;
    private final List<Node> nodes;
    private final List<Scene> scenes;
    private final List<Skin> skins;
    private final List<Animation> animations;
    private final List<Material> materials;
    private final List<byte[]> buffers;
    private final List<GltfAccessorOps.ViewData> views;
    private final int scene;

    GltfDocument(Map<String, Object> root, List<GltfAccessor> accessors,
                 List<byte[]> buffers, List<GltfAccessorOps.ViewData> views) throws IOException {
        this.source = root;
        this.buffers = List.copyOf(buffers);
        this.views = List.copyOf(views);
        this.accessors = List.copyOf(accessors);
        meshes = objects(root, "meshes", GltfDocument::mesh);
        nodes = objects(root, "nodes", n -> new Node(name(n), reference(n, "mesh"), reference(n, "skin"),
            integers(n, "children"), floats(n, "matrix", 16), floats(n, "translation", 3),
            floats(n, "rotation", 4), floats(n, "scale", 3), floats(n, "weights", -1)));
        scenes = objects(root, "scenes", s -> new Scene(name(s), integers(s, "nodes")));
        skins = objects(root, "skins", s -> new Skin(name(s), integers(s, "joints"),
            reference(s, "inverseBindMatrices"), reference(s, "skeleton")));
        animations = objects(root, "animations", GltfDocument::animation);
        materials = objects(root, "materials", GltfDocument::material);
        scene = numberAsInt(root.get("scene"), "scene", 0);
    }

    public Map<String, Object> source() { return source; }
    public int bufferCount() { return buffers.size(); }
    public int bufferViewCount() { return views.size(); }

    /** Returns a new read-only window on the resolved buffer, including embedded image data. */
    public ByteBuffer buffer(int index) {
        return ByteBuffer.wrap(buffers.get(index)).asReadOnlyBuffer().order(ByteOrder.LITTLE_ENDIAN);
    }

    public ByteBuffer bufferView(int index) {
        return views.get(index).slice().asReadOnlyBuffer().order(ByteOrder.LITTLE_ENDIAN);
    }

    public List<GltfAccessor> accessors() { return accessors; }
    public List<Mesh> meshes() { return meshes; }
    public List<Node> nodes() { return nodes; }
    public List<Scene> scenes() { return scenes; }
    public List<Skin> skins() { return skins; }
    public List<Animation> animations() { return animations; }
    public List<Material> materials() { return materials; }
    /** Selected scene index, defaulting to zero when omitted. */
    public int defaultScene() { return scene; }

    private interface Decode<T> { T read(Map<String, Object> object) throws IOException; }

    private static <T> List<T> objects(Map<String, Object> object, String field, Decode<T> decode) throws IOException {
        var result = new ArrayList<T>();
        for (var entry : listOfObjects(object.getOrDefault(field, List.of()), field)) result.add(decode.read(entry));
        return List.copyOf(result);
    }

    private static Mesh mesh(Map<String, Object> m) throws IOException {
        var extras = m.get("extras");
        var names = new ArrayList<String>();
        if (extras instanceof Map<?, ?> metadata && metadata.containsKey("targetNames")) {
            for (var s : array(metadata.get("targetNames"), "targetNames")) names.add(asString(s, "targetNames"));
        }
        var primitives = objects(m, "primitives", p -> new Primitive(
            attributes(asObject(p.getOrDefault("attributes", Map.of()), "attributes")),
            reference(p, "indices"), reference(p, "material"), numberAsInt(p.get("mode"), "mode", 4),
            objects(p, "targets", GltfDocument::attributes), reference(p, "skin")));
        return new Mesh(name(m), primitives, List.copyOf(names), floats(m, "weights", -1));
    }

    private static Map<String, Integer> attributes(Map<String, Object> obj) throws IOException {
        var result = new LinkedHashMap<String, Integer>();
        for (String key : obj.keySet()) result.put(key, requiredInt(obj, key));
        return Collections.unmodifiableMap(result);
    }

    private static Animation animation(Map<String, Object> a) throws IOException {
        var samplers = objects(a, "samplers", s -> new Sampler(requiredInt(s, "input"), requiredInt(s, "output"),
            asString(s.getOrDefault("interpolation", "LINEAR"), "interpolation")));
        var channels = objects(a, "channels", c -> {
            var target = asObject(c.get("target"), "target");
            return new Channel(requiredInt(c, "sampler"), reference(target, "node"), asString(target.get("path"), "path"));
        });
        return new Animation(name(a), channels, samplers);
    }

    private static Material material(Map<String, Object> m) throws IOException {
        var pbr = asObject(m.getOrDefault("pbrMetallicRoughness", Map.of()), "pbrMetallicRoughness");
        return new Material(name(m), vectorOr(pbr, "baseColorFactor", List.of(1f, 1f, 1f, 1f)),
            scalar(pbr.getOrDefault("metallicFactor", 1), "metallicFactor"),
            scalar(pbr.getOrDefault("roughnessFactor", 1), "roughnessFactor"),
            texture(pbr, "baseColorTexture"), texture(pbr, "metallicRoughnessTexture"),
            texture(m, "normalTexture"), texture(m, "occlusionTexture"), texture(m, "emissiveTexture"),
            vectorOr(m, "emissiveFactor", List.of(0f, 0f, 0f)),
            asString(m.getOrDefault("alphaMode", "OPAQUE"), "alphaMode"),
            scalar(m.getOrDefault("alphaCutoff", 0.5), "alphaCutoff"), Boolean.TRUE.equals(m.get("doubleSided")));
    }

    private static TextureInfo texture(Map<String, Object> m, String key) throws IOException {
        if (!m.containsKey(key)) return null;
        var info = asObject(m.get(key), key);
        return new TextureInfo(requiredInt(info, "index"), numberAsInt(info.get("texCoord"), "texCoord", 0));
    }

    private static String name(Map<String, Object> o) throws IOException {
        return o.containsKey("name") ? asString(o.get("name"), "name") : null;
    }

    private static Integer reference(Map<String, Object> o, String key) throws IOException {
        return numberAsInt(o.get(key), key);
    }

    private static List<?> array(Object value, String key) throws IOException {
        if (!(value instanceof List<?> list)) throw new IOException("Expected array for " + key);
        return list;
    }

    private static List<Integer> integers(Map<String, Object> o, String key) throws IOException {
        var out = new ArrayList<Integer>();
        for (var value : array(o.getOrDefault(key, List.of()), key)) {
            Integer index = numberAsInt(value, key);
            if (index == null || index < 0) throw new IOException("Invalid reference in " + key);
            out.add(index);
        }
        return List.copyOf(out);
    }

    private static List<Float> vectorOr(Map<String, Object> o, String key, List<Float> fallback) throws IOException {
        return o.containsKey(key) ? floats(o, key, fallback.size()) : fallback;
    }

    private static List<Float> floats(Map<String, Object> o, String key, int size) throws IOException {
        if (!o.containsKey(key)) return List.of();
        var list = array(o.get(key), key);
        if (size >= 0 && size != list.size()) throw new IOException("Invalid " + key);
        var out = new ArrayList<Float>(list.size());
        for (var n : list) out.add(scalar(n, key));
        return List.copyOf(out);
    }

    private static float scalar(Object value, String key) throws IOException {
        if (!(value instanceof Number n) || !Float.isFinite(n.floatValue())) throw new IOException("Invalid " + key);
        return n.floatValue();
    }
}
