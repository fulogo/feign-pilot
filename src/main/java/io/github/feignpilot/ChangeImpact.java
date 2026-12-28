package io.github.feignpilot;

import com.intellij.openapi.components.Service;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.psi.*;
import io.github.feignpilot.CallTree.Node;
import java.util.*;
import java.util.function.Function;

/** Only the last ten explicitly captured endpoints live in this project session. */
@Service(Service.Level.PROJECT)
public final class ChangeImpact {
    private final List<Node> snapshots = new ArrayList<>();

    synchronized void remember(Node current) {
        var element = current.pointer().getElement();
        if (element == null) return;
        snapshots.removeIf(old -> old.pointer().getElement() == null || element.equals(old.pointer().getElement()));
        snapshots.add(current);
        if (snapshots.size() > 10) snapshots.remove(0);
    }

    private synchronized Node previous(PsiMethod method) {
        return snapshots.stream().filter(n -> method.equals(n.pointer().getElement())).findFirst().orElse(null);
    }

    static Node report(PsiMethod method, boolean capture) {
        var project = method.getProject();
        var comparisons = ContractCheck.inspect(method, RouteIndex.get(project), new ServiceNavigator(project)::methodAt);
        var current = snapshot(method, comparisons, FeignCallers::find);
        if (capture) return current;
        var before = project.getService(ChangeImpact.class).previous(method);
        return impact(current, before);
    }

    static Node snapshot(PsiMethod method, List<ContractCheck.Comparison> comparisons,
                         Function<PsiMethod, List<FeignCallers.Site>> find) {
        var branches = new ArrayList<Node>();
        var routes = Mappings.read(method).stream().map(r -> r.verb() + " " + r.path()).distinct().sorted().toList();
        String signature = ServiceNavigator.display(method, false) + " → "
                + (method.getReturnType() == null ? "" : method.getReturnType().getCanonicalText());
        branches.add(Node.of(method, String.join(" / ", routes), List.of()));
        branches.add(Node.of(method, "参数绑定 " + ContractCheck.parameters(method), List.of()));
        branches.add(callers(method, find.apply(method)));
        Map<PsiMethod,Set<String>> issues = new LinkedHashMap<>();
        Map<PsiMethod,Set<String>> endpoints = new LinkedHashMap<>();
        for (var c : comparisons) {
            issues.computeIfAbsent(c.method(), k -> new LinkedHashSet<>()).addAll(c.differences());
            var target = c.target();
            endpoints.computeIfAbsent(c.method(), k -> new LinkedHashSet<>())
                    .add(target.verb() + " " + target.path() + "  " + target.display());
        }
        for (var entry : endpoints.entrySet()) {
            ProgressManager.checkCanceled();
            var other = entry.getKey();
            var children = new ArrayList<Node>();
            for (var detail : issues.get(other))
                children.add(Node.of(other, "差异 · " + detail, List.of()));
            children.add(callers(other, find.apply(other)));
            String label = issues.get(other).isEmpty() ? "关联候选 · " : "需核对 · ";
            branches.add(Node.of(other, label + String.join(" / ", entry.getValue()), children));
        }
        if (endpoints.isEmpty()) branches.add(new Node("未找到同路径对端", null, List.of()));
        return Node.of(method, signature, branches);
    }

    private static Node callers(PsiMethod method, List<FeignCallers.Site> sites) {
        var children = sites.stream().map(site -> new Node(site.label(), site.pointer(), List.of())).toList();
        return Node.of(method, "Java 直接调用与方法引用 · " + sites.size() + " 处", children);
    }

    static Node impact(Node current, Node before) {
        if (before == null) return new Node("当前影响范围（未记录快照） · " + current.label(),
                current.pointer(), current.children());
        var changes = new ArrayList<Node>();
        for (var old : before.children().stream().skip(3).toList()) {
            if (old.pointer() != null && current.children().stream().skip(3)
                    .noneMatch(n -> old.pointer().equals(n.pointer())))
                changes.add(new Node("不再匹配 · " + old.label(), old.pointer(), old.children()));
        }
        boolean changed = !before.label().equals(current.label())
                || !before.children().get(0).label().equals(current.children().get(0).label())
                || !before.children().get(1).label().equals(current.children().get(1).label());
        changes.add(new Node("当前 · " + current.label(), current.pointer(), current.children()));
        changes.add(new Node("快照 · " + before.label(), before.pointer(), before.children()));
        return new Node(changed ? "接口签名、路径或绑定已变化" : "签名、路径和已检查绑定未变化",
                current.pointer(), changes);
    }
}
