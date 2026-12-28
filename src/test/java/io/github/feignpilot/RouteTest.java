package io.github.feignpilot;

import java.util.*;
import io.github.feignpilot.GutterPlan.*;

public class RouteTest {
    private static Route route(boolean client, String verb, String path, int offset) {
        return new Route(client, verb, path, "Example", "find", "Example.java", offset, "?q={{q}}", true);
    }

    private static void check(boolean ok) {
        if (!ok) throw new AssertionError();
    }

    public static void main(String[] args) {
        check(Route.join("", "").equals("/"));
        check(Route.join("api/", "/users", "/{id}/").equals("/api/users/{id}"));
        var client = route(true, "GET", "/api/users/{id}", 1);
        var mvc = route(false, "GET", "/api/users/{userId}", 2);
        var any = route(false, "*", mvc.path(), 3);
        var post = route(false, "POST", mvc.path(), 4);
        var other = route(false, "GET", "/api/users/active", 5);
        var catalog = new Route.Catalog(List.of(client, mvc, any, post, other, mvc));
        check(catalog.all.size() == 5);
        check(catalog.targets(List.of(client, client)).equals(List.of(any, mvc)));
        check(catalog.targets(List.of(mvc)).equals(List.of(client)));
        check(catalog.targets(List.of(post)).isEmpty());
        check(!catalog.hasTarget(List.of(post)));
        check(!catalog.hasTarget(List.of(other)));
        check(catalog.hasTarget(List.of(other, mvc)));
        check(catalog.hasTarget(List.of(client)));
        var redirect = route(false, "GET", "/fileRedirectUrl", 7);
        var caller = route(true, "GET", "/fileRedirectUrl", 8);
        var standalone = new Route.Catalog(List.of(redirect));
        check(!standalone.hasTarget(List.of(redirect)));
        var linked = new Route.Catalog(List.of(redirect, caller));
        check(linked.hasTarget(List.of(redirect)) && linked.hasTarget(List.of(caller)));
        check(!new Route.Catalog(List.of(caller)).hasTarget(List.of(caller)));
        check(GutterPlan.create(List.of(), false, false, Style.COPY, true) == null);
        check(GutterPlan.loading(List.of(client), Style.HIDDEN) == null);
        for (var style : List.of(Style.ARROW, Style.COPY)) {
            var pending = GutterPlan.loading(List.of(client), style);
            check(pending.pending() && pending.target() == null && pending.icon().equals("copy"));
            check(pending.click(false, false) == Click.COPY && pending.click(false, true) == Click.NONE);
            check(pending.options(Format.PATH).getFirst().text().equals(client.path()));
        }
        for (var style : Style.values()) {
            var pair = GutterPlan.create(List.of(client), true, false, style, true);
            check(pair.icon().equals("pilot") && pair.target().equals("Controller"));
            check(pair.click(false, false) == Click.ENDPOINT);
            check(pair.click(true, false) == Click.COPY);
            check(pair.click(false, true) == Click.IMPLEMENTATION);
            check(pair.click(true, true) == Click.COPY);
            var server = GutterPlan.create(List.of(caller), false, true, style, true);
            check(server.target().equals("ServerImpl") && server.click(false, false) == Click.ENDPOINT);
            var controller = GutterPlan.create(List.of(mvc), true, false, style, false);
            check(controller.target().equals("Feign") && !controller.business());
            check(controller.click(false, true) == Click.NONE);
        }
        check(GutterPlan.create(List.of(caller), false, true, Style.HIDDEN, false) == null);
        check(GutterPlan.create(List.of(redirect), false, false, Style.HIDDEN, true) == null);
        var single = GutterPlan.create(List.of(redirect), false, false, Style.COPY, true);
        check(single.icon().equals("copy") && single.target() == null && single.business());
        check(single.click(false, false) == Click.COPY && single.click(false, true) == Click.IMPLEMENTATION);
        check(single.options(Format.PATH).getFirst().text().equals("/fileRedirectUrl"));
        var outgoing = GutterPlan.create(List.of(caller), false, false, Style.ARROW, true);
        check(outgoing.icon().equals("outgoing") && !outgoing.business());
        check(outgoing.click(false, false) == Click.COPY && outgoing.click(false, true) == Click.NONE);
        var incoming = GutterPlan.create(List.of(mvc, post, other, post), false, false, Style.ARROW, true);
        check(incoming.icon().equals("incoming"));
        check(incoming.options(Format.PATH).size() == 2);
        check(incoming.options(Format.METHOD).size() == 3);
        check(incoming.options(Format.METHOD).get(1).text().equals("POST /api/users/{userId}"));
        check(incoming.options(Format.HTTP).get(1).text().equals(post.request()));
        var wildcard = GutterPlan.create(List.of(any), false, false, Style.COPY, true);
        check(wildcard.options(Format.METHOD).getFirst().text().startsWith("* /"));
        check(wildcard.options(Format.HTTP).getFirst().text().startsWith("GET "));
        check(client.request().equals("GET {{baseUrl}}/api/users/{{id}}?q={{q}}\nContent-Type: application/json\n\n{}\n"));
        check(!route(true, "GET", "/${prefix}", 6).key().equals("/{}"));

        check(ServiceNames.parse("spring:\n  application:\n    name: 'orders' # local", true).equals("orders"));
        check(ServiceNames.parse("spring.application.name = orders", false).equals("orders"));
        check(ServiceNames.parse("spring.application.name: ${APP}", true).isEmpty());
        check(ServiceNames.parse("spring.application.name: x\n---\nspring.application.name: y", true).isEmpty());
        var orders = client.withService("orders");
        var same = new Route(false, "GET", mvc.path(), "Z", "load", "z", 1, "", false).withService("orders");
        var different = new Route(false, "GET", mvc.path(), "A", "load", "a", 1, "", false).withService("users");
        var unknown = new Route(false, "GET", mvc.path(), "B", "load", "b", 1, "", false);
        var clients = new Route(true, "GET", mvc.path(), "Another", "find", "other", 1, "", false).withService("users");
        var ranked = new Route.Catalog(List.of(different, unknown, same, orders, clients));
        check(ranked.targets(List.of(orders)).equals(List.of(same, unknown, different)));
        check(ranked.targets(List.of(same.withService(""))).equals(List.of(orders, clients)));
        check(!Feature.trace(f -> false));
        for (var option : Feature.values()) {
            boolean analysis = Set.of(Feature.TREE, Feature.CHECK, Feature.STRICT, Feature.IMPACT).contains(option);
            check(Feature.trace(f -> f == option) == analysis);
        }
        check(Arrays.stream(Feature.values()).map(f -> f.key).distinct().count() == 11);
        var unranked = new Route.Catalog(List.of(different, unknown, same, orders, clients), 0, false);
        check(unranked.targets(List.of(orders)).equals(List.of(different, unknown, same)));
        List<Route> data = new ArrayList<>();
        for (int i = 0; i < 50000; i++) data.add(route(false, "GET", "/users/" + i, i));
        var source = List.of(route(true, "GET", "/users/48219", 50001));
        var large = new Route.Catalog(data);
        long start = System.nanoTime();
        for (int i = 0; i < 10000; i++) check(large.targets(source).getFirst().offset() == 48219);
        System.out.println("50000 routes, 10000 in-memory lookups: " + (System.nanoTime()-start)/1000000 + " ms");
    }
}
