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
    private static final Logger LOG = Logger.getInstance(RouteIndex.class);
    private static final Key<CachedValue<Route.Catalog>> CACHE = Key.create("FeignPilot.routes");

    static Route.Catalog get(Project project) {
        return CachedValuesManager.getManager(project).getCachedValue(project, CACHE,
                () -> CachedValueProvider.Result.create(scan(project), PsiModificationTracker.MODIFICATION_COUNT,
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
        for (var file : files) {
            try {
                for (var c : file.getClasses()) collect(c, routes);
            } catch (java.util.concurrent.CancellationException cancel) {
                throw cancel;
            } catch (RuntimeException ex) {
                if (++skipped == 1) LOG.warn("FeignPilot failed to parse " + file.getName(), ex);
            }
        }
        return new Route.Catalog(routes, skipped);
    }

    private static void collect(PsiClass c, List<Route> routes) {
        ProgressManager.checkCanceled();
        if (Mappings.role(c) != null) for (var m : c.getMethods()) {
            ProgressManager.checkCanceled();
            routes.addAll(Mappings.read(m));
        }
        for (var inner : c.getInnerClasses()) collect(inner, routes);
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
