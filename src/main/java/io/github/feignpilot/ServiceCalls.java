package io.github.feignpilot;

import com.intellij.psi.*;
import com.intellij.psi.util.MethodSignatureUtil;
import java.util.*;
import java.util.function.Consumer;

final class ServiceCalls {
    // Inspect the handler itself, without following nested callbacks or local classes.
    static void visit(PsiMethod handler, Consumer<PsiMethodCallExpression> consumer) {
        var body = handler.getBody();
        if (body == null) return;
        body.accept(new JavaRecursiveElementWalkingVisitor() {
            @Override public void visitClass(PsiClass type) {}
            @Override public void visitLambdaExpression(PsiLambdaExpression lambda) {}
            @Override public void visitMethodCallExpression(PsiMethodCallExpression call) {
                consumer.accept(call);
                super.visitMethodCallExpression(call);
            }
        });
    }

    static boolean service(PsiClass type) {
        String name = Objects.toString(type.getName(), "");
        return Mappings.find(type, "Service") != null || name.endsWith("Service")
                || name.endsWith("ServiceImpl") || name.endsWith("Manager") || name.endsWith("Facade");
    }

    static PsiMethod implementation(PsiClass type, PsiMethod declaration) {
        return MethodSignatureUtil.findMethodBySuperMethod(type, declaration, true);
    }

    static boolean declaredFallback(PsiClass client, PsiClass candidate) {
        var annotation = Mappings.find(client, "FeignClient");
        if (annotation == null) return false;
        var value = annotation.findDeclaredAttributeValue("fallback");
        return value instanceof PsiClassObjectAccessExpression literal
                && literal.getOperand().getType() instanceof PsiClassType type
                && candidate.isEquivalentTo(type.resolve());
    }

    static boolean server(PsiClass type) {
        String name = Objects.toString(type.getName(), "").toLowerCase(Locale.ROOT);
        return !type.isInterface() && !type.hasModifierProperty(PsiModifier.ABSTRACT)
                && !name.contains("fallback") && !name.contains("mock") && !(type instanceof PsiAnonymousClass);
    }
}
