package io.github.feignpilot;

import com.intellij.ide.highlighter.JavaFileType;
import com.intellij.psi.*;
import java.util.*;

final class TraceTest {
    static void run(PsiFileFactory factory) {
        var lists = (PsiJavaFile) factory.createFileFromText("ListCase.java", JavaFileType.INSTANCE, """
                @FeignClient("orders") interface Api {
                    @GetMapping("/orders") int list(@RequestParam("ids") List<Long> ids);
                }
                @RestController class Handler {
                    @GetMapping("/orders") int implicit(List<Long> ids) { return 0; }
                    @GetMapping("/orders") int explicit(@RequestParam("ids") List<Long> ids) { return 0; }
                    @GetMapping("/orders") int mismatch(List<String> ids) { return 0; }
                }
                """, 0, true);
        var listApi = lists.getClasses()[0].getMethods()[0];
        for (var handler : lists.getClasses()[1].getMethods()) {
            var result = ContractCheck.compare(Mappings.read(listApi).getFirst(), listApi,
                    Mappings.read(handler).getFirst(), handler);
            if (handler.getName().equals("explicit") ? !result.isEmpty()
                    : result.size() != 1 || !result.getFirst().contains("未显式绑定") || result.getFirst().contains("缺失")
                    || (handler.getName().equals("mismatch") && !result.getFirst().contains("String")))
                throw new AssertionError(result);
        }
        var orders = (PsiJavaFile) factory.createFileFromText("Orders.java", JavaFileType.INSTANCE, """
                @FeignClient("orders") interface Orders {
                    @GetMapping("/order/getById") int getById(@RequestParam("id") Long id);
                    @GetMapping("/order/getByYarnOrderId") int getByYarnOrderId(@RequestParam("id") Long id);
                }
                @RestController @RequestMapping("/order") class OrderController {
                    @GetMapping("/getById") int getByOrderId(Long id) { return 0; }
                    @GetMapping("/getByYarnOrderId") int getByYarnOrderId(Long id) { return 0; }
                    @GetMapping("/getById") int primitive(long id) { return 0; }
                    @GetMapping("/getById") int renamed(Long orderId) { return 0; }
                    @GetMapping("/getById") int wrong(String id) { return 0; }
                    @GetMapping("/getById") int missing() { return 0; }
                    @GetMapping("/getById") int header(@RequestHeader Long id) { return 0; }
                }
                """, 0, true);
        var clients = orders.getClasses()[0].getMethods();
        var handlers = orders.getClasses()[1].getMethods();
        for (int i = 0; i < handlers.length; i++) {
            var api = clients[i == 1 ? 1 : 0];
            var handler = handlers[i];
            var pairs = ContractCheck.inspect(api, new Route.Catalog(Mappings.read(handler)), r -> handler);
            if (pairs.size() != 1 || ContractCheck.warnings(pairs).isEmpty() != (i < 3))
                throw new AssertionError(handler.getName() + " " + pairs);
        }
        var file = (PsiJavaFile) factory.createFileFromText("Check.java", JavaFileType.INSTANCE, """
                @FeignClient("orders") interface Orders {
                    @GetMapping("/order/{id}")
                    int get(@PathVariable("id") int id, @RequestParam("q") int q, @RequestBody int body);
                }
                @RestController class Handler {
                    @PostMapping("/order/{key}")
                    long wrong(@PathVariable("key") int id, @RequestParam("page") long q) { return 0; }
                    @GetMapping("/order/{id}")
                    int right(@PathVariable("id") int id, @RequestParam("q") int q, @RequestBody int body) { return 0; }
                    @GetMapping("/order/{id}")
                    int other(@PathVariable("id") int id, @RequestParam("q") long q, @RequestBody int body) { return 0; }
                    int start() { return step() + end(); }
                    int step() { return start() + end(); }
                    int end() { return 0; }
                }
                """, 0, true);
        var client = file.getClasses()[0].getMethods()[0];
        var methods = file.getClasses()[1].getMethods();
        var wrong = new Route.Catalog(Mappings.read(methods[0]));
        var checks = ContractCheck.inspect(client, wrong, r -> methods[0]);
        var warnings = ContractCheck.warnings(checks);
        for (String key : List.of("GET → POST", "路径变量", "PathVariable id", "RequestParam page", "RequestBody", "返回类型"))
            if (warnings.stream().noneMatch(s -> s.contains(key))) throw new AssertionError(warnings);
        var reverse = ContractCheck.inspect(methods[0], new Route.Catalog(Mappings.read(client)), r -> client);
        if (!checks.getFirst().differences().equals(reverse.getFirst().differences())) throw new AssertionError(reverse);
        var plan = GutterPlan.create(Mappings.read(client), false, false, GutterPlan.Style.COPY, true).warn(warnings);
        if (!plan.icon().equals("warning") || !plan.tooltip().contains("GET → POST")
                || plan.click(false, false) != GutterPlan.Click.COPY) throw new AssertionError(plan);
        var all = new Route.Catalog(RouteIndex.fileRoutes(file));
        var results = ContractCheck.inspect(client, all, r -> Arrays.stream(methods)
                .filter(m -> m.getTextOffset() == r.offset()).findFirst().orElseThrow());
        if (results.size() != 2 || !ContractCheck.warnings(results).isEmpty()
                || results.stream().noneMatch(c -> c.differences().equals(List.of("RequestParam q　int → long"))))
            throw new AssertionError(results);
        if (!ContractCheck.inspect(client, new Route.Catalog(List.of()), r -> null).isEmpty()) throw new AssertionError();
        var tree = new CallTree(m -> {
            var children = new ArrayList<PsiMethod>();
            ServiceCalls.visit(m, call -> children.add(Objects.requireNonNull(call.resolveMethod())));
            return children;
        }).walk(methods[3]);
        String text = tree.export(false);
        if (!text.contains("循环调用") || text.lines().filter(l -> l.contains("end()")).count() != 2
                || !tree.export(true).contains("n0 --> n1")) throw new AssertionError(text);
        var quote = new CallTree.Node("a\"<b>", null, List.of()).export(true);
        if (quote.contains("<") || !quote.contains("#34;")) throw new AssertionError(quote);
        traceAcrossServices(factory);
        System.out.println("Contract checks, multiple candidates, cycles and Mermaid export passed");
    }
    private static void traceAcrossServices(PsiFileFactory factory) {
        var file = (PsiJavaFile) factory.createFileFromText("Trace.java", JavaFileType.INSTANCE, """
                @RestController class PaymentController {
                    PaymentService payments;
                    @PostMapping("/pay") int pay() { return payments.create(); }
                }
                interface PaymentService { int create(); }
                class PaymentServiceImpl implements PaymentService {
                    ItemClient items;
                    public int create() { return items.get(42); }
                }
                @FeignClient("items") interface ItemClient {
                    @GetMapping("/items/{id}") int get(int id);
                }
                @RestController class ItemController {
                    ItemMapper mapper;
                    @GetMapping("/items/{key}") int load(int key) { return mapper.find(key); }
                }
                interface ItemMapper { int find(int id); }
                """, 0, true);
        var types = file.getClasses();
        var catalog = new Route.Catalog(RouteIndex.fileRoutes(file));
        Map<Integer,PsiMethod> methods = new HashMap<>();
        for (var type : types) for (var method : type.getMethods()) methods.put(method.getTextOffset(), method);
        var root = CallTree.trace(types[0].getMethods()[0],
                method -> method.getContainingClass() == types[1]
                        ? List.of(ServiceCalls.implementation(types[2], method)) : List.of(),
                routes -> catalog.targets(routes).stream().map(r -> methods.get(r.offset())).toList(), m -> true);
        var branch = root;
        for (var type : types) {
            if (!branch.label().contains(type.getName() + ".") || branch.pointer().getElement() != type.getMethods()[0])
                throw new AssertionError(root.export(false));
            if (type != types[5]) branch = branch.children().getFirst();
        }
        if (!branch.children().isEmpty()) throw new AssertionError(root.export(false));
        var bounded = new CallTree(m -> m == types[0].getMethods()[0]
                ? Collections.nCopies(260, types[5].getMethods()[0]) : List.of()).walk(types[0].getMethods()[0]);
        if (!bounded.export(false).contains("剩余分支已省略")) throw new AssertionError("Missing node limit");
        System.out.println("Cross-service call tree, method pointers and traversal limit passed");
    }
}
