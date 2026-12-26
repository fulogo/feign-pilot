# FeignPilot

[简体中文](README.md) · [Changelog](CHANGELOG.md) · [Report a problem](https://github.com/fulogo/feign-pilot/issues)

Navigate from a Java OpenFeign client to its Spring MVC controller and the service method it calls, across modules in the same IntelliJ IDEA project.

## Install

Build the ZIP as described below. A [GitHub Actions template](docs/build.yml.example) is included for maintainers to enable in .github/workflows/build.yml. Select **Settings → Plugins → ⚙ → Install Plugin from Disk** and choose the intact `FeignPilot-0.2.1.zip`. Enable Java support and wait for indexing.

## Use the blue arrows

| Gesture | Result |
| --- | --- |
| Click | Open the matching controller or client. Choose a destination when multiple methods match. |
| Ctrl + click | Find direct Java implementations or follow one level of service calls from a controller. |
| Right-click | Choose a destination, inspect call chains or copy a full path including class and method prefixes. |

For example, a client with `path="/api"` and `@GetMapping("/users/{id}")` matches a controller with `@RequestMapping("/api/users")` and `@GetMapping("/{key}")`. Copying the client path preserves `/api/users/{id}`.

Unlinked endpoints remain searchable in the **FeignPilot** tool window. Enter words such as `GET users`, then double-click a row to open the Java method. Refresh after editing. Copy an HTTP template into a .http file and supply the base URL, parameters and body before running it yourself.

## Scope and privacy

The plugin uses local Java PSI and project indexes. It searches directly annotated Java endpoints by HTTP method and normalized path. Similar paths across services can produce multiple candidates. It does not resolve runtime bean selection, external configuration, gateway rewrites, composed annotations or Kotlin endpoints. Implementation lookup is static and can miss indirect calls. The plugin does not send HTTP requests, collect telemetry or upload source code.

## Build

Use JDK 25, Gradle Wrapper 9.2.0 and a complete IntelliJ IDEA installation with Java and Kotlin plugins. Set `IDEA_HOME` to the installation root (Contents on macOS) and `JAVA_HOME` to the JDK. Run `./gradlew buildPlugin` or `.\gradlew.bat buildPlugin` on Windows.

The build runs `psiTest` and `routeTest`, then writes the installable ZIP to `build/distributions/`. Repository tests use the Java PSI environment included with the Kotlin compiler. See [manual verification](README.md#手工验收示例) for an example.

## License

[Apache License 2.0](LICENSE). Independently implemented, with feature inspiration from [FeignClient Assistant With RequestX](https://github.com/lltopk/feignx-plugin).
