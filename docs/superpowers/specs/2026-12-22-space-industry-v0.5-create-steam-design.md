# 《空间工业：初燃》Demo v0.5 架构与表现力设计稿（Create 6.0 建筑热力学与蒸汽拓展）

**让建筑成为机器，让不可见的热力学化作看得见的红光、风声、往复活塞与结露。**

2026-12-22 ｜ 定稿 v0.5-r3（用户已确认定稿；工作分支 `feat/v0.5-create-steam`） ｜ Minecraft 1.21.1 · NeoForge 21.1.268 · Create 6.0.10 · Flywheel 1.0.6 · Java 21

---

## 1. 文档头与核心立意（Intent & Why）

### 1.1 重构动因：复盘 v0.4 阶段 2（`0.4.0-alpha.3` 基线）的失真
当前已归档的阶段 2 源码基线为 `0.4.0-alpha.3`（`main` @ `30433fe`，标签 `v0.4.0-alpha.3`；`release/v0.4.0-alpha.2/` 为历史打包交付）。虽然底层的房间扫描、隐式热网求解与双守恒账本已经通过 33 项核心单测与服务端 GameTest，但呈现给玩家的实体形态却退化回了传统科技模组的套路：
- `MachineBlock` 与 `MachineBlockEntity` 把燃烧炉芯、冶炼台、温室苗床、生物质烘干台压缩成了 **4 个 1×1 的黑盒功能方块**，外观只靠一个布尔属性 `ACTIVE` 切换两张静态贴图（见 [machines-v04.png](../../machines-v04.png)）；
- 玩家对热量的感知主要依赖右击物品栏文字与聊天栏播报（`machine.describe()`），缺乏连续的物理形变、发光、气流、机械喘振与声效反馈；
- 苗床被做成独立功能方块 `crop_bed`，与原版耕地/作物体系脱节，也未能借助 Create 生态的动力收割、鼓风机与传送带形成连贯的机械美感。

### 1.2 v0.5 核心定位
v0.5 明确转型为 **Create 6.0（机械动力）的深度热力蒸汽与建筑热力学拓展模组**：
- **建筑即热机**：房间围护材质、共墙百叶风门、开关门与天窗玻璃仍作为热力学系统的第一公民，100% 复用 `spaceindustry-core` 的无控制器自动成房与隐式热网；
- **单职责物理热工构件**：彻底移除 1×1 黑盒机器方块，改由 9 类只承担单一物理职责的基础热工构件自由拼装；
- **双支路热力生态**：同一套实时房间热网同时驱动 **蒸汽动力支路**（蒸发 → 往复热压活塞/齿轮输出动态 SU/RPM → 冷凝回水与背压约束）与 **温度生态产线支路**（高温开放热床/鼓风机热风加工、中温烘干、低温冷凝废热催熟原版耕地天窗温室）；
- **世界内感官表达优先**：通过黑体自发光色阶、Flywheel 往复冲程与喘振、粒子流、动态声效、3D 物料变色和墙面实体仪表，让玩家无需打开 GUI 也能一眼读懂热流、压差与失衡原因。

---

## 2. 目标、非目标与反目标

### 2.1 核心目标（Goals）
1. **双守恒建筑热力核心**：在保留既有房间热网守恒的基础上，在纯 Java 核新增朗肯蒸汽相变与冷凝背压闭环，每子步热量与水/汽质量残差均严格 `< 0.01`。
2. **双支路完整耦合**：玩家能搭出一套可运行、可观测、可失衡的示范产线——既通过蒸汽压差推动 Create 齿轮输出动态应力，又把高温炉热与冷凝废热引向开放式热床、热风流与原版天窗温室。
3. **世界内热力学表现力**：六层无需后处理的原版/Flywheel 友好视觉与听觉反馈（原生兼容 Iris / SolisShader），覆盖正常态、爬坡态、背压喘振态与过压/过热故障态。
4. **整合包平滑接管与生存温度联动**：提供配置开关在整合包中 cleanly 禁用 Create 原版烈焰人锅炉热源；同时通过条件加载软兼容 `Cold Sweat` 与 `Tough As Nails`，让高温炉房与废热温室真实影响玩家体感温度。

### 2.2 首轮非目标（Non-Goals）
1. 首轮不实现氧气、湿度、气压（除蒸汽回路压力 `P_high / P_low` 外）或化学成分模拟。
2. 首轮不做完整的生存模式配方平衡、科技树进度或整合包任务线。
3. 首轮不做多节点复杂管网水锤/可压缩流 CFD 仿真；蒸汽腔与乏汽腔以连通集总参数腔室建模。
4. 首轮不强制绑定客户端自定义 GLSL 屏幕空间热畸变后处理，所有视觉信息必须在原版渲染与常规光影下清晰可读。

### 2.3 反目标红线（Anti-Goals）
1. **禁止滑向“铜热管搬运热能”**：不得退化为无建筑围护约束的 1D 管网传热（与 `Create: Thermodynamics & Heat Conduction` 撞车）。
2. **禁止重新引入 1×1 黑盒 GUI 机器**：任何加工或动力构件不得靠打开界面填槽读条完成核心循环。
3. **禁止做水车式静态挂机 SU 源**：蒸汽活塞应力必须随实时温差、有效压差 `ΔP = P_high - P_low` 与冷凝散热动态波动，冷凝堵热必须真实掉速喘振。
4. **禁止依赖脆性屏幕后处理或强绑定第三方温度模组**：无 `Cold Sweat` / `Tough As Nails` 时模组必须零报错正常运行。

---

## 3. 社区竞品边界与方案路线选型

### 3.1 MC 1.21.1 / Create 生态竞品核查

| 模组 | 平台与定位 | 已有机制 | 与本模组的本质边界 |
| --- | --- | --- | --- |
| **Create: Thermodynamics & Heat Conduction** | CurseForge · MC 1.21.1 NeoForge | 铜热管、安山岩保温、高温发光/熔管、超 500°C 烤弯传动轴、吸热器、散热器、斯特林发动机 | **纯 1D 管网传热**；无封闭房间热力学、无蒸汽冷凝背压闭环、不靠多温区驱动生态产线，仍依附烈焰人燃烧室 |
| **Create: Boiler Room** | CurseForge · Create 附属 | 热水膨胀与压力、膨胀水箱/防爆阀、烟道、混水阀、暖气片与温控器 | 偏现实**民用水暖供热厂**模拟，非工业蒸汽动力与多温区产线 |
| **Create: Heat** | Modrinth · MC 1.21.1 NeoForge | 相邻热方块共享储热网络、向锅炉/标签方块供热、少量方块热转化配方 | 本质是**热能量电池/搬运器**，无冷凝背压、无机械往复表现 |
| **Thermodynamica** | Modrinth | 多线程体素级热扩散底层库（摄氏度/焦耳/数据包导热配置） | 纯**模拟引擎库**，不提供 Create 蒸汽构件与产线玩法 |
| **Create: Steam Powered / Turbines / New Age / Furnaces** | CurseForge / Modrinth | 更大号锅炉、汽轮机、核反应堆、多方块燃料炉，给液罐加热刷更高 SU | 全部停留在**“更强的应力发电机”**，无废热去向与建筑耦合 |

**蓝海结论**：「封闭建筑热网 + 热力学第二定律（冷凝背压约束蒸汽做功） + 废热梯级驱动生态产线」在 Create 1.21.1 生态中为空白区。

### 3.2 三条候选路线与最终选型

| 路线 | 做法 | 主要权衡 | 结论 |
| --- | --- | --- | --- |
| **路线一：自由建筑热网 + 单职责热工构件 + 开放式热工产线** | 保留并升级 `spaceindustry-core` 隐式房间热网，新增蒸汽相变/背压模型；以 9 类单职责构件搭出蒸汽动力与开放热床/热风/原版温室双支路 | 需新增蒸汽内核与 Flywheel 动态渲染，工作量中高，但建筑灵魂与表现力最强，与竞品彻底错位 | **采用（并吸纳 Create 鼓风机热风联动）** |
| **路线二：极简纯热工动力件 + 全原版/Create 加工** | 保留房间热网与蒸汽活塞，但取消开放式热床，所有加工靠劫持 Create 鼓风机、搅拌盆与原版农田完成 | 开发快、方块极少；但中高温缺少专属世界内视觉冲击，且深度拦截 Create 配方升级成本高 | 仅吸收其“鼓风机吹炽热导热板形成温控热风”设计 |
| **路线三：纯管网多方块蒸汽架构** | 放弃自由房间扫描，改用固定多方块砖炉/热交换器与管道网络，房间温度退化为外围光环 | 规避拓扑守恒复杂度；但彻底丧失“建筑即机器”差异化，极易与现有竞品重合 | 舍弃 |

---

## 4. 物理与数学核心设计（`spaceindustry-core` v0.5 演进）

### 4.1 100% 复用的现有纯 Java 基线
以下模块保持零 Minecraft/NeoForge 依赖并完整保留既有 33 项单测不回归：
- `config.MaterialTier`（T1–T4 围护热导）、`math.PiecewiseLinearCurve`
- `spatial.RoomScanner`（1–2048 容积熔断、受控穿墙漏斗、共墙与无设备空腔、逐格见天采光、净空检查）
- `spatial.RoomReconciler`（拆建精确体素重叠守恒与稳定 ID 映射）
- `spatial.DuctScanner`（1–24 格风管与 T1 包覆判定）
- `thermal.LinearSolver` & `thermal.ThermalNetworkSolver`（任意 N 房隐式后向欧拉求解）
- `sim.DebouncedAlert`（迟滞 + 3 s 持续去抖）与 `sim.HeatLedger`

### 4.2 新增 `com.spaceindustry.core.steam`：朗肯蒸汽与背压闭环
系统沿用固定 **4 热子步/秒**（`dt = 0.25 s`），与 `ThermalNetworkSolver` 采用**按热-汽连通分量执行的后向欧拉原子事务**（杜绝先按旧室温显式结算设备导致一格房间穿透饱和温度或单向阀截断震荡）：
1. **快照与拟议变化**：每 5 tick 取拓扑 `generation`、库存及热/汽状态快照；`firebox_grate` 与开放热床仅生成拟议变化（fuel/heat/item delta），求解成功前绝不提前扣料或改库存。
2. **连通分量联合后向欧拉求解**：按活跃热-汽连通分量（避免全维度稠密矩阵开销，并限制扫描量）联立 `DirectGrille`、`DuctLink` 与 `OpenSharedDoor` 拓扑边（导热板明确区分内隔墙与外壳，互斥计热不重算）；对同一房间汇总全部活跃支路电导 `K_total = Σ k_evap * A_plate`（蒸发）或 `Σ k_cond * N_pipes`（冷凝），在温差矩阵对角加 `dt * K_total`、右端加 `dt * K_total * (T_sat - T_amb)`，迭代联立更新 `(T, M, U, P)`、流向与共享库存限流。
3. **迭代预算与失败零提交**：单子步 `maxIter = 8`；遇越界或残差未收敛时细分步长，最多 `maxSubsplits = 4`（最小 `dt = 0.015625 s`）；若预算耗尽仍未收敛，则该连通分量执行**零提交**（保持快照不变）并触发去抖求解故障告警，绝不波及无关房间。

#### 单位、参考基准与闭合状态方程（EOS）
- **单位锁定**：液态水/冷凝水 `1 kg = 1000 mB`；蓄热砖热容 `C_solid` 单位 `U/°C`；表压 `P_gauge = max(0, P_abs - P_atm)`（`P_atm = 101.325 kPa`，限幅 `[0, P_max]`，且 `M == 0 => P_gauge = 0`）。
- **参考焓基准**：液态水/冷凝水参考比焓 `h_liq_ref = 0 U/kg`，使冷凝水携焓为 `0`，因此冷凝放热 `Q_cond = dm_cond * h_low` 完整抵扣乏汽离开时携带的相对焓。
- **回水模式锁定**：采用**Create 外部管路回水**（禁止隐藏内部自动回水）；冷凝生成液态水先进入独立的冷凝水槽 `M_cond`，经管路抽走（`M_out`）并经蒸发侧注水（`M_in`）后才回到 `M_water`，满槽时自动限制冷凝并抬高背压。
- **闭合状态方程（由持久化 `M, U, V_chamber` 确定性恢复压力）**：
  ```text
  V_chamber = max(V_min, N_cells * V_cell)
  h         = (M > 0) ? (U / M) : 0
  P_gauge   = (M > 0 && U > 0) ? clamp(K_eos * (M / V_chamber) * (h / h_fg), 0, P_max) : 0
  T_sat     = T_sat_curve(P_gauge)   // 单调分段线性表，定义域 [0, P_max]
  ```

#### 核心状态量（每个连通蒸汽回路 `SteamLoopState`）
- `waterMassKg`（`M_water`）：蒸发腔液态水库存（仅由蒸发壁 `fill` 端口补入，与冷凝水槽隔离）
- `condensateMassKg`（`M_cond`）：冷凝管排出口的独立液态凝水槽库存（上限 `N_pipes * C_cond_per_pipe`，仅由 `condenser_bank` `drain` 端口抽走）
- `highSteamMassKg`（`M_high`）：高压侧蒸汽质量，对应 `P_high = P_gauge(M_high, U_high, V_high)` 与 `T_sat(P_high)`
- `lowSteamMassKg`（`M_low`）：做功后的乏汽质量，对应背压 `P_low = P_gauge(M_low, U_low, V_low)` 与 `T_cond_sat(P_low)`
- `highSteamInternalU`（`U_high`）：高压蒸汽腔总焓（比焓 `h_high = (M_high > 0) ? (U_high / M_high) : 0`）
- `lowSteamInternalU`（`U_low`）：乏汽腔剩余总焓（比焓 `h_low = (M_low > 0) ? (U_low / M_low) : 0`）
- 几何参数（由结构扫描实时汇总）：蒸发导热面积 `A_plate`、冷凝有效管数 `N_pipes`、高低腔有效体积 `V_high / V_low`、活塞排量系数 `D_piston`、泄压阀设定值 `P_relief`

#### 单子步控制方程
1. **蒸发吸热与产汽**（隐式耦合高温蒸发室 `hotRoom`）：
   ```text
   Q_evap   = 连通分量后向欧拉求解给出的实际蒸发吸热（0 <= Q_evap <= M_water * h_fg）
   dm_evap  = Q_evap / h_fg
   M_water -= dm_evap
   M_high  += dm_evap
   U_high  += Q_evap               // 与高温室扣除的热量严格相等
   ```
   缺水时 `Q_evap = 0`、`dm_evap = 0`，高温室不再被蒸发吸热，室温迅速抬升且导热板转向炽白报警（干烧物理自然涌现，无须写假脚本）。

2. **活塞做功、能量去向与 Create `SU / |RPM|` 契约**（严格满足热力学第一定律）：
   ```text
   ΔP         = max(P_high - P_low, 0)
   dm_work    = min(D_piston * ΔP * dt, M_high)
   h_high     = (M_high > 0) ? (U_high / M_high) : 0
   E_in       = dm_work * h_high
   W_mech     = min(η_mech * dm_work * Δh_eff(P_high, P_low), E_in * η_cap)
   Q_loss     = η_loss * E_in                  // η_cap + η_loss <= 0.95
   M_high    -= dm_work
   U_high    -= E_in
   M_low     += dm_work
   U_low     += (E_in - W_mech - Q_loss)       // 扣除做功与耗散后的剩余焓才进入乏汽腔
   SU_output  = (W_mech / dt) * K_SU_PER_U
   RPM_target = clamp(K_RPM * sqrt(ΔP / P_rated), 0, RPM_max)
   baseCap    = (RPM_target > 0) ? (SU_output / abs(RPM_target)) : 0
   ```
   - **Create `KineticNetwork.getActualCapacity` 适配**：Create 会把基础应力容量再乘 `|RPM|`，故非零转速下 `steam_piston` 上报 `baseCap = SU_output / |RPM|`，停转时归零，避免目标总 SU 被重复放大。
   - **四种运行态**：**空载**（低漏汽怠速维持满目标转速，不做满额净功）、**正常负载**（输出随 `ΔP` 实时波动）、**超载/堵转**（`W_mech → 0`，剩余焓更多注入 `U_low` 抬高冷凝热负荷）、**反驱/反转**（单向离合保护，绝不反向抽汽生能，仅给喘振/逆转视觉警告）。
   - **耗散去向**：`Q_loss` 若活塞位于已封闭 `CLOSED` 房间则显式计入该室热账，否则计入外部 `Q_loss_env`（并入总账 `Q_env`）。

3. **冷凝放热、外部凝水槽与背压形成**（隐式耦合低温冷凝室 `coldRoom`）：
   ```text
   h_low       = (M_low > 0) ? (U_low / M_low) : 0
   condCapFree = max(N_pipes * C_cond_per_pipe - M_cond, 0)
   Q_cond      = 隐式求解并受 condCapFree 限流后的实际冷凝放热（0 <= Q_cond <= U_low）
   dm_cond     = (h_low > 0) ? min(Q_cond / h_low, M_low, condCapFree) : 0
   Q_cond      = dm_cond * h_low   // 出水携焓按 h_liq_ref = 0 计，放热与低温室得热严格相等
   M_low      -= dm_cond
   U_low      -= Q_cond
   M_cond     += dm_cond           // 存入独立凝水槽，由 Create 管道抽走后回填蒸发侧
   ```
   **物理涌现**：当冷凝室散热不及或凝水槽未抽空（满槽）时，`dm_cond → 0` → `M_low` 累积 → `P_low`（背压）飙升 → 上方有效压差塌缩；仅增加冷凝管排而冷端围护散热已触顶时，稳态输出仍受低温室排热上限约束。

4. **过压泄压与开式直排**：
   - 当 `P_high > P_relief` 时，泄压哨阀打开排出 `dm_relief`，同步扣减 `M_high -= dm_relief` 与 `Q_relief = dm_relief * h_high`（记入 `M_relief` / `Q_relief` 账本，发出尖啸声与高压白汽柱）；
   - 未接冷凝管排而直接敞开的排汽口按 `dm_open_exhaust` 排入空气，同步扣减 `M_low -= dm_open_exhaust` 与 `Q_open_exhaust = dm_open_exhaust * h_low`（记入 `M_open_exhaust` / `Q_open_exhaust`）。

5. **饱和压力与温度近似关系**
   使用单调分段线性表（复用 `PiecewiseLinearCurve`）描述 `P_gauge ↔ T_sat`（示例区间：表压 `0 kPa → 100°C`、`100 kPa → 120°C`、`300 kPa → 144°C`、`600 kPa → 165°C`），保证单调可逆、计算确定且零 NaN 风险。具体候选数值在 Phase 0 基准扫描后冻结。

### 4.3 双守恒断言（逐回路 + 全厂双层账本）
每个子步必须同时在**逐回路**与**全厂总账**两层通过守恒校验（内部房间-蓄热砖-高低腔交换在总账中严格相消）：
- **热量总账**（残差除以 `dt` 必须 `< 0.01 U/s`）：
  `ΔE_rooms + ΔE_bricks + Δ(U_high + U_low) = Q_burn - Q_env - Q_duct - Q_proc - W_mech - Q_loss_env - Q_relief - Q_open_exhaust - Q_construction - Q_breach`
- **水/汽质量总账**（单子步残差必须 `< 0.01 kg`）：
  `ΔM_water + ΔM_cond + ΔM_high + ΔM_low = M_in - M_out - M_relief - M_open_exhaust`

### 4.4 实体蓄热预留
`RoomHeatState` 预留 `solidThermalMassU`（由室内蓄热砖 `thermal_mass_brick` 数量乘以单格热容 `C_solid`，单位 `U/°C` 构成），有效热容 `C_total = 1.2 * V + Σ C_solid`。拆建时与气体储热分离，拆除蓄热砖按单块平均储热记入 `constructionHeatRemoved`，不破坏既有 T01/T02 守恒。

### 4.5 蒸汽回路身份、跨区块冻结与单一库存持有者契约
1. **拓扑与观测分离 + `SavedData` 结构**：`RoomWorldManager` 将权威拓扑边（`DirectGrille`、`DuctLink`、`OpenSharedDoor`）与瞬时观测热流彻底分离，防止临时跳过的边消失。`SpaceIndustrySavedData` 按维度升级至 `schemaVersion = 2` 并持久化 `PersistedSteamLoop`（含 `loopId`、`generation`、`portCells`、`chamberCells`、`requiredChunks`、`M_water / M_cond / M_high / M_low / U_high / U_low` 与 `lastCommitNonce`），同时维护 `chunk -> loop` 与 `port -> loop` 索引覆盖管道、活塞、换热端、回水口与关联房间。
2. **未知边界与跨区块幂等冻结**：任一依赖区块卸载或任一端点房间进入 `PENDING_UNLOADED`/冻结态时，**仅冻结对应整条回路**（拒绝 `IFluidHandler`、归零动力输出、保留 `M/U`、不补离线刻），其他回路与有效房间照常推进。区块加载仅入队，待依赖区块均为 `FULL` 且 BE 就绪后才重扫脏子图；**未知边界保留旧连接，绝不按断管处理**。重复卸载/加载事件按 `generation` 幂等。
3. **拆并与孤儿库存结算**：确认拆分后按相别与有效腔体体积 `V_chamber` 比例分配 `M/U`（舍入余数归最小 `BlockPos` 保证守恒）；确认合并后按新总 `(M, U, V_chamber)` 重算压力；无归属量进入待返还库存或有账排放（记入 `M_open_exhaust` / `Q_breach`）。
4. **每份库存唯一持有者与 `IFluidHandler` 契约**：
   - `firebox_grate` BE 独占本机燃料槽与余燃，点燃时仅扣 1 件，半燃拆机绝不返还已点燃整件；
   - `SteamLoopState` 独占 `M_water / M_cond / M_high / M_low / U_high / U_low`。端口仅暴露定向薄视图（`evaporator_casing` 仅 `fill` 进 `M_water`，`condenser_bank` 仅 `drain` 出 `M_cond`），BE 不再存第二份共享罐；
   - `SIMULATE` 为纯读；`EXECUTE` 必须重验 `generation`、活跃未冻结状态与余量，原子扣增后返回实际整数 `mB`，保留小数 `kg` 余量在 `SteamLoopState` 内；拓扑变化时调用 `invalidateCapabilities`，旧能力引用亦须自检 `generation`；
   - 拆除、活塞推动与 Create 机械装置拾取共用一次性清算逻辑，单个端口破坏绝不掉落全环库存。
5. **跨文件存盘一致性说明**：`SavedData` 与区块/Create 管路 NBT 分文件落盘，单子步跨管转移通过 `lastCommitNonce` 幂等提交；若后续要求断电级跨文件强一致，再启用预留的转移回执日志（transfer receipt log）。

---

## 5. 单职责基础热工构件目录（9 大构件 + 原版/Create 生态）

彻底移除 `MachineBlock`、`MachineBlockEntity` 中的 4 合 1 黑盒方块（`burner_core`、`smelting_bench`、`crop_bed`、`biomass_dryer` 在 v0.5 退场，改由下列单一职责构件组合完成）。

| # | 构件 ID | 唯一物理职责 | 构筑/房间耦合方式 | Create 6.0 交互契约 |
| --- | --- | --- | --- | --- |
| 1 | `firebox_grate`（砌筑火膛栅） | 承接固体燃料并向所在房间放热；自身不冶炼、不产汽 | 可多块并联砌入砖砌炉膛底部/墙体；支持煤、压块及后续木炭；房间 ≥150°C 时闷火保留余燃 | 顶/侧面接受漏斗/机械手/滑槽投料；支持工程师护目镜读燃烧余秒与闷火原因 |
| 2 | `conductive_plate`（定向导热板） | 高效双向导热并呈现连续黑体自发光色阶 | 可嵌于共墙（强化局部导热）或平铺地面形成导热面；被 Create 鼓风机吹拂时产生温控热风流 | 无 GUI；护目镜读表面温度与通过热流功率 `U/s` |
| 3 | `thermal_louver`（机械风门） | 连续调节两房间之间的空气/对流换热开度 | 由 `heat_grille` 升级而来，嵌入隔墙；支持 `0–100%` 连续开度，关闭完全隔热 | **支持 Create 旋转轴驱动开度、红石模拟信号联动**，保留空手/潜行手动微调；手持分析仪不误调档 |
| 4 | `evaporator_casing`（蒸发壁 / 蒸汽腔接口） | 把所在高温室热量通过导热壁传递给内部液态水产生高压蒸汽 | 无需固定 3×3 蓝图，任意数量的蒸发壁贴合相邻密封空间或水腔即累加有效换热面积 `A_plate`；干烧时内壁泛白发红并触发爆鸣警告 | 暴露 NeoForge **只进（fill-only）** `IFluidHandler` 接受 Create 外部管路补入液态水进入 `M_water`；护目镜读 `T_hot / P_high / 水位 / 干烧警告` |
| 5 | `steam_piston`（往复热压活塞） | 消耗高压蒸汽、排放乏汽，把压差 `ΔP` 转化为往复机械动能 | 含明确**进汽口**与**乏汽排出口**；排出口接冷凝管排形成闭环，敞开则直排耗水 | 作为 Create `KineticBlockEntity` 按 `baseCap = SU_output / |RPM|` 输出动态应力与 RPM（停转归零）；Flywheel 渲染曲柄连杆/飞轮/活塞杆同步往复，遇背压出现喘振抖动 |
| 6 | `pressure_relief_valve`（泄压哨阀） | 当蒸汽回路 `P_high` 超过设定阈值时自动泄汽保压 | 可调泄压阈值（如右键步进），装在蒸汽腔或高压管线上 | 过压时喷射垂直高速蒸汽柱并播放尖啸汽笛声，直观暴露“蒸发过猛或活塞/冷凝堵死” |
| 7 | `condenser_bank`（冷凝管排） | 将乏汽潜热排向所在低温房间，使乏汽冷凝为液态水存入独立凝水槽 | 多块并联增加换热管数 `N_pipes`；外壁随凝结负载出现结露滴水；所在房间升温或凝水槽满槽均会推高背压 | 暴露 NeoForge **只出（drain-only）** `IFluidHandler`，由 Create 外部水管抽走 `M_cond` 回送蒸发壁；护目镜读 `P_low / dm_cond / 凝水槽余量` |
| 8 | `thermal_hearth_bed`（开放式热工床） | 无 GUI 开放式受热加工面，承接原矿/小麦等物料按所在表面温度实时变温加工 | 可直接铺设在高温炉房或中温烘房的导热板上，物料 3D 平铺可见并随温度/进度由冷灰→暗红→亮橙（或嫩绿→金黄→焦褐） | 原生支持 Create **传送带直推、机械手（Deployer/Mechanical Arm）取放、溜槽底出**；高温 ≥焦化/过热阈值实时冒烟 |
| 9 | `wall_thermometer`（墙面温度/压差表） | 实体化挂载在墙面上的模拟指针表盘 | 贴墙安装，同时读出本室温度指针与可选相邻蒸汽回路 `ΔP` 副针 | 零聊天栏打扰，靠近即见指针抖动；同步支持红石比较器输出温度占比 |

### 5.1 生态零冗余原则（原版与 Create 深度复用）
- **原版耕地天窗温室（取消 `crop_bed`）**：温室不再要求放专用苗床方块。RoomScanner 直接扫描封闭低温房内的**原版 `FarmlandBlock` + 原版作物**，沿用 §4.2 的**逐格见天**规则（正上方到屋顶全空气 + 透明/染色玻璃 + 上方无遮光），按温室实时温度乘光照倍率调整随机刻/计划刻生长速度；热害 `>43°C` 时停长并蒸腾热雾；玩家直接用 **Create 动力收割机 / 机械轴承** 批量收割原版小麦压制成生物质燃料回炉。
- **Create 鼓风机热风联动**：当 Create `EncasedFan`（鼓风机）气流穿过达到温度阈值的 `conductive_plate` 或打开的 `thermal_louver` 时，气流升级为**温控热风流**：
  - `45–65°C`（中温烘风）：加速脱水烘干小麦/生物质，并从上游房间扣除实际吸热功率；
  - `≥75°C`（高温窑风）：等效熔炼/退火气流，无需岩浆源也能按真实上游室温变速冶炼矿石（高温持续吸热，上游缺煤降温会真实中断加工）。
- **辅助工具与可读性**：保留便携 `engineering_analyzer`（默认只报事实，主动展开才给跨房诊断关联；潜行切换全局热流粒子视图），并让上述全部 9 类构件原生实现 Create `IHaveGoggleInformation`。

---

## 6. 热力学可视化与感官表现总纲（Iris / SolisShader 友好）

全部表现均采用 **原版方块状态 + 方块实体/Flywheel 动态几何 + 分级粒子 + 空间音效**，绝不依赖破坏光影兼容性的自定义后处理通道。

| 表现层 | 正常/低温态 | 中温/做功态 | 高温/故障态 |
| --- | --- | --- | --- |
| **1. 黑体自发光色阶**（`conductive_plate` / `evaporator_casing` / `firebox_grate`） | `<45°C`：冷暗铸铁/陶瓦（亮度 `0`） | `60–85°C`：微暖暗红（亮度 `3–6`）；`85–120°C`：炽红橙（亮度 `9–12`） | `≥120°C`：亮橙金；`≥150°C`（闷火/干烧）：近炽白脉冲闪烁（亮度 `15`） |
| **2. Flywheel 动态机械语言**（`steam_piston` / `thermal_louver` / `wall_thermometer`） | 静止或百叶闭合；表盘指针指向环境 20°C 刻度 | 活塞杆与飞轮按 `ΔP` 平稳高速往复；百叶随 Create 轴/红石平滑旋转 | 背压升高（`P_low → P_high`）时活塞出现明显**低速喘振与不均匀冲程**；表盘红区颤动 |
| **3. 粒子流场分级** | 冷凝管排静止无滴水；温室内空气清澈 | 热风门沿热流方向飘出速度与温差成正比的暖流微粒；冷凝管排均匀**结露滴水** | 泄压哨阀喷出垂直高速白色蒸汽柱；热床焦化/过热冒出浓黑烟；温室 `>43°C` 泛起向上蒸腾热雾 |
| **4. 空间化动态音效** | 静谧、偶发金属热胀微响 | 低沉有序的火膛呼啸 + 与活塞 RPM 同步的“嗤-咔”往复节拍 + 细微滴水嘶声 | 过压时泄压哨阀连续**尖啸汽笛**；干烧蒸发壁发出剧烈爆沸劈啪声；背压喘振时活塞发出沉闷顿挫音 |
| **5. 开放式热床 3D 物料态**（`thermal_hearth_bed`） | 物料原色平铺 | 原矿随进度渐染红橙辉光；小麦随烘干进度转金黄脱水 | 温度越限时物料焦黑冒烟并暂停进度，玩家走过一眼可辨 |
| **6. 分层信息与去抖** | 墙面表盘 + 护目镜直接读事实（室温、趋势箭头 `↑/↓/→`、压差） | 诊断建议按优先级展开，事实与推测分离 | 所有报警均经 `DebouncedAlert` **3 秒持续去抖**，避免批次波动引发闪烁噪音 |

### 6.1 客户端表现力同步带宽契约
- 淘汰现行 `RoomWorldManager` 服务端每 10 tick 轮询 `sendParticles` 的做法；
- 改为按区块追踪发送轻量 `CustomPacketPayload`（`2–4 Hz` 节拍 + 脏阈值过滤：`|ΔT| >= 0.5°C`、`|ΔP| >= 2 kPa`、`|ΔRPM| >= 1`，或离散状态跳变如 `dryBurn` / `reliefActive` / `surging` / `heatStress`）；
- 黑体自发光、Flywheel 活塞冲程/喘振、风门角度、表盘指针，以及全部蒸汽/结露/热雾/焦烟粒子与空间连续音效均由**客户端基于同步快照本地驱动**。

---

## 7. 双支路玩法闭环与首局示范《初燃·蒸汽双房》

### 7.1 拓扑与流向总览

```text
  [ 西室：高温动力与冶炼房 (T1 砖墙保温，稳态 108–138°C) ]       [ 东室：中低温冷凝与温室房 (T1 墙 + 天窗玻璃，38–44°C) ]
  ┌──────────────────────────────────────────────┐          ┌────────────────────────────────────────────────────┐
  │ 煤 / 生物质压块 ──► firebox_grate (产热)     │          │                                                    │
  │                       │                      │          │   condenser_bank (放潜热结露) ──► 冷凝水回流 ─────┼─┐
  │                       ├─► thermal_hearth_bed │          │        │                                           │ │
  │                       │   (开放热床 3D 冶炼) │◄─ 机械风门─┤        ▼                                           │ │
  │                       │   + Create 传送带    │ thermal_ │   空气升温 + 逐格见天玻璃                          │ │
  │                       ▼                      │ louver   │   ├─► 原版耕地小麦 (动力收割) ──► 烘风压块回炉 ──┼─┤
  │  Create 水管 ──► evaporator_casing (产汽)    │          │   └─► 热害阈值 >43°C 时停长冒热雾                  │ │
  │                       │                      │          │                                                    │ │
  │              高压蒸汽 (P_high)               │          │                                                    │ │
  │                       ▼                      │          │                                                    │ │
  │              steam_piston ──► 动态 SU/RPM ──► Create 齿轮与产线                                              │ │
  │               (含泄压哨阀)   乏汽 (P_low) ──────────────► condenser_bank                                     │ │
  └──────────────────────────────────────────────┘          └────────────────────────────────────────────────────┘
                                 ▲                                                                │
                                 └─────────────────────── 冷凝回水 / 压块燃料 ─────────────────────┘
```

> **示范可达性边界**：按 `0 kPa → 100°C` 饱和曲线，蒸发房必须稳定高于 `100°C`（目标 `108–138°C`，低于 `150°C` 闷火阈值）才能持续产汽；旧版 `v0.4` 30% 开度约 `76–77°C` 的双房参数**不可**直接复用为发电基准。此外，稳态动力上限受冷端围护与天窗持续排热能力封顶，单方面堆叠冷凝管排无法突破低温室排热上限。

### 7.2 两个天然涌现的热力学教学故障
1. **断矿少吸热 → 连锁升温**：西室热床停供原铁后吸热减少，室温爬升 → 一部分热量经 `thermal_louver` 溢出推高东室温室，同时蒸汽压力抬升触发 `pressure_relief_valve` 喷汽鸣笛，引导玩家沿着热流与汽声定位源头。
2. **冷凝端散热不足 → 背压喘振**：玩家若把温室封死（拆除天窗或用 T1 保温过头）或少装冷凝管排，`T_cold` 上升导致 `dm_cond` 萎缩、`P_low` 飙升 → `steam_piston` 肉眼可见喘振掉速、Create 传送带与收割机放缓，直到玩家扩大散热面或加装风门/冷凝管排才能恢复峰值应力。

---

## 8. Create 6.0 整合包替代策略与生存温度模组软兼容

### 8.1 整合包替代原版烈焰人锅炉（配置驱动）
- 在 `spaceindustry-common.toml` 提供 `disableVanillaBlazeBoilers`（**默认值 `false`**，避免单独安装时破坏已有玩家存档；整合包开发时一键置 `true`）。
- 启用后通过 Create 官方 `BoilerHeater` 注册/优先级或 Mixin/拦截策略，使原版烈焰人燃烧室（含超级燃烧态）不再向 Create 流体罐锅炉提供热量等级，确保玩家必须通过本模组的**砌筑火膛 + 蒸发壁 + 蒸汽活塞 + 冷凝管排**获取高阶蒸汽动力。
- 配套 `replaceBlazeBurnerForBasin` 独立开关（默认 `false`），允许整合包按需决定搅拌盆是否仍接受烈焰人燃烧室或改由导热板供热。

#### 8.1.1 Create 6.0.10 / NeoForge 1.21.1 源码核实后的集成策略
- **`disableVanillaBlazeBoilers`** 由 `BoilerDataMixin` 收口。Create `SimpleRegistry` 的 `BoilerHeater` 不支持覆盖，因此只包装 `BoilerData.updateTemperature` 内的 `BoilerHeater.findHeat`。开关启用且方块精确匹配 Create 原版烈焰人燃烧室时返回 `BoilerHeater.NO_HEAT`（`-1`）。
- **`replaceBlazeBurnerForBasin`** 由独立的 `BasinBlockEntityMixin` 收口，Create 6.0.10 的盆底热源查询没有注册接口。开启后搅拌盆忽略 Create 原版烈焰人燃烧室。导热板在 85°C 起支持加热配方，150°C 起支持超热配方，取同步后的温度档。其他热源走 Create 原判定。
- **鼓风机温控热风（双层实现）**：固定温度档分类复用 Create `FAN_PROCESSING_TYPE` 与 `isValidAt`；因回调仅提供物品栈与世界，连续按上游室温调速并统一扣热需在 `AirCurrent` 适配层同时补齐落地物与传送带两条路径的风源、方向、端口与 `generation` 上下文。**严禁**把可关闭 `thermal_louver` 整个方块 ID 加入 `#create:fan_transparent`。
- **原版耕地天窗温室（`CropGrowEvent.Pre` + `Post`）**：优先挂接 `CropGrowEvent.Pre`（`>43°C` 热害或未见天返回 `DO_NOT_GROW`，需将已知原版概率 `p0 < 1` 加速至目标 `p` 时按额外放行概率 `(p - p0) / (1 - p0)` 返回 `GROW`，其余 `DEFAULT`）并以 `Post` 观测，不修改 `FarmlandBlock`；骨粉、非标准作物与收割重种暂不强管。清理 `NeoForgeWorldView` 与 `RoomScanner` 中的旧 `CROP_BED` 识别，避免作物 `AGE` 变化触发整房重扫。

### 8.2 生存温度模组软兼容（`compat.temperature`）
- 使用 `ModList.get().isLoaded(...)` 条件隔离类加载，**零编译期强依赖崩溃风险**：
  - **`Cold Sweat`（1.21.1 NeoForge）**：注册动态温度修正器（`BlockTemp` / 环境修正钩子），将玩家所在封闭房间的实时摄氏度（减去群系环境基准）映射为玩家周围环境热效应；房间未封闭时回落为热源构件近距离衰减辐射。
  - **`Tough As Nails`（1.21.1 NeoForge）**：注册位置温度修正器，按房间实时温度区间平滑映射至 TAN 目标体温档位（凉爽/适温/炎热/灼热）。
- 玩法收益：装了生存温度模组后，高温炉房会真的烤伤没穿隔热装的玩家，强化“人机隔离、砌筑隔热共墙、通过墙面仪表巡检”的沉浸感。

---

## 9. 现有代码库重构切面图（`v0.4.0-alpha.3` → `v0.5`）

### 9.1 逐模块去留与演进表

| 模块/文件 | 当前状态 | v0.5 动作 | 职责说明 |
| --- | --- | --- | --- |
| `spaceindustry-core/config/{MaterialTier,SimParams}` | 已有 | **扩展** | 新增蒸汽参数（`k_evap`、`k_cond`、`h_fg`、`P_relief`、`D_piston`、`η_mech`、饱和曲线表）与 `C_solid` |
| `spaceindustry-core/math/PiecewiseLinearCurve` | 已有 | **保留** | 复用做曲线与 `P ↔ T_sat` 映射 |
| `spaceindustry-core/spatial/{RoomScanner,RoomReconciler,DuctScanner,*}` | 已有 | **扩展** | `RoomScanner` 增加原版 `FarmlandBlock` + 作物扫描、9 大构件角色识别（替代旧 4 机角色）与蒸汽腔邻接统计 |
| `spaceindustry-core/thermal/{LinearSolver,ThermalNetworkSolver,ThermalEdge}` | 已有 | **保留/小扩** | 支持 `solidThermalMassU` 附加蓄热与 `thermal_louver` 连续开度 |
| `spaceindustry-core/sim/{HeatLedger,DebouncedAlert,BurnerState,ProductionMetrics}` | 已有 | **扩展** | `HeatLedger` 增加 `W_mech`、`Q_relief`、`U_steam` 与质量守恒统计；`BurnerState` 供 `firebox_grate` 复用 |
| `spaceindustry-core/sim/{CropBedState,DryerState,SmelterState,FactorySimulation}` | 已有 | **保留/退场解耦** | 单测基线继续保留验证旧热网；实际产线由新蒸汽/开放热床/原版耕地逻辑驱动 |
| `spaceindustry-core/steam/*` | 无 | **新增** | `SteamLoopState`、`SteamNetworkSolver`、`SteamMassLedger`、`SaturationCurve` |
| `spaceindustry-neoforge/block/{MachineBlock,MachineBlockEntity}` | `0.4.0-alpha.3` 基线（已归档至 `tag v0.4.0-alpha.3`） | **删除退场** | 被 9 个单职责构件 Block/BlockEntity 彻底替代；同步清理 `onRemove` 与所有引用 |
| `spaceindustry-neoforge/block/HeatGrilleBlock` | 已有 | **升级重命名** | 升级为 `ThermalLouverBlock`（接 Create 旋转轴 + 红石连续开度） |
| `spaceindustry-neoforge/block/ThermalDuctBlock` | 已有 | **保留扩展** | 增加热风导流与温度发光外观 |
| `spaceindustry-neoforge/block/components/*` | 无 | **新增** | 9 大单职责热工构件（Block + BlockEntity + Flywheel Visual + `IHaveGoggleInformation`） |
| `spaceindustry-neoforge/client/*` | 无 | **新增** | Flywheel 往复活塞/风门/表盘渲染器、黑体自发光材质Tint、粒子流场与动态音效控制器 |
| `spaceindustry-neoforge/compat/create/*` | 无 | **新增** | Create 6.0 应力网络适配、鼓风机热风钩子、可选禁用原版烈焰人锅炉钩子 |
| `spaceindustry-neoforge/compat/temperature/*` | 无 | **新增** | `Cold Sweat` / `Tough As Nails` 条件隔离软兼容桥接 |
| `spaceindustry-neoforge/state/{RoomWorldManager,SpaceIndustrySavedData}` | 已有 | **重构扩展** | `SpaceIndustrySavedData` 升至 `schemaVersion = 2` 并新增 `PersistedSteamLoop`（兼容旧 `v0.4` 存档安全迁移）；`RoomWorldManager` 接管跨区块原子挂起与 `5 tick` 两阶段隐式热-汽联算 |
| `spaceindustry-neoforge/event/RoomEventHandlers` | 已有 | **扩展** | 挂接原版耕地随机刻/生长倍率干预及区块卸载蒸汽回路挂起 |
| `spaceindustry-neoforge/demo/{FirstFire,FirstFireLayout,FirstFireGameTests}` | `0.4.0-alpha.3` 基线（已归档至 `tag v0.4.0-alpha.3`） | **重构** | 升级为《初燃·蒸汽双房》示范构造与断料/背压双故障验证 |
| `spaceindustry-neoforge/gametest/*` | 混在 `src/main` | **拆分源码集** | 同时迁出 `SpaceIndustryGameTests`、`FirstFireGameTests` 与两份 `empty_*` 模板至独立 `src/gametest`，清除 `SpaceIndustryMod.java`（L4/23/34–36）生产注册 |
| `spaceindustry-neoforge/build.gradle` & `gradle.properties` | 已有 | **升级** | 锁定官方稳定版 Create `6.0.10` 与 Flywheel `1.0.6`；保留 JDK 21、`-Dfile.encoding=COMPAT`、`JavaCompile UTF-8`、`moddev_disable_recompilation=true` 与当前跳过 Parchment 的分支 |

### 9.2 构建依赖锁定、旧档政策与清退范围
- **分支基线**：`v0.4` 阶段 2 源码基线（`0.4.0-alpha.3`）已本地提交至 `main`（`30433fe`）并打标签 `v0.4.0-alpha.3`（内含 `release/v0.4.0-alpha.2/` 历史交付文档），后续重构全部在 `feat/v0.5-create-steam` 分支进行。
- **Create / Flywheel 精确制品锁定**：采用 Create 官方文档稳定的 **`com.simibubi.create:create-1.21.1:6.0.10`** 与 **`dev.engine-room.flywheel:flywheel-neoforge-1.21.1:1.0.6`**（弃用曾被调研的 CI 制品 `6.0.11-346`，因裸 `6.0.11` POM 及 slim JAR 在 Maven 查询中返回 404）；Gate 0 一并锁定匹配的 `Ponder`、`Registrate` 精确坐标，核对 `neoforge.mods.toml`（`create` 声明 `required`、`versionRange="[6.0,)"`、`ordering="AFTER"`）、AT 与无重复打包，并将所有 Flywheel 视觉类严格隔离至客户端。
- **旧档政策锁定（仅支持新世界）**：v0.5 不保留 `v0.4` 旧机注册名与迁移 BE；加载无 `schemaVersion = 2` 的旧 `v0.4` 存档时输出明确警告日志并安全丢弃旧版 `SavedData`。删除旧机型时同步清退 `ModBlocks`、`ModBlockEntities`、`ModItems`、`ModCreativeTabs`、`RoomEventHandlers`、`NeoForgeWorldView`、`RoomWorldManager`、`MachineBlock.onRemove`、`FirstFire*`、`SpaceIndustryMod`（L4/23/34–36），并将 `MachineArt.java` 中的 `biomass_briquette` 资源生成与退场旧机解耦。
- **构建环境约束**：继续沿用 `JAVA_HOME_21`（Zulu 21.0.13.1）、Gradle `9.2.1` Wrapper、`-Dfile.encoding=COMPAT`、`JavaCompile UTF-8`、`moddev_disable_recompilation=true` 与当前跳过 Parchment 的构建分支。
- **Phase 1 Gate 0 构建验证矩阵**：编写业务方块前，必须在干净缓存、中英文路径下分别验证 `compileJava`、Mixin refmap 与命中计数、`runClient`、`runServer`、独立 `src/gametest` 下的 `runGameTestServer`（无注解/显式双注册），以及独立发布 JAR 与普通专服均零引用测试类。

### 9.3 后端与重构审计结论及合入闭环（`bot:代码审计` 源码级核实）
已收到 `bot:代码审计` 完整源码级复核报告（`msg_059082ed976b`），其全部 P0（1–4）、P1（5–7）、P2 项及 5 项开工前置决策已在本次 `v0.5-r3` 中全部落实闭环：

| 级别 | 编号与审计结论 | 已合入修订位置 |
| --- | --- | --- |
| **P0** | **1 · 共享房间/蒸汽腔统一限流与先求解后扣料** | §4.2、§10.2 T14：改为按活跃连通分量执行后向欧拉原子事务（汇总 `K_total`、`maxIter = 8`、`maxSubsplits = 4`、失败零提交） |
| **P0** | **2 · 闭合状态方程、能量去向与示范可达性** | §4.2、§4.3、§7.1、§10.2 T15：锁定 `1 kg = 1000 mB`、`h_liq_ref = 0`、外部管路回水 `M_cond`、`P(M,U,V_chamber)`、`Q_loss` 去向与 `108–138°C` 示范温区 |
| **P0** | **3 · 跨区块冻结、未知边界与拓扑/观测分离** | §4.5、§10.2 T16/T17：拆开权威边与观测流；持久化 `loopId/generation/lastCommitNonce`；未知边界保留旧连，确认拆并按相别与 `V_chamber` 结算 |
| **P0** | **4 · 每份库存唯一持有者与 `IFluidHandler` 契约** | §4.5、§5、§10.2 T16：`firebox_grate` 独占槽/余燃（半燃不退），`SteamLoopState` 独占全部水/汽/凝水；`SIMULATE` 纯读、`EXECUTE` 重验 `generation` 并保留小数 `kg` |
| **P1** | **5 · Create 三项扩展边界修正** | §8.1.1、§10.2 T18：烈焰锅炉改用单个窄 `BoilerData.updateTemperature` Mixin（返回 `NO_HEAT = -1`）；鼓风机补 `AirCurrent` 适配层；温室采用 `CropGrowEvent.Pre` 加速概率公式 |
| **P1** | **6 · 旧档政策、清退清单与 `src/gametest` 隔离** | §9.1、§9.2、§10.1：锁定仅支持新世界并列出完整清退面；两套 GameTest 与 `empty_*` 一并迁出并移除 `SpaceIndustryMod` 生产注册 |
| **P1** | **7 · 锁定稳定可解析制品** | §1 头、§9.2、§10.1：弃用 CI `6.0.11-346`（裸 POM / slim JAR 404），改为官方稳定 `Create 6.0.10` + `Flywheel 1.0.6` 并补齐 Gate 0 验证矩阵 |
| **P2** | **Create `SU/|RPM|` 缩放与连通分量/边全接入** | §4.2、§5、§10.2 T17：上报 `baseCap = SU_output / |RPM|` 并区分 4 种运行态；接入 `DuctLink`/`OpenSharedDoor` 与导热板互斥计热 |

---

## 10. 分期交付与验收门禁

### 10.1 阶段划分

| 阶段 | 核心交付 | 验收门禁 |
| --- | --- | --- |
| **Phase 0 · 蒸汽物理内核** | `spaceindustry-core/steam/*`、蓄热预留、`HeatLedger` 双守恒升级 | 既有 **33/33** 单测全绿 + 新增 **T14–T16** 全绿（无 MC 依赖） |
| **Phase 1 · 动力闭环与表现力** | **Gate 0（`Create 6.0.10` / `Flywheel 1.0.6` / `Ponder` / `Registrate` 干净缓存与中英文路径验证、Mixin refmap 与命中计数、`runClient`、`runServer`、独立 `src/gametest` `runGameTestServer` 无双注册、发布包零测试类引用）**；`firebox_grate`、`conductive_plate`、`thermal_louver`、`evaporator_casing`、`steam_piston`、`pressure_relief_valve`、`condenser_bank`、`wall_thermometer`；`CustomPacketPayload` 客户端同步契约（§6.1）、黑体发光、往复喘振、粒子与音效 | Gate 0 率先通过；服务端 GameTest 通过 **T17**（含 3 区块轮换卸载与 `unloadedCapacity` 核验）；实机客户端核验视觉/声效与光影兼容性；独立发布 JAR 不含 GameTest 类 |
| **Phase 2 · 生态产线与整合包兼容** | `thermal_hearth_bed`（3D 物料 + 传送带/机械手）、鼓风机温控热风（`AirCurrent` 适配层）、原版耕地天窗温室、`Cold Sweat`/`Tough As Nails` 软兼容、`disableVanillaBlazeBoilers` 窄 Mixin 开关、新版《初燃·蒸汽双房》示范场景 | 服务端 GameTest 通过 **T18**（双支路全闭环 + Mixin/鼓风机/作物边界矩阵）；完成首轮无提示盲测 |

### 10.2 新增验收用例（T14–T18）与三个最小验证场景
在扩建完整《初燃·蒸汽双房》演示前，必须先跑通 **3 个最小验证场景**：① 一格房间（`V = 1`）双竞争蒸汽支路联合限流；② 三区块轮换卸载与乱序双重载 + Create `KineticNetwork.unloadedCapacity` 残留排查；③ 双流体端口同刻争抢最后 `1 mB`。

- **T14（双守恒、第一定律焓账与连通分量稳定性）**：在共享房间多支路、冷热混合房、任意遍历顺序互换、四分之一步长（`dt/4`）对照及刻意触发迭代预算耗尽零提交场景下，验证正常做功稳态满足 `Q_cond = Q_evap - W_mech - Q_loss`、堵转时冷凝热负荷升高；每子步逐回路及全厂热量残差 `< 0.01 U/s`、质量残差 `< 0.01 kg`，有界无漂移。
- **T15（背压、干烧、示范可达性与凝水槽上限）**：先验证 `108–138°C` 蒸发房与冷端围护排热上限下的稳态发电可达性；逐步升高冷凝室温度、减小 `N_pipes` 或堵满 `M_cond` 凝水槽，断言 `P_low` 单调抬升、`ΔP` 与 `SU_output` 单调下降；切断供水后断言 `dm_evap = 0` 且高温室升温不吞水。
- **T16（唯一库存、`IFluidHandler` 竞态与拆并结算）**：验证两端同刻抢最后 `1 mB`、`SIMULATE` 后区块卸载再 `EXECUTE`、半燃拆机不退已点燃整件、反复存读无复制漂移、过压泄压按 `h_high` 扣账，以及确认拆并按相别与 `V_chamber` 分配且孤儿质量有账返还/排放。
- **T17（Create 集成、跨区块冻结与动力容量缩放）**：实机 `runGameTestServer` 验证三区块轮换卸载与乱序重载两次（冻结期间 `IFluidHandler` 返回 `0`、无强加载、无重复结算）、活塞卸载后 `KineticNetwork.unloadedCapacity` 无残留供能、以及 `baseCap = SU_output / |RPM|` 在空载/正常/堵转/反驱四种工况下均符合预期。
- **T18（生态产线、窄 Mixin 与兼容性矩阵）**：验证开放热床 3D 进出料；`disableVanillaBlazeBoilers` 在普通/超燃/余烬/第三方热源下的行为与 Mixin 命中次数；鼓风机热风反转、关门、降温、双风机争用及原版洗矿/烟熏不受影响；原版耕地天窗温室 `CropGrowEvent.Pre` 加速/热害停长且 `AGE` 变化不触发房间重扫；无兼容模组时软兼容层零报错。

### 10.3 留待实现计划阶段决定的细节
- `k_evap`、`k_cond`、`h_fg`、`K_eos`、`C_cond_per_pipe`、`P_relief`、`D_piston`、`K_SU_PER_U` 的具体候选数值（Phase 0 跑参数扫描并确认 `108–138°C` 发电可达后固化进 `SimParams`）；
- 黑体自发光纹理分层图集与音效采样来源（自制程序化生成或 CC0 音频素材）；
- 是否在 `0.5.0-alpha.1` 的日志与启动提示中显式标注旧版 `spaceindustry-0.4.0-alpha.3` 存档不受支持。
