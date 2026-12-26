package io.github.feignpilot;

import java.util.*;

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
        check(client.request().equals("GET {{baseUrl}}/api/users/{{id}}?q={{q}}\nContent-Type: application/json\n\n{}\n"));
        check(!route(true, "GET", "/${prefix}", 6).key().equals("/{}"));

        List<Route> data = new ArrayList<>();
        for (int i = 0; i < 50000; i++) data.add(route(false, "GET", "/users/" + i, i));
        var source = List.of(route(true, "GET", "/users/48219", 50001));
        var large = new Route.Catalog(data);
        long start = System.nanoTime();
        for (int i = 0; i < 10000; i++) check(large.targets(source).getFirst().offset() == 48219);
        System.out.println("50000 routes, 10000 in-memory lookups: " + (System.nanoTime()-start)/1000000 + " ms");
    }
}
