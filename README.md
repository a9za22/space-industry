# 《空间工业：初燃》（Space Industry: First Fire）

Minecraft 1.21.1 · NeoForge · Java 21 独立工业模组。

让建筑成为机器，让玩家亲手找出工厂失衡的原因。

炉芯把热量送进冶炼房，隔墙格栅再把余热送给温室。房间大小、围护材料和天窗位置决定热量去哪、能留多久，以及两间房能否同时工作。即使设备完全一样，改一段屋顶或改变两间房的连接也会改变生产表现。

## 当前开发与历史试玩

`feat/v0.5-create-steam` 使用 Minecraft 1.21.1、NeoForge 21.1.268 和 Create 6.0.10。见 [v0.5 设计](docs/superpowers/specs/2026-12-22-space-industry-v0.5-create-steam-design.md)、[实施计划](docs/superpowers/plans/2026-12-22-space-industry-v0.5-tdd-plan.md) 及 [项目目录](docs/PROJECT_FILES.md)。

### 历史试玩《第一炉》 · 0.4.0-alpha.3

将 `spaceindustry-neoforge/build/libs/spaceindustry-0.4.0-alpha.3.jar` 放进 Minecraft 1.21.1、NeoForge 21.1.268 测试实例的 `mods` 目录。只保留一个版本。可在允许命令的超平坦新世界找空地，执行 `/firstfire build`，到东侧西门外的北桶取物资。

[开局与补给命令](docs/第一炉.md) · [设备图鉴](docs/machines-v04.png) · [服务端实测](docs/阶段2实测.md)

第一轮先用分析仪观察两间房，调格栅并试一次建筑改造。小麦压块回炉可以在两间房稳定后再接。

![初燃设备运行和停机对照](docs/machines-v04.png)

图鉴由 [MachineArt.java](tools/MachineArt.java) 和方块模型共用几何数据生成。需重新生成资源时，在仓库根目录用 JDK 21 运行 `java tools/MachineArt.java`。该操作会重写四台设备、压块的模型贴图与图鉴。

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

# NeoForge GameTest（独立运行目录）与模组打包
.\gradlew.bat :spaceindustry-neoforge:runGameTestServer :spaceindustry-neoforge:build
```
