package io.github.feignpilot;

import com.intellij.codeInsight.daemon.*;
import com.intellij.openapi.actionSystem.*;
import com.intellij.openapi.editor.markup.GutterIconRenderer;
import com.intellij.openapi.ide.CopyPasteManager;
import com.intellij.openapi.project.DumbAware;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.ui.popup.*;
import com.intellij.openapi.util.IconLoader;
import com.intellij.openapi.util.Key;
import com.intellij.psi.*;
import com.intellij.ui.awt.RelativePoint;
import io.github.feignpilot.GutterPlan.Format;
import io.github.feignpilot.ServiceNavigator.Mode;

import javax.swing.*;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.util.List;

public final class RouteMarker implements LineMarkerProvider, DumbAware {
    @Override public LineMarkerInfo<?> getLineMarkerInfo(PsiElement element) {
        if (!(element instanceof PsiIdentifier id) || !(id.getParent() instanceof PsiMethod m)
                || id != m.getNameIdentifier() || m.getContainingFile().getVirtualFile() == null) return null;
        if (Mappings.mapping(m) == null) return null;
        boolean indexing = DumbService.isDumb(m.getProject());
        var sources = Mappings.marker(m, indexing);
        if (sources.isEmpty()) return null;
        var plan = indexing ? GutterPlan.loading(sources, PilotSettings.style())
                : MarkerLoader.plan(m, sources, PilotSettings.style(), PilotSettings.business());
        if (plan == null) return null;
        var icon = IconLoader.getIcon("/icons/" + plan.icon() + ".svg", RouteMarker.class);
        return new LineMarkerInfo<PsiIdentifier>(id, id.getTextRange(), icon, e -> Feature.PREVIEW.enabled() || !plan.warnings().isEmpty() ? plan.tooltip() : plan.hint(),
                (event, e) -> {
                    if (!(e.getParent() instanceof PsiMethod method)) return;
                    var click = plan.click(event != null && event.isShiftDown(), event != null && event.isControlDown());
                    switch (click) {
                        case COPY -> copy(plan, Format.PATH, e.getProject());
                        case ENDPOINT -> navigate(method, Mode.ENDPOINT);
                        case IMPLEMENTATION -> navigate(method, Mode.IMPLEMENTATION);
                        case NONE -> { }
                    }
                }, GutterIconRenderer.Alignment.RIGHT, plan::hint) {
            @Override public GutterIconRenderer createGutterRenderer() {
                return new RouteRenderer(this, plan);
            }
        };
    }

    private static final class RouteRenderer extends LineMarkerInfo.LineMarkerGutterIconRenderer<PsiIdentifier> {
        private static final Key<ServiceNavigator.Availability> AVAILABILITY = Key.create("FeignPilot.menu");
        private final GutterPlan plan;

        RouteRenderer(LineMarkerInfo<PsiIdentifier> marker, GutterPlan plan) {
            super(marker);
            this.plan = plan;
        }

        @Override public ActionGroup getPopupMenuActions() {
            var menu = new DefaultActionGroup();
            if (plan.target() != null) {
                menu.add(DumbAwareAction.create("跳转到 " + plan.target(), e -> invoke(Mode.ENDPOINT)));
            }
            if (plan.routes().getFirst().client() && Feature.CALLERS.enabled()) {
                menu.add(DumbAwareAction.create("查看 Feign 调用方", e -> {
                    var source = method();
                    if (source != null) FeignCallers.show(source);
                }));
            } else if (!plan.routes().getFirst().client() && Feature.GENERATE.enabled()) {
                menu.add(DumbAwareAction.create("生成 Feign 接口…", e -> {
                    var source = method();
                    if (source != null) ClientDialog.show(source, plan.service());
                }));
            }
            if (plan.business()) {
                menu.add(businessAction("跳转业务实现 (Ctrl + 左键)", Mode.IMPLEMENTATION));
                menu.add(businessAction("查看调用链", Mode.CHAIN));
            }
            if (Feature.TREE.enabled()) menu.add(DumbAwareAction.create("查看完整调用链", e -> {
                var source = method();
                if (source != null) TraceWindow.show(source, false);
            }));
            if (Feature.CHECK.enabled() || PilotSettings.strict()) menu.add(DumbAwareAction.create("检查接口一致性", e -> {
                var source = method();
                if (source != null) TraceWindow.show(source, true);
            }));
            if (Feature.IMPACT.enabled()) {
                var impact = new DefaultActionGroup("接口变更", true);
                impact.add(DumbAwareAction.create("记录变更前快照", e -> {
                    var source = method();
                    if (source != null) TraceWindow.show(source, TraceWindow.Mode.BASELINE);
                }));
                impact.add(DumbAwareAction.create("分析变更影响", e -> {
                    var source = method();
                    if (source != null) TraceWindow.show(source, TraceWindow.Mode.IMPACT);
                }));
                menu.add(impact);
            }
            if (menu.getChildrenCount() > 0) menu.addSeparator();
            for (Format format : Format.values()) {
                if (format == Format.URL && !Feature.ENV.enabled()) continue;
                menu.add(DumbAwareAction.create(format.title, e -> copy(plan, format, e.getProject())));
            }
            return menu;
        }

        private AnAction businessAction(String title, Mode mode) {
            return new AnAction(title) {
                @Override public ActionUpdateThread getActionUpdateThread() { return ActionUpdateThread.BGT; }

                @Override public void update(AnActionEvent event) {
                    var method = method();
                    if (method == null) {
                        event.getPresentation().setEnabledAndVisible(false);
                        return;
                    }
                    var available = event.getUpdateSession().sharedData(AVAILABILITY,
                            () -> new ServiceNavigator(method.getProject()).availability(method));
                    event.getPresentation().setEnabledAndVisible(
                            mode == Mode.CHAIN ? available.chain() : available.implementation());
                }

                @Override public void actionPerformed(AnActionEvent event) { invoke(mode); }
            };
        }

        private PsiMethod method() {
            var id = getLineMarkerInfo().getElement();
            return id != null && id.getParent() instanceof PsiMethod m ? m : null;
        }

        private void invoke(Mode mode) {
            var method = method();
            if (method != null) navigate(method, mode);
        }

        @Override protected boolean looksTheSameAs(LineMarkerInfo.LineMarkerGutterIconRenderer<?> other) {
            return other instanceof RouteRenderer renderer && plan.equals(renderer.plan) && super.looksTheSameAs(other);
        }
    }

    static void copy(GutterPlan plan, Format format, com.intellij.openapi.project.Project project) {
        var options = plan.options(format, project == null || !Feature.ENV.enabled() ? Environments.TEMPLATE : Environments.base(project));
        if (options.size() == 1) {
            copySelection(options.getFirst());
            return;
        }
        JBPopupFactory.getInstance().createPopupChooserBuilder(options).setTitle("FeignPilot · " + format.title)
                .setItemChosenCallback(RouteMarker::copySelection).createPopup().showInFocusCenter();
    }

    private static void copySelection(GutterPlan.Option option) {
        CopyPasteManager.getInstance().setContents(new StringSelection(option.text()));
        if (!PilotSettings.feedback()) return;
        var pointer = MouseInfo.getPointerInfo();
        if (pointer == null) return;
        var location = pointer.getLocation();
        SwingUtilities.invokeLater(() -> {
            // The context menu or route chooser may have closed since the click.
            var window = KeyboardFocusManager.getCurrentKeyboardFocusManager().getActiveWindow();
            if (window == null || !window.isShowing() || !window.getBounds().contains(location)) return;
            SwingUtilities.convertPointFromScreen(location, window);
            var position = new RelativePoint(window, location);
            String label = option.label();
            if (label.length() > 90) label = label.substring(0, 87) + "…";
            JBPopupFactory.getInstance().createBalloonBuilder(new JLabel("已复制 " + label))
                    .setFadeoutTime(1400).setHideOnClickOutside(true).setHideOnKeyOutside(true)
                    .createBalloon().show(position, Balloon.Position.above);
        });
    }

    private static void navigate(PsiMethod method, Mode mode) {
        var project = method.getProject();
        var pointer = SmartPointerManager.createPointer(method);
        RouteIndex.run(project, () -> {
            var current = pointer.getElement();
            return current == null ? List.<ServiceNavigator.Choice>of() : new ServiceNavigator(project).find(current, mode);
        }, hits -> {
            if (hits.isEmpty()) {
                var current = pointer.getElement();
                if (current == null) return;
                if (mode == Mode.ENDPOINT) {
                    DaemonCodeAnalyzer.getInstance(project).restart(current.getContainingFile(), "FeignPilot target removed");
                } else {
                    Messages.showInfoMessage(project, "未找到项目内的业务实现，请检查接口实现或 Controller 的直接调用。", "FeignPilot");
                }
            } else if (hits.size() == 1 && mode != Mode.CHAIN) {
                hits.getFirst().open();
            } else {
                String title = switch (mode) {
                    case CHAIN -> "调用链 · 选择一行跳转到末尾方法";
                    case IMPLEMENTATION -> "选择业务实现";
                    case ENDPOINT -> "选择目标";
                };
                JBPopupFactory.getInstance().createPopupChooserBuilder(hits).setTitle("FeignPilot · " + title)
                        .setItemChosenCallback(ServiceNavigator.Choice::open).createPopup().showInFocusCenter();
            }
        }, () -> Messages.showErrorDialog(project, "查询失败，请查看 idea.log 中的 FeignPilot 记录。", "FeignPilot"));
    }
}
