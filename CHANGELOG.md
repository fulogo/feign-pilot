# Changelog

## 1.0.2

- Distinguish unannotated MVC collections from missing query parameters and show type differences when present.
- Recognize common implicit scalar query parameters and equivalent primitive and boxed types.
- Add regression coverage for matching paths with different Java method names, missing bindings, headers and collection element types.

## 1.0.0

- Make features introduced in 0.4–0.7 opt-in with eleven controls and a single action to disable them.
- Refresh editor markers and tool windows when settings change. Skip unnecessary description and service metadata during indexing.
- Add English and Chinese settings labels and dedicated dark-theme gutter icons.

## 0.7.0

- Preview and generate a Feign interface from a controller method or class. Choose a target package or copy the source.
- Manage project-local base URLs for copied URL and HTTP request templates.
- Capture endpoint snapshots and inspect changes to route bindings, counterpart matches and direct Java callers.

## 0.6.0

- Follow multiple levels of Java and Feign calls in a navigable bottom tool window. Expand branches and copy text or Mermaid.
- Detect cycles and bound traversal to 16 levels below the root and 250 method nodes.
- Compare endpoint declarations from either side and copy the report. Enable automatic warning markers separately in settings.

## 0.5.0

- Preview HTTP paths, service names, endpoint summaries and related methods on hover.
- Search by OpenAPI, Swagger and JavaDoc descriptions, including Chinese text.
- Find Java calls to a Feign method on demand and jump to individual call sites.
- Rank matching service names first when paths collide, while keeping every candidate available.

## 0.4.0

- Navigate from Java service declarations and implementations to their direct HTTP callers with a purple gutter arrow.
- Preview endpoints, copy request paths and templates, or follow the reverse chain to matching Feign methods.
- Resolve callers on demand in a separate background queue. Disable reverse markers independently in Settings → Tools → FeignPilot.

## 0.3.1

- Show copy actions while matching endpoints and direct implementations in the background.
- Coalesce marker requests by project and reuse unchanged literal routes when rebuilding the catalog.
- Support literal mappings during IDE indexing and defer constant resolution until indexing finishes.

## 0.3.0

- Copy paths directly from unlinked controller and Feign methods, or Shift-click any visible marker.
- Choose a copy icon, directional arrows or hidden markers in Settings → Tools → FeignPilot.
- Copy a method and path or an HTTP request from the context menu. Select a mapping when several apply.
- Filter unavailable navigation actions and provide optional transient copy feedback.

## 0.2.1

- Set the plugin vendor to FeignPilot and link to the fulogo/feign-pilot repository.
- Include the Apache 2.0 license and notices in the plugin archive.
- Add bilingual documentation and Gradle distribution checksum verification.

## 0.2.0

- Navigate to Java service implementations with Ctrl + click.
- Inspect controller calls and select a target when there are multiple implementations.

## 0.1.2

- Copy distinct endpoint paths from the editor gutter menu.

## 0.1.1

- Hide gutter arrows for endpoints without a matching route.

## 0.1.0

- Introduce Java Feign and Spring MVC navigation, endpoint search and HTTP templates.
