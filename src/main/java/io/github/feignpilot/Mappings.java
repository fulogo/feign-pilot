package io.github.feignpilot;

import com.intellij.psi.*;
import java.util.*;

final class Mappings {
    private static final Map<String,String> VERBS = Map.of(
            "GetMapping", "GET", "PostMapping", "POST", "PutMapping", "PUT",
            "DeleteMapping", "DELETE", "PatchMapping", "PATCH", "RequestMapping", "*");

    static PsiAnnotation find(PsiModifierListOwner owner, String... names) {
        PsiModifierList list = owner.getModifierList();
        if (list != null) for (PsiAnnotation a : list.getAnnotations()) {
            var ref = a.getNameReferenceElement();
            if (ref == null) continue;
            for (String name : names) if (name.equals(ref.getReferenceName())) return a;
        }
        return null;
    }

    static PsiAnnotation mapping(PsiMethod m) {
        return find(m, "GetMapping", "PostMapping", "PutMapping", "DeleteMapping", "PatchMapping", "RequestMapping");
    }

    static PsiAnnotation role(PsiClass c) {
        return find(c, "FeignClient", "RestController", "Controller");
    }

    private static String name(PsiAnnotation a) {
        return Objects.requireNonNull(a.getNameReferenceElement()).getReferenceName();
    }

    private boolean dependsOnConstants;
    private final boolean literalsOnly;

    Mappings() { this(false); }

    private final boolean descriptions, services;
    private Mappings(boolean literalsOnly) { this(literalsOnly, true, true); }
    Mappings(boolean literalsOnly, boolean descriptions, boolean services) {
        this.literalsOnly = literalsOnly;
        this.descriptions = descriptions;
        this.services = services;
    }

    static List<Route> marker(PsiMethod method, boolean indexing) {
        boolean preview = Feature.PREVIEW.enabled();
        var parser = new Mappings(indexing, preview, preview || Feature.RANK.enabled());
        var routes = parser.parse(method);
        return indexing && parser.dependsOnConstants ? List.of() : routes;
    }

    static List<Route> readLiterals(PsiMethod method) {
        var parser = new Mappings(true);
        var routes = parser.parse(method);
        return parser.dependsOnConstants ? List.of() : routes;
    }

    private List<String> values(PsiAnnotation a, String... keys) {
        if (a == null) return List.of();
        for (String key : keys) {
            var value = a.findDeclaredAttributeValue(key);
            if (value == null) continue;
            var items = value instanceof PsiArrayInitializerMemberValue array
                    ? array.getInitializers() : new PsiAnnotationMemberValue[]{value};
            List<String> result = new ArrayList<>();
            for (var item : items) {
                if (key.equals("method")) {
                    String text = item.getText();
                    result.add(text.substring(text.lastIndexOf('.') + 1));
                } else if (item instanceof PsiExpression expression) {
                    Object constant;
                    if (expression instanceof PsiLiteralExpression literal) {
                        constant = literal.getValue();
                    } else {
                        dependsOnConstants = true;
                        if (literalsOnly) return null;
                        constant = JavaPsiFacade.getInstance(a.getProject()).getConstantEvaluationHelper()
                                .computeConstantExpression(expression);
                    }
                    if (constant instanceof String s) result.add(s);
                }
            }
            // An unresolved constant must never turn into a root endpoint.
            if (items.length > 0 && result.isEmpty()) return null;
            if (!result.isEmpty()) return result;
        }
        return List.of();
    }

    String text(PsiAnnotation annotation, String... keys) {
        for (var key : keys) {
            var values = values(annotation, key);
            if (values != null && !values.isEmpty() && !values.getFirst().isBlank()) return values.getFirst().strip();
        }
        return "";
    }

    private String summary(PsiMethod method) {
        String title = text(find(method, "Operation"), "summary", "description");
        if (title.isBlank()) title = text(find(method, "ApiOperation"), "value", "notes");
        if (title.isBlank() && method.getDocComment() != null) {
            var description = new StringBuilder();
            for (var part : method.getDocComment().getDescriptionElements()) description.append(part.getText());
            title = description.toString().replaceAll("<[^>]*>", " ");
        }
        return title.replaceAll("\\s+", " ").strip();
    }

    private List<String> paths(PsiAnnotation a, boolean client) {
        var paths = client ? values(a, "path") : values(a, "path", "value");
        if (paths == null) return List.of();
        return paths.isEmpty() ? List.of("") : paths;
    }

    static List<Route> read(PsiMethod m) {
        return new Mappings().parse(m);
    }

    boolean dependsOnConstants() { return dependsOnConstants; }

    List<Route> parse(PsiMethod m) {
        PsiClass c = m.getContainingClass();
        var map = mapping(m);
        if (c == null || map == null || m.getNameIdentifier() == null) return List.of();
        var type = role(c);
        if (type == null) return List.of();
        boolean client = name(type).equals("FeignClient");
        var base = find(c, "RequestMapping");
        var allowed = values(base, "method");
        String verb = VERBS.get(name(map));
        var verbs = verb.equals("*") ? values(map, "method") : List.of(verb);
        if (verbs == null || allowed == null) return List.of();
        if (verbs.isEmpty()) verbs = allowed.isEmpty() ? List.of("*") : allowed;

        StringJoiner query = new StringJoiner("&", "?", "").setEmptyValue("");
        boolean body = false;
        for (var p : m.getParameterList().getParameters()) {
            body |= find(p, "RequestBody") != null;
            var param = find(p, "RequestParam");
            if (param != null) {
                var names = values(param, "name", "value");
                String key = names == null || names.isEmpty() ? p.getName() : names.getFirst();
                query.add(key + "={{" + key + "}}");
            }
        }
        List<Route> routes = new ArrayList<>();
        var prefixes = client ? paths(type, true) : List.of("");
        var bases = paths(base, false);
        var suffixes = paths(map, false);
        if (prefixes.isEmpty() || bases.isEmpty() || suffixes.isEmpty()) return List.of();
        // A non-literal title or service name must not suppress a usable literal path during indexing.
        boolean pathDependsOnConstants = dependsOnConstants;
        String summary = descriptions ? summary(m) : "";
        String service = client && services ? text(type, "name", "value", "serviceId") : "";
        if (literalsOnly) dependsOnConstants = pathDependsOnConstants;
        for (String prefix : prefixes) for (String root : bases) for (String suffix : suffixes)
            for (String v : verbs) {
                if (!allowed.isEmpty() && !allowed.contains(v)) continue;
                routes.add(new Route(client, v, Route.join(prefix, root, suffix),
                        Objects.toString(c.getQualifiedName(), c.getName()), m.getName(),
                        m.getContainingFile().getVirtualFile().getUrl(), m.getTextOffset(), query.toString(), body, summary, service));
            }
        return routes;
    }
}
