package io.github.feignpilot;

import com.intellij.codeInsight.daemon.*;
import com.intellij.openapi.actionSystem.*;
import com.intellij.openapi.editor.markup.GutterIconRenderer;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.ui.popup.JBPopupFactory;
import com.intellij.openapi.util.IconLoader;
import com.intellij.psi.*;
import io.github.feignpilot.ReverseIndex.Links;

import java.util.*;

public final class ReverseMarker implements LineMarkerProvider {
    private enum Destination { CONTROLLER, CLIENT, CHAIN }

    @Override public LineMarkerInfo<?> getLineMarkerInfo(PsiElement element) {
        if (!(element instanceof PsiIdentifier id) || !(id.getParent() instanceof PsiMethod method)
                || id != method.getNameIdentifier() || !PilotSettings.reverse()
                || !(method.getContainingFile() instanceof PsiJavaFile file) || file.getVirtualFile() == null
                || !file.isPhysical() || !ReverseIndex.eligible(method)) return null;
        var cache = ReverseIndex.ready(file);
        if (cache == null) {
            file.getProject().getService(MarkerLoader.class).requestService(file.getVirtualFile());
            return null;
        }
        var links = cache.get(method.getTextOffset());
        if (links == null) return null;
        return new LineMarkerInfo<PsiIdentifier>(id, id.getTextRange(),
                IconLoader.getIcon("/icons/reverse.svg", ReverseMarker.class), e -> links.tooltip(),
                (event, e) -> {
                    if (event != null && event.isShiftDown()) copy(links, GutterPlan.Format.PATH, e.getProject());
                    else navigate(e, Destination.CONTROLLER);
                }, GutterIconRenderer.Alignment.RIGHT, links::tooltip) {
            @Override public GutterIconRenderer createGutterRenderer() { return new Renderer(this, links); }
        };
    }

    private static void copy(Links links, GutterPlan.Format format, com.intellij.openapi.project.Project project) {
        RouteMarker.copy(new GutterPlan(links.controllers(), null, "reverse", false, false), format, project);
    }

    private static final class Renderer extends LineMarkerInfo.LineMarkerGutterIconRenderer<PsiIdentifier> {
        private final Links links;
        Renderer(LineMarkerInfo<PsiIdentifier> info, Links links) {
            super(info);
            this.links = links;
        }

        @Override public ActionGroup getPopupMenuActions() {
            var menu = new DefaultActionGroup();
            menu.add(DumbAwareAction.create("跳转 Controller", e -> navigate(getLineMarkerInfo().getElement(), Destination.CONTROLLER)));
            if (!links.clients().isEmpty())
                menu.add(DumbAwareAction.create("跳转关联 Feign", e -> navigate(getLineMarkerInfo().getElement(), Destination.CLIENT)));
            menu.addSeparator();
            for (var format : GutterPlan.Format.values()) {
                if (format == GutterPlan.Format.URL && !Feature.ENV.enabled()) continue;
                menu.add(DumbAwareAction.create(format.title, e -> copy(links, format, e.getProject())));
            }
            menu.addSeparator();
            menu.add(DumbAwareAction.create("查看反向调用链", e -> navigate(getLineMarkerInfo().getElement(), Destination.CHAIN)));
            if (Feature.TREE.enabled()) menu.add(DumbAwareAction.create("查看完整调用链", e -> {
                var id = getLineMarkerInfo().getElement();
                if (id != null && id.getParent() instanceof PsiMethod method) TraceWindow.show(method, false);
            }));
            return menu;
        }

        @Override protected boolean looksTheSameAs(LineMarkerInfo.LineMarkerGutterIconRenderer<?> other) {
            return other instanceof Renderer renderer && links.equals(renderer.links) && super.looksTheSameAs(other);
        }
    }

    private static void navigate(PsiIdentifier id, Destination destination) {
        if (id == null || !(id.getParent() instanceof PsiMethod method)) return;
        var project = method.getProject();
        var pointer = SmartPointerManager.createPointer(method);
        RouteIndex.run(project, () -> {
            List<ServiceNavigator.Choice> choices = new ArrayList<>();
            var current = pointer.getElement();
            if (current == null || !(current.getContainingFile() instanceof PsiJavaFile file)) return choices;
            var links = ReverseIndex.get(file).get(current.getTextOffset());
            if (links == null) return choices;
            var navigator = new ServiceNavigator(project);
            if (destination == Destination.CLIENT) {
                for (var client : links.clients()) add(choices, navigator, client, label(client));
            } else {
                Set<String> seen = new HashSet<>();
                for (var route : links.controllers()) {
                    if (destination == Destination.CONTROLLER) {
                        if (seen.add(route.file() + "#" + route.offset())) add(choices, navigator, route, label(route));
                    } else {
                        String path = links.service() + " → " + label(route);
                        add(choices, navigator, route, path);
                        for (var client : RouteIndex.get(project).targets(List.of(route)))
                            add(choices, navigator, client, path + " → " + client.owner() + "." + client.method());
                    }
                }
            }
            return choices;
        }, choices -> {
            if (choices.isEmpty()) {
                var current = pointer.getElement();
                if (current != null) DaemonCodeAnalyzer.getInstance(project).restart(current.getContainingFile(),
                        "FeignPilot controller changed");
            } else if (choices.size() == 1 && destination != Destination.CHAIN) {
                choices.getFirst().open();
            } else {
                String title = switch (destination) {
                    case CONTROLLER -> "选择 Controller";
                    case CLIENT -> "选择 Feign";
                    case CHAIN -> "反向调用链 · 跳转到末尾方法";
                };
                JBPopupFactory.getInstance().createPopupChooserBuilder(choices).setTitle("FeignPilot · " + title)
                        .setItemChosenCallback(ServiceNavigator.Choice::open).createPopup().showInFocusCenter();
            }
        }, () -> Messages.showErrorDialog(project, "查询调用方失败，请查看 idea.log。", "FeignPilot"));
    }

    private static String label(Route route) {
        return route.verb() + " " + route.path() + "   " + route.display();
    }

    private static void add(List<ServiceNavigator.Choice> choices, ServiceNavigator navigator, Route route, String label) {
        var method = navigator.methodAt(route);
        if (method != null) choices.add(new ServiceNavigator.Choice(label, SmartPointerManager.createPointer(method)));
    }
}
