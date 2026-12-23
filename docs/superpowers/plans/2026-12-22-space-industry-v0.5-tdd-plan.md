# 《空间工业：初燃》Demo v0.5 (Create 6.0 建筑热力学与蒸汽拓展) TDD Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use subagent-driven-development (recommended) or executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Transform《空间工业：初燃》from v0.4's 4 black-box 1×1 machines into a Create 6.0.10 native architectural thermodynamics and Rankine steam expansion with 9 single-responsibility thermal components, coupled backward-Euler dual-conservation physics, external Create fluid-pipe return, dynamic SU/RPM piston kinetics, in-world visual/audio feedback, vanilla farmland skylight greenhouses, Encased Fan hot air, and optional Blaze Boiler replacement plus survival-temperature soft compatibility.

**Architecture:** Keep `spaceindustry-core` zero-Minecraft pure Java 21, adding `com.spaceindustry.core.steam` to solve active thermal-steam connected components via atomic backward-Euler transactions (`maxIter = 8`, `maxSubsplits = 4`, failure zero-commit) alongside the existing 33-test thermal baseline. Build `spaceindustry-neoforge` on Create `6.0.10` + Flywheel `1.0.6` with dedicated `src/gametest` isolation, `schemaVersion = 2` new-world-only persistence with `generation`-guarded single-owner inventories, bandwidth-capped `CustomPacketPayload` client visuals, client-isolated Flywheel renderers, and separate narrow hooks for the Create boiler and Basin heat queries.

**Tech Stack:** Java 21 (Zulu `21.0.13.1`), Gradle `9.2.1`, JUnit `5.14.5`, Minecraft `1.21.1`, NeoForge `21.1.268`, ModDevGradle `2.0.151`, Create `6.0.10`, Flywheel `1.0.6`, Ponder & Registrate (exact matching versions pinned in Gate 0), Mixin.

**Spec:** `docs/superpowers/specs/2026-12-22-space-industry-v0.5-create-steam-design.md` (`v0.5-r3`, finalized on `feat/v0.5-create-steam`)

## Global Constraints

- Always set `$env:JAVA_HOME = $env:JAVA_HOME_21; $env:Path = "$env:JAVA_HOME_21\bin;$env:Path"` before every Gradle invocation; never commit hardcoded local JDK paths into `gradle.properties`.
- Keep `org.gradle.jvmargs=-Xmx1G -Dfile.encoding=COMPAT`, `JavaCompile` UTF-8, `moddev_disable_recompilation=true`, and Parchment skipped when `disableRecomp` is `true` (Windows CP936 Chinese-path `@argfile` and 32-thread Vineflower OOM guardrails).
- Lock `com.simibubi.create:create-1.21.1:6.0.10` and `dev.engine-room.flywheel:flywheel-neoforge-1.21.1:1.0.6` (with matching `Ponder` and `Registrate` exact coordinates verified in Task 5 Gate 0); declare `create` as `required` (`versionRange="[6.0,)"`, `ordering="AFTER"`) in `neoforge.mods.toml`; isolate all Flywheel visual classes strictly to the client side.
- Fixed `4` substeps/s (`dt = 0.25 s`), `1 kg = 1000 mB`, liquid reference enthalpy `h_liq_ref = 0 U/kg`, `P_atm = 101.325 kPa`, `P_gauge in [0, P_max]`, `M == 0 => P_gauge = 0`, `C_solid` in `U/°C`, `maxIter = 8`, `maxSubsplits = 4` (min `dt = 0.015625 s`), `η_cap + η_loss <= 0.95`.
- Dual conservation enforced per loop AND plant-wide: heat residual `/ dt < 0.01 U/s` and mass residual `< 0.01 kg`.
- External Create fluid pipe return ONLY (`evaporator_casing` fill-only → `M_water`; `condenser_bank` drain-only ← `M_cond`); zero hidden internal auto-return; `SteamLoopState` is the sole owner of `M_water / M_cond / M_high / M_low / U_high / U_low`.
- Create `KineticBlockEntity` (`steam_piston`) MUST report `baseCap = (RPM > 0) ? (SU_output / abs(RPM)) : 0` to counter Create's `KineticNetwork.getActualCapacity` multiplication by `|RPM|`.
- Two scoped compatibility hooks under `compat/create/mixin`. `BoilerDataMixin` wraps `BoilerHeater.findHeat` inside `BoilerData.updateTemperature` for the exact Blaze Burner when `disableVanillaBlazeBoilers` is enabled. `BasinBlockEntityMixin` wraps the placed Basin's heat lookup for the separate `replaceBlazeBurnerForBasin` toggle.
- NEVER add closeable `thermal_louver` ID directly to `#create:fan_transparent`.
- No fragile screen-space post-processing shaders (all visuals must be readable under vanilla rendering and Iris/SolisShader).
- New-world-only policy for `v0.5`: `SpaceIndustrySavedData` uses `schemaVersion = 2`; loading legacy `v0.4` saves without `schemaVersion = 2` logs a clear warning and safely discards obsolete `SavedData` without retaining legacy migration BlockEntities.
- Dedicated `src/gametest` isolation: release JAR and ordinary dedicated server MUST contain zero GameTest classes, test structures (`empty_*.nbt`), or test registration references.
- Retain all 33 existing `spaceindustry-core` JUnit 5 tests passing without regression.

## Review Focus

1. Empty chamber or zero RPM division safety (`M_high = 0`, `M_low = 0`, `RPM = 0` must never produce `NaN`/`Infinity`, and Create receives `baseCap = 0`) → pinned in **Task 1** (`emptyChamberAndZeroRpmStayFinite`) and **Task 7** (`pistonZeroRpmReportsZeroBaseCap`).
2. Fractional `kg` vs integer `mB` drift across repeated micro-transfers (repeated `1 mB` / sub-`mB` ticks must preserve exact mass without truncation loss or rounding-up dupe) → pinned in **Task 3** (`fractionalKgRemainderPreservesExactMassAcross1000MicroTransfers`).
3. Full condensate tank (`M_cond` at capacity) in an icy `20°C` cold room (must halt condensation, elevate `P_low` backpressure, and stall the piston rather than silently venting or teleporting water) → pinned in **Task 3** (`fullCondensateTankTriggersBackpressureEvenInColdRoom`) and **Task 7** (`fullCondensateTankStallsPistonInColdRoom`).
4. Single-port removal, piston push, or Create Contraption pickup on a multi-port steam loop (must settle once, preserve surviving loop inventory, never drop whole-loop mass, and invalidate stale `IFluidHandler` capabilities) → pinned in **Task 7** (`singlePortRemovalOrMovePreservesSurvivingLoopAndInvalidatesCap`).
5. Closed `thermal_louver` blocking active `EncasedFan` hot air immediately + vanilla crop `AGE` increment inside a greenhouse not triggering room freeze/rescan → pinned in **Task 10** (`closedLouverBlocksFanHotAirImmediately`) and **Task 11** (`cropAgeIncrementDoesNotFreezeOrRescanRoom`).

---

## File Structure Map

### `spaceindustry-core` (pure Java 21, zero MC dependency)
- Create: `src/main/java/com/spaceindustry/core/steam/SteamParams.java`
- Create: `src/main/java/com/spaceindustry/core/steam/SaturationCurve.java`
- Create: `src/main/java/com/spaceindustry/core/steam/SteamWorkRegime.java`
- Create: `src/main/java/com/spaceindustry/core/steam/SteamLoopState.java`
- Create: `src/main/java/com/spaceindustry/core/steam/SteamMassLedger.java`
- Create: `src/main/java/com/spaceindustry/core/steam/SteamBranchSpec.java`
- Create: `src/main/java/com/spaceindustry/core/steam/ConductivePlateAccounting.java`
- Create: `src/main/java/com/spaceindustry/core/steam/SolverStepResult.java`
- Create: `src/main/java/com/spaceindustry/core/steam/ComponentThermalSteamSolver.java`
- Create: `src/main/java/com/spaceindustry/core/steam/SteamFluidPortController.java`
- Create: `src/main/java/com/spaceindustry/core/steam/SteamTopologyReconciler.java`
- Create: `src/main/java/com/spaceindustry/core/steam/FireboxGrateState.java`
- Modify: `src/main/java/com/spaceindustry/core/config/SimParams.java`
- Modify: `src/main/java/com/spaceindustry/core/sim/HeatLedger.java`
- Modify: `src/main/java/com/spaceindustry/core/thermal/ThermalNetworkSolver.java`
- Modify: `src/main/java/com/spaceindustry/core/world/DeviceRole.java`
- Modify: `src/main/java/com/spaceindustry/core/spatial/ScannedRoom.java`
- Modify: `src/main/java/com/spaceindustry/core/spatial/RoomScanner.java`
- Test: `src/test/java/com/spaceindustry/core/SteamStateAndEosTest.java`
- Test: `src/test/java/com/spaceindustry/core/T14SteamConservationAndStabilityTest.java`
- Test: `src/test/java/com/spaceindustry/core/T15ReachabilityAndBackpressureTest.java`
- Test: `src/test/java/com/spaceindustry/core/T16FluidRaceAndSplitTest.java`
- Test: `src/test/java/com/spaceindustry/core/V05SpatialScannerTest.java`

### `spaceindustry-neoforge` & Root Build
- Modify: `build.gradle`, `gradle.properties`, `spaceindustry-neoforge/build.gradle`, `spaceindustry-neoforge/src/main/templates/META-INF/neoforge.mods.toml`, `tools/MachineArt.java`
- Create: `spaceindustry-neoforge/src/main/resources/spaceindustry.mixins.json`
- Move to `src/gametest/`: `SpaceIndustryGameTests.java`, `FirstFireGameTests.java`, `empty_16x10x16.nbt`, `empty_20x12x20.nbt`
- Delete (retire v0.4 4-in-1 black-box machines): `block/MachineBlock.java`, `block/MachineBlockEntity.java`, `block/HeatGrilleBlock.java` (replaced by `ThermalLouverBlock`), plus `burner_core`, `smelting_bench`, `crop_bed`, `biomass_dryer` blockstates/models/textures/loot tables
- Create: `config/SpaceIndustryConfig.java`
- Create: `state/{SteamLoopRuntime,SteamLoopTopologyScanner}.java`
- Create: `block/components/{FireboxGrateBlock,FireboxGrateBlockEntity,ConductivePlateBlock,ThermalLouverBlock,ThermalLouverBlockEntity,EvaporatorCasingBlock,EvaporatorCasingBlockEntity,SteamPistonBlock,SteamPistonBlockEntity,PressureReliefValveBlock,PressureReliefValveBlockEntity,CondenserBankBlock,CondenserBankBlockEntity,WallThermometerBlock,WallThermometerBlockEntity,ThermalHearthBedBlock,ThermalHearthBedBlockEntity}.java`
- Create: `network/{RoomVisualSyncPayload,SteamLoopVisualSyncPayload,ClientVisualSyncHandler}.java`
- Create (client-isolated): `client/{ClientSetup,BlackbodyTintProvider,SteamPistonVisual,ThermalLouverVisual,WallThermometerVisual,ThermalHearthBedRenderer,ThermalParticleEmitter,ThermalAudioController}.java`
- Create: `compat/create/SteamKineticAdapter.java`, `compat/create/fan/{HotAirFanProcessingType,ThermalAirCurrentAdapter}.java`, `compat/create/mixin/BoilerDataMixin.java`
- Create: `compat/temperature/{TemperatureCompatBootstrap,ColdSweatBridge,ToughAsNailsBridge}.java`
- Create: `event/GreenhouseCropHandler.java`
- Modify: `SpaceIndustryMod.java`, `registry/{ModBlocks,ModBlockEntities,ModItems,ModCreativeTabs}.java`, `event/RoomEventHandlers.java`, `world/NeoForgeWorldView.java`, `state/{RoomWorldManager,SpaceIndustrySavedData}.java`, `item/EngineeringAnalyzerItem.java`, `demo/{FirstFire,FirstFireLayout}.java`
- Create tests in `spaceindustry-neoforge/src/gametest/java/com/spaceindustry/neoforge/gametest/`: `SchemaMigrationAndFreezeGameTests.java`, `Phase1ComponentsAndPortsGameTests.java`, `T17SteamLoopIntegrationGameTests.java`, `ThermalHearthBedGameTests.java`, `FanHotAirGameTests.java`, `VanillaGreenhouseGameTests.java`, `BlazeBoilerAndCompatGameTests.java`, `T18FullEcosystemDemoGameTests.java`

---

## Phase 0 · Pure Java Steam Thermodynamics Core (`spaceindustry-core`)

### Task 1: Steam Parameters, Closed-Form EOS, State & Mass Ledger

**Files:**
- Create: `spaceindustry-core/src/main/java/com/spaceindustry/core/steam/SteamParams.java`
- Create: `spaceindustry-core/src/main/java/com/spaceindustry/core/steam/SaturationCurve.java`
- Create: `spaceindustry-core/src/main/java/com/spaceindustry/core/steam/SteamWorkRegime.java`
- Create: `spaceindustry-core/src/main/java/com/spaceindustry/core/steam/SteamLoopState.java`
- Create: `spaceindustry-core/src/main/java/com/spaceindustry/core/steam/SteamMassLedger.java`
- Modify: `spaceindustry-core/src/main/java/com/spaceindustry/core/config/SimParams.java`
- Modify: `spaceindustry-core/src/main/java/com/spaceindustry/core/sim/HeatLedger.java`
- Test: `spaceindustry-core/src/test/java/com/spaceindustry/core/SteamStateAndEosTest.java`

**Interfaces:**
- Consumes: `com.spaceindustry.core.math.PiecewiseLinearCurve`
- Produces:
  - `record SteamParams(double pAtmKpa, double pMaxKpa, double latentHeatHfg, double kEvap, double kCond, double kEos, double vCell, double vMin, double condCapKgPerPipe, double dPiston, double etaMech, double etaCap, double etaLoss, double kSuPerU, double kRpm, double pRatedKpa, double rpmMax, double pReliefDefaultKpa, double solidThermalMassPerBrick, double openExhaustCoeff, double reliefCoeff, int maxIter, int maxSubsplits, SaturationCurve saturationCurve)` with `static SteamParams defaults()` (`pAtmKpa = 101.325`, `etaCap + etaLoss <= 0.95`, `maxIter = 8`, `maxSubsplits = 4`)
  - `final class SaturationCurve` with `double tSatFromGaugeKpa(double pGaugeKpa)` and `double gaugeKpaFromTSat(double tSatC)` over `[0, pMaxKpa]` (`0 -> 100°C`, `100 -> 120°C`, `300 -> 144°C`, `600 -> 165°C`)
  - `enum SteamWorkRegime { NO_LOAD, NORMAL, OVERLOAD_STALL, BACK_DRIVEN }`
  - `final class SteamLoopState` holding `loopId`, `generation`, `lastCommitNonce`, `waterMassKg`, `condensateMassKg`, `highSteamMassKg`, `lowSteamMassKg`, `highSteamInternalU`, `lowSteamInternalU`, `highChamberVolume`, `lowChamberVolume`, `pendingReturnKg`; methods `specificEnthalpyHigh()`, `specificEnthalpyLow()`, `gaugePressureHighKpa(SteamParams)`, `gaugePressureLowKpa(SteamParams)`, `tSatHighC(SteamParams)`, `tCondSatLowC(SteamParams)`, `snapshot()`, `restoreFrom(SteamLoopState)`
  - `final class SteamMassLedger` with `recordSubstep(double dt, double waterAfter, double condAfter, double highAfter, double lowAfter, double mIn, double mOut, double mRelief, double mOpenExhaust)` and `maxSubstepResidual()`, `cumulativeResidual()`
  - `HeatLedger.recordSteamSubstep(double dt, double storedRoomsAndBricksAndSteamU, double burnerHeat, double envHeatLoss, double ductHeatLoss, double processHeat, double wMech, double qLossEnv, double qRelief, double qOpenExhaust, double breachBurnHeat)` (preserving existing `recordSubstep` signature unchanged)

- [ ] **Step 1: Write failing test `SteamStateAndEosTest.java`**

```java
class SteamStateAndEosTest {
    @Test void eosIsMonotoneAndRecoversGaugePressureFromMassEnthalpyVolume() {
        SteamParams p = SteamParams.defaults();
        double p1 = SteamLoopState.computeGaugePressureKpa(p, 1.0, p.latentHeatHfg(), 4.0);
        double p2 = SteamLoopState.computeGaugePressureKpa(p, 2.0, 2.0 * p.latentHeatHfg(), 4.0);
        double p3 = SteamLoopState.computeGaugePressureKpa(p, 2.0, 2.0 * p.latentHeatHfg(), 2.0);
        assertTrue(p1 > 0.0 && p2 > p1 && p3 > p2 && p3 <= p.pMaxKpa());
    }
    @Test void emptyChamberAndZeroRpmStayFinite() {
        SteamParams p = SteamParams.defaults();
        SteamLoopState s = SteamLoopState.empty("loop-0", 1L, 0.0, 0.0);
        assertEquals(0.0, s.specificEnthalpyHigh());
        assertEquals(0.0, s.specificEnthalpyLow());
        assertEquals(0.0, s.gaugePressureHighKpa(p));
        assertEquals(0.0, s.gaugePressureLowKpa(p));
        assertEquals(100.0, s.tSatHighC(p), 1e-9);
        assertEquals(0.0, SteamLoopState.computeBaseCapacity(120.0, 0.0));
        assertTrue(Double.isFinite(s.gaugePressureHighKpa(p)));
    }
    @Test void saturationCurveIsMonotoneAndBounded() {
        SaturationCurve c = SteamParams.defaults().saturationCurve();
        assertEquals(100.0, c.tSatFromGaugeKpa(0.0), 1e-9);
        assertEquals(120.0, c.tSatFromGaugeKpa(100.0), 1e-9);
        assertEquals(144.0, c.tSatFromGaugeKpa(300.0), 1e-9);
        assertEquals(165.0, c.tSatFromGaugeKpa(600.0), 1e-9);
        assertEquals(100.0, c.tSatFromGaugeKpa(-50.0), 1e-9);
        assertEquals(165.0, c.tSatFromGaugeKpa(9999.0), 1e-9);
        assertEquals(300.0, c.gaugeKpaFromTSat(144.0), 1e-6);
    }
    @Test void massAndHeatLedgersCancelInternalTransfers() {
        SteamMassLedger ml = new SteamMassLedger(10.0);
        ml.recordSubstep(0.25, 8.0, 1.0, 0.6, 0.3, 0.5, 0.4, 0.1, 0.1);
        assertTrue(ml.maxSubstepResidual() < 1e-9);
        HeatLedger hl = new HeatLedger(1000.0);
        hl.recordSteamSubstep(0.25, 1100.0, 200.0, 20.0, 5.0, 10.0, 30.0, 15.0, 12.0, 8.0, 0.0);
        assertTrue(hl.maxSubstepResidualPerSec() < 1e-9);
    }
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `$env:JAVA_HOME = $env:JAVA_HOME_21; .\gradlew.bat :spaceindustry-core:test --tests "*SteamStateAndEosTest"`
Expected: FAIL (missing `com.spaceindustry.core.steam` classes and `HeatLedger.recordSteamSubstep`).

- [ ] **Step 3: Implement `SteamParams`, `SaturationCurve`, `SteamWorkRegime`, `SteamLoopState`, `SteamMassLedger`, and extend `SimParams` + `HeatLedger`**

Pin exact EOS formula in `SteamLoopState.computeGaugePressureKpa`:
`vEff = Math.max(p.vMin(), chamberVolume); h = (massKg > 0.0) ? (internalU / massKg) : 0.0; return (massKg > 0.0 && internalU > 0.0) ? clamp(p.kEos() * (massKg / vEff) * (h / p.latentHeatHfg()), 0.0, p.pMaxKpa()) : 0.0;`
Enforce `p.etaCap() + p.etaLoss() <= 0.95` and `p.pAtmKpa() == 101.325` in `SteamParams` compact constructor. Implement `computeBaseCapacity(double suOutput, double rpm)` returning `(rpm > 0.0) ? (suOutput / Math.abs(rpm)) : 0.0`. Keep `SimParams.defaults()` backward compatible by exposing `steamParams()` with a default method or secondary constructor preserving all existing fields.

- [ ] **Step 4: Run test suite to verify pass**

Run: `$env:JAVA_HOME = $env:JAVA_HOME_21; .\gradlew.bat :spaceindustry-core:test`
Expected: PASS (`SteamStateAndEosTest` + all 33 existing core tests green).

- [ ] **Step 5: Commit**

```powershell
git add spaceindustry-core
git commit -m 'feat(core): add steam EOS, params, loop state, and dual conservation ledgers'
```

---

### Task 2: Connected-Component Coupled Backward-Euler Thermal-Steam Solver (T14 + Minimal Scenario #1)

**Files:**
- Create: `spaceindustry-core/src/main/java/com/spaceindustry/core/steam/SteamBranchSpec.java`
- Create: `spaceindustry-core/src/main/java/com/spaceindustry/core/steam/ConductivePlateAccounting.java`
- Create: `spaceindustry-core/src/main/java/com/spaceindustry/core/steam/SolverStepResult.java`
- Create: `spaceindustry-core/src/main/java/com/spaceindustry/core/steam/ComponentThermalSteamSolver.java`
- Modify: `spaceindustry-core/src/main/java/com/spaceindustry/core/thermal/ThermalNetworkSolver.java`
- Test: `spaceindustry-core/src/test/java/com/spaceindustry/core/T14SteamConservationAndStabilityTest.java`

**Interfaces:**
- Consumes: `SteamParams`, `SteamLoopState`, `SteamWorkRegime`, `ThermalEdge`, `LinearSolver`, `SimParams`
- Produces:
  - `record SteamBranchSpec(String loopId, int hotRoomIdx, int coldRoomIdx, int pistonRoomIdx, double plateArea, int condenserPipes, boolean openExhaust, double reliefSetpointKpa, SteamWorkRegime regime)` (`pistonRoomIdx == -1` routes `Q_loss` to `qLossEnv`)
  - `enum ConductivePlateAccounting { SHARED_INTERIOR_WALL, EXTERIOR_SHELL }` with helper preventing double-counting between inter-room conductance and exterior env loss
  - `record SolverStepResult(boolean committed, int iterationsUsed, int subsplitsUsed, boolean solverFault, double[] roomStoredHeatAfter, double[] roomEndTempC, double[] envLoss, double[] ductLoss, double[] edgeHeatAtoB, Map<String, LoopStepMetrics> loopMetrics, double maxHeatResidualPerSec, double maxMassResidualKg)`
  - `record LoopStepMetrics(double qEvap, double qCond, double wMech, double qLossToRoom, double qLossEnv, double qRelief, double qOpenExhaust, double dmEvap, double dmWork, double dmCond, double dmRelief, double dmOpenExhaust, double suOutput, double rpmTarget, double baseCapacity)`
  - `ThermalNetworkSolver.solveWithVirtualBoundaries(double dt, double[] capacities, double[] storedBefore, double[] envG, double[] explicitQ, double[] virtualG, double[] virtualRefDeltaT, List<ThermalEdge> edges)` (existing `step(...)` delegates with zero arrays)
  - `ComponentThermalSteamSolver.stepComponent(double dt, ComponentInput input)` executing snapshot → proposed deltas → backward-Euler component iteration (`dt * K_total` on diagonal, `dt * K_total * (T_sat - T_amb)` on RHS) with deterministic loop-ID sorting for order independence, `maxIter = 8`, `maxSubsplits = 4` (min `dt = 0.015625 s`), zero-commit + `solverFault = true` on budget exhaustion

- [ ] **Step 1: Write failing test `T14SteamConservationAndStabilityTest.java`**

Include all 7 tests verifying T14 + Minimal Scenario #1:
- `singleVoxelDualCompetingSteamBranchesStayBounded`: `V = 1` (`C = 1.2 U/°C`), two competing branches each `K = 3.0` (`K_total = 6.0 > 4.8`), verify no overshoot past `T_sat` (`110°C` stays `>= 100°C`, `40°C` stays `<= 100°C`), zero negative temperatures, and dual residuals `< 0.01`.
- `hotAndColdMixedRoomConservesFirstLawAndEnthalpy`: one room hosts an evaporator branch and another loop's condenser branch simultaneously; assert per-loop and plant-wide heat residual `/ dt < 0.01 U/s` and mass residual `< 0.01 kg`, and steady-state `Q_cond == Q_evap - W_mech - Q_loss` within `1e-3`.
- `traversalOrderPermutationProducesIdenticalState`: reverse loop and edge list orders; assert identical final temperatures, `M`, `U`, and `SU` within `1e-9`.
- `quarterStepRefinementMatchesWithinTolerance`: compare `dt = 0.25` vs four substeps of `dt = 0.0625`; assert bounded agreement and zero drift.
- `budgetExhaustionCommitsZeroAndRaisesFault`: inject `maxIter = 1`, `maxSubsplits = 0` with stiff competing branches; assert `result.committed() == false`, `result.solverFault() == true`, and input room/steam states unchanged bit-for-bit.
- `stalledPistonRaisesCondenserHeatLoad`: compare `NORMAL` vs `OVERLOAD_STALL`; assert `qCond(stall) > qCond(normal)` while `wMech(stall) == 0.0`.
- `thirtyGameMinuteAsymmetricLoopDualConservation`: run `7200` substeps (`1800 s` at `dt = 0.25 s`) on asymmetric 2-room and 3-room networks; assert every substep heat residual `/ dt < 0.01 U/s`, mass residual `< 0.01 kg`, and cumulative drift `< 1e-6`.

- [ ] **Step 2: Run test to verify it fails**

Run: `$env:JAVA_HOME = $env:JAVA_HOME_21; .\gradlew.bat :spaceindustry-core:test --tests "*T14SteamConservationAndStabilityTest"`
Expected: FAIL (missing `ComponentThermalSteamSolver` classes).

- [ ] **Step 3: Implement `ThermalNetworkSolver.solveWithVirtualBoundaries` and `ComponentThermalSteamSolver`**

Sort branches canonically by `loopId` before accumulation so traversal permutations produce bit-identical matrix assembly. Route `Q_loss` to `explicitQ[pistonRoomIdx]` when `pistonRoomIdx >= 0`, else add to `qLossEnv`. Clamp `W_mech <= E_in * etaCap` and `Q_loss = E_in * etaLoss`. Clamp `dm_cond <= min(Q_cond / h_low, M_low, condCapFree)` where `condCapFree = max(N_pipes * condCapKgPerPipe - M_cond, 0)`. Enforce `BACK_DRIVEN` regime to output `W_mech = 0`, zero negative steam generation. On budget exhaustion (`subsplits > maxSubsplits`), return `committed = false, solverFault = true` leaving original state untouched.

- [ ] **Step 4: Run tests to verify pass**

Run: `$env:JAVA_HOME = $env:JAVA_HOME_21; .\gradlew.bat :spaceindustry-core:test`
Expected: PASS (all 33 legacy + Task 1 + T14 tests green).

- [ ] **Step 5: Commit**

```powershell
git add spaceindustry-core
git commit -m 'feat(core): add coupled backward-Euler thermal-steam component solver (T14)'
```

---

### Task 3: Reachability Calibration, Fluid Port Controller & Deterministic Split/Merge (T15 + T16 + Minimal Scenario #3 Core)

**Files:**
- Create: `spaceindustry-core/src/main/java/com/spaceindustry/core/steam/SteamFluidPortController.java`
- Create: `spaceindustry-core/src/main/java/com/spaceindustry/core/steam/SteamTopologyReconciler.java`
- Create: `spaceindustry-core/src/main/java/com/spaceindustry/core/steam/FireboxGrateState.java`
- Modify: `spaceindustry-core/src/main/java/com/spaceindustry/core/steam/SteamParams.java` (freeze calibrated candidate constants if sweep tunes them)
- Test: `spaceindustry-core/src/test/java/com/spaceindustry/core/T15ReachabilityAndBackpressureTest.java`
- Test: `spaceindustry-core/src/test/java/com/spaceindustry/core/T16FluidRaceAndSplitTest.java`

**Interfaces:**
- Consumes: `SteamParams`, `SteamLoopState`, `ComponentThermalSteamSolver`, `BurnerState`, `VoxelPos`
- Produces:
  - `enum FluidPortDirection { EVAP_FILL_ONLY, COND_DRAIN_ONLY }`
  - `final class SteamFluidPortController` with `int fill(SteamLoopState loop, long expectedGeneration, boolean frozen, int amountMb, boolean execute)` and `int drain(SteamLoopState loop, long expectedGeneration, boolean frozen, int maxDrainMb, boolean execute)` (exact `1 kg = 1000 mB` conversion, tracks fractional `double` kg remainder inside `SteamLoopState` so `mB` rounding never loses or dupes mass; `SIMULATE` is pure read; `EXECUTE` re-checks `generation == loop.generation()`, `!frozen`, and headroom)
  - `final class SteamTopologyReconciler` with `SplitResult split(SteamLoopState old, List<ChamberPartition> partitions)` (allocates `M_water`, `M_cond`, `M_high`, `M_low`, `U_high`, `U_low` proportionally by phase and `V_chamber`, assigning rounding remainder to lowest `VoxelPos`, routing unowned/orphaned mass to `pendingReturnKg` or logged `mOpenExhaust / qBreach`) and `SteamLoopState merge(String newId, long newGeneration, List<SteamLoopState> parts, double newHighVol, double newLowVol)`
  - `final class FireboxGrateState` wrapping `BurnerState` where ignition deducts exactly 1 fuel item once and `onRemoved()` returns only unignited slot items (zero mid-burn refund of the lit item)

- [ ] **Step 1: Write failing tests `T15ReachabilityAndBackpressureTest.java` and `T16FluidRaceAndSplitTest.java`**

Pin assertions:
- **T15**:
  - `hotRoomSustains108To138CAndColdRoomEnvelopeCapsSteadyOutput`: dual-room demo parameter sweep sustains west room within `[108.0, 138.0]°C` (strictly `< 150.0°C` smother trigger) and east room within `[38.0, 44.0]°C` with external fluid pipe return running; doubling `N_pipes` with unchanged cold-room envelope conductance cannot push steady `SU` past cold-room heat rejection ceiling.
  - `risingColdRoomTempOrReducedPipesRaisesBackpressureAndDropsSu`: monotone rise in `P_low`, monotone drop in `ΔP` and `SU_output`.
  - `fullCondensateTankTriggersBackpressureEvenInColdRoom`: cold room fixed at `20°C`, `M_cond` pinned at `N_pipes * condCapKgPerPipe`; assert `dm_cond == 0.0`, `P_low` rises, `SU_output` drops toward `0`.
  - `waterCutoffTriggersDryBurnWithoutMassLoss`: `M_water = 0`, verify `dm_evap == 0.0`, `T_hot` climbs past `150°C`, total steam+water mass constant.
- **T16**:
  - `twoPortsRacingLast1mBSucceedsOnceAndConservesMass`: `M_cond = 0.001 kg` (`1 mB`), two drain calls execute in sequence; assert first returns `1`, second returns `0`, final `M_cond == 0.0`.
  - `simulateThenFreezeBeforeExecuteReturnsZero`: `SIMULATE` returns `500`, loop flips `frozen = true` (or `generation++`), subsequent `EXECUTE` returns `0` and leaves state untouched.
  - `fractionalKgRemainderPreservesExactMassAcross1000MicroTransfers`: start with `1.0005 kg`, run 1000 `1 mB` drains + remainder check; assert `totalDrainedMb * 0.001 + remainingKg == 1.0005` within `1e-12`.
  - `midBurnFireboxBreakDoesNotRefundIgnitedFuel`: load 2 coal, ignite 1 (slot holds 1, remaining burn > 0), call `onRemoved()`; assert returned coal count is `1`, never `2`.
  - `splitMergeAnd100WallEditsPreservePhaseAndVolumeConservation`: split into unequal `V_chamber` partitions, merge back, run 100 random split/merge/breach wall edits; assert total mass/enthalpy residuals `< 1e-9` and zero negative inventories.

- [ ] **Step 2: Run tests to verify failure**

Run: `$env:JAVA_HOME = $env:JAVA_HOME_21; .\gradlew.bat :spaceindustry-core:test --tests "*T15*" --tests "*T16*"`
Expected: FAIL (missing Task 3 classes).

- [ ] **Step 3: Implement `SteamFluidPortController`, `SteamTopologyReconciler`, `FireboxGrateState`, and calibrate `SteamParams.defaults()`**

Freeze calibrated candidate values in `SteamParams.defaults()` so T15's `108–138°C` west hot room and `38–44°C` east cold room steady-state test passes with positive net `SU_output` and zero silent clipping.

- [ ] **Step 4: Run tests to verify pass**

Run: `$env:JAVA_HOME = $env:JAVA_HOME_21; .\gradlew.bat :spaceindustry-core:test`
Expected: PASS (all 33 legacy + Tasks 1–3 tests green).

- [ ] **Step 5: Commit**

```powershell
git add spaceindustry-core
git commit -m 'feat(core): calibrate steam reachability and add port controller and split reconciler (T15, T16)'
```

---

### Task 4: `RoomScanner` & `DeviceRole` v0.5 Spatial Upgrade

**Files:**
- Modify: `spaceindustry-core/src/main/java/com/spaceindustry/core/world/DeviceRole.java`
- Modify: `spaceindustry-core/src/main/java/com/spaceindustry/core/spatial/ScannedRoom.java`
- Modify: `spaceindustry-core/src/main/java/com/spaceindustry/core/spatial/RoomScanner.java`
- Test: `spaceindustry-core/src/test/java/com/spaceindustry/core/V05SpatialScannerTest.java`

**Interfaces:**
- Consumes: `WorldView`, `VoxelPos`, `CellKind`, `RoomScanner`
- Produces:
  - Extended `DeviceRole` adding `FIREBOX_GRATE`, `CONDUCTIVE_PLATE`, `THERMAL_LOUVER`, `EVAPORATOR_CASING`, `STEAM_PISTON`, `PRESSURE_RELIEF_VALVE`, `CONDENSER_BANK`, `THERMAL_HEARTH_BED`, `WALL_THERMOMETER`, `FARMLAND_CROP`, `THERMAL_MASS_BRICK` (retaining legacy enum constants so existing 33 tests compile & pass untouched)
  - Extended `ScannedRoom` adding `int thermalMassBrickCount`, `Set<VoxelPos> fireboxPositions`, `Set<VoxelPos> evaporatorPositions`, `Set<VoxelPos> condenserPositions`, `Set<VoxelPos> pistonPositions`, `Set<VoxelPos> reliefValvePositions`, `Set<VoxelPos> hearthBedPositions`, `Set<VoxelPos> thermometerPositions`, `Set<VoxelPos> conductivePlateInteriorPositions`, `Set<VoxelPos> conductivePlateShellPositions`, `Map<VoxelPos, SkylightResult> farmlandSkylights` (keeping existing 13-arg constructor and `simple(...)` via delegating overload)

- [ ] **Step 1: Write failing test `V05SpatialScannerTest.java`**

Assert `RoomScanner` detects:
- All 9 v0.5 component roles inside/bounding a closed room;
- Vanilla `FARMLAND_CROP` per-block skylight (`seesSky` matches glass/solid/obstruction rules identical to legacy beds);
- `CONDUCTIVE_PLATE` on a shared interior wall classified as `conductivePlateInteriorPositions` and on an exterior wall as `conductivePlateShellPositions` (mutually disjoint sets);
- `thermalMassBrickCount` increments effective heat capacity `C_total = 1.2 * V + count * C_solid`.

- [ ] **Step 2: Run test to verify failure**

Run: `$env:JAVA_HOME = $env:JAVA_HOME_21; .\gradlew.bat :spaceindustry-core:test --tests "*V05SpatialScannerTest"`
Expected: FAIL (missing new `DeviceRole` values / `ScannedRoom` fields).

- [ ] **Step 3: Extend `DeviceRole`, `ScannedRoom`, and `RoomScanner`**

Keep all legacy `RoomScanner` behaviors intact for v0.4 test fixtures; classify `CONDUCTIVE_PLATE` strictly into either interior (separating two `CLOSED` rooms) OR exterior shell (facing outside), never both.

- [ ] **Step 4: Run full core test suite**

Run: `$env:JAVA_HOME = $env:JAVA_HOME_21; .\gradlew.bat :spaceindustry-core:test`
Expected: PASS (33/33 legacy + all Phase 0 tests green).

- [ ] **Step 5: Commit**

```powershell
git add spaceindustry-core
git commit -m 'feat(core): extend DeviceRole, ScannedRoom, and RoomScanner for v0.5 components'
```

---

## Phase 1 · Create `6.0.10` / Flywheel `1.0.6` Gate 0, Core Steam Loop & World Visuals

### Task 5 (Phase 1 Gate 0): Lock Create `6.0.10` / Flywheel `1.0.6`, Split `src/gametest`, & Verify Build/Run Matrix

**Files:**
- Modify: `build.gradle`
- Modify: `gradle.properties`
- Modify: `spaceindustry-neoforge/build.gradle`
- Modify: `spaceindustry-neoforge/src/main/templates/META-INF/neoforge.mods.toml`
- Modify: `spaceindustry-neoforge/src/main/java/com/spaceindustry/neoforge/SpaceIndustryMod.java`
- Create: `spaceindustry-neoforge/src/main/resources/spaceindustry.mixins.json`
- Move: `spaceindustry-neoforge/src/main/java/com/spaceindustry/neoforge/gametest/SpaceIndustryGameTests.java` → `spaceindustry-neoforge/src/gametest/java/com/spaceindustry/neoforge/gametest/SpaceIndustryGameTests.java`
- Move: `spaceindustry-neoforge/src/main/java/com/spaceindustry/neoforge/demo/FirstFireGameTests.java` → `spaceindustry-neoforge/src/gametest/java/com/spaceindustry/neoforge/demo/FirstFireGameTests.java`
- Move: `spaceindustry-neoforge/src/main/resources/data/spaceindustry/structure/empty_16x10x16.nbt` & `empty_20x12x20.nbt` → `spaceindustry-neoforge/src/gametest/resources/data/spaceindustry/structure/`

**Interfaces:**
- Consumes: `maven.createmod.net`, `maven.ithundxr.dev` (Registrate / Ponder as declared in Create `6.0.10` module metadata)
- Produces:
  - Compilable NeoForge + Create `6.0.10` + Flywheel `1.0.6` dual-sourceSet project (`main` + `gametest`)
  - Verified `spaceindustry.mixins.json` (`required: true`, `package: "com.spaceindustry.neoforge.compat.create.mixin"`, `mixins: []` skeleton until Task 12)
  - Clean `spaceindustry-0.5.0-alpha.1.jar` containing zero GameTest classes or `empty_*.nbt` structures

- [ ] **Step 1: Inspect Create `6.0.10` module metadata to pin exact `Ponder` and `Registrate` coordinates**

Run: `curl.exe -sSL https://maven.createmod.net/com/simibubi/create/create-1.21.1/6.0.10/create-1.21.1-6.0.10.module` (or fallback `https://maven.createmod.net/com/simibubi/create/create-1.21.1/6.0.10/create-1.21.1-6.0.10.pom`) and record exact `ponder` and `registrate` versions declared by `6.0.10` (matching official wiki coordinates; do NOT pull `6.0.11-346`).

- [ ] **Step 2: Update `build.gradle`, `gradle.properties`, `spaceindustry-neoforge/build.gradle`, `neoforge.mods.toml`, create `spaceindustry.mixins.json`, move `src/gametest`, and remove GameTest registration from `SpaceIndustryMod.java` (lines 4, 23, 34–36)**

In `gradle.properties`: set `mod_version=0.5.0-alpha.1`, `create_version=6.0.10`, `flywheel_version=1.0.6`, plus pinned `ponder_version` and `registrate_version`. Keep `org.gradle.jvmargs=-Xmx1G -Dfile.encoding=COMPAT` and `moddev_disable_recompilation=true`.
In `spaceindustry-neoforge/build.gradle`:
- Add `sourceSets { gametest { compileClasspath += sourceSets.main.output + sourceSets.main.compileClasspath; runtimeClasspath += sourceSets.main.output + sourceSets.main.runtimeClasspath } }` (extending `configurations.gametestCompileOnly/Implementation/RuntimeOnly` from `main`).
- Configure `create-1.21.1:${create_version}` (with transitive control per Create wiki `transitive = false` or exact pinned deps), `ponder`, `registrate`, `flywheel-neoforge-api` (`compileOnly`), and `flywheel-neoforge` (`runtimeOnly` / `localRuntime`) — verify zero duplicate shading in release JAR.
- Attach `sourceSets.gametest` to `neoForge.runs.gameTestServer` (and `neoForge.mods.spaceindustry_gametest` or single mod entry in `gameTestServer` without double-discovery between explicit event and `@GameTestHolder`).
- Keep `jar` task bundling ONLY `sourceSets.main` + `project(':spaceindustry-core').sourceSets.main.output`.
In `neoforge.mods.toml`: declare `[[dependencies.${mod_id}]] modId="create" type="required" versionRange="[6.0,)" ordering="AFTER" side="BOTH"` and `[[mixins]] config="spaceindustry.mixins.json"`.

- [ ] **Step 3: Run Gate 0 verification matrix**

1. Clean dependency resolution + compile on Chinese workspace path:
   `$env:JAVA_HOME = $env:JAVA_HOME_21; .\gradlew.bat :spaceindustry-neoforge:compileJava :spaceindustry-neoforge:compileGametestJava --refresh-dependencies`
2. Verify `runGameTestServer` discovers exact test count once (no duplicate registration):
   `$env:JAVA_HOME = $env:JAVA_HOME_21; .\gradlew.bat :spaceindustry-neoforge:runGameTestServer`
3. Inspect release JAR contents for zero test classes, zero `empty_*.nbt`, zero shaded Create/Flywheel:
   `$env:JAVA_HOME = $env:JAVA_HOME_21; .\gradlew.bat :spaceindustry-neoforge:jar; jar tf spaceindustry-neoforge\build\libs\spaceindustry-0.5.0-alpha.1.jar | Select-String 'GameTest|empty_|com/simibubi/create|dev/engine_room/flywheel'`
   Expected: empty output (0 matches).
4. Smoke-verify dedicated `runServer` dry-boot (exit cleanly on stop/timeout without loading client Flywheel classes or GameTests) and `runClient` compilation/launch readiness; verify ASCII junction/worktree compile smoke if needed for path parity.

- [ ] **Step 4: Commit Gate 0**

```powershell
git add -A
git commit -m 'build(neoforge): lock Create 6.0.10 + Flywheel 1.0.6 and isolate src/gametest (Gate 0)'
```

---

### Task 6: Retire v0.4 Black-Box Machines, Upgrade `SavedData` (`schemaVersion = 2`) & Cross-Chunk Atomic Loop Manager

**Files:**
- Delete: `spaceindustry-neoforge/src/main/java/com/spaceindustry/neoforge/block/MachineBlock.java`
- Delete: `spaceindustry-neoforge/src/main/java/com/spaceindustry/neoforge/block/MachineBlockEntity.java`
- Delete: legacy v0.4 assets (`blockstates`, `models/block`, `models/item`, `textures/block`, `loot_table/blocks`) for `burner_core`, `smelting_bench`, `crop_bed`, `biomass_dryer`
- Create: `spaceindustry-neoforge/src/main/java/com/spaceindustry/neoforge/state/SteamLoopRuntime.java`
- Create: `spaceindustry-neoforge/src/main/java/com/spaceindustry/neoforge/state/SteamLoopTopologyScanner.java`
- Modify: `spaceindustry-neoforge/src/main/java/com/spaceindustry/neoforge/state/SpaceIndustrySavedData.java`
- Modify: `spaceindustry-neoforge/src/main/java/com/spaceindustry/neoforge/state/RoomWorldManager.java`
- Modify: `spaceindustry-neoforge/src/main/java/com/spaceindustry/neoforge/event/RoomEventHandlers.java`
- Modify: `spaceindustry-neoforge/src/main/java/com/spaceindustry/neoforge/world/NeoForgeWorldView.java`
- Modify: `spaceindustry-neoforge/src/main/java/com/spaceindustry/neoforge/registry/{ModBlocks,ModBlockEntities,ModItems,ModCreativeTabs}.java`
- Modify: `tools/MachineArt.java` (decouple `biomass_briquette` texture/model generation from retired 4 machines)
- Test: `spaceindustry-neoforge/src/gametest/java/com/spaceindustry/neoforge/gametest/SchemaMigrationAndFreezeGameTests.java`

**Interfaces:**
- Consumes: `SteamLoopState`, `ComponentThermalSteamSolver`, `SteamTopologyReconciler`, `ThermalEdge` (`DirectGrille`, `DuctLink`, `OpenSharedDoor`)
- Produces:
  - `SpaceIndustrySavedData` (`SCHEMA_VERSION = 2`) persisting `PersistedSteamLoop(String loopId, long generation, Set<VoxelPos> portCells, Set<VoxelPos> chamberCells, Set<Long> requiredChunks, double waterKg, double condKg, double highKg, double lowKg, double highU, double lowU, double highVol, double lowVol, double pendingReturnKg, long lastCommitNonce)` and logging a warning + cleanly discarding obsolete v0.4 data without `schemaVersion == 2`
  - `RoomWorldManager` separating `List<ThermalEdge> authoritativeEdges` (including `DirectGrille`, `DuctLink`, `OpenSharedDoor`) from `List<GrilleFlow> observedFlows`, maintaining `chunkToLoops` and `portToLoop` indices, freezing ONLY affected loops when a required chunk unloads (preserving `M/U`, no offline catch-up, unknown boundaries keep old linkage), enqueuing rescans on chunk load executed only when all `requiredChunks` are `FULL` and BEs ready, idempotent by `generation` + `lastCommitNonce`, and invoking `ComponentThermalSteamSolver` every 5 ticks

- [ ] **Step 1: Write failing GameTest `SchemaMigrationAndFreezeGameTests.java`**

Tests:
- `legacyV04SavedDataLogsWarningAndDiscardsCleanly`: feed an NBT `CompoundTag` with no `schemaVersion` and old rooms list into `SpaceIndustrySavedData.load`; assert `data.rooms().isEmpty()`, `data.steamLoops().isEmpty()`, `data.schemaVersion() == 2`, and `data.discardedLegacySave() == true`.
- `authoritativeEdgesSurviveTemporarilyUnloadedNeighbour`: verify `DirectGrille` / `DuctLink` / `OpenSharedDoor` edges remain in `authoritativeEdges` when one side is suspended and reappear upon reload.
- `duplicateUnloadAndLoadEventsAreIdempotentByGeneration`: fire `onChunkUnload` twice and `onChunkLoad` twice; assert `M/U` unchanged and no double-settlement.

- [ ] **Step 2: Run GameTest to verify failure**

Run: `$env:JAVA_HOME = $env:JAVA_HOME_21; .\gradlew.bat :spaceindustry-neoforge:runGameTestServer`
Expected: FAIL (missing `schemaVersion = 2` and `SteamLoopRuntime`).

- [ ] **Step 3: Retire v0.4 machines, update `SpaceIndustrySavedData` & `RoomWorldManager`, create `SteamLoopRuntime` & `SteamLoopTopologyScanner`, decouple `MachineArt.java`**

Update old references across `ModBlocks`, `ModBlockEntities`, `ModItems`, `ModCreativeTabs`, `RoomEventHandlers`, `NeoForgeWorldView`, and `FirstFire*` (keep `FirstFire*` compiling minimally as a stub until Task 13 replaces it). Update legacy `SpaceIndustryGameTests` / `FirstFireGameTests` where they referenced deleted `burner_core`/`smelting_bench`/`crop_bed`/`biomass_dryer` (archiving v0.4-specific black-box tests and retaining core room-scanner/skylight/volume-cap/analyzer GameTests). Remove server `sendParticles` polling loop from `RoomWorldManager`.

- [ ] **Step 4: Run tests to verify pass**

Run: `$env:JAVA_HOME = $env:JAVA_HOME_21; .\gradlew.bat :spaceindustry-core:test :spaceindustry-neoforge:runGameTestServer`
Expected: PASS.

- [ ] **Step 5: Commit**

```powershell
git add -A
git commit -m 'refactor(neoforge): retire v0.4 black-box machines and add schemaVersion=2 atomic steam loops'
```

---

### Task 7: Register 8 Phase-1 Single-Responsibility Components & `IFluidHandler` / Create Kinetic Integration (Minimal Scenarios #2 & #3)

**Files:**
- Delete: `spaceindustry-neoforge/src/main/java/com/spaceindustry/neoforge/block/HeatGrilleBlock.java`
- Create: `spaceindustry-neoforge/src/main/java/com/spaceindustry/neoforge/block/components/{FireboxGrateBlock,FireboxGrateBlockEntity,ConductivePlateBlock,ThermalLouverBlock,ThermalLouverBlockEntity,EvaporatorCasingBlock,EvaporatorCasingBlockEntity,SteamPistonBlock,SteamPistonBlockEntity,PressureReliefValveBlock,PressureReliefValveBlockEntity,CondenserBankBlock,CondenserBankBlockEntity,WallThermometerBlock,WallThermometerBlockEntity}.java`
- Create: `spaceindustry-neoforge/src/main/java/com/spaceindustry/neoforge/compat/create/SteamKineticAdapter.java`
- Modify: `spaceindustry-neoforge/src/main/java/com/spaceindustry/neoforge/registry/{ModBlocks,ModBlockEntities,ModItems,ModCreativeTabs}.java`
- Modify: `spaceindustry-neoforge/src/main/java/com/spaceindustry/neoforge/item/EngineeringAnalyzerItem.java`
- Modify: `spaceindustry-neoforge/src/main/java/com/spaceindustry/neoforge/world/NeoForgeWorldView.java`
- Create: blockstates, models, item models, loot tables, and `en_us.json` / `zh_cn.json` entries for all 8 Phase-1 blocks
- Test: `spaceindustry-neoforge/src/gametest/java/com/spaceindustry/neoforge/gametest/Phase1ComponentsAndPortsGameTests.java`

**Interfaces:**
- Consumes: `SteamFluidPortController`, `FireboxGrateState`, `SteamLoopRuntime`, Create `KineticBlockEntity`, Create `IHaveGoggleInformation`, NeoForge `Capabilities.FluidHandler.BLOCK`
- Produces:
  - 8 registered single-responsibility blocks all implementing Create `IHaveGoggleInformation`
  - `ThermalLouverBlock` (`0–100%` continuous opening driven by Create rotational shaft OR redstone analog signal, plus empty-hand/sneak manual nudge; holding `engineering_analyzer` does NOT toggle)
  - `EvaporatorCasingBlockEntity` exposing **fill-only** `IFluidHandler` delegating directly to `SteamFluidPortController` on `SteamLoopState` (zero duplicate BE tank NBT)
  - `CondenserBankBlockEntity` exposing **drain-only** `IFluidHandler` delegating directly to `SteamFluidPortController` on `SteamLoopState` (zero duplicate BE tank NBT)
  - `SteamPistonBlockEntity` extending Create `KineticBlockEntity`, returning `baseCap = (RPM > 0) ? (SU_output / Math.abs(RPM)) : 0` via `SteamKineticAdapter`, supporting `NO_LOAD`, `NORMAL`, `OVERLOAD_STALL`, `BACK_DRIVEN`
  - Shared one-shot teardown method called on `onRemove`, piston push, and Create Contraption pickup, calling `level.invalidateCapabilities(pos)` and never dropping whole-loop mass from one port

- [ ] **Step 1: Write failing GameTest `Phase1ComponentsAndPortsGameTests.java`**

Include Minimal Scenarios #2 & #3 plus Review Focus tests:
- `threeChunkRotatingUnloadAndOutOfOrderDoubleReloadNoLeak`: loop spans 3 chunks (evaporator, piston, condenser); rotate-unload each chunk individually (verify loop freezes and `IFluidHandler` returns `0` while unrelated room keeps ticking), out-of-order reload twice, verify `M/U` preserved and `KineticNetwork.unloadedCapacity == 0` when piston chunk unloads.
- `dualCondenserPortsRaceLast1mB`: `M_cond = 0.001 kg`; drain from two `condenser_bank` ports same tick; assert total drained `== 1 mB`.
- `pistonZeroRpmReportsZeroBaseCap`: stall or zero-`ΔP` loop; assert `getGeneratedSpeed() == 0` and `calculateAddedStressCapacity() == 0`.
- `singlePortRemovalOrMovePreservesSurvivingLoopAndInvalidatesCap`: hold old `IFluidHandler` ref, break/move one of two `evaporator_casing` blocks; assert stale capability rejects further `fill`, dropped items contain zero whole-loop water, and surviving loop retains mass.
- `fullCondensateTankStallsPistonInColdRoom`: fill condensate tank to cap while cold room is `20°C`; assert `P_low` rises and piston SU collapses.
- `wallThermometerComparatorOutputsRoomTempRatio`: verify redstone comparator output scales monotonically with room temperature.

- [ ] **Step 2: Run GameTest to verify failure**

Run: `$env:JAVA_HOME = $env:JAVA_HOME_21; .\gradlew.bat :spaceindustry-neoforge:runGameTestServer`
Expected: FAIL (blocks/BEs not yet registered).

- [ ] **Step 3: Implement all 8 Phase-1 components, `SteamKineticAdapter`, capabilities registration, and block/item resources**

Expose capabilities via `RegisterCapabilitiesEvent` on the mod event bus; register `level.invalidateCapabilities(pos)` inside `SteamLoopRuntime` whenever topology `generation` advances. Set `BLACKBODY_LEVEL` integer blockstate property (`0..15`) on `conductive_plate`, `evaporator_casing`, and `firebox_grate` mapping `<45°C -> 0`, `60–85°C -> 3..6`, `85–120°C -> 9..12`, `>=120°C -> 13..14`, `>=150°C -> 15` so vanilla lighting works with Iris/SolisShader without post-processing.

- [ ] **Step 4: Run tests to verify pass**

Run: `$env:JAVA_HOME = $env:JAVA_HOME_21; .\gradlew.bat :spaceindustry-core:test :spaceindustry-neoforge:runGameTestServer`
Expected: PASS.

- [ ] **Step 5: Commit**

```powershell
git add -A
git commit -m 'feat(neoforge): add 8 Phase-1 thermal/steam components with Create kinetics and FluidHandler views'
```

---

### Task 8: Bandwidth-Capped Client Sync, Client-Isolated Flywheel Visuals, Blackbody Tint, Particles & Spatial Audio (T17 Gate)

**Files:**
- Create: `spaceindustry-neoforge/src/main/java/com/spaceindustry/neoforge/network/RoomVisualSyncPayload.java`
- Create: `spaceindustry-neoforge/src/main/java/com/spaceindustry/neoforge/network/SteamLoopVisualSyncPayload.java`
- Create: `spaceindustry-neoforge/src/main/java/com/spaceindustry/neoforge/network/ClientVisualSyncHandler.java`
- Create: `spaceindustry-neoforge/src/main/java/com/spaceindustry/neoforge/client/ClientSetup.java`
- Create: `spaceindustry-neoforge/src/main/java/com/spaceindustry/neoforge/client/BlackbodyTintProvider.java`
- Create: `spaceindustry-neoforge/src/main/java/com/spaceindustry/neoforge/client/SteamPistonVisual.java`
- Create: `spaceindustry-neoforge/src/main/java/com/spaceindustry/neoforge/client/ThermalLouverVisual.java`
- Create: `spaceindustry-neoforge/src/main/java/com/spaceindustry/neoforge/client/WallThermometerVisual.java`
- Create: `spaceindustry-neoforge/src/main/java/com/spaceindustry/neoforge/client/ThermalParticleEmitter.java`
- Create: `spaceindustry-neoforge/src/main/java/com/spaceindustry/neoforge/client/ThermalAudioController.java`
- Modify: `spaceindustry-neoforge/src/main/java/com/spaceindustry/neoforge/SpaceIndustryMod.java` (register payloads; gate client init behind `FMLEnvironment.dist == Dist.CLIENT`)
- Modify: `spaceindustry-neoforge/src/main/java/com/spaceindustry/neoforge/state/RoomWorldManager.java` (emit throttled `2–4 Hz` dirty-threshold payloads via `PacketDistributor.sendToPlayersTrackingChunk`)
- Test: `spaceindustry-neoforge/src/gametest/java/com/spaceindustry/neoforge/gametest/T17SteamLoopIntegrationGameTests.java`

**Interfaces:**
- Consumes: `RoomWorldManager`, `SteamLoopRuntime`, `DebouncedAlert`, Flywheel `1.0.6` `AbstractBlockEntityVisual`
- Produces:
  - `RoomVisualSyncPayload` & `SteamLoopVisualSyncPayload` (`CustomPacketPayload`, dirty-filtered on `|ΔT| >= 0.5°C`, `|ΔP| >= 2 kPa`, `|ΔRPM| >= 1`, or discrete flip of `dryBurn` / `reliefActive` / `surging` / `heatStress`)
  - Client-only `BlackbodyTintProvider`, Flywheel `SteamPistonVisual` (crank/rod/flywheel stroke + backpressure surge jitter), `ThermalLouverVisual` (smooth slat rotation), `WallThermometerVisual` (temp & `ΔP` needles), `ThermalParticleEmitter` (warm draft, condenser drips, relief steam jet, heat mist), `ThermalAudioController` (firebox hum, RPM-synced chug, relief whistle, dry-burn crackle, surge stutter)

- [ ] **Step 1: Write failing GameTest `T17SteamLoopIntegrationGameTests.java`**

Assert:
- Dirty-threshold payload filter suppresses packets when `|ΔT| < 0.5`, `|ΔP| < 2`, `|ΔRPM| < 1` and no discrete flag flips, and emits immediately on flag flip (e.g. `reliefActive`, `dryBurn`, `surging`);
- Full Phase-1 T17 end-to-end loop: hot room heated by `firebox_grate`, `evaporator_casing` fed via Create fluid pipe, `steam_piston` drives Create shaft, `condenser_bank` drains condensate via external pipe back to `evaporator_casing`; sealing cold room drops `SU_output` and triggers `surging`; overpressurizing triggers `reliefActive` debounced after 3 s;
- Dedicated-server classloading sanity check: no `client.*` or Flywheel visual class loaded on server.

- [ ] **Step 2: Run GameTest to verify failure**

Run: `$env:JAVA_HOME = $env:JAVA_HOME_21; .\gradlew.bat :spaceindustry-neoforge:runGameTestServer`
Expected: FAIL (missing network payloads and T17 test wiring).

- [ ] **Step 3: Implement payloads, dirty-threshold emitter, and client-isolated Flywheel visuals, particle emitter & audio controller**

Guard ALL references to `client.*` and `dev.engine_room.flywheel.lib.*` behind `Dist.CLIENT` so dedicated server JAR execution never attempts to resolve client classes. Use procedural/vanilla sound events as clean baseline with configurable sound registry keys for CC0/custom assets later.

- [ ] **Step 4: Run T17 GameTest + build + JAR check**

Run: `$env:JAVA_HOME = $env:JAVA_HOME_21; .\gradlew.bat :spaceindustry-core:test :spaceindustry-neoforge:runGameTestServer :spaceindustry-neoforge:jar`
Expected: PASS (T17 green, release JAR free of GameTests/empty NBT). Follow up with manual `runClient` visual/shader verification before tagging Phase 1 complete.

- [ ] **Step 5: Commit**

```powershell
git add -A
git commit -m 'feat(client): add throttled visual sync, Flywheel visuals, blackbody glow, particles and audio (T17)'
```

---

## Phase 2 · Thermal Ecosystem Production Lines, Modpack Compat & Demo

### Task 9: `thermal_hearth_bed` Open 3D Processing Surface

**Files:**
- Create: `spaceindustry-neoforge/src/main/java/com/spaceindustry/neoforge/block/components/ThermalHearthBedBlock.java`
- Create: `spaceindustry-neoforge/src/main/java/com/spaceindustry/neoforge/block/components/ThermalHearthBedBlockEntity.java`
- Create: `spaceindustry-neoforge/src/main/java/com/spaceindustry/neoforge/client/ThermalHearthBedRenderer.java`
- Modify: `spaceindustry-neoforge/src/main/java/com/spaceindustry/neoforge/registry/{ModBlocks,ModBlockEntities,ModItems,ModCreativeTabs}.java`
- Modify: `spaceindustry-neoforge/src/main/java/com/spaceindustry/neoforge/client/ClientSetup.java`
- Modify: `spaceindustry-neoforge/src/main/java/com/spaceindustry/neoforge/state/RoomWorldManager.java` (emit proposed process heat delta via `ComponentThermalSteamSolver` before committing item outputs)
- Create: blockstate, model, item model, loot table, lang keys for `thermal_hearth_bed`
- Test: `spaceindustry-neoforge/src/gametest/java/com/spaceindustry/neoforge/gametest/ThermalHearthBedGameTests.java`

**Interfaces:**
- Consumes: `ComponentThermalSteamSolver`, `SimParams` (`smelterCurve`, `dryerCurve`), Create `IHaveGoggleInformation`, NeoForge `Capabilities.ItemHandler.BLOCK`
- Produces:
  - Open GUI-free `thermal_hearth_bed` accepting/outputting raw ore, iron ingots, wheat, and `biomass_briquette` via Create Belt, Deployer, Mechanical Arm, and Chute
  - `ThermalHearthBedBlockEntity` proposing heat absorption deltas to `RoomWorldManager` and committing output only when solver commits
  - `ThermalHearthBedRenderer` rendering 3D laid-flat items tinted by progress/temp (grey → dark red → orange, green → gold → scorch) with scorch black smoke on overheat

- [ ] **Step 1: Write failing GameTest `ThermalHearthBedGameTests.java`**

Assert raw iron fed by chute/item handler smelts when room `>= 70°C` and absorbs real room heat; wheat dries at `38–62°C` into `biomass_briquette`; overheat/scorch pauses progress and sets scorch state; breaking bed drops contents cleanly without duplicating mid-process batch.

- [ ] **Step 2: Run GameTest to verify failure**

Run: `$env:JAVA_HOME = $env:JAVA_HOME_21; .\gradlew.bat :spaceindustry-neoforge:runGameTestServer`
Expected: FAIL.

- [ ] **Step 3: Implement `ThermalHearthBedBlock`, `ThermalHearthBedBlockEntity`, `ThermalHearthBedRenderer`, item capability, and assets**

- [ ] **Step 4: Run tests to verify pass**

Run: `$env:JAVA_HOME = $env:JAVA_HOME_21; .\gradlew.bat :spaceindustry-neoforge:runGameTestServer`
Expected: PASS.

- [ ] **Step 5: Commit**

```powershell
git add -A
git commit -m 'feat(neoforge): add open 3D thermal_hearth_bed processing surface with Create automation'
```

---

### Task 10: Create Encased Fan Temperature-Controlled Hot Air (`FAN_PROCESSING_TYPE` + `AirCurrent` Adapter)

**Files:**
- Create: `spaceindustry-neoforge/src/main/java/com/spaceindustry/neoforge/compat/create/fan/HotAirFanProcessingType.java`
- Create: `spaceindustry-neoforge/src/main/java/com/spaceindustry/neoforge/compat/create/fan/ThermalAirCurrentAdapter.java`
- Modify: `spaceindustry-neoforge/src/main/java/com/spaceindustry/neoforge/SpaceIndustryMod.java`
- Test: `spaceindustry-neoforge/src/gametest/java/com/spaceindustry/neoforge/gametest/FanHotAirGameTests.java`

**Interfaces:**
- Consumes: Create `CreateRegistries.FAN_PROCESSING_TYPE`, `FanProcessingType`, `AirCurrent`, `RoomWorldManager`, `ThermalLouverBlock`
- Produces:
  - Registered `DRYING_HOT_AIR` (`45–65°C`) and `KILN_HOT_AIR` (`>=75°C`) `FanProcessingType`s using `isValidAt` for fixed temperature-band classification
  - `ThermalAirCurrentAdapter` providing fan origin, direction, port `VoxelPos`, and `generation` for BOTH item-entity and belt paths to scale speed continuously by upstream room temperature and deduct real heat from the upstream room without adding `thermal_louver` to `#create:fan_transparent`

- [ ] **Step 1: Write failing GameTest `FanHotAirGameTests.java`**

Assert:
- `45–65°C` fan stream dries wheat and deducts heat from upstream room; `>=75°C` fan stream smelts ore and deducts heat;
- Reversing fan stops hot-air downstream processing;
- `closedLouverBlocksFanHotAirImmediately`: closing `thermal_louver` mid-stream blocks hot air immediately;
- Upstream cooling below threshold halts processing;
- Two fans competing on the same room share heat deduction without double-spending;
- Vanilla Create water washing and campfire smoking remain unaffected.

- [ ] **Step 2: Run GameTest to verify failure**

Run: `$env:JAVA_HOME = $env:JAVA_HOME_21; .\gradlew.bat :spaceindustry-neoforge:runGameTestServer`
Expected: FAIL.

- [ ] **Step 3: Implement `HotAirFanProcessingType` and `ThermalAirCurrentAdapter`**

Check Create `6.0.10` `AirCurrent` API surface first; keep zero changes to `#create:fan_transparent` for `thermal_louver` (check louver opening dynamically per tick).

- [ ] **Step 4: Run tests to verify pass**

Run: `$env:JAVA_HOME = $env:JAVA_HOME_21; .\gradlew.bat :spaceindustry-neoforge:runGameTestServer`
Expected: PASS.

- [ ] **Step 5: Commit**

```powershell
git add -A
git commit -m 'feat(create): add FAN_PROCESSING_TYPE and AirCurrent hot-air adapter with room heat deduction'
```

---

### Task 11: Vanilla Farmland Skylight Greenhouse (`CropGrowEvent.Pre` + `Post`)

**Files:**
- Create: `spaceindustry-neoforge/src/main/java/com/spaceindustry/neoforge/event/GreenhouseCropHandler.java`
- Modify: `spaceindustry-neoforge/src/main/java/com/spaceindustry/neoforge/event/RoomEventHandlers.java`
- Modify: `spaceindustry-neoforge/src/main/java/com/spaceindustry/neoforge/world/NeoForgeWorldView.java`
- Modify: `spaceindustry-neoforge/src/main/java/com/spaceindustry/neoforge/SpaceIndustryMod.java`
- Test: `spaceindustry-neoforge/src/gametest/java/com/spaceindustry/neoforge/gametest/VanillaGreenhouseGameTests.java`

**Interfaces:**
- Consumes: NeoForge `CropGrowEvent.Pre` & `CropGrowEvent.Post`, `RoomWorldManager`, `SimParams.cropCurve()`, `SkylightResult`
- Produces:
  - `GreenhouseCropHandler` listening to `CropGrowEvent.Pre` (`DO_NOT_GROW` on `>43°C` heat stress or failed skylight; `GROW` with extra pass probability `(p - p0) / (1 - p0)` when accelerating vanilla `p0 < 1` to room target `p`; `DEFAULT` otherwise) and `CropGrowEvent.Post` for observation
  - `RoomEventHandlers` ignoring vanilla crop `AGE` property-only block updates so crop growth never freezes or rescans a room
  - `NeoForgeWorldView` completely free of legacy `CROP_BED` detection, mapping vanilla `FarmlandBlock` + `CropBlock` to `DeviceRole.FARMLAND_CROP`

- [ ] **Step 1: Write failing GameTest `VanillaGreenhouseGameTests.java`**

Assert:
- `cropAgeIncrementDoesNotFreezeOrRescanRoom`: advance wheat `AGE` inside a closed glass-roofed greenhouse; assert room `generation`/scan counter does NOT increment and `frozen == false`;
- Room `>43°C` triggers `DO_NOT_GROW` and sets `heatStress = true`;
- Dark/unlit farmland returns `DO_NOT_GROW` / low multiplier;
- Optimal `38–43°C` skylight farmland matches `(p - p0) / (1 - p0)` acceleration formula deterministically with seeded RNG;
- Verify Create Mechanical Harvester harvests matured vanilla wheat normally.

- [ ] **Step 2: Run GameTest to verify failure**

Run: `$env:JAVA_HOME = $env:JAVA_HOME_21; .\gradlew.bat :spaceindustry-neoforge:runGameTestServer`
Expected: FAIL.

- [ ] **Step 3: Implement `GreenhouseCropHandler`, update `RoomEventHandlers` & `NeoForgeWorldView`, register listeners in `SpaceIndustryMod`**

- [ ] **Step 4: Run tests to verify pass**

Run: `$env:JAVA_HOME = $env:JAVA_HOME_21; .\gradlew.bat :spaceindustry-neoforge:runGameTestServer`
Expected: PASS.

- [ ] **Step 5: Commit**

```powershell
git add -A
git commit -m 'feat(neoforge): drive vanilla farmland skylight greenhouses via CropGrowEvent without rescan churn'
```

---

### Task 12: Modpack Blaze Boiler Narrow Mixin & Survival Temperature Soft Compat

**Files:**
- Create: `spaceindustry-neoforge/src/main/java/com/spaceindustry/neoforge/config/SpaceIndustryConfig.java`
- Create: `spaceindustry-neoforge/src/main/java/com/spaceindustry/neoforge/compat/create/mixin/BoilerDataMixin.java`
- Create: `spaceindustry-neoforge/src/main/java/com/spaceindustry/neoforge/compat/create/mixin/BasinBlockEntityMixin.java`
- Modify: `spaceindustry-neoforge/src/main/resources/spaceindustry.mixins.json`
- Create: `spaceindustry-neoforge/src/main/java/com/spaceindustry/neoforge/compat/temperature/TemperatureCompatBootstrap.java`
- Create: `spaceindustry-neoforge/src/main/java/com/spaceindustry/neoforge/compat/temperature/ColdSweatBridge.java`
- Create: `spaceindustry-neoforge/src/main/java/com/spaceindustry/neoforge/compat/temperature/ToughAsNailsBridge.java`
- Modify: `spaceindustry-neoforge/src/main/java/com/spaceindustry/neoforge/SpaceIndustryMod.java`
- Test: `spaceindustry-neoforge/src/gametest/java/com/spaceindustry/neoforge/gametest/BlazeBoilerAndCompatGameTests.java`
- Test: `spaceindustry-neoforge/src/gametest/java/com/spaceindustry/neoforge/gametest/BasinHeatGameTests.java`

**Interfaces:**
- Consumes: `net.neoforged.neoforge.common.ModConfigSpec`, Create `BoilerData.updateTemperature`, `BoilerHeater.findHeat`, `BoilerHeater.NO_HEAT` (`-1`), `ModList.get().isLoaded(...)`
- Produces:
  - `SpaceIndustryConfig` (`spaceindustry-common.toml`) with `disableVanillaBlazeBoilers = false` and `replaceBlazeBurnerForBasin = false`
  - `BoilerDataMixin` wraps `BoilerHeater.findHeat` inside `BoilerData.updateTemperature` and returns `BoilerHeater.NO_HEAT` (`-1`) when `disableVanillaBlazeBoilers == true` and the block is exactly Create's Blaze Burner.
  - `BasinBlockEntityMixin` wraps the private placed-Basin heat lookup. With `replaceBlazeBurnerForBasin` enabled, a Conductive Plate supplies heated recipes at 85°C and superheated recipes at 150°C. The Basin ignores the exact Create Blaze Burner in this mode.
  - `TemperatureCompatBootstrap` conditionally initializing `ColdSweatBridge` (`cold_sweat`) and `ToughAsNailsBridge` (`toughasnails`) via isolated classloading with zero errors when absent

- [ ] **Step 1: Write failing GameTest `BlazeBoilerAndCompatGameTests.java`**

Assert:
- With `disableVanillaBlazeBoilers = false`: regular, superheated, and smouldering Blaze Burners heat Create boilers normally;
- With `disableVanillaBlazeBoilers = true`: regular, superheated, and smouldering Blaze Burners return `BoilerHeater.NO_HEAT` (`-1`, NOT passive heat `0`), 3rd-party/non-Blaze heat sources keep working, Basin heating unaffected, and Mixin hit counter increments cleanly;
- Without `cold_sweat` or `toughasnails` loaded: `TemperatureCompatBootstrap.init()` succeeds with zero exceptions or `NoClassDefFoundError`.

- [ ] **Step 2: Run GameTest to verify failure**

Run: `$env:JAVA_HOME = $env:JAVA_HOME_21; .\gradlew.bat :spaceindustry-neoforge:runGameTestServer`
Expected: FAIL.

- [ ] **Step 3: Implement `SpaceIndustryConfig`, `BoilerDataMixin`, update `spaceindustry.mixins.json`, and implement `compat/temperature/*`**

Double-check the exact bytecode descriptor of `BoilerHeater.findHeat` inside `Create 6.0.10`'s `BoilerData.updateTemperature` before writing the Mixin annotation (`@WrapOperation` via MixinExtras bundled with NeoForge 21.1.268).

- [ ] **Step 4: Run tests to verify pass**

Run: `$env:JAVA_HOME = $env:JAVA_HOME_21; .\gradlew.bat :spaceindustry-neoforge:runGameTestServer`
Expected: PASS (verify Mixin refmap loads with zero warnings and hit count > 0 in GameTest log).

- [ ] **Step 5: Commit**

```powershell
git add -A
git commit -m 'feat(compat): add narrow BoilerData Blaze Boiler Mixin and temperature mod soft-compat bridges'
```

---

### Task 13: New《初燃·蒸汽双房》Demo, T18 Full-Loop Gate & Release Verification

**Files:**
- Modify: `spaceindustry-neoforge/src/main/java/com/spaceindustry/neoforge/demo/FirstFireLayout.java`
- Modify: `spaceindustry-neoforge/src/main/java/com/spaceindustry/neoforge/demo/FirstFire.java`
- Create: `spaceindustry-neoforge/src/main/java/com/spaceindustry/neoforge/demo/FirstFireLogistics.java`
- Create: `spaceindustry-neoforge/src/gametest/java/com/spaceindustry/neoforge/gametest/T18FullEcosystemDemoGameTests.java`
- Modify: `README.md` (concise v0.5 demo command & Create `6.0.10` dependency note)

**Interfaces:**
- Consumes: all Phase 0–2 components, `ThermalAirCurrentAdapter`, `GreenhouseCropHandler`, `BoilerDataMixin`, `SpaceIndustryConfig`
- Produces:
  - `/firstfire build|start|cut|seal|stop` constructing《初燃·蒸汽双房》: west steam-smelting room (`108–138°C`, `firebox_grate`, `evaporator_casing`, `thermal_hearth_bed` + belt, `steam_piston`, `pressure_relief_valve`, `wall_thermometer`), shared wall `thermal_louver` + `conductive_plate`, east condenser-greenhouse room (`38–44°C`, `condenser_bank`, external Create fluid pipe return loop to `evaporator_casing`, vanilla farmland + skylight glass + Create Mechanical Harvester), and `EncasedFan` hot-air branch

- [ ] **Step 1: Write failing GameTest `T18FullEcosystemDemoGameTests.java`**

Assert full dual-branch loop:
- Steady-state west room in `[108.0, 138.0]°C`, east room in `[38.0, 44.0]°C`, positive dynamic `SU_output` driving Create shaft, external fluid pipe returning condensate to evaporator, `thermal_hearth_bed` smelting raw iron, `EncasedFan` hot air operating, vanilla farmland greenhouse growing wheat;
- `/firstfire cut` (stop raw ore) drives west room upward, pushes heat through `thermal_louver` into east room, and triggers `pressure_relief_valve` whistle (`reliefActive == true`);
- `/firstfire seal` (replace east skylights with T1 solid walls) raises east room temperature, spikes `P_low` backpressure, and visibly drops `steam_piston` `SU_output` & triggers `surging == true`;
- `disableVanillaBlazeBoilers = true` active while demo steam loop continues producing SU.

- [ ] **Step 2: Run GameTest to verify failure**

Run: `$env:JAVA_HOME = $env:JAVA_HOME_21; .\gradlew.bat :spaceindustry-neoforge:runGameTestServer`
Expected: FAIL.

- [ ] **Step 3: Implement refactored `FirstFireLayout`, `FirstFire` commands, and update `README.md`**

- [ ] **Step 4: Run full end-to-end verification suite**

Run:
```powershell
$env:JAVA_HOME = $env:JAVA_HOME_21
$env:Path = "$env:JAVA_HOME_21\bin;$env:Path"
.\gradlew.bat :spaceindustry-core:test :spaceindustry-neoforge:runGameTestServer :spaceindustry-neoforge:build
if ($LASTEXITCODE -ne 0) { throw 'build or tests failed' }
$bad = jar tf spaceindustry-neoforge\build\libs\spaceindustry-0.5.0-alpha.1.jar | Select-String 'GameTest|empty_|com/simibubi/create|dev/engine_room/flywheel'
if ($bad) { throw "Release JAR polluted: $bad" }
Write-Output 'RELEASE_JAR_CLEAN'
```
Expected: ALL core tests pass (33 legacy + Phase 0), ALL GameTests pass (T17, T18, Minimal Scenarios #1–#3), `RELEASE_JAR_CLEAN`.

- [ ] **Step 5: Commit & Manual Visual Check Handoff**

```powershell
git add -A
git commit -m 'feat(demo): ship v0.5 Steam Twin-Room demo and pass T18 full-loop verification'
```
Follow with manual `runClient` check under vanilla and Iris/SolisShader (blackbody glow, piston cadence/surge, louver rotation, thermometer needles, steam whistle/crackle audio, 3D hearth bed items) and blind playtest before release tagging.
