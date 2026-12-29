package io.github.feignpilot;

import com.intellij.openapi.progress.ProgressManager;
import com.intellij.psi.*;
import java.util.*;
import java.util.function.Function;

/** Compare Feign → MVC regardless of the side from which the check was requested. */
final class ContractCheck {
    record Comparison(Route source, Route target, PsiMethod method, List<String> differences) {}

    private static final Map<String,String> SCALARS = Map.of(
            "Long", "long", "Integer", "int", "Short", "short", "Byte", "byte",
            "Boolean", "boolean", "Character", "char", "Float", "float", "Double", "double",
            "String", "java.lang.String");

    private static String scalar(String type) {
        String name = type.startsWith("java.lang.") ? type.substring(10) : type;
        return SCALARS.getOrDefault(name, type);
    }

    static Map<String,String> parameters(PsiMethod method) {
        Map<String,String> values = new LinkedHashMap<>();
        var reader = new Mappings();
        var owner = method.getContainingClass();
        boolean mvc = owner != null && Mappings.find(owner, "Controller", "RestController") != null;
        for (var parameter : method.getParameterList().getParameters()) {
            if (mvc && parameter.getAnnotations().length == 0) {
                String type = parameter.getType().getCanonicalText();
                if (SCALARS.containsValue(scalar(type))) values.put("RequestParam " + parameter.getName(), type);
                continue;
            }
            for (String kind : List.of("RequestParam", "PathVariable", "RequestBody")) {
                var annotation = Mappings.find(parameter, kind);
                if (annotation == null) continue;
                String name = reader.text(annotation, "name", "value");
                if (name.isBlank()) name = parameter.getName();
                String key = kind.equals("RequestBody") ? kind : kind + " " + name;
                values.put(key, parameter.getType().getCanonicalText());
                break;
            }
        }
        return values;
    }

    static List<String> compare(Route client, PsiMethod from, Route server, PsiMethod to) {
        List<String> issues = new ArrayList<>();
        if (!client.accepts(server)) issues.add("HTTP 方法　" + client.verb() + " → " + server.verb());
        if (!client.path().equals(server.path()))
            issues.add("路径变量　" + client.path() + " → " + server.path());
        var left = parameters(from);
        var right = parameters(to);
        var keys = new LinkedHashSet<>(left.keySet());
        keys.addAll(right.keySet());
        for (var key : keys) {
            var a = left.getOrDefault(key, "缺失");
            var b = right.getOrDefault(key, "缺失");
            if (key.startsWith("RequestParam ") && !right.containsKey(key)) {
                String name = key.substring("RequestParam ".length());
                var parameter = Arrays.stream(to.getParameterList().getParameters())
                        .filter(p -> name.equals(p.getName()) && p.getAnnotations().length == 0)
                        .findFirst().orElse(null);
                if (parameter != null) {
                    String actual = parameter.getType().getCanonicalText();
                    String types = a.equals(actual) ? actual : a + " → " + actual;
                    issues.add(key + "　" + types + " · Controller 已声明参数，未显式绑定，请核对 @RequestParam(\"" + name + "\")");
                    continue;
                }
            }
            if (key.startsWith("RequestParam ") && scalar(a).equals(scalar(b))) continue;
            if (!a.equals(b)) issues.add(key + "　" + a + " → " + b);
        }
        if (from.getReturnType() != null && to.getReturnType() != null) {
            String a = from.getReturnType().getCanonicalText(), b = to.getReturnType().getCanonicalText();
            if (!a.equals(b)) issues.add("返回类型　" + a + " → " + b);
        }
        return List.copyOf(issues);
    }

    static List<Comparison> inspect(PsiMethod method, Route.Catalog catalog, Function<Route,PsiMethod> resolve) {
        var result = new ArrayList<Comparison>();
        for (var source : Mappings.read(method)) {
            var candidates = catalog.counterparts(source);
            boolean compatible = candidates.stream().anyMatch(source::accepts);
            for (var target : candidates) {
                ProgressManager.checkCanceled();
                if (compatible && !source.accepts(target)) continue;
                var other = resolve.apply(target);
                if (other == null) continue;
                var issues = source.client() ? compare(source, method, target, other)
                        : compare(target, other, source, method);
                result.add(new Comparison(source, target, other, issues));
            }
        }
        return result;
    }

    static List<String> warnings(List<Comparison> comparisons) {
        Set<Route> matched = new HashSet<>();
        for (var c : comparisons) if (c.differences.isEmpty()) matched.add(c.source);
        var warnings = new LinkedHashSet<String>();
        for (var c : comparisons) {
            if (matched.contains(c.source)) continue;
            for (var issue : c.differences) warnings.add(c.target.display() + " · " + issue);
        }
        return List.copyOf(warnings);
    }

    static CallTree.Node report(PsiMethod method) {
        var project = method.getProject();
        var results = inspect(method, RouteIndex.get(project), new ServiceNavigator(project)::methodAt);
        var children = new ArrayList<CallTree.Node>();
        for (var c : results) {
            var details = c.differences.stream().map(text -> CallTree.Node.of(c.method, text, List.of())).toList();
            var r = c.target;
            var title = (details.isEmpty() ? "✓ 已检查项一致" : "⚠ " + details.size() + " 项差异")
                    + "    " + r.verb() + " " + r.path() + "    " + r.display();
            children.add(CallTree.Node.of(c.method, title, details));
        }
        String label = ServiceNavigator.display(method, true) + (results.isEmpty()
                ? "    未找到同路径的另一端，无法比对" : "    差异方向为 Feign → Controller");
        return CallTree.Node.of(method, label, children);
    }
}
