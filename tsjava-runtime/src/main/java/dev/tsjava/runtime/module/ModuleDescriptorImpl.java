package dev.tsjava.runtime.module;

import dev.tsjava.api.module.ModuleDescriptor;
import dev.tsjava.runtime.util.MiniJson;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

record ModuleDescriptorImpl(String id, String name, String version, String description, List<String> authors, String mainClass,
                            List<String> depends, List<String> softDepends) implements ModuleDescriptor {

    static final String FILE_NAME = "module.json";
    private static final Pattern ID = Pattern.compile("[a-z0-9][a-z0-9._-]{0,63}");

    /** Parses and validates module.json. */
    static ModuleDescriptorImpl parse(String json) {
        if (!(MiniJson.parse(json) instanceof Map<?, ?> root)) {
            throw new IllegalArgumentException(FILE_NAME + " must contain a JSON object");
        }
        String id = requiredString(root, "id");
        if (!ID.matcher(id).matches()) {
            throw new IllegalArgumentException("Invalid module id '" + id + "' (allowed: a-z 0-9 . - _, starting with a letter or digit)");
        }
        String main = requiredString(root, "main");
        String name = optionalString(root, "name", id);
        String version = optionalString(root, "version", "0.0.0");
        String description = optionalString(root, "description", "");
        List<String> authors = stringList(root, "authors");
        if (authors.isEmpty() && root.get("author") instanceof String author) {
            authors = List.of(author);
        }
        List<String> depends = stringList(root, "depends");
        List<String> softDepends = stringList(root, "softDepends");
        if (depends.contains(id) || softDepends.contains(id)) {
            throw new IllegalArgumentException("Module '" + id + "' depends on itself");
        }
        return new ModuleDescriptorImpl(id, name, version, description, authors, main, depends, softDepends);
    }

    /** Placeholder for jars whose descriptor could not be read. */
    static ModuleDescriptorImpl broken(String fileName) {
        String id = fileName.endsWith(".jar") ? fileName.substring(0, fileName.length() - 4) : fileName;
        return new ModuleDescriptorImpl(id, id, "?", "", List.of(), "", List.of(), List.of());
    }

    private static String requiredString(Map<?, ?> root, String key) {
        if (root.get(key) instanceof String s && !s.isBlank()) {
            return s.trim();
        }
        throw new IllegalArgumentException(FILE_NAME + ": missing or empty \"" + key + "\"");
    }

    private static String optionalString(Map<?, ?> root, String key, String fallback) {
        Object v = root.get(key);
        if (v == null) {
            return fallback;
        }
        if (v instanceof String s) {
            return s;
        }
        throw new IllegalArgumentException(FILE_NAME + ": \"" + key + "\" must be a string");
    }

    private static List<String> stringList(Map<?, ?> root, String key) {
        Object v = root.get(key);
        if (v == null) {
            return List.of();
        }
        if (!(v instanceof List<?> list)) {
            throw new IllegalArgumentException(FILE_NAME + ": \"" + key + "\" must be an array of strings");
        }
        List<String> out = new ArrayList<>();
        for (Object o : list) {
            if (!(o instanceof String s)) {
                throw new IllegalArgumentException(FILE_NAME + ": \"" + key + "\" must be an array of strings");
            }
            out.add(s);
        }
        return List.copyOf(out);
    }
}
