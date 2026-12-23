package com.spaceindustry.neoforge.gametest;

import com.spaceindustry.core.config.SimParams;
import com.spaceindustry.core.spatial.RoomStatus;
import com.spaceindustry.core.thermal.ThermalEdge;
import com.spaceindustry.core.world.CellKind;
import com.spaceindustry.core.world.VoxelPos;
import com.spaceindustry.neoforge.SpaceIndustryMod;
import com.spaceindustry.neoforge.block.components.ThermalLouverBlock;
import com.spaceindustry.neoforge.block.components.ThermalLouverBlockEntity;
import com.spaceindustry.neoforge.compat.create.fan.HotAirFanProcessingType;
import com.spaceindustry.neoforge.compat.create.fan.ThermalAirCurrentAdapter;
import com.spaceindustry.neoforge.registry.ModBlocks;
import com.spaceindustry.neoforge.registry.ModItems;
import com.spaceindustry.neoforge.state.RoomWorldManager;
import com.spaceindustry.neoforge.state.SpaceIndustrySavedData;
import com.spaceindustry.neoforge.state.SteamLoopRuntime;
import com.spaceindustry.neoforge.world.NeoForgeWorldView;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.kinetics.belt.behaviour.TransportedItemStackHandlerBehaviour;
import com.simibubi.create.content.kinetics.belt.behaviour.TransportedItemStackHandlerBehaviour.TransportedResult;
import com.simibubi.create.content.kinetics.belt.transport.TransportedItemStack;
import com.simibubi.create.content.kinetics.fan.AirCurrent;
import com.simibubi.create.content.kinetics.fan.EncasedFanBlock;
import com.simibubi.create.content.kinetics.fan.EncasedFanBlockEntity;
import com.simibubi.create.content.kinetics.fan.processing.AllFanProcessingTypes;
import com.simibubi.create.content.kinetics.fan.processing.FanProcessingType;
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlock;
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlockEntity;
import com.simibubi.create.content.logistics.depot.DepotBlockEntity;
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.Set;

/**
 * Task 10 GameTests: Create Encased Fan temperature-controlled hot air
 * ({@code FAN_PROCESSING_TYPE} + {@code AirCurrent} adapter), dynamic louver
 * airflow gating, T7-2 louver driver-removal semantics, and T6-2 edge
 * {@code requiredChunks}
 */
@GameTestHolder(SpaceIndustryMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class FanHotAirGameTests {
    private FanHotAirGameTests() {
    }

    private static final String TEMPLATE = "empty_16x10x16";

    // Hot room fixture (local coordinates inside the 16x10x16 template):
    // shell x=1..7, y=1..5, z=1..7; interior x=2..6, y=2..4, z=2..6 (75 voxels).
    private static final int OX = 1;
    private static final int OY = 1;
    private static final int OZ = 1;

    // ------------------------------------------------------------------
    // Shared fixtures
    // ------------------------------------------------------------------

    private static BlockPos rel(int x, int y, int z) {
        return new BlockPos(x, y, z);
    }

    private static BlockPos roomAnchorRel() {
        return rel(OX + 2, OY + 1, OZ + 2);
    }

    private static BlockPos louverRel() {
        return rel(OX + 6, OY + 2, OZ + 3);
    }

    private static BlockPos fanRel() {
        return rel(OX + 4, OY + 2, OZ + 3);
    }

    private static BlockPos downstreamRel() {
        return rel(OX + 9, OY + 2, OZ + 3);
    }

    private static int louverDistanceFromFan() {
        return 2;
    }

    /**
     * Builds a 5x3x5 interior room (75 voxels) inside a 7x5x7 brick shell.
     * Local shell spans x=1..7, y=1..5, z=1..7; louver replaces the east wall
     * at (7,3,4). Interior x=2..6, y=2..4, z=2..6.
     */
    private static void buildHotRoom(GameTestHelper h) {
        for (int x = OX; x <= OX + 6; x++) {
            for (int y = OY; y <= OY + 4; y++) {
                for (int z = OZ; z <= OZ + 6; z++) {
                    boolean shell = (x == OX || x == OX + 6 || y == OY || y == OY + 4
                            || z == OZ || z == OZ + 6);
                    h.setBlock(rel(x, y, z), shell ? Blocks.BRICKS : Blocks.AIR);
                }
            }
        }
    }

    private static void placeLouver(GameTestHelper h, BlockPos louverRel, Direction facing, int opening) {
        h.setBlock(louverRel, ModBlocks.THERMAL_LOUVER.get().defaultBlockState()
                .setValue(ThermalLouverBlock.FACING, facing)
                .setValue(ThermalLouverBlock.OPENING, opening));
    }

    private static RoomWorldManager.RuntimeRoom scanHotRoom(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        RoomWorldManager mgr = RoomWorldManager.get(level);
        mgr.loadFromSavedData(new SpaceIndustrySavedData());
        BlockPos anchorAbs = h.absolutePos(roomAnchorRel());
        mgr.forceRescan(List.of(anchorAbs));
        RoomWorldManager.RuntimeRoom room = mgr.roomAt(anchorAbs);
        h.assertTrue(room != null && room.status == RoomStatus.CLOSED && !room.frozen
                        && room.voxels.size() == 75,
                "hot room must scan CLOSED with 75 voxels, got "
                        + (room == null ? "null" : room.status + "/" + room.frozen + "/" + room.voxels.size()));
        return room;
    }

    private static void setRoomTemp(RoomWorldManager mgr, BlockPos anchorAbs, double tempC) {
        RoomWorldManager.RuntimeRoom room = mgr.roomAt(anchorAbs);
        if (room == null) {
            return;
        }
        SimParams params = mgr.params();
        room.storedHeatU = room.scan.effectiveHeatCapacityU(params) * (tempC - params.ambientTempC());
        room.lastTempC = tempC;
        room.prevTempC = tempC;
    }

    private static EncasedFanBlockEntity placeFanAfterScan(
            GameTestHelper h, BlockPos fanRel, Direction facing, float speed) {
        ServerLevel level = h.getLevel();
        BlockPos fanAbs = h.absolutePos(fanRel);
        BlockPos motorAbs = fanAbs.relative(facing.getOpposite());
        BlockState motorState = AllBlocks.CREATIVE_MOTOR.get().defaultBlockState()
                .setValue(CreativeMotorBlock.FACING, facing);
        level.getChunkAt(motorAbs).setBlockState(motorAbs, motorState, false);
        h.assertTrue(level.getBlockEntity(motorAbs) instanceof CreativeMotorBlockEntity,
                "CreativeMotorBlockEntity must exist at " + motorAbs);
        BlockState fanState = AllBlocks.ENCASED_FAN.get().defaultBlockState()
                .setValue(EncasedFanBlock.FACING, facing);
        // Raw chunk write avoids firing a block-change rescan on the already-scanned room.
        level.getChunkAt(fanAbs).setBlockState(fanAbs, fanState, false);
        h.assertTrue(level.getBlockEntity(fanAbs) instanceof EncasedFanBlockEntity,
                "EncasedFanBlockEntity must exist at " + fanAbs);
        EncasedFanBlockEntity fan = (EncasedFanBlockEntity) level.getBlockEntity(fanAbs);
        CreativeMotorBlockEntity motor = (CreativeMotorBlockEntity) level.getBlockEntity(motorAbs);
        motor.generatedSpeed.setValue((int) Math.abs(speed));
        motor.updateGeneratedRotation();
        fan.blockInFrontChanged();
        return fan;
    }

    private static ItemEntity spawnItem(
            ServerLevel level, BlockPos absPos, ItemStack stack, String typeId, int time) {
        ItemEntity item = new ItemEntity(level,
                absPos.getX() + 0.5, absPos.getY() + 0.5, absPos.getZ() + 0.5, stack);
        item.setNoGravity(true);
        item.setDeltaMovement(Vec3.ZERO);
        setItemProcessing(item, typeId, time);
        level.addFreshEntity(item);
        return item;
    }

    private static void setItemProcessing(ItemEntity item, String typeId, int time) {
        CompoundTag createData = new CompoundTag();
        if (typeId != null) {
            CompoundTag processing = new CompoundTag();
            processing.putString("Type", typeId);
            processing.putInt("Time", time);
            createData.put("Processing", processing);
        }
        item.getPersistentData().put("CreateData", createData);
    }

    private static int itemProcessingTime(ItemEntity item) {
        CompoundTag pd = item.getPersistentData();
        if (!pd.contains("CreateData")) {
            return -1;
        }
        CompoundTag cd = pd.getCompound("CreateData");
        if (!cd.contains("Processing")) {
            return -1;
        }
        return cd.getCompound("Processing").getInt("Time");
    }

    private static String itemProcessingType(ItemEntity item) {
        CompoundTag pd = item.getPersistentData();
        if (!pd.contains("CreateData")) {
            return "";
        }
        CompoundTag cd = pd.getCompound("CreateData");
        if (!cd.contains("Processing")) {
            return "";
        }
        return cd.getCompound("Processing").getString("Type");
    }

    /**
     * Deterministic server-tick simulation: adapter Pre control, fan BE tick,
     * optional louver BE driver update, then RoomWorldManager tick (which steps
     * the thermal network every 5 ticks and commits fan heat through the hook).
     * When {@code holdTempC} is non-null the room temperature is reset before
     * each tick to isolate the behavior under test from ambient shell loss
     * (same fixture pattern as the Task 17 twin-room resets).
     */
    private static void simulateTicks(
            ServerLevel level,
            RoomWorldManager mgr,
            BlockPos anchorAbs,
            Double holdTempC,
            int ticks,
            ThermalLouverBlockEntity louver,
            EncasedFanBlockEntity... fans) {
        for (int i = 0; i < ticks; i++) {
            if (anchorAbs != null && holdTempC != null) {
                setRoomTemp(mgr, anchorAbs, holdTempC);
            }
            if (louver != null && !louver.isRemoved()) {
                louver.updateOpeningFromDrivers();
            }
            ThermalAirCurrentAdapter.tickLevel(level);
            for (EncasedFanBlockEntity fan : fans) {
                if (fan != null && !fan.isRemoved()) {
                    fan.tick();
                }
            }
            mgr.tick();
        }
    }

    private static void simulateHoldTemp(
            ServerLevel level, RoomWorldManager mgr, BlockPos anchorAbs,
            double tempC, int ticks, EncasedFanBlockEntity... fans) {
        simulateTicks(level, mgr, anchorAbs, tempC, ticks, null, fans);
    }

    private static void cleanup(RoomWorldManager mgr) {
        mgr.loadFromSavedData(new SpaceIndustrySavedData());
    }

    // ------------------------------------------------------------------
    // 45-65 C drying on the item-entity path + real room heat deduction
    // ------------------------------------------------------------------

    @GameTest(templateNamespace = SpaceIndustryMod.MOD_ID, template = TEMPLATE)
    public static void hotAirDryingItemEntityConvertsWheatAndDeductsRoomHeat(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        buildHotRoom(h);
        placeLouver(h, louverRel(), Direction.EAST, 100);
        RoomWorldManager mgr = RoomWorldManager.get(level);
        RoomWorldManager.RuntimeRoom room = scanHotRoom(h);
        BlockPos anchorAbs = h.absolutePos(roomAnchorRel());
        setRoomTemp(mgr, anchorAbs, 55.0);

        EncasedFanBlockEntity fan = placeFanAfterScan(h, fanRel(), Direction.EAST, 256.0f);
        BlockPos louverAbs = h.absolutePos(louverRel());
        BlockPos itemAbs = h.absolutePos(downstreamRel());
        ItemEntity item = spawnItem(level, itemAbs, new ItemStack(Items.WHEAT, 4),
                HotAirFanProcessingType.DRYING_ID, 20);

        // Recipe contract: 4 WHEAT -> 1 BIOMASS_BRIQUETTE; partial stacks stay safe.
        FanProcessingType drying = HotAirFanProcessingType.DRYING_HOT_AIR.get();
        h.assertTrue(drying.getPriority() == HotAirFanProcessingType.DRYING_PRIORITY,
                "DRYING_HOT_AIR priority must be " + HotAirFanProcessingType.DRYING_PRIORITY);
        h.assertTrue(!drying.canProcess(new ItemStack(Items.WHEAT, 3), level),
                "partial wheat stacks (< 4) must never be processed");
        h.assertTrue(drying.process(new ItemStack(Items.WHEAT, 3), level) == null,
                "process must return null for partial wheat so Create never destroys it");
        h.assertTrue(drying.canProcess(new ItemStack(Items.WHEAT, 4), level),
                "4 wheat must be processable");
        List<ItemStack> fourOut = drying.process(new ItemStack(Items.WHEAT, 4), level);
        h.assertTrue(fourOut != null && fourOut.size() == 1
                        && fourOut.get(0).is(ModItems.BIOMASS_BRIQUETTE.get())
                        && fourOut.get(0).getCount() == 1,
                "4 wheat must process into exactly 1 biomass briquette, got " + fourOut);
        List<ItemStack> fiveOut = drying.process(new ItemStack(Items.WHEAT, 5), level);
        h.assertTrue(fiveOut != null && fiveOut.size() == 2
                        && fiveOut.get(0).is(ModItems.BIOMASS_BRIQUETTE.get())
                        && fiveOut.get(0).getCount() == 1
                        && fiveOut.get(1).is(Items.WHEAT) && fiveOut.get(1).getCount() == 1,
                "5 wheat must keep the remainder (1 briquette + 1 wheat), got " + fiveOut);

        double productionBefore = mgr.savedData().productionHeat();
        double storedBefore = room.storedHeatU;

        simulateTicks(level, mgr, anchorAbs, null, 30, null, fan);

        h.assertTrue(FanProcessingType.getAt(level, louverAbs) == drying,
                "open louver bordering 55 C room must classify DRYING_HOT_AIR");
        h.assertTrue(fan.getAirCurrent().getTypeAt(4.5f) == drying,
                "air current segment at downstream wheat must be DRYING_HOT_AIR, got "
                        + fan.getAirCurrent().getTypeAt(4.5f)
                        + " speed=" + fan.getSpeed() + " theoretical=" + fan.getTheoreticalSpeed()
                        + " maxDistance=" + fan.getAirCurrent().maxDistance
                        + " dir=" + fan.getAirCurrent().direction
                        + " pushing=" + fan.getAirCurrent().pushing
                        + " segments=" + fan.getAirCurrent().segments.size()
                        + " source=" + fan.hasSource() + " network=" + fan.hasNetwork());
        h.assertTrue(item.getItem().is(ModItems.BIOMASS_BRIQUETTE.get())
                        && item.getItem().getCount() == 1,
                "4 wheat in 55 C hot air stream must dry into 1 biomass briquette, got " + item.getItem());
        double productionDelta = mgr.savedData().productionHeat() - productionBefore;
        double storedDrop = storedBefore - mgr.roomAt(anchorAbs).storedHeatU;
        h.assertTrue(productionDelta > 0.0,
                "fan drying must absorb real heat recorded in savedData.productionHeat");
        h.assertTrue(storedDrop >= productionDelta - 1e-6,
                "upstream room stored heat must drop by at least the accepted fan heat, storedDrop="
                        + storedDrop + " accepted=" + productionDelta);
        h.assertTrue(mgr.roomAt(anchorAbs).lastTempC < 55.0,
                "upstream room temperature must cool while supplying hot air drying heat");
        cleanup(mgr);
        h.succeed();
    }

    // ------------------------------------------------------------------
    // Belt/Depot (TransportedItemStackHandlerBehaviour) drying path
    // ------------------------------------------------------------------

    @GameTest(templateNamespace = SpaceIndustryMod.MOD_ID, template = TEMPLATE)
    public static void hotAirDryingDepotTransportedStackConvertsWheatAndDeductsRoomHeat(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        buildHotRoom(h);
        placeLouver(h, louverRel(), Direction.EAST, 100);
        RoomWorldManager mgr = RoomWorldManager.get(level);
        RoomWorldManager.RuntimeRoom room = scanHotRoom(h);
        BlockPos anchorAbs = h.absolutePos(roomAnchorRel());
        setRoomTemp(mgr, anchorAbs, 55.0);

        EncasedFanBlockEntity fan = placeFanAfterScan(h, fanRel(), Direction.EAST, 256.0f);
        BlockPos depotRel = downstreamRel();
        h.setBlock(depotRel, AllBlocks.DEPOT.get().defaultBlockState());
        BlockPos depotAbs = h.absolutePos(depotRel);
        h.assertTrue(level.getBlockEntity(depotAbs) instanceof DepotBlockEntity,
                "depot BE must exist at " + depotAbs);
        DepotBlockEntity depot = (DepotBlockEntity) level.getBlockEntity(depotAbs);
        TransportedItemStackHandlerBehaviour handler = BlockEntityBehaviour.get(
                level, depotAbs, TransportedItemStackHandlerBehaviour.TYPE);
        h.assertTrue(handler != null, "depot must expose TransportedItemStackHandlerBehaviour");

        depot.setHeldItem(new ItemStack(Items.WHEAT, 4));
        FanProcessingType drying = HotAirFanProcessingType.DRYING_HOT_AIR.get();
        TransportedItemStack[] heldRef = new TransportedItemStack[1];
        handler.handleProcessingOnAllItems(ts -> {
            if (ts.stack.is(Items.WHEAT)) {
                ts.processedBy = drying;
                ts.processingTime = 20;
                heldRef[0] = ts;
            }
            return TransportedResult.doNothing();
        });
        h.assertTrue(heldRef[0] != null && heldRef[0].processingTime == 20,
                "depot transported stack must be pre-armed for hot-air drying");
        fan.blockInFrontChanged();

        double productionBefore = mgr.savedData().productionHeat();
        double storedBefore = room.storedHeatU;

        simulateTicks(level, mgr, anchorAbs, null, 30, null, fan);

        ItemStack depotHeld = depot.getHeldItem();
        String[] postSummary = {"?"};
        handler.handleProcessingOnAllItems(ts -> {
            postSummary[0] = "stack=" + ts.stack + " processedBy=" + ts.processedBy
                    + " time=" + ts.processingTime + " sameAsHeldRef=" + (ts == heldRef[0])
                    + " beltPos=" + ts.beltPosition;
            return TransportedResult.doNothing();
        });
        h.assertTrue(depotHeld.is(ModItems.BIOMASS_BRIQUETTE.get()) && depotHeld.getCount() == 1,
                "depot TransportedItemStack 4 wheat must dry into 1 biomass briquette, got " + depotHeld
                        + " post=[" + postSummary[0] + "]"
                        + " heldStack=" + heldRef[0].stack
                        + " processedBy=" + heldRef[0].processedBy + " time=" + heldRef[0].processingTime
                        + " prodDelta=" + (mgr.savedData().productionHeat() - productionBefore)
                        + " speed=" + fan.getSpeed() + " maxDist=" + fan.getAirCurrent().maxDistance
                        + " handlers=" + affectedHandlerSummary(fan));
        double productionDelta = mgr.savedData().productionHeat() - productionBefore;
        double storedDrop = storedBefore - mgr.roomAt(anchorAbs).storedHeatU;
        h.assertTrue(productionDelta > 0.0,
                "depot hot-air drying must absorb real heat recorded in savedData.productionHeat");
        h.assertTrue(storedDrop >= productionDelta - 1e-6,
                "upstream room stored heat must drop by at least accepted depot fan heat, storedDrop="
                        + storedDrop + " accepted=" + productionDelta);
        cleanup(mgr);
        h.succeed();
    }

    // ------------------------------------------------------------------
    // >=75 C kiln hot air smelting path + heat deduction
    // ------------------------------------------------------------------

    @GameTest(templateNamespace = SpaceIndustryMod.MOD_ID, template = TEMPLATE)
    public static void hotAirKilnSmeltsRawIronAndDeductsRoomHeat(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        buildHotRoom(h);
        placeLouver(h, louverRel(), Direction.EAST, 100);
        RoomWorldManager mgr = RoomWorldManager.get(level);
        RoomWorldManager.RuntimeRoom room = scanHotRoom(h);
        BlockPos anchorAbs = h.absolutePos(roomAnchorRel());
        setRoomTemp(mgr, anchorAbs, 100.0);

        EncasedFanBlockEntity fan = placeFanAfterScan(h, fanRel(), Direction.EAST, 256.0f);
        FanProcessingType kiln = HotAirFanProcessingType.KILN_HOT_AIR.get();
        h.assertTrue(kiln.canProcess(new ItemStack(Items.RAW_IRON, 1), level),
                "KILN_HOT_AIR must process raw iron");
        List<ItemStack> out = kiln.process(new ItemStack(Items.RAW_IRON, 1), level);
        h.assertTrue(out != null && out.size() == 1
                        && out.get(0).is(Items.IRON_INGOT) && out.get(0).getCount() == 1,
                "1 raw iron must smelt into 1 iron ingot, got " + out);

        BlockPos itemAbs = h.absolutePos(downstreamRel());
        ItemEntity item = spawnItem(level, itemAbs, new ItemStack(Items.RAW_IRON, 1),
                HotAirFanProcessingType.KILN_ID, 20);
        double productionBefore = mgr.savedData().productionHeat();
        double storedBefore = room.storedHeatU;

        simulateTicks(level, mgr, anchorAbs, null, 30, null, fan);

        h.assertTrue(FanProcessingType.getAt(level, h.absolutePos(louverRel())) == kiln,
                "open louver bordering 100 C room must classify KILN_HOT_AIR");
        h.assertTrue(item.getItem().is(Items.IRON_INGOT) && item.getItem().getCount() == 1,
                "1 raw iron in 100 C hot air stream must smelt into 1 iron ingot, got " + item.getItem());
        double productionDelta = mgr.savedData().productionHeat() - productionBefore;
        double storedDrop = storedBefore - mgr.roomAt(anchorAbs).storedHeatU;
        h.assertTrue(productionDelta > 0.0,
                "kiln hot air must absorb real heat recorded in savedData.productionHeat");
        h.assertTrue(storedDrop >= productionDelta - 1e-6,
                "upstream room stored heat must drop by at least accepted kiln heat, storedDrop="
                        + storedDrop + " accepted=" + productionDelta);
        h.assertTrue(mgr.roomAt(anchorAbs).lastTempC < 100.0,
                "upstream room must cool while supplying kiln hot air heat");
        cleanup(mgr);
        h.succeed();
    }

    // ------------------------------------------------------------------
    // Reversed fan halts downstream hot-air processing
    // ------------------------------------------------------------------

    @GameTest(templateNamespace = SpaceIndustryMod.MOD_ID, template = TEMPLATE)
    public static void reversedFanHaltsDownstreamHotAirProcessing(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        buildHotRoom(h);
        placeLouver(h, louverRel(), Direction.EAST, 100);
        RoomWorldManager mgr = RoomWorldManager.get(level);
        scanHotRoom(h);
        BlockPos anchorAbs = h.absolutePos(roomAnchorRel());
        setRoomTemp(mgr, anchorAbs, 55.0);

        EncasedFanBlockEntity fan = placeFanAfterScan(h, fanRel(), Direction.EAST, 256.0f);
        BlockPos itemAbs = h.absolutePos(downstreamRel());
        ItemEntity item = spawnItem(level, itemAbs, new ItemStack(Items.WHEAT, 4),
                HotAirFanProcessingType.DRYING_ID, 30);
        FanProcessingType drying = HotAirFanProcessingType.DRYING_HOT_AIR.get();

        double productionBefore = mgr.savedData().productionHeat();
        simulateHoldTemp(level, mgr, anchorAbs, 55.0, 10, fan);
        double productionHot = mgr.savedData().productionHeat() - productionBefore;
        int timeAfterHot = itemProcessingTime(item);
        h.assertTrue(item.getItem().is(Items.WHEAT) && item.getItem().getCount() == 4,
                "wheat must not complete instantly during forward hot-air phase");
        h.assertTrue(productionHot > 0.0, "forward hot air must absorb heat");
        h.assertTrue(timeAfterHot < 30 && timeAfterHot >= 5,
                "forward hot air must advance processingTime while keeping >=5 until conversion, got "
                        + timeAfterHot);

        // Reverse RPM: fan sucks from facing side, pushing == false -> no downstream hot air.
        fan.setSpeed(-256.0f);
        fan.blockInFrontChanged();
        simulateHoldTemp(level, mgr, anchorAbs, 55.0, 1, fan);
        h.assertTrue(fan.getAirCurrent().direction == Direction.EAST,
                "reversed fan AirCurrent keeps FACING direction");
        h.assertTrue(!fan.getAirCurrent().pushing,
                "reversed fan AirCurrent must have pushing == false");

        double productionReversedBefore = mgr.savedData().productionHeat();
        int timeBeforeReversed = itemProcessingTime(item);
        for (int i = 0; i < 20; i++) {
            simulateHoldTemp(level, mgr, anchorAbs, 55.0, 1, fan);
            int t = itemProcessingTime(item);
            h.assertTrue(t >= 5,
                    "reversed fan must clamp hot-air Time >= 5 ticks, got " + t + " at reversed tick " + i);
            h.assertTrue(item.getItem().is(Items.WHEAT) && item.getItem().getCount() == 4,
                    "reversed fan must halt downstream hot-air processing at reversed tick " + i);
        }
        h.assertTrue(mgr.savedData().productionHeat() == productionReversedBefore,
                "reversed fan must not deduct hot-air room heat");
        h.assertTrue(itemProcessingTime(item) <= timeBeforeReversed,
                "reversed fan must not advance hot-air progress");
        h.assertTrue(FanProcessingType.getAt(level, h.absolutePos(louverRel())) == drying,
                "isValidAt is fan-direction agnostic; adapter must enforce pushing == true");

        // Restore forward RPM: processing resumes and completes.
        fan.setSpeed(256.0f);
        fan.blockInFrontChanged();
        simulateHoldTemp(level, mgr, anchorAbs, 55.0, 70, fan);
        h.assertTrue(item.getItem().is(ModItems.BIOMASS_BRIQUETTE.get())
                        && item.getItem().getCount() == 1,
                "restoring forward RPM must resume and complete hot-air drying, got " + item.getItem());
        h.assertTrue(mgr.savedData().productionHeat() > productionReversedBefore,
                "restored forward fan must resume room heat deduction");
        cleanup(mgr);
        h.succeed();
    }

    // ------------------------------------------------------------------
    // Closed louver collision shape blocks AirCurrent immediately
    // ------------------------------------------------------------------

    @GameTest(templateNamespace = SpaceIndustryMod.MOD_ID, template = TEMPLATE)
    public static void closedLouverBlocksFanHotAirImmediately(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        buildHotRoom(h);
        placeLouver(h, louverRel(), Direction.EAST, 100);
        RoomWorldManager mgr = RoomWorldManager.get(level);
        scanHotRoom(h);
        BlockPos anchorAbs = h.absolutePos(roomAnchorRel());
        setRoomTemp(mgr, anchorAbs, 55.0);

        EncasedFanBlockEntity fan = placeFanAfterScan(h, fanRel(), Direction.EAST, 256.0f);
        BlockPos louverAbs = h.absolutePos(louverRel());
        BlockPos fanAbs = h.absolutePos(fanRel());
        BlockPos itemAbs = h.absolutePos(downstreamRel());
        ItemEntity item = spawnItem(level, itemAbs, new ItemStack(Items.WHEAT, 4),
                HotAirFanProcessingType.DRYING_ID, 50);

        double productionBefore = mgr.savedData().productionHeat();
        simulateHoldTemp(level, mgr, anchorAbs, 55.0, 10, fan);
        h.assertTrue(mgr.savedData().productionHeat() > productionBefore,
                "open louver hot-air stream must be active before closing");
        h.assertTrue(item.getItem().is(Items.WHEAT),
                "wheat must still be processing before louver closes");

        // Close the louver mid-stream (driver-style state change + transition notify).
        BlockState openState = level.getBlockState(louverAbs);
        BlockState closedState = openState.setValue(ThermalLouverBlock.OPENING, 0);
        level.setBlock(louverAbs, closedState, Block.UPDATE_CLIENTS);
        ThermalAirCurrentAdapter.onLouverOpeningChanged(level, louverAbs, closedState, 100, 0);

        h.assertTrue(closedState.getCollisionShape(level, louverAbs) == Shapes.block(),
                "OPENING == 0 must expose Shapes.block() so AirCurrent.getFlowLimit stops natively");
        h.assertTrue(AirCurrent.getFlowLimit(level, fanAbs, 20.0f, Direction.EAST) == 1.0f,
                "closed louver two cells ahead must block flow at 1.0f (air cell before louver), got "
                        + AirCurrent.getFlowLimit(level, fanAbs, 20.0f, Direction.EAST));
        h.assertTrue(fan.getAirCurrent().maxDistance == 1.0f,
                "closed louver must immediately shrink fan AirCurrent.maxDistance to 1.0f, got "
                        + fan.getAirCurrent().maxDistance);
        h.assertTrue(new NeoForgeWorldView(level).getCellKind(NeoForgeWorldView.toVoxelPos(louverAbs))
                        == CellKind.GRILLE,
                "ThermalLouverBlock must remain CellKind.GRILLE regardless of collision shape");
        RoomWorldManager.RuntimeRoom roomAfterClose = mgr.roomAt(anchorAbs);
        h.assertTrue(roomAfterClose != null && roomAfterClose.status == RoomStatus.CLOSED
                        && !roomAfterClose.frozen,
                "driver-style louver close must not freeze/breach the upstream room");
        h.assertTrue(FanProcessingType.getAt(level, louverAbs) == null,
                "closed louver must not classify as hot-air processing type");

        double productionAfterClose = mgr.savedData().productionHeat();
        for (int i = 0; i < 20; i++) {
            simulateHoldTemp(level, mgr, anchorAbs, 55.0, 1, fan);
            int t = itemProcessingTime(item);
            h.assertTrue(t >= 5, "closed louver must clamp hot-air Time >= 5 ticks, got " + t);
            h.assertTrue(item.getItem().is(Items.WHEAT) && item.getItem().getCount() == 4,
                    "closed louver must halt hot-air processing immediately at tick " + i);
        }
        h.assertTrue(mgr.savedData().productionHeat() == productionAfterClose,
                "closed louver must stop further hot-air heat deduction");

        // Reopen the louver: frame shape clears all DEPTH_TEST_COORDINATES probes and resumes.
        BlockState reopenedState = closedState.setValue(ThermalLouverBlock.OPENING, 100);
        level.setBlock(louverAbs, reopenedState, Block.UPDATE_CLIENTS);
        ThermalAirCurrentAdapter.onLouverOpeningChanged(level, louverAbs, reopenedState, 0, 100);
        h.assertTrue(reopenedState.getCollisionShape(level, louverAbs) != Shapes.block()
                        && !reopenedState.getCollisionShape(level, louverAbs).isEmpty(),
                "OPENING > 0 must expose a non-empty perimeter frame collision shape");
        float openLimit = AirCurrent.getFlowLimit(level, fanAbs, 20.0f, Direction.EAST);
        h.assertTrue(openLimit > louverDistanceFromFan(),
                "open frame louver must pass AirCurrent.getFlowLimit beyond louver cell, got " + openLimit);
        h.assertTrue(fan.getAirCurrent().maxDistance > louverDistanceFromFan(),
                "reopened louver must rebuild AirCurrent.maxDistance through the louver, got "
                        + fan.getAirCurrent().maxDistance);

        simulateHoldTemp(level, mgr, anchorAbs, 55.0, 70, fan);
        h.assertTrue(item.getItem().is(ModItems.BIOMASS_BRIQUETTE.get())
                        && item.getItem().getCount() == 1,
                "reopened louver must resume and complete wheat drying, got " + item.getItem());
        h.assertTrue(mgr.savedData().productionHeat() > productionAfterClose,
                "reopened louver must resume room heat deduction");
        cleanup(mgr);
        h.succeed();
    }

    // ------------------------------------------------------------------
    // T7-2: external driver removal closes louver to 0%; manual holds
    // ------------------------------------------------------------------

    @GameTest(templateNamespace = SpaceIndustryMod.MOD_ID, template = TEMPLATE)
    public static void louverDriverRemovalClosesAndHaltsFanWhileManualHolds(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        buildHotRoom(h);
        placeLouver(h, louverRel(), Direction.EAST, 0);
        RoomWorldManager mgr = RoomWorldManager.get(level);
        scanHotRoom(h);
        BlockPos anchorAbs = h.absolutePos(roomAnchorRel());
        setRoomTemp(mgr, anchorAbs, 55.0);

        BlockPos louverAbs = h.absolutePos(louverRel());
        h.assertTrue(level.getBlockEntity(louverAbs) instanceof ThermalLouverBlockEntity,
                "louver BE must exist");
        ThermalLouverBlockEntity louver = (ThermalLouverBlockEntity) level.getBlockEntity(louverAbs);

        Player player = h.makeMockPlayer(GameType.SURVIVAL);
        player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        player.setShiftKeyDown(false);
        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(louverAbs), Direction.UP, louverAbs, false);

        // Manual-only nudge 0 -> 10% must hold when no external driver is present.
        level.getBlockState(louverAbs).useWithoutItem(level, player, hit);
        h.assertTrue(level.getBlockState(louverAbs).getValue(ThermalLouverBlock.OPENING) == 10,
                "empty-hand click must nudge louver to 10%");
        h.assertTrue(!louver.hadExternalDriver(), "manual nudge must not set hadExternalDriver");
        for (int i = 0; i < 10; i++) {
            louver.updateOpeningFromDrivers();
        }
        h.assertTrue(level.getBlockState(louverAbs).getValue(ThermalLouverBlock.OPENING) == 10,
                "manual-only louver opening must be preserved when no driver is present");
        RoomWorldManager.RuntimeRoom afterManual = mgr.roomAt(anchorAbs);
        h.assertTrue(afterManual != null && afterManual.status == RoomStatus.CLOSED
                        && !afterManual.frozen,
                "manual louver rescan must leave the hot room active and CLOSED");
        setRoomTemp(mgr, anchorAbs, 55.0);

        // Analyzer non-toggle behavior remains intact.
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(ModItems.ENGINEERING_ANALYZER.get()));
        level.getBlockState(louverAbs).useWithoutItem(level, player, hit);
        h.assertTrue(level.getBlockState(louverAbs).getValue(ThermalLouverBlock.OPENING) == 10,
                "holding engineering_analyzer must not toggle the louver");
        player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);

        // Place the kinetic fan + Creative Motor after the manual-click rescan so the
        // partial-shape motor does not leak the room's flood fill during this test.
        EncasedFanBlockEntity fan = placeFanAfterScan(h, fanRel(), Direction.EAST, 256.0f);
        BlockPos fanAbs = h.absolutePos(fanRel());

        // Redstone driver: sets hadExternalDriver true, opens to 100%.
        BlockPos redstoneRel = rel(OX + 6, OY + 3, OZ + 3); // above louver
        BlockPos redstoneAbs = h.absolutePos(redstoneRel);
        // Raw blockstate write avoids NeighborNotifyEvent rescanning the already-scanned room.
        level.getChunkAt(redstoneAbs).setBlockState(redstoneAbs, Blocks.REDSTONE_BLOCK.defaultBlockState(), false);
        louver.updateOpeningFromDrivers();
        h.assertTrue(level.getBlockState(louverAbs).getValue(ThermalLouverBlock.OPENING) == 100,
                "redstone 15 must drive louver to 100%, got "
                        + level.getBlockState(louverAbs).getValue(ThermalLouverBlock.OPENING));
        h.assertTrue(louver.hadExternalDriver(), "active redstone driver must set hadExternalDriver");
        CompoundTag drivenTag = louver.saveWithoutMetadata(level.registryAccess());
        h.assertTrue(drivenTag.contains("HadExternalDriver") && drivenTag.getBoolean("HadExternalDriver"),
                "hadExternalDriver must be persisted in NBT, got " + drivenTag);
        ThermalLouverBlockEntity restored = new ThermalLouverBlockEntity(
                louverAbs, level.getBlockState(louverAbs));
        restored.loadWithComponents(drivenTag, level.registryAccess());
        h.assertTrue(restored.hadExternalDriver(),
                "loading persisted NBT must restore hadExternalDriver=true");

        // Spawn wheat and run while redstone-driven louver is open.
        BlockPos itemAbs = h.absolutePos(downstreamRel());
        ItemEntity item = spawnItem(level, itemAbs, new ItemStack(Items.WHEAT, 4),
                HotAirFanProcessingType.DRYING_ID, 40);
        double productionBefore = mgr.savedData().productionHeat();
        for (int i = 0; i < 10; i++) {
            setRoomTemp(mgr, anchorAbs, 55.0);
            louver.updateOpeningFromDrivers();
            ThermalAirCurrentAdapter.tickLevel(level);
            fan.tick();
            mgr.tick();
        }
        h.assertTrue(mgr.savedData().productionHeat() > productionBefore,
                "redstone-driven open louver must pass hot air and absorb heat");
        h.assertTrue(item.getItem().is(Items.WHEAT),
                "wheat must still be in progress before driver removal");
        int timeWhileDriven = itemProcessingTime(item);
        h.assertTrue(timeWhileDriven < 40 && timeWhileDriven >= 5,
                "wheat processingTime must advance while driven open, got " + timeWhileDriven);

        // Remove redstone driver: hadExternalDriver true + no driver must close to 0% immediately.
        level.getChunkAt(redstoneAbs).setBlockState(redstoneAbs, Blocks.AIR.defaultBlockState(), false);
        louver.updateOpeningFromDrivers();
        h.assertTrue(level.getBlockState(louverAbs).getValue(ThermalLouverBlock.OPENING) == 0,
                "driver removal must close louver to 0%, got "
                        + level.getBlockState(louverAbs).getValue(ThermalLouverBlock.OPENING));
        h.assertTrue(!louver.hadExternalDriver(),
                "driver removal must clear hadExternalDriver after closing to 0%");
        CompoundTag closedTag = louver.saveWithoutMetadata(level.registryAccess());
        h.assertTrue(closedTag.contains("HadExternalDriver") && !closedTag.getBoolean("HadExternalDriver"),
                "closed driver-less state must persist hadExternalDriver=false, got " + closedTag);
        h.assertTrue(AirCurrent.getFlowLimit(level, fanAbs, 20.0f, Direction.EAST) == 1.0f,
                "driver-removed closed louver must immediately block AirCurrent flow");
        h.assertTrue(fan.getAirCurrent().maxDistance == 1.0f,
                "driver-removed closed louver must immediately rebuild fan maxDistance to 1.0f, got "
                        + fan.getAirCurrent().maxDistance);

        double productionAfterClose = mgr.savedData().productionHeat();
        for (int i = 0; i < 20; i++) {
            setRoomTemp(mgr, anchorAbs, 55.0);
            louver.updateOpeningFromDrivers();
            ThermalAirCurrentAdapter.tickLevel(level);
            fan.tick();
            mgr.tick();
            int t = itemProcessingTime(item);
            h.assertTrue(t >= 5,
                    "driver-removed closed louver must keep processingTime >= 5, got " + t);
            h.assertTrue(item.getItem().is(Items.WHEAT) && item.getItem().getCount() == 4,
                    "driver-removed closed louver must halt fan hot air at tick " + i);
        }
        h.assertTrue(mgr.savedData().productionHeat() == productionAfterClose,
                "driver-removed closed louver must not absorb further room heat");

        // Shaft driver semantics: active RPM sets hadExternalDriver; RPM 0 closes to 0%.
        louver.setSpeed(128.0f);
        louver.updateOpeningFromDrivers();
        h.assertTrue(level.getBlockState(louverAbs).getValue(ThermalLouverBlock.OPENING) == 50,
                "128 RPM shaft driver must open louver to 50%, got "
                        + level.getBlockState(louverAbs).getValue(ThermalLouverBlock.OPENING));
        h.assertTrue(louver.hadExternalDriver(), "active shaft driver must set hadExternalDriver");
        louver.setSpeed(0.0f);
        louver.updateOpeningFromDrivers();
        h.assertTrue(level.getBlockState(louverAbs).getValue(ThermalLouverBlock.OPENING) == 0,
                "shaft driver dropping to 0 must close louver to 0%");
        h.assertTrue(!louver.hadExternalDriver(), "shaft driver removal must clear hadExternalDriver");

        // Manual nudge after driver cleared holds again.
        level.getBlockState(louverAbs).useWithoutItem(level, player, hit);
        h.assertTrue(level.getBlockState(louverAbs).getValue(ThermalLouverBlock.OPENING) == 10,
                "manual nudge after driver removal must open louver to 10%");
        louver.updateOpeningFromDrivers();
        h.assertTrue(level.getBlockState(louverAbs).getValue(ThermalLouverBlock.OPENING) == 10,
                "manual-only opening must hold again once hadExternalDriver is cleared");
        cleanup(mgr);
        h.succeed();
    }

    // ------------------------------------------------------------------
    // Upstream cooling below band threshold halts processing (no free progress)
    // ------------------------------------------------------------------

    @GameTest(templateNamespace = SpaceIndustryMod.MOD_ID, template = TEMPLATE)
    public static void upstreamCoolingBelowThresholdHaltsHotAirProcessing(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        buildHotRoom(h);
        placeLouver(h, louverRel(), Direction.EAST, 100);
        RoomWorldManager mgr = RoomWorldManager.get(level);
        scanHotRoom(h);
        BlockPos anchorAbs = h.absolutePos(roomAnchorRel());
        setRoomTemp(mgr, anchorAbs, 55.0);

        EncasedFanBlockEntity fan = placeFanAfterScan(h, fanRel(), Direction.EAST, 256.0f);
        BlockPos itemAbs = h.absolutePos(downstreamRel());
        ItemEntity item = spawnItem(level, itemAbs, new ItemStack(Items.WHEAT, 4),
                HotAirFanProcessingType.DRYING_ID, 25);

        double productionBefore = mgr.savedData().productionHeat();
        simulateHoldTemp(level, mgr, anchorAbs, 55.0, 8, fan);
        h.assertTrue(mgr.savedData().productionHeat() > productionBefore,
                "hot 55 C stream must absorb heat before cooling");
        int timeAfterHot = itemProcessingTime(item);
        h.assertTrue(item.getItem().is(Items.WHEAT) && timeAfterHot < 25 && timeAfterHot >= 5,
                "wheat must advance but not complete during 8 hot ticks, got " + timeAfterHot);

        // Cool the upstream room below the 45 C drying floor.
        setRoomTemp(mgr, anchorAbs, 44.0);
        double productionAfterCool = mgr.savedData().productionHeat();
        for (int i = 0; i < 25; i++) {
            simulateHoldTemp(level, mgr, anchorAbs, 44.0, 1, fan);
            int t = itemProcessingTime(item);
            h.assertTrue(t >= 5,
                    "below-band stream must clamp processingTime >= 5, got " + t + " at cooled tick " + i);
            h.assertTrue(item.getItem().is(Items.WHEAT) && item.getItem().getCount() == 4,
                    "cooled upstream room must halt hot-air processing at tick " + i);
            h.assertTrue(AirCurrent.getFlowLimit(level, h.absolutePos(fanRel()), 20.0f, Direction.EAST)
                            > 0.0f, "open louver still passes air even when room is cold");
        }
        h.assertTrue(mgr.savedData().productionHeat() == productionAfterCool,
                "cooled upstream room must stop fan heat deduction");
        h.assertTrue(mgr.roomAt(anchorAbs).lastTempC < 45.0,
                "upstream room must be below the 45 C band floor");
        h.assertTrue(FanProcessingType.getAt(level, h.absolutePos(louverRel())) == null,
                "louver bordering below-band room must not classify as hot-air type");

        // Fresh partially progressed item below the band must be clamped >=5, never completes free.
        ItemEntity clamped = spawnItem(level, itemAbs, new ItemStack(Items.WHEAT, 4),
                HotAirFanProcessingType.DRYING_ID, 5);
        for (int i = 0; i < 10; i++) {
            simulateHoldTemp(level, mgr, anchorAbs, 44.0, 1, fan);
            int t = itemProcessingTime(clamped);
            h.assertTrue(t >= 5, "fresh below-band item must be clamped >= 5 ticks, got " + t);
            h.assertTrue(clamped.getItem().is(Items.WHEAT),
                    "below-band item must never complete hot-air processing for free");
        }
        clamped.discard();
        cleanup(mgr);
        h.succeed();
    }

    // ------------------------------------------------------------------
    // Two competing fans share one room's heat pool deterministically
    // ------------------------------------------------------------------

    @GameTest(templateNamespace = SpaceIndustryMod.MOD_ID, template = TEMPLATE)
    public static void competingFansShareRoomHeatPoolFairlyWithoutDoubleSpending(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        buildHotRoom(h);
        // Two louvers on different walls of the same 5x3x5 room.
        BlockPos louverA = rel(OX + 6, OY + 2, OZ + 2); // east wall (7,3,3)
        BlockPos louverB = rel(OX + 2, OY + 2, OZ + 6); // south wall (3,3,7)
        placeLouver(h, louverA, Direction.EAST, 100);
        placeLouver(h, louverB, Direction.SOUTH, 100);
        RoomWorldManager mgr = RoomWorldManager.get(level);
        scanHotRoom(h);
        BlockPos anchorAbs = h.absolutePos(roomAnchorRel());
        double startTemp = 75.1; // kiln band just above 75 C floor to force pool clamping
        setRoomTemp(mgr, anchorAbs, startTemp);

        // Fans placed with one air gap between fan and louver (k = 2).
        EncasedFanBlockEntity fanA = placeFanAfterScan(
                h, rel(OX + 4, OY + 2, OZ + 2), Direction.EAST, 256.0f);
        EncasedFanBlockEntity fanB = placeFanAfterScan(
                h, rel(OX + 2, OY + 2, OZ + 4), Direction.SOUTH, 256.0f);

        ItemEntity itemA = spawnItem(level, h.absolutePos(rel(OX + 9, OY + 2, OZ + 2)),
                new ItemStack(Items.RAW_IRON, 1), HotAirFanProcessingType.KILN_ID, 30);
        ItemEntity itemB = spawnItem(level, h.absolutePos(rel(OX + 2, OY + 2, OZ + 9)),
                new ItemStack(Items.RAW_IRON, 1), HotAirFanProcessingType.KILN_ID, 30);

        // Install adapter hook and rebuild both air currents so segments are KILN_HOT_AIR.
        ThermalAirCurrentAdapter.tickLevel(level);
        fanA.tick();
        fanB.tick();
        h.assertTrue(fanA.getAirCurrent().getTypeAt(4.5f) == HotAirFanProcessingType.KILN_HOT_AIR.get(),
                "fan A stream must be KILN_HOT_AIR at 75.1 C");
        h.assertTrue(fanB.getAirCurrent().getTypeAt(4.5f) == HotAirFanProcessingType.KILN_HOT_AIR.get(),
                "fan B stream must be KILN_HOT_AIR at 75.1 C");
        int baseTimeA = itemProcessingTime(itemA);
        int baseTimeB = itemProcessingTime(itemB);
        h.assertTrue(baseTimeA == baseTimeB && baseTimeA >= 5,
                "both raw iron targets must start with identical Time, got " + baseTimeA + "/" + baseTimeB);

        double productionBefore = mgr.savedData().productionHeat();
        double floor = HotAirFanProcessingType.KILN_FLOOR_C;
        double cap = mgr.roomAt(anchorAbs).scan.effectiveHeatCapacityU(mgr.params());
        double availableBudget = Math.max(0.0, (startTemp - floor) * cap);
        h.assertTrue(availableBudget > 0.0, "test requires a positive above-floor heat budget");

        // One authoritative thermal step: both fans propose equal heat; room pool clamps both.
        mgr.stepThermalNetwork(0.25);
        double productionDelta = mgr.savedData().productionHeat() - productionBefore;
        h.assertTrue(productionDelta > 0.0, "competing fans must absorb some room heat");
        h.assertTrue(productionDelta <= availableBudget + 1e-6,
                "total heat deducted by both fans must not exceed room available budget, deducted="
                        + productionDelta + " budget=" + availableBudget);
        h.assertTrue(productionDelta >= availableBudget - 1e-6,
                "with two competing 60 U/s kiln targets and ~9 U budget, the clamped pool must be fully "
                        + "allocated, deducted=" + productionDelta + " budget=" + availableBudget);

        // Restore the room temperature to keep the band valid while applying the single committed grant,
        // then tick Pre/adapter + fans only (no new thermal step, so heat deduction cannot grow).
        setRoomTemp(mgr, anchorAbs, startTemp);
        for (int i = 0; i < 10; i++) {
            ThermalAirCurrentAdapter.tickLevel(level);
            fanA.tick();
            fanB.tick();
            int tA = itemProcessingTime(itemA);
            int tB = itemProcessingTime(itemB);
            h.assertTrue(tA >= 5 && tB >= 5,
                    "competing stream items must stay >=5 until completion, got " + tA + "/" + tB);
            h.assertTrue(tA == tB,
                    "two competing fans on one room must share accepted heat fairly (equal progress), got "
                            + tA + " vs " + tB + " at tick " + i);
        }
        h.assertTrue(itemProcessingTime(itemA) < baseTimeA
                        && itemProcessingTime(itemB) < baseTimeB,
                "granted heat fraction must advance both competing targets, base=" + baseTimeA
                        + " now=" + itemProcessingTime(itemA) + "/" + itemProcessingTime(itemB));
        h.assertTrue(mgr.savedData().productionHeat() - productionBefore <= availableBudget + 1e-6,
                "repeated adapter/fan ticks without a thermal step must not double-spend room heat");
        cleanup(mgr);
        h.succeed();
    }

    // ------------------------------------------------------------------
    // Conductive plate port: adjacent passable air cell carries hot-air band
    // ------------------------------------------------------------------

    @GameTest(templateNamespace = SpaceIndustryMod.MOD_ID, template = TEMPLATE)
    public static void conductivePlateAdjacentAirCellAndFanStreamUseHotAirBand(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        buildHotRoom(h);
        // Replace the east wall louver position with a conductive plate.
        BlockPos plateRel = louverRel();
        h.setBlock(plateRel, ModBlocks.CONDUCTIVE_PLATE.get().defaultBlockState());
        RoomWorldManager mgr = RoomWorldManager.get(level);
        scanHotRoom(h);
        BlockPos anchorAbs = h.absolutePos(roomAnchorRel());
        setRoomTemp(mgr, anchorAbs, 55.0);

        BlockPos plateAbs = h.absolutePos(plateRel);
        BlockPos airCellAbs = plateAbs.east();
        h.assertTrue(level.getBlockState(airCellAbs).isAir(), "air cell east of plate must be air");
        FanProcessingType drying = HotAirFanProcessingType.DRYING_HOT_AIR.get();
        FanProcessingType kiln = HotAirFanProcessingType.KILN_HOT_AIR.get();
        h.assertTrue(drying.isValidAt(level, airCellAbs),
                "passable air cell adjacent to hot plate bordering 55 C CLOSED room must be valid drying hot air");
        h.assertTrue(!kiln.isValidAt(level, airCellAbs),
                "55 C plate-adjacent air cell must not be KILN_HOT_AIR");

        setRoomTemp(mgr, anchorAbs, 44.0);
        h.assertTrue(!drying.isValidAt(level, airCellAbs),
                "below-band plate-adjacent air cell must not be valid hot air");
        mgr.roomAt(anchorAbs).frozen = true;
        setRoomTemp(mgr, anchorAbs, 55.0);
        h.assertTrue(!drying.isValidAt(level, airCellAbs),
                "frozen room plate-adjacent air cell must not be valid hot air");
        mgr.roomAt(anchorAbs).frozen = false;
        setRoomTemp(mgr, anchorAbs, 55.0);
        h.assertTrue(drying.isValidAt(level, airCellAbs),
                "active 55 C plate-adjacent air cell must be valid again");

        // Cache an empty search first, then install a north-facing fan with normal block updates.
        ThermalAirCurrentAdapter.tickLevel(level);
        BlockPos fanAbs = h.absolutePos(rel(OX + 7, OY + 2, OZ + 5));
        BlockPos motorAbs = fanAbs.south();
        level.setBlockAndUpdate(motorAbs, AllBlocks.CREATIVE_MOTOR.getDefaultState()
                .setValue(CreativeMotorBlock.FACING, Direction.NORTH));
        level.setBlockAndUpdate(fanAbs, AllBlocks.ENCASED_FAN.getDefaultState()
                .setValue(EncasedFanBlock.FACING, Direction.NORTH));
        CreativeMotorBlockEntity motor = (CreativeMotorBlockEntity) level.getBlockEntity(motorAbs);
        EncasedFanBlockEntity fan = (EncasedFanBlockEntity) level.getBlockEntity(fanAbs);
        motor.generatedSpeed.setValue(256);
        motor.updateGeneratedRotation();
        fan.getAirCurrent().rebuild();
        h.assertTrue(fan.getSpeed() < 0 && fan.getAirCurrent().pushing,
                "north-facing fan must push at a negative axis speed");
        BlockPos itemAbs = h.absolutePos(rel(OX + 7, OY + 2, OZ + 1));
        ItemEntity item = spawnItem(level, itemAbs, new ItemStack(Items.WHEAT, 4),
                HotAirFanProcessingType.DRYING_ID, 20);
        double productionBefore = mgr.savedData().productionHeat();
        simulateHoldTemp(level, mgr, anchorAbs, 55.0, 30, fan);
        h.assertTrue(fan.getAirCurrent().getTypeAt(1.5f) == drying,
                "plate-adjacent air cell segment must carry DRYING_HOT_AIR, got "
                        + fan.getAirCurrent().getTypeAt(1.5f));
        h.assertTrue(item.getItem().is(ModItems.BIOMASS_BRIQUETTE.get())
                        && item.getItem().getCount() == 1,
                "wheat in fan stream heated by conductive plate port must dry, got " + item.getItem());
        h.assertTrue(mgr.savedData().productionHeat() > productionBefore,
                "conductive plate hot-air stream must deduct real room heat");
        cleanup(mgr);
        h.succeed();
    }

    // ------------------------------------------------------------------
    // Vanilla Create splashing/smoking remain untouched
    // ------------------------------------------------------------------

    @GameTest(templateNamespace = SpaceIndustryMod.MOD_ID, template = TEMPLATE)
    public static void vanillaSplashingAndSmokingRemainUnaffected(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        RoomWorldManager mgr = RoomWorldManager.get(level);
        mgr.loadFromSavedData(new SpaceIndustrySavedData());
        FanProcessingType drying = HotAirFanProcessingType.DRYING_HOT_AIR.get();
        FanProcessingType kiln = HotAirFanProcessingType.KILN_HOT_AIR.get();

        // Priority ordering: KILN > DRYING, both strictly below every vanilla Create type.
        h.assertTrue(kiln.getPriority() == HotAirFanProcessingType.KILN_PRIORITY,
                "KILN_HOT_AIR priority must be " + HotAirFanProcessingType.KILN_PRIORITY);
        h.assertTrue(drying.getPriority() < kiln.getPriority(),
                "DRYING_HOT_AIR priority must be lower than KILN_HOT_AIR");
        h.assertTrue(kiln.getPriority() < AllFanProcessingTypes.BLASTING.getPriority()
                        && kiln.getPriority() < AllFanProcessingTypes.SMOKING.getPriority()
                        && kiln.getPriority() < AllFanProcessingTypes.HAUNTING.getPriority()
                        && kiln.getPriority() < AllFanProcessingTypes.SPLASHING.getPriority(),
                "both hot-air types must have strictly lower priority than vanilla BLASTING/SMOKING/HAUNTING/SPLASHING");

        // Water washing and campfire smoking cells stay classified as vanilla Create types.
        BlockPos waterRel = rel(2, 3, 3);
        h.setBlock(waterRel, Blocks.WATER);
        BlockPos waterAbs = h.absolutePos(waterRel);
        h.assertTrue(AllFanProcessingTypes.SPLASHING.isValidAt(level, waterAbs),
                "water cell must remain valid SPLASHING catalyst");
        h.assertTrue(!drying.isValidAt(level, waterAbs) && !kiln.isValidAt(level, waterAbs),
                "hot-air types must immediately reject cells where vanilla Create processing is valid");
        h.assertTrue(FanProcessingType.getAt(level, waterAbs) == AllFanProcessingTypes.SPLASHING,
                "FanProcessingType.getAt(water) must remain SPLASHING");

        BlockPos campfireRel = rel(7, 3, 3);
        h.setBlock(campfireRel, Blocks.CAMPFIRE.defaultBlockState().setValue(CampfireBlock.LIT, true));
        BlockPos campfireAbs = h.absolutePos(campfireRel);
        h.assertTrue(AllFanProcessingTypes.SMOKING.isValidAt(level, campfireAbs),
                "lit campfire cell must remain valid SMOKING catalyst");
        h.assertTrue(!drying.isValidAt(level, campfireAbs) && !kiln.isValidAt(level, campfireAbs),
                "hot-air types must reject campfire smoking cells");
        h.assertTrue(FanProcessingType.getAt(level, campfireAbs) == AllFanProcessingTypes.SMOKING,
                "FanProcessingType.getAt(campfire) must remain SMOKING");

        // Live fixture: vanilla fan washing over water still process a sand item.
        EncasedFanBlockEntity washFan = placeFanAfterScan(h, rel(2, 3, 2), Direction.SOUTH, 256.0f);
        BlockPos sandAbs = h.absolutePos(rel(2, 3, 5));
        ItemEntity sand = spawnItem(level, sandAbs, new ItemStack(Items.SAND, 1),
                "create:splashing", 1);
        // Live fixture: vanilla fan smoking over campfire still cooks beef.
        EncasedFanBlockEntity smokeFan = placeFanAfterScan(h, rel(7, 3, 2), Direction.SOUTH, 256.0f);
        BlockPos beefAbs = h.absolutePos(rel(7, 3, 5));
        ItemEntity beef = spawnItem(level, beefAbs, new ItemStack(Items.BEEF, 1),
                "create:smoking", 1);

        for (int i = 0; i < 4; i++) {
            washFan.blockInFrontChanged();
            washFan.tick();
            smokeFan.blockInFrontChanged();
            smokeFan.tick();
        }
        h.assertTrue(washFan.getAirCurrent().getTypeAt(1.5f) == AllFanProcessingTypes.SPLASHING,
                "fan stream over water must stay SPLASHING, got "
                        + washFan.getAirCurrent().getTypeAt(1.5f));
        h.assertTrue(smokeFan.getAirCurrent().getTypeAt(1.5f) == AllFanProcessingTypes.SMOKING,
                "fan stream over campfire must stay SMOKING, got "
                        + smokeFan.getAirCurrent().getTypeAt(1.5f));
        h.assertTrue(sand.isRemoved() || !sand.getItem().is(Items.SAND),
                "vanilla SPLASHING processing must still consume/convert sand, got " + sand.getItem());
        h.assertTrue(beef.getItem().is(Items.COOKED_BEEF),
                "vanilla SMOKING processing must still cook beef, got " + beef.getItem());

        // Particle hooks are server-safe and use only vanilla particle types.
        drying.spawnProcessingParticles(level, Vec3.atCenterOf(waterAbs));
        kiln.spawnProcessingParticles(level, Vec3.atCenterOf(campfireAbs));
        int[] color = {-1};
        float[] alpha = {0.0f};
        int[] extra = {0};
        FanProcessingType.AirFlowParticleAccess access = new FanProcessingType.AirFlowParticleAccess() {
            @Override
            public void setColor(int rgb) {
                color[0] = rgb;
            }

            @Override
            public void setAlpha(float a) {
                alpha[0] = a;
            }

            @Override
            public void spawnExtraParticle(ParticleOptions particle, float speed) {
                extra[0]++;
            }
        };
        drying.morphAirFlow(access, RandomSource.create(1L));
        h.assertTrue(color[0] != -1 && alpha[0] > 0.0f,
                "DRYING morphAirFlow must configure a warm vanilla airflow particle color/alpha");
        kiln.morphAirFlow(access, RandomSource.create(2L));
        h.assertTrue(color[0] != -1 && alpha[0] > 0.0f,
                "KILN morphAirFlow must configure a hot vanilla airflow particle color/alpha");
        cleanup(RoomWorldManager.get(level));
        h.succeed();
    }

    // ------------------------------------------------------------------
    // T6-2: DirectGrille / OpenSharedDoor edges carry explicit requiredChunks
    // ------------------------------------------------------------------

    @GameTest(templateNamespace = SpaceIndustryMod.MOD_ID, template = TEMPLATE)
    public static void directGrilleAndOpenSharedDoorEdgesPopulateRequiredChunks(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        // Double room: shell x=0..12, y=0..4, z=0..6; west interior x=1..5,
        // east interior x=7..11, y=1..3, z=1..5; shared wall x=6.
        for (int x = 0; x <= 12; x++) {
            for (int y = 0; y <= 4; y++) {
                for (int z = 0; z <= 6; z++) {
                    boolean shell = (x == 0 || x == 12 || x == 6 || y == 0 || y == 4 || z == 0 || z == 6);
                    h.setBlock(rel(x, y, z), shell ? Blocks.BRICKS : Blocks.AIR);
                }
            }
        }
        BlockPos louverRel = rel(6, 2, 3);
        placeLouver(h, louverRel, Direction.EAST, 40);
        BlockPos doorLowerRel = rel(6, 1, 4);
        BlockState doorLower = Blocks.OAK_DOOR.defaultBlockState()
                .setValue(DoorBlock.FACING, Direction.EAST)
                .setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER)
                .setValue(DoorBlock.OPEN, true);
        h.setBlock(doorLowerRel, doorLower);
        h.setBlock(doorLowerRel.above(), doorLower.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER));

        BlockPos westAnchorAbs = h.absolutePos(rel(2, 1, 2));
        BlockPos eastAnchorAbs = h.absolutePos(rel(9, 1, 2));
        RoomWorldManager mgr = RoomWorldManager.get(level);
        mgr.loadFromSavedData(new SpaceIndustrySavedData());
        mgr.forceRescan(List.of(westAnchorAbs, eastAnchorAbs));
        RoomWorldManager.RuntimeRoom west = mgr.roomAt(westAnchorAbs);
        RoomWorldManager.RuntimeRoom east = mgr.roomAt(eastAnchorAbs);
        h.assertTrue(west != null && west.status == RoomStatus.CLOSED && west.voxels.size() == 75,
                "west room must be CLOSED with 75 voxels");
        h.assertTrue(east != null && east.status == RoomStatus.CLOSED && east.voxels.size() == 75,
                "east room must be CLOSED with 75 voxels");

        int directGrilles = 0;
        int sharedDoors = 0;
        for (ThermalEdge edge : mgr.authoritativeEdges()) {
            if (edge instanceof ThermalEdge.DirectGrille) {
                directGrilles++;
            } else if (edge instanceof ThermalEdge.OpenSharedDoor) {
                sharedDoors++;
            }
        }
        h.assertTrue(directGrilles == 1, "expected one DirectGrille edge, got " + directGrilles);
        h.assertTrue(sharedDoors == 1, "expected one OpenSharedDoor edge, got " + sharedDoors);

        BlockPos louverAbs = h.absolutePos(louverRel);
        BlockPos doorLowerAbs = h.absolutePos(doorLowerRel);

        VoxelPos grilleVoxel = NeoForgeWorldView.toVoxelPos(louverAbs);
        Set<VoxelPos> grilleCells = Set.of(
                grilleVoxel,
                new VoxelPos(grilleVoxel.x() - 1, grilleVoxel.y(), grilleVoxel.z()),
                new VoxelPos(grilleVoxel.x() + 1, grilleVoxel.y(), grilleVoxel.z()));
        Set<Long> expectedGrilleChunks = SteamLoopRuntime.requiredChunksFor(grilleCells);
        Set<Long> actualGrilleChunks = mgr.edgeRequiredChunksAt(louverAbs);
        h.assertTrue(!actualGrilleChunks.isEmpty(),
                "DirectGrille EdgeRecord requiredChunks must be populated, got empty");
        h.assertTrue(actualGrilleChunks.equals(expectedGrilleChunks),
                "DirectGrille requiredChunks must cover grille + bordering room cells, expected "
                        + expectedGrilleChunks + " got " + actualGrilleChunks);
        VoxelPos louverWestNeighbour = new VoxelPos(
                grilleVoxel.x() - 1, grilleVoxel.y(), grilleVoxel.z());
        VoxelPos louverEastNeighbour = new VoxelPos(
                grilleVoxel.x() + 1, grilleVoxel.y(), grilleVoxel.z());
        h.assertTrue(actualGrilleChunks.contains(SteamLoopRuntime.chunkKey(
                        grilleVoxel.chunkX(), grilleVoxel.chunkZ()))
                        && actualGrilleChunks.contains(SteamLoopRuntime.chunkKey(
                        louverWestNeighbour.chunkX(), louverWestNeighbour.chunkZ()))
                        && actualGrilleChunks.contains(SteamLoopRuntime.chunkKey(
                        louverEastNeighbour.chunkX(), louverEastNeighbour.chunkZ())),
                "DirectGrille requiredChunks must include grille and both bordering room cells chunks");

        VoxelPos doorLowerVoxel = NeoForgeWorldView.toVoxelPos(doorLowerAbs);
        VoxelPos doorUpperVoxel = new VoxelPos(doorLowerVoxel.x(), doorLowerVoxel.y() + 1, doorLowerVoxel.z());
        Set<VoxelPos> doorCells = Set.of(
                doorLowerVoxel, doorUpperVoxel,
                new VoxelPos(doorLowerVoxel.x() - 1, doorLowerVoxel.y(), doorLowerVoxel.z()),
                new VoxelPos(doorLowerVoxel.x() + 1, doorLowerVoxel.y(), doorLowerVoxel.z()),
                new VoxelPos(doorUpperVoxel.x() - 1, doorUpperVoxel.y(), doorUpperVoxel.z()),
                new VoxelPos(doorUpperVoxel.x() + 1, doorUpperVoxel.y(), doorUpperVoxel.z()));
        Set<Long> expectedDoorChunks = SteamLoopRuntime.requiredChunksFor(doorCells);
        Set<Long> actualDoorChunks = mgr.edgeRequiredChunksAt(doorLowerAbs);
        h.assertTrue(!actualDoorChunks.isEmpty(),
                "OpenSharedDoor EdgeRecord requiredChunks must be populated, got empty");
        h.assertTrue(actualDoorChunks.equals(expectedDoorChunks),
                "OpenSharedDoor requiredChunks must cover door cells + bordering room cells, expected "
                        + expectedDoorChunks + " got " + actualDoorChunks);
        VoxelPos doorWestLower = new VoxelPos(
                doorLowerVoxel.x() - 1, doorLowerVoxel.y(), doorLowerVoxel.z());
        VoxelPos doorEastLower = new VoxelPos(
                doorLowerVoxel.x() + 1, doorLowerVoxel.y(), doorLowerVoxel.z());
        h.assertTrue(actualDoorChunks.contains(SteamLoopRuntime.chunkKey(
                        doorLowerVoxel.chunkX(), doorLowerVoxel.chunkZ()))
                        && actualDoorChunks.contains(SteamLoopRuntime.chunkKey(
                        doorWestLower.chunkX(), doorWestLower.chunkZ()))
                        && actualDoorChunks.contains(SteamLoopRuntime.chunkKey(
                        doorEastLower.chunkX(), doorEastLower.chunkZ())),
                "OpenSharedDoor requiredChunks must include door and bordering room cells chunks");

        cleanup(mgr);
        h.succeed();
    }

    // ------------------------------------------------------------------
    // Live server-tick path: LevelTickEvent.Pre listener registration
    // ------------------------------------------------------------------

    @GameTest(batch = "fan_live", templateNamespace = SpaceIndustryMod.MOD_ID, template = TEMPLATE, timeoutTicks = 300)
    public static void liveServerTicksDriveHotAirDryingThroughRegisteredListener(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        buildHotRoom(h);
        placeLouver(h, louverRel(), Direction.EAST, 100);
        RoomWorldManager mgr = RoomWorldManager.get(level);
        RoomWorldManager.RuntimeRoom room = scanHotRoom(h);
        BlockPos anchorAbs = h.absolutePos(roomAnchorRel());
        setRoomTemp(mgr, anchorAbs, 55.0);

        EncasedFanBlockEntity fan = placeFanAfterScan(h, fanRel(), Direction.EAST, 256.0f);
        BlockPos itemAbs = h.absolutePos(downstreamRel());
        ItemEntity item = spawnItem(level, itemAbs, new ItemStack(Items.WHEAT, 4),
                HotAirFanProcessingType.DRYING_ID, 12);
        double productionBefore = mgr.savedData().productionHeat();

        h.succeedWhen(() -> {
            h.assertTrue(item.isRemoved() || (item.getItem().is(ModItems.BIOMASS_BRIQUETTE.get())
                            && item.getItem().getCount() == 1),
                    "live server ticks must dry 4 wheat into 1 biomass briquette, got " + item.getItem()
                            + " time=" + itemProcessingTime(item)
                            + " type=" + itemProcessingType(item)
                            + " speed=" + fan.getSpeed()
                            + " maxDist=" + fan.getAirCurrent().maxDistance
                            + " dir=" + fan.getAirCurrent().direction
                            + " room=" + (mgr.roomAt(anchorAbs) == null ? "null"
                                    : mgr.roomAt(anchorAbs).status + "/" + mgr.roomAt(anchorAbs).frozen
                                    + "/" + mgr.roomAt(anchorAbs).lastTempC)
                            + " prodDelta=" + (mgr.savedData().productionHeat() - productionBefore));
            h.assertTrue(mgr.savedData().productionHeat() > productionBefore,
                    "live server ticks must deduct room heat through the registered Pre listener");
        });
    }

    private static String affectedHandlerSummary(EncasedFanBlockEntity fan) {
        try {
            java.lang.reflect.Field field = AirCurrent.class.getDeclaredField("affectedItemHandlers");
            field.setAccessible(true);
            Object value = field.get(fan.getAirCurrent());
            if (value instanceof List<?> list) {
                return list.size() + ":" + list;
            }
            return String.valueOf(value);
        } catch (Throwable t) {
            return "ERR:" + t;
        }
    }

}
