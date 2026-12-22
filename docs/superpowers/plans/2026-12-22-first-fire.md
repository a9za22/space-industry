# 双房生产试玩 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**目标** 在 §7 布局内用实际物品完成原铁冶炼与小麦压块回炉。版本为 MC 1.21.1、NeoForge 21.1.268 和 Java 21。

**架构** 由 RoomWorldManager 按 5 刻统一调用设备。方块实体持有可见槽、锁定原料和进度，核心状态机按子步计算，热网络只接收净热量。美术与地图可独立制作。

- [x] 在 SpaceIndustryGameTests 加入真实漏斗和存读测试，先复现设备没有容器。
- [x] 在 block 和 registry 实现 WorldlyContainer、手动交互、拆机和压块注册，复用 core/sim 的燃烧、批次和种植逻辑。
- [x] 在 state 接入设备热量、挂起、破封及诊断，核验在制批次与余燃只结算一次。
- [x] 在 demo 实现安全空地生成和限量补给，在 assets 中加入设备两态模型与压块，对照说明验证。
- [x] 用 JDK 21 运行 .\gradlew.bat :spaceindustry-core:test :spaceindustry-neoforge:runGameTestServer :spaceindustry-neoforge:build --offline --no-daemon，检查资源和独立包。真人盲测单列。
