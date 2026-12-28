package io.github.feignpilot;

import com.intellij.ide.highlighter.JavaFileType;
import com.intellij.psi.*;
import com.intellij.psi.util.PsiTreeUtil;
import java.util.*;

final class ReleaseTest {
    static void run(PsiFileFactory factory) {
        var file = (PsiJavaFile) factory.createFileFromText("Orders.java", JavaFileType.INSTANCE, """
                @RestController @RequestMapping("/api")
                class OrderController {
                    @GetMapping({"/orders/{id}", "/items/{id}"})
                    int get(@PathVariable int id, @RequestParam(name="p", required=false) int page) { return 0; }
                    @PostMapping("/create") int create(@RequestBody int data) { return 1; }
                    @GetMapping("/unsupported") int unsupported(int a) { return a; }
                }
                @FeignClient("orders") interface Remote {
                    @GetMapping("/api/orders/{id}") int get(@PathVariable int id);
                }
                """, 0, true);
        var method = file.getClasses()[0].getMethods()[0];
        var source = ClientSource.read(method, "orders");
        var single = source.render("sample.api", source.name(), source.service(), false);
        var all = source.render("sample.api", source.name(), source.service(), true);
        check(single.contains("interface OrderClient") && single.contains("getRoute2(")
                && single.contains("@PathVariable(value = \"id\") int id")
                && single.contains("@RequestParam(value = \"p\", required = false)") && !single.contains("create("));
        check(all.contains("@RequestBody int data") && !all.contains("unsupported(")
                && source.entries().stream().anyMatch(e -> e.note().contains("unsupported")));
        var generated = (PsiJavaFile) factory.createFileFromText("OrderClient.java", JavaFileType.INSTANCE, all, 0, true);
        if (PsiTreeUtil.findChildOfType(generated, PsiErrorElement.class) != null) throw new AssertionError(all);
        var routes = RouteIndex.fileRoutes(generated);
        check(routes.size() == 3 && routes.stream().allMatch(Route::client)
                && routes.get(0).path().equals("/api/orders/{id}") && routes.get(2).verb().equals("POST"));
        reject(() -> source.render("", "class", "orders", true));
        reject(() -> source.render("", "../Bad", "orders", true));
        reject(() -> source.render("", "Api", "invalid\"name", true));

        var environments = Environments.parse("本地=http://localhost:8080/api/\n开发=https://example.test/");
        check(environments.get("本地").equals("http://localhost:8080/api"));
        var url = routes.getFirst().url(environments.get("开发"));
        check(url.equals("https://example.test/api/orders/{{id}}?p={{p}}"));
        check(routes.getFirst().request(environments.get("开发")).equals("GET " + url + "\n"));
        check(routes.getFirst().request().startsWith("GET {{baseUrl}}"));
        for (var invalid : List.of("x=ftp://example.test", "x=http://user:pass@example.test",
                "x=http://example.test?token=1", "x=http://example.test#secret", "x=https://example.test\nx=https://other.test"))
            reject(() -> Environments.parse(invalid));

        var remote = file.getClasses()[1].getMethods()[0];
        var comparisons = ContractCheck.inspect(method, new Route.Catalog(Mappings.read(remote)), r -> remote);
        var previous = ChangeImpact.snapshot(method, comparisons, m -> m == remote
                ? List.of(new FeignCallers.Site("Payment.pay()", null)) : List.of());
        check(previous.export(false).contains("Payment.pay()"));
        var changed = (PsiJavaFile) factory.createFileFromText("Changed.java", JavaFileType.INSTANCE,
                file.getText().replace("/orders/{id}", "/new/{id}"), 0, true);
        var current = ChangeImpact.snapshot(changed.getClasses()[0].getMethods()[0], List.of(), m -> List.of());
        var impact = ChangeImpact.impact(current, previous).export(false);
        check(impact.contains("不再匹配") && impact.contains("Payment.pay()") && impact.contains("已变化"));
        check(ChangeImpact.impact(current, null).label().contains("未记录快照"));
        check(ChangeImpact.impact(previous, previous).label().contains("未变化"));
        System.out.println("Generated Java, environment selection and impact snapshot checks passed");
    }

    private static void check(boolean valid) { if (!valid) throw new AssertionError(); }
    private static void reject(Runnable test) {
        try { test.run(); } catch (IllegalArgumentException expected) { return; }
        throw new AssertionError("Invalid input accepted");
    }
}
