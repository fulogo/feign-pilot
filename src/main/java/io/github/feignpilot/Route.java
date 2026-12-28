package io.github.feignpilot;

import java.util.*;
import java.util.regex.Pattern;

record Route(boolean client, String verb, String path, String owner, String method,
             String file, int offset, String query, boolean body, String summary, String service) {
    Route(boolean client, String verb, String path, String owner, String method,
          String file, int offset, String query, boolean body) {
        this(client, verb, path, owner, method, file, offset, query, body, "", "");
    }

    Route withService(String name) {
        return new Route(client, verb, path, owner, method, file, offset, query, body, summary, name);
    }

    String display() {
        return (service.isBlank() ? "" : "[" + service + "] ") + owner + "." + method;
    }

    boolean matches(String[] words) { return matches(words, true); }

    boolean matches(String[] words, boolean descriptions) {
        String text = label(descriptions).toLowerCase(Locale.ROOT);
        for (String word : words) if (!text.contains(word)) return false;
        return true;
    }

    private static final Pattern VARIABLE = Pattern.compile("(?<!\\$)\\{[^{}]+}");
    private static final Pattern SLASHES = Pattern.compile("/{2,}");

    static String join(String... parts) {
        String path = SLASHES.matcher("/" + String.join("/", parts)).replaceAll("/");
        return path.length() > 1 && path.endsWith("/") ? path.substring(0, path.length()-1) : path;
    }

    static List<String> copyPaths(List<Route> sources) {
        return sources.stream().map(Route::path).distinct().toList();
    }

    String key() {
        return VARIABLE.matcher(path).replaceAll("{}");
    }

    boolean accepts(Route other) {
        return client != other.client && (verb.equals(other.verb) || verb.equals("*") || other.verb.equals("*"));
    }

    String request() { return request("{{baseUrl}}"); }

    String url(String base) {
        String url = VARIABLE.matcher(path).replaceAll(m -> "{{" + m.group().substring(1, m.group().length()-1)
                .split(":", 2)[0] + "}}");
        return base + url + query;
    }

    String request(String base) {
        return (verb.equals("*") ? "GET" : verb) + " " + url(base)
                + (body ? "\nContent-Type: application/json\n\n{}" : "") + "\n";
    }

    @Override public String toString() { return label(true); }

    String label(boolean descriptions) {
        return (client ? "Feign" : "MVC") + "   " + verb + "   " + path + (!descriptions || summary.isBlank() ? "" : "   " + summary)
                + "    ·    " + display();
    }

    static final class Catalog {
        final List<Route> all;
        private final Map<String,List<Route>> byPath = new HashMap<>();

        private final Map<String, String> services = new HashMap<>();
        final int skipped;

        Catalog(Collection<Route> routes) {
            this(routes, 0);
        }

        Catalog(Collection<Route> routes, int skipped) {
            this(routes, skipped, true);
        }

        private final boolean preferService;

        Catalog(Collection<Route> routes, int skipped, boolean preferService) {
            this.preferService = preferService;
            this.skipped = skipped;
            all = routes.stream().distinct().sorted(Comparator.comparing(Route::path)
                    .thenComparing(Route::verb).thenComparing(Route::owner)).toList();
            for (Route r : all) {
                byPath.computeIfAbsent(r.key(), k -> new ArrayList<>()).add(r);
                if (!r.client && !r.service.isEmpty()) services.put(r.file, r.service);
            }
        }

        String service(Route r) {
            return r.client ? r.service : services.getOrDefault(r.file, r.service);
        }

        private int rank(Route source, Route candidate) {
            if (!preferService) return 0;
            String a = service(source), b = service(candidate);
            if (a.isBlank() || b.isBlank() || a.contains("$") || b.contains("$")) return 1;
            return a.equalsIgnoreCase(b) ? 0 : 2;
        }

        List<Route> counterparts(Route source) {
            return byPath.getOrDefault(source.key(), List.of()).stream()
                    .filter(r -> source.client != r.client)
                    .sorted(Comparator.comparingInt(r -> rank(source, r))).toList();
        }

        boolean hasTarget(List<Route> sources) {
            for (Route source : sources) {
                for (Route candidate : byPath.getOrDefault(source.key(), List.of())) {
                    if (source.accepts(candidate)) return true;
                }
            }
            return false;
        }

        List<Route> targets(List<Route> sources) {
            Map<String,Route> result = new LinkedHashMap<>();
            Map<String,Integer> ranks = new HashMap<>();
            for (Route source : sources) {
                for (Route r : byPath.getOrDefault(source.key(), List.of())) {
                    if (!source.accepts(r)) continue;
                    String key = r.file + "#" + r.offset;
                    result.putIfAbsent(key, r);
                    ranks.merge(key, rank(source, r), Math::min);
                }
            }
            if (result.size() < 2) return List.copyOf(result.values());
            return result.entrySet().stream().sorted(Comparator.comparingInt(e -> ranks.get(e.getKey())))
                    .map(Map.Entry::getValue).toList();
        }
    }
}
