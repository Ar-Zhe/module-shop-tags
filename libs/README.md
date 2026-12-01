# libs

构建时需要的两个 jar 不入库（体积大且属于主模组产物）：

- `module_shop-1.8.5-api.jar` —— 主模组公共 API，用 `-Pmodule_shop_api_jar=...` 指定，或先构建 Module-Shop 后由 `build.gradle` 从 `../Module-Shop/build/libs` 自动复制；
- `Module-Shop-1.8.5-for-NeoForge-1.21.1.jar` —— 仅用于在开发环境 `run/mods` 里冒烟，不是编译依赖。

`libs/maven/` 是离线构建用的本地依赖缓存，同样不入库；联网时 Gradle 会自动从 Maven Central 拉取。
