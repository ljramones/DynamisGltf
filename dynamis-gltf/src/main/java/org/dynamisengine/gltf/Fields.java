package org.dynamisengine.gltf;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

final class Fields {
    private Fields() {}

    @SuppressWarnings("unchecked")
    static List<Map<String, Object>> listOfObjects(Object value, String label) throws IOException {
        if (!(value instanceof List<?> list)) {
            throw new IOException("Expected JSON array for " + label);
        }
        List<Map<String, Object>> out = new ArrayList<>(list.size());
        for (Object item : list) {
            out.add(asObject(item, label + " item"));
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> asObject(Object value, String label) throws IOException {
        if (!(value instanceof Map<?, ?> map)) {
            throw new IOException("Expected JSON object for " + label);
        }
        return (Map<String, Object>) map;
    }

    static String asString(Object value, String label) throws IOException {
        if (!(value instanceof String s)) {
            throw new IOException("Expected string for " + label);
        }
        return s;
    }

    static int requiredInt(Map<String, Object> object, String key) throws IOException {
        Integer value = numberAsInt(object.get(key), key);
        if (value == null) throw new IOException("Missing required field " + key);
        return value;
    }

    static Integer numberAsInt(Object value, String label) throws IOException {
        if (value == null) {
            return null;
        }
        if (!(value instanceof Number n)) {
            throw new IOException("Expected number for " + label);
        }
        if (n.doubleValue() != n.intValue()) throw new IOException("Expected 32-bit integer for " + label);
        return n.intValue();
    }

    static int numberAsInt(Object value, String label, int defaultValue) throws IOException {
        Integer v = numberAsInt(value, label);
        return v == null ? defaultValue : v;
    }

}
