package io.github.feignpilot;

import com.intellij.ide.highlighter.JavaFileType;
import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.openapi.fileChooser.*;
import com.intellij.openapi.ide.CopyPasteManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.*;
import com.intellij.psi.*;
import com.intellij.ui.DocumentAdapter;
import com.intellij.ui.components.JBScrollPane;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import java.awt.*;
import java.awt.datatransfer.StringSelection;

final class ClientDialog extends DialogWrapper {
    private final Project project;
    private final ClientSource source;
    private final JTextField name = new JTextField(20), service = new JTextField(20);
    private final JCheckBox all = new JCheckBox("生成整个 Controller");
    private final JTextArea preview = new JTextArea(17, 77), notes = new JTextArea(3, 70);
    private final JLabel location = new JLabel();
    private final JButton copy = new JButton("复制源码");
    private PsiDirectory directory;
    private String packageName;
    private boolean choosing;

    static void show(PsiMethod method, String service) {
        var project = method.getProject();
        var pointer = SmartPointerManager.createPointer(method);
        RouteIndex.run(project, () -> {
            var current = pointer.getElement();
            if (current == null) return null;
            String detected = service.isEmpty() ? new ServiceNames().forFile(current.getContainingFile().getVirtualFile()) : service;
            return ClientSource.read(current, detected);
        }, source -> {
            var current = pointer.getElement();
            if (current == null || source == null || !(current.getContainingFile() instanceof PsiJavaFile file)) return;
            new ClientDialog(project, source, file.getContainingDirectory(), file.getPackageName()).show();
        }, () -> Messages.showErrorDialog(project, "无法读取 Controller，请查看 idea.log", "FeignPilot"));
    }

    private ClientDialog(Project project, ClientSource source, PsiDirectory directory, String packageName) {
        super(project);
        this.project = project;
        this.source = source;
        this.directory = directory;
        this.packageName = packageName;
        name.setText(source.name());
        service.setText(source.service());
        setTitle("FeignPilot · 生成 Feign 接口");
        setOKButtonText("创建 Java 文件");
        init();
        refresh();
    }

    @Override protected JComponent createCenterPanel() {
        var panel = new JPanel(new BorderLayout(6, 6));
        var form = new JPanel(new GridLayout(0, 2, 5, 5));
        form.add(new JLabel("接口名"));
        form.add(new JLabel("服务名"));
        form.add(name);
        form.add(service);
        form.add(all);
        form.add(copy);
        var choose = new JButton("选择目标包目录…");
        form.add(choose);
        form.add(location);
        choose.addActionListener(e -> {
            var descriptor = new FileChooserDescriptor(false, true, false, false, false, false);
            FileChooser.chooseFile(descriptor, project, directory == null ? null : directory.getVirtualFile(), folder -> {
                choosing = true;
                refresh();
                RouteIndex.run(project, () -> {
                    var dir = PsiManager.getInstance(project).findDirectory(folder);
                    return dir == null ? null : JavaDirectoryService.getInstance().getPackage(dir);
                }, pkg -> {
                    choosing = false;
                    if (isDisposed()) return;
                    if (pkg != null && folder.isValid()) {
                        packageName = pkg.getQualifiedName();
                        directory = PsiManager.getInstance(project).findDirectory(folder);
                    } else directory = null;
                    refresh();
                }, () -> {
                    choosing = false;
                    directory = null;
                    if (!isDisposed()) refresh();
                });
            });
        });
        var listener = new DocumentAdapter() {
            @Override protected void textChanged(DocumentEvent e) { refresh(); }
        };
        name.getDocument().addDocumentListener(listener);
        service.getDocument().addDocumentListener(listener);
        all.addActionListener(e -> refresh());
        copy.addActionListener(e -> {
            CopyPasteManager.getInstance().setContents(new StringSelection(preview.getText()));
            copy.setText("已复制源码");
        });
        preview.setEditable(false);
        preview.setFont(new Font(Font.MONOSPACED, Font.PLAIN, preview.getFont().getSize()));
        notes.setEditable(false);
        notes.setLineWrap(true);
        panel.add(form, BorderLayout.NORTH);
        panel.add(new JBScrollPane(preview));
        panel.add(new JBScrollPane(notes), BorderLayout.SOUTH);
        return panel;
    }

    private void refresh() {
        StringBuilder info = new StringBuilder("请核对目标包、DTO 依赖及请求参数。不会覆盖已有文件。");
        for (var entry : source.entries()) if ((all.isSelected() || entry.selected()) && !entry.note().isEmpty())
            info.append('\n').append(entry.note());
        notes.setText(info.toString());
        notes.setCaretPosition(0);
        location.setText(packageName.isBlank() ? "默认包" : packageName);
        location.setToolTipText(directory == null ? "" : directory.getVirtualFile().getPresentableUrl());
        copy.setText("复制源码");
        try {
            if (choosing) throw new IllegalArgumentException("正在读取包名…");
            if (directory == null || !directory.isValid()) throw new IllegalArgumentException("请选择项目源码目录下的 Java 包");
            preview.setText(source.render(packageName, name.getText().strip(), service.getText().strip(), all.isSelected()));
            preview.setCaretPosition(0);
            copy.setEnabled(true);
            boolean exists = directory.getVirtualFile().findChild(filename()) != null;
            setOKActionEnabled(!exists);
            setErrorText(exists ? "同名文件已存在，可更改接口名或复制源码" : null);
        } catch (IllegalArgumentException error) {
            setErrorText(error.getMessage());
            preview.setText("");
            setOKActionEnabled(false);
            copy.setEnabled(false);
        }
    }

    private String filename() { return name.getText().strip() + ".java"; }

    @Override protected void doOKAction() {
        if (choosing || directory == null || !directory.isValid() || preview.getText().isEmpty()) return;
        try {
            PsiFile created = WriteCommandAction.writeCommandAction(project).withName("FeignPilot 生成接口").compute(() -> {
                if (directory.getVirtualFile().findChild(filename()) != null)
                    throw new com.intellij.util.IncorrectOperationException("同名文件已存在");
                var file = PsiFileFactory.getInstance(project).createFileFromText(filename(), JavaFileType.INSTANCE, preview.getText());
                return (PsiFile) directory.add(file);
            });
            super.doOKAction();
            if (created != null && created.canNavigate()) created.navigate(true);
        } catch (com.intellij.util.IncorrectOperationException error) {
            setErrorText("创建失败，请检查目录和文件名。" + error.getMessage());
        }
    }
}
