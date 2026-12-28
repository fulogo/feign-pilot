package io.github.feignpilot;

import com.intellij.codeInsight.daemon.DaemonCodeAnalyzer;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.*;
import com.intellij.openapi.components.Service;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.roots.ProjectRootModificationTracker;
import com.intellij.openapi.util.Key;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.*;
import com.intellij.psi.util.*;
import com.intellij.util.concurrency.AppExecutorUtil;
import java.util.*;
import java.util.concurrent.CancellationException;

/** One background lookup at a time per project, even for split editors. */
@Service(Service.Level.PROJECT)
public final class MarkerLoader implements Disposable {
    private static final Key<CachedValue<Set<Integer>>> DIRECT = Key.create("FeignPilot.directMethods");
    private static final Key<CachedValue<Map<Integer,List<String>>>> ISSUES = Key.create("FeignPilot.issues");
    private final Project project;
    private final Set<VirtualFile> pending = new LinkedHashSet<>();

    public MarkerLoader(Project project) { this.project = project; }

    static GutterPlan plan(PsiMethod method, List<Route> routes, GutterPlan.Style style, boolean business) {
        var project = method.getProject();
        var file = method.getContainingFile();
        var catalog = RouteIndex.ready(project);
        boolean mapped = catalog != null && catalog.hasTarget(routes);
        boolean needsDirect = !mapped && business && routes.getFirst().client();
        var cached = needsDirect ? file.getUserData(DIRECT) : null;
        var direct = cached == null ? null : cached.getUpToDateOrNull();
        if (catalog == null || (needsDirect && direct == null)) {
            project.getService(MarkerLoader.class).request(file.getVirtualFile());
            // Don't imply that we know the direction before matching finishes.
            return GutterPlan.loading(routes, style);
        }
        var plan = GutterPlan.create(routes, mapped, direct != null && direct.get().contains(method.getTextOffset()),
                style, business);
        if (plan == null) return null;
        if (Feature.PREVIEW.enabled()) plan = plan.preview(catalog);
        if (!PilotSettings.strict()) return plan;
        var diagnostics = file.getUserData(ISSUES);
        var available = diagnostics == null ? null : diagnostics.getUpToDateOrNull();
        if (available == null) {
            project.getService(MarkerLoader.class).request(file.getVirtualFile());
            return plan;
        }
        return plan.warn(available.get().getOrDefault(method.getTextOffset(), List.of()));
    }

    private synchronized void request(VirtualFile file) {
        if (pending.add(file) && pending.size() == 1) start();
    }

    private void start() {
        ReadAction.nonBlocking(() -> {
            RouteIndex.get(project);
            List<VirtualFile> batch;
            synchronized (this) { batch = List.copyOf(pending); }
            for (var file : batch) {
                if (!file.isValid() || !(PsiManager.getInstance(project).findFile(file) instanceof PsiJavaFile java)) continue;
                if (PilotSettings.business()) prepareDirect(java);
                if (PilotSettings.strict()) prepareChecks(java);
            }
            return batch;
        }).inSmartMode(project).withDocumentsCommitted(project).expireWith(this)
                .finishOnUiThread(ModalityState.defaultModalityState(), this::refresh)
                .submit(AppExecutorUtil.getAppExecutorService()).onError(error -> {
                    synchronized (this) { pending.clear(); }
                    if (!(error instanceof CancellationException))
                        Logger.getInstance(MarkerLoader.class).warn("Unable to prepare endpoint markers", error);
                });
    }

    private void prepareChecks(PsiJavaFile file) {
        CachedValuesManager.getManager(project).getCachedValue(file, ISSUES, () -> {
            var catalog = RouteIndex.get(project);
            var navigator = new ServiceNavigator(project);
            Map<Integer,List<String>> issues = new HashMap<>();
            for (var source : RouteIndex.fileRoutes(file, Feature.PREVIEW.enabled() || Feature.SEARCH.enabled(), Feature.PREVIEW.enabled() || Feature.RANK.enabled())) {
                com.intellij.openapi.progress.ProgressManager.checkCanceled();
                if (issues.containsKey(source.offset())) continue;
                var method = navigator.methodAt(source);
                if (method != null) issues.put(source.offset(), ContractCheck.warnings(
                        ContractCheck.inspect(method, catalog, navigator::methodAt)));
            }
            return CachedValueProvider.Result.create(Map.copyOf(issues), PsiModificationTracker.MODIFICATION_COUNT,
                    ProjectRootModificationTracker.getInstance(project));
        }, false);
    }

    private void prepareDirect(PsiJavaFile file) {
        CachedValuesManager.getManager(project).getCachedValue(file, DIRECT, () -> {
            var catalog = RouteIndex.get(project);
            var navigator = new ServiceNavigator(project);
            Set<Integer> offsets = new HashSet<>();
            for (var type : file.getClasses()) collect(type, catalog, navigator, offsets);
            return CachedValueProvider.Result.create(Set.copyOf(offsets), PsiModificationTracker.MODIFICATION_COUNT,
                    ProjectRootModificationTracker.getInstance(project));
        }, false);
    }

    private static void collect(PsiClass type, Route.Catalog catalog, ServiceNavigator navigator, Set<Integer> offsets) {
        if (type.isInterface() && Mappings.find(type, "FeignClient") != null) {
            for (var method : type.getMethods()) {
                com.intellij.openapi.progress.ProgressManager.checkCanceled();
                var routes = Mappings.marker(method, false);
                if (!routes.isEmpty() && !catalog.hasTarget(routes) && !navigator.direct(method).isEmpty())
                    offsets.add(method.getTextOffset());
            }
        }
        for (var nested : type.getInnerClasses()) collect(nested, catalog, navigator, offsets);
    }

    private void refresh(List<VirtualFile> batch) {
        synchronized (this) {
            pending.removeAll(batch);
            if (!pending.isEmpty()) start();
        }
        var editors = FileEditorManager.getInstance(project);
        for (var file : batch) {
            if (!file.isValid() || !editors.isFileOpen(file)) continue;
            var psi = PsiManager.getInstance(project).findFile(file);
            if (psi != null) DaemonCodeAnalyzer.getInstance(project).restart(psi, "FeignPilot routes ready");
        }
    }

    private final Set<VirtualFile> services = new LinkedHashSet<>();

    synchronized void requestService(VirtualFile file) {
        if (services.add(file) && services.size() == 1) startService(file);
    }

    // Separate queue: a large service must never delay ordinary HTTP markers.
    private void startService(VirtualFile file) {
        ReadAction.nonBlocking(() -> {
            if (PilotSettings.reverse() && file.isValid()
                    && PsiManager.getInstance(project).findFile(file) instanceof PsiJavaFile java)
                ReverseIndex.get(java);
            return file;
        }).inSmartMode(project).withDocumentsCommitted(project).expireWith(this)
                .finishOnUiThread(ModalityState.defaultModalityState(), ready -> {
                    nextService(ready);
                    if (!ready.isValid() || !FileEditorManager.getInstance(project).isFileOpen(ready)) return;
                    var psi = PsiManager.getInstance(project).findFile(ready);
                    if (psi != null) DaemonCodeAnalyzer.getInstance(project).restart(psi, "FeignPilot callers ready");
                }).submit(AppExecutorUtil.getAppExecutorService()).onError(error -> {
                    nextService(file);
                    if (!(error instanceof CancellationException))
                        Logger.getInstance(MarkerLoader.class).warn("Unable to find controller callers", error);
                });
    }

    private synchronized void nextService(VirtualFile file) {
        services.remove(file);
        if (!services.isEmpty() && !project.isDisposed()) startService(services.iterator().next());
    }

    @Override public synchronized void dispose() {
        pending.clear();
        services.clear();
    }
}
