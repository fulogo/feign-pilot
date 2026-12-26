package io.github.feignpilot;

import com.intellij.codeInsight.daemon.*;
import com.intellij.openapi.actionSystem.ActionGroup;
import com.intellij.openapi.actionSystem.DefaultActionGroup;
import com.intellij.openapi.editor.markup.GutterIconRenderer;
import com.intellij.openapi.ide.CopyPasteManager;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.ui.popup.JBPopupFactory;
import com.intellij.openapi.util.IconLoader;
import com.intellij.psi.*;
import java.awt.datatransfer.StringSelection;
import io.github.feignpilot.ServiceNavigator.Mode;
import java.util.Collection;
import java.util.List;

public final class RouteMarker implements LineMarkerProvider {
    @Override public LineMarkerInfo<?> getLineMarkerInfo(PsiElement element) {
        // Cross-file matching belongs in the daemon's batched pass.
        return null;
    }

    @Override public void collectSlowLineMarkers(List<? extends PsiElement> elements,
                                                 Collection<? super LineMarkerInfo<?>> result) {
        Route.Catalog catalog = null;
        ServiceNavigator navigator = null;
        for (var element : elements) {
            if (!(element instanceof PsiIdentifier id) || !(id.getParent() instanceof PsiMethod m)
                    || id != m.getNameIdentifier() || m.getContainingFile().getVirtualFile() == null) continue;
            var sources = Mappings.read(m);
            if (sources.isEmpty()) continue;
            if (catalog == null) catalog = RouteIndex.get(m.getProject());
            boolean mapped = catalog.hasTarget(sources);
            if (!mapped) {
                if (!sources.getFirst().client()) continue;
                if (navigator == null) navigator = new ServiceNavigator(m.getProject());
                if (navigator.direct(m).isEmpty()) continue;
            }
            String target = !mapped ? "ServerImpl" : sources.getFirst().client() ? "Controller" : "Feign";
            String label = "FeignPilot · 左键跳转到 " + target + "，Ctrl + 左键跳转业务实现，右键打开菜单";
            var paths = Route.copyPaths(sources);
            result.add(new LineMarkerInfo<PsiIdentifier>(id, id.getTextRange(), IconLoader.getIcon("/icons/pilot.svg", RouteMarker.class),
                    e -> label, (event, e) -> {
                        if (e.getParent() instanceof PsiMethod method) {
                            navigate(method, event != null && event.isControlDown() ? Mode.IMPLEMENTATION : Mode.ENDPOINT);
                        }
                    }, GutterIconRenderer.Alignment.RIGHT, () -> label) {
                @Override public GutterIconRenderer createGutterRenderer() {
                    return new RouteRenderer(this, paths, target);
                }
            });
        }
    }

    private static final class RouteRenderer extends LineMarkerInfo.LineMarkerGutterIconRenderer<PsiIdentifier> {
        private final List<String> paths;

        private final String target;

        RouteRenderer(LineMarkerInfo<PsiIdentifier> marker, List<String> paths, String target) {
            super(marker);
            this.paths = paths;
            this.target = target;
        }

        @Override public ActionGroup getPopupMenuActions() {
            var menu = new DefaultActionGroup();
            menu.add(DumbAwareAction.create("跳转到 " + target, e -> invoke(Mode.ENDPOINT)));
            menu.add(DumbAwareAction.create("跳转业务实现 (Ctrl + 左键)", e -> invoke(Mode.IMPLEMENTATION)));
            menu.add(DumbAwareAction.create("查看调用链", e -> invoke(Mode.CHAIN)));
            menu.addSeparator();
            for (String path : paths) {
                String text = paths.size() == 1 ? "复制路径" : "复制路径  " + path;
                menu.add(DumbAwareAction.create(text, event ->
                        CopyPasteManager.getInstance().setContents(new StringSelection(path))));
            }
            return menu;
        }

        private void invoke(Mode mode) {
            var id = getLineMarkerInfo().getElement();
            if (id != null && id.getParent() instanceof PsiMethod method) navigate(method, mode);
        }

        @Override protected boolean looksTheSameAs(LineMarkerInfo.LineMarkerGutterIconRenderer<?> other) {
            return other instanceof RouteRenderer renderer && target.equals(renderer.target) && paths.equals(renderer.paths) && super.looksTheSameAs(other);
        }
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
