# FeignPilot

[English](README.en.md) · [更新记录](CHANGELOG.md) · [反馈问题](https://github.com/fulogo/feign-pilot/issues)

**作者** [FeignPilot](https://github.com/fulogo) · **许可证** [Apache License 2.0](LICENSE)

一个面向 Java 项目的 IntelliJ IDEA 插件。在同一项目的不同模块间查找 Spring Cloud OpenFeign 和 Spring MVC 端点。功能参考 [FeignClient Assistant With RequestX](https://github.com/lltopk/feignx-plugin)，独立实现。

## 本地安装和使用

按下文从源码构建。仓库附带 [GitHub Actions 构建示例](docs/build.yml.example)，可由有工作流写入权限的维护者将它保存到 .github/workflows/build.yml 后启用。

1. 在 IDEA 2026.2 或 2026.3 的 Settings → Plugins → ⚙ → Install Plugin from Disk 中选择 `build/distributions/FeignPilot-0.2.1.zip`，保留压缩格式。按 IDE 提示重启。
2. 打开同时包含客户端和服务端的工程。等索引完成后左键点击 Java 方法名左侧的蓝色双箭头跳转。右键点击双箭头，选择「复制路径」即可复制当前方法的完整映射路径（包含类级前缀，保留路径变量，不含域名和查询参数）。多个路径会分别列出，同一路径的不同 HTTP 方法只显示一次。单个目标直接定位，多个目标弹窗选择。有对应路由或可直接定位的 Feign 实现才显示图标。未关联的端点仍可在右侧面板查看。
3. 打开右侧 FeignPilot，输入 `GET /users` 等关键词，空格分隔多个条件。双击或按 Enter 定位。改动源码后点击「刷新」更新列表。
4. 选中一行复制路径或 HTTP 请求，粘贴到 .http 文件。设置 baseUrl（如 http://localhost:8080）、变量和 JSON 请求体后再自行执行。无限定方法的映射默认生成 GET。插件不发请求、不记录请求历史、不上传源码。

## 业务实现跳转

| 蓝色双箭头操作 | 效果 |
| --- | --- |
| 左键 | Feign 和 Controller 互跳。没有匹配路由时，Feign 可跳转到直接实现该接口的 ServerImpl |
| Ctrl + 左键 | 从 Feign 或 Controller 定位业务实现。多个目标时选择一个 |
| 右键 | 选择跳转对端、跳转业务实现、查看调用链或复制路径 |

调用链按路径列出可跳转的方法。选择一行可打开该行最后的方法。例如从 Feign 打开时，能依次看到 Controller、Service 接口和实现方法。若系统拦截 Ctrl + 单击，可用右键菜单中的「跳转业务实现」。

- 业务跳转优先定位 Feign 的 Java 实现方法。常规路由会解析 Controller 方法体内通过字段或局部变量发起的直接调用，根据实际签名查找项目内实现。多个实现不会根据 Spring 运行时的注入配置自动选择。
- 优先展示 @Service 及常用 Service、ServiceImpl、Manager、Facade 命名的类。没有这些候选时尝试其他项目接口实现。查找继承类时按名称排除包含 Fallback 或 Mock 的类。启发式筛选可能遗漏非标准命名。
- 只追踪一层直接调用，跳过 Lambda、局部类、静态调用和外部依赖实现。调用链是静态候选路径，无法反映运行时条件分支。没有匹配路由时会按 Feign 接口查找直接实现，结果在同一批图标检查中复用。解析业务调用只在触发业务跳转或查看调用链时执行。

## 实现和边界

- 编辑器在后台批量检查映射，找到第一个匹配目标即可显示图标。首次查询通过 IDEA 单词索引筛选项目内含 FeignClient、RestController 或 Controller 的 Java 候选文件，后台解析，在项目内按路径分组缓存。PSI 或模块结构变化会使缓存失效，下次查询重新构建。大项目首次查询和编辑后的重建仍有开销。
- 支持 FeignClient.path、类和方法的 RequestMapping、Get/Post/Put/Delete/PatchMapping、数组路径及可求值字符串常量。匹配时合并斜杠、忽略尾斜杠和普通路径变量名，检查 HTTP 方法。按短注解名识别，同名自定义注解可能误识别。未按服务名、请求头、参数条件或媒体类型区分。
- 当前只处理直接标注的 Java 类型与方法。暂未解析 Kotlin、继承映射、组合注解、复杂正则、YAML 或 properties、网关前缀及 Spring 占位符。无法求值的路径可能被跳过。客户端与服务端需使用一致的路径前缀。
- 面板长期为空时，检查 Java 插件、源码根目录和模块导入情况。若面板提示异常，在 Help → Show Log 中查找 FeignPilot。提交问题时请提供脱敏示例、IDE build 号和异常栈。

## 从源码构建

使用完整 IDEA 安装目录（包含 Java 和 Kotlin 插件）及 JDK 25，生成 Java 21 字节码。Gradle Wrapper 首次运行需下载 Gradle 9.2.0，已有缓存时可加 --offline。PowerShell 示例见下方。

```powershell
$env:IDEA_HOME = 'D:\Program Files\JetBrains\IntelliJ IDEA 2026.2.3'
$env:JAVA_HOME = "$env:IDEA_HOME\jbr"
.\gradlew.bat buildPlugin
```

macOS 可将 IDEA_HOME 设为应用包内的 Contents 目录，使用独立 JDK 25。Linux 和 macOS 运行 `sh gradlew buildPlugin`。SDK 仅用于编译，测试使用本地 Kotlin 编译器附带的轻量 Java PSI 环境。Gradle 的 psiTest 与 routeTest 独立运行，无需 JUnit。轻量环境可能提示未加载 registry 键。

## 兼容性与隐私

0.2.1 已通过 JetBrains Plugin Verifier 1.411 对 IDEA 2026.2.3（IU-262.10968.63）和 2026.3.1（IU-263.8311.190）的二进制兼容性检查。未覆盖旧版本。请在实际工程中按下方示例验证操作。

插件在本地解析源码，不采集遥测。诊断日志可能含文件名，提交反馈前请脱敏。贡献代码前请运行 Gradle 构建，提交拉取请求时说明改动并附上测试结果。

## 手工验收示例

将下列类型分别放在同一 IDEA 工程的两个 Java 源码模块中，导入 Spring Web 和 OpenFeign 对应注解。

```java
@FeignClient(name = "users", path = "/api")
interface UsersClient {
    @GetMapping("/users/{id}")
    String find(@PathVariable("id") long id);
}

@RestController
@RequestMapping("/api/users")
class UsersController {
    @GetMapping("/{key}")
    String lookup(@PathVariable("key") long key) { return "ok"; }
}
```

确认两个方法可互跳、搜索 GET users 有两条结果。分别右键复制路径，客户端应得到 /api/users/{id}，服务端应得到 /api/users/{key}。复制 Controller 到另一个包应出现候选弹窗。将两处服务端映射改成 POST 后，客户端和服务端的蓝色双箭头都应消失。恢复任一 GET 映射后，关联双方应重新显示图标。刷新面板确认新方法生效。
