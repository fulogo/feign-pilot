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
    @Override public void createToolWindowContent(Project project, ToolWindow window) {
        var panel = new Browser(project);
        window.getContentManager().addContent(ContentFactory.getInstance().createContent(panel, "", false));
        panel.refresh();
    }

    private static final class Browser extends JPanel {
        private final Project project;
        private final JBList<Route> list = new JBList<>();
        private final JTextField search = new JTextField();
        private final JLabel status = new JLabel();
        private final JButton refresh = new JButton("刷新");
        private final JButton open = new JButton("定位");
        private final JButton path = new JButton("复制路径");
        private final JButton http = new JButton("复制 HTTP");
        private List<Route> all = List.of();
        private int revision;
        private int skipped;

        Browser(Project project) {
            super(new BorderLayout(0, 6));
            this.project = project;
            setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));
            JPanel top = new JPanel(new BorderLayout(4, 4));
            top.add(new JLabel("搜索路径、方法名、GET、Feign 或 MVC"), BorderLayout.NORTH);
            top.add(search);
            top.add(refresh, BorderLayout.EAST);
            top.add(status, BorderLayout.SOUTH);
            add(top, BorderLayout.NORTH);
            list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
            // Keep Swing from measuring every endpoint during layout.
            list.setFixedCellWidth(list.getFontMetrics(list.getFont()).charWidth('M') * 110);
            list.setFixedCellHeight(list.getFontMetrics(list.getFont()).getHeight() + 9);
            list.getEmptyText().setText("暂无端点");
            add(new JBScrollPane(list));
            JPanel buttons = new JPanel(new GridLayout(1, 3, 3, 0));
            for (var button : List.of(open, path, http)) {
                button.setEnabled(false);
                buttons.add(button);
            }
            add(buttons, BorderLayout.SOUTH);
            list.addListSelectionListener(e -> {
                for (var button : List.of(open, path, http)) button.setEnabled(!list.isSelectionEmpty());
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
            http.addActionListener(e -> copy(list.getSelectedValue().request(), "已复制到剪贴板，请在 .http 中设置 baseUrl 和参数"));
            refresh.addActionListener(e -> refresh());
            Timer delay = new Timer(160, e -> filter());
            delay.setRepeats(false);
            search.getDocument().addDocumentListener(new DocumentAdapter() {
                @Override protected void textChanged(DocumentEvent e) { delay.restart(); }
            });
        }

        private void copy(String value, String message) {
            CopyPasteManager.getInstance().setContents(new StringSelection(value));
            status.setText(message);
        }

        void refresh() {
            revision++;
            refresh.setEnabled(false);
            status.setText(DumbService.isDumb(project) ? "等待 IDEA 索引完成…" : "正在读取项目端点…");
            RouteIndex.run(project, () -> RouteIndex.get(project), catalog -> {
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
            RouteIndex.run(project, () -> routes.stream().filter(r -> {
                String label = r.toString().toLowerCase(Locale.ROOT);
                for (String word : words) if (!label.contains(word)) return false;
                return true;
            }).toArray(Route[]::new), matches -> {
                if (revision != token) return;
                list.setListData(matches);
                String count = routes.isEmpty() ? "未找到 Java 端点，请检查项目模块" : matches.length + " / " + routes.size() + " 个端点";
                status.setText(skipped == 0 ? count : count + " · " + skipped + " 个文件解析异常，详见 idea.log");
            }, this::failed);
        }
    }
}
