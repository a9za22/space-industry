# 《空间工业：初燃》（Space Industry: First Fire）

Minecraft 1.21.1 · NeoForge · Java 21 独立工业模组。

让建筑成为机器，让玩家亲手找出工厂失衡的原因。

## 模块结构

- `spaceindustry-core`：纯 Java 21 核心库（零 Minecraft/NeoForge 依赖），负责空间抽象、房间扫描、隐式热网络求解、燃料循环、生产结算、守恒账本与模型基准测试。
- `spaceindustry-neoforge`：NeoForge 1.21.1 适配层（Mod ID：`spaceindustry`），负责方块/分析仪注册、世界采样、脏标重扫、区块挂起、`SavedData` 持久化、诊断反馈与服务端 GameTest。

## 方案与审计

- 当前基线：[docs/空间工业_初燃_Demo_v0.4_方案.md](docs/空间工业_初燃_Demo_v0.4_方案.md)
- 历史审计：[空间工业_初燃_Demo_v0.2_审计.md](空间工业_初燃_Demo_v0.2_审计.md)、[空间工业_初燃_Demo_v0.3_审计.md](空间工业_初燃_Demo_v0.3_审计.md)
- Python 预演脚本：`仿真/sim_v03.py`、`仿真/verify_v04.py`

## 构建与测试（需 JDK 21）

若本机默认 `JAVA_HOME` 不是 JDK 21，请先在当前 shell 指向 JDK 21（例如使用 `JAVA_HOME_21`）：

```powershell
$env:JAVA_HOME = $env:JAVA_HOME_21
$env:Path = "$env:JAVA_HOME_21\bin;$env:Path"

# 阶段 0：纯 Java 核心测试（T01-T06, T09, T11-T13）
.\gradlew.bat :spaceindustry-core:test

# 阶段 1：NeoForge GameTest 与模组打包
.\gradlew.bat :spaceindustry-neoforge:runGameTestServer :spaceindustry-neoforge:build
```
