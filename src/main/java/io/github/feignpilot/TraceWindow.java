package io.github.feignpilot;

import com.intellij.openapi.ide.CopyPasteManager;
import com.intellij.openapi.project.DumbAware;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Key;
import com.intellij.openapi.wm.*;
import com.intellij.psi.*;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.ui.content.ContentFactory;
import com.intellij.ui.treeStructure.Tree;

import javax.swing.*;
import javax.swing.tree.*;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.awt.event.*;
import java.util.List;

public final class TraceWindow implements ToolWindowFactory, DumbAware {
    private static final Key<Object> REQUEST = Key.create("FeignPilot.traceRequest");

    @Override public boolean shouldBeAvailable(Project project) { return Feature.trace(); }

    static void settingsChanged(Project project) {
        var window = ToolWindowManager.getInstance(project).getToolWindow("FeignPilot Trace");
        if (window == null) return;
        project.putUserData(REQUEST, null);
        window.setAvailable(Feature.trace());
        if (window.getContentManagerIfCreated() != null)
            replace(window, "FeignPilot", new JLabel("右键接口图标选择已启用的分析工具。", SwingConstants.CENTER));
    }

    @Override public void createToolWindowContent(Project project, ToolWindow window) {
        replace(window, "FeignPilot", new JLabel("右键接口图标选择已启用的分析工具。", SwingConstants.CENTER));
    }

    enum Mode {
        TREE("调用链"), CHECK("接口检查"), BASELINE("记录变更前快照"), IMPACT("变更影响");
        final String title;
        Mode(String title) { this.title = title; }
    }

    static void show(PsiMethod method, boolean check) {
        show(method, check ? Mode.CHECK : Mode.TREE);
    }

    static void show(PsiMethod method, Mode mode) {
        var project = method.getProject();
        var window = ToolWindowManager.getInstance(project).getToolWindow("FeignPilot Trace");
        if (window == null) return;
        var pointer = SmartPointerManager.createPointer(method);
        Object request = new Object();
        project.putUserData(REQUEST, request);
        String title = mode.title + " · " + method.getName();
        window.show(() -> {
            if (project.getUserData(REQUEST) != request) return;
            replace(window, title, new JLabel("正在分析项目源码…", SwingConstants.CENTER));
            RouteIndex.run(project, () -> {
                var root = pointer.getElement();
                if (root == null) return new CallTree.Node("方法已变化，请重新选择", null, List.of());
                return switch (mode) {
                    case TREE -> CallTree.trace(root);
                    case CHECK -> ContractCheck.report(root);
                    case BASELINE, IMPACT -> ChangeImpact.report(root, mode == Mode.BASELINE);
                };
            }, result -> {
                if (project.getUserData(REQUEST) != request) return;
                if (mode == Mode.BASELINE && result.pointer() != null) {
                    project.getService(ChangeImpact.class).remember(result);
                    result = new CallTree.Node("已记录快照 · " + result.label(), result.pointer(), result.children());
                }
                replace(window, title, panel(result, mode != Mode.TREE));
            }, () -> {
                if (project.getUserData(REQUEST) == request)
                    replace(window, title, new JLabel("分析失败，请查看 idea.log 中的 FeignPilot 记录。"));
            });
        });
    }

    private static void replace(ToolWindow window, String name, JComponent component) {
        var manager = window.getContentManager();
        var previous = manager.getContents();
        var current = ContentFactory.getInstance().createContent(component, name, false);
        manager.addContent(current);
        manager.setSelectedContent(current);
        for (var old : previous) manager.removeContent(old, true);
    }

    private static DefaultMutableTreeNode build(CallTree.Node node) {
        var item = new DefaultMutableTreeNode(node);
        for (var child : node.children()) item.add(build(child));
        return item;
    }

    private static JComponent panel(CallTree.Node root, boolean check) {
        var tree = new Tree(new DefaultTreeModel(build(root)));
        tree.setRootVisible(true);
        tree.setShowsRootHandles(true);
        tree.setToggleClickCount(0);
        tree.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) {
                if (SwingUtilities.isLeftMouseButton(e) && e.getClickCount() == 1
                        && tree.getPathForLocation(e.getX(), e.getY()) != null) open(tree);
            }
        });
        tree.registerKeyboardAction(e -> open(tree), KeyStroke.getKeyStroke("ENTER"), JComponent.WHEN_FOCUSED);
        var panel = new JPanel(new BorderLayout());
        var bar = new JPanel(new FlowLayout(FlowLayout.LEADING));
        var expand = new JButton("全部展开");
        var collapse = new JButton("收起分支");
        var copy = new JButton(check ? "复制报告" : "复制调用链");
        var mermaid = new JButton("复制 Mermaid");
        var status = new JLabel(check ? "静态分析结果 · 点击节点定位源码" : "点击节点定位源码");
        expand.addActionListener(e -> expand(tree));
        collapse.addActionListener(e -> {
            for (int row = tree.getRowCount() - 1; row > 0; row--) tree.collapseRow(row);
        });
        copy.addActionListener(e -> copy(root.export(false), status));
        mermaid.addActionListener(e -> copy(root.export(true), status));
        bar.add(expand);
        bar.add(collapse);
        bar.add(copy);
        if (!check) bar.add(mermaid);
        bar.add(status);
        panel.add(bar, BorderLayout.NORTH);
        panel.add(new JBScrollPane(tree));
        if (root.export(false).lines().limit(81).count() <= 80) expand(tree);
        else tree.expandRow(0);
        return panel;
    }

    private static void expand(Tree tree) {
        for (int row = 0; row < tree.getRowCount(); row++) tree.expandRow(row);
    }

    private static void open(Tree tree) {
        if (!(tree.getLastSelectedPathComponent() instanceof DefaultMutableTreeNode item)
                || !(item.getUserObject() instanceof CallTree.Node node) || node.pointer() == null) return;
        var element = node.pointer().getElement();
        if (element instanceof PsiMethod method && method.canNavigate()) method.navigate(true);
        else if (element != null && element.getContainingFile().getVirtualFile() != null)
            new com.intellij.openapi.fileEditor.OpenFileDescriptor(element.getProject(),
                    element.getContainingFile().getVirtualFile(), element.getTextOffset()).navigate(true);
    }

    private static void copy(String text, JLabel status) {
        CopyPasteManager.getInstance().setContents(new StringSelection(text));
        status.setText("已复制到剪贴板");
    }
}
