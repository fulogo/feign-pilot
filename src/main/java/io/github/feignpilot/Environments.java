package io.github.feignpilot;

import com.intellij.ide.util.PropertiesComponent;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.ui.components.JBScrollPane;
import javax.swing.*;
import java.awt.*;
import java.net.URI;
import java.util.*;

final class Environments {
    private static final String DATA = "FeignPilot.environments";
    private static final String ACTIVE = "FeignPilot.activeEnvironment";
    static final String TEMPLATE = "{{baseUrl}}";

    static Map<String,String> parse(String text) {
        Map<String,String> entries = new LinkedHashMap<>();
        int line = 0;
        for (String row : text.split("\\R")) {
            line++;
            if (row.isBlank()) continue;
            int eq = row.indexOf('=');
            if (eq < 1) throw new IllegalArgumentException("第 " + line + " 行请使用 环境名=地址");
            String name = row.substring(0, eq).strip();
            if (name.isBlank() || name.equals(TEMPLATE) || name.contains("<") || entries.containsKey(name))
                throw new IllegalArgumentException("第 " + line + " 行环境名为空、重复或无效");
            String url = row.substring(eq + 1).strip();
            try {
                URI uri = URI.create(url);
                if (!("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))
                        || uri.getHost() == null || uri.getPort() > 65535 || uri.getPort() == 0
                        || uri.getUserInfo() != null || uri.getQuery() != null || uri.getFragment() != null)
                    throw new IllegalArgumentException();
            } catch (IllegalArgumentException error) {
                throw new IllegalArgumentException("第 " + line + " 行请输入 HTTP(S) 地址，不含凭据、查询参数或片段");
            }
            entries.put(name, url.replaceFirst("/+$", ""));
        }
        return entries;
    }

    private static Map<String,String> saved(Project project) {
        try {
            return parse(PropertiesComponent.getInstance(project).getValue(DATA, ""));
        } catch (IllegalArgumentException ignored) {
            return Map.of();
        }
    }

    static String base(Project project) {
        return saved(project).getOrDefault(PropertiesComponent.getInstance(project).getValue(ACTIVE, TEMPLATE), TEMPLATE);
    }

    static JComponent toolbar(Project project) {
        var prefs = PropertiesComponent.getInstance(project);
        var panel = new JPanel(new BorderLayout(4, 0));
        var switcher = new JComboBox<String>();
        Runnable refresh = () -> {
            var entries = saved(project);
            var selected = prefs.getValue(ACTIVE, TEMPLATE);
            var model = new DefaultComboBoxModel<String>();
            model.addElement(TEMPLATE);
            entries.keySet().forEach(model::addElement);
            model.setSelectedItem(entries.containsKey(selected) ? selected : TEMPLATE);
            switcher.setModel(model);
            switcher.setToolTipText(base(project));
        };
        refresh.run();
        switcher.addActionListener(e -> {
            prefs.setValue(ACTIVE, (String) switcher.getSelectedItem(), TEMPLATE);
            switcher.setToolTipText(base(project));
        });
        var manage = new JButton("管理环境");
        manage.addActionListener(e -> {
            if (new Editor(project).showAndGet()) refresh.run();
        });
        panel.add(new JLabel("请求环境"), BorderLayout.WEST);
        panel.add(switcher);
        panel.add(manage, BorderLayout.EAST);
        return panel;
    }

    private static final class Editor extends DialogWrapper {
        private final PropertiesComponent prefs;
        private final JTextArea rows = new JTextArea(8, 46);

        Editor(Project project) {
            super(project);
            prefs = PropertiesComponent.getInstance(project);
            rows.setText(prefs.getValue(DATA, ""));
            setTitle("FeignPilot · 管理当前项目环境");
            setOKButtonText("保存");
            init();
        }

        @Override protected JComponent createCenterPanel() {
            var panel = new JPanel(new BorderLayout(4, 8));
            panel.add(new JLabel("每行一个环境，例如  本地=http://localhost:8080/api"), BorderLayout.NORTH);
            panel.add(new JBScrollPane(rows));
            panel.add(new JLabel("删除整行即可移除。仅保存在本机项目设置，请勿填写密钥。"), BorderLayout.SOUTH);
            return panel;
        }

        @Override protected void doOKAction() {
            try {
                var entries = parse(rows.getText());
                prefs.setValue(DATA, rows.getText().strip(), "");
                if (!entries.containsKey(prefs.getValue(ACTIVE, TEMPLATE))) prefs.unsetValue(ACTIVE);
                super.doOKAction();
            } catch (IllegalArgumentException e) {
                setErrorText(e.getMessage());
            }
        }
    }
}
