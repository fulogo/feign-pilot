package io.github.feignpilot;

import com.intellij.openapi.ide.CopyPasteManager;
import com.intellij.openapi.project.*;
import com.intellij.openapi.wm.*;
import com.intellij.ui.DocumentAdapter;
import com.intellij.ui.components.*;
import com.intellij.ui.content.ContentFactory;
import javax.swing.*;
import javax.swing.event.DocumentEvent;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.awt.event.*;
import java.util.List;
import java.util.Locale;

public final class EndpointWindow implements ToolWindowFactory, DumbAware {
    static void settingsChanged(Project project) {
        var window = ToolWindowManager.getInstance(project).getToolWindow("FeignPilot");
        var manager = window == null ? null : window.getContentManagerIfCreated();
        if (manager == null) return;
        for (var content : manager.getContents()) {
            if (content.getComponent() instanceof Browser panel) {
                panel.configure();
                panel.refresh();
            }
        }
    }

    @Override public void createToolWindowContent(Project project, ToolWindow window) {
        var panel = new Browser(project);
        window.getContentManager().addContent(ContentFactory.getInstance().createContent(panel, "", false));
        panel.refresh();
    }

    private static final class Browser extends JPanel {
        private final Project project;
        private final JBList<Route> list = new JBList<>();
        private final JTextField search = new JTextField();
        private final JPanel environment = new JPanel(new BorderLayout());
        private final JLabel caption = new JLabel();
        private final JLabel status = new JLabel();
        private final JButton refresh = new JButton("刷新");
        private final JButton open = new JButton("定位");
        private final JButton path = new JButton("复制路径");
        private final JButton url = new JButton("复制 URL");
        private final JButton http = new JButton("复制 HTTP");
        private List<Route> all = List.of();
        private int revision;
        private int skipped;

        Browser(Project project) {
            super(new BorderLayout(0, 6));
            this.project = project;
            setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));
            JPanel top = new JPanel(new BorderLayout(4, 4));
            top.add(caption, BorderLayout.NORTH);
            top.add(search);
            top.add(refresh, BorderLayout.EAST);
            top.add(status, BorderLayout.SOUTH);
            var header = new JPanel(new BorderLayout(0, 6));
            header.add(environment, BorderLayout.NORTH);
            header.add(top);
            add(header, BorderLayout.NORTH);
            list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
            // Keep Swing from measuring every endpoint during layout.
            list.setFixedCellWidth(list.getFontMetrics(list.getFont()).charWidth('M') * 110);
            list.setFixedCellHeight(list.getFontMetrics(list.getFont()).getHeight() + 9);
            list.getEmptyText().setText("暂无端点");
            add(new JBScrollPane(list));
            JPanel buttons = new JPanel(new GridLayout(2, 2, 3, 0));
            for (var button : List.of(open, path, url, http)) {
                button.setEnabled(false);
                buttons.add(button);
            }
            add(buttons, BorderLayout.SOUTH);
            list.addListSelectionListener(e -> {
                for (var button : List.of(open, path, url, http)) button.setEnabled(!list.isSelectionEmpty());
            });
            list.addMouseListener(new MouseAdapter() {
                @Override public void mouseClicked(MouseEvent e) {
                    if (e.getClickCount() == 2 && SwingUtilities.isLeftMouseButton(e)) open.doClick();
                }
            });
            list.registerKeyboardAction(e -> open.doClick(), KeyStroke.getKeyStroke("ENTER"), WHEN_FOCUSED);
            open.addActionListener(e -> {
                var selected = list.getSelectedValue();
                if (selected == null) return;
                var snapshot = all;
                RouteIndex.run(project, () -> {
                    var current = RouteIndex.get(project).all;
                    return current == snapshot || current.contains(selected);
                }, valid -> {
                    if (valid) RouteIndex.open(project, selected);
                    else {
                        list.clearSelection();
                        status.setText("源码已变化，请刷新后重新选择");
                    }
                }, this::failed);
            });
            path.addActionListener(e -> copy(list.getSelectedValue().path(), "路径已复制"));
            url.addActionListener(e -> copy(list.getSelectedValue().url(Environments.base(project)), "已复制 URL 模板"));
            configure();
            http.addActionListener(e -> copy(list.getSelectedValue().request(Feature.ENV.enabled() ? Environments.base(project) : Environments.TEMPLATE), "已复制 HTTP 模板，请补齐变量和参数"));
            refresh.addActionListener(e -> refresh());
            Timer delay = new Timer(160, e -> filter());
            delay.setRepeats(false);
            search.getDocument().addDocumentListener(new DocumentAdapter() {
                @Override protected void textChanged(DocumentEvent e) { delay.restart(); }
            });
        }

        private void configure() {
            boolean enabled = Feature.ENV.enabled();
            url.setVisible(enabled);
            environment.removeAll();
            if (enabled) environment.add(Environments.toolbar(project));
            environment.setVisible(enabled);
            caption.setText(Feature.SEARCH.enabled() ? "搜索中文描述、路径、方法或请求方式" : "搜索路径、方法或请求方式");
            revalidate();
            repaint();
        }

        private void copy(String value, String message) {
            CopyPasteManager.getInstance().setContents(new StringSelection(value));
            status.setText(message);
        }

        void refresh() {
            int request = ++revision;
            refresh.setEnabled(false);
            status.setText(DumbService.isDumb(project) ? "等待 IDEA 索引完成…" : "正在读取项目端点…");
            RouteIndex.run(project, () -> RouteIndex.get(project), catalog -> {
                if (request != revision) return;
                all = catalog.all;
                skipped = catalog.skipped;
                refresh.setEnabled(true);
                filter();
            }, this::failed);
        }

        private void failed() {
            refresh.setEnabled(true);
            status.setText("查询失败，请重试或查看 idea.log");
        }

        private void filter() {
            if (!refresh.isEnabled()) return;
            int token = ++revision;
            var routes = all;
            var words = search.getText().strip().toLowerCase(Locale.ROOT).split("\\s+");
            boolean descriptions = Feature.SEARCH.enabled();
            RouteIndex.run(project, () -> routes.stream().filter(r -> r.matches(words, descriptions)).toArray(Route[]::new), matches -> {
                if (revision != token) return;
                list.setListData(matches);
                String count = routes.isEmpty() ? "未找到 Java 端点，请检查项目模块" : matches.length + " / " + routes.size() + " 个端点";
                status.setText(skipped == 0 ? count : count + " · " + skipped + " 个文件解析异常，详见 idea.log");
            }, this::failed);
        }
    }
}
