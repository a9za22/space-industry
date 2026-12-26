# 协作开发指南（《空间工业：初燃》）

欢迎参与 **《空间工业：初燃》（Space Industry: First Fire）** 模组开发。本文约定双人及小团队日常分支流程、环境配置、本地自检与模块分工，减少合并冲突与环境踩坑。

---

## 一、分支约定与提交流程

- **当前主开发分支**：`feat/v0.5-create-steam`（v0.5 / v0.5.1 最新代码均在此分支；`main` 目前保留 v0.4 历史基线，待 v0.5 整体稳定后再合并）。
- **核心原则**：**禁止直接向集成分支 `push` 或 `force-push`**，所有改动统一通过个人短分支 + Pull Request 合入，保持集成分支随时可编译、测试全绿。

### 日常开发 4 步走

```bash
# 1. 拉取最新集成分支并切出个人任务分支
git fetch origin
git checkout -b feat/<你的名字>-<任务简名> origin/feat/v0.5-create-steam
# 分支前缀建议：feat/（新功能）、fix/（修 Bug）、art/（建模贴图）、docs/（文档）

# 2. 开发并按小步提交（提交信息建议 Conventional Commits，如 feat(visual): ... / fix(core): ...）

# 3. 推送前同步集成分支最新提交并跑本地验收
git fetch origin
git rebase origin/feat/v0.5-create-steam   # 冲突较多时也可用 git merge

# 4. 推送个人分支并在 GitHub 发起 Pull Request（按 PR 模板勾选自检项）
git push -u origin feat/<你的名字>-<任务简名>
```

---

## 二、10 分钟环境搭建

### 前置依赖

1. **Java 21（必需）**：推荐 Azul Zulu 21 或 Eclipse Temurin 21，建议安装在无空格/纯英文路径。
2. **Git**：Windows 请使用官方 Git for Windows（确保 `git --version` 正常）。
3. **Python 3.10+（推荐）**：用于运行跨平台资源校验脚本 `tools/validate_assets.py`。
4. **不需要单独安装 Gradle**：直接使用仓库自带 Wrapper（`.\gradlew.bat` / `./gradlew`，Gradle `9.2.1`）。
5. **首次构建网络**：首次编译需自动下载 Minecraft `1.21.1`、NeoForge `21.1.268`、Create `6.0.10`、Flywheel `1.0.6`、Ponder `1.0.82` 依赖，请确保网络可稳定访问 Maven 仓库。

### 克隆仓库

```bash
git clone -b feat/v0.5-create-steam https://github.com/a9za22/space-industry.git
cd space-industry
```

### 常用构建、测试与试玩命令

Windows PowerShell（若默认 `JAVA_HOME` 不是 JDK 21，先临时切换）：

```powershell
$env:JAVA_HOME = $env:JAVA_HOME_21
$env:Path = "$env:JAVA_HOME_21\bin;$env:Path"

# 1. 纯 Java 物理与运动学核心单测（最快，约 10 秒）
.\gradlew.bat :spaceindustry-core:test

# 2. MC 1.21.1 模型、blockstate、贴图与 PartialModel 引用校验
python tools/validate_assets.py

# 3. NeoForge GameTest 全量回归 + 打包（约 40 秒）
.\gradlew.bat :spaceindustry-neoforge:runGameTestServer :spaceindustry-neoforge:build

# 4. 启动隔离试玩客户端（存档独立在 spaceindustry-neoforge/build/runs/demo-client）
.\gradlew.bat -PisolatedDemoClient :spaceindustry-neoforge:runClient

# 5. 打带自定义版本号的开发测试包（不修改 gradle.properties）
.\gradlew.bat "-Pmod_version=0.5.1-dev.local" :spaceindustry-neoforge:build
```

macOS / Linux 将 `.\gradlew.bat` 替换为 `./gradlew` 即可。

---

## 三、本项目 4 条硬红线（发 PR 前必核对）

1. **专服 / 客户端严格隔离**：
   - 所有 `net.minecraft.client.*` 和 `dev.engine_room.flywheel.*` 渲染代码**必须**放在 `spaceindustry-neoforge/src/main/java/com/spaceindustry/neoforge/client/` 下，且绝不能被服务端代码直接引用。
   - `runGameTestServer` 内置 `gcClassHistogram` 检测，违规会直接红灯。
2. **MC 1.21.1 模型与资源规范**：
   - 方块模型所有 `from`/`to` 坐标必须在 `[-16, 32]` 内；元素 `rotation.angle` 仅允许 `{-45, -22.5, 0, 22.5, 45}`；UV 在 `[0, 16]` 内。
   - 新增 Flywheel `PartialModel` 必须在 `ClientSetup.onRegisterAdditionalModels` 中完成预加载，避免首次启动出现紫黑缺失模型。
   - 任何涉及 `assets/spaceindustry/` 的改动必须通过 `python tools/validate_assets.py`（CI 也会自动检查）。
3. **禁止提交构建产物、存档与敏感信息**：
   - 不要强行 `git add -f` 提交 `.jar`、`.zip`、游戏存档、日志或 API 密钥/Token。
4. **不动历史发布基线与默认版本号**：
   - 保留 `release/v0.5.0-alpha.1/` 与 `gradle.properties` 中的基线 `mod_version` 不变；开发预览包请另建独立目录（如 `release/v0.5.1-dev.1/`）并通过 `-Pmod_version=...` 构建。

---

## 四、推荐分工与防冲突约定

为避免同时修改同一个大文件产生合并冲突，建议按目录或 Issue 认领清晰边界：

| 分工方向 | 负责目录 | 说明 |
| --- | --- | --- |
| **核心物理 / 服务端 / 自动化测试** | `spaceindustry-core/`、`spaceindustry-neoforge/src/main/java/.../{block,compat,demo,event,state,world}/`、`src/gametest/` | 热力学求解、蒸汽回路、Create 兼容、持久化与 GameTest |
| **客户端表现 / 美术建模 / 音效** | `spaceindustry-neoforge/src/main/java/.../client/`、`spaceindustry-neoforge/src/main/resources/assets/spaceindustry/` | Flywheel 视觉、粒子、音效、16×16 贴图、blockstate 与方块模型 |

- **高冲突核心文件**（多人改前请在 Issue 或群里提前打招呼）：
  - `RoomWorldManager.java`
  - `SteamLoopRuntime.java`
  - `FirstFireLayout.java`
  - `ModBlocks.java` / `ModBlockEntities.java` / `ModItems.java`
- **提交范围清晰**：一次 PR 只做一件事（如修一个 Bug 或做一个独立特性），不要把功能修改和大规模格式化/美术替换混在同一笔提交里。

---

## 五、CI 自动检查说明

仓库已配置 GitHub Actions（`.github/workflows/ci.yml`），每次向 `feat/**` 或 `main` 推送/提交 PR 时自动运行：
1. `:spaceindustry-core:test`（JDK 21 纯 Java 核心与运动学单测）；
2. `python tools/validate_assets.py`（全量模型几何、blockstate、贴图与 `PartialModel` 引用校验）。

完整的 NeoForge `runGameTestServer` 与客户端 `runClient` 实机观感请在本地跑通，并在 PR 模板中勾选结果。
