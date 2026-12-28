package io.github.feignpilot;

import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFileManager;
import com.intellij.psi.*;
import com.intellij.psi.search.GlobalSearchScope;
import com.intellij.psi.search.searches.ClassInheritorsSearch;
import com.intellij.psi.util.PsiTreeUtil;
import java.util.*;

final class ServiceNavigator {
    enum Mode { ENDPOINT, IMPLEMENTATION, CHAIN }

    record Availability(boolean implementation, boolean chain) {}

    Availability availability(PsiMethod source) {
        // Resolve one level once for both menu items. A controller alone is not a chain.
        var steps = find(source, Mode.CHAIN);
        return new Availability(!primary.isEmpty() || !secondary.isEmpty(),
                steps.stream().anyMatch(step -> !source.equals(step.pointer().getElement())));
    }

    record Choice(String label, SmartPsiElementPointer<PsiMethod> pointer) {
        @Override public String toString() { return label; }
        void open() {
            var method = pointer.getElement();
            if (method != null && method.canNavigate()) method.navigate(true);
        }
    }

    private final Project project;
    private final GlobalSearchScope scope;
    private final Map<PsiClass, List<PsiClass>> subclasses = new HashMap<>();

    ServiceNavigator(Project project) {
        this.project = project;
        scope = GlobalSearchScope.projectScope(project);
    }

    // One search per interface in the current highlighting batch or navigation request.
    private List<PsiClass> implementations(PsiClass type) {
        return subclasses.computeIfAbsent(type, key -> ClassInheritorsSearch.search(key, scope, true)
                .findAll().stream().filter(ServiceCalls::server)
                .filter(candidate -> !ServiceCalls.declaredFallback(key, candidate)).toList());
    }

    List<PsiMethod> direct(PsiMethod method) {
        var owner = method.getContainingClass();
        if (owner == null || !owner.isInterface()) return List.of();
        List<PsiMethod> results = new ArrayList<>();
        for (var type : implementations(owner)) {
            ProgressManager.checkCanceled();
            var impl = ServiceCalls.implementation(type, method);
            if (impl != null && impl != method && concrete(impl)) results.add(impl);
        }
        return results;
    }

    private boolean concrete(PsiMethod method) {
        var file = method.getContainingFile().getVirtualFile();
        return file != null && scope.contains(file) && !method.hasModifierProperty(PsiModifier.ABSTRACT);
    }

    PsiMethod methodAt(Route route) {
        var file = VirtualFileManager.getInstance().findFileByUrl(route.file());
        var psi = file == null ? null : PsiManager.getInstance(project).findFile(file);
        if (psi == null) return null;
        var method = PsiTreeUtil.getParentOfType(psi.findElementAt(route.offset()), PsiMethod.class);
        return method != null && method.getName().equals(route.method()) ? method : null;
    }

    private static String display(PsiMethod method) {
        return display(method, false);
    }

    static String display(PsiMethod method, boolean compact) {
        var owner = method.getContainingClass();
        String type = owner == null ? "" : Objects.toString(owner.getQualifiedName(), owner.getName());
        if (compact && owner != null) type = owner.getName();
        var parameters = new StringJoiner(", ", "(", ")");
        for (var p : method.getParameterList().getParameters()) parameters.add(p.getType().getPresentableText());
        return type + "." + method.getName() + parameters;
    }

    private final Map<PsiMethod, String> primary = new LinkedHashMap<>();
    private final Map<PsiMethod, String> secondary = new LinkedHashMap<>();
    private final Map<String, PsiMethod> chain = new LinkedHashMap<>();

    private void recordStep(String path, PsiMethod method) {
        var previous = chain.putIfAbsent(path, method);
        if (previous != null && !previous.equals(method)) {
            chain.put(path + "  [" + display(method) + "]", method);
        }
    }

    List<Choice> find(PsiMethod source, Mode mode) {
        var routes = Mappings.read(source);
        if (routes.isEmpty()) return List.of();
        boolean client = routes.getFirst().client();
        var endpoints = new LinkedHashSet<PsiMethod>();
        Map<PsiMethod, String> services = new HashMap<>();
        if (client || mode == Mode.ENDPOINT) {
            for (var route : RouteIndex.get(project).targets(routes)) {
                var target = methodAt(route);
                if (target != null) {
                    endpoints.add(target);
                    if (!route.service().isBlank()) services.put(target, "[" + route.service() + "] ");
                }
            }
        } else endpoints.add(source);

        if (mode == Mode.ENDPOINT) {
            if (client && endpoints.isEmpty()) endpoints.addAll(direct(source));
            return endpoints.stream().map(m -> choice(services.getOrDefault(m, "") + display(m), m)).toList();
        }

        String start = display(source, true);
        Set<PsiMethod> servers = client ? new LinkedHashSet<>(direct(source)) : Set.of();
        endpoints.addAll(servers);
        for (var handler : endpoints) {
            ProgressManager.checkCanceled();
            String path = client ? start + " → " + display(handler, true) : start;
            recordStep(path, handler);
            if (servers.contains(handler)) {
                primary.put(handler, display(handler));
                if (mode == Mode.IMPLEMENTATION) continue;
            }
            ServiceCalls.visit(handler, call -> inspect(call, handler, path));
        }
        if (mode == Mode.CHAIN) {
            return chain.entrySet().stream().map(e -> choice(e.getKey(), e.getValue())).toList();
        }
        return (primary.isEmpty() ? secondary : primary).entrySet().stream()
                .map(e -> choice(e.getValue(), e.getKey())).toList();
    }

    private static Choice choice(String label, PsiMethod method) {
        return new Choice(label, SmartPointerManager.createPointer(method));
    }

    private void inspect(PsiMethodCallExpression call, PsiMethod handler, String path) {
        ProgressManager.checkCanceled();
        var qualifier = call.getMethodExpression().getQualifierExpression();
        if (!(qualifier instanceof PsiReferenceExpression ref) || !(ref.resolve() instanceof PsiVariable variable)
                || !(variable.getType() instanceof PsiClassType type)) return;
        var receiver = type.resolve();
        if (receiver == null || Mappings.find(receiver, "FeignClient") != null) return;
        var file = receiver.getContainingFile().getVirtualFile();
        if (file == null || !scope.contains(file)) return;
        var declared = call.resolveMethod();
        if (declared == null || declared.hasModifierProperty(PsiModifier.STATIC) || declared == handler) return;
        String step = path + " → " + display(declared, true);
        recordStep(step, declared);
        if (concrete(declared) && !receiver.isInterface() && !receiver.hasModifierProperty(PsiModifier.ABSTRACT)) {
            add(receiver, declared, step);
            return;
        }
        for (var impl : implementations(receiver)) {
            ProgressManager.checkCanceled();
            var target = ServiceCalls.implementation(impl, declared);
            if (target == null || !concrete(target)) continue;
            add(receiver, target, target.equals(declared) ? step : step + " → " + display(target, true));
        }
    }

    private void add(PsiClass receiver, PsiMethod method, String path) {
        recordStep(path, method);
        var owner = method.getContainingClass();
        if (owner == null) return;
        if (ServiceCalls.service(receiver) || ServiceCalls.service(owner)) primary.put(method, display(method));
        else if (receiver.isInterface()) secondary.put(method, display(method));
    }
}
