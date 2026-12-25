package com.github.ozanaaslan.ts3jbridge.runtime.module;

import com.github.ozanaaslan.ts3jbridge.api.module.ModuleDescriptor;
import com.github.ozanaaslan.ts3jbridge.runtime.util.MiniJson;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/** @param autostart false: a file found in the modules folder stays off until the user enables it once
 *  @param updates the repository with the releases, or the address of the description of the newest version; empty if nowhere */
record ModuleDescriptorImpl(String id, String name, String version, String description, List<String> authors, String mainClass,
                            List<String> depends, List<String> softDepends, boolean autostart, String updates) implements ModuleDescriptor {

    ModuleDescriptorImpl(String id, String name, String version, String description, List<String> authors, String mainClass,
                         List<String> depends, List<String> softDepends) {
        this(id, name, version, description, authors, mainClass, depends, softDepends, true, "");
    }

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
        Object autostart = root.get("autostart");
        if (autostart != null && !(autostart instanceof Boolean)) {
            throw new IllegalArgumentException(FILE_NAME + ": \"autostart\" must be true or false");
        }
        return new ModuleDescriptorImpl(id, name, version, description, authors, main, depends, softDepends, !Boolean.FALSE.equals(autostart), optionalString(root, "updates", "").strip());
    }

    /** Main class behind every script, in lib/js/ts3jbridge-js.jar. */
    static final String SCRIPT_MAIN = "com.github.ozanaaslan.ts3jbridge.js.JsModule";

    private static final Pattern SCRIPT_TAG = Pattern.compile("//\\s*@(\\w+)\\s+(.*)");

    static boolean isScript(java.nio.file.Path file) {
        return file.getFileName().toString().toLowerCase(java.util.Locale.ROOT).endsWith(".js");
    }

    /**
     * Describes a .js module from the comment at its top ({@code // @name Dice}: id, name, version,
     * description, author, depends, softDepends, autostart). Everything is optional; the id defaults to the file name.
     */
    static ModuleDescriptorImpl parseScript(String fileName, String source) {
        Map<String, String> tags = new java.util.HashMap<>();
        for (String line : source.replace("\uFEFF", "").lines().map(String::strip).toList()) {
            if (!line.isEmpty() && !line.startsWith("//")) {
                break;
            }
            java.util.regex.Matcher m = SCRIPT_TAG.matcher(line);
            if (m.matches()) {
                tags.putIfAbsent(m.group(1), m.group(2).strip());
            }
        }
        String base = fileName.substring(0, fileName.length() - ".js".length());
        String id = tags.getOrDefault("id", base.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9._-]+", "-").replaceAll("^[._-]+", ""));
        if (!ID.matcher(id).matches()) {
            throw new IllegalArgumentException("Invalid module id '" + id + "' (add a line like // @id my-module)");
        }
        List<String> depends = words(tags.get("depends"));
        List<String> softDepends = words(tags.get("softDepends"));
        if (depends.contains(id) || softDepends.contains(id)) {
            throw new IllegalArgumentException("Module '" + id + "' depends on itself");
        }
        String author = tags.get("author");
        return new ModuleDescriptorImpl(id, tags.getOrDefault("name", base), tags.getOrDefault("version", "0.0.0"), tags.getOrDefault("description", ""),
                author == null ? List.of() : List.of(author), SCRIPT_MAIN, depends, softDepends, !"false".equalsIgnoreCase(tags.get("autostart")), "");
    }

    private static List<String> words(String list) {
        return list == null || list.isBlank() ? List.of() : List.of(list.strip().split("[\\s,]+"));
    }

    /** Placeholder for modules whose descriptor could not be read. */
    static ModuleDescriptorImpl broken(String fileName) {
        String id = fileName.replaceFirst("(?i)\\.(jar|js)$", "");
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
