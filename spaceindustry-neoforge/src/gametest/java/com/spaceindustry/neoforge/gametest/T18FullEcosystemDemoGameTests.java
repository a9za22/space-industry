package com.spaceindustry.neoforge.gametest;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour;
import com.simibubi.create.foundation.blockEntity.behaviour.filtering.FilteringBehaviour;
import com.simibubi.create.content.contraptions.bearing.MechanicalBearingBlockEntity;
import com.simibubi.create.content.contraptions.actors.psi.PortableStorageInterfaceBlockEntity;
import com.simibubi.create.content.logistics.depot.DepotBlockEntity;
import com.spaceindustry.core.spatial.RoomStatus;
import com.spaceindustry.neoforge.SpaceIndustryMod;
import com.spaceindustry.neoforge.block.components.FireboxGrateBlockEntity;
import com.spaceindustry.neoforge.block.components.ThermalHearthBedBlockEntity;
import com.spaceindustry.neoforge.config.SpaceIndustryConfig;
import com.spaceindustry.neoforge.registry.ModItems;
import com.spaceindustry.neoforge.state.RoomWorldManager;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlockEntity;
import net.minecraft.core.Direction;
import net.minecraft.world.Container;
import net.minecraft.util.RandomSource;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.List;

@GameTestHolder(SpaceIndustryMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class T18FullEcosystemDemoGameTests {
    private T18FullEcosystemDemoGameTests() {}

    @GameTest(batch = "first_fire", templateNamespace = SpaceIndustryMod.MOD_ID, template = "empty_20x12x20",
            timeoutTicks = 7000)
    public static void buildsSteamTwinRoomsViaPlayableCommand(GameTestHelper helper) {
        var level = helper.getLevel();
        var server = level.getServer();
        BlockPos origin = helper.absolutePos(new BlockPos(2, 2, 5));
        for (BlockPos position : BlockPos.betweenClosed(origin.offset(-1, 0, -2), origin.offset(13, 4, 5))) {
            helper.assertTrue(level.isLoaded(position) && level.getBlockState(position).isAir(),
                    "fixture obstructed at " + position.subtract(origin) + " " + level.getBlockState(position));
        }
        var source = server.createCommandSourceStack().withLevel(level)
                .withPosition(Vec3.atLowerCornerOf(origin)).withPermission(4);
        var commands = server.getCommands();
        List<OperatingPoint> milestones = new ArrayList<>();
        List<Double> sealedTemperaturePeaks = new ArrayList<>(List.of(Double.NEGATIVE_INFINITY));
        commands.performPrefixedCommand(source, "firstfire build " + origin.getX() + " " + origin.getY() + " " + origin.getZ());
        helper.assertTrue(AllBlocks.MECHANICAL_HARVESTER.has(level.getBlockState(origin.offset(9, 2, 1))),
                "build must install a native Create harvester head");
        helper.assertTrue(AllBlocks.BELT.has(level.getBlockState(origin.offset(4, 1, 4))),
                "build must construct the native ore belt");
        helper.assertTrue(AllBlocks.BRASS_FUNNEL.has(level.getBlockState(origin.offset(11, 2, 2))),
                "build must install a filtering Create brass funnel at the PSI outlet");
        var wheatFilter = BlockEntityBehaviour.get(level, origin.offset(11, 2, 2), FilteringBehaviour.TYPE);
        helper.assertTrue(wheatFilter != null && wheatFilter.getFilter().is(Items.WHEAT),
                "the brass funnel must filter harvested wheat");
        var rooms = RoomWorldManager.get(level);
        var west = rooms.roomAt(origin.offset(1, 2, 3));
        var east = rooms.roomAt(origin.offset(9, 2, 3));
        helper.assertTrue(west != null && west.status == RoomStatus.CLOSED
                        && east != null && east.status == RoomStatus.CLOSED && west != east,
                "build must create two closed rooms: origin=" + level.getBlockState(origin)
                        + ", west " + rooms.previewReadOnly(origin.offset(1, 2, 3)).diagnostics()
                        + ", east " + rooms.previewReadOnly(origin.offset(9, 2, 3)).diagnostics());
        var loop = rooms.steamLoopAt(origin.offset(3, 2, 0));
        helper.assertTrue(loop != null && west.roomId.equals(loop.hotRoomId())
                && east.roomId.equals(loop.coldRoomId()), "adjacent steam parts must connect both rooms");
        commands.performPrefixedCommand(source, "firstfire start");
        helper.assertTrue(rooms.steamLoopAt(origin.offset(3, 2, 0)).state().waterMassKg() > 0.0,
                "start must charge the evaporator");
        boolean[] observed = new boolean[7];
        boolean[] trace = new boolean[3];
        int[] phase = {0};
        int[] testTicks = {0};
        ReturnFlow returnFlow = new ReturnFlow();
        // Transfer this measured condensate with only the placed Create pipes and pump.
        rooms.steamLoopAt(origin.offset(3, 2, 0)).state().setCondensateMassKg(0.25);
        helper.runAtTickTime(150L, () -> {
            var state = rooms.steamLoopAt(origin.offset(3, 2, 0)).state();
            helper.assertTrue(state.highSteamMassKg() == 0 && state.waterMassKg() > 18.20
                            && state.condensateMassKg() < 0.05,
                    "cold pump must transfer condensate back into the evaporator: " + readings(helper, origin));
        });
        for (long tick : new long[]{350, 700}) {
            helper.runAtTickTime(tick, () -> System.getLogger("spaceindustry.t18")
                    .log(System.Logger.Level.INFO, "tick " + tick + " " + readings(helper, origin)));
        }
        helper.onEachTick(() -> {
            testTicks[0]++;
            double condensate = rooms.steamLoopAt(origin.offset(3, 2, 0)).state().condensateMassKg();
            boolean draining = returnFlow.observe(condensate);
            observeLogistics(helper, origin, observed);
            var traceDryer = (ThermalHearthBedBlockEntity) level.getBlockEntity(origin.offset(10, 1, 4));
            var traceGrate = (FireboxGrateBlockEntity) level.getBlockEntity(origin.offset(1, 1, 2));
            if (!trace[0] && traceDryer.progress() > 0.0) {
                trace[0] = true;
                System.getLogger("spaceindustry.t18").log(System.Logger.Level.INFO,
                        "tick " + testTicks[0] + " dryer started");
            }
            if (!trace[1] && traceGrate.getItem(1).is(ModItems.BIOMASS_BRIQUETTE.get())) {
                trace[1] = true;
                System.getLogger("spaceindustry.t18").log(System.Logger.Level.INFO,
                        "tick " + testTicks[0] + " briquette reached grate");
            }
            if (milestones.size() >= 2) {
                sealedTemperaturePeaks.set(0,
                        Math.max(sealedTemperaturePeaks.getFirst(), operatingPoint(rooms, origin).cold()));
            }
            if (phase[0] == 0) {
            if (!milestones.isEmpty()) {
                return;
            }
            var hot = rooms.roomAt(origin.offset(1, 2, 3));
            var cold = rooms.roomAt(origin.offset(9, 2, 3));
            var running = rooms.steamLoopAt(origin.offset(3, 2, 0));
            var bed = (ThermalHearthBedBlockEntity) level.getBlockEntity(origin.offset(2, 1, 4));
            var shaft = (KineticBlockEntity) level.getBlockEntity(origin.offset(5, 2, 2));
            var pump = (KineticBlockEntity) level.getBlockEntity(origin.offset(5, 2, -1));
            if (hot.frozen || cold.frozen || running.frozen() || hot.lastTempC < 108 || hot.lastTempC > 138
                    || cold.lastTempC < 38 || cold.lastTempC > 43
                    || running.lastSuOutput() <= 0 || shaft == null || shaft.getSpeed() == 0
                    || !bed.getOutputStack().is(Items.IRON_INGOT)) {
                return;
            }
            String readings = readings(helper, origin);
            System.getLogger("spaceindustry.t18").log(System.Logger.Level.INFO, readings);
            helper.assertTrue(pump != null && pump.getSpeed() != 0 && running.state().condensateMassKg() < 2.0, readings);
            boolean option = SpaceIndustryConfig.DISABLE_VANILLA_BLAZE_BOILERS.get();
            try {
                SpaceIndustryConfig.DISABLE_VANILLA_BLAZE_BOILERS.set(true);
                rooms.stepThermalNetwork(0.25);
                helper.assertTrue(running.lastSuOutput() > 0, "demo steam output must survive the Blaze boiler toggle");
            } finally {
                SpaceIndustryConfig.DISABLE_VANILLA_BLAZE_BOILERS.set(option);
            }
            milestones.add(operatingPoint(rooms, origin));
            System.getLogger("spaceindustry.t18").log(System.Logger.Level.INFO,
                    "tick " + testTicks[0] + " steady operating point locked");
            var bearing = (MechanicalBearingBlockEntity) level.getBlockEntity(origin.offset(9, 1, 2));
            helper.assertTrue(bearing.isRunning() && bearing.getMovedContraption() != null,
                    "the installed Create bearing must turn the assembled harvester");
            matureGreenhouseCrops(helper, origin);
            var depot = (DepotBlockEntity) level.getBlockEntity(origin.offset(-1, 1, 4));
            depot.setHeldItem(new ItemStack(Items.RAW_IRON));
                phase[0] = 1;
                return;
            }
            if (phase[0] == 1) {
                var grate = (FireboxGrateBlockEntity) level.getBlockEntity(origin.offset(1, 1, 2));
                if (grate == null || grate.saveWithoutMetadata(level.registryAccess()).getDouble("BriquetteBurned") <= 0.0) {
                    return;
                }
                // Invalidate the topology during active pumping, not while the
                // source is empty and Create would drop its old network anyway.
                if (!draining || condensate < 0.05) {
                    return;
                }
                helper.assertTrue(observed[0] && observed[1] && observed[2] && observed[3]
                                && observed[4] && observed[6],
                        "real harvester, PSI, hopper chains and dryer must each be observed working: "
                                + java.util.Arrays.toString(observed) + ", " + cropLogistics(helper, origin));
                var depot = (DepotBlockEntity) level.getBlockEntity(origin.offset(-1, 1, 4));
                helper.assertTrue(depot.getHeldItem().is(Items.IRON_INGOT),
                        "real hot fan must smelt ore on the depot");
                System.getLogger("spaceindustry.t18").log(System.Logger.Level.INFO,
                        "tick " + testTicks[0] + " briquette burned, cutting ore feed; " + readings(helper, origin));
                var oldDrain = level.getCapability(Capabilities.FluidHandler.BLOCK, origin.offset(7, 2, 0), Direction.NORTH);
                helper.assertTrue(oldDrain != null && !oldDrain.drain(1, IFluidHandler.FluidAction.SIMULATE).isEmpty(),
                        "condenser must be supplying the running pump before cut");
                commands.performPrefixedCommand(source, "firstfire cut");
                helper.assertTrue(oldDrain.drain(1, IFluidHandler.FluidAction.SIMULATE).isEmpty(),
                        "the old port reference must expire on a verified change of chamber cells");
                returnFlow.cutTick = testTicks[0];
                phase[0] = 2;
                return;
            }
            if (phase[0] == 2) {
                if (!returnFlow.resumed) {
                    helper.assertTrue(testTicks[0] - returnFlow.cutTick <= 150,
                            "T20 pump never reconnected to the new condensate port after cut, " + readings(helper, origin));
                    if (!draining) return;
                    returnFlow.resumed = true;
                    System.getLogger("spaceindustry.t18").log(System.Logger.Level.INFO,
                            "condensate return resumed after " + (testTicks[0] - returnFlow.cutTick) + " ticks");
                }
                if (milestones.size() != 1) {
                    return;
                }
                OperatingPoint baseline = milestones.getFirst();
                OperatingPoint now = operatingPoint(rooms, origin);
                if (now.relief() && now.su() > 0.05 && now.hot() > baseline.hot()
                        && now.louverPower() > baseline.louverPower()) {
                    milestones.add(now);
                    System.getLogger("spaceindustry.t18").log(System.Logger.Level.INFO,
                            "after cut " + readings(helper, origin));
                    commands.performPrefixedCommand(source, "firstfire seal");
                    helper.assertTrue(level.getBlockState(origin.offset(8, 3, 2)).is(Blocks.BRICKS),
                            "seal must replace the east skylight");
                    phase[0] = 3;
                }
                return;
            }
            if (phase[0] == 3) {
                OperatingPoint before = milestones.get(1);
                OperatingPoint now = operatingPoint(rooms, origin);
                // A healthy 36 RPM return can keep up after sealing. Verify the
                // roof's thermal effect first, then introduce a real bottleneck.
                if (now.cold() > before.cold() + 2 && !now.surging() && now.su() > 0) {
                    assertPumpRpm(helper, origin, 36);
                    milestones.add(now);
                    System.getLogger("spaceindustry.t18").log(System.Logger.Level.INFO,
                            "after seal, normal return " + readings(helper, origin));
                    setReturnMotor(helper, origin, 8);
                    phase[0] = 4;
                }
                return;
            }
            if (phase[0] == 4) {
                OperatingPoint sealed = milestones.get(2);
                OperatingPoint now = operatingPoint(rooms, origin);
                if (now.backpressure() > sealed.backpressure() + 1.0 && now.surging()
                        && now.su() < Math.min(milestones.get(1).su(), sealed.su())) {
                    assertPumpRpm(helper, origin, 8);
                    System.getLogger("spaceindustry.t18").log(System.Logger.Level.INFO,
                            "sealed, restricted return " + readings(helper, origin));
                    setReturnMotor(helper, origin, 36);
                    phase[0] = 5;
                }
                return;
            }
            if (phase[0] == 5) {
                OperatingPoint sealed = milestones.get(2);
                OperatingPoint now = operatingPoint(rooms, origin);
                if (now.surging() || now.backpressure() > sealed.backpressure() + 1.0
                        || now.su() < sealed.su() * 0.8 || condensate >= 0.8) return;
                assertPumpRpm(helper, origin, 36);
                System.getLogger("spaceindustry.t18").log(System.Logger.Level.INFO,
                        "return recovered, peak east=" + sealedTemperaturePeaks.getFirst() + ", " + readings(helper, origin));
                var grate = (FireboxGrateBlockEntity) level.getBlockEntity(origin.offset(1, 1, 2));
                helper.assertTrue(grate.saveWithoutMetadata(level.registryAccess()).getDouble("BriquetteBurned") > 0,
                        "completed production cycle must burn a briquette harvested inside the demo");
                helper.assertTrue(observed[5], "briquette burn must be observed on the placed grate");
                helper.assertTrue(mountedHas(level, origin, Items.WHEAT_SEEDS)
                                && !containerHas(level, origin.offset(11, 1, 2), Items.WHEAT_SEEDS)
                                && !containerHas(level, origin.offset(11, 1, 3), Items.WHEAT_SEEDS)
                                && !containerHas(level, origin.offset(11, 1, 4), Items.WHEAT_SEEDS),
                        "brass funnel filter must keep wheat seeds in the mounted barrel");
                commands.performPrefixedCommand(source, "firstfire unseal");
                commands.performPrefixedCommand(source, "firstfire stop");
                helper.assertTrue(level.getBlockState(origin.offset(8, 3, 2)).is(Blocks.GLASS),
                        "unseal must restore east skylight glass");
                helper.assertTrue(level.getBlockState(origin.offset(2, 2, 2)).is(Blocks.REDSTONE_BLOCK)
                                && level.getBlockState(origin.offset(3, 2, 4)).is(Blocks.REDSTONE_BLOCK),
                        "stop must lock both material feeds");
                phase[0] = 6;
                helper.succeed();
            }
        });
        helper.runAtTickTime(6990L, () -> helper.fail(
                "T18 waiting in phase " + phase[0] + ", " + readings(helper, origin) + ", " + cropLogistics(helper, origin)));
        helper.runAtTickTime(1360L, () -> {
            helper.assertTrue(!milestones.isEmpty(),
                    "warm rooms, an iron ingot, and piston-driven shaft must coincide: " + readings(helper, origin));
        });
        for (long tick : new long[]{850, 1000, 1100, 1200, 1300, 1400, 1500, 1600, 1700, 1800, 1900}) {
            helper.runAtTickTime(tick, () -> System.getLogger("spaceindustry.t18").log(System.Logger.Level.INFO,
                    "tick " + tick + " " + cropLogistics(helper, origin)));
        }
    }

    private static void setReturnMotor(GameTestHelper helper, BlockPos origin, int speed) {
        var motor = (CreativeMotorBlockEntity) helper.getLevel().getBlockEntity(origin.offset(6, 3, -1));
        motor.generatedSpeed.setValue(speed);
        motor.updateGeneratedRotation();
    }

    private static void assertPumpRpm(GameTestHelper helper, BlockPos origin, int expected) {
        var pump = (KineticBlockEntity) helper.getLevel().getBlockEntity(origin.offset(5, 2, -1));
        helper.assertTrue(pump != null && pump.getSpeed() == expected, "expected actual pump RPM " + expected);
    }

    private static final class ReturnFlow {
        private double previous = Double.NaN;
        private int cutTick;
        private boolean resumed;

        boolean observe(double condensate) {
            boolean draining = previous - condensate >= 0.001;
            previous = condensate;
            return draining;
        }
    }

    private static OperatingPoint operatingPoint(RoomWorldManager rooms, BlockPos origin) {
        var hot = rooms.roomAt(origin.offset(1, 2, 3));
        var cold = rooms.roomAt(origin.offset(9, 2, 3));
        var loop = rooms.steamLoopAt(origin.offset(3, 2, 0));
        var feedback = rooms.visualLoopSample(loop.loopId());
        var louver = rooms.grilleFlowAt(origin.offset(6, 2, 3));
        return new OperatingPoint(hot.lastTempC, cold.lastTempC, loop.lastSuOutput(),
                loop.state().gaugePressureLowKpa(rooms.params().steamParams()),
                louver == null ? 0.0 : Math.abs(louver.powerAToB()), feedback.reliefActive(), feedback.surging());
    }

    private record OperatingPoint(double hot, double cold, double su, double backpressure,
                                  double louverPower, boolean relief, boolean surging) {}

    private static void matureGreenhouseCrops(GameTestHelper helper, BlockPos origin) {
        var level = helper.getLevel();
        var rooms = RoomWorldManager.get(level);
        for (BlockPos offset : List.of(new BlockPos(8, 2, 2), new BlockPos(8, 2, 3),
                new BlockPos(9, 2, 3), new BlockPos(10, 2, 3))) {
            BlockPos crop = origin.offset(offset);
            var state = level.getBlockState(crop);
            helper.assertTrue(state.getBlock() instanceof CropBlock, "wheat must remain planted");
            var wheat = (CropBlock) state.getBlock();
            level.setBlock(crop, wheat.getStateForAge(0), 2);
            long generation = rooms.topologyGeneration();
            var random = RandomSource.create(17);
            for (int age = 0; age < wheat.getMaxAge(); age++) {
                level.getBlockState(crop).randomTick(level, crop, random);
            }
            helper.assertTrue(wheat.isMaxAge(level.getBlockState(crop)) && rooms.topologyGeneration() == generation,
                    "actual vanilla growth must mature wheat in the warm room without topology churn");
        }
    }

    private static void observeLogistics(GameTestHelper helper, BlockPos origin, boolean[] observed) {
        var level = helper.getLevel();
        var dock = level.getBlockEntity(origin.offset(12, 2, 2)) instanceof PortableStorageInterfaceBlockEntity psi
                ? psi : null;
        if (dock != null && (dock.canTransfer() || dock.isTransferring())) {
            observed[0] = true;
        }
        var bearing = level.getBlockEntity(origin.offset(9, 1, 2)) instanceof MechanicalBearingBlockEntity b ? b : null;
        if (bearing != null && bearing.getMovedContraption() != null) {
            var mounted = bearing.getMovedContraption().getContraption().getStorage().getMountedItems();
            for (int slot = 0; slot < mounted.getSlots(); slot++) {
                var stack = mounted.getStackInSlot(slot);
                if (stack.is(Items.WHEAT)) {
                    observed[1] = true;
                }
                if (stack.is(Items.WHEAT_SEEDS)) {
                    observed[6] = true;
                }
            }
        }
        for (BlockPos hopper : List.of(origin.offset(12, 1, 2), origin.offset(11, 1, 2),
                origin.offset(11, 1, 3), origin.offset(11, 1, 4))) {
            if (containerHas(level, hopper, Items.WHEAT)) {
                observed[2] = true;
            }
        }
        if (level.getBlockEntity(origin.offset(10, 1, 4)) instanceof ThermalHearthBedBlockEntity dryer
                && (dryer.progress() > 0.0 || !dryer.getInputStack().isEmpty() || !dryer.getOutputStack().isEmpty())) {
            observed[3] = true;
        }
        for (int x = 9; x >= 2; x--) {
            if (containerHas(level, origin.offset(x, 1, 4), ModItems.BIOMASS_BRIQUETTE.get())
                    || containerHas(level, origin.offset(x, 1, 3), ModItems.BIOMASS_BRIQUETTE.get())
                    || containerHas(level, origin.offset(x, 1, 2), ModItems.BIOMASS_BRIQUETTE.get())) {
                observed[4] = true;
            }
        }
        if (level.getBlockEntity(origin.offset(1, 1, 2)) instanceof FireboxGrateBlockEntity grate
                && (grate.saveWithoutMetadata(level.registryAccess()).getDouble("BriquetteBurned") > 0.0
                || grate.getItem(1).is(ModItems.BIOMASS_BRIQUETTE.get()))) {
            observed[5] = true;
        }
    }

    private static boolean containerHas(net.minecraft.world.level.Level level, BlockPos pos,
                                        net.minecraft.world.item.Item item) {
        if (!(level.getBlockEntity(pos) instanceof Container container)) {
            return false;
        }
        for (int slot = 0; slot < container.getContainerSize(); slot++) {
            var stack = container.getItem(slot);
            if (stack.is(item) && !stack.isEmpty()) {
                return true;
            }
        }
        return false;
    }

    private static boolean mountedHas(net.minecraft.world.level.Level level, BlockPos origin,
                                      net.minecraft.world.item.Item item) {
        if (!(level.getBlockEntity(origin.offset(9, 1, 2)) instanceof MechanicalBearingBlockEntity bearing)
                || bearing.getMovedContraption() == null) {
            return false;
        }
        var mounted = bearing.getMovedContraption().getContraption().getStorage().getMountedItems();
        for (int slot = 0; slot < mounted.getSlots(); slot++) {
            var stack = mounted.getStackInSlot(slot);
            if (stack.is(item) && !stack.isEmpty()) {
                return true;
            }
        }
        return false;
    }

    private static String cropLogistics(GameTestHelper helper, BlockPos origin) {
        var level = helper.getLevel();
        var bearing = (MechanicalBearingBlockEntity) level.getBlockEntity(origin.offset(9, 1, 2));
        var dock = (PortableStorageInterfaceBlockEntity) level.getBlockEntity(origin.offset(12, 2, 2));
        var contraption = bearing.getMovedContraption();
        var items = new ArrayList<String>();
        if (contraption != null) {
            var storage = contraption.getContraption().getStorage().getMountedItems();
            for (int slot = 0; slot < storage.getSlots(); slot++) {
                var stack = storage.getStackInSlot(slot);
                if (!stack.isEmpty()) {
                    items.add(stack.toString());
                }
            }
        }
        var dryer = (ThermalHearthBedBlockEntity) level.getBlockEntity(origin.offset(10, 1, 4));
        var grate = (FireboxGrateBlockEntity) level.getBlockEntity(origin.offset(1, 1, 2));
        return "bearing=" + bearing.isRunning() + "/" + bearing.getSpeed() + ", dock="
                + dock.canTransfer() + "/" + dock.isTransferring() + ", mounted=" + items
                + ", dryer=" + String.format(java.util.Locale.ROOT, "%.3f", dryer.progress())
                + "/" + dryer.getInputStack() + "/" + dryer.getOutputStack()
                + ", grate=" + shortStack(grate.getItem(0)) + "|" + shortStack(grate.getItem(1))
                + "|burn=" + String.format(java.util.Locale.ROOT, "%.2f",
                grate.saveWithoutMetadata(level.registryAccess()).getDouble("BriquetteBurned"))
                + ", return=" + containerSummary(level, origin.offset(9, 1, 4))
                + ">" + containerSummary(level, origin.offset(7, 1, 2))
                + ">" + containerSummary(level, origin.offset(2, 1, 2))
                + ", crops=" + List.of(level.getBlockState(origin.offset(8, 2, 2)),
                level.getBlockState(origin.offset(8, 2, 3)), level.getBlockState(origin.offset(9, 2, 3)),
                level.getBlockState(origin.offset(10, 2, 3)));
    }

    private static String shortStack(ItemStack stack) {
        return stack.isEmpty() ? "-" : stack.getCount() + "x" + stack.getItem();
    }

    private static String containerSummary(net.minecraft.world.level.Level level, BlockPos pos) {
        if (!(level.getBlockEntity(pos) instanceof Container container)) {
            return "?";
        }
        var parts = new ArrayList<String>();
        for (int slot = 0; slot < container.getContainerSize(); slot++) {
            var stack = container.getItem(slot);
            if (!stack.isEmpty()) {
                parts.add(stack.getCount() + "x" + stack.getItem());
            }
        }
        return parts.toString();
    }

    private static String readings(GameTestHelper helper, BlockPos origin) {
        var level = helper.getLevel();
        var rooms = RoomWorldManager.get(level);
        var hot = rooms.roomAt(origin.offset(1, 2, 3));
        var cold = rooms.roomAt(origin.offset(9, 2, 3));
        var loop = rooms.steamLoopAt(origin.offset(3, 2, 0));
        var bed = (ThermalHearthBedBlockEntity) level.getBlockEntity(origin.offset(2, 1, 4));
        var shaftPos = origin.offset(5, 2, 2);
        var shaft = (KineticBlockEntity) level.getBlockEntity(shaftPos);
        var pump = (KineticBlockEntity) level.getBlockEntity(origin.offset(5, 2, -1));
        return "west=" + hot.lastTempC + "/" + hot.scan.exposedConductance()
                + ", east=" + cold.lastTempC + "/" + cold.scan.exposedConductance()
                + ", SU=" + loop.lastSuOutput()
                + ", shaft=" + (shaft == null ? level.getBlockState(shaftPos) : shaft.getSpeed())
                + ", pump=" + (pump == null ? "missing" : pump.getSpeed()) + ", water=" + loop.state().waterMassKg()
                + ", condensate=" + loop.state().condensateMassKg() + ", iron=" + bed.getOutputCount()
                + ", wheatStages=" + cold.greenhouseGrowthStages
                + ", high=" + loop.state().gaugePressureHighKpa(rooms.params().steamParams())
                + ", low=" + loop.state().gaugePressureLowKpa(rooms.params().steamParams())
                + ", relief=" + loop.lastDmRelief()
                + ", surging=" + (rooms.visualLoopSample(loop.loopId()) != null
                        && rooms.visualLoopSample(loop.loopId()).surging());
    }
}
