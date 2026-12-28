package io.github.feignpilot;

import com.intellij.openapi.progress.ProgressManager;
import com.intellij.psi.*;
import com.intellij.openapi.util.text.StringUtil;
import java.util.*;

record ClientSource(String name, String service, List<Entry> entries) {
    record Entry(boolean selected, String code, String note) {}

    static ClientSource read(PsiMethod current, String service) {
        var owner = Objects.requireNonNull(current.getContainingClass());
        var entries = new ArrayList<Entry>();
        Set<String> names = new HashSet<>();
        for (var method : owner.getMethods()) names.add(method.getName());
        for (var method : owner.getMethods()) {
            ProgressManager.checkCanceled();
            if (Mappings.mapping(method) == null) continue;
            boolean selected = current.isEquivalentTo(method);
            var routes = Mappings.read(method);
            try {
                if (routes.isEmpty()) throw new IllegalArgumentException("无法解析路径");
                if (method.hasTypeParameters() || owner.hasTypeParameters())
                    throw new IllegalArgumentException("泛型声明需手工处理");
                if (method.getReturnType() == null) throw new IllegalArgumentException("缺少返回类型");
                var args = new StringJoiner(", ");
                for (var parameter : method.getParameterList().getParameters()) {
                    String text = argument(parameter);
                    if (!text.isEmpty()) args.add(text);
                }
                int number = 0;
                for (var route : routes.stream().distinct().toList()) {
                    if (!Set.of("GET","POST","PUT","PATCH","DELETE","HEAD","OPTIONS","TRACE").contains(route.verb())) {
                        entries.add(new Entry(selected, "", method.getName() + " 未指定唯一 HTTP 方法，已跳过"));
                        continue;
                    }
                    String name = method.getName();
                    if (++number > 1) {
                        name = method.getName() + "Route" + number;
                        while (!names.add(name)) name = method.getName() + "Route" + (++number);
                    }
                    String code = "    @RequestMapping(path = " + quote(route.path()) + ", method = RequestMethod."
                            + route.verb() + ")\n    " + method.getReturnType().getCanonicalText() + " " + name
                            + "(" + args + ");";
                    entries.add(new Entry(selected, code, ""));
                }
            } catch (IllegalArgumentException unsupported) {
                entries.add(new Entry(selected, "", method.getName() + " 已跳过 · " + unsupported.getMessage()));
            }
        }
        String name = owner.getName().replaceFirst("Controller$", "") + "Client";
        return new ClientSource(name, service, List.copyOf(entries));
    }

    private static String quote(String value) { return "\"" + StringUtil.escapeStringCharacters(value) + "\""; }

    private static String argument(PsiParameter parameter) {
        String type = parameter.getType().getCanonicalText();
        if (type.matches("(javax|jakarta)\\.servlet\\.(http\\.)?(HttpServletRequest|HttpServletResponse|ServletRequest|ServletResponse)"))
            return "";
        var reader = new Mappings();
        for (var kind : List.of("RequestBody", "RequestParam", "RequestHeader", "PathVariable", "RequestPart", "CookieValue")) {
            var a = Mappings.find(parameter, kind);
            if (a == null) continue;
            List<String> options = new ArrayList<>();
            if (!kind.equals("RequestBody")) {
                String name = reader.text(a, "name", "value");
                if (name.isBlank() && (a.findDeclaredAttributeValue("name") != null || a.findDeclaredAttributeValue("value") != null))
                    throw new IllegalArgumentException("无法解析参数名 " + parameter.getName());
                options.add("value = " + quote(name.isBlank() ? parameter.getName() : name));
            }
            var required = a.findDeclaredAttributeValue("required");
            if (required != null) {
                if (!Set.of("true","false").contains(required.getText()))
                    throw new IllegalArgumentException("无法解析 required");
                options.add("required = " + required.getText());
            }
            if (a.findDeclaredAttributeValue("defaultValue") != null) {
                String fallback = reader.text(a, "defaultValue");
                if (fallback.isEmpty()) throw new IllegalArgumentException("无法解析 defaultValue");
                options.add("defaultValue = " + quote(fallback));
            }
            return "@" + kind + (options.isEmpty() ? "" : "(" + String.join(", ", options) + ")")
                    + " " + type + " " + parameter.getName();
        }
        throw new IllegalArgumentException("请确认参数 " + parameter.getName() + " 的绑定方式");
    }

    String render(String packageName, String clientName, String serviceName, boolean all) {
        if (!javax.lang.model.SourceVersion.isIdentifier(clientName) || javax.lang.model.SourceVersion.isKeyword(clientName)
                || Set.of("var", "record", "yield", "sealed", "permits").contains(clientName))
            throw new IllegalArgumentException("请填写有效的 Java 接口名");
        if (!serviceName.matches("[A-Za-z0-9_.-]+")) throw new IllegalArgumentException("请填写服务名称");
        var methods = entries.stream().filter(e -> all || e.selected()).map(Entry::code).filter(s -> !s.isBlank()).toList();
        if (methods.isEmpty()) throw new IllegalArgumentException("没有可生成的方法");
        return (packageName.isBlank() ? "" : "package " + packageName + ";\n\n")
                + "import org.springframework.cloud.openfeign.FeignClient;\n"
                + "import org.springframework.web.bind.annotation.*;\n\n"
                + "@FeignClient(name = " + quote(serviceName) + ", contextId = " + quote(clientName) + ")\n"
                + "public interface " + clientName + " {\n\n" + String.join("\n\n", methods) + "\n}\n";
    }
}
