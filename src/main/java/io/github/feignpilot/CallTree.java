package io.github.feignpilot;

import com.intellij.openapi.progress.ProgressManager;
import com.intellij.psi.*;
import com.intellij.psi.search.GlobalSearchScope;
import java.util.*;
import java.util.function.Function;

final class CallTree {
    static final int MAX_DEPTH = 16, MAX_NODES = 250;

    record Node(String label, SmartPsiElementPointer<? extends PsiElement> pointer, List<Node> children) {
        @Override public String toString() { return label; }

        static Node of(PsiMethod method, String label, List<Node> children) {
            return new Node(label, SmartPointerManager.createPointer(method), List.copyOf(children));
        }

        String export(boolean mermaid) {
            var out = new StringBuilder(mermaid ? "flowchart TD\n" : "");
            write(out, mermaid, 0, -1, 0);
            return out.toString();
        }

        private int write(StringBuilder out, boolean mermaid, int depth, int parent, int id) {
            if (mermaid) {
                out.append("  n").append(id).append("[\"");
                label.codePoints().forEach(c -> {
                    if (Character.isLetterOrDigit(c) || " ._/-()".indexOf(c) >= 0) out.appendCodePoint(c);
                    else out.append('#').append(c).append(';');
                });
                out.append("\"]\n");
                if (parent >= 0) out.append("  n").append(parent).append(" --> n").append(id).append('\n');
            } else out.append("  ".repeat(depth)).append(label).append('\n');
            int next = id + 1;
            for (var child : children) next = child.write(out, mermaid, depth + 1, id, next);
            return next;
        }
    }

    static Node trace(PsiMethod root) {
        var project = root.getProject();
        var navigator = new ServiceNavigator(project);
        var scope = GlobalSearchScope.projectScope(project);
        return trace(root, navigator::direct, routes -> RouteIndex.get(project).targets(routes).stream()
                .map(navigator::methodAt).filter(Objects::nonNull).toList(),
                method -> {
                    var file = method.getContainingFile().getVirtualFile();
                    return file != null && scope.contains(file);
                });
    }

    static Node trace(PsiMethod root, Function<PsiMethod, List<PsiMethod>> implementations,
                      Function<List<Route>, List<PsiMethod>> controllers,
                      java.util.function.Predicate<PsiMethod> inProject) {
        return new CallTree(method -> {
            var next = new LinkedHashSet<PsiMethod>();
            var routes = Mappings.read(method);
            if (!routes.isEmpty() && routes.getFirst().client()) {
                next.addAll(controllers.apply(routes));
            }
            next.addAll(implementations.apply(method));
            ServiceCalls.visit(method, call -> {
                ProgressManager.checkCanceled();
                var target = call.resolveMethod();
                if (target == null || target.isConstructor()) return;
                if (inProject.test(target)) next.add(target);
            });
            return List.copyOf(next);
        }).walk(root);
    }

    private final Function<PsiMethod, List<PsiMethod>> edges;
    private final Map<PsiMethod, List<PsiMethod>> cache = new HashMap<>();
    private final Set<PsiMethod> path = new HashSet<>();
    private int remaining = MAX_NODES;
    private boolean truncated;

    CallTree(Function<PsiMethod, List<PsiMethod>> edges) { this.edges = edges; }

    Node walk(PsiMethod method) {
        ProgressManager.checkCanceled();
        remaining--;
        String label = ServiceNavigator.display(method, true);
        var routes = Mappings.read(method);
        if (!routes.isEmpty()) {
            var r = routes.getFirst();
            label = (r.client() ? "Feign  " : "Controller  ") + label + "    " + r.verb() + " " + r.path();
        }
        if (path.contains(method)) return Node.of(method, label + "  ↩ 循环调用", List.of());
        if (path.size() >= MAX_DEPTH) return Node.of(method, label + "  · 已达深度上限", List.of());
        path.add(method);
        List<Node> children = new ArrayList<>();
        for (var next : cache.computeIfAbsent(method, edges)) {
            if (remaining <= 0) {
                if (!truncated) children.add(new Node("已达 " + MAX_NODES + " 个节点，剩余分支已省略", null, List.of()));
                truncated = true;
                break;
            }
            children.add(walk(next));
        }
        path.remove(method);
        return Node.of(method, label, children);
    }
}
