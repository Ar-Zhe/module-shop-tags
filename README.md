# Module-Shop Tags

Module-Shop 的附属模组：给商店商品打标签、按条件限制可见性，并在不重启服务器的情况下即时生效。

- 模组 ID：`module_shop_tags`
- 版本：1.0.0
- 依赖：Module-Shop `[1.8.5, 2.0.0)`（公共 API ≥ 1.7.0）、NeoForge 21.1.x、Minecraft 1.21.1
- 环境：仅服务端必需；客户端装同一 jar 才能使用图形界面

配置与数据都在 `config/moduleshop_tags/`：

| 文件 | 内容 |
| --- | --- |
| `tags.json` | 标签定义、分组与 NBT 映射规则 |
| `bindings.json` | 商品 → 条件 + 展示策略 + 自定义锁定提示 |
| `stage_order.json` | 阶段顺序（决定阶段继承前缀） |
| `profession_map.json` | 玩家 UUID → 职业 |
| `batch_audit.jsonl` | 批改审计（追加写，一行一次操作） |

## 通用玩家标签（推荐）

**任何模组只要把标记写进玩家的原版实体标签，就会被自动识别**，不需要为它单独写兼容：

```mcfunction
/tag Steve add vip
/tag Steve add ftb:iron
/tag Steve add kubejs:nether_unlocked
/tag Steve add nbt:profession_warrior
```

实体标签的展开规则（`TagNamespaces`）：

| 玩家身上的标签 | 产出的来源标签 | 说明 |
| --- | --- | --- |
| `vip` | `entity_tag:vip` | 始终保留原始标签，旧条件不需要改 |
| `ftb:iron` / `stage:iron` | `entity_tag:ftb:iron` + `stage:iron` | 阶段维度，参与阶段前缀继承 |
| `kubejs:gold` | `entity_tag:kubejs:gold` + `kubejs_stage:gold` | 与 `stage` 并入同一阶段维度 |
| `nbt:profession_warrior` | `entity_tag:nbt:profession_warrior` + `player_nbt:profession_warrior` | 无需配置 NBT 映射 |

同一标签只注册一次；`/tag remove` 后最多 5 秒内生效（购买/出售终审立即生效，见下）。

## 标签来源

| 来源 ID | 命名空间 | 来源 | 说明 |
| --- | --- | --- | --- |
| `entity_tag` | `minecraft` | 原版 | `/tag` 或任何 `Entity#addTag` 写入的实体标签 |
| `player_nbt` | `nbt` | 原版 | 只按 `nbtMappings` 配置的路径取值，不做全量扫描 |
| `item_component` | `item` | 原版 | 物品组件（仅物品维度） |
| `stage` | `ftb` | 实体标签优先 | 有 `ftb:`/`stage:` 标签时零依赖；否则装了 FTB Library 再逐名查询 |
| `kubejs_stage` | `kubejs` | 实体标签优先 | 有 `kubejs:` 标签时零依赖；否则装了 KubeJS 再枚举 |
| `kubejs_nbt` | `kubejs_nbt` | KubeJS | KubeJS 持久数据（反射，缺失时跳过） |
| `permission` | `luckperms` | LuckPerms | 权限节点与主组；NeoForge 侧看不到 Bukkit 类时不可用 |
| `quest` | `quest` | FTB Quests | `started:` / `done:` / `reward:` 三类原始 ID |

物品维度只对 `item_component` 生效；其余来源只贡献玩家维度。第三方来源全部走反射，缺少模组时自动跳过，不会导致启动失败。

## NBT 映射

`tags.json` 中的 `nbtMappings` 把玩家 PersistentData 的指定路径映射成标签（只读，不修改任何数据）：

```json
"nbtMappings": [
  { "path": "profession", "type": "string", "match": "warrior", "tag": "profession_warrior" },
  { "path": "vip", "type": "boolean", "tag": "vip" },
  { "path": "level", "type": "number", "match": "40", "tag": "level_40" },
  { "path": "data.ranks", "type": "string_list", "match": "beta", "tag": "rank_beta" }
]
```

`type` 支持 `string` / `boolean` / `number` / `string_list`；`match` 省略表示"存在即算"（布尔为 true，列表为非空）。规则产出的标签来源统一为 `player_nbt`，分组按 NBT 玩家数据。

## 功能

- **标签管理**：管理面板新增「标签管理」按钮，查看/新增/删除标签定义与分组，查看来源就绪状态。编辑器按「来源（阶段 / 实体标签 / NBT / 物品 / 权限 / 任务 / 职业 / 自定义）→ 标签 ID → 显示名 → 分组 / 排序」创建；阶段标签默认同时写入 `stage_order.json`（可在编辑器里取消），保存时立即显示“保存中 / 已保存 / 错误码”，服务端回推快照后自动选中新标签。
- **批量打标签**：按作用域（购物城/每日商店/每日收购）筛选商品，多选后执行添加、移除或覆盖；支持预览、二次确认、结果明细与撤销（每作用域保留最近 10 次）。
- **条件与展示策略**：条件树支持 AND/OR/NOT 与标签叶子，最多 32 节点、深度 6。策略三种：
  - `SHOW_IF_MATCH`：不满足条件即不可见（服务端不下发）
  - `LOCK_IF_UNMET`：不满足条件时显示为锁定并给出提示，点击会被拒绝
  - `HIDE_IF_UNMET`：不满足条件即不可见
- **服务端权威判定**：购买/出售在扣款前按最新数据重新判定，客户端缓存无法绕过；判定请求带 nonce 去重。
- **阶段与职业查询**：维度页可配置阶段顺序、职业映射，并查询任一在线玩家的有效标签、测试某件商品对某玩家的判定结果。
- **命令**：`/shoptags`（需要 OP 2）——`status`、`reload`、`player <玩家>`、`test <玩家> <entryId>`。

## 未安装第三方模组时

实体标签与 NBT 映射照常工作；`stage` / `kubejs_stage` 在玩家带有对应前缀标签时也可用。只有真正需要反射的 `kubejs_nbt`、`permission`、`quest` 会被标记为不可用。依赖不可用来源的条件永远不满足，但不会因为缺依赖而崩溃。

标签管理界面的「来源」列显示 命名空间 + 类别（原版标签 / 阶段 / NBT / 物品组件 / 第三方 / 自定义），悬停可看到原始来源 ID。

## 构建

```bat
gradlew.bat build
```

需要先构建 Module-Shop 并产出 `module_shop-1.8.5-api.jar`；默认从 `libs/` 读取，也可用 `-Pmodule_shop_root=...` 或 `-Pmodule_shop_api_jar=...` 指定。

## 限制

- 图形界面依赖 Module-Shop 的 Skia UI；不可用时自动回退到原版控件界面。
- LuckPerms 只有在其 API 对 NeoForge 类加载器可见时可用（通常需要对应的桥接/权限模组）。
- 本模组不改动 Module-Shop 存档结构；所有数据独立存放在自身配置目录。
- NBT 来源只认配置过的路径，不再全量展开：升级后若曾依赖"任意 NBT 键都能当标签"，需要在 `tags.json` 的 `nbtMappings` 里补规则。
- 外部模组直接改 NBT 而不触发任何事件时，普通展示最多 5 秒后刷新；购买/出售/访问终审始终取最新数据。
