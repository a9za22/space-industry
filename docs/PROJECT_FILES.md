# 《空间工业：初燃》项目文件清单

更新日期：2026-12-26　｜　当前基线：`0.5.0-alpha.1` · 开发预览：`0.5.1-dev.1`（Minecraft `1.21.1` · NeoForge `21.1.268` · Java `21` · Create `6.0.10`）

## v0.5 开发目录

- `spaceindustry-core/src/main` 与 `src/test` 放纯 Java 物理、空间扫描及单测。
- `spaceindustry-neoforge/src/main` 放 Minecraft 适配、运行资源和元数据。`src/gametest` 放独立测试模组与结构模板。
- [v0.5 设计](superpowers/specs/2026-12-22-space-industry-v0.5-create-steam-design.md)、[实施计划](superpowers/plans/2026-12-22-space-industry-v0.5-tdd-plan.md)、[T19/T20 计划](superpowers/plans/2026-12-26-space-industry-v0.5.1-t19-t20.md) 与 [方案 A 美术规范](v0.5-plan-a-art-spec.md) 位于 `docs/`。
- GameTest 在 `spaceindustry-neoforge/build/runs/gametest/` 运行。测试存档、配置与日志由 `build/` 忽略规则覆盖。
- `tools/` 放生成工具，`仿真/` 放离线预演，`release/` 放分版本试玩材料。
- [v0.5.0-alpha.1 试玩说明](../release/v0.5.0-alpha.1/INSTALL.md) 与 [验证报告](../release/v0.5.0-alpha.1/VERIFICATION.md) 保留在 `release/v0.5.0-alpha.1/`；[v0.5.1-dev.1 开发预览说明](../release/v0.5.1-dev.1/INSTALL.md) 与 [验证报告](../release/v0.5.1-dev.1/VERIFICATION.md) 位于 `release/v0.5.1-dev.1/`。本地 JAR、日志、截图和临时测试世界由 Git 忽略。
- `-PisolatedDemoClient` 将开发客户端存档和设置重定向到 `spaceindustry-neoforge/build/runs/demo-client/`。
- `-PisolatedDemoJar` 从 `spaceindustry-neoforge/build/runs/demo-jar-client/mods/` 加载待验 JAR。`tools/Verify-Demo.ps1` 执行整套构建、回归与 JAR 内容检查。
- Create 兼容窄 Mixin：`spaceindustry-neoforge/src/main/java/com/spaceindustry/neoforge/compat/create/mixin/BoilerDataMixin.java`（烈焰人锅炉开关）与 `BasinBlockEntityMixin.java`（搅拌盆加热源开关，导热板 85/150°C 档位）。
- 《初燃·蒸汽双房》示范与自动物流：`demo/FirstFire.java`、`demo/FirstFireLayout.java`、`demo/FirstFireLogistics.java`（矿石带进热工床与烘干床出料至相邻回料漏斗的端点桥接；其余由传送带、可携储存接口、黄铜漏斗过滤与漏斗链完成）。
- 新增自动化覆盖：`src/gametest/java/com/spaceindustry/neoforge/gametest/BasinHeatGameTests.java`、`T18FullEcosystemDemoGameTests.java`（真实机械轴承收割、PSI 连接、黄铜漏斗过滤、烘干、漏斗回炉、压块燃烧与 cut/seal 对照）、`FirstFireSoakGameTests.java`（T19/T20 卸载重载与长稳态），以及 `spaceindustry-core/src/test/java/com/spaceindustry/core/SteamPistonKinematicsTest.java`（维多利亚活塞运动学、精确转速与 2:1 啮合单测）。
- 维多利亚蒸汽与齿轮视觉：`spaceindustry-core/.../visual/SteamPistonKinematics.java`、`spaceindustry-neoforge/.../client/{SteamPistonVisual,ThermalParticleEmitter,ThermalAudioController,ClientSetup}.java`、`blockstates/steam_piston.json` 与 `models/block/steam_piston{,_gear_large,_gear_small,_crank,_conrod,_rod,_flywheel}.json`。

---

## 一、v0.4 历史交付

路径：`release/v0.4.0-alpha.2/`

| 文件 | 大小 | 说明 |
| --- | ---: | --- |
| [release/v0.4.0-alpha.2/spaceindustry-0.4.0-alpha.2.jar](../release/v0.4.0-alpha.2/spaceindustry-0.4.0-alpha.2.jar) | `242,455 B` | 独立安装包，SHA-256：`6c3b54afb6a5e93036f76f7dbadd07c9c58eaf74f1d9451b249882d2207909f5` |
| [release/v0.4.0-alpha.2/INSTALL.md](../release/v0.4.0-alpha.2/INSTALL.md) | — | 安装步骤、运行环境与快速开局指引 |
| [release/v0.4.0-alpha.2/SHA256SUMS.txt](../release/v0.4.0-alpha.2/SHA256SUMS.txt) | — | 交付目录全文件 SHA-256 校验清单 |
| [release/v0.4.0-alpha.2/docs/第一炉.md](../release/v0.4.0-alpha.2/docs/第一炉.md) | `4,080 B` | 试玩与观察员命令手册 |
| [release/v0.4.0-alpha.2/docs/machines-v04.png](../release/v0.4.0-alpha.2/docs/machines-v04.png) | `256,615 B` | 四台设备运行与停机状态图鉴 |
| [release/v0.4.0-alpha.2/docs/阶段2实测.md](../release/v0.4.0-alpha.2/docs/阶段2实测.md) | `3,830 B` | 阶段 2 服务端实测报告 |
| [release/v0.4.0-alpha.2/docs/alpha2-gametest.txt](../release/v0.4.0-alpha.2/docs/alpha2-gametest.txt) | `5,792 B` | 29 项 GameTest 原始指标日志 |
| [release/v0.4.0-alpha.2/docs/空间工业_初燃_Demo_v0.4_方案.md](../release/v0.4.0-alpha.2/docs/空间工业_初燃_Demo_v0.4_方案.md) | `51,027 B` | Demo v0.4 设计评审基线副本 |

> 注意：`spaceindustry-neoforge/build/libs/` 中同时留有 `0.4.0-alpha.1` 旧包与 `0.4.0-alpha.2` 当前包，实装与分发请统一使用 `release/v0.4.0-alpha.2/`。

---

## 二、源码、工具与构建配置

### 根配置与协作说明
- [README.md](../README.md) — 项目总览、构建与试玩入口
- [CONTRIBUTING.md](../CONTRIBUTING.md) — 多人分支流程、JDK 21 环境速查、项目红线与模块分工
- [.github/workflows/ci.yml](../.github/workflows/ci.yml) — GitHub Actions 自动 CI（JDK 21 核心单测 + 资产几何校验）
- [.github/pull_request_template.md](../.github/pull_request_template.md) 与 `.github/ISSUE_TEMPLATE/` — PR 自检清单与任务/缺陷模板
- [tools/validate_assets.py](../tools/validate_assets.py) — 跨平台 MC 1.21.1 模型、blockstate、贴图与 `PartialModel` 校验脚本
- [settings.gradle](../settings.gradle) — 双模块声明（`spaceindustry-core`、`spaceindustry-neoforge`）
- [build.gradle](../build.gradle) — 子项目统一 Java 21 / UTF-8 编译配置
- [gradle.properties](../gradle.properties) — 版本号、NeoForge/Parchment、`COMPAT` 编码与 `moddev_disable_recompilation` 配置
- [gradlew](../gradlew)、[gradlew.bat](../gradlew.bat)、[gradle/wrapper/gradle-wrapper.properties](../gradle/wrapper/gradle-wrapper.properties) — Gradle `9.2.1` Wrapper

### 核心与适配模块
- [spaceindustry-core/build.gradle](../spaceindustry-core/build.gradle) — 纯 Java 21 仿真与空间核模块，JUnit 运行结果在模块 `build/test-results/test/`。
- [spaceindustry-neoforge/build.gradle](../spaceindustry-neoforge/build.gradle) — NeoForge 适配层，包含构件、事件、持久化、客户端表现与 `demo/` 试玩命令。测试源集独立于主 JAR。
- [spaceindustry-neoforge/src/main/templates/META-INF/neoforge.mods.toml](../spaceindustry-neoforge/src/main/templates/META-INF/neoforge.mods.toml) — 模组元数据模板
- [spaceindustry-neoforge/src/main/java/com/spaceindustry/neoforge/SpaceIndustryMod.java](../spaceindustry-neoforge/src/main/java/com/spaceindustry/neoforge/SpaceIndustryMod.java) — 模组主入口

### 资源生成工具
- [tools/MachineArt.java](../tools/MachineArt.java) — 四台设备（炉芯/冶炼台/苗床/烘干台）、压块贴图/模型与图鉴生成器

---

## 三、项目文档（`docs/`）

- [空间工业_初燃_Demo_v0.4_方案.md](空间工业_初燃_Demo_v0.4_方案.md) — Demo v0.4 完整设计方案基线
- [第一炉.md](第一炉.md) — 《第一炉》开局与观察员操作手册
- [阶段2实测.md](阶段2实测.md) — 阶段 2 服务端实测报告（T04/T05/T06/T13）
- [alpha2-gametest.txt](alpha2-gametest.txt) — 阶段 2 原始 GameTest 指标输出
- [machines-v04.png](machines-v04.png) — 设备运行/停机状态对照图鉴
- [superpowers/plans/2026-12-22-first-fire.md](superpowers/plans/2026-12-22-first-fire.md) — 阶段 2 实施记录
- [PROJECT_FILES.md](PROJECT_FILES.md) — 本文（全项目文件清单）

---

## 四、历史审计与仿真基线（保持原路径，兼容知识库引用）

- [空间工业_初燃_Demo_v0.2_审计.md](../空间工业_初燃_Demo_v0.2_审计.md) — Demo v0.2 审计
- [空间工业_初燃_Demo_v0.3_审计.md](../空间工业_初燃_Demo_v0.3_审计.md) — Demo v0.3 审计
- [仿真/sim_v03.py](../仿真/sim_v03.py) — v0.3 双房逐子步离线仿真脚本
- [仿真/verify_v04.py](../仿真/verify_v04.py) — v0.4 候选参数整套预演脚本

> 外部只读原稿（不在本仓库内，未移动）：`D:\空间工业_初燃_Demo_v0.1_方案.md`、`D:\空间工业_初燃_Demo_v0.2_方案.md`、`D:\空间工业_初燃_Demo_v0.3_方案.md`、`D:\空间工业_初燃_Demo_v0.4_方案.md`。

---

## 五、构建输出与运行临时目录（Git 已忽略）

- `spaceindustry-neoforge/build/libs/` 与 `spaceindustry-core/build/libs/` — 模块构建输出。
- `.gradle/`、`build/`、`spaceindustry-neoforge/run/` — Gradle 缓存、编译输出与既有开发运行目录。
- `.superpowers/` — 本机调度简报和审查草稿。
