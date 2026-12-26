---
name: 开发任务 / 分工卡片
about: 拆解并认领单个开发或美术任务，明确涉及目录避免多人冲突
title: "[Task] "
labels: enhancement
---

## 任务目标

<!-- 简述本任务要完成的功能、表现或重构目标 -->

## 预计改动目录 / 文件

<!-- 提前标出涉及模块，避免和另一位成员同时修改同一核心文件 -->
- 目录：
- 是否触及高冲突文件（`RoomWorldManager` / `SteamLoopRuntime` / `FirstFireLayout` / `ModBlocks`）：否 / 是（说明）

## 验收标准

- [ ] 核心单测或 GameTest 覆盖并全部通过
- [ ] 资产校验 `python tools/validate_assets.py` 通过（如涉及模型/贴图）
- [ ] 客户端实机核对项（如涉及视觉/玩法）：
