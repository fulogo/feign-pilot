package io.github.feignpilot;

import com.intellij.openapi.vfs.VirtualFile;
import java.io.IOException;
import java.util.*;
import java.util.regex.Pattern;

/** Read simple, unambiguous application names once per resources directory per catalog build. */
final class ServiceNames {
    private final Map<VirtualFile, String> names = new HashMap<>();
    private static final Pattern ENTRY = Pattern.compile("^(\\s*)([\\w.-]+)\\s*[:=]\\s*(.*?)\\s*$");
    private static final Pattern ID = Pattern.compile("[a-zA-Z0-9_.-]+");

    String forFile(VirtualFile file) {
        for (var dir = file.getParent(); dir != null; dir = dir.getParent()) {
            if (dir.getName().equals("main") && dir.getParent() != null && dir.getParent().getName().equals("src"))
                return names.computeIfAbsent(dir, ServiceNames::read);
        }
        return "";
    }

    private static String read(VirtualFile main) {
        var resources = main.findChild("resources");
        if (resources == null) return "";
        Set<String> values = new HashSet<>();
        for (String base : List.of("application", "bootstrap")) {
            for (String ext : List.of("properties", "yaml", "yml")) {
                var config = resources.findChild(base + "." + ext);
                if (config == null || config.isDirectory() || config.getLength() > 262144) continue;
                try {
                    String content = new String(config.contentsToByteArray(), config.getCharset());
                    String value = parse(content, !ext.equals("properties"));
                    if (!value.isEmpty()) values.add(value);
                } catch (IOException ignored) {
                    // Optional ranking hints must not remove a valid route.
                }
            }
        }
        return values.size() == 1 ? values.iterator().next() : "";
    }

    static String parse(String content, boolean yaml) {
        var parents = new TreeMap<Integer, String>();
        String name = "";
        for (String line : content.split("\\R")) {
            if (line.strip().equals("---")) parents.clear();
            var entry = ENTRY.matcher(line);
            if (!entry.matches()) continue;
            int indent = entry.group(1).length();
            String key = entry.group(2);
            String value = entry.group(3).replaceFirst("\\s+#.*$", "").strip();
            if (yaml) {
                parents.tailMap(indent).clear();
                if (value.isEmpty() || value.startsWith("#")) {
                    parents.put(indent, key);
                    continue;
                }
                if (!parents.isEmpty()) key = String.join(".", parents.values()) + "." + key;
            }
            if (!key.equals("spring.application.name")) continue;
            if (yaml && value.length() >= 2 && (value.startsWith("\"") || value.startsWith("'"))
                    && value.charAt(0) == value.charAt(value.length()-1)) value = value.substring(1, value.length()-1);
            if (!ID.matcher(value).matches() || (!name.isEmpty() && !name.equals(value))) return "";
            name = value;
        }
        return name;
    }
}
