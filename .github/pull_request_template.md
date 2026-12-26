## 变更摘要

<!-- 用 1-3 句话说明本次 PR 解决什么问题或新增什么功能 -->

关联 Issue：#

## 改动范围

- [ ] `spaceindustry-core`（物理 / 空间扫描 / 运动学纯 Java 核心）
- [ ] `spaceindustry-neoforge` 服务端与逻辑（方块 / 回路 / Create 兼容 / 持久化）
- [ ] `spaceindustry-neoforge` 客户端与表现（Flywheel / 粒子 / 音效 / 模型贴图）
- [ ] GameTest / 单元测试
- [ ] 文档 / 交付说明

## 提交前自检

- [ ] 已在本地通过 `.\gradlew.bat :spaceindustry-core:test`
- [ ] 已在本地通过 `python tools/validate_assets.py`（模型/贴图/PartialModel 零错误）
- [ ] 已在本地通过 `.\gradlew.bat :spaceindustry-neoforge:runGameTestServer :spaceindustry-neoforge:build`（或说明跳过原因）
- [ ] 客户端与 Flywheel 类严格留在 `com.spaceindustry.neoforge.client.*`，无专服类加载污染
- [ ] 未改动历史发布目录 `release/v0.5.0-alpha.1/` 及 `gradle.properties` 默认基线版本号
- [ ] 未误提交 `.jar`、`.zip`、测试存档、日志或敏感凭据

## 实机视觉 / 试玩说明（涉及渲染、模型、玩法时填写）

- [ ] 已在 `-PisolatedDemoClient` 实机核对（附截图或关键现象）
- [ ] 仅完成自动化校验，GUI 实机核对待对方复测
