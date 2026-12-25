# 《初燃·蒸汽双房》交付验证

2026-12-24 · `feat/v0.5-create-steam` · 自动验收基线 `a72147c`

## 构建与回归

| 检查 | 实测 |
| --- | --- |
| JDK | Zulu 21.0.13.1 |
| 纯 Java 核心 | 15 组，82 项通过，零失败和跳过 |
| NeoForge GameTest | 73 项通过，含蒸汽、热风、温室、锅炉/搅拌盆开关、真实机械收割与固定物流回炉 T18 |
| NeoForge build | 15 个任务全部重新执行，构建成功 |
| 发布 JAR | 506,535 B，322 条目（含方案 A 全量美术资源）。GameTest 代码、结构模板、嵌入 Create/Flywheel 均零命中 |
| 版本 | Minecraft 1.21.1 / NeoForge 21.1.268 / Create 6.0.10 / Flywheel 1.0.6 / Ponder 1.0.82 |

运行了 `pwsh -File tools/Verify-Demo.ps1`。脚本的实际 Gradle 调用如下。

```powershell
.\gradlew.bat :spaceindustry-core:test :spaceindustry-neoforge:runGameTestServer :spaceindustry-neoforge:build --rerun-tasks --console=plain
```

本地安装包为 `spaceindustry-0.5.0-alpha.1.jar`，大小 `506,535 B`，SHA-256 见 [SHA256SUMS.txt](SHA256SUMS.txt)。最新全量日志为 `evidence/verification-20261225-083130-131.log`（上一轮为 `evidence/verification-20261224-030259-397.log`；`evidence/` 由忽略规则覆盖，本机保留；旧轮证据未删除）。

## 2026-12-25 增量更新：方案 A 美术与建模资源落地

- 落地 [docs/v0.5-plan-a-art-spec.md](../../docs/v0.5-plan-a-art-spec.md)（Create 6.0 蒸汽黄铜工坊风）及 `plan_a_adapted.zip` 全部 58 个条目：1 份 `firebox_grate.json` 方块状态（`blackbody_level=0` 与 `1..15` 分模型）、18 份方块/部件模型（含新增 `firebox_grate_lit`、`condenser_bank_port`、`evaporator_casing_flange`）、11 份物品模型与 27 张 16×16 贴图（含 `textures/block/shared/` 公共材质与独立 `*_glow.png`）。
- 自动化校验结果：55 个资源 JSON 解析 0 错，19 个方块模型 MC 1.21.1 坐标/旋转角/UV 约束 0 错，0 缺失模型引用，0 缺失贴图引用，29 张 PNG 全部为有效 16×16 图像；与现有 `BlackbodyTintProvider`（独立 `_glow` `tintindex: 0`）、`ThermalHearthBedRenderer`（`SLAB_TOP_Y=0.27f` 对齐 `4/16` 盘面）和 Flywheel 视觉类坐标兼容，无需改动 Java 代码。
- 重跑 `pwsh -File tools/Verify-Demo.ps1` 与 `:spaceindustry-neoforge:prepareClientRun` 全绿：Core `82/82`（15 组）、GameTest `73/73`（5.318 s）、新 JAR `506,535 B` / `322 条目`（内含 `29 PNG / 19 block models / 12 item models / 10 blockstates`，0 违规项）。客户端实机视觉与光影仍待人工启动确认。

## Task 12：搅拌盆加热源开关

- `spaceindustry-common.toml` 新增独立开关 `replaceBlazeBurnerForBasin`，默认 `false`。`BasinBlockEntityMixin` 只包装 `BasinBlockEntity` 的盆底热源查询，不改其他方块或 Create 的常规热源判定。
- 开启后，搅拌盆忽略精确匹配的 Create 烈焰人燃烧室；导热板按 `BlackbodyGlow` 同步档供热：`>= 9`（85°C 起）支持加热配方，`>= 15`（150°C 起）支持超热配方，其余为无热。关闭后导热板不供热，烈焰人燃烧室恢复原判定。其他热源仍走 Create 原逻辑。
- `BasinHeatGameTests` 两项覆盖：`basinAndBoilerTogglesAreIndependent` 验证盆地开关与锅炉开关互不干扰、熔岩被动热源仍为 `SMOULDERING`；`basinRecipesFollowConductivePlateHeatBands` 实测 84.9/85/149.9/150/35°C 配方匹配与关闭开关后导热板失效。原有 `BlazeBoilerAndCompatGameTests` 继续覆盖烈焰人锅炉开关与兼容桥。

## Task 13：真实 Create 收割与固定物流回炉

- `/firstfire build` 构造 15×5×8 双房并预留地板下收割马达空位；`FirstFireLogistics` 只在两个低矮热工床端点做桥接（西室矿石带末端送入冶炼床、东室烘干床成品进入相邻回料漏斗）。中间运输由真实 Create/原版方块驱动：机械轴承 + 随动木桶 + 机械收割机、可携储存接口、黄铜漏斗（小麦过滤）、东室入口漏斗链、热工床烘干、地面与隔墙回料漏斗链、炉排燃烧；矿石带单独由 Create 传送带运行。
- T18 不再由测试手动调用收割/投料/投压块，`/firstfire start` 后由真实方块实体自动完成。测试逐 tick 观察并断言：PSI 进入连接/传输、随动桶出现小麦与种子、入口漏斗链出现小麦、烘干床进入加工、回料漏斗链出现压块、炉排出现/点燃压块；同时断言种子留在随动桶且未进入入口漏斗链，验证黄铜漏斗过滤。最终还断言外侧热风鼓风机把置物台原铁加工为铁锭。
- 全量重跑实测：tick 711 锁定稳态（西室 `116.17°C`、东室 `38.07°C`、`23.76 SU`、轴 `48.56 RPM`、泵 `36.0`）；小麦经真实随机刻成熟；tick 956 烘干启动；tick 1652 压块到达炉排。首块煤在 1600 tick 燃尽后第二块煤继续燃烧，压块在槽内等待至 tick 3203 被炉排优先点燃并触发 `/firstfire cut`（西室 `122.95°C`、东室 `42.66°C`、`17.08 SU`、泄压 `0.0405`）。断矿后风门热流与泄压成立（西室 `121.59°C`、东室 `42.83°C`、`20.80 SU`、`P_low 12.69 kPa`），随后 `/firstfire seal` 替换天窗：输出跌至 `0.124 SU`、`P_low 63.93 kPa`、`surging=true`，封窗峰值东室 `43.17°C`（tick 3331）；测试再执行 `/firstfire unseal` 与 `/firstfire stop` 并确认玻璃复原、两路补给锁住。冷态回水、双房稳态区间、锅炉开关开启时仍供能、热风冶炼和 T18 全部里程碑断言通过。
- 测试采用单一 ticker 状态机并等待自然燃料结算，超时设为 7000 tick，不要求首批压块必须抢在首块煤燃尽前到达；GameTest 本轮 73 项全部通过（约 6 s）。

## 自动验收与人工验收边界

- 本轮（2026-12-24）只运行服务端 GameTest、核心单测与构建，未启动游戏客户端 GUI。自动测试覆盖服务端物理/物流/协议/方块实体链路，不等同于客户端视觉验收。
- 仍需人工客户端逐项确认：活塞节奏与喘振表现、压力表/温度表指针、蒸汽雾与哨声/爆裂音效、风门旋转、炉排/热工床三维物品与热部件变色、黄铜漏斗/可携接口/收割机在实际客户端中的动画与碰撞观感，以及 Iris/SolisShader 兼容矩阵。
- 可选生存温度模组桥（Cold Sweat、Tough As Nails）仍以两者均缺席的环境通过；带模组实装的兼容性需单独验收。不同整合包的热源/物流平衡与持续自给也需独立试玩。
- `evidence/` 保留了前一轮开发客户端/独立 JAR 启动日志、截图与旧 JAR 证据，可作历史参考；它们对应的旧 JAR SHA 与本轮新包不同，不替代本轮客户端验收。

## 调试与目录验收

- 修复 T18 在 `runAtTickTime` 回调内注册新 `onEachTick` 导致 `GameTestInfo` 调度表迭代冲突的问题；改为测试体启动时注册一个 ticker，所有固定检查点仅做只读日志/断言。
- 验证真实收割器与固定物流期间修正了 PSI 卸料路径：固定 PSI 正前方放置过滤小麦的 Create 黄铜漏斗，种子留在随动木桶，避免原版漏斗链路混入种子；同时确认 Create 可携储存接口在旋转轴承上的连接窗口与真实漏斗/热工床/炉排结算时序。
- 保持 `core` 纯 Java 和 `neoforge` 游戏适配边界。生产资源、GameTest 伴随模组与结构模板分属主源集和独立测试源集。GameTest 元数据在构建时取项目版本。JAR 内容检查验证 `BasinBlockEntityMixin`、`FirstFireLogistics`、`BoilerDataMixin` 等条目存在且无禁用项。
- 索引见 [docs/PROJECT_FILES.md](../../docs/PROJECT_FILES.md)。历史审计和 v0.4 试玩资料沿用原路径。Gradle、运行世界、原始日志、截图与 JAR 由忽略规则覆盖。

## Git 与清理

- 本地交付提交 `9cf5d3a909752505b23d3cb2de5bee840b6d2e84`（24 文件，含本报告、`INSTALL.md`、`SHA256SUMS.txt` 与验证脚本）已非强制推送至 `origin/feat/v0.5-create-steam`，推送后 `git ls-remote` 核对远端分支 SHA 与本地一致。随后仅补记本节的文档收尾提交再次非强制推送，远端最终 SHA 以最终交付回执为准。
- 名称标签 `v0.4.0-alpha.3` 已备份推送（tag 对象 `3127ca8e2ddb16e41d8533f66520b5c6c41d6152`，指向提交 `30433fe`）；本地 `main` 与远端 `main`（`8fa78b74e7a04b7db4ada2c1ce0a763ccab4f876`）均未合并、未改动，未发布 GitHub Release。
- 远端 SHA 核对通过后仅清理项目内明确可重建的 Gradle 临时目录：`spaceindustry-core/build/tmp`（18 文件，116,745 B）与 `spaceindustry-neoforge/build/tmp`（66 文件，12,298,670 B）。未运行 `git clean -fdx`。
- 保留 `.git`、本地分支与标签、`.gradle`、`.superpowers`、根 `build/` 下的历史日志与知识库备份、`spaceindustry-neoforge/build/runs/` 运行目录、模块其余构建产物、`release/v0.5.0-alpha.1/` 内最终 JAR（491,582 B）、文档与 24 个本地证据文件；未触碰其他仓库或用户存档。
