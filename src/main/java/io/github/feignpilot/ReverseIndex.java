package io.github.feignpilot;

import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.roots.ProjectRootModificationTracker;
import com.intellij.openapi.util.Key;
import com.intellij.openapi.vfs.*;
import com.intellij.psi.*;
import com.intellij.psi.search.*;
import com.intellij.psi.util.*;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/** Resolve only matching call names in mapped controllers, once per requested service file. */
final class ReverseIndex {
    private static final Key<CachedValue<Map<Integer, Links>>> CACHE = Key.create("FeignPilot.callers");
    private static final Key<CachedValue<GlobalSearchScope>> SCOPE = Key.create("FeignPilot.controllers");

    record Links(String service, List<Route> controllers, List<Route> clients) {
        String tooltip() {
            var paths = controllers.stream().map(r -> r.verb() + " " + r.path()).distinct().toList();
            return "FeignPilot · " + controllers.size() + " 个入口 · " + String.join("，", paths.stream().limit(3).toList())
                    + (paths.size() > 3 ? " …" : "") + " · 左键跳转 Controller，Shift + 左键复制路径";
        }
    }

    static boolean eligible(PsiMethod method) {
        if (method.isConstructor() || method.hasModifierProperty(PsiModifier.STATIC)
                || method.hasModifierProperty(PsiModifier.PRIVATE)) return false;
        var type = method.getContainingClass();
        return type != null && type.getQualifiedName() != null && Mappings.role(type) == null
                && ServiceCalls.service(type);
    }

    static Map<Integer, Links> ready(PsiJavaFile file) {
        var cache = file.getUserData(CACHE);
        var current = cache == null ? null : cache.getUpToDateOrNull();
        return current == null ? null : current.get();
    }

    static Map<Integer, Links> get(PsiJavaFile file) {
        var project = file.getProject();
        return CachedValuesManager.getManager(project).getCachedValue(file, CACHE, () ->
                CachedValueProvider.Result.create(build(file), RouteIndex.SETTINGS, PsiModificationTracker.MODIFICATION_COUNT,
                        ProjectRootModificationTracker.getInstance(project)), false);
    }

    private static GlobalSearchScope controllers(Project project) {
        return CachedValuesManager.getManager(project).getCachedValue(project, SCOPE, () -> {
            Set<String> urls = new HashSet<>();
            for (var route : RouteIndex.get(project).all) if (!route.client()) urls.add(route.file());
            var vfs = VirtualFileManager.getInstance();
            var files = urls.stream().map(vfs::findFileByUrl).filter(Objects::nonNull).toList();
            return CachedValueProvider.Result.create(GlobalSearchScope.filesScope(project, files),
                    PsiModificationTracker.MODIFICATION_COUNT, ProjectRootModificationTracker.getInstance(project));
        }, false);
    }

    private final Map<String, List<PsiMethod>> methods = new HashMap<>();
    private final Map<PsiMethod, Set<Route>> callers = new LinkedHashMap<>();

    private static Map<Integer, Links> build(PsiJavaFile file) {
        var index = new ReverseIndex(file);
        if (index.methods.isEmpty()) return Map.of();
        var project = file.getProject();
        var scope = controllers(project);
        var helper = PsiSearchHelper.getInstance(project);
        Set<PsiJavaFile> candidates = ConcurrentHashMap.newKeySet();
        for (var name : index.methods.keySet()) {
            ProgressManager.checkCanceled();
            helper.processAllFilesWithWord(name, scope, candidate -> {
                if (candidate instanceof PsiJavaFile java) candidates.add(java);
                return true;
            }, true);
        }
        for (var candidate : candidates) index.inspect(candidate);
        return index.finish(RouteIndex.get(project));
    }

    ReverseIndex(PsiJavaFile file) {
        for (var type : file.getClasses()) register(type);
    }

    private void register(PsiClass type) {
        for (var method : type.getMethods()) {
            if (eligible(method)) methods.computeIfAbsent(method.getName(), k -> new ArrayList<>()).add(method);
        }
        for (var nested : type.getInnerClasses()) register(nested);
    }

    void inspect(PsiJavaFile file) {
        for (var type : file.getClasses()) inspect(type);
    }

    private void inspect(PsiClass type) {
        ProgressManager.checkCanceled();
        if (Mappings.find(type, "Controller", "RestController") != null) {
            for (var handler : type.getMethods()) {
                if (Mappings.mapping(handler) == null) continue;
                var routes = Mappings.read(handler);
                if (!routes.isEmpty()) ServiceCalls.visit(handler, call -> match(call, routes));
            }
        }
        for (var nested : type.getInnerClasses()) inspect(nested);
    }

    private void match(PsiMethodCallExpression call, List<Route> routes) {
        ProgressManager.checkCanceled();
        var expression = call.getMethodExpression();
        var targets = methods.get(expression.getReferenceName());
        if (targets == null || !(expression.getQualifierExpression() instanceof PsiReferenceExpression ref)
                || !(ref.resolve() instanceof PsiVariable variable)
                || !(variable.getType() instanceof PsiClassType type)) return;
        var receiver = type.resolve();
        if (receiver == null || Mappings.find(receiver, "FeignClient") != null) return;
        var declared = call.resolveMethod();
        if (declared == null || declared.hasModifierProperty(PsiModifier.STATIC)) return;
        for (var target : targets) {
            var owner = target.getContainingClass();
            if (owner == null) continue;
            // Check the static receiver as well as the declaration, so sibling implementations don't leak in.
            boolean match = target.isEquivalentTo(declared);
            if (!match && owner.isInheritor(receiver, true))
                match = target.isEquivalentTo(ServiceCalls.implementation(owner, declared));
            if (!match && receiver.isInheritor(owner, true))
                match = declared.isEquivalentTo(ServiceCalls.implementation(receiver, target));
            if (match) callers.computeIfAbsent(target, k -> new LinkedHashSet<>()).addAll(routes);
        }
    }

    Map<Integer, Links> finish(Route.Catalog catalog) {
        Map<Integer, Links> result = new HashMap<>();
        callers.forEach((method, routes) -> {
            var sorted = routes.stream().sorted(Comparator.comparing(Route::path).thenComparing(Route::verb)
                    .thenComparing(Route::owner).thenComparingInt(Route::offset)).toList();
            String label = method.getContainingClass().getName() + "." + method.getName();
            result.put(method.getTextOffset(), new Links(label, sorted, catalog.targets(sorted)));
        });
        return Map.copyOf(result);
    }
}
