# 更新日志

## [未发布] - 2026-12-01

兼容系统优化：以原版玩家实体标签为核心，减少模组专用适配。

### 新增

- `TagNamespaces`：来源 → 命名空间（`minecraft` / `ftb` / `kubejs` / `nbt` / `item` / `luckperms` / `quest` / `custom`），管理界面展示来源类别。
- 实体标签前缀识别：`ftb:x`/`stage:x` → `stage:x`，`kubejs:x` → `kubejs_stage:x`，`nbt:x` → `player_nbt:x`，原始 `entity_tag:x` 始终保留。
- `NbtMapping` 与 `tags.json` 的 `nbtMappings`：按路径把字符串/布尔/数字/字符串列表映射成标签。

### 变更

- `player_nbt` 来源改为**只读配置路径**，不再全量展开 PersistentData（旧配置升级后需补 `nbtMappings`）。
- FTB Library / KubeJS 阶段来源优先读取玩家实体标签，识别不到才走反射；两者的 `available()` 恒为 true。
- 玩家重登、死亡重生、跨维度、Clone 与服务器停止时清理标签缓存。

### 兼容性

- `tags.json` / `bindings.json` / 条件语法 / 批量操作 / 权限判定不变；旧 `entity_tag:*`、`stage:*` 条件继续有效。
- 不新增任何第三方硬依赖。

## [1.0.0] - 2026-12-01

首个版本。

### 新增

- 标签模型与七个默认分组（游戏阶段、职业系统、任务系统、VIP 权限、NBT 玩家数据、自定义标签、其他来源）。
- 标签存储：`tags.json` 原子写、损坏备份、schema 版本迁移。
- 标签来源 SPI 与注册表：单个来源抛异常只记录并跳过，不影响其余来源。
- 内置来源：实体标签、玩家 NBT、物品组件、FTB Library 阶段、KubeJS 阶段、KubeJS 持久数据、LuckPerms 权限、FTB Quests 任务。
- 批量打标签：添加/移除/覆盖，预览、二次确认、结果明细、撤销栈（每作用域 10 次）、`batch_audit.jsonl` 审计、请求幂等。
- 条件树（AND/OR/NOT/标签）与限制校验：最多 32 节点、深度 6。
- 展示策略 SHOW_IF_MATCH / LOCK_IF_UNMET / HIDE_IF_UNMET，接入 Module-Shop 访问策略；锁定原因可自定义。
- 服务端权威判定与购买前复核，客户端按锁定状态禁用交互。
- 玩家有效标签缓存（默认 5 秒 TTL），授权判定强制取最新值；来源变化自动失效。
- 维度页：阶段顺序编辑、职业映射、在线玩家有效标签查询、商品判定测试。
- `/shoptags` 诊断命令（OP 2）。
- 图形界面（标签管理、批量打标签、维度配置）与原版控件回退界面。
