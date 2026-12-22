# 《空间工业：初燃》0.4.0-alpha.2 安装与试玩说明

- **模组文件**：`spaceindustry-0.4.0-alpha.2.jar`
- **Mod ID**：`spaceindustry`
- **版本**：`0.4.0-alpha.2`（`242,455 B`，SHA-256：`6c3b54afb6a5e93036f76f7dbadd07c9c58eaf74f1d9451b249882d2207909f5`）
- **运行环境**：Minecraft `1.21.1` · NeoForge `21.1.268` · Java `21`（零外部前置模组依赖）

## 安装步骤

1. 打开目标 Minecraft `1.21.1` / NeoForge `21.1.268` 实例的 `mods/` 目录。
2. 将 [spaceindustry-0.4.0-alpha.2.jar](spaceindustry-0.4.0-alpha.2.jar) 复制到该目录。
3. 确保同一 `mods/` 目录内仅保留这一版 `spaceindustry-*.jar`，不要与 `0.4.0-alpha.1` 或其他旧版并存。
4. 启动游戏即可。

## 快速开局

1. 创建一个**允许命令**的**超平坦**主世界测试存档。
2. 在平坦空地由权限等级 2 及以上的观察员执行 `/firstfire build`。
3. 建筑固定向东生成，前往冶炼室西门外北侧桶取初始物资（南侧桶留作故障恢复）。
4. 完整开局步骤、漏斗接法与 `/firstfire start|cut|stop` 补给命令见 [docs/第一炉.md](docs/第一炉.md)。

## 交付目录文件清单

- [spaceindustry-0.4.0-alpha.2.jar](spaceindustry-0.4.0-alpha.2.jar) — 独立模组安装包（自包含 `spaceindustry-core` 与 `spaceindustry-neoforge`）
- [SHA256SUMS.txt](SHA256SUMS.txt) — 交付目录内全部文件的 SHA-256 校验值
- [docs/第一炉.md](docs/第一炉.md) — 双房试玩与观察员命令手册
- [docs/machines-v04.png](docs/machines-v04.png) — 四台设备运行与停机状态图鉴
- [docs/阶段2实测.md](docs/阶段2实测.md) — 阶段 2 服务端实测报告（T04/T05/T06/T13）
- [docs/alpha2-gametest.txt](docs/alpha2-gametest.txt) — 本次 29 项 GameTest 原始指标日志
- [docs/空间工业_初燃_Demo_v0.4_方案.md](docs/空间工业_初燃_Demo_v0.4_方案.md) — Demo v0.4 完整设计方案
