package io.github.feignpilot;

import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.ui.popup.JBPopupFactory;
import com.intellij.psi.*;
import com.intellij.psi.search.GlobalSearchScope;
import com.intellij.psi.search.searches.ReferencesSearch;
import com.intellij.psi.util.PsiTreeUtil;
import java.util.*;

final class FeignCallers {
    record Site(String label, SmartPsiElementPointer<PsiElement> pointer) {
        @Override public String toString() { return label; }

        void open() {
            var element = pointer.getElement();
            if (element != null) new com.intellij.openapi.fileEditor.OpenFileDescriptor(
                    element.getProject(), element.getContainingFile().getVirtualFile(), element.getTextOffset()).navigate(true);
        }
    }

    static void show(PsiMethod method) {
        var project = method.getProject();
        var pointer = SmartPointerManager.createPointer(method);
        RouteIndex.run(project, () -> {
            var current = pointer.getElement();
            if (current == null) return List.<Site>of();
            return find(current);
        }, sites -> {
            if (sites.isEmpty()) {
                Messages.showInfoMessage(project, "当前项目没有找到该 Feign 方法的 Java 调用方。", "FeignPilot");
                return;
            }
            JBPopupFactory.getInstance().createPopupChooserBuilder(sites)
                    .setTitle("FeignPilot · Feign 调用方（" + sites.size() + " 处）")
                    .setItemChosenCallback(Site::open).createPopup().showInFocusCenter();
        }, () -> Messages.showErrorDialog(project, "调用方查询失败，请查看 idea.log。", "FeignPilot"));
    }

    static List<Site> find(PsiMethod current) {
        var project = current.getProject();
        Map<String, Site> sites = new java.util.concurrent.ConcurrentHashMap<>();
        ReferencesSearch.search(current, GlobalSearchScope.projectScope(project)).forEach((PsiReference ref) -> {
            ProgressManager.checkCanceled();
            var element = ref.getElement();
            var name = callName(element, current);
            if (name == null) return true;
            var file = name.getContainingFile();
            if (file.getVirtualFile() == null) return true;
            var caller = PsiTreeUtil.getParentOfType(name, PsiMethod.class);
            var type = PsiTreeUtil.getParentOfType(name, PsiClass.class);
            var document = file.getViewProvider().getDocument();
            int offset = name.getTextOffset();
            String location = document == null ? "@" + offset : ":" + (document.getLineNumber(offset) + 1);
            String label = (type == null ? file.getName() : Objects.toString(type.getQualifiedName(), file.getName()))
                    + (caller == null ? "" : "." + caller.getName() + "()") + "   " + file.getName() + location;
            sites.putIfAbsent(file.getVirtualFile().getUrl() + "#" + offset,
                    new Site(label, SmartPointerManager.createPointer(name)));
            return true;
        });
        return sites.values().stream().sorted(Comparator.comparing(Site::label)).toList();
    }

    static PsiElement callName(PsiElement element, PsiMethod method) {
        if (!(element instanceof PsiReferenceExpression ref)) return null;
        if (!(ref instanceof PsiMethodReferenceExpression)
                && (!(ref.getParent() instanceof PsiMethodCallExpression call) || call.getMethodExpression() != ref))
            return null;
        return ref.isReferenceTo(method) ? ref.getReferenceNameElement() : null;
    }
}
