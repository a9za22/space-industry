package com.spaceindustry.neoforge.gametest;

import com.spaceindustry.core.spatial.RoomScanner;
import com.spaceindustry.core.spatial.RoomStatus;
import com.spaceindustry.core.spatial.ScannedRoom;
import com.spaceindustry.core.spatial.SkylightResult;
import com.spaceindustry.neoforge.SpaceIndustryMod;
import com.spaceindustry.neoforge.block.components.ThermalLouverBlock;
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
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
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

    /**
     * Two reference 100-voxel rooms sharing a T1 brick wall with a 40% heat grille
     * and a controlled pass-through hopper. The east greenhouse has a glass roof
     * over vanilla farmland beds; no retired v0.4 black-box machines are placed.
     */
    private static void buildDoubleRoom(GameTestHelper helper, int ox, int oy, int oz) {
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

        // Shared wall grille (6,2,4) at 40% and pass-through hopper (6,1,3) facing WEST.
        // The hopper's axial sides are storage blocks so RoomScanner confirms the pass-through.
        helper.setBlock(new BlockPos(ox + 6, oy + 2, oz + 4), ModBlocks.THERMAL_LOUVER.get().defaultBlockState()
                .setValue(ThermalLouverBlock.FACING, Direction.EAST)
                .setValue(ThermalLouverBlock.OPENING, 40));
        helper.setBlock(new BlockPos(ox + 6, oy + 1, oz + 3), Blocks.HOPPER.defaultBlockState()
                .setValue(HopperBlock.FACING, Direction.WEST));
        helper.setBlock(new BlockPos(ox + 5, oy + 1, oz + 3), Blocks.BARREL);
        helper.setBlock(new BlockPos(ox + 7, oy + 1, oz + 3), Blocks.BARREL);

        // Vanilla farmland skylight beds with storage support inside the greenhouse.
        for (int x : new int[]{8, 9}) {
            for (int z : new int[]{1, 3, 5}) {
                helper.setBlock(new BlockPos(ox + x, oy + 4, oz + z), Blocks.FARMLAND);
                helper.setBlock(new BlockPos(ox + x, oy + 3, oz + z), Blocks.BARREL);
            }
        }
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
    public static void retainedBlockLoot(GameTestHelper h) {
        BlockPos pos = h.absolutePos(new BlockPos(2, 2, 2));
        for (Block block : List.of(ModBlocks.THERMAL_LOUVER.get(), ModBlocks.THERMAL_DUCT.get())) {
            var drops = Block.getDrops(block.defaultBlockState(), h.getLevel(), pos, null);
            h.assertTrue(drops.size() == 1 && drops.getFirst().is(block.asItem()), "Missing block drop " + block);
        }
        h.succeed();
    }

    private static void assertNear(GameTestHelper helper, double actual, double expected, double eps, String msg) {
        if (Math.abs(actual - expected) > eps) {
            helper.fail(msg + " (expected " + expected + ", actual " + actual + ")");
        }
    }

    @GameTest(templateNamespace = SpaceIndustryMod.MOD_ID, template = "empty_16x10x16")
    public static void testDoubleRoomScanAndGrilleFlow(GameTestHelper helper) {
        int ox = 1, oy = 1, oz = 2;
        buildDoubleRoom(helper, ox, oy, oz);

        ServerLevel level = helper.getLevel();
        RoomWorldManager mgr = RoomWorldManager.get(level);
        mgr.loadFromSavedData(new SpaceIndustrySavedData());
        BlockPos westAnchor = helper.absolutePos(new BlockPos(ox + 5, oy + 2, oz + 3));
        BlockPos eastAnchor = helper.absolutePos(new BlockPos(ox + 8, oy + 2, oz + 3));
        BlockPos grilleWorld = helper.absolutePos(new BlockPos(ox + 6, oy + 2, oz + 4));

        RoomScanner.ScanNetworkResult net = mgr.forceRescan(List.of(westAnchor, eastAnchor));
        RoomWorldManager.RuntimeRoom west = mgr.roomAt(westAnchor);
        RoomWorldManager.RuntimeRoom east = mgr.roomAt(eastAnchor);
        if (west == null || east == null) {
            helper.fail("Expected both west and east rooms to be detected");
            return;
        }
        helper.assertTrue(west.status == RoomStatus.CLOSED && west.voxels.size() == 100,
                "West room must be CLOSED with 100 voxels, got " + west.status + " / " + west.voxels.size());
        helper.assertTrue(east.status == RoomStatus.CLOSED && east.voxels.size() == 100,
                "East room must be CLOSED with 100 voxels, got " + east.status + " / " + east.voxels.size());
        assertNear(helper, west.scan.exposedConductance(), 4.64, 1e-6, "West exposed conductance");
        assertNear(helper, east.scan.exposedConductance(), 8.64, 1e-6, "East exposed conductance");
        helper.assertTrue(east.scan.farmlandSkylights().size() == 6
                        && east.scan.farmlandSkylights().values().stream().allMatch(SkylightResult::seesSky),
                "All 6 greenhouse farmland beds must see sky, got: " + east.scan.farmlandSkylights().values());
        helper.assertTrue(net.confirmedPassThroughHoppers().contains(
                        NeoForgeWorldView.toVoxelPos(helper.absolutePos(new BlockPos(ox + 6, oy + 1, oz + 3)))),
                "Pass-through hopper at (6,1,3) must be confirmed");

        // Inject heat into west room and step 1 second (4 substeps)
        mgr.injectHeat(westAnchor, 120.0 * 50.0); // 70C
        double eastBefore = east.lastTempC;
        for (int i = 0; i < 4; i++) {
            mgr.stepThermalNetwork(0.25);
        }
        helper.assertTrue(east.lastTempC > eastBefore, "Greenhouse must warm up through 40% grille");
        RoomWorldManager.GrilleFlow gf = mgr.grilleFlowAt(grilleWorld);
        helper.assertTrue(gf != null && Math.abs(gf.powerAToB()) > 1.0, "Active grille flow must be recorded");
        helper.assertTrue(mgr.maxSubstepResidualPerSec() < 0.01,
                "Residual must be < 0.01 U/s, got " + mgr.maxSubstepResidualPerSec());
        mgr.loadFromSavedData(new SpaceIndustrySavedData());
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
        helper.setBlock(bed1, Blocks.FARMLAND);
        helper.setBlock(new BlockPos(2, 7, 3), Blocks.LIME_STAINED_GLASS);

        // Case 2: upper farmland blocks lower bed
        BlockPos bed2Low = new BlockPos(3, 2, 3);
        BlockPos bed2High = new BlockPos(3, 4, 3);
        helper.setBlock(bed2Low, Blocks.FARMLAND);
        helper.setBlock(bed2High, Blocks.FARMLAND);
        helper.setBlock(new BlockPos(3, 7, 3), Blocks.GLASS);

        // Case 3: interior solid block blocks bed
        BlockPos bed3 = new BlockPos(4, 2, 3);
        helper.setBlock(bed3, Blocks.FARMLAND);
        helper.setBlock(new BlockPos(4, 5, 3), Blocks.STONE_BRICKS);
        helper.setBlock(new BlockPos(4, 7, 3), Blocks.GLASS);

        // Case 4: tinted glass roof (T4 heat, NO skylight)
        BlockPos bed4 = new BlockPos(5, 2, 3);
        helper.setBlock(bed4, Blocks.FARMLAND);
        helper.setBlock(new BlockPos(5, 7, 3), Blocks.TINTED_GLASS);

        // Case 5: roof glass with opaque block above roof
        BlockPos bed5 = new BlockPos(6, 2, 3);
        helper.setBlock(bed5, Blocks.FARMLAND);
        helper.setBlock(new BlockPos(6, 7, 3), Blocks.GLASS);
        helper.setBlock(new BlockPos(6, 9, 3), Blocks.BRICKS);

        RoomScanner scanner = new RoomScanner(RoomWorldManager.get(helper.getLevel()).params());
        ScannedRoom room = scanner.scanRoom(new NeoForgeWorldView(helper.getLevel()), NeoForgeWorldView.toVoxelPos(helper.absolutePos(bed1)));
        helper.assertTrue(room.status() == RoomStatus.CLOSED, "Skylight test room must be CLOSED");

        SkylightResult s1 = room.farmlandSkylights().get(NeoForgeWorldView.toVoxelPos(helper.absolutePos(bed1)));
        SkylightResult s2 = room.farmlandSkylights().get(NeoForgeWorldView.toVoxelPos(helper.absolutePos(bed2Low)));
        SkylightResult s2Top = room.farmlandSkylights().get(NeoForgeWorldView.toVoxelPos(helper.absolutePos(bed2High)));
        SkylightResult s3 = room.farmlandSkylights().get(NeoForgeWorldView.toVoxelPos(helper.absolutePos(bed3)));
        SkylightResult s4 = room.farmlandSkylights().get(NeoForgeWorldView.toVoxelPos(helper.absolutePos(bed4)));
        SkylightResult s5 = room.farmlandSkylights().get(NeoForgeWorldView.toVoxelPos(helper.absolutePos(bed5)));

        helper.assertTrue(s1 != null && s1.seesSky() && s1.multiplier() == 1.0,
                "Case 1 stained glass must see sky, got: " + s1);
        helper.assertTrue(s2 != null && !s2.seesSky() && s2.multiplier() == 0.15
                        && s2.blockerPos().equals(NeoForgeWorldView.toVoxelPos(helper.absolutePos(bed2High))),
                "Case 2 lower farmland blocked by upper farmland");
        helper.assertTrue(s2Top != null && s2Top.seesSky(), "Case 2 upper farmland must see sky");
        helper.assertTrue(s3 != null && !s3.seesSky()
                        && s3.blockerPos().equals(NeoForgeWorldView.toVoxelPos(helper.absolutePos(new BlockPos(4, 5, 3)))),
                "Case 3 blocked by solid block");
        helper.assertTrue(s4 != null && !s4.seesSky()
                        && s4.blockerPos().equals(NeoForgeWorldView.toVoxelPos(helper.absolutePos(new BlockPos(5, 7, 3)))),
                "Case 4 tinted glass must block skylight");
        helper.assertTrue(s5 != null && !s5.seesSky()
                        && s5.blockerPos().equals(NeoForgeWorldView.toVoxelPos(helper.absolutePos(new BlockPos(6, 9, 3)))),
                "Case 5 block above roof glass must block skylight");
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
        BlockPos anchor = new BlockPos(4, 2, 4);
        helper.setBlock(anchor, Blocks.BARREL);
        BlockPos anchorAbs = helper.absolutePos(anchor);

        RoomWorldManager mgr = RoomWorldManager.get(helper.getLevel());
        mgr.loadFromSavedData(new SpaceIndustrySavedData());
        mgr.forceRescan(List.of(anchorAbs));
        RoomWorldManager.RuntimeRoom r = mgr.roomAt(anchorAbs);
        helper.assertTrue(r != null && r.status == RoomStatus.CLOSED, "Room must start CLOSED");

        mgr.injectHeat(anchorAbs, 3000.0);
        double breachBefore = mgr.savedData().totalBreachHeat();

        // Break one wall block -> breach
        helper.setBlock(new BlockPos(2, 2, 4), Blocks.AIR);
        mgr.forceRescan(List.of(anchorAbs));
        RoomWorldManager.RuntimeRoom breached = mgr.roomAt(anchorAbs);
        helper.assertTrue(breached != null && breached.status == RoomStatus.BREACHED, "Room must become BREACHED");
        helper.assertTrue(breached.storedHeatU == 0.0, "Breached room stored heat must drop to 0");
        assertNear(helper, mgr.savedData().totalBreachHeat() - breachBefore, 3000.0, 1e-6, "Breach heat released");

        // Reseal wall -> fresh CLOSED room at 20C
        helper.setBlock(new BlockPos(2, 2, 4), Blocks.BRICKS);
        mgr.forceRescan(List.of(anchorAbs));
        RoomWorldManager.RuntimeRoom resealed = mgr.roomAt(anchorAbs);
        helper.assertTrue(resealed != null && resealed.status == RoomStatus.CLOSED, "Resealed room must be CLOSED");
        assertNear(helper, resealed.lastTempC, 20.0, 1e-6, "Resealed room starts at ambient 20C");
        mgr.loadFromSavedData(new SpaceIndustrySavedData());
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
        BlockPos anchorAbs = helper.absolutePos(new BlockPos(5, 2, 5));
        helper.setBlock(new BlockPos(5, 2, 5), Blocks.BARREL);

        ServerLevel level = helper.getLevel();
        RoomWorldManager mgr = RoomWorldManager.get(level);
        mgr.loadFromSavedData(new SpaceIndustrySavedData());
        mgr.forceRescan(List.of(anchorAbs));
        mgr.injectHeat(anchorAbs, 2160.0);

        // Save to NBT and reload into a fresh SavedData instance
        CompoundTag savedTag = mgr.savedData().save(new CompoundTag(), level.registryAccess());
        SpaceIndustrySavedData reloaded = SpaceIndustrySavedData.load(savedTag, level.registryAccess());
        double constructionBefore = mgr.savedData().totalConstructionHeat();
        double breachBefore = mgr.savedData().totalBreachHeat();

        mgr.loadFromSavedData(reloaded);
        mgr.forceRescan(List.of(anchorAbs));

        RoomWorldManager.RuntimeRoom after = mgr.roomAt(anchorAbs);
        helper.assertTrue(after != null && after.status == RoomStatus.CLOSED, "Reloaded room must verify CLOSED");
        assertNear(helper, after.storedHeatU, 2160.0, 1e-6, "Reload must preserve exact stored heat");
        assertNear(helper, mgr.savedData().totalConstructionHeat(), constructionBefore, 1e-9, "Unchanged reload must add 0 construction heat");
        assertNear(helper, mgr.savedData().totalBreachHeat(), breachBefore, 1e-9, "Unchanged reload must add 0 breach heat");
        mgr.loadFromSavedData(new SpaceIndustrySavedData());
        helper.succeed();
    }

    @GameTest(templateNamespace = SpaceIndustryMod.MOD_ID, template = "empty_16x10x16")
    public static void testAnalyzerAndGrilleInteraction(GameTestHelper helper) {
        buildDoubleRoom(helper, 1, 1, 2);
        BlockPos grilleRel = new BlockPos(7, 3, 6);
        BlockPos grilleAbs = helper.absolutePos(grilleRel);
        BlockPos bedAbs = helper.absolutePos(new BlockPos(9, 5, 3));
        Player player = helper.makeMockPlayer(GameType.SURVIVAL);
        RoomWorldManager mgr = RoomWorldManager.get(helper.getLevel());
        mgr.loadFromSavedData(new SpaceIndustrySavedData());

        // Starting opening is 40%; right-click increments to 50%
        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(grilleAbs), Direction.UP, grilleAbs, false);
        helper.getLevel().getBlockState(grilleAbs).useWithoutItem(helper.getLevel(), player, hit);
        helper.assertTrue(helper.getBlockState(grilleRel).getValue(ThermalLouverBlock.OPENING) == 50, "Right-click must increment louver to 50%");

        // Clamp upper bound at 100 (100%)
        for (int i = 0; i < 8; i++) {
            helper.getLevel().getBlockState(grilleAbs).useWithoutItem(helper.getLevel(), player, hit);
        }
        helper.assertTrue(helper.getBlockState(grilleRel).getValue(ThermalLouverBlock.OPENING) == 100, "Louver must clamp at 100%");

        // Analyzer report on greenhouse farmland and preview on empty space
        mgr.forceRescan(List.of(helper.absolutePos(new BlockPos(6, 2, 5)), bedAbs));
        List<String> bedReport = mgr.buildAnalyzerReport(bedAbs);
        helper.assertTrue(bedReport.stream().anyMatch(s -> s.contains("见天")), "Analyzer report on sunlit farmland must mention 见天");

        // Verify sneak-toggle on analyzer item succeeds
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(ModItems.ENGINEERING_ANALYZER.get()));
        player.setShiftKeyDown(true);
        boolean toggled = mgr.toggleHeatView(player.getUUID());
        helper.assertTrue(toggled, "Heat-flow view toggle must switch on");

        // Analyzer must not adjust grille
        helper.getLevel().getBlockState(grilleAbs).useWithoutItem(helper.getLevel(), player, hit);
        helper.assertTrue(helper.getBlockState(grilleRel).getValue(ThermalLouverBlock.OPENING) == 100, "Analyzer must not adjust louver");
        player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        for (int i = 0; i < 12; i++) {
            helper.getLevel().getBlockState(grilleAbs).useWithoutItem(helper.getLevel(), player, hit);
        }
        helper.assertTrue(helper.getBlockState(grilleRel).getValue(ThermalLouverBlock.OPENING) == 0, "Louver must clamp at 0%");
        mgr.loadFromSavedData(new SpaceIndustrySavedData());
        helper.succeed();
    }
}
