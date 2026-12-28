package io.github.feignpilot;

import com.intellij.openapi.application.*;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.progress.*;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.roots.ProjectRootModificationTracker;
import com.intellij.openapi.util.Key;
import com.intellij.openapi.vfs.VirtualFileManager;
import com.intellij.openapi.fileEditor.OpenFileDescriptor;
import com.intellij.openapi.ui.Messages;
import com.intellij.psi.*;
import com.intellij.psi.search.*;
import com.intellij.psi.util.*;
import com.intellij.util.concurrency.AppExecutorUtil;
import java.util.*;
import java.util.concurrent.Callable;
import java.util.function.Consumer;

final class RouteIndex {
    static final com.intellij.openapi.util.SimpleModificationTracker SETTINGS = new com.intellij.openapi.util.SimpleModificationTracker();
    private static final Logger LOG = Logger.getInstance(RouteIndex.class);
    private static final Key<CachedValue<Route.Catalog>> CACHE = Key.create("FeignPilot.routes");

    // A provider must capture the same arguments on every lookup for a given key.
    private static final List<Key<CachedValue<List<Route>>>> FILE_KEYS = List.of(
            Key.create("FeignPilot.paths"), Key.create("FeignPilot.pathsAndDescriptions"),
            Key.create("FeignPilot.pathsAndServices"), Key.create("FeignPilot.fullRoutes"));

    static Route.Catalog ready(Project project) {
        var cache = project.getUserData(CACHE);
        var current = cache == null ? null : cache.getUpToDateOrNull();
        return current == null ? null : current.get();
    }

    static Route.Catalog get(Project project) {
        return CachedValuesManager.getManager(project).getCachedValue(project, CACHE,
                () -> CachedValueProvider.Result.create(scan(project), SETTINGS, PsiModificationTracker.MODIFICATION_COUNT,
                        ProjectRootModificationTracker.getInstance(project)), false);
    }

    private static Route.Catalog scan(Project project) {
        var scope = GlobalSearchScope.projectScope(project);
        Set<PsiJavaFile> files = java.util.concurrent.ConcurrentHashMap.newKeySet();
        for (String word : List.of("FeignClient", "RestController", "Controller")) {
            PsiSearchHelper.getInstance(project).processAllFilesWithWord(word, scope, file -> {
                ProgressManager.checkCanceled();
                if (file instanceof PsiJavaFile java) files.add(java);
                return true;
            }, true);
        }
        List<Route> routes = new ArrayList<>();
        int skipped = 0;
        boolean preview = Feature.PREVIEW.enabled();
        boolean descriptions = preview || Feature.SEARCH.enabled();
        boolean rank = Feature.RANK.enabled();
        var services = preview || rank ? new ServiceNames() : null;
        for (var file : files) {
            try {
                ProgressManager.checkCanceled();
                var found = fileRoutes(file, descriptions, services != null);
                if (found.isEmpty()) continue;
                String service = services == null ? "" : services.forFile(file.getVirtualFile());
                for (var route : found)
                    routes.add(route.client() || service.isEmpty() ? route : route.withService(service));
            } catch (java.util.concurrent.CancellationException cancel) {
                throw cancel;
            } catch (RuntimeException ex) {
                if (++skipped == 1) LOG.warn("FeignPilot failed to parse " + file.getName(), ex);
            }
        }
        return new Route.Catalog(routes, skipped, rank);
    }

    static List<Route> fileRoutes(PsiJavaFile file) {
        return fileRoutes(file, true, true);
    }

    static List<Route> fileRoutes(PsiJavaFile file, boolean descriptions, boolean services) {
        var key = FILE_KEYS.get((descriptions ? 1 : 0) | (services ? 2 : 0));
        return CachedValuesManager.getManager(file.getProject()).getCachedValue(file, key, () -> {
            var parser = new Mappings(false, descriptions, services);
            List<Route> routes = new ArrayList<>();
            for (var c : file.getClasses()) collect(c, routes, parser);
            // Literal mappings only depend on this file and its location. Constants may live anywhere.
            Object changes = parser.dependsOnConstants() ? PsiModificationTracker.MODIFICATION_COUNT : file;
            return CachedValueProvider.Result.create(List.copyOf(routes), changes, SETTINGS,
                    VirtualFileManager.VFS_STRUCTURE_MODIFICATIONS, ProjectRootModificationTracker.getInstance(file.getProject()));
        }, false);
    }

    private static void collect(PsiClass c, List<Route> routes, Mappings parser) {
        ProgressManager.checkCanceled();
        if (Mappings.role(c) != null) for (var m : c.getMethods()) {
            ProgressManager.checkCanceled();
            routes.addAll(parser.parse(m));
        }
        for (var inner : c.getInnerClasses()) collect(inner, routes, parser);
    }

    static <T> void run(Project project, Callable<T> task, Consumer<T> done, Runnable failed) {
        ReadAction.nonBlocking(task).inSmartMode(project).withDocumentsCommitted(project)
                .expireWith(project).finishOnUiThread(ModalityState.defaultModalityState(), done)
                .submit(AppExecutorUtil.getAppExecutorService()).onError(error -> {
                    if (error instanceof java.util.concurrent.CancellationException) return;
                    LOG.warn("FeignPilot query failed", error);
                    ApplicationManager.getApplication().invokeLater(failed, project.getDisposed());
                });
    }

    static void open(Project project, Route r) {
        var file = VirtualFileManager.getInstance().findFileByUrl(r.file());
        if (file == null) {
            Messages.showInfoMessage(project, "文件已移动，请刷新端点列表。", "FeignPilot");
            return;
        }
        new OpenFileDescriptor(project, file, r.offset()).navigate(true);
    }
}
