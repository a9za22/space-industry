# 《空间工业：初燃》（Space Industry: First Fire）

Minecraft 1.21.1 · NeoForge · Java 21 独立工业模组。

让建筑成为机器，让玩家亲手找出工厂失衡的原因。

炉排加热西室，热工床冶炼原铁，蒸发壁和冷凝管排给 Create 活塞供汽。隔墙风门与冷凝余热给东室温室供暖。改一段屋顶、调一次风门或暂停原矿补给，都能改变双房的温度、压力和产量。

## 试玩《初燃·蒸汽双房》 · 0.5.0-alpha.1

新建 Minecraft 1.21.1、NeoForge 21.1.268、Create 6.0.10 的 Java 21 测试实例。进入允许命令的超平坦新世界，在空地执行 `/firstfire build`，随后执行 `/firstfire start`。示范的西室矿石带、东室机械轴承收割与黄铜漏斗过滤烘干回炉链会自动运行；`/firstfire cut`、`seal`、`unseal`、`stop` 用于观察室温、风门热流、背压与蒸汽动力变化。试玩顺序、依赖和操作边界见 [安装与试玩](release/v0.5.0-alpha.1/INSTALL.md)，版本证据见 [验证报告](release/v0.5.0-alpha.1/VERIFICATION.md)。

`spaceindustry-common.toml` 提供两个默认关闭的 Create 兼容开关：`disableVanillaBlazeBoilers` 让烈焰人燃烧室退出锅炉供热，`replaceBlazeBurnerForBasin` 让搅拌盆忽略烈焰人燃烧室并改由导热板供热（85°C 起支持加热配方，150°C 起支持超热配方）。

开发文档见 [v0.5 设计](docs/superpowers/specs/2026-12-22-space-industry-v0.5-create-steam-design.md)、[实施计划](docs/superpowers/plans/2026-12-22-space-industry-v0.5-tdd-plan.md)、[协作开发指南](CONTRIBUTING.md) 及 [项目目录](docs/PROJECT_FILES.md)。最新开发预览见 [v0.5.1-dev.1 说明](release/v0.5.1-dev.1/INSTALL.md) 与 [验证报告](release/v0.5.1-dev.1/VERIFICATION.md)。

### 历史试玩《第一炉》 · 0.4.0-alpha.3

原版《第一炉》保留在标签 `v0.4.0-alpha.3`。旧版材料见 [开局与补给命令](docs/第一炉.md)、[设备图鉴](docs/machines-v04.png) 和 [服务端实测](docs/阶段2实测.md)。

## 模块结构

- `spaceindustry-core`：纯 Java 21 核心库（零 Minecraft/NeoForge 依赖），负责空间抽象、房间扫描、隐式热网络求解、燃料循环、生产结算、守恒账本与模型基准测试。
- `spaceindustry-neoforge`：NeoForge 1.21.1 适配层（Mod ID：`spaceindustry`），负责方块/分析仪注册、世界采样、脏标重扫、区块挂起、`SavedData` 持久化、诊断反馈与服务端 GameTest。

## 历史方案与审计

- v0.4 基线：[docs/空间工业_初燃_Demo_v0.4_方案.md](docs/空间工业_初燃_Demo_v0.4_方案.md)
- 历史审计：[空间工业_初燃_Demo_v0.2_审计.md](空间工业_初燃_Demo_v0.2_审计.md)、[空间工业_初燃_Demo_v0.3_审计.md](空间工业_初燃_Demo_v0.3_审计.md)
- Python 预演脚本：`仿真/sim_v03.py`、`仿真/verify_v04.py`

## 构建与测试（需 JDK 21）

若本机默认 `JAVA_HOME` 不是 JDK 21，请先在当前 shell 指向 JDK 21（例如使用 `JAVA_HOME_21`）：

```powershell
$env:JAVA_HOME = $env:JAVA_HOME_21
$env:Path = "$env:JAVA_HOME_21\bin;$env:Path"

# 纯 Java 核心测试
.\gradlew.bat :spaceindustry-core:test

# MC 1.21.1 模型、贴图与 PartialModel 校验
python tools/validate_assets.py

# NeoForge GameTest（独立运行目录）与模组打包
.\gradlew.bat :spaceindustry-neoforge:runGameTestServer :spaceindustry-neoforge:build

# 独立客户端测试目录，游戏存档位于模块 build/runs/demo-client
.\gradlew.bat -PisolatedDemoClient :spaceindustry-neoforge:runClient
```

## 多人协作

团队协作者请先阅读 [CONTRIBUTING.md](CONTRIBUTING.md)，当前活跃开发分支为 `feat/v0.5-create-steam`，请基于该分支切出个人任务分支并通过 Pull Request 合入。
