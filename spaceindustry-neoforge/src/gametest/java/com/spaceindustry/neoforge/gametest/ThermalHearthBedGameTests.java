package com.spaceindustry.neoforge.gametest;

import com.spaceindustry.core.config.SimParams;
import com.spaceindustry.core.spatial.RoomStatus;
import com.spaceindustry.core.world.CellKind;
import com.spaceindustry.core.world.DeviceRole;
import com.spaceindustry.core.world.VoxelPos;
import com.spaceindustry.neoforge.SpaceIndustryMod;
import com.spaceindustry.neoforge.block.components.ComponentLifecycle;
import com.spaceindustry.neoforge.block.components.FireboxGrateBlockEntity;
import com.spaceindustry.neoforge.block.components.PressureReliefValveBlockEntity;
import com.spaceindustry.neoforge.block.components.ThermalHearthBedBlockEntity;
import com.spaceindustry.neoforge.event.RoomEventHandlers;
import com.spaceindustry.neoforge.network.ClientVisualSyncHandler;
import com.spaceindustry.neoforge.network.RoomVisualSyncPayload;
import com.spaceindustry.neoforge.network.VisualSyncFilter;
import com.spaceindustry.neoforge.registry.ModBlocks;
import com.spaceindustry.neoforge.registry.ModItems;
import com.spaceindustry.neoforge.state.RoomWorldManager;
import com.spaceindustry.neoforge.state.SpaceIndustrySavedData;
import com.spaceindustry.neoforge.state.SteamLoopRuntime;
import com.spaceindustry.neoforge.world.NeoForgeWorldView;
import com.simibubi.create.api.equipment.goggles.IHaveGoggleInformation;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.IItemHandlerModifiable;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@GameTestHolder(SpaceIndustryMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class ThermalHearthBedGameTests {
    private ThermalHearthBedGameTests() {
    }

    private static final String TEMPLATE = "empty_16x10x16";

    // ------------------------------------------------------------------
    // Shared fixtures
    // ------------------------------------------------------------------

    private static BlockPos rel(int ox, int oy, int oz, int x, int y, int z) {
        return new BlockPos(ox + x, oy + y, oz + z);
    }

    /**
     * Two sealed 100-voxel rooms sharing a brick wall at local x=6.
     * West interior x=1..5, east interior x=7..11, y=1..4, z=1..5.
     */
    private static void buildDoubleRoom(GameTestHelper h, int ox, int oy, int oz) {
        for (int x = 0; x <= 12; x++) {
            for (int y = 0; y <= 5; y++) {
                for (int z = 0; z <= 6; z++) {
                    boolean shell = (x == 0 || x == 12 || x == 6 || y == 0 || y == 5 || z == 0 || z == 6);
                    h.setBlock(new BlockPos(ox + x, oy + y, oz + z), shell ? Blocks.BRICKS : Blocks.AIR);
                }
            }
        }
    }

    /**
     * One sealed 5x3x5 interior room (75 voxels) inside a 7x5x7 brick shell.
     */
    private static void buildSingleRoom(GameTestHelper h, int ox, int oy, int oz) {
        for (int x = 0; x <= 6; x++) {
            for (int y = 0; y <= 4; y++) {
                for (int z = 0; z <= 6; z++) {
                    boolean shell = (x == 0 || x == 6 || y == 0 || y == 4 || z == 0 || z == 6);
                    h.setBlock(new BlockPos(ox + x, oy + y, oz + z), shell ? Blocks.BRICKS : Blocks.AIR);
                }
            }
        }
    }

    private static void placeTwinRoomLoop(GameTestHelper h, int ox, int oy, int oz) {
        h.setBlock(rel(ox, oy, oz, 6, 2, 3), ModBlocks.EVAPORATOR_CASING.get().defaultBlockState());
        h.setBlock(rel(ox, oy, oz, 5, 2, 3), ModBlocks.STEAM_PISTON.get().defaultBlockState());
        h.setBlock(rel(ox, oy, oz, 5, 2, 4), ModBlocks.PRESSURE_RELIEF_VALVE.get().defaultBlockState());
        h.setBlock(rel(ox, oy, oz, 7, 2, 3), ModBlocks.CONDENSER_BANK.get().defaultBlockState());
    }

    private static RoomWorldManager.RuntimeRoom scanTwinRoom(GameTestHelper h, int ox, int oy, int oz) {
        ServerLevel level = h.getLevel();
        RoomWorldManager mgr = RoomWorldManager.get(level);
        mgr.loadFromSavedData(new SpaceIndustrySavedData());
        BlockPos westAnchor = h.absolutePos(rel(ox, oy, oz, 2, 1, 2));
        BlockPos eastAnchor = h.absolutePos(rel(ox, oy, oz, 9, 1, 2));
        mgr.forceRescan(List.of(westAnchor, eastAnchor));
        RoomWorldManager.RuntimeRoom west = mgr.roomAt(westAnchor);
        RoomWorldManager.RuntimeRoom east = mgr.roomAt(eastAnchor);
        h.assertTrue(west != null && west.status == RoomStatus.CLOSED && west.voxels.size() == 100,
                "west room must be CLOSED with 100 voxels, got "
                        + (west == null ? "null" : west.status + "/" + west.voxels.size()));
        h.assertTrue(east != null && east.status == RoomStatus.CLOSED && east.voxels.size() == 100,
                "east room must be CLOSED with 100 voxels, got "
                        + (east == null ? "null" : east.status + "/" + east.voxels.size()));
        return west;
    }

    private static RoomWorldManager.RuntimeRoom scanSingleRoom(GameTestHelper h, BlockPos anchorAbs) {
        RoomWorldManager mgr = RoomWorldManager.get(h.getLevel());
        mgr.loadFromSavedData(new SpaceIndustrySavedData());
        mgr.forceRescan(List.of(anchorAbs));
        RoomWorldManager.RuntimeRoom room = mgr.roomAt(anchorAbs);
        h.assertTrue(room != null && room.status == RoomStatus.CLOSED && !room.frozen,
                "single room must be CLOSED and active, got "
                        + (room == null ? "null" : room.status + "/" + room.frozen));
        return room;
    }

    private static void setRoomTemp(RoomWorldManager mgr, BlockPos anchorAbs, double tempC) {
        RoomWorldManager.RuntimeRoom room = mgr.roomAt(anchorAbs);
        SimParams params = mgr.params();
        room.storedHeatU = room.scan.effectiveHeatCapacityU(params) * (tempC - params.ambientTempC());
        room.lastTempC = tempC;
    }

    private static void resetTwinRooms(RoomWorldManager mgr, BlockPos westAnchor, BlockPos eastAnchor,
                                       double westTempC, double eastTempC) {
        setRoomTemp(mgr, westAnchor, westTempC);
        setRoomTemp(mgr, eastAnchor, eastTempC);
    }

    private static void resetLoopState(SteamLoopRuntime.ActiveLoop loop, double waterKg, double condKg,
                                       double highKg, double lowKg, double highU, double lowU) {
        loop.state().setWaterMassKg(waterKg);
        loop.state().setCondensateMassKg(condKg);
        loop.state().setHighSteamMassKg(highKg);
        loop.state().setLowSteamMassKg(lowKg);
        loop.state().setHighSteamInternalU(highU);
        loop.state().setLowSteamInternalU(lowU);
        loop.state().setPendingReturnKg(0.0);
    }

    private static Player mockSurvivalPlayer(GameTestHelper h) {
        Player player = h.makeMockPlayer(GameType.SURVIVAL);
        player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        player.setShiftKeyDown(false);
        return player;
    }

    private static BlockHitResult hitAt(BlockPos absPos) {
        return new BlockHitResult(Vec3.atCenterOf(absPos), Direction.UP, absPos, false);
    }

    private static int playerItemCount(Player player, Item item) {
        int total = 0;
        for (ItemStack stack : player.getInventory().items) {
            if (stack.is(item)) {
                total += stack.getCount();
            }
        }
        for (ItemStack stack : player.getInventory().offhand) {
            if (stack.is(item)) {
                total += stack.getCount();
            }
        }
        return total;
    }

    private static int droppedCount(ServerLevel level, BlockPos center, Item item) {
        int total = 0;
        AABB box = new AABB(center).inflate(2.0);
        for (ItemEntity entity : level.getEntitiesOfClass(ItemEntity.class, box)) {
            if (entity.getItem().is(item)) {
                total += entity.getItem().getCount();
            }
        }
        return total;
    }

    private static long readLongField(Object target, String name) {
        try {
            Field field = target.getClass().getDeclaredField(name);
            field.setAccessible(true);
            return field.getLong(target);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("failed to read field " + name, e);
        }
    }

    private static IItemHandler itemHandler(ServerLevel level, BlockPos absPos) {
        return level.getCapability(Capabilities.ItemHandler.BLOCK, absPos, Direction.UP);
    }

    private static RoomVisualSyncPayload findRoomPayload(
            List<RoomVisualSyncPayload> payloads, String roomId) {
        for (RoomVisualSyncPayload payload : payloads) {
            if (roomId.equals(payload.roomId())) {
                return payload;
            }
        }
        return null;
    }

    // ------------------------------------------------------------------
    // Registration, role, loot, capability, goggle
    // ------------------------------------------------------------------

    @GameTest(templateNamespace = SpaceIndustryMod.MOD_ID, template = TEMPLATE)
    public static void hearthBedRegisteredWithGoggleCapabilityLootAndInteriorRole(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        int ox = 1, oy = 1, oz = 2;
        buildSingleRoom(h, ox, oy, oz);
        BlockPos bedRel = rel(ox, oy, oz, 3, 1, 3);
        BlockPos bedAbs = h.absolutePos(bedRel);
        h.setBlock(bedRel, ModBlocks.THERMAL_HEARTH_BED.get().defaultBlockState());
        h.assertTrue(level.getBlockEntity(bedAbs) instanceof ThermalHearthBedBlockEntity,
                "expected ThermalHearthBedBlockEntity at " + bedAbs);
        ThermalHearthBedBlockEntity bed = (ThermalHearthBedBlockEntity) level.getBlockEntity(bedAbs);

        Block block = ModBlocks.THERMAL_HEARTH_BED.get();
        h.assertTrue(block instanceof IHaveGoggleInformation, "hearth bed block must implement IHaveGoggleInformation");
        h.assertTrue(block.asItem() != Items.AIR && ModItems.THERMAL_HEARTH_BED.get().asItem() == block.asItem(),
                "hearth bed must have a registered block item");
        h.assertTrue(bed instanceof IHaveGoggleInformation && bed instanceof ComponentLifecycle.Teardownable,
                "hearth bed BE must implement goggle info and Teardownable");

        IItemHandler handler = itemHandler(level, bedAbs);
        h.assertTrue(handler != null && handler.getSlots() == ThermalHearthBedBlockEntity.SLOT_COUNT,
                "hearth bed must register a 2-slot ItemHandler capability");
        h.assertTrue(handler.isItemValid(ThermalHearthBedBlockEntity.SLOT_INPUT, new ItemStack(Items.RAW_IRON)),
                "input slot must accept raw iron");
        h.assertTrue(handler.isItemValid(ThermalHearthBedBlockEntity.SLOT_INPUT, new ItemStack(Items.WHEAT)),
                "input slot must accept wheat");
        h.assertTrue(!handler.isItemValid(ThermalHearthBedBlockEntity.SLOT_INPUT, new ItemStack(Items.COAL)),
                "input slot must reject non-recipe items");
        h.assertTrue(!handler.isItemValid(ThermalHearthBedBlockEntity.SLOT_OUTPUT, new ItemStack(Items.IRON_INGOT)),
                "output slot must reject automation inserts");

        List<Component> tooltip = new ArrayList<>();
        h.assertTrue(bed.addToGoggleTooltip(tooltip, false) && !tooltip.isEmpty(),
                "hearth bed goggle tooltip must add at least one line");
        h.assertTrue(tooltip.stream().anyMatch(c -> c.getString().contains("1 原铁")
                        && c.getString().contains("4 小麦")),
                "goggle tooltip must document 1 raw iron -> 1 ingot and 4 wheat -> 1 briquette batches, got " + tooltip);

        List<ItemStack> drops = Block.getDrops(block.defaultBlockState(), level, bedAbs, null);
        h.assertTrue(drops.size() == 1 && drops.getFirst().is(block.asItem()),
                "hearth bed must have a loot-table self drop, got " + drops);

        NeoForgeWorldView view = new NeoForgeWorldView(level);
        VoxelPos bedVoxel = NeoForgeWorldView.toVoxelPos(bedAbs);
        h.assertTrue(view.getCellKind(bedVoxel) == CellKind.INTERIOR_DEVICE_OR_STORAGE,
                "thermal_hearth_bed must always be INTERIOR_DEVICE_OR_STORAGE, got " + view.getCellKind(bedVoxel));
        h.assertTrue(view.getDeviceRole(bedVoxel) == DeviceRole.THERMAL_HEARTH_BED,
                "thermal_hearth_bed device role must be THERMAL_HEARTH_BED, got " + view.getDeviceRole(bedVoxel));

        RoomWorldManager mgr = RoomWorldManager.get(level);
        RoomWorldManager.RuntimeRoom room = scanSingleRoom(h, h.absolutePos(rel(ox, oy, oz, 2, 1, 2)));
        h.assertTrue(room != null && room.voxels.contains(bedVoxel), "hearth bed cell must remain a room voxel");
        h.assertTrue(room != null && room.scan.hearthBedPositions().contains(bedVoxel),
                "RoomScanner must collect the hearth bed in scan.hearthBedPositions()");

        // Documented thermal curves: ore 62..70 ramp, 1.0x over 70..145, 0 at >=150;
        // legacy v0.4 core constants stay untouched.
        h.assertTrue(ThermalHearthBedBlockEntity.SMELT_CURVE.sample(62.0) == 0.0
                        && ThermalHearthBedBlockEntity.SMELT_CURVE.sample(70.0) == 1.0
                        && ThermalHearthBedBlockEntity.SMELT_CURVE.sample(108.0) == 1.0
                        && ThermalHearthBedBlockEntity.SMELT_CURVE.sample(138.0) == 1.0
                        && ThermalHearthBedBlockEntity.SMELT_CURVE.sample(145.0) == 1.0
                        && ThermalHearthBedBlockEntity.SMELT_CURVE.sample(150.0) == 0.0,
                "hearth bed smelt curve must ramp 62..70, plateau 70..145 and drop to 0 at >=150 C");
        SimParams params = SimParams.defaults();
        h.assertTrue(params.smelterOverheatOnC() == 96.0,
                "legacy SimParams.smelterOverheatOnC must stay 96.0");
        h.assertTrue(params.dryerCurve().sample(68.0) == 0.0 && params.dryerCurve().sample(50.0) > 0.0,
                "hearth bed drying must use params.dryerCurve() with scorch at >=68 C");
        mgr.loadFromSavedData(new SpaceIndustrySavedData());
        h.succeed();
    }

    // ------------------------------------------------------------------
    // Smelting + real room heat absorption
    // ------------------------------------------------------------------

    @GameTest(templateNamespace = SpaceIndustryMod.MOD_ID, template = TEMPLATE)
    public static void rawIronSmeltsViaItemHandlerInHotRoomAndAbsorbsHeat(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        int ox = 1, oy = 1, oz = 2;
        buildDoubleRoom(h, ox, oy, oz);
        BlockPos bedRel = rel(ox, oy, oz, 3, 1, 3);
        h.setBlock(bedRel, ModBlocks.THERMAL_HEARTH_BED.get().defaultBlockState());
        BlockPos bedAbs = h.absolutePos(bedRel);
        BlockPos westAnchorAbs = h.absolutePos(rel(ox, oy, oz, 2, 1, 2));
        BlockPos eastAnchorAbs = h.absolutePos(rel(ox, oy, oz, 9, 1, 2));
        RoomWorldManager mgr = RoomWorldManager.get(level);
        RoomWorldManager.RuntimeRoom west = scanTwinRoom(h, ox, oy, oz);
        RoomWorldManager.RuntimeRoom east = mgr.roomAt(eastAnchorAbs);
        h.assertTrue(west.scan.hearthBedPositions().contains(NeoForgeWorldView.toVoxelPos(bedAbs)),
                "scanned west room must include the hearth bed position");

        ThermalHearthBedBlockEntity bed = (ThermalHearthBedBlockEntity) level.getBlockEntity(bedAbs);
        h.assertTrue(bed != null, "hearth bed BE must exist");
        IItemHandler handler = itemHandler(level, bedAbs);
        ItemStack remainder = handler.insertItem(ThermalHearthBedBlockEntity.SLOT_INPUT,
                new ItemStack(Items.RAW_IRON, 1), false);
        h.assertTrue(remainder.isEmpty(), "raw iron insert via ItemHandler must succeed, remainder " + remainder);
        h.assertTrue(bed.getInputStack().is(Items.RAW_IRON) && bed.getInputStack().getCount() == 1,
                "input slot must hold 1 raw iron before processing");

        // Both rooms start identical at 120 C; only the west room hosts an active bed.
        resetTwinRooms(mgr, westAnchorAbs, eastAnchorAbs, 120.0, 120.0);
        double productionBefore = mgr.savedData().productionHeat();
        mgr.stepThermalNetwork(0.25);

        h.assertTrue(bed.isLocked(), "first committed step must lock the raw iron batch");
        h.assertTrue(bed.getInputStack().isEmpty(), "locked batch must consume the raw iron from the input slot");
        h.assertTrue(bed.isBatchLocked()
                        && bed.lockedMode() == ThermalHearthBedBlockEntity.ProcessMode.SMELT
                        && bed.lockedInputCount() == 1,
                "locked smelt batch must expose locked state for the client renderer");
        CompoundTag syncedTag = bed.getUpdateTag(level.registryAccess());
        h.assertTrue(syncedTag.getBoolean("Locked")
                        && "SMELT".equals(syncedTag.getString("LockedMode"))
                        && syncedTag.getInt("LockedInputCount") == 1,
                "getUpdateTag must serialize Locked/LockedMode/LockedInputCount for client rendering");
        h.assertTrue(bed.progress() > 0.0 && bed.progress() < 1.0,
                "first committed step must advance smelt progress, got " + bed.progress());
        h.assertTrue(!bed.isScorched(), "120 C room must not scorch the bed");
        double westStored = mgr.roomAt(westAnchorAbs).storedHeatU;
        double eastStored = mgr.roomAt(eastAnchorAbs).storedHeatU;
        h.assertTrue(eastStored - westStored > 10.0,
                "active hearth bed must absorb real room heat (cool west vs idle east), west="
                        + westStored + " east=" + eastStored);
        h.assertTrue(mgr.savedData().productionHeat() > productionBefore,
                "process heat absorbed by the hearth bed must be recorded in savedData.productionHeat");

        // Continue at 120 C until the single raw iron becomes one iron ingot (10 s at 60 U/s).
        for (int i = 0; i < 44; i++) {
            resetTwinRooms(mgr, westAnchorAbs, eastAnchorAbs, 120.0, 120.0);
            mgr.stepThermalNetwork(0.25);
        }
        h.assertTrue(bed.getOutputStack().is(Items.IRON_INGOT) && bed.getOutputStack().getCount() == 1,
                "1 raw iron must smelt into exactly 1 iron ingot in a 108-138 C room, got " + bed.getOutputStack());
        h.assertTrue(bed.getInputStack().isEmpty() && !bed.isLocked() && bed.progress() == 0.0,
                "completed smelt must clear the batch and reset progress");

        ItemStack extracted = handler.extractItem(ThermalHearthBedBlockEntity.SLOT_OUTPUT, 1, false);
        h.assertTrue(extracted.is(Items.IRON_INGOT) && extracted.getCount() == 1,
                "output slot must be extractable via ItemHandler, got " + extracted);
        h.assertTrue(bed.getOutputStack().isEmpty(), "output slot must be empty after extraction");
        mgr.loadFromSavedData(new SpaceIndustrySavedData());
        h.succeed();
    }

    // ------------------------------------------------------------------
    // Drying 4 wheat -> 1 biomass briquette in 38..62 C
    // ------------------------------------------------------------------

    @GameTest(templateNamespace = SpaceIndustryMod.MOD_ID, template = TEMPLATE)
    public static void wheatDriesInWarmRoomIntoBiomassBriquette(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        int ox = 1, oy = 1, oz = 2;
        buildSingleRoom(h, ox, oy, oz);
        BlockPos bedRel = rel(ox, oy, oz, 3, 1, 3);
        h.setBlock(bedRel, ModBlocks.THERMAL_HEARTH_BED.get().defaultBlockState());
        BlockPos bedAbs = h.absolutePos(bedRel);
        BlockPos anchorAbs = h.absolutePos(rel(ox, oy, oz, 2, 1, 2));
        RoomWorldManager mgr = RoomWorldManager.get(level);
        scanSingleRoom(h, anchorAbs);
        ThermalHearthBedBlockEntity bed = (ThermalHearthBedBlockEntity) level.getBlockEntity(bedAbs);
        h.assertTrue(bed != null, "hearth bed BE must exist");
        IItemHandler handler = itemHandler(level, bedAbs);

        // A single wheat is below the 4-wheat batch: it must wait without losing progress.
        ItemStack singleRemainder = handler.insertItem(ThermalHearthBedBlockEntity.SLOT_INPUT,
                new ItemStack(Items.WHEAT, 1), false);
        h.assertTrue(singleRemainder.isEmpty(), "single wheat insert must succeed");
        setRoomTemp(mgr, anchorAbs, 50.0);
        mgr.stepThermalNetwork(0.25);
        h.assertTrue(!bed.isLocked() && bed.progress() == 0.0 && bed.getInputStack().getCount() == 1,
                "1 wheat must not start a 4-wheat drying batch");
        h.assertTrue(bed.getOutputStack().isEmpty(), "no briquette before a full 4-wheat batch");

        ItemStack restRemainder = handler.insertItem(ThermalHearthBedBlockEntity.SLOT_INPUT,
                new ItemStack(Items.WHEAT, 3), false);
        h.assertTrue(restRemainder.isEmpty() && bed.getInputStack().getCount() == 4,
                "input slot must hold 4 wheat for one drying batch");

        for (int i = 0; i < 60; i++) {
            setRoomTemp(mgr, anchorAbs, 50.0);
            mgr.stepThermalNetwork(0.25);
        }
        h.assertTrue(bed.getOutputStack().is(ModItems.BIOMASS_BRIQUETTE.get())
                        && bed.getOutputStack().getCount() == 1,
                "4 wheat must dry into 1 biomass briquette in a 38-62 C room, got " + bed.getOutputStack());
        h.assertTrue(bed.getInputStack().isEmpty() && !bed.isLocked() && bed.progress() == 0.0,
                "completed dry batch must clear input and reset progress");
        mgr.loadFromSavedData(new SpaceIndustrySavedData());
        h.succeed();
    }

    // ------------------------------------------------------------------
    // Overheat / scorch hysteresis
    // ------------------------------------------------------------------

    @GameTest(templateNamespace = SpaceIndustryMod.MOD_ID, template = TEMPLATE)
    public static void overheatScorchesOreAt150CAndRecoversAt140C(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        int ox = 1, oy = 1, oz = 2;
        buildSingleRoom(h, ox, oy, oz);
        BlockPos bedRel = rel(ox, oy, oz, 3, 1, 3);
        h.setBlock(bedRel, ModBlocks.THERMAL_HEARTH_BED.get().defaultBlockState());
        BlockPos bedAbs = h.absolutePos(bedRel);
        BlockPos anchorAbs = h.absolutePos(rel(ox, oy, oz, 2, 1, 2));
        RoomWorldManager mgr = RoomWorldManager.get(level);
        scanSingleRoom(h, anchorAbs);
        ThermalHearthBedBlockEntity bed = (ThermalHearthBedBlockEntity) level.getBlockEntity(bedAbs);
        h.assertTrue(bed != null, "hearth bed BE must exist");
        IItemHandler handler = itemHandler(level, bedAbs);
        h.assertTrue(handler.insertItem(ThermalHearthBedBlockEntity.SLOT_INPUT,
                new ItemStack(Items.RAW_IRON, 1), false).isEmpty(), "raw iron insert must succeed");

        // >=150 C pauses progress, sets scorched, and does not consume input.
        setRoomTemp(mgr, anchorAbs, 160.0);
        mgr.stepThermalNetwork(0.25);
        h.assertTrue(bed.isScorched(), "ore bed at >=150 C must set scorched state");
        h.assertTrue(!bed.isLocked() && bed.progress() == 0.0,
                "overheated ore bed must pause without advancing progress");
        h.assertTrue(bed.getInputStack().is(Items.RAW_IRON) && bed.getInputStack().getCount() == 1,
                "scorched ore batch must keep raw iron unconsumed");

        // Hysteresis: 145 C is still above the 140 C recovery threshold.
        setRoomTemp(mgr, anchorAbs, 145.0);
        mgr.stepThermalNetwork(0.25);
        h.assertTrue(bed.isScorched() && bed.progress() == 0.0 && !bed.isLocked(),
                "scorched ore bed must stay paused above 140 C");
        h.assertTrue(bed.getInputStack().getCount() == 1, "paused bed must keep its raw iron");

        // <=140 C clears scorch and resumes processing on the next committed step.
        setRoomTemp(mgr, anchorAbs, 140.0);
        mgr.stepThermalNetwork(0.25);
        h.assertTrue(!bed.isScorched(), "<=140 C must clear ore scorch state");
        h.assertTrue(bed.isLocked() && bed.progress() > 0.0 && bed.getInputStack().isEmpty(),
                "recovered ore bed must resume and lock the batch");
        mgr.loadFromSavedData(new SpaceIndustrySavedData());
        h.succeed();
    }

    @GameTest(templateNamespace = SpaceIndustryMod.MOD_ID, template = TEMPLATE)
    public static void overheatScorchesWheatAt68CAndRecoversAt62C(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        int ox = 1, oy = 1, oz = 2;
        buildSingleRoom(h, ox, oy, oz);
        BlockPos bedRel = rel(ox, oy, oz, 3, 1, 3);
        h.setBlock(bedRel, ModBlocks.THERMAL_HEARTH_BED.get().defaultBlockState());
        BlockPos bedAbs = h.absolutePos(bedRel);
        BlockPos anchorAbs = h.absolutePos(rel(ox, oy, oz, 2, 1, 2));
        RoomWorldManager mgr = RoomWorldManager.get(level);
        scanSingleRoom(h, anchorAbs);
        ThermalHearthBedBlockEntity bed = (ThermalHearthBedBlockEntity) level.getBlockEntity(bedAbs);
        h.assertTrue(bed != null, "hearth bed BE must exist");
        IItemHandler handler = itemHandler(level, bedAbs);
        h.assertTrue(handler.insertItem(ThermalHearthBedBlockEntity.SLOT_INPUT,
                new ItemStack(Items.WHEAT, 4), false).isEmpty(), "4 wheat insert must succeed");

        setRoomTemp(mgr, anchorAbs, 70.0);
        mgr.stepThermalNetwork(0.25);
        h.assertTrue(bed.isScorched(), "wheat bed at >=68 C must set scorched state");
        h.assertTrue(!bed.isLocked() && bed.progress() == 0.0 && bed.getInputStack().getCount() == 4,
                "scorched wheat batch must pause without consuming wheat");

        // Hysteresis: 65 C is below 68 C scorch-on but above the 62 C recovery threshold.
        setRoomTemp(mgr, anchorAbs, 65.0);
        mgr.stepThermalNetwork(0.25);
        h.assertTrue(bed.isScorched() && bed.progress() == 0.0 && bed.getInputStack().getCount() == 4,
                "scorched wheat bed must stay paused above 62 C");

        setRoomTemp(mgr, anchorAbs, 62.0);
        mgr.stepThermalNetwork(0.25);
        h.assertTrue(!bed.isScorched(), "<=62 C must clear wheat scorch state");
        h.assertTrue(bed.isLocked() && bed.progress() > 0.0 && bed.getInputStack().isEmpty(),
                "recovered wheat bed must resume and consume its 4-wheat batch");
        mgr.loadFromSavedData(new SpaceIndustrySavedData());
        h.succeed();
    }

    // ------------------------------------------------------------------
    // Manual right-click interaction
    // ------------------------------------------------------------------

    @GameTest(templateNamespace = SpaceIndustryMod.MOD_ID, template = TEMPLATE)
    public static void hearthBedRightClickInsertsInputAndExtractsOutputOrInput(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        int ox = 1, oy = 1, oz = 2;
        buildSingleRoom(h, ox, oy, oz);
        BlockPos bedRel = rel(ox, oy, oz, 3, 1, 3);
        h.setBlock(bedRel, ModBlocks.THERMAL_HEARTH_BED.get().defaultBlockState());
        BlockPos bedAbs = h.absolutePos(bedRel);
        BlockPos anchorAbs = h.absolutePos(rel(ox, oy, oz, 2, 1, 2));
        RoomWorldManager mgr = RoomWorldManager.get(level);
        scanSingleRoom(h, anchorAbs);
        ThermalHearthBedBlockEntity bed = (ThermalHearthBedBlockEntity) level.getBlockEntity(bedAbs);
        h.assertTrue(bed != null, "hearth bed BE must exist");
        BlockState state = level.getBlockState(bedAbs);
        Player player = mockSurvivalPlayer(h);
        BlockHitResult hit = hitAt(bedAbs);

        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.RAW_IRON, 2));
        ItemInteractionResult insertResult = state.useItemOn(
                player.getMainHandItem(), level, player, InteractionHand.MAIN_HAND, hit);
        h.assertTrue(insertResult.consumesAction(), "right-click with raw iron must be handled");
        h.assertTrue(bed.getInputStack().is(Items.RAW_IRON) && bed.getInputStack().getCount() == 2,
                "right-click insertion must transfer raw iron into the input slot");
        h.assertTrue(player.getMainHandItem().isEmpty(), "held raw iron stack must be consumed on insert");

        // Empty hand extracts the input when no finished output exists.
        player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        InteractionResult extractResult = state.useWithoutItem(level, player, hit);
        h.assertTrue(extractResult.consumesAction(), "empty-hand right-click must extract when input exists");
        h.assertTrue(bed.getInputStack().isEmpty(), "input slot must be emptied after manual extraction");
        h.assertTrue(playerItemCount(player, Items.RAW_IRON) == 2,
                "player inventory must receive the extracted raw iron");

        // Second scenario: a finished output must be extracted before a waiting raw input.
        Player outputPlayer = mockSurvivalPlayer(h);
        outputPlayer.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.RAW_IRON, 1));
        ItemInteractionResult secondInsert = state.useItemOn(outputPlayer.getMainHandItem(),
                level, outputPlayer, InteractionHand.MAIN_HAND, hit);
        h.assertTrue(secondInsert.consumesAction() && outputPlayer.getMainHandItem().isEmpty()
                        && bed.getInputStack().getCount() == 1,
                "second right-click insertion must place 1 raw iron into the input slot");
        setRoomTemp(mgr, anchorAbs, 120.0);
        mgr.stepThermalNetwork(0.25);
        h.assertTrue(bed.isLocked() && bed.getInputStack().isEmpty(),
                "first committed step must lock and consume the single raw iron");
        outputPlayer.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.RAW_IRON, 1));
        ItemInteractionResult waitingInput = state.useItemOn(outputPlayer.getMainHandItem(),
                level, outputPlayer, InteractionHand.MAIN_HAND, hit);
        h.assertTrue(waitingInput.consumesAction() && bed.getInputStack().getCount() == 1,
                "a second raw iron must wait in the input slot while the first batch is locked");
        for (int i = 0; i < 39; i++) {
            setRoomTemp(mgr, anchorAbs, 120.0);
            mgr.stepThermalNetwork(0.25);
        }
        h.assertTrue(bed.getOutputStack().is(Items.IRON_INGOT) && bed.getOutputStack().getCount() == 1
                        && bed.getInputStack().is(Items.RAW_IRON) && bed.getInputStack().getCount() == 1,
                "finished batch must yield 1 iron ingot while the next raw iron waits, got "
                        + bed.getOutputStack() + " / " + bed.getInputStack());
        InteractionResult outputExtract = state.useWithoutItem(level, outputPlayer, hit);
        h.assertTrue(outputExtract.consumesAction(),
                "empty-hand right-click must extract the finished output");
        h.assertTrue(bed.getOutputStack().isEmpty(), "output slot must be empty after manual extraction");
        h.assertTrue(playerItemCount(outputPlayer, Items.IRON_INGOT) == 1,
                "player inventory must receive the extracted iron ingot");
        h.assertTrue(bed.getInputStack().is(Items.RAW_IRON) && bed.getInputStack().getCount() == 1,
                "output extraction must not consume the waiting raw iron input");
        mgr.loadFromSavedData(new SpaceIndustrySavedData());
        h.succeed();
    }

    // ------------------------------------------------------------------
    // Teardown: break + piston push / Create contraption move (T7-5)
    // ------------------------------------------------------------------

    @GameTest(templateNamespace = SpaceIndustryMod.MOD_ID, template = TEMPLATE)
    public static void hearthBedBreakDropsRawInputAndOutputWithoutDuplicatingMidProcessBatch(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        int ox = 1, oy = 1, oz = 2;
        buildSingleRoom(h, ox, oy, oz);
        BlockPos bedRel = rel(ox, oy, oz, 3, 1, 3);
        h.setBlock(bedRel, ModBlocks.THERMAL_HEARTH_BED.get().defaultBlockState());
        BlockPos bedAbs = h.absolutePos(bedRel);
        BlockPos anchorAbs = h.absolutePos(rel(ox, oy, oz, 2, 1, 2));
        RoomWorldManager mgr = RoomWorldManager.get(level);
        scanSingleRoom(h, anchorAbs);
        ThermalHearthBedBlockEntity bed = (ThermalHearthBedBlockEntity) level.getBlockEntity(bedAbs);
        h.assertTrue(bed != null, "hearth bed BE must exist");
        IItemHandler handler = itemHandler(level, bedAbs);
        h.assertTrue(handler.insertItem(ThermalHearthBedBlockEntity.SLOT_INPUT,
                new ItemStack(Items.RAW_IRON, 3), false).isEmpty(), "3 raw iron insert must succeed");

        // 40 steps finish the first batch; the 41st locks the second batch mid-progress.
        // Input slot then still holds the 3rd raw iron while 1 raw iron is in flight
        // and 1 finished iron ingot sits in the output slot.
        for (int i = 0; i < 41; i++) {
            setRoomTemp(mgr, anchorAbs, 120.0);
            mgr.stepThermalNetwork(0.25);
        }
        h.assertTrue(bed.getOutputStack().is(Items.IRON_INGOT) && bed.getOutputStack().getCount() == 1,
                "one finished iron ingot must exist before break, got " + bed.getOutputStack());
        h.assertTrue(bed.getInputStack().is(Items.RAW_IRON) && bed.getInputStack().getCount() == 1,
                "one unprocessed raw iron must remain in the input slot");
        h.assertTrue(bed.isLocked() && bed.progress() > 0.0,
                "second batch must be locked mid-progress before break");

        h.assertTrue(level.destroyBlock(bedAbs, false), "breaking the hearth bed must succeed");
        h.assertTrue(droppedCount(level, bedAbs, Items.RAW_IRON) == 2,
                "break must drop the remaining + in-flight raw iron (2 total, never duplicated), got "
                        + droppedCount(level, bedAbs, Items.RAW_IRON));
        h.assertTrue(droppedCount(level, bedAbs, Items.IRON_INGOT) == 1,
                "break must drop only the finished iron ingot (1 total), got "
                        + droppedCount(level, bedAbs, Items.IRON_INGOT));
        h.assertTrue(bed.getItemHandler(Direction.UP) == null,
                "torn-down hearth bed must return null item handler capability");
        h.assertTrue(bed.getInputStack().isEmpty() && bed.getOutputStack().isEmpty(),
                "torn-down hearth bed slots must read empty");

        bed.teardownOnce();
        h.assertTrue(droppedCount(level, bedAbs, Items.RAW_IRON) == 2
                        && droppedCount(level, bedAbs, Items.IRON_INGOT) == 1,
                "second teardown must not duplicate drops");
        mgr.loadFromSavedData(new SpaceIndustrySavedData());
        h.succeed();
    }

    @GameTest(templateNamespace = SpaceIndustryMod.MOD_ID, template = TEMPLATE)
    public static void pistonPushAndContraptionMoveTeardownIsSingleShot(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        int ox = 1, oy = 1, oz = 2;
        buildSingleRoom(h, ox, oy, oz);
        BlockPos bedRel = rel(ox, oy, oz, 3, 1, 3);
        h.setBlock(bedRel, ModBlocks.THERMAL_HEARTH_BED.get().defaultBlockState());
        BlockPos bedAbs = h.absolutePos(bedRel);
        BlockPos anchorAbs = h.absolutePos(rel(ox, oy, oz, 2, 1, 2));
        RoomWorldManager mgr = RoomWorldManager.get(level);
        scanSingleRoom(h, anchorAbs);
        ThermalHearthBedBlockEntity bed = (ThermalHearthBedBlockEntity) level.getBlockEntity(bedAbs);
        h.assertTrue(bed != null, "hearth bed BE must exist");
        IItemHandler handler = itemHandler(level, bedAbs);
        h.assertTrue(handler.insertItem(ThermalHearthBedBlockEntity.SLOT_INPUT,
                new ItemStack(Items.RAW_IRON, 2), false).isEmpty(), "2 raw iron insert must succeed");
        setRoomTemp(mgr, anchorAbs, 120.0);
        mgr.stepThermalNetwork(0.25);
        h.assertTrue(bed.isLocked(), "bed must have an in-progress batch before the simulated move");

        BlockState oldState = level.getBlockState(bedAbs);
        // Piston push / Create contraption pickup re-enters onRemove with moved=true.
        ComponentLifecycle.onBlockRemoved(oldState, level, bedAbs, Blocks.AIR.defaultBlockState(), true);
        h.assertTrue(droppedCount(level, bedAbs, Items.RAW_IRON) == 2,
                "moved teardown must drop remaining + in-flight raw iron once, got "
                        + droppedCount(level, bedAbs, Items.RAW_IRON));
        h.assertTrue(bed.getItemHandler(Direction.UP) == null,
                "moved teardown must invalidate the item handler");

        ComponentLifecycle.onBlockRemoved(oldState, level, bedAbs, Blocks.AIR.defaultBlockState(), true);
        h.assertTrue(level.setBlock(bedAbs, Blocks.AIR.defaultBlockState(),
                Block.UPDATE_CLIENTS | Block.UPDATE_MOVE_BY_PISTON), "simulated block move removal must succeed");
        h.assertTrue(droppedCount(level, bedAbs, Items.RAW_IRON) == 2,
                "repeated moved/removal callbacks must not duplicate drops, got "
                        + droppedCount(level, bedAbs, Items.RAW_IRON));
        mgr.loadFromSavedData(new SpaceIndustrySavedData());
        h.succeed();
    }

    // ------------------------------------------------------------------
    // T7-1: charcoal identity through firebox slots and teardown
    // ------------------------------------------------------------------

    @GameTest(templateNamespace = SpaceIndustryMod.MOD_ID, template = TEMPLATE)
    public static void charcoalIdentityRoundTripsThroughFireboxSlotsAndTeardown(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos fireboxRel = new BlockPos(2, 2, 2);
        h.setBlock(fireboxRel, ModBlocks.FIREBOX_GRATE.get().defaultBlockState());
        BlockPos fireboxAbs = h.absolutePos(fireboxRel);
        FireboxGrateBlockEntity be = (FireboxGrateBlockEntity) level.getBlockEntity(fireboxAbs);
        h.assertTrue(be != null, "firebox BE must exist");
        IItemHandler handler = itemHandler(level, fireboxAbs);
        h.assertTrue(handler != null, "firebox must expose ItemHandler capability");

        ItemStack remainder = handler.insertItem(FireboxGrateBlockEntity.SLOT_COAL,
                new ItemStack(Items.CHARCOAL, 2), false);
        h.assertTrue(remainder.isEmpty(), "charcoal insert must succeed, remainder " + remainder);
        ItemStack slot = be.getItem(FireboxGrateBlockEntity.SLOT_COAL);
        h.assertTrue(slot.is(Items.CHARCOAL) && slot.getCount() == 2,
                "charcoal slot must read back charcoal (not coal), got " + slot);
        h.assertTrue(be.fireboxState().coalSlotCount() == 2, "burner buffer must count 2 charcoal");

        ItemStack removed = be.removeItem(FireboxGrateBlockEntity.SLOT_COAL, 1);
        h.assertTrue(removed.is(Items.CHARCOAL) && removed.getCount() == 1,
                "removing 1 item must return charcoal, got " + removed);
        h.assertTrue(be.getItem(FireboxGrateBlockEntity.SLOT_COAL).is(Items.CHARCOAL)
                        && be.getItem(FireboxGrateBlockEntity.SLOT_COAL).getCount() == 1,
                "remaining slot item must stay charcoal");

        // NBT round-trip preserves fuel identity across save/load.
        h.assertTrue(handler.insertItem(FireboxGrateBlockEntity.SLOT_COAL,
                new ItemStack(Items.CHARCOAL, 1), false).isEmpty(), "second charcoal insert must succeed");
        CompoundTag saved = be.saveWithoutMetadata(level.registryAccess());
        be.setItem(FireboxGrateBlockEntity.SLOT_COAL, ItemStack.EMPTY);
        be.setItem(FireboxGrateBlockEntity.SLOT_COAL, new ItemStack(Items.COAL, 1));
        h.assertTrue(be.getItem(FireboxGrateBlockEntity.SLOT_COAL).is(Items.COAL),
                "coal replacement should read back as coal after clearing charcoal");
        be.loadWithComponents(saved, level.registryAccess());
        h.assertTrue(be.getItem(FireboxGrateBlockEntity.SLOT_COAL).is(Items.CHARCOAL)
                        && be.getItem(FireboxGrateBlockEntity.SLOT_COAL).getCount() == 2,
                "loaded NBT must restore charcoal identity and count, got "
                        + be.getItem(FireboxGrateBlockEntity.SLOT_COAL));

        h.assertTrue(level.destroyBlock(fireboxAbs, false), "breaking firebox must succeed");
        h.assertTrue(droppedCount(level, fireboxAbs, Items.CHARCOAL) == 2,
                "teardown must drop 2 charcoal, got " + droppedCount(level, fireboxAbs, Items.CHARCOAL));
        h.assertTrue(droppedCount(level, fireboxAbs, Items.COAL) == 0,
                "charcoal teardown must not materialize coal, got "
                        + droppedCount(level, fireboxAbs, Items.COAL));
        be.teardownOnce();
        h.assertTrue(droppedCount(level, fireboxAbs, Items.CHARCOAL) == 2,
                "second firebox teardown must not duplicate charcoal drops");
        h.succeed();
    }

    @GameTest(templateNamespace = SpaceIndustryMod.MOD_ID, template = TEMPLATE)
    public static void fireboxRejectsMixedCoalAndCharcoalIdentity(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos fireboxRel = new BlockPos(2, 2, 2);
        h.setBlock(fireboxRel, ModBlocks.FIREBOX_GRATE.get().defaultBlockState());
        BlockPos fireboxAbs = h.absolutePos(fireboxRel);
        FireboxGrateBlockEntity be = (FireboxGrateBlockEntity) level.getBlockEntity(fireboxAbs);
        h.assertTrue(be != null, "firebox BE must exist");
        IItemHandler handler = itemHandler(level, fireboxAbs);
        h.assertTrue(handler != null, "firebox must expose ItemHandler capability");

        // Coal loaded: mixed charcoal must be rejected at every container boundary.
        h.assertTrue(handler.insertItem(FireboxGrateBlockEntity.SLOT_COAL,
                new ItemStack(Items.COAL, 3), false).isEmpty(), "coal insert must succeed");
        h.assertTrue(be.canPlaceItem(FireboxGrateBlockEntity.SLOT_COAL, new ItemStack(Items.COAL)),
                "canPlaceItem must accept matching coal while coal is buffered");
        h.assertTrue(!be.canPlaceItem(FireboxGrateBlockEntity.SLOT_COAL, new ItemStack(Items.CHARCOAL)),
                "canPlaceItem must reject charcoal while coal is buffered");
        ItemStack rejectedCharcoal = handler.insertItem(FireboxGrateBlockEntity.SLOT_COAL,
                new ItemStack(Items.CHARCOAL, 2), false);
        h.assertTrue(rejectedCharcoal.is(Items.CHARCOAL) && rejectedCharcoal.getCount() == 2,
                "insertItem must reject charcoal untouched while coal is buffered, got " + rejectedCharcoal);
        be.setItem(FireboxGrateBlockEntity.SLOT_COAL, new ItemStack(Items.CHARCOAL, 4));
        h.assertTrue(be.getItem(FireboxGrateBlockEntity.SLOT_COAL).is(Items.COAL)
                        && be.getItem(FireboxGrateBlockEntity.SLOT_COAL).getCount() == 3
                        && be.fireboxState().coalSlotCount() == 3,
                "setItem must not relabel existing coal or corrupt its count, got " + be.getItem(0));
        ((IItemHandlerModifiable) handler).setStackInSlot(FireboxGrateBlockEntity.SLOT_COAL,
                new ItemStack(Items.CHARCOAL, 10));
        h.assertTrue(be.getItem(FireboxGrateBlockEntity.SLOT_COAL).is(Items.COAL)
                        && be.getItem(FireboxGrateBlockEntity.SLOT_COAL).getCount() == 3
                        && be.fireboxState().coalSlotCount() == 3,
                "setStackInSlot must not relabel buffered coal, got " + be.getItem(0));
        be.setItem(FireboxGrateBlockEntity.SLOT_COAL, new ItemStack(Items.COAL, 5));
        h.assertTrue(be.getItem(FireboxGrateBlockEntity.SLOT_COAL).is(Items.COAL)
                        && be.getItem(FireboxGrateBlockEntity.SLOT_COAL).getCount() == 5
                        && be.fireboxState().coalSlotCount() == 5,
                "setItem with matching coal must still update the buffered count");

        // Clear, then mirror: charcoal loaded must reject incoming coal.
        be.setItem(FireboxGrateBlockEntity.SLOT_COAL, ItemStack.EMPTY);
        h.assertTrue(be.getItem(FireboxGrateBlockEntity.SLOT_COAL).isEmpty(),
                "empty setItem must still clear the fuel slot");
        h.assertTrue(handler.insertItem(FireboxGrateBlockEntity.SLOT_COAL,
                new ItemStack(Items.CHARCOAL, 2), false).isEmpty(), "charcoal insert must succeed");
        h.assertTrue(!be.canPlaceItem(FireboxGrateBlockEntity.SLOT_COAL, new ItemStack(Items.COAL)),
                "canPlaceItem must reject coal while charcoal is buffered");
        ItemStack rejectedCoal = handler.insertItem(FireboxGrateBlockEntity.SLOT_COAL,
                new ItemStack(Items.COAL, 2), false);
        h.assertTrue(rejectedCoal.is(Items.COAL) && rejectedCoal.getCount() == 2,
                "insertItem must reject coal untouched while charcoal is buffered, got " + rejectedCoal);
        be.setItem(FireboxGrateBlockEntity.SLOT_COAL, new ItemStack(Items.COAL, 4));
        h.assertTrue(be.getItem(FireboxGrateBlockEntity.SLOT_COAL).is(Items.CHARCOAL)
                        && be.getItem(FireboxGrateBlockEntity.SLOT_COAL).getCount() == 2
                        && be.fireboxState().coalSlotCount() == 2,
                "setItem must not relabel existing charcoal or corrupt its count, got " + be.getItem(0));
        ((IItemHandlerModifiable) handler).setStackInSlot(FireboxGrateBlockEntity.SLOT_COAL,
                new ItemStack(Items.COAL, 7));
        h.assertTrue(be.getItem(FireboxGrateBlockEntity.SLOT_COAL).is(Items.CHARCOAL)
                        && be.getItem(FireboxGrateBlockEntity.SLOT_COAL).getCount() == 2,
                "setStackInSlot must not relabel buffered charcoal, got " + be.getItem(0));
        h.succeed();
    }

    // ------------------------------------------------------------------
    // T7-4: relief setpoint resync after rescan + bad NBT clamping
    // ------------------------------------------------------------------

    @GameTest(templateNamespace = SpaceIndustryMod.MOD_ID, template = TEMPLATE)
    public static void reliefValveSetpointResyncedImmediatelyAfterRescanAndBadNbtSanitized(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        int ox = 1, oy = 1, oz = 2;
        buildDoubleRoom(h, ox, oy, oz);
        placeTwinRoomLoop(h, ox, oy, oz);
        RoomWorldManager mgr = RoomWorldManager.get(level);
        scanTwinRoom(h, ox, oy, oz);
        BlockPos westAnchorAbs = h.absolutePos(rel(ox, oy, oz, 2, 1, 2));
        BlockPos eastAnchorAbs = h.absolutePos(rel(ox, oy, oz, 9, 1, 2));
        BlockPos evapAbs = h.absolutePos(rel(ox, oy, oz, 6, 2, 3));
        BlockPos valveAbs = h.absolutePos(rel(ox, oy, oz, 5, 2, 4));
        SteamLoopRuntime.ActiveLoop loop = mgr.steamLoopAt(evapAbs);
        PressureReliefValveBlockEntity valve = (PressureReliefValveBlockEntity) level.getBlockEntity(valveAbs);
        h.assertTrue(loop != null && valve != null, "twin-room loop and relief valve must exist");
        double defaultSetpoint = mgr.params().steamParams().pReliefDefaultKpa();
        double maxKpa = mgr.params().steamParams().pMaxKpa();

        h.assertTrue(loop.reliefSetpointKpa() == defaultSetpoint,
                "forceRescan must immediately re-sync the valve setpoint (no one-step default fallback), got "
                        + loop.reliefSetpointKpa());

        valve.adjustSetpoint(false); // 450 -> 500 kPa
        h.assertTrue(valve.setpointKpa() == defaultSetpoint + 50.0
                        && loop.reliefSetpointKpa() == defaultSetpoint + 50.0,
                "adjusting the valve must update the live loop setpoint");

        mgr.forceRescan(List.of(westAnchorAbs, eastAnchorAbs));
        SteamLoopRuntime.ActiveLoop rescanned = mgr.steamLoopAt(evapAbs);
        h.assertTrue(rescanned != null && rescanned.reliefSetpointKpa() == defaultSetpoint + 50.0,
                "rescan must preserve the valve setpoint immediately, got "
                        + (rescanned == null ? "null" : rescanned.reliefSetpointKpa()));

        mgr.stepThermalNetwork(0.25);
        h.assertTrue(mgr.steamLoopAt(evapAbs) != null
                        && mgr.steamLoopAt(evapAbs).reliefSetpointKpa() == defaultSetpoint + 50.0,
                "first step after rescan must still use the valve setpoint, not the 450 kPa default");

        // F4: stepping down must clamp at MIN_SETPOINT_KPA (10 kPa), never 0 kPa
        // (which the solver/visual fallback would treat as the 450 kPa default).
        for (int i = 0; i < 12; i++) {
            double next = valve.adjustSetpoint(true);
            h.assertTrue(next >= PressureReliefValveBlockEntity.MIN_SETPOINT_KPA && next <= maxKpa,
                    "decreasing valve setpoint must stay within [MIN_SETPOINT_KPA, pMaxKpa], got " + next);
        }
        h.assertTrue(valve.setpointKpa() == PressureReliefValveBlockEntity.MIN_SETPOINT_KPA,
                "stepping down below MIN_SETPOINT_KPA must clamp at 10 kPa, got " + valve.setpointKpa());
        SteamLoopRuntime.ActiveLoop minLoop = mgr.steamLoopAt(evapAbs);
        h.assertTrue(minLoop != null
                        && minLoop.reliefSetpointKpa() == PressureReliefValveBlockEntity.MIN_SETPOINT_KPA,
                "live loop must follow the clamped 10 kPa minimum, got "
                        + (minLoop == null ? "null" : minLoop.reliefSetpointKpa()));

        // Corrupted / out-of-range NBT setpoints must be sanitized to a finite sane range.
        CompoundTag tag = valve.saveWithoutMetadata(level.registryAccess());
        tag.putDouble("SetpointKpa", Double.NaN);
        valve.loadWithComponents(tag, level.registryAccess());
        h.assertTrue(Double.isFinite(valve.setpointKpa()) && valve.setpointKpa() >= 10.0
                        && valve.setpointKpa() <= maxKpa,
                "NaN NBT setpoint must sanitize to a finite bounded value, got " + valve.setpointKpa());
        h.assertTrue(valve.setpointKpa() == defaultSetpoint,
                "NaN NBT setpoint should fall back to the default setpoint, got " + valve.setpointKpa());

        tag.putDouble("SetpointKpa", -25.0);
        valve.loadWithComponents(tag, level.registryAccess());
        h.assertTrue(valve.setpointKpa() == PressureReliefValveBlockEntity.MIN_SETPOINT_KPA,
                "negative NBT setpoint must clamp to MIN_SETPOINT_KPA, got " + valve.setpointKpa());

        tag.putDouble("SetpointKpa", 1.0e9);
        valve.loadWithComponents(tag, level.registryAccess());
        h.assertTrue(valve.setpointKpa() == maxKpa,
                "oversized NBT setpoint must clamp to pMaxKpa, got " + valve.setpointKpa());

        tag.putDouble("SetpointKpa", Double.POSITIVE_INFINITY);
        valve.loadWithComponents(tag, level.registryAccess());
        h.assertTrue(Double.isFinite(valve.setpointKpa()) && valve.setpointKpa() == defaultSetpoint,
                "infinite NBT setpoint must fall back to the default, got " + valve.setpointKpa());
        mgr.loadFromSavedData(new SpaceIndustrySavedData());
        h.succeed();
    }

    // ------------------------------------------------------------------
    // T8-8: metrics-missing path zeros cached kinetic metrics
    // ------------------------------------------------------------------

    @GameTest(templateNamespace = SpaceIndustryMod.MOD_ID, template = TEMPLATE)
    public static void missingLoopMetricsZeroSuRpmBaseCapacityAndRelief(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        int ox = 1, oy = 1, oz = 2;
        buildDoubleRoom(h, ox, oy, oz);
        placeTwinRoomLoop(h, ox, oy, oz);
        RoomWorldManager mgr = RoomWorldManager.get(level);
        scanTwinRoom(h, ox, oy, oz);
        BlockPos westAnchorAbs = h.absolutePos(rel(ox, oy, oz, 2, 1, 2));
        BlockPos eastAnchorAbs = h.absolutePos(rel(ox, oy, oz, 9, 1, 2));
        BlockPos evapAbs = h.absolutePos(rel(ox, oy, oz, 6, 2, 3));
        SteamLoopRuntime.ActiveLoop loop = mgr.steamLoopAt(evapAbs);
        h.assertTrue(loop != null, "twin-room loop must exist");

        resetLoopState(loop, 20.0, 0.0, 1.0, 0.0, 500.0, 0.0);
        resetTwinRooms(mgr, westAnchorAbs, eastAnchorAbs, 130.0, 20.0);
        mgr.stepThermalNetwork(0.25);
        h.assertTrue(loop.lastSuOutput() > 0.0 && loop.lastRpmTarget() > 0.0
                        && loop.lastBaseCapacity() > 0.0,
                "baseline committed step must populate positive SU/RPM/baseCapacity");

        mgr.steamLoops().afterCommittedStep(List.of(loop), Map.of());
        h.assertTrue(loop.lastSuOutput() == 0.0, "missing metrics must zero lastSuOutput");
        h.assertTrue(loop.lastRpmTarget() == 0.0, "missing metrics must zero lastRpmTarget");
        h.assertTrue(loop.lastBaseCapacity() == 0.0, "missing metrics must zero lastBaseCapacity");
        h.assertTrue(loop.lastDmRelief() == 0.0, "missing metrics must zero lastDmRelief");
        mgr.loadFromSavedData(new SpaceIndustrySavedData());
        h.succeed();
    }

    // ------------------------------------------------------------------
    // T8-9: frozen room heatStress alert clears instead of sticking true
    // ------------------------------------------------------------------

    @GameTest(templateNamespace = SpaceIndustryMod.MOD_ID, template = TEMPLATE)
    public static void frozenRoomHeatStressAlertClears(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        int ox = 1, oy = 1, oz = 2;
        buildSingleRoom(h, ox, oy, oz);
        BlockPos anchorAbs = h.absolutePos(rel(ox, oy, oz, 2, 1, 2));
        RoomWorldManager mgr = RoomWorldManager.get(level);
        RoomWorldManager.RuntimeRoom room = scanSingleRoom(h, anchorAbs);
        h.assertTrue(room.roomId != null, "room must have a runtime id");

        for (int i = 0; i < 12; i++) {
            setRoomTemp(mgr, anchorAbs, 160.0);
            mgr.stepThermalNetwork(0.25);
        }
        VisualSyncFilter.RoomSample hotSample = mgr.visualRoomSample(room.roomId);
        h.assertTrue(hotSample != null && hotSample.heatStress(),
                "12 committed steps at 160 C must arm the 3 s heatStress alert, got " + hotSample);

        // F1 regression guard: an active hot room must keep its debounced alert
        // across a topology rescan (updateVisualSync with dt=0) and snapshot fallback.
        String roomId = room.roomId;
        ChunkPos roomChunk = new ChunkPos(room.anchor.chunkX(), room.anchor.chunkZ());
        mgr.forceRescan(List.of(anchorAbs));
        RoomVisualSyncPayload rescannedPayload = findRoomPayload(
                mgr.roomVisualSnapshotsForChunk(roomChunk), roomId);
        h.assertTrue(rescannedPayload != null && rescannedPayload.heatStress(),
                "forceRescan must preserve active room heatStress=true, got " + rescannedPayload);
        VisualSyncFilter.RoomSample rescannedSample = mgr.visualRoomSample(roomId);
        h.assertTrue(rescannedSample != null && rescannedSample.heatStress(),
                "forceRescan visual sample must keep active room heatStress=true, got " + rescannedSample);

        RoomWorldManager.RuntimeRoom rescannedRoom = mgr.roomAt(anchorAbs);
        h.assertTrue(rescannedRoom != null && roomId.equals(rescannedRoom.roomId),
                "forceRescan must preserve the room runtime id");
        rescannedRoom.frozen = true;
        RoomVisualSyncPayload frozenPayload = findRoomPayload(
                mgr.roomVisualSnapshotsForChunk(roomChunk), roomId);
        h.assertTrue(frozenPayload != null, "frozen room must still produce a visual snapshot");
        h.assertTrue(!frozenPayload.heatStress(),
                "frozen room heatStress alert must clear instead of staying true indefinitely");
        mgr.loadFromSavedData(new SpaceIndustrySavedData());
        h.succeed();
    }

    // ------------------------------------------------------------------
    // F6: loaded lockedInputCount clamps to the locked mode's batch size
    // ------------------------------------------------------------------

    @GameTest(templateNamespace = SpaceIndustryMod.MOD_ID, template = TEMPLATE)
    public static void hearthBedLoadClampsLockedInputCountToModeBatchSize(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos bedRel = new BlockPos(3, 1, 3);
        h.setBlock(bedRel, ModBlocks.THERMAL_HEARTH_BED.get().defaultBlockState());
        BlockPos bedAbs = h.absolutePos(bedRel);
        ThermalHearthBedBlockEntity bed = (ThermalHearthBedBlockEntity) level.getBlockEntity(bedAbs);
        h.assertTrue(bed != null, "hearth bed BE must exist");

        CompoundTag dryTag = bed.saveWithoutMetadata(level.registryAccess());
        dryTag.putBoolean("Locked", true);
        dryTag.putString("LockedMode", "DRY");
        dryTag.putInt("LockedInputCount", 64);
        dryTag.putDouble("Progress", 0.5);
        bed.loadWithComponents(dryTag, level.registryAccess());
        h.assertTrue(bed.isBatchLocked()
                        && bed.lockedMode() == ThermalHearthBedBlockEntity.ProcessMode.DRY
                        && bed.lockedInputCount() == SimParams.defaults().dryerInputPerBatch()
                        && bed.progress() == 0.5,
                "corrupted DRY lockedInputCount must clamp to dryerInputPerBatch(), got "
                        + bed.lockedInputCount());

        CompoundTag smeltTag = bed.saveWithoutMetadata(level.registryAccess());
        smeltTag.putBoolean("Locked", true);
        smeltTag.putString("LockedMode", "SMELT");
        smeltTag.putInt("LockedInputCount", 64);
        bed.loadWithComponents(smeltTag, level.registryAccess());
        h.assertTrue(bed.isBatchLocked()
                        && bed.lockedMode() == ThermalHearthBedBlockEntity.ProcessMode.SMELT
                        && bed.lockedInputCount() == ThermalHearthBedBlockEntity.SMELT_INPUT_PER_BATCH,
                "corrupted SMELT lockedInputCount must clamp to 1, got " + bed.lockedInputCount());

        CompoundTag invalidTag = bed.saveWithoutMetadata(level.registryAccess());
        invalidTag.putBoolean("Locked", true);
        invalidTag.putString("LockedMode", "SMELT");
        invalidTag.putInt("LockedInputCount", 0);
        bed.loadWithComponents(invalidTag, level.registryAccess());
        h.assertTrue(!bed.isBatchLocked() && bed.lockedInputCount() == 0
                        && bed.lockedMode() == ThermalHearthBedBlockEntity.ProcessMode.NONE,
                "locked NBT with a non-positive count must clear locked state");

        CompoundTag syncTag = bed.getUpdateTag(level.registryAccess());
        h.assertTrue(!syncTag.getBoolean("Locked")
                        && "NONE".equals(syncTag.getString("LockedMode"))
                        && syncTag.getInt("LockedInputCount") == 0,
                "getUpdateTag must serialize the cleared locked state, got " + syncTag);
        h.succeed();
    }

    // ------------------------------------------------------------------
    // AH-1: LevelEvent.Unload evicts level manager + resets visual trackers
    // ------------------------------------------------------------------

    @GameTest(templateNamespace = SpaceIndustryMod.MOD_ID, template = TEMPLATE)
    public static void levelUnloadEvictsManagerAndResetsVisualTrackers(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        int ox = 1, oy = 1, oz = 2;
        buildSingleRoom(h, ox, oy, oz);
        BlockPos anchorAbs = h.absolutePos(rel(ox, oy, oz, 2, 1, 2));
        RoomWorldManager mgr = RoomWorldManager.get(level);
        mgr.loadFromSavedData(new SpaceIndustrySavedData());
        mgr.forceRescan(List.of(anchorAbs));
        RoomWorldManager.RuntimeRoom room = mgr.roomAt(anchorAbs);
        h.assertTrue(room != null && room.roomId != null, "room fixture must exist before unload");
        h.assertTrue(mgr.totalRoomVisualEmits() > 0 && mgr.visualRoomSample(room.roomId) != null,
                "rescan must populate visual sync state before eviction");
        String roomId = room.roomId;

        RoomEventHandlers.onLevelUnload(new LevelEvent.Unload(level));

        h.assertTrue(mgr.totalRoomVisualEmits() == 0 && mgr.totalLoopVisualEmits() == 0,
                "level unload must reset visual emit counters on the evicted manager");
        h.assertTrue(mgr.visualRoomSample(roomId) == null,
                "level unload must clear cached visual samples on the evicted manager");
        RoomWorldManager fresh = RoomWorldManager.get(level);
        h.assertTrue(fresh != mgr, "level unload must evict the manager from INSTANCES");
        h.assertTrue(fresh.totalRoomVisualEmits() == 0 && fresh.totalLoopVisualEmits() == 0,
                "fresh manager after eviction must start with zero visual emits");

        fresh.savedData().replaceRooms(List.of());
        fresh.savedData().replaceSteamLoops(List.of());
        fresh.loadFromSavedData(new SpaceIndustrySavedData());
        ClientVisualSyncHandler.clearAll();
        h.succeed();
    }

    // ------------------------------------------------------------------
    // T6-4: loadFromSavedData resets tickCounter and unloaded chunks
    // ------------------------------------------------------------------

    @GameTest(templateNamespace = SpaceIndustryMod.MOD_ID, template = TEMPLATE)
    public static void loadFromSavedDataResetsTickCounterAndUnloadedChunks(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        RoomWorldManager mgr = RoomWorldManager.get(level);
        mgr.loadFromSavedData(new SpaceIndustrySavedData());
        h.assertTrue(readLongField(mgr, "tickCounter") == 0L, "fresh load must start tickCounter at 0");

        BlockPos originAbs = h.absolutePos(new BlockPos(0, 0, 0));
        int cx = Math.floorDiv(originAbs.getX(), 16);
        int cz = Math.floorDiv(originAbs.getZ(), 16);
        long key = SteamLoopRuntime.chunkKey(cx, cz);
        mgr.onChunkUnload(cx, cz);
        h.assertTrue(mgr.steamLoops().isChunkMarkedUnloaded(key),
                "onChunkUnload must record the chunk as unloaded");
        h.assertTrue(!mgr.steamLoops().unloadedChunks().isEmpty(),
                "SteamLoopRuntime.unloadedChunks must be non-empty after unload");

        mgr.tick();
        mgr.tick();
        h.assertTrue(readLongField(mgr, "tickCounter") > 0L, "tick() must advance tickCounter");

        mgr.loadFromSavedData(new SpaceIndustrySavedData());
        h.assertTrue(readLongField(mgr, "tickCounter") == 0L,
                "loadFromSavedData must reset tickCounter to 0");
        h.assertTrue(mgr.steamLoops().unloadedChunks().isEmpty(),
                "loadFromSavedData must clear SteamLoopRuntime.unloadedChunks");
        h.assertTrue(!mgr.steamLoops().isChunkMarkedUnloaded(key),
                "reload must forget previously unloaded chunk markers");
        h.succeed();
    }
}
