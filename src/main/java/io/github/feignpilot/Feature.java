package io.github.feignpilot;

import com.intellij.ide.util.PropertiesComponent;

enum Feature {
    REVERSE("reverse", "Service 反查 Controller", "Find controllers from service methods"),
    PREVIEW("preview", "悬浮预览接口详情", "Show endpoint details on hover"),
    CALLERS("callers", "查看 Feign 调用方", "Find Feign callers"),
    SEARCH("search", "搜索接口描述（含中文注释）", "Search endpoint descriptions"),
    RANK("rank", "同路径优先匹配服务名", "Prefer matching service names"),
    TREE("tree", "完整调用链与 Mermaid 导出", "Full call tree and Mermaid export"),
    CHECK("check", "手动检查接口一致性", "Compare endpoint contracts"),
    STRICT("strict", "自动检查并显示黄色警告", "Show automatic contract warnings"),
    GENERATE("generate", "从 Controller 生成 Feign 接口", "Generate Feign clients"),
    ENV("env", "多环境管理与完整 URL 模板", "Request environments and URL templates"),
    IMPACT("impact", "变更快照与影响分析", "Change snapshots and impact analysis");

    final String key, zh, en;
    Feature(String key, String zh, String en) {
        this.key = "FeignPilot." + key;
        this.zh = zh;
        this.en = en;
    }

    boolean enabled() {
        return PropertiesComponent.getInstance().getBoolean(key, false);
    }

    static boolean trace() {
        return trace(Feature::enabled);
    }

    static boolean trace(java.util.function.Predicate<Feature> enabled) {
        return enabled.test(TREE) || enabled.test(CHECK) || enabled.test(STRICT) || enabled.test(IMPACT);
    }
}
