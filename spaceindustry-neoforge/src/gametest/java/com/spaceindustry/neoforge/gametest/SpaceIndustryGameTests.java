package com.spaceindustry.neoforge.gametest;

import com.spaceindustry.core.spatial.RoomScanner;
import com.spaceindustry.core.spatial.RoomStatus;
import com.spaceindustry.core.spatial.ScannedRoom;
import com.spaceindustry.core.spatial.SkylightResult;
import com.spaceindustry.neoforge.SpaceIndustryMod;
import com.spaceindustry.neoforge.block.HeatGrilleBlock;
import com.spaceindustry.neoforge.registry.ModBlocks;
import com.spaceindustry.neoforge.registry.ModItems;
import com.spaceindustry.neoforge.state.RoomWorldManager;
import com.spaceindustry.neoforge.state.SpaceIndustrySavedData;
import com.spaceindustry.neoforge.world.NeoForgeWorldView;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.WorldlyContainer;
import net.minecraft.world.item.Items;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;

@GameTestHolder(SpaceIndustryMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class SpaceIndustryGameTests {
    private SpaceIndustryGameTests() {
    }

    private static void placeDoor(GameTestHelper helper, int x, int y, int z, Direction facing, boolean open) {
        BlockState lower = Blocks.OAK_DOOR.defaultBlockState()
                .setValue(DoorBlock.FACING, facing)
                .setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER)
                .setValue(DoorBlock.OPEN, open);
        BlockState upper = lower.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER);
        helper.setBlock(new BlockPos(x, y, z), lower);
        helper.setBlock(new BlockPos(x, y + 1, z), upper);
    }

    private static void buildSection7(GameTestHelper helper, int ox, int oy, int oz) {
        // Outer shell x=0..12, y=0..5, z=0..6, shared wall x=6 (T1 bricks)
        for (int x = 0; x <= 12; x++) {
            for (int y = 0; y <= 5; y++) {
                for (int z = 0; z <= 6; z++) {
                    boolean shell = (x == 0 || x == 12 || x == 6 || y == 0 || y == 5 || z == 0 || z == 6);
                    helper.setBlock(new BlockPos(ox + x, oy + y, oz + z), shell ? Blocks.BRICKS : Blocks.AIR);
                }
            }
        }
        // Greenhouse roof glass x=8..11, z=1..5 (20 blocks)
        for (int x = 8; x <= 11; x++) {
            for (int z = 1; z <= 5; z++) {
                helper.setBlock(new BlockPos(ox + x, oy + 5, oz + z), Blocks.GLASS);
            }
        }
        // Exterior doors
        placeDoor(helper, ox, oy + 1, oz + 3, Direction.EAST, false);
        placeDoor(helper, ox + 12, oy + 1, oz + 3, Direction.WEST, false);

        // Smelting room devices
        helper.setBlock(new BlockPos(ox + 2, oy + 4, oz + 2), Blocks.BARREL);
        helper.setBlock(new BlockPos(ox + 2, oy + 4, oz + 4), Blocks.BARREL);
        helper.setBlock(new BlockPos(ox + 2, oy + 3, oz + 2), Blocks.HOPPER.defaultBlockState().setValue(HopperBlock.FACING, Direction.DOWN));
        helper.setBlock(new BlockPos(ox + 2, oy + 3, oz + 4), Blocks.HOPPER.defaultBlockState().setValue(HopperBlock.FACING, Direction.DOWN));
        helper.setBlock(new BlockPos(ox + 5, oy + 3, oz + 3), Blocks.BARREL);
        helper.setBlock(new BlockPos(ox + 2, oy + 2, oz + 2), ModBlocks.SMELTING_BENCH.get());
        helper.setBlock(new BlockPos(ox + 2, oy + 2, oz + 4), ModBlocks.SMELTING_BENCH.get());
        helper.setBlock(new BlockPos(ox + 5, oy + 2, oz + 3), Blocks.HOPPER.defaultBlockState().setValue(HopperBlock.FACING, Direction.DOWN));
        helper.setBlock(new BlockPos(ox + 2, oy + 1, oz + 2), Blocks.HOPPER.defaultBlockState().setValue(HopperBlock.FACING, Direction.EAST));
        helper.setBlock(new BlockPos(ox + 2, oy + 1, oz + 4), Blocks.HOPPER.defaultBlockState().setValue(HopperBlock.FACING, Direction.EAST));
        helper.setBlock(new BlockPos(ox + 3, oy + 1, oz + 2), Blocks.BARREL);
        helper.setBlock(new BlockPos(ox + 3, oy + 1, oz + 4), Blocks.BARREL);
        helper.setBlock(new BlockPos(ox + 5, oy + 1, oz + 3), ModBlocks.BURNER_CORE.get());

        // Shared wall grille (6,2,4) at 40% and pass-through hopper (6,1,3) facing WEST
        helper.setBlock(new BlockPos(ox + 6, oy + 2, oz + 4), ModBlocks.HEAT_GRILLE.get().defaultBlockState()
                .setValue(HeatGrilleBlock.FACING, Direction.EAST)
                .setValue(HeatGrilleBlock.OPENING, 4));
        helper.setBlock(new BlockPos(ox + 6, oy + 1, oz + 3), Blocks.HOPPER.defaultBlockState()
                .setValue(HopperBlock.FACING, Direction.WEST));

        // Greenhouse crop beds and hoppers
        for (int x : new int[]{8, 9}) {
            for (int z : new int[]{1, 3, 5}) {
                helper.setBlock(new BlockPos(ox + x, oy + 4, oz + z), ModBlocks.CROP_BED.get());
                helper.setBlock(new BlockPos(ox + x, oy + 3, oz + z), Blocks.HOPPER.defaultBlockState().setValue(HopperBlock.FACING, Direction.WEST));
            }
        }
        helper.setBlock(new BlockPos(ox + 7, oy + 3, oz + 1), Blocks.HOPPER.defaultBlockState().setValue(HopperBlock.FACING, Direction.SOUTH));
        helper.setBlock(new BlockPos(ox + 7, oy + 3, oz + 2), Blocks.HOPPER.defaultBlockState().setValue(HopperBlock.FACING, Direction.SOUTH));
        helper.setBlock(new BlockPos(ox + 7, oy + 3, oz + 3), Blocks.HOPPER.defaultBlockState().setValue(HopperBlock.FACING, Direction.DOWN));
        helper.setBlock(new BlockPos(ox + 7, oy + 3, oz + 4), Blocks.HOPPER.defaultBlockState().setValue(HopperBlock.FACING, Direction.NORTH));
        helper.setBlock(new BlockPos(ox + 7, oy + 3, oz + 5), Blocks.HOPPER.defaultBlockState().setValue(HopperBlock.FACING, Direction.NORTH));
        helper.setBlock(new BlockPos(ox + 7, oy + 2, oz + 3), ModBlocks.BIOMASS_DRYER.get());
        helper.setBlock(new BlockPos(ox + 7, oy + 1, oz + 3), Blocks.HOPPER.defaultBlockState().setValue(HopperBlock.FACING, Direction.WEST));
    }

    @GameTest(batch = "accelerated", templateNamespace = SpaceIndustryMod.MOD_ID, template = "empty_16x10x16", timeoutTicks = 180)
    public static void realHopperProduction(GameTestHelper helper) {
        buildSection7(helper, 1, 1, 2);
        ServerLevel level = helper.getLevel();
        BlockPos base = helper.absolutePos(new BlockPos(1, 1, 2));
        BlockPos fire = base.offset(5, 1, 3);
        BlockPos dryer = base.offset(7, 2, 3);
        RoomWorldManager mgr = RoomWorldManager.get(level);
        mgr.forceRescan(List.of(fire, dryer));
        for (BlockPos pos : List.of(fire, dryer, base.offset(2, 2, 2), base.offset(8, 4, 1))) {
            helper.assertTrue(level.getBlockEntity(pos) instanceof WorldlyContainer, "设备必须有真实分面库存 " + pos);
        }
        Container ore = (Container) level.getBlockEntity(base.offset(2, 4, 2));
        Container fuel = (Container) level.getBlockEntity(base.offset(5, 3, 3));
        Container output = (Container) level.getBlockEntity(base.offset(3, 1, 2));
        ore.setItem(0, new ItemStack(Items.RAW_IRON, 2));
        fuel.setItem(0, new ItemStack(Items.COAL, 2));
        for (int x = 8; x <= 9; x++) {
            for (int z : new int[]{1, 5}) {
                if (level.getBlockEntity(base.offset(x, 4, z)) instanceof WorldlyContainer bed) {
                    bed.setItem(0, new ItemStack(Items.WHEAT_SEEDS));
                }
            }
        }
        helper.runAfterDelay(35, () -> {
            helper.assertTrue(ore.isEmpty() && fuel.isEmpty(), "进料漏斗未工作");
            for (int i = 0; i < 420; i++) mgr.stepThermalNetwork(0.25);
            helper.assertTrue(mgr.roomAt(fire).lastTempC > 62, "炉芯没有加热冶炼室");
        });
        helper.runAfterDelay(110, () -> {
            helper.assertTrue(output.countItem(Items.IRON_INGOT) == 3, "两份原铁应交付三锭到成品桶");
            for (int i = 0; i < 136; i++) mgr.stepThermalNetwork(0.25);
            // Let vanilla hoppers carry the actual product across the wall.
        });
        helper.runAfterDelay(155, () -> {
            helper.assertTrue(((Container) level.getBlockEntity(fire)).getItem(1).is(ModItems.BIOMASS_BRIQUETTE.get()), "压块未穿墙回炉");
            for (int i = 0; i < 90; i++) mgr.stepThermalNetwork(0.25);
            helper.assertTrue(level.getBlockEntity(fire).saveWithoutMetadata(level.registryAccess()).getDouble("BioSeconds") > 0, "压块未实际接火");
            helper.succeed();
        });
    }

    @GameTest(templateNamespace = SpaceIndustryMod.MOD_ID, template = "empty_16x10x16")
    public static void unloadedFactorySurvivesRemoteRescan(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        RoomWorldManager mgr = RoomWorldManager.get(level);
        var snapshot = SpaceIndustrySavedData.load(mgr.savedData().save(new CompoundTag(), level.registryAccess()), level.registryAccess());
        BlockPos remote = h.absolutePos(new BlockPos(4000, 2, 4000));
        h.assertTrue(!level.isLoaded(remote), "Expected unloaded test chunk");
        var anchor = NeoForgeWorldView.toVoxelPos(remote);
        snapshot.rooms().add(new SpaceIndustrySavedData.PersistedRoom("offline", RoomStatus.PENDING_UNLOADED,
                120, 0.24, anchor, java.util.Set.of(anchor), true));
        mgr.loadFromSavedData(snapshot);
        mgr.forceRescan(List.of());
        var room = mgr.roomAt(remote);
        h.assertTrue(room != null && room.frozen && room.storedHeatU == 120 && room.anchor.equals(anchor),
                "Unloaded factory lost its anchor or stored heat");
        h.assertTrue(!level.isLoaded(remote), "Must not force a chunk load");
        snapshot.rooms().removeLast();
        mgr.loadFromSavedData(snapshot);
        mgr.forceRescan(List.of());
        h.succeed();
    }

    @GameTest(templateNamespace = SpaceIndustryMod.MOD_ID, template = "empty_16x10x16")
    public static void machineLoot(GameTestHelper h) {
        BlockPos pos = h.absolutePos(new BlockPos(2, 2, 2));
        for (Block block : List.of(ModBlocks.BURNER_CORE.get(), ModBlocks.SMELTING_BENCH.get(),
                ModBlocks.BIOMASS_DRYER.get(), ModBlocks.CROP_BED.get(), ModBlocks.HEAT_GRILLE.get(), ModBlocks.THERMAL_DUCT.get())) {
            var drops = Block.getDrops(block.defaultBlockState(), h.getLevel(), pos, null);
            h.assertTrue(drops.size() == 1 && drops.getFirst().is(block.asItem()), "Missing block drop " + block);
        }
        h.succeed();
    }

    @GameTest(templateNamespace = SpaceIndustryMod.MOD_ID, template = "empty_16x10x16")
    public static void inventoryAndFuelReload(GameTestHelper h) {
        buildSection7(h, 1, 1, 2);
        ServerLevel level = h.getLevel();
        BlockPos bench = h.absolutePos(new BlockPos(3, 3, 4));
        BlockPos fire = h.absolutePos(new BlockPos(6, 2, 5));
        RoomWorldManager mgr = RoomWorldManager.get(level);
        mgr.forceRescan(List.of(fire));
        var machine = (WorldlyContainer) level.getBlockEntity(bench);
        var burner = (WorldlyContainer) level.getBlockEntity(fire);
        Player player = h.makeMockPlayer(GameType.SURVIVAL);
        var hit = new BlockHitResult(bench.getCenter(), Direction.NORTH, bench, false);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.RAW_IRON, 2));
        level.getBlockState(bench).useItemOn(player.getMainHandItem(), level, player, InteractionHand.MAIN_HAND, hit);
        h.assertTrue(player.getMainHandItem().isEmpty() && machine.countItem(Items.RAW_IRON) == 2, "Hand deposit");
        machine.setItem(1, new ItemStack(Items.IRON_INGOT, 62));
        burner.setItem(0, new ItemStack(Items.COAL));
        mgr.injectHeat(fire, 6000);
        mgr.stepThermalNetwork(.25);
        h.assertTrue(machine.countItem(Items.RAW_IRON) == 2, "Output cannot fit batch");
        machine.removeItem(1, 62);
        mgr.stepThermalNetwork(.25);
        h.assertTrue(machine.isEmpty(), "Locked ore must not be accessible");
        var tags = level.registryAccess();
        var benchTag = level.getBlockEntity(bench).saveWithoutMetadata(tags);
        var burnerTag = level.getBlockEntity(fire).saveWithoutMetadata(tags);
        h.assertTrue(benchTag.contains("Locked") && benchTag.getDouble("Progress") > 0, "Missing batch");
        assertNear(h, burnerTag.getDouble("Remaining"), 79.5, 1e-6, "Remaining fuel");
        double stored = mgr.roomAt(fire).storedHeatU;
        var reloaded = SpaceIndustrySavedData.load(mgr.savedData().save(new CompoundTag(), tags), tags);
        mgr.loadFromSavedData(reloaded);
        level.getBlockEntity(bench).loadWithComponents(benchTag, tags);
        level.getBlockEntity(fire).loadWithComponents(burnerTag, tags);
        h.assertTrue(!burner.canPlaceItemThroughFace(0, new ItemStack(Items.COAL), Direction.UP), "Unverified I/O");
        mgr.stepThermalNetwork(.25);
        mgr.forceRescan(List.of(fire));
        assertNear(h, mgr.roomAt(fire).storedHeatU, stored, 1e-6, "Reloaded stored heat");
        for (int i = 0; i < 80; i++) mgr.stepThermalNetwork(.25);
        assertNear(h, level.getBlockEntity(fire).saveWithoutMetadata(tags).getDouble("Remaining"), 59.5, 1e-6, "No offline burn");
        level.getBlockState(bench).useWithoutItem(level, player, hit);
        h.assertTrue(player.getInventory().countItem(Items.IRON_INGOT) == 3 && machine.removeItem(1, 1).isEmpty(),
                "Hand collection must leave nothing for simultaneous hopper pull");
        h.assertTrue(mgr.maxSubstepResidualPerSec() < .01, "Production heat imbalance");
        h.succeed();
    }

    private static void assertNear(GameTestHelper helper, double actual, double expected, double eps, String msg) {
        if (Math.abs(actual - expected) > eps) {
            helper.fail(msg + " (expected " + expected + ", actual " + actual + ")");
        }
    }

    @GameTest(templateNamespace = SpaceIndustryMod.MOD_ID, template = "empty_16x10x16")
    public static void testSection7DoubleRoomScan(GameTestHelper helper) {
        int ox = 1, oy = 1, oz = 2;
        buildSection7(helper, ox, oy, oz);

        ServerLevel level = helper.getLevel();
        RoomWorldManager mgr = RoomWorldManager.get(level);
        BlockPos burnerWorld = helper.absolutePos(new BlockPos(ox + 5, oy + 1, oz + 3));
        BlockPos dryerWorld = helper.absolutePos(new BlockPos(ox + 7, oy + 2, oz + 3));
        BlockPos grilleWorld = helper.absolutePos(new BlockPos(ox + 6, oy + 2, oz + 4));

        RoomScanner.ScanNetworkResult net = mgr.forceRescan(List.of(burnerWorld, dryerWorld));
        RoomWorldManager.RuntimeRoom west = mgr.roomAt(burnerWorld);
        RoomWorldManager.RuntimeRoom east = mgr.roomAt(dryerWorld);
        if (west == null || east == null) {
            helper.fail("Expected both smelting and greenhouse rooms to be detected");
            return;
        }
        helper.assertTrue(west.status == RoomStatus.CLOSED && west.voxels.size() == 100, "West room must be CLOSED with 100 voxels, got " + west.status + " / " + west.voxels.size());
        helper.assertTrue(east.status == RoomStatus.CLOSED && east.voxels.size() == 100, "East room must be CLOSED with 100 voxels, got " + east.status + " / " + east.voxels.size());
        assertNear(helper, west.scan.exposedConductance(), 4.64, 1e-6, "West exposed conductance");
        assertNear(helper, east.scan.exposedConductance(), 8.64, 1e-6, "East exposed conductance");
        helper.assertTrue(east.scan.bedSkylights().size() == 6 && east.scan.bedSkylights().values().stream().allMatch(SkylightResult::seesSky),
                "All 6 greenhouse beds must see sky, got: " + east.scan.bedSkylights().values());
        helper.assertTrue(west.scan.smelterClearances().size() == 2 && west.scan.smelterClearances().values().stream().allMatch(c -> c.ok()),
                "Both smelters must have clear horizontal space");
        helper.assertTrue(net.confirmedPassThroughHoppers().contains(NeoForgeWorldView.toVoxelPos(helper.absolutePos(new BlockPos(ox + 6, oy + 1, oz + 3)))),
                "Pass-through hopper at (6,1,3) must be confirmed");

        // Inject heat into west room and step 1 second (4 substeps)
        mgr.injectHeat(burnerWorld, 120.0 * 50.0); // 70C
        double eastBefore = east.lastTempC;
        for (int i = 0; i < 4; i++) {
            mgr.stepThermalNetwork(0.25);
        }
        helper.assertTrue(east.lastTempC > eastBefore, "Greenhouse must warm up through 40% grille");
        RoomWorldManager.GrilleFlow gf = mgr.grilleFlowAt(grilleWorld);
        helper.assertTrue(gf != null && Math.abs(gf.powerAToB()) > 1.0, "Active grille flow must be recorded");
        helper.assertTrue(mgr.maxSubstepResidualPerSec() < 0.01, "Residual must be < 0.01 U/s, got " + mgr.maxSubstepResidualPerSec());
        helper.succeed();
    }

    @GameTest(templateNamespace = SpaceIndustryMod.MOD_ID, template = "empty_16x10x16")
    public static void testT11PerBedSkylightAllFiveCases(GameTestHelper helper) {
        // Interior x=2..8, y=2..6, z=2..4; roof at y=7
        for (int x = 1; x <= 9; x++) {
            for (int y = 1; y <= 7; y++) {
                for (int z = 1; z <= 5; z++) {
                    boolean shell = (x == 1 || x == 9 || y == 1 || y == 7 || z == 1 || z == 5);
                    helper.setBlock(new BlockPos(x, y, z), shell ? Blocks.STONE_BRICKS : Blocks.AIR);
                }
            }
        }
        // Case 1: clear/stained glass roof -> sees sky (1.0)
        BlockPos bed1 = new BlockPos(2, 2, 3);
        helper.setBlock(bed1, ModBlocks.CROP_BED.get());
        helper.setBlock(new BlockPos(2, 7, 3), Blocks.LIME_STAINED_GLASS);

        // Case 2: upper crop bed blocks lower bed
        BlockPos bed2Low = new BlockPos(3, 2, 3);
        BlockPos bed2High = new BlockPos(3, 4, 3);
        helper.setBlock(bed2Low, ModBlocks.CROP_BED.get());
        helper.setBlock(bed2High, ModBlocks.CROP_BED.get());
        helper.setBlock(new BlockPos(3, 7, 3), Blocks.GLASS);

        // Case 3: interior solid block blocks bed
        BlockPos bed3 = new BlockPos(4, 2, 3);
        helper.setBlock(bed3, ModBlocks.CROP_BED.get());
        helper.setBlock(new BlockPos(4, 5, 3), Blocks.STONE_BRICKS);
        helper.setBlock(new BlockPos(4, 7, 3), Blocks.GLASS);

        // Case 4: tinted glass roof (T4 heat, NO skylight)
        BlockPos bed4 = new BlockPos(5, 2, 3);
        helper.setBlock(bed4, ModBlocks.CROP_BED.get());
        helper.setBlock(new BlockPos(5, 7, 3), Blocks.TINTED_GLASS);

        // Case 5: roof glass with opaque block above roof
        BlockPos bed5 = new BlockPos(6, 2, 3);
        helper.setBlock(bed5, ModBlocks.CROP_BED.get());
        helper.setBlock(new BlockPos(6, 7, 3), Blocks.GLASS);
        helper.setBlock(new BlockPos(6, 9, 3), Blocks.BRICKS);

        RoomScanner scanner = new RoomScanner(RoomWorldManager.get(helper.getLevel()).params());
        ScannedRoom room = scanner.scanRoom(new NeoForgeWorldView(helper.getLevel()), NeoForgeWorldView.toVoxelPos(helper.absolutePos(bed1)));
        helper.assertTrue(room.status() == RoomStatus.CLOSED, "Skylight test room must be CLOSED");

        SkylightResult s1 = room.bedSkylights().get(NeoForgeWorldView.toVoxelPos(helper.absolutePos(bed1)));
        SkylightResult s2 = room.bedSkylights().get(NeoForgeWorldView.toVoxelPos(helper.absolutePos(bed2Low)));
        SkylightResult s2Top = room.bedSkylights().get(NeoForgeWorldView.toVoxelPos(helper.absolutePos(bed2High)));
        SkylightResult s3 = room.bedSkylights().get(NeoForgeWorldView.toVoxelPos(helper.absolutePos(bed3)));
        SkylightResult s4 = room.bedSkylights().get(NeoForgeWorldView.toVoxelPos(helper.absolutePos(bed4)));
        SkylightResult s5 = room.bedSkylights().get(NeoForgeWorldView.toVoxelPos(helper.absolutePos(bed5)));

        helper.assertTrue(s1.seesSky() && s1.multiplier() == 1.0,
                "Case 1 stained glass must see sky, got: " + s1);
        helper.assertTrue(!s2.seesSky() && s2.multiplier() == 0.15 && s2.blockerPos().equals(NeoForgeWorldView.toVoxelPos(helper.absolutePos(bed2High))), "Case 2 lower bed blocked by upper bed");
        helper.assertTrue(s2Top.seesSky(), "Case 2 upper bed must see sky");
        helper.assertTrue(!s3.seesSky() && s3.blockerPos().equals(NeoForgeWorldView.toVoxelPos(helper.absolutePos(new BlockPos(4, 5, 3)))), "Case 3 blocked by solid block");
        helper.assertTrue(!s4.seesSky() && s4.blockerPos().equals(NeoForgeWorldView.toVoxelPos(helper.absolutePos(new BlockPos(5, 7, 3)))), "Case 4 tinted glass must block skylight");
        helper.assertTrue(!s5.seesSky() && s5.blockerPos().equals(NeoForgeWorldView.toVoxelPos(helper.absolutePos(new BlockPos(6, 9, 3)))), "Case 5 block above roof glass must block skylight");
        helper.succeed();
    }

    @GameTest(templateNamespace = SpaceIndustryMod.MOD_ID, template = "empty_16x10x16")
    public static void testBreachAndResealRecovery(GameTestHelper helper) {
        for (int x = 2; x <= 6; x++) {
            for (int y = 1; y <= 5; y++) {
                for (int z = 2; z <= 6; z++) {
                    boolean shell = (x == 2 || x == 6 || y == 1 || y == 5 || z == 2 || z == 6);
                    helper.setBlock(new BlockPos(x, y, z), shell ? Blocks.BRICKS : Blocks.AIR);
                }
            }
        }
        BlockPos burner = new BlockPos(4, 2, 4);
        helper.setBlock(burner, ModBlocks.BURNER_CORE.get());
        BlockPos burnerAbs = helper.absolutePos(burner);

        RoomWorldManager mgr = RoomWorldManager.get(helper.getLevel());
        mgr.forceRescan(List.of(burnerAbs));
        RoomWorldManager.RuntimeRoom r = mgr.roomAt(burnerAbs);
        helper.assertTrue(r != null && r.status == RoomStatus.CLOSED, "Room must start CLOSED");

        mgr.injectHeat(burnerAbs, 3000.0);
        double breachBefore = mgr.savedData().totalBreachHeat();

        // Break one wall block -> breach
        helper.setBlock(new BlockPos(2, 2, 4), Blocks.AIR);
        mgr.forceRescan(List.of(burnerAbs));
        RoomWorldManager.RuntimeRoom breached = mgr.roomAt(burnerAbs);
        helper.assertTrue(breached != null && breached.status == RoomStatus.BREACHED, "Room must become BREACHED");
        helper.assertTrue(breached.storedHeatU == 0.0, "Breached room stored heat must drop to 0");
        assertNear(helper, mgr.savedData().totalBreachHeat() - breachBefore, 3000.0, 1e-6, "Breach heat released");

        // Reseal wall -> fresh CLOSED room at 20C
        helper.setBlock(new BlockPos(2, 2, 4), Blocks.BRICKS);
        mgr.forceRescan(List.of(burnerAbs));
        RoomWorldManager.RuntimeRoom resealed = mgr.roomAt(burnerAbs);
        helper.assertTrue(resealed != null && resealed.status == RoomStatus.CLOSED, "Resealed room must be CLOSED");
        assertNear(helper, resealed.lastTempC, 20.0, 1e-6, "Resealed room starts at ambient 20C");
        helper.succeed();
    }

    @GameTest(templateNamespace = SpaceIndustryMod.MOD_ID, template = "empty_20x12x20")
    public static void testVolumeLimit2048And2049(GameTestHelper helper) {
        // Interior 16x8x16 = 2048 voxels: x=1..16, y=1..8, z=1..16; shell x=0..17, y=0..9, z=0..17
        for (int x = 0; x <= 17; x++) {
            for (int y = 0; y <= 9; y++) {
                for (int z = 0; z <= 17; z++) {
                    boolean shell = (x == 0 || x == 17 || y == 0 || y == 9 || z == 0 || z == 17);
                    helper.setBlock(new BlockPos(x, y, z), shell ? Blocks.BRICKS : Blocks.AIR);
                }
            }
        }
        BlockPos seed = helper.absolutePos(new BlockPos(1, 1, 1));
        RoomScanner scanner = new RoomScanner(RoomWorldManager.get(helper.getLevel()).params());
        ScannedRoom r2048 = scanner.scanRoom(new NeoForgeWorldView(helper.getLevel()), NeoForgeWorldView.toVoxelPos(seed));
        helper.assertTrue(r2048.status() == RoomStatus.CLOSED && r2048.voxels().size() == 2048,
                "2048-voxel room must be CLOSED, got " + r2048.status() + " size=" + r2048.voxels().size());

        // Expand by 1 voxel at (17,1,1) -> 2049
        helper.setBlock(new BlockPos(17, 1, 1), Blocks.AIR);
        helper.setBlock(new BlockPos(18, 1, 1), Blocks.BRICKS);
        ScannedRoom r2049 = scanner.scanRoom(new NeoForgeWorldView(helper.getLevel()), NeoForgeWorldView.toVoxelPos(seed));
        helper.assertTrue(r2049.status() == RoomStatus.OVER_LIMIT_OR_OPEN,
                "2049-voxel room must stop at OVER_LIMIT_OR_OPEN, got " + r2049.status());
        helper.succeed();
    }

    @GameTest(templateNamespace = SpaceIndustryMod.MOD_ID, template = "empty_16x10x16")
    public static void testSavedDataReloadIdempotence(GameTestHelper helper) {
        for (int x = 3; x <= 7; x++) {
            for (int y = 1; y <= 4; y++) {
                for (int z = 3; z <= 7; z++) {
                    boolean shell = (x == 3 || x == 7 || y == 1 || y == 4 || z == 3 || z == 7);
                    helper.setBlock(new BlockPos(x, y, z), shell ? Blocks.STONE_BRICKS : Blocks.AIR);
                }
            }
        }
        BlockPos burnerAbs = helper.absolutePos(new BlockPos(5, 2, 5));
        helper.setBlock(new BlockPos(5, 2, 5), ModBlocks.BURNER_CORE.get());

        ServerLevel level = helper.getLevel();
        RoomWorldManager mgr = RoomWorldManager.get(level);
        mgr.forceRescan(List.of(burnerAbs));
        mgr.injectHeat(burnerAbs, 2160.0);

        // Save to NBT and reload into a fresh SavedData instance
        CompoundTag savedTag = mgr.savedData().save(new CompoundTag(), level.registryAccess());
        SpaceIndustrySavedData reloaded = SpaceIndustrySavedData.load(savedTag, level.registryAccess());
        double constructionBefore = mgr.savedData().totalConstructionHeat();
        double breachBefore = mgr.savedData().totalBreachHeat();

        mgr.loadFromSavedData(reloaded);
        mgr.forceRescan(List.of(burnerAbs));

        RoomWorldManager.RuntimeRoom after = mgr.roomAt(burnerAbs);
        helper.assertTrue(after != null && after.status == RoomStatus.CLOSED, "Reloaded room must verify CLOSED");
        assertNear(helper, after.storedHeatU, 2160.0, 1e-6, "Reload must preserve exact stored heat");
        assertNear(helper, mgr.savedData().totalConstructionHeat(), constructionBefore, 1e-9, "Unchanged reload must add 0 construction heat");
        assertNear(helper, mgr.savedData().totalBreachHeat(), breachBefore, 1e-9, "Unchanged reload must add 0 breach heat");
        helper.succeed();
    }

    @GameTest(templateNamespace = SpaceIndustryMod.MOD_ID, template = "empty_16x10x16")
    public static void testAnalyzerAndGrilleInteraction(GameTestHelper helper) {
        buildSection7(helper, 1, 1, 2);
        BlockPos grilleRel = new BlockPos(7, 3, 6);
        BlockPos grilleAbs = helper.absolutePos(grilleRel);
        BlockPos bedAbs = helper.absolutePos(new BlockPos(9, 5, 3));
        Player player = helper.makeMockPlayer(GameType.SURVIVAL);

        // Starting opening is 4 (40%); right-click increments to 5 (50%)
        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(grilleAbs), Direction.UP, grilleAbs, false);
        helper.getLevel().getBlockState(grilleAbs).useWithoutItem(helper.getLevel(), player, hit);
        helper.assertTrue(helper.getBlockState(grilleRel).getValue(HeatGrilleBlock.OPENING) == 5, "Right-click must increment grille to 50%");

        // Clamp upper bound at 10 (100%)
        for (int i = 0; i < 8; i++) {
            helper.getLevel().getBlockState(grilleAbs).useWithoutItem(helper.getLevel(), player, hit);
        }
        helper.assertTrue(helper.getBlockState(grilleRel).getValue(HeatGrilleBlock.OPENING) == 10, "Grille must clamp at 100%");

        // Analyzer report on greenhouse crop bed and preview on empty space
        RoomWorldManager mgr = RoomWorldManager.get(helper.getLevel());
        mgr.forceRescan(List.of(helper.absolutePos(new BlockPos(6, 2, 5)), bedAbs));
        List<String> bedReport = mgr.buildAnalyzerReport(bedAbs);
        helper.assertTrue(bedReport.stream().anyMatch(s -> s.contains("见天")), "Analyzer report on sunlit bed must mention 见天");

        // Verify sneak-toggle on analyzer item succeeds
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(ModItems.ENGINEERING_ANALYZER.get()));
        player.setShiftKeyDown(true);
        boolean toggled = mgr.toggleHeatView(player.getUUID());
        helper.assertTrue(toggled, "Heat-flow view toggle must switch on");

        // Sneak-right-click decrements grille down and clamps at 0
        helper.getLevel().getBlockState(grilleAbs).useWithoutItem(helper.getLevel(), player, hit);
        helper.assertTrue(helper.getBlockState(grilleRel).getValue(HeatGrilleBlock.OPENING) == 10, "Analyzer must not adjust grille");
        player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        for (int i = 0; i < 12; i++) {
            helper.getLevel().getBlockState(grilleAbs).useWithoutItem(helper.getLevel(), player, hit);
        }
        helper.assertTrue(helper.getBlockState(grilleRel).getValue(HeatGrilleBlock.OPENING) == 0, "Grille must clamp at 0%");
        helper.succeed();
    }
}
