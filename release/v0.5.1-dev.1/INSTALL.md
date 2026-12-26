# 《空间工业：初燃》v0.5.1-dev.1 开发预览包安装与试玩说明

> **版本定位**：本目录为 `0.5.1-dev.1` 开发预览包（包含 T19/T20 长稳态与卸载重载修复、以及“维多利亚蒸汽与齿轮视觉增强”），**不覆盖**基线发布目录 [`release/v0.5.0-alpha.1/`](../v0.5.0-alpha.1/)，也未修改 `gradle.properties` 中的默认基线版本号（`0.5.0-alpha.1`）或物理常数。

## 环境与安装

- **运行环境**：Java `21` · Minecraft `1.21.1` · NeoForge `21.1.268`
- **必装前置**：[Create `6.0.10`（1.21.1 正式包）](https://www.curseforge.com/minecraft/mc-mods/create/files/7963363)（内置 Flywheel `1.0.6`、Ponder `1.0.82`、Registrate）
- **安装方式**：在独立实例的 `mods/` 中放入本目录的 `spaceindustry-0.5.1-dev.1.jar` 与 Create 6.0.10 正式包。建议新建独立测试世界（不要覆盖已有存档）。

## v0.5.1-dev.1 主要变更

1. **T19 蒸汽活塞安全停机与重连修复**：活塞在 Create 周期校验清零前主动广播停机，消除热力启停与重载后下游轴的速度冲突；卸载重载后回水管与活塞动力平稳恢复。
2. **T20 可携储存接口重复通知防抖**：避免扫描热力网络时对未变动的 Create PSI 重复发邻居通知，消除长跑停摆与冗余唤醒。
3. **维多利亚蒸汽与齿轮视觉增强**（零物理常数改动、零虚构负载、无后处理着色器）：
   - 修正 `blockstates/steam_piston.json` 中 `axis=z` 缺失 `"x": 90` 导致的底座方向错位，并在 `ModelEvent.RegisterAdditional` 高优先级预注册全部 Flywheel `PartialModel`。
   - 镂空铸铁龙门架 + 水平黄铜环箍蒸汽缸 + 铜制双侧排气嘴 + 副齿轮轴架。
   - **16 齿黄铜主齿轮 × 8 齿铜/黄铜反向啮合副齿轮**（精确 `2:1` 齿比与 `π/8` 半齿相位差）+ **偏心曲柄销 + 摆动连杆 + 往复十字头活塞杆** + **后置圆形八辐铸铁黄铜飞轮**。
   - 修正转速角速度漏除 `20`（20 倍超速）与 RPM 跳变相位倒跳，改为连续相位积分与平顺启停惯性。
   - 双侧随冲程（TDC/BDC）交替喷汽（自动避让紧邻实心墙遮挡）+ 泄压阀高柱直冲蒸汽羽流 + 区分启动、带载、喘振、泄压、停机五种视觉反馈。

## 试玩与人工视觉核对建议

1. 在允许命令的超平坦世界执行 `/firstfire build` → `/firstfire start`。
2. 观察西室蒸汽活塞（`axis=z`）从停机平滑加速至带载：核对 16/8 齿反向咬合无错齿、连杆与偏心销闭合不穿模、飞轮匀速旋转、双侧随冲程交替喷汽及音效节拍。
3. 额外放置 `axis=x`、`axis=y` 两个方向的活塞接入回路，确认三轴底座与动件朝向全部一致。
4. 通过调低泄压阀设定值或 `/firstfire seal` 触发泄压/背压喘振：核对泄压阀向上高柱蒸汽羽流、喘振微颤与红热着色；执行 `/firstfire stop` 核对飞轮平顺滑行停机并保持静止角度。
5. 如启用 Iris / SolisShader，请在光影开关两种状态下复核透明粒子、黑体自发光与 Flywheel 部件光影一致性。

## 开发实例复跑

```powershell
$env:JAVA_HOME = $env:JAVA_HOME_21
$env:Path = "$env:JAVA_HOME_21\bin;$env:Path"
.\gradlew.bat -PisolatedDemoClient "-Pmod_version=0.5.1-dev.1" :spaceindustry-neoforge:runClient
```
