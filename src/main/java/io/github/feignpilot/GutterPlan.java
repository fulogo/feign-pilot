package io.github.feignpilot;

import java.util.List;

/** Everything needed by a marker without keeping a PSI method in the renderer. */
record GutterPlan(List<Route> routes, String target, String icon, boolean business, boolean pending,
                  String service, List<Route> related, List<String> warnings) {
    GutterPlan(List<Route> routes, String target, String icon, boolean business, boolean pending) {
        this(routes, target, icon, business, pending, routes.getFirst().service(), List.of(), List.of());
    }

    GutterPlan preview(Route.Catalog catalog) {
        var matches = catalog.targets(routes);
        return new GutterPlan(routes, target, icon, business, pending, catalog.service(routes.getFirst()),
                matches.stream().limit(4).toList(), warnings);
    }

    GutterPlan warn(List<String> issues) {
        return issues.isEmpty() ? this : new GutterPlan(routes, target, "warning", business, pending,
                service, related, issues);
    }

    enum Style { COPY, ARROW, HIDDEN }
    enum Click { COPY, ENDPOINT, IMPLEMENTATION, NONE }

    static GutterPlan loading(List<Route> routes, Style style) {
        return style == Style.HIDDEN || routes.isEmpty() ? null
                : new GutterPlan(List.copyOf(routes), null, "copy", false, true);
    }

    static GutterPlan create(List<Route> routes, boolean mapped, boolean direct,
                             Style style, boolean businessEnabled) {
        if (routes.isEmpty()) return null;
        boolean client = routes.getFirst().client();
        String target = mapped ? (client ? "Controller" : "Feign") : null;
        if (!mapped && client && direct && businessEnabled) target = "ServerImpl";
        String icon = "pilot";
        if (target == null) {
            if (style == Style.HIDDEN) return null;
            icon = style == Style.COPY ? "copy" : (client ? "outgoing" : "incoming");
        }
        return new GutterPlan(List.copyOf(routes), target, icon, businessEnabled && (!client || target != null), false);
    }

    Click click(boolean shift, boolean control) {
        if (shift) return Click.COPY;
        if (control) return business ? Click.IMPLEMENTATION : Click.NONE;
        return target == null ? Click.COPY : Click.ENDPOINT;
    }

    private static String escape(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    String tooltip() {
        var first = routes.getFirst();
        String description = first.summary();
        if (description.isBlank()) {
            description = related.stream().map(Route::summary).filter(s -> !s.isBlank()).findFirst().orElse("");
        }
        var html = new StringBuilder("<html>");
        for (var route : routes.stream().limit(3).toList())
            html.append("<b>").append(escape(route.verb() + " " + route.path())).append("</b><br>");
        if (routes.size() > 3) html.append("…<br>");
        if (!description.isBlank()) html.append(escape(description.length() > 140
                ? description.substring(0, 140) + "…" : description)).append("<br>");
        if (!service.isBlank()) html.append("服务　").append(escape(service)).append("<br>");
        html.append(first.client() ? "Feign　" : "Controller　")
                .append(escape(first.owner() + "." + first.method())).append("<br>");
        for (var route : related.stream().limit(3).toList())
            html.append(route.client() ? "Feign　" : "Controller　").append(escape(route.display())).append("<br>");
        if (related.size() > 3) html.append("更多目标请点击查看<br>");
        if (!warnings.isEmpty()) {
            html.append("<br><b>⚠ 声明差异（Feign → Controller）</b><br>");
            for (var issue : warnings.stream().limit(4).toList()) html.append(escape(issue)).append("<br>");
            html.append("右键检查接口一致性，查看全部候选<br>");
        }
        return html.append("<br>").append(hint()).append("</html>").toString();
    }

    String hint() {
        if (pending) return "FeignPilot · 正在匹配接口，左键复制路径，右键选择复制格式";
        String primary = target == null ? "左键复制路径" : "左键跳转到 " + target + "，Shift + 左键复制路径";
        return "FeignPilot · " + primary + (business ? "，Ctrl + 左键查找业务实现" : "") + "，右键打开菜单";
    }

    enum Format {
        PATH("复制路径"), METHOD("复制请求方法及路径"), URL("复制完整 URL 模板"), HTTP("复制 HTTP 请求");
        final String title;
        Format(String title) { this.title = title; }
    }

    record Option(String label, String text) {
        @Override public String toString() { return label; }
    }

    List<Option> options(Format format) { return options(format, "{{baseUrl}}"); }

    List<Option> options(Format format, String base) {
        if (format == Format.PATH) {
            return Route.copyPaths(routes).stream().map(p -> new Option(p, p)).toList();
        }
        return routes.stream().map(r -> {
            String label = r.verb() + " " + r.path();
            if (format == Format.METHOD) return new Option(label, label);
            if (format == Format.URL) return new Option(label, r.url(base));
            return new Option(r.verb().equals("*") ? "GET " + r.path() : label, r.request(base));
        }).distinct().toList();
    }
}
