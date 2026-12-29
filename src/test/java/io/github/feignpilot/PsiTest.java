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
            var environment = new JavaCoreProjectEnvironment(disposable, app);
            var project = environment.getProject();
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
            if (RouteIndex.ready(project) != null) throw new AssertionError("Cold read built an index");
            var cached = RouteIndex.fileRoutes(file);
            if (!routes.equals(cached) || cached != RouteIndex.fileRoutes(file))
                throw new AssertionError("File route cache was not reused");
            var catalog = new Route.Catalog(routes);
            var mapped = GutterPlan.create(routes.subList(0, 2), catalog.hasTarget(routes.subList(0, 2)),
                    false, GutterPlan.Style.COPY, true);
            if (!"Controller".equals(mapped.target()) || mapped.options(GutterPlan.Format.PATH).size() != 2
                    || !mapped.options(GutterPlan.Format.HTTP).getLast().text()
                    .equals("GET {{baseUrl}}/api/v2/{{id}}?page={{page}}\n"))
                throw new AssertionError("Wrong multi-path copy actions");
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
            project.getExtensionArea().<PsiElementFinder>getExtensionPoint("com.intellij.java.elementFinder")
                    .registerExtension(new com.intellij.psi.impl.PsiElementFinderImpl(project), disposable);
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
            var constants = (PsiJavaFile) PsiFileFactory.getInstance(project).createFileFromText(
                    "Constants.java", JavaFileType.INSTANCE, """
                    @RestController class Constants {
                        @GetMapping({"/literal", "/api" + "/v2"}) void lookup() {}
                    }
                    """, 0, true);
            var method = constants.getClasses()[0].getMethods()[0];
            var reader = new Mappings();
            if (!Mappings.readLiterals(method).isEmpty() || reader.parse(method).size() != 2
                    || !reader.dependsOnConstants()) throw new AssertionError("Constant handling during indexing");
            if (!Mappings.readLiterals(file.getClasses()[0].getMethods()[0]).equals(routes.subList(0, 2)))
                throw new AssertionError("Literal endpoints during indexing");
            var expressionRoutes = RouteIndex.fileRoutes(constants);
            var tracker = com.intellij.psi.util.PsiModificationTracker.getInstance(project);
            var guard = new com.intellij.openapi.application.TransactionGuardImpl();
            app.registerApplicationService(com.intellij.openapi.application.TransactionGuard.class, guard);
            ((com.intellij.psi.impl.PsiModificationTrackerImpl) tracker).incCounter();
            if (RouteIndex.fileRoutes(file) != cached || RouteIndex.fileRoutes(constants) == expressionRoutes)
                throw new AssertionError("Expected only the constant-dependent cache to expire");
            reverse(PsiFileFactory.getInstance(project));
            crossRoot(app, environment);
            var sample = java.nio.file.Path.of("src/test/fixtures/shop/src/main/java/shop/ShopController.java");
            var controller = app.getLocalFileSystem().findFileByPath(sample.toAbsolutePath().toString().replace('\\', '/'));
            if (controller == null || !"order-service".equals(new ServiceNames().forFile(controller)))
                throw new AssertionError("Could not read the controller module service name");
            preview(PsiFileFactory.getInstance(project));
            app.registerApplicationService(com.intellij.pom.java.InternalPersistentJavaLanguageLevelReaderService.class,
                    ignored -> null);
            com.intellij.core.CoreApplicationEnvironment.registerExtensionPoint(
                    app.getApplication().getExtensionArea(), "com.intellij.smartPointer.anchorProvider",
                    com.intellij.psi.impl.smartPointers.SmartPointerAnchorProvider.class);
            com.intellij.core.CoreApplicationEnvironment.registerExtensionPoint(
                    project.getExtensionArea(), "com.intellij.jvm.elementProvider",
                    com.intellij.lang.jvm.facade.JvmElementProvider.class);
            TraceTest.run(PsiFileFactory.getInstance(project));
            ReleaseTest.run(PsiFileFactory.getInstance(project));
            benchmark(PsiFileFactory.getInstance(project));
            System.out.println("Java PSI routing and implementation checks passed");
        } finally {
            Disposer.dispose(disposable);
        }
    }

    private static void crossRoot(JavaCoreApplicationEnvironment app, JavaCoreProjectEnvironment environment) {
        var files = new ArrayList<PsiJavaFile>();
        var manager = PsiManager.getInstance(environment.getProject());
        for (String path : List.of("api/billing/BillingService.java", "web/http/InvoiceController.java")) {
            var root = java.nio.file.Path.of("src/test/fixtures", path.substring(0, path.indexOf('/'))).toAbsolutePath();
            var dir = app.getLocalFileSystem().findFileByPath(root.toString().replace('\\', '/'));
            if (dir == null) throw new AssertionError(root);
            environment.addSourcesToClasspath(dir);
            files.add((PsiJavaFile) manager.findFile(dir.findFileByRelativePath(path.substring(path.indexOf('/') + 1))));
        }
// The lightweight test environment has no persistent stub store.
        files.forEach(PsiFile::getNode);
        var index = new ReverseIndex(files.get(0));
        index.inspect(files.get(1));
        var result = index.finish(new Route.Catalog(List.of()));
        if (result.size() != 1 || !result.values().iterator().next().controllers().getFirst().path().equals("/invoices"))
            throw new AssertionError("Cross-root controller missing: " + result);
        System.out.println("Separate service and controller source roots passed");
    }

    private static void preview(PsiFileFactory factory) {
        var file = (PsiJavaFile) factory.createFileFromText("Preview.java", JavaFileType.INSTANCE, """
                @FeignClient("orders") interface Client {
                    @GetMapping("/order") @Operation(summary="订单详情 <ID>") int find(int id);
                    @GetMapping("/batch") @ApiOperation("批量查询") int find(long id);
                    /** 查询订单数量
                     * @return count
                     */
                    @GetMapping("/count") int count();
                }
                @RestController class OrderController {
                    @GetMapping("/order") int load() { return 0; }
                }
                class Payment {
                    Client client;
                    int pay() { return client.find(1); }
                }
                """, 0, true);
        var types = file.getClasses();
        var methods = types[0].getMethods();
        var source = Mappings.read(methods[0]);
        var first = source.getFirst();
        for (boolean descriptions : List.of(true, false)) for (boolean services : List.of(true, false)) {
            RouteIndex.SETTINGS.incModificationCount();
            var result = RouteIndex.fileRoutes(file, descriptions, services).getFirst();
            if (result.summary().isEmpty() == descriptions || result.service().isEmpty() == services
                    || !result.path().equals(first.path()) || !result.verb().equals(first.verb())
                    || !result.request().equals(first.request())) throw new AssertionError(result);
        }
        if (first.matches(new String[]{"订单"}, false)) throw new AssertionError("Disabled description search");
        RouteIndex.SETTINGS.incModificationCount();
        System.out.println("Feature-specific metadata and cache invalidation passed");
        if (!first.service().equals("orders") || !first.matches(new String[]{"订单", "get", "orders"})
                || first.matches(new String[]{"订单", "post"})
                || !Mappings.read(methods[1]).getFirst().summary().equals("批量查询")
                || !Mappings.read(methods[2]).getFirst().summary().equals("查询订单数量"))
            throw new AssertionError("Endpoint descriptions " + RouteIndex.fileRoutes(file));
        var target = Mappings.read(types[1].getMethods()[0]).getFirst().withService("orders");
        var tip = GutterPlan.create(source, true, false, GutterPlan.Style.COPY, true)
                .preview(new Route.Catalog(List.of(target))).tooltip();
        if (!tip.contains("订单详情 &lt;ID&gt;") || !tip.contains("OrderController.load")
                || !tip.contains("orders") || !tip.contains("GET /order")) throw new AssertionError(tip);
        var calls = new ArrayList<PsiMethodCallExpression>();
        ServiceCalls.visit(types[2].getMethods()[0], calls::add);
        var ref = calls.getFirst().getMethodExpression();
        if (FeignCallers.callName(ref, methods[0]) == null || FeignCallers.callName(ref, methods[1]) != null)
            throw new AssertionError("Feign overload mismatch");
        System.out.println("Endpoint summaries, Chinese search, preview and Feign overload checks passed");
    }

    private static void reverse(PsiFileFactory factory) {
        var file = (PsiJavaFile) factory.createFileFromText("Reverse.java", JavaFileType.INSTANCE, """
                interface OrderService {
                    int detail(int id);
                    int detail(String id);
                    int internal();
                }
                @Service class Orders implements OrderService {
                    public int detail(int id) { return internal(); }
                    public int detail(String id) { return 0; }
                    public int internal() { return 1; }
                }
                class OtherServiceImpl implements OrderService {
                    public int detail(int id) { return 0; }
                    public int detail(String id) { return 0; }
                    public int internal() { return 2; }
                }
                @RestController @RequestMapping("/orders") class OrdersController {
                    OrderService api;
                    Orders impl;
                    @GetMapping("/{id}") int detail(int id) { return api.detail(id) + api.detail(id); }
                    @PostMapping("/export") int export(int id) { return impl.detail(id); }
                    @GetMapping("/async") void run() { Runnable work = () -> api.internal(); }
                    int helper() { return api.internal(); }
                }
                @Controller class AdminController {
                    OrderService api;
                    @GetMapping("/admin") int lookup(int id) { return api.detail(id); }
                }
                @FeignClient(name="orders") interface OrderClient {
                    @GetMapping("/orders/{key}") int detail(int key);
                }
                """, 0, true);
        var index = new ReverseIndex(file);
        index.inspect(file);
        var result = index.finish(new Route.Catalog(RouteIndex.fileRoutes(file)));
        var types = file.getClasses();
        for (int i = 0; i < 3; i++) {
            var methods = types[i].getMethods();
            var links = result.get(methods[0].getTextOffset());
            var expected = i == 2 ? List.of("/admin", "/orders/{id}")
                    : List.of("/admin", "/orders/export", "/orders/{id}");
            if (links == null || !Route.copyPaths(links.controllers()).equals(expected)
                    || links.clients().size() != 1 || !links.clients().getFirst().owner().equals("OrderClient")
                    || result.containsKey(methods[1].getTextOffset()) || result.containsKey(methods[2].getTextOffset()))
                throw new AssertionError("Wrong callers for " + types[i].getName() + ": " + result);
        }
        if (result.size() != 3) throw new AssertionError("Unexpected service markers " + result);
        System.out.println("Reverse controller links and Feign targets passed");
    }

    // Compare the same candidate files with and without file caching. No editor or word index here.
    private static void benchmark(PsiFileFactory factory) {
        var files = new ArrayList<PsiJavaFile>();
        for (int i = 0; i < 100; i++) {
            var text = new StringBuilder("@RestController class Test" + i + " {");
            for (int j = 0; j < 20; j++)
                text.append("@GetMapping(\"/").append(i).append("/").append(j).append("\") void get").append(j).append("() {}\n");
            files.add((PsiJavaFile) factory.createFileFromText("Test" + i + ".java", JavaFileType.INSTANCE,
                    text.append('}').toString(), 0, true));
        }
        var expected = rebuild(files, false).all;
        if (expected.size() != 2000 || !expected.equals(rebuild(files, true).all)) throw new AssertionError();
        for (boolean cached : List.of(false, true)) {
            var times = new long[7];
            for (int run = 0; run < times.length; run++) {
                long start = System.nanoTime();
                var actual = rebuild(files, cached);
                times[run] = System.nanoTime() - start;
                if (!expected.equals(actual.all)) throw new AssertionError("Cache changed routes");
            }
            Arrays.sort(times);
            System.out.printf(Locale.ROOT, "2000 routes, cached=%s, median rebuild %.2f ms%n",
                    cached, times[times.length / 2] / 1e6);
        }
    }

    private static Route.Catalog rebuild(List<PsiJavaFile> files, boolean cached) {
        var routes = new ArrayList<Route>();
        for (var file : files) {
            if (cached) routes.addAll(RouteIndex.fileRoutes(file));
            else for (var method : file.getClasses()[0].getMethods()) routes.addAll(Mappings.read(method));
        }
        return new Route.Catalog(routes);
    }
}
