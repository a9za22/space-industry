# 《初燃·蒸汽双房》试玩

## 安装

使用 Java 21、Minecraft 1.21.1、NeoForge 21.1.268 新建独立实例。在实例的 `mods/` 放入本目录的 `spaceindustry-0.5.0-alpha.1.jar` 和 [Create 6.0.10 的正式 1.21.1 安装包](https://www.curseforge.com/minecraft/mc-mods/create/files/7963363)。正式 Create 包内含 Flywheel 1.0.6、Ponder 和 Registrate。v0.5 使用新世界存档结构，请为本次试玩单独创建一个新世界。

## 试玩顺序

1. 新建允许命令的创造模式超平坦世界，在空地执行 `/firstfire build`。默认地板抬高一格，为地板下的收割马达留位。也可用 `/firstfire build <x> <y> <z>` 指定地板西北角，预留至少 15×5×8 格空地及马达空位。门外木桶有分析仪、护目镜和补给。
2. 执行 `/firstfire start`。首次启动给蒸发壁注水，并开启供矿和供煤。原铁经西室 Create 传送带进入热工床，活塞带动相邻动力轴。沿正门外铜管可观察机械泵从东往西回水。读稳态前等门关好。
3. 东室的 Create 机械轴承带动收割头绕田块旋转。成熟小麦进入随动木桶，经可携储存接口由黄铜漏斗过滤后交给入口漏斗链；种子留在随动木桶。东室热工床每处理 4 个小麦产出 1 个压块，沿东室地面与隔墙漏斗送回炉排。待当前燃料结算后查看炉排燃料类型。西外墙置物台可用原铁演示热风冶炼。
4. 用 `/firstfire cut` 暂停供矿，等在制批次结束再读温度、风门热流与压力。用 `/firstfire seal` 换掉温室天窗并观察背压和输出变化，再用 `/firstfire unseal` 恢复采光。可自行改墙、开度、围护或物流，对照改前改后读数。
5. `/firstfire start` 恢复供料。`/firstfire stop` 锁住两路补给，正在燃烧的燃料与锁定的物料批次自然结算。命令作用于 96 格内最近的已生成示范。

## 旧玩法如何延续

| 原《第一炉》 | 《初燃·蒸汽双房》 |
| --- | --- |
| 无控制器成房、材质漏热、拆建造房 | 保留，通过分析仪和温度表观察 |
| 炉芯、冶炼台、苗床、烘干台 | 炉排供热、开放热工床加工、原版耕地生长 |
| 隔墙格栅分配余热 | 调风门，也可利用冷凝余热和定向导热板 |
| 小麦压块回炉 | 碰到成熟作物的收割头采收，接口卸货后烘干，漏斗返炉 |
| 暂停供矿寻找失衡 | 保留，并增加看压力、回水与蒸汽动力的环节 |

机械泵、鼓风机、矿石带和收割轴承由各自的 Create 创造马达驱动。活塞动力可由相邻轴读出。小麦经可携储存接口与黄铜漏斗过滤、原版漏斗链进入烘干床，压块再经漏斗链回炉；示范适配器只负责低矮热工床与相邻传送带/漏斗之间的两个端点转料（矿石带末端进炉、压块离开烘干床进入相邻回料漏斗）。持续自给与不同整合包的平衡需要独立试玩。

`config/spaceindustry-common.toml` 中的两个兼容开关默认关闭。`disableVanillaBlazeBoilers` 控制烈焰人燃烧室能否给 Create 锅炉供热。`replaceBlazeBurnerForBasin` 单独控制搅拌盆，开启后用导热板供热，85°C 支持加热配方，150°C 支持超热配方。

## 开发实例复跑

在仓库根目录以 JDK 21 执行 `gradlew.bat -PisolatedDemoClient :spaceindustry-neoforge:runClient`。存档、模组放置目录和设置在 `spaceindustry-neoforge/build/runs/demo-client/`。

全量验证用 `pwsh -File tools/Verify-Demo.ps1`，设置 `JAVA_HOME_21` 后运行。验证产物可放入 `spaceindustry-neoforge/build/runs/demo-jar-client/mods/`，再执行 `gradlew.bat -PisolatedDemoJar :spaceindustry-neoforge:runClient`。
