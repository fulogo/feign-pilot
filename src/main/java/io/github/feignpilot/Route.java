package io.github.feignpilot;

import java.util.*;
import java.util.regex.Pattern;

record Route(boolean client, String verb, String path, String owner, String method,
             String file, int offset, String query, boolean body) {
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

    String request() {
        String url = VARIABLE.matcher(path).replaceAll(m -> "{{" + m.group().substring(1, m.group().length()-1)
                .split(":", 2)[0] + "}}");
        return (verb.equals("*") ? "GET" : verb) + " {{baseUrl}}" + url + query
                + (body ? "\nContent-Type: application/json\n\n{}" : "") + "\n";
    }

    @Override public String toString() {
        return (client ? "Feign" : "MVC") + "   " + verb + "   " + path + "    ·    " + owner + "#" + method;
    }

    static final class Catalog {
        final List<Route> all;
        private final Map<String,List<Route>> byPath = new HashMap<>();

        final int skipped;

        Catalog(Collection<Route> routes) {
            this(routes, 0);
        }

        Catalog(Collection<Route> routes, int skipped) {
            this.skipped = skipped;
            all = routes.stream().distinct().sorted(Comparator.comparing(Route::path)
                    .thenComparing(Route::verb).thenComparing(Route::owner)).toList();
            for (Route r : all) byPath.computeIfAbsent(r.key(), k -> new ArrayList<>()).add(r);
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
            for (Route source : sources) {
                for (Route r : byPath.getOrDefault(source.key(), List.of())) {
                    if (source.accepts(r)) result.putIfAbsent(r.file + "#" + r.offset, r);
                }
            }
            return List.copyOf(result.values());
        }
    }
}
