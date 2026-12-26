# 《空间工业：初燃》v0.5.1-dev.1 验证与验收报告

- **验证日期**：2026-12-26
- **代码分支**：`feat/v0.5-create-steam`
  - 基线提交：`e512c2e`（方案 A 美术资源，保留 [`release/v0.5.0-alpha.1/`](../v0.5.0-alpha.1/) 未改动）
  - T19/T20 提交：`fbbdfc6`（`fix(neoforge): complete T19 piston safe stop/rebind and T20 PSI duplicate-notify guard`）
  - 视觉增强与交付文档：紧随 `fbbdfc6` 单独提交
- **构建产物**：`spaceindustry-0.5.1-dev.1.jar`（`529,658 B`，`335` 条目，SHA-256：`63a13fc6a1e9c8beed9739b14a5a929df669c72e3279968532771cb5693a35ec`）
- **工具链**：Azul Zulu OpenJDK `21.0.13.1+2-LTS` · Gradle `9.2.1` · NeoForge `21.1.268` · Create `6.0.10` · Flywheel `1.0.6` · Ponder `1.0.82`

---

## 一、自动化验收结果（当前最终代码树）

| 验证项 | 命令 / 工具 | 结果 | 关键证据 |
| --- | --- | --- | --- |
| Core 纯物理与运动学单测 | `:spaceindustry-core:test --rerun-tasks` | **PASS** | **16 suites / 86 tests / 0 failures / 0 errors / 0 skipped**（原 82 项 + 新增 `SteamPistonKinematicsTest` 4 项：精确 `60 RPM = 2π rad / 20 ticks`、RPM 变化零相位跳变、360° 全圆 `2:1` 啮合与连杆闭合精度 `<1e-9`、五状态切换与双侧冲程触发） |
| NeoForge GameTest 套件 | `:spaceindustry-neoforge:runGameTestServer` | **PASS** | **79/79 全部通过**（`5.798 s`，含专服零 `client.*`/Flywheel 类加载隔离、`BasinHeat`、`T17`、`T18`、T19/T20 全部回归） |
| 资产与 MC 1.21.1 几何校验 | `validate_assets.py` | **PASS** | **34 models / 10 blockstates / 9 `PartialModel` 引用 / `ERRORS=0`**（坐标全在 `[-16,32]`、旋转角全在 `{-45,-22.5,0,22.5,45}`、贴图/父模型继承/UV 全合法） |
| 开发包构建与内容扫描 | `-Pmod_version=0.5.1-dev.1 :spaceindustry-neoforge:build` | **PASS** | `spaceindustry-0.5.1-dev.1.jar` **`529,658 B`** / **`335` entries**；新增 `SteamPistonKinematics.class` 及全部 8 份活塞模型/blockstate 均在包内；无 `gametest`/`empty_*`/`burner_core`/`heat_grille`/Create/Flywheel 混入（`biomass_briquette` 为 v0.5 现役热烘压块物品） |
| 客户端运行目录准备 | `:spaceindustry-neoforge:prepareClientRun` | **PASS** | 成功生成客户端运行配置与类路径 |
| 独立专服启动冒烟 | `-Pmod_version=0.5.1-dev.1 :spaceindustry-neoforge:runServer` | **PASS（启动）** | 加载 `Space Industry: First Fire 0.5.1-dev.1`（不加载 `spaceindustry_gametest`），`Done (0.450s)!`；零模组/客户端/Flywheel/Mixin 报错（仅 offline 测试环境 Mojang Yggdrasil 公钥 HTTPS 握手失败告警；Gradle daemon 未向子进程转发标准输入 `stop`，超时回收进程） |

---

## 二、T19/T20 长测、卸载重载与历史门禁证据汇总

以下日志完整保留在交接证据目录 `C:\Users\1\Documents\Codex\2026-12-25\new-chat-6\t19-t20\`（未覆盖、未删改）：

| 运行记录 | 用例与时长 | 结果 | 源码一致性（对照 `fbbdfc6`） | 关键指标与边界说明 |
| --- | --- | --- | --- | --- |
| `native-long.log` | 3 小时原生回炉长测（216,000 ticks，6m 57s） | **PASS（1/1）** | **230/230 完全一致** | `iron=1078`，`input=1084`，`loaded=214708`，`starts=91`，`frozen=856`，`dry=0`，`pulses=0`，`massKg=18.000000000048495`，`ventedKg=0.0`，`maxErrorKg=4.85e-11` |
| `hour-final-b.log` | 1 小时压测 B（72,000 ticks，3m 48s） | **PASS（1/1）** | **230/230 完全一致** | `iron=358`，`harvest=25`，`underLoadTicks=71359`，`staleBeltTicks=0`，`protectionTrips=0`，`dryTicks=0`，`frozenTicks=270`，`overTicks=125`，`skippedPSI=0`，`deliveredPSI=3275`，`total=18.000000000015635 kg`，`maxBalanceErrU=9.92e-9` |
| `hour-final-a.log` | 1 小时压测 A（72,000 ticks，3m 42s） | **PASS（1/1）** | 229/230（仅测试类微调，**0 生产代码差异**） | `iron=358`，`harvest=27`，`underLoadTicks=71319`，`staleBeltTicks=0`，`protectionTrips=0`，`dryTicks=0`，`skippedPSI=0`，`deliveredPSI=3275`，`maxBalanceErrU=1.06e-8` |
| `long-final.log` | 3 小时压测（216,000 ticks，7m 1s） | **PASS（1/1）** | 229/230（0 生产代码差异） | `iron=1078`，`harvest=89`，`underLoadTicks=214642`，`staleBeltTicks=0`，`protectionTrips=0`，`dryTicks=0`，`vented=0`，`skippedPSI=0`，`deliveredPSI=9790`，`maxBalanceErrU=3.78e-8` |
| `reload-final1.log` | 3 轮真实卸载/重载（31s） | **PASS（1/1）** | 229/230（0 生产代码差异） | 3 轮卸载重载后持续产锭（`reload=2 iron=4 pump=36.0 shaft=48.99894`；`reload=3 iron=6 pump=36.0 shaft=48.81767`；`massKg=18.000000000000224`） |
| `gate-4.log` | 全量 GameTest 门禁（36s） | **PASS（79/79）** | 229/230（0 生产代码差异） | `All 79 required tests passed :)`（`5.279 s`） |
| `gate-3.log` | 历史门禁记录（37s） | **FAIL（78/79）** | 历史记录（如实保留） | `partialrescanwithunloadedmiddlechunkkeepsspanningloopfrozenintact` 曾报 `"registered spanning loop must be ready while chunks A, B and C are loaded"`（区块加载时序竞争）；后续 `gate-4` 及本次两轮独立 `--rerun-tasks` 回归均 **79/79 通过** |
| `pulse-1.log` | 16,000 ticks 脉冲测试（1m 9s） | **PASS（1/1）** | **非最终快照（9 文件差异）** | 跑在最终 9 文件清理之前，仅作为阶段性参考，不计作终版代码等价证据 |
| 独立 T19/T20 终版回归（本会话） | `-Pmod_version=0.5.1-dev.t19-t20`（42s） | **PASS** | `fbbdfc6` 完全一致 | Core **82/82**、GameTest **79/79**（`5.615 s`）、JAR `512,458 B` / `324` entries / 0 违规、`prepareClientRun` 通过 |

### 诚实边界与负例说明

- **外部供料边界（非无人值守自持）**：`hour-final-a/b`、`long-final`、`native-long` 均由测试框架按需外部补煤、补原铁并取走成品铁锭，用于验证长稳态数值守恒、Create 动力防断链与 PSI 防抖，**不代表无外部燃料补给的完全无人值守自持**。
- **范围边界**：本版不包含 T21（真实负载计量）、T22/T23，未修改任何物理公式/常数、Create 保护逻辑、仓库公开状态、默认分支或 `release/v0.5.0-alpha.1/` 基线。

---

## 三、待人工实机客户端验证项（本轮未启动游戏 GUI）

以下视觉与渲染项已完成纯数学单测、JSON 几何校验、Flywheel API 编译与 `prepareClientRun`，但**尚未在真实图形客户端截屏验收**，请实机试玩时逐项确认：

1. **三轴活塞（`axis=x/y/z`）实机观感**：确认 `axis=z` 底座不再直立错位，16 齿黄铜主齿轮与 8 齿副齿轮反向咬合清晰、无穿模/缺面/紫黑缺失贴图。
2. **连杆与飞轮动画流畅度**：确认偏心曲柄销与连杆大头紧贴同步，十字头活塞杆在缸口平稳往复，圆形八辐飞轮无跳帧或 20 倍超速现象。
3. **五态视觉与粒子/音效节奏**：核对启动加速与冷凝白汽、带载双侧交替喷汽与音效同步、泄压阀 4–6 格高柱直冲蒸汽羽流、喘振微颤与红热着色、停机惯性滑行静止。
4. **光影与可选兼容模组**：在 Iris / SolisShader 开关下检查 Flywheel 动件光照、黑体自发光层与粒子渲染；Cold Sweat / Tough As Nails 兼容仍需在装有对应模组的客户端另测。
