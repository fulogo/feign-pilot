package io.github.feignpilot;

import com.intellij.codeInsight.daemon.DaemonCodeAnalyzer;
import com.intellij.ide.util.PropertiesComponent;
import com.intellij.openapi.options.Configurable;
import com.intellij.openapi.project.ProjectManager;
import javax.swing.*;
import java.awt.*;
import io.github.feignpilot.GutterPlan.Style;

public final class PilotSettings implements Configurable {
    private static final String STYLE = "FeignPilot.unlinked";
    private static final String FEEDBACK = "FeignPilot.copyFeedback";
    private static final String BUSINESS = "FeignPilot.businessNavigation";

    static boolean strict() { return Feature.STRICT.enabled(); }
    static boolean reverse() { return Feature.REVERSE.enabled(); }

    static Style style() {
        String value = PropertiesComponent.getInstance().getValue(STYLE, Style.COPY.name());
        try {
            return Style.valueOf(value);
        } catch (IllegalArgumentException ignored) {
            return Style.COPY;
        }
    }

    static boolean feedback() { return PropertiesComponent.getInstance().getBoolean(FEEDBACK, true); }
    static boolean business() { return PropertiesComponent.getInstance().getBoolean(BUSINESS, true); }

    private JComboBox<String> styleBox;
    private JCheckBox feedbackBox;
    private JCheckBox businessBox;
    private final java.util.Map<Feature,JCheckBox> boxes = new java.util.EnumMap<>(Feature.class);
    private static String text(String zh, String en) {
        return java.util.Locale.getDefault().getLanguage().equals("zh") ? zh : en;
    }

    @Override public String getDisplayName() { return "FeignPilot"; }

    @Override public JComponent createComponent() {
        var form = new JPanel(new GridLayout(0, 1, 0, 3));
        var row = new JPanel(new FlowLayout(FlowLayout.LEADING, 0, 0));
        row.add(new JLabel(text("未关联接口  ", "Unlinked endpoints  ")));
        styleBox = new JComboBox<>(new String[]{text("复制图标","Copy icon"),
                text("单向箭头（Controller ←，Feign →）","Arrows (Controller ←, Feign →)"), text("隐藏","Hidden")});
        row.add(styleBox);
        form.add(row);
        form.add(feedbackBox = new JCheckBox(text("复制后显示短暂提示","Show copy feedback")));
        form.add(businessBox = new JCheckBox(text("业务实现跳转和单层调用链","Implementation navigation and one-level calls")));
        for (var feature : Feature.values()) {
            String heading = switch (feature) {
                case REVERSE -> text("导航与搜索", "Navigation and search");
                case TREE -> text("调用链与检查", "Call tree and checks");
                case GENERATE -> text("开发工具", "Development tools");
                default -> null;
            };
            if (heading != null) form.add(new JLabel("<html><b>" + heading + "</b></html>"));
            var box = new JCheckBox(text(feature.zh, feature.en));
            boxes.put(feature, box);
            form.add(box);
        }
        var clear = new JButton(text("关闭全部扩展功能", "Disable all optional features"));
        clear.addActionListener(e -> boxes.values().forEach(box -> box.setSelected(false)));
        var actions = new JPanel(new FlowLayout(FlowLayout.LEADING, 0, 0));
        actions.add(clear);
        form.add(actions);
        var container = new JPanel(new BorderLayout());
        container.add(form, BorderLayout.NORTH);
        reset();
        return new com.intellij.ui.components.JBScrollPane(container);
    }

    @Override public void reset() {
        styleBox.setSelectedIndex(style().ordinal());
        feedbackBox.setSelected(feedback());
        businessBox.setSelected(business());
        boxes.forEach((feature, box) -> box.setSelected(feature.enabled()));
    }

    @Override public boolean isModified() {
        return styleBox.getSelectedIndex() != style().ordinal() || feedbackBox.isSelected() != feedback()
                || businessBox.isSelected() != business()
                || boxes.entrySet().stream().anyMatch(e -> e.getValue().isSelected() != e.getKey().enabled());
    }

    @Override public void apply() {
        boolean refresh = isModified();
        var prefs = PropertiesComponent.getInstance();
        prefs.setValue(STYLE, Style.values()[styleBox.getSelectedIndex()].name(), Style.COPY.name());
        prefs.setValue(FEEDBACK, feedbackBox.isSelected(), true);
        prefs.setValue(BUSINESS, businessBox.isSelected(), true);
        boxes.forEach((feature, box) -> prefs.setValue(feature.key, box.isSelected(), false));
        if (!refresh) return;
        RouteIndex.SETTINGS.incModificationCount();
        for (var project : ProjectManager.getInstance().getOpenProjects()) {
            if (!project.isInitialized() || project.isDisposed()) continue;
            DaemonCodeAnalyzer.getInstance(project).restart("FeignPilot settings changed");
            EndpointWindow.settingsChanged(project);
            TraceWindow.settingsChanged(project);
        }
    }

    @Override public void disposeUIResources() {
        styleBox = null;
        feedbackBox = null;
        businessBox = null;
        boxes.clear();
    }
}
