package io.github.feignpilot;

import com.intellij.core.JavaCoreApplicationEnvironment;
import com.intellij.core.JavaCoreProjectEnvironment;
import com.intellij.ide.highlighter.JavaFileType;
import com.intellij.openapi.util.Disposer;
import com.intellij.psi.*;
import java.util.*;

public class PsiTest {
    public static void main(String[] args) {
        var disposable = Disposer.newDisposable();
        try {
            var app = new JavaCoreApplicationEnvironment(disposable);
            com.intellij.core.CoreApplicationEnvironment.registerExtensionPoint(
                    app.getApplication().getExtensionArea(), com.intellij.psi.augment.PsiAugmentProvider.EP_NAME,
                    com.intellij.psi.augment.PsiAugmentProvider.class);
            var project = new JavaCoreProjectEnvironment(disposable, app).getProject();
            var file = (PsiJavaFile) PsiFileFactory.getInstance(project).createFileFromText(
                    "Demo.java", JavaFileType.INSTANCE, """
                    package demo;
                    @FeignClient(name="users", path="/api")
                    interface Users {
                        @GetMapping({"/users/{id}", "/v2/{id}"})
                        String find(@RequestParam("page") int page);
                    }
                    @RestController @RequestMapping("/api/users")
                    class Controller {
                        @RequestMapping(path="/{key}", method={RequestMethod.GET, RequestMethod.POST})
                        String lookup(@RequestBody String data) { return data; }
                        void unrelated() {}
                    }
                    """, 0, true);
            List<Route> routes = new ArrayList<>();
            for (var type : file.getClasses()) for (var m : type.getMethods()) routes.addAll(Mappings.read(m));
            var catalog = new Route.Catalog(routes);
            if (!Route.copyPaths(routes.subList(0, 2)).equals(List.of("/api/users/{id}", "/api/v2/{id}"))
                    || !Route.copyPaths(routes.subList(2, 4)).equals(List.of("/api/users/{key}")))
                throw new AssertionError("Unexpected copy menu paths: " + routes);
            if (routes.size() != 4 || !routes.getFirst().query().equals("?page={{page}}")
                    || !routes.getLast().body() || !catalog.targets(List.of(routes.getFirst())).equals(List.of(routes.get(2)))
                    || !catalog.targets(List.of(routes.get(2))).equals(List.of(routes.getFirst())))
                throw new AssertionError(routes);
            com.intellij.core.CoreApplicationEnvironment.registerExtensionPoint(
                    project.getExtensionArea(), "com.intellij.java.elementFinder", PsiElementFinder.class);
            com.intellij.core.CoreApplicationEnvironment.registerExtensionPoint(
                    app.getApplication().getExtensionArea(), "com.intellij.javaModuleSystem", JavaModuleSystem.class);
            app.registerApplicationService(com.intellij.psi.util.JavaClassSupers.class,
                    new com.intellij.psi.impl.JavaClassSupersImpl());
            var business = (PsiJavaFile) PsiFileFactory.getInstance(project).createFileFromText(
                    "Business.java", JavaFileType.INSTANCE, """
                    @FeignClient(fallback = LocalBackup.class) interface Api { int find(int id); }
                    class UserServerImpl implements Api {
                        public int find(int id) { return id; }
                    }
                    class UserFallback implements Api {
                        public int find(int id) { return -1; }
                    }
                    interface UserService { int load(int key); }
                    @Service class LocalUsers implements UserService {
                        public int load(long key) { return 0; }
                        public int load(int key) { return key; }
                    }
                    class OrderController {
                        UserService users;
                        UserService orders;
                        int lookup(int id) {
                            Runnable callback = () -> users.ignore();
                            return users.load(id) + orders.load(id);
                        }
                    }
                    class LocalBackup implements Api {
                        public int find(int id) { return 0; }
                    }
                    """, 0, true);
            var types = business.getClasses();
            if (!ServiceCalls.server(types[1]) || ServiceCalls.server(types[2])
                    || !ServiceCalls.declaredFallback(types[0], types[6]) || ServiceCalls.declaredFallback(types[0], types[1])
                    || !ServiceCalls.service(types[3]) || !ServiceCalls.service(types[4]))
                throw new AssertionError("Implementation filtering failed");
            var calls = new ArrayList<PsiMethodCallExpression>();
            ServiceCalls.visit(types[5].getMethods()[0], calls::add);
            if (!calls.stream().map(PsiElement::getText).toList().equals(List.of("users.load(id)", "orders.load(id)")))
                throw new AssertionError(calls);
            var declaration = calls.getFirst().resolveMethod();
            if (declaration != types[3].getMethods()[0]) throw new AssertionError("Service declaration");
            if (ServiceCalls.implementation(types[4], declaration)
                    != types[4].getMethods()[1]) throw new AssertionError("Wrong overload");
            if (ServiceCalls.implementation(types[1], types[0].getMethods()[0])
                    != types[1].getMethods()[0]) throw new AssertionError("Server implementation");
            System.out.println("Java PSI routing and implementation checks passed");
        } finally {
            Disposer.dispose(disposable);
        }
    }
}
