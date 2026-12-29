# FeignPilot

[English](README.en.md) · [更新记录](CHANGELOG.md) · [反馈问题](https://github.com/fulogo/feign-pilot/issues)

**作者** [FeignPilot](https://github.com/fulogo) · **许可证** [Apache License 2.0](LICENSE)

一个面向 Java 项目的 IntelliJ IDEA 插件。在同一项目的不同模块间查找 Spring Cloud OpenFeign 和 Spring MVC 端点。

**[下载 FeignPilot 1.0.0 ZIP](https://github.com/fulogo/feign-pilot/releases/download/v1.0.0/FeignPilot-1.0.0.zip)** · [最新版本](https://github.com/fulogo/feign-pilot/releases/latest) · [SHA-256](https://github.com/fulogo/feign-pilot/releases/download/v1.0.0/SHA256SUMS.txt)

## 效果预览

以 OrderCenter 示例项目为例，从查找接口到定位业务实现。截图来自 FeignPilot 0.2.1，实际菜单会随版本和设置变化。

![左侧 OrderClient 接口与右侧 FeignPilot 面板中的 Spring MVC 端点](docs/screenshots/0.2.1/endpoints.jpg)

<details>
<summary>展开查看右键菜单与调用链</summary>

右键点击 `getOrder` 旁的蓝色双箭头，可以跳转到 Controller、查看调用链或复制路径。

![OrderClient.getOrder 的右键菜单](docs/screenshots/0.2.1/gutter-menu.jpg)

在调用链中选择最后一行，打开业务实现 `OrderServiceImpl.findById`。

![从 OrderClient 到 OrderServiceImpl 的调用链](docs/screenshots/0.2.1/service-chain.jpg)

</details>

## 本地安装和使用

下载上方插件 ZIP，无需解压或编译。请勿选择 GitHub 自动生成的 Source code 压缩包。仓库附带 [GitHub Actions 构建示例](docs/build.yml.example)，可由有工作流写入权限的维护者将它保存到 .github/workflows/build.yml 后启用。

1. 在 IDEA 2026.2 或 2026.3 的 Settings → Plugins → ⚙ → Install Plugin from Disk 中选择 `FeignPilot-1.0.0.zip`，保留压缩格式。按 IDE 提示重启。
2. 打开 Java 工程并等待索引完成。左键点击蓝色双箭头跳转，点击复制图标复制当前方法的完整映射路径。单个目标直接处理，多个目标弹窗选择。
3. 打开右侧 FeignPilot，输入 `GET /users` 等关键词，空格分隔多个条件。双击或按 Enter 定位。改动源码后点击「刷新」更新列表。
4. 选中一行复制路径或 HTTP 请求，粘贴到 .http 文件。按需设置 baseUrl、变量和 JSON 请求体后再自行执行。无限定方法的映射默认生成 GET。插件不发请求、不记录请求历史、不上传源码。

## 按需开启扩展

在 **Settings → Tools → FeignPilot** 勾选需要的功能并点击 Apply。设置对当前 IDE 中的项目生效。新安装默认关闭以下 11 项扩展，基础双向跳转、路径复制、HTTP 模板、端点搜索、业务实现跳转和单层调用链仍可使用。

| 功能来源 | 可单独开启的功能 |
| --- | --- |
| 0.4 | Service 反查 Controller |
| 0.5 | 详细悬浮预览、Feign 调用方、描述搜索、服务名排序 |
| 0.6 | 完整调用链、手动一致性检查、自动警告 |
| 0.7 | 接口生成、多环境管理、变更影响分析 |

点击「关闭全部扩展功能」再应用可恢复精简模式。关闭多环境后保留已有地址，复制 HTTP 请求恢复使用 `{{baseUrl}}`。自动警告开启时保留手动检查入口，以便查看警告详情。服务名排序和详细预览都关闭时，构建索引会跳过服务配置读取。升级后如果需要原来的紫色箭头，请勾选 Service 反查 Controller。下文各扩展的说明以对应功能已开启为前提。

## 从 Controller 生成 Feign 接口

右键 Controller 方法的 FeignPilot 图标，选择 **生成 Feign 接口…**。默认只生成当前方法，勾选「生成整个 Controller」可批量生成。核对接口名、服务名、目标包目录和预览代码后，可复制源码或点击「创建 Java 文件」。默认位置为 Controller 所在包，可切换到其他模块的源码包。已有同名文件时禁止创建。

- 合并类级和方法级路径。一个方法对应多组路径或 HTTP 方法时，会拆分成多个客户端方法并添加数字后缀。生成器保留常用的显式参数绑定，跳过 Servlet 请求和响应对象。
- 未指明 HTTP 方法、含未支持的泛型声明或参数绑定无法确认时，会在预览下方列出跳过原因。生成后需核对目标模块的 OpenFeign 和 DTO 依赖、可见性、媒体类型和自定义注解。生成器不修改构建依赖。

## 管理请求环境

在右侧 **FeignPilot → 管理环境** 中每行填写一项，删除一行即可移除对应环境。

```text
本地=http://localhost:8080
开发=https://api.example.test/gateway
```

保存后在「请求环境」下拉框切换。复制 URL 或 HTTP 请求时会拼接选中地址和接口路径，保留待填写的路径变量及查询参数。选择 `{{baseUrl}}` 恢复通用模板。复制路径和路由匹配不受影响。环境配置由 IDEA 按项目本地保存，不支持凭据、查询串或片段，请勿填写密钥。插件不执行请求。

## 分析接口变更影响

1. 修改前右键 Feign 或 Controller 图标，选择 **接口变更 → 记录变更前快照**，等待底部面板显示「已记录快照」。
2. 修改映射或参数，再从同一方法选择 **接口变更 → 分析变更影响**。报告列出当前和原始签名、映射、参数绑定、关联候选及项目内 Java 直接调用和方法引用。不再匹配的对端会单独列出。
3. 点击节点定位仍可解析的源码，或复制报告。没有快照时仍可查看当前影响范围。

快照只保存在当前项目会话内，最多保留 10 个方法。同一方法再次记录会替换旧快照。删除方法、丢失源码定位或移除映射后可能无法从原方法对比。报告基于静态候选，无法覆盖外部调用方、反射、运行时注入或 DTO 内部变化。

## 完整调用链与接口检查

右键 Feign、Controller 或 Service 方法的 FeignPilot 图标，选择 **查看完整调用链**。底部 **FeignPilot Trace** 会显示从当前方法出发的调用树。点击节点或按 Enter 打开源码，用展开按钮查看分支。可复制缩进文本，或点击「复制 Mermaid」将流程图代码复制到剪贴板。完整调用链可独立于单层调用链开启。

例如，支付接口调用库存服务时，可以沿以下路径定位查询方法。

```text
PaymentController.pay()
  PaymentService.create()
    PaymentServiceImpl.create()
      ItemClient.get(int)
        ItemController.load(int)
          ItemMapper.find(int)
```

分析仅在点击后运行，按 Java 声明追踪项目内可解析的方法调用、接口实现和 Feign 对端。不同实现和同路径候选可能形成多个分支。遇到循环、深度达到 16 或方法节点达到 250 时会提示并停止相应遍历。相同调用在同一父节点下合并。Lambda、局部类、外部依赖及运行时动态分派可能缺失。

右键 **Feign 或 Controller 图标 → 检查接口一致性**，可逐个查看同路径候选的 HTTP 方法、路径变量、显式 RequestParam、PathVariable、RequestBody 和 Java 返回类型。报告始终按 Feign → Controller 的方向显示差异，点击候选可定位对端。可通过「复制报告」分享结果。

- 当同路径下存在 HTTP 方法兼容的候选时，仅对比这些候选。若没有兼容候选，则检查同路径的其他 HTTP 方法。找不到同路径对端时提示无法比对。
- 自动检查默认关闭。在 **Settings → Tools → FeignPilot** 开启后，存在差异且该映射没有一致候选时显示黄色警告。悬停查看差异，原有左键行为不变。隐藏的未关联图标不会因警告而出现。
- 检查比较源码声明。不同变量名、包装类型及返回值包装器可能在运行时仍然兼容。暂未校验必填性、默认值、DTO 字段或序列化规则。

## 接口预览、搜索和调用方

- 鼠标停在 HTTP 方法图标上，可预览请求路径、说明、服务名和关联方法。描述优先读取 OpenAPI `@Operation`，其次为 Swagger `@ApiOperation` 和 JavaDoc 正文。没有说明时，预览可借用关联方法的说明。
- 在 FeignPilot 面板输入 `订单 GET` 或 `orders 详情`，按空格组合本端的中文描述、服务名、请求方式、路径、类名及方法名。修改代码后点击「刷新」。
- 右键 Feign 方法图标，选择「查看 Feign 调用方」。查询只在点击后执行，选择结果可定位到 Java 调用或方法引用。同一方法内的多处调用分别列出。
- 同路径、同请求方式出现多个候选时，先展示服务名一致的结果，其次为未知服务，最后是其他服务。Feign 端读取 `@FeignClient` 的 name、value 或 serviceId。Controller 端读取同模块 `src/main/resources` 中 application 或 bootstrap 的 properties、yml、yaml 文件里的简单 `spring.application.name`。未加载环境配置、外部配置中心或 Spring 占位符，服务名只影响排序，所有匹配候选均保留。

## 图标和快捷操作

| 方法旁的图标操作 | 效果 |
| --- | --- |
| 双箭头左键 | Feign 和 Controller 互跳，或跳到直接实现 Feign 的 ServerImpl |
| 紫色 ↖ 左键 | 从 Service 方法跳转到直接调用它的 Controller，多个入口时选择目标 |
| 未关联图标左键 | 复制当前路径，支持只有 Controller 或只有 Feign 的工程 |
| Shift + 左键 | 从任意可见图标复制路径，保留类级前缀和路径变量 |
| Ctrl + 左键 | 从 Feign 或 Controller 定位业务实现。多个目标时选择一个 |
| 右键 | 按可用目标显示跳转项，并可复制路径、请求方法及路径、HTTP 请求模板 |

在 **Settings → Tools → FeignPilot** 中选择未关联接口的显示方式。默认为复制图标，也可以显示绿左箭头（Controller）、橙右箭头（Feign），或隐藏图标。可关闭复制提示和业务实现导航。隐藏图标不影响面板搜索。

路径复制会按当前方法的映射去重，不含域名或查询参数。方法与路径的示例为 GET /api/users/{id}。任意方法显示为 *，HTTP 模板默认使用 GET。复制后可在 .http 中自行填入参数并执行。

调用链按路径列出可跳转的方法。选择一行可打开该行最后的方法。例如从 Feign 打开时，能依次看到 Controller、Service 接口和实现方法。若系统拦截 Ctrl + 单击，可用右键菜单中的「跳转业务实现」。

- 业务跳转优先定位 Feign 的 Java 实现方法。常规路由会解析 Controller 方法体内通过字段或局部变量发起的直接调用，根据实际签名查找项目内实现。多个实现不会根据 Spring 运行时的注入配置自动选择。
- 优先展示 @Service 及常用 Service、ServiceImpl、Manager、Facade 命名的类。没有这些候选时尝试其他项目接口实现。查找继承类时按名称排除包含 Fallback 或 Mock 的类。启发式筛选可能遗漏非标准命名。
- 快捷菜单中的「查看调用链」只追踪一层直接调用，跳过 Lambda、局部类、静态调用和外部依赖实现。调用链是静态候选路径，无法反映运行时条件分支。没有匹配路由时会按 Feign 接口查找直接实现，结果在同一批图标检查中复用。正向业务调用解析仅在打开右键菜单或触发业务导航时执行。

## 从 Service 反查接口

在 Service 接口或实现类中，将鼠标悬停在紫色箭头上可查看入口数量和前 3 条请求路径。按 Shift 单击可复制路径。右键可查看反向调用链、复制 HTTP 请求或跳转到匹配的 Feign 方法。选择调用链的一行会打开该行末尾的方法。可在 **Settings → Tools → FeignPilot** 单独开启反向关联，默认关闭。

- 插件按需查找 `@Service` 或类名以 Service、ServiceImpl、Manager、Facade 结尾的 Java 类型。打开文件后，后台使用 IDEA 单词索引筛选当前项目中包含同名方法的 Controller 文件，再解析调用签名。结果按 Service 文件缓存，项目代码或模块变化后按需重算。
- 仅追踪已映射的 Controller 方法通过变量发起的直接调用。若 Controller 经由 A 调用 B，只有 A 显示图标。静态调用、Lambda 回调、方法引用和无法解析的调用会被跳过。通过接口注入时，多个候选实现都可能显示箭头，插件不推断运行时选中的 Bean。

## 实现和边界

- 编辑器优先使用已就绪的匹配结果。匹配期间先显示复制图标，左键可复制路径，后台确认目标后自动切换为跳转图标。选择隐藏未关联图标时，匹配期间也保持隐藏。IDEA 索引期间仅处理可直接读取的字面量映射。
- 后台通过 IDEA 单词索引筛选候选 Java 文件，按路径构建项目路由表。项目代码变化后重新匹配时，可复用未变文件的字面量路由。依赖常量的文件会重新解析。大项目首次匹配仍需等待。
- 支持 FeignClient.path、类和方法的 RequestMapping、Get/Post/Put/Delete/PatchMapping、数组路径及可求值字符串常量。匹配时合并斜杠、忽略尾斜杠和普通路径变量名，检查 HTTP 方法。按短注解名识别，同名自定义注解可能误识别。服务名参与排序。未按请求头、参数条件或媒体类型区分。
- 当前只处理直接标注的 Java 类型与方法。暂未解析 Kotlin、继承映射、组合注解、复杂正则、网关前缀及 Spring 占位符。无法求值的路径可能被跳过。客户端与服务端需使用一致的路径前缀。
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

1.0.0 已通过 JetBrains Plugin Verifier 1.411 对 IDEA 2026.2.3（IU-262.10968.63）和 2026.3.1（IU-263.8311.190）的二进制兼容性检查。未覆盖旧版本。请在实际工程中按下方示例验证操作。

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

确认两个方法可互跳、搜索 GET users 有两条结果。分别右键复制路径，客户端应得到 /api/users/{id}，服务端应得到 /api/users/{key}。复制 Controller 到另一个包应出现候选弹窗。将两处服务端映射改成 POST 后，两端双箭头应切换成复制图标。分别点击复制，并在设置中切换单向箭头和隐藏模式。恢复任一 GET 映射后，关联双方应重新显示图标。刷新面板确认新方法生效。
