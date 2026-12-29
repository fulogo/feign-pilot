# FeignPilot

[简体中文](README.md) · [Changelog](CHANGELOG.md) · [Report a problem](https://github.com/fulogo/feign-pilot/issues)

Navigate from a Java OpenFeign client to its Spring MVC controller and the service method it calls, across modules in the same IntelliJ IDEA project.

**[Download FeignPilot 1.0.0 ZIP](https://github.com/fulogo/feign-pilot/releases/download/v1.0.0/FeignPilot-1.0.0.zip)** · [Latest release](https://github.com/fulogo/feign-pilot/releases/latest) · [SHA-256](https://github.com/fulogo/feign-pilot/releases/download/v1.0.0/SHA256SUMS.txt)

## Screenshots

The OrderCenter example shows how to find a route and follow it to the service implementation. Screenshots are from FeignPilot 0.2.1. Available actions vary by version and settings.

![OrderClient in the editor and matching Spring MVC endpoints in the FeignPilot panel](docs/screenshots/0.2.1/endpoints.jpg)

<details>
<summary>Show the gutter menu and call chain</summary>

Right-click the blue arrows beside `getOrder` to jump to the controller, inspect the call chain or copy the path.

![FeignPilot gutter menu for OrderClient.getOrder](docs/screenshots/0.2.1/gutter-menu.jpg)

Choose the last row to open `OrderServiceImpl.findById`.

![Call chain from OrderClient to OrderServiceImpl](docs/screenshots/0.2.1/service-chain.jpg)

</details>

## Install

Download the plugin ZIP above. The GitHub Source code archives are for building from source. A [GitHub Actions template](docs/build.yml.example) is included for maintainers to enable in .github/workflows/build.yml. Select **Settings → Plugins → ⚙ → Install Plugin from Disk** and choose the intact `FeignPilot-1.0.0.zip`. Enable Java support and wait for indexing.

## Optional features

Open **Settings → Tools → FeignPilot** and enable the features you need. Eleven options cover reverse service navigation, hover details, caller lookup, description search, service ranking, call trees, manual checks, automatic warnings, generation, environments and impact analysis. New installations start with all eleven off. Automatic warnings also expose the manual report. Use **Disable all optional features** and apply to return to basic navigation, copying and search. Saved environment addresses are retained. The sections below assume the relevant features are enabled.

## Client generation, request environments and change impact

- Right-click a Controller marker and choose **生成 Feign 接口…** to preview the method or the whole controller. Choose a Java package, edit the service and interface names, then copy the preview or create a new Java file. Existing files cannot be overwritten. Check skipped bindings and module dependencies before use.
- In the FeignPilot tool window, open **管理环境** and enter one entry per line, such as `Local=http://localhost:8080`. Choose a base URL for copied HTTP and URL templates or select `{{baseUrl}}` to keep a placeholder. Settings are local to the project. Keep credentials out of URLs.
- Under **接口变更**, choose **记录变更前快照** before editing and **分析变更影响** after editing the same mapped method. Compare declarations, previous and current matches, and direct Java callers. Without a snapshot the report shows current candidates. Up to ten snapshots are held in memory per project session. Deleted methods, external consumers and runtime dispatch may be missed.

## Call tree and contract checks

Right-click a Feign, controller or service marker and select **查看完整调用链**. The bottom **FeignPilot Trace** window shows a navigable tree of project Java calls, interface implementations and Feign targets. Click a method to open its source. Copy the tree as text or Mermaid. Traversal marks cycles and stops at depth 16 or 250 method nodes. Multiple implementations are static candidates. Callbacks and runtime dispatch can be missed.

Choose **检查接口一致性** on an HTTP marker to compare Feign and MVC methods. The report covers HTTP verbs, path variables, explicit request parameters and bodies, and Java return types. When verbs differ, the checker can still find same-path candidates. Optional automatic warnings under **Settings → Tools → FeignPilot** are off by default. A warning indicates a declaration difference, which may still be compatible at runtime. DTO fields, required flags, defaults and serialization rules are outside the scope of these checks.

## Endpoint discovery

Hover over an HTTP marker to preview its path, description, service and related methods. Search the tool window for Chinese descriptions from OpenAPI, Swagger or JavaDoc alongside service names and request details. Right-click a Feign marker and select **查看 Feign 调用方** to locate Java calls and method references on demand.

When routes collide, matching service names appear first. Controller hints come from simple `spring.application.name` entries in application or bootstrap properties and YAML under `src/main/resources`. All candidates remain available. Profile overrides and external configuration are not resolved.

## Reverse navigation

A purple arrow marks a Java service method called directly by a mapped controller. Click to open the caller, Shift-click to copy the HTTP path, or right-click to inspect the reverse chain and matching Feign clients. Multiple callers open a chooser. Hover for an endpoint count and path preview. Toggle this feature separately in **Settings → Tools → FeignPilot**.

The background lookup checks method signatures across the project for types annotated with `@Service` or named with a Service, ServiceImpl, Manager or Facade suffix. Calls via an interface can match multiple implementations. Nested callbacks and indirect calls through other services are excluded.

## Gutter actions

While matching runs in the background, click the temporary copy icon to copy the path. Navigation arrows appear when a target is confirmed. Hidden mode suppresses temporary markers. During indexing only literal mappings are eligible.

| Gesture | Result |
| --- | --- |
| Click the blue arrows | Navigate to the matching controller, client or direct server implementation. |
| Click an unlinked marker | Copy the path. Choose a path if the method declares multiple mappings. |
| Shift + click | Copy the current path from any visible marker. |
| Ctrl + click | Find direct Java implementations or follow one level of service calls from a controller. |
| Right-click | Choose an available destination, inspect call chains or copy the path, method and path, or HTTP request template. |

For example, a client with `path="/api"` and `@GetMapping("/users/{id}")` matches a controller with `@RequestMapping("/api/users")` and `@GetMapping("/{key}")`. Copying the client path preserves `/api/users/{id}`.

Under **Settings → Tools → FeignPilot**, choose a copy icon (default), directional arrows or hidden markers for unlinked endpoints. You can also disable copy feedback or service navigation. Unlinked endpoints remain searchable in the **FeignPilot** tool window. Enter words such as `GET users`, then double-click a row to open the Java method. Refresh after editing. Copy an HTTP template into a .http file and supply the base URL, parameters and body before running it yourself.

## Scope and privacy

The plugin uses local Java PSI and project indexes. It searches directly annotated Java endpoints by HTTP method and normalized path. Similar paths across services can produce multiple candidates. It does not resolve runtime bean selection, external configuration, gateway rewrites, composed annotations or Kotlin endpoints. Implementation lookup is static and can miss indirect calls. The plugin does not send HTTP requests, collect telemetry or upload source code.

## Build

Use JDK 25, Gradle Wrapper 9.2.0 and a complete IntelliJ IDEA installation with Java and Kotlin plugins. Set `IDEA_HOME` to the installation root (Contents on macOS) and `JAVA_HOME` to the JDK. Run `./gradlew buildPlugin` or `.\gradlew.bat buildPlugin` on Windows.

The build runs `psiTest` and `routeTest`, then writes the installable ZIP to `build/distributions/`. Repository tests use the Java PSI environment included with the Kotlin compiler. See [manual verification](README.md#手工验收示例) for an example.

## License

[Apache License 2.0](LICENSE). Independently implemented, with feature inspiration from [FeignClient Assistant With RequestX](https://github.com/lltopk/feignx-plugin).
