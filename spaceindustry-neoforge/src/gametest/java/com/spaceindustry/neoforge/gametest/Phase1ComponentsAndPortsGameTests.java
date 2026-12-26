package com.spaceindustry.neoforge.gametest;

import com.spaceindustry.core.config.SimParams;
import com.spaceindustry.core.sim.BurnerState;
import com.spaceindustry.core.sim.FuelType;
import com.spaceindustry.core.spatial.RoomScanner;
import com.spaceindustry.core.spatial.RoomStatus;
import com.spaceindustry.core.spatial.ScannedRoom;
import com.spaceindustry.core.steam.SteamWorkRegime;
import com.spaceindustry.core.thermal.ThermalEdge;
import com.spaceindustry.core.thermal.ThermalNetworkSolver;
import com.spaceindustry.core.world.CellKind;
import com.spaceindustry.core.world.VoxelPos;
import com.spaceindustry.neoforge.SpaceIndustryMod;
import com.spaceindustry.neoforge.block.components.BlackbodyGlow;
import com.spaceindustry.neoforge.block.components.CondenserBankBlockEntity;
import com.spaceindustry.neoforge.block.components.EvaporatorCasingBlockEntity;
import com.spaceindustry.neoforge.block.components.FireboxGrateBlockEntity;
import com.spaceindustry.neoforge.block.components.PressureReliefValveBlockEntity;
import com.spaceindustry.neoforge.block.components.SteamPistonBlockEntity;
import com.spaceindustry.neoforge.block.components.ThermalLouverBlock;
import com.spaceindustry.neoforge.block.components.ThermalLouverBlockEntity;
import com.spaceindustry.neoforge.block.components.WallThermometerBlock;
import com.spaceindustry.neoforge.registry.ModBlocks;
import com.spaceindustry.neoforge.registry.ModItems;
import com.spaceindustry.neoforge.state.RoomWorldManager;
import com.spaceindustry.neoforge.state.SpaceIndustrySavedData;
import com.spaceindustry.neoforge.state.SteamLoopRuntime;
import com.spaceindustry.neoforge.state.SteamLoopTopologyScanner;
import com.spaceindustry.neoforge.world.NeoForgeWorldView;
import com.spaceindustry.neoforge.world.MaterialClassifier;
import com.simibubi.create.api.equipment.goggles.IHaveGoggleInformation;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.kinetics.KineticNetwork;
import com.simibubi.create.content.kinetics.base.IRotate;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.EventHooks;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.IItemHandler;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

@GameTestHolder(SpaceIndustryMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class Phase1ComponentsAndPortsGameTests {
    private Phase1ComponentsAndPortsGameTests() {
    }

    private static final String TEMPLATE = "empty_16x10x16";

    // ------------------------------------------------------------------
    // Shared fixtures
    // ------------------------------------------------------------------

    /**
     * Two sealed 100-voxel rooms sharing a T1 brick wall at local x=6.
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
     * Places one steam loop into the twin-room fixture. The evaporator is mounted
     * in the shared wall (owned by the west room) and the condenser sits directly
     * adjacent on the east side, so the physical steam-component adjacency groups
     * them into one cross-room loop. Piston and relief valve are adjacent on the
     * west side. Optionally adds a second interior evaporator and a second
     * adjacent condenser.
     */
    private static void placeTwinRoomLoop(GameTestHelper h, int ox, int oy, int oz,
                                          boolean secondEvaporator, boolean secondCondenser) {
        placeEvaporatorInWall(h, ox, oy, oz);
        h.setBlock(new BlockPos(ox + 5, oy + 2, oz + 3), ModBlocks.STEAM_PISTON.get().defaultBlockState());
        h.setBlock(new BlockPos(ox + 5, oy + 2, oz + 4), ModBlocks.PRESSURE_RELIEF_VALVE.get().defaultBlockState());
        h.setBlock(new BlockPos(ox + 7, oy + 2, oz + 3), ModBlocks.CONDENSER_BANK.get().defaultBlockState());
        if (secondEvaporator) {
            h.setBlock(new BlockPos(ox + 4, oy + 2, oz + 3), ModBlocks.EVAPORATOR_CASING.get().defaultBlockState());
        }
        if (secondCondenser) {
            h.setBlock(new BlockPos(ox + 7, oy + 2, oz + 4), ModBlocks.CONDENSER_BANK.get().defaultBlockState());
        }
    }

    private static void placeEvaporatorInWall(GameTestHelper h, int ox, int oy, int oz) {
        h.setBlock(new BlockPos(ox + 6, oy + 2, oz + 3), ModBlocks.EVAPORATOR_CASING.get().defaultBlockState());
    }

    private static BlockPos rel(int ox, int oy, int oz, int x, int y, int z) {
        return new BlockPos(ox + x, oy + y, oz + z);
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
                "west room must be CLOSED with 100 voxels, got " + (west == null ? "null" : west.status + "/" + west.voxels.size()));
        h.assertTrue(east != null && east.status == RoomStatus.CLOSED && east.voxels.size() == 100,
                "east room must be CLOSED with 100 voxels, got " + (east == null ? "null" : east.status + "/" + east.voxels.size()));
        return west;
    }

    private static void resetTwinRooms(RoomWorldManager mgr, BlockPos westAnchor, BlockPos eastAnchor,
                                       double westTempC, double eastTempC) {
        SimParams params = mgr.params();
        RoomWorldManager.RuntimeRoom west = mgr.roomAt(westAnchor);
        RoomWorldManager.RuntimeRoom east = mgr.roomAt(eastAnchor);
        west.storedHeatU = west.scan.effectiveHeatCapacityU(params) * (westTempC - params.ambientTempC());
        west.lastTempC = westTempC;
        east.storedHeatU = east.scan.effectiveHeatCapacityU(params) * (eastTempC - params.ambientTempC());
        east.lastTempC = eastTempC;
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

    private static IFluidHandler fluidHandler(ServerLevel level, BlockPos absPos) {
        return level.getCapability(Capabilities.FluidHandler.BLOCK, absPos, Direction.UP);
    }

    private static BlockHitResult hitAt(ServerLevel level, BlockPos absPos) {
        return new BlockHitResult(Vec3.atCenterOf(absPos), Direction.UP, absPos, false);
    }

    private static Player mockSurvivalPlayer(GameTestHelper h) {
        Player player = h.makeMockPlayer(GameType.SURVIVAL);
        player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        player.setShiftKeyDown(false);
        return player;
    }

    private static void assertLoopStateBitsEqual(GameTestHelper h, SteamLoopRuntime.ActiveLoop loop,
                                                 double water, double cond, double high, double low,
                                                 double highU, double lowU, String label) {
        h.assertTrue(Double.doubleToLongBits(loop.state().waterMassKg()) == Double.doubleToLongBits(water),
                label + ": water mass changed to " + loop.state().waterMassKg());
        h.assertTrue(Double.doubleToLongBits(loop.state().condensateMassKg()) == Double.doubleToLongBits(cond),
                label + ": condensate mass changed to " + loop.state().condensateMassKg());
        h.assertTrue(Double.doubleToLongBits(loop.state().highSteamMassKg()) == Double.doubleToLongBits(high),
                label + ": high steam mass changed to " + loop.state().highSteamMassKg());
        h.assertTrue(Double.doubleToLongBits(loop.state().lowSteamMassKg()) == Double.doubleToLongBits(low),
                label + ": low steam mass changed to " + loop.state().lowSteamMassKg());
        h.assertTrue(Double.doubleToLongBits(loop.state().highSteamInternalU()) == Double.doubleToLongBits(highU),
                label + ": high steam U changed to " + loop.state().highSteamInternalU());
        h.assertTrue(Double.doubleToLongBits(loop.state().lowSteamInternalU()) == Double.doubleToLongBits(lowU),
                label + ": low steam U changed to " + loop.state().lowSteamInternalU());
    }

    private static ScannedRoom scannedRoom(Set<VoxelPos> voxels, Set<VoxelPos> evaporators,
                                           Set<VoxelPos> condensers, Set<VoxelPos> pistons,
                                           Set<VoxelPos> reliefValves) {
        VoxelPos min = voxels.stream().min(VoxelPos::compareTo).orElse(new VoxelPos(0, 0, 0));
        return new ScannedRoom(RoomStatus.CLOSED, voxels, min, 0, 0, 0.0, 0, 0,
                Map.of(), Map.of(), Set.of(), Set.of(), List.of(), 0,
                Set.of(), evaporators, condensers, pistons, reliefValves,
                Set.of(), Set.of(), Set.of(), Set.of(), Map.of());
    }

    // ------------------------------------------------------------------
    // Minimal Scenario #2: three-chunk rotating unload / out-of-order double reload
    // ------------------------------------------------------------------

    @GameTest(templateNamespace = SpaceIndustryMod.MOD_ID, template = TEMPLATE)
    public static void threeChunkRotatingUnloadAndOutOfOrderDoubleReloadNoLeak(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        RoomWorldManager mgr = RoomWorldManager.get(level);

        // Unrelated room that must keep ticking while the 3-chunk loop is frozen.
        int ox = 1, oy = 1, oz = 1;
        for (int x = 0; x <= 8; x++) {
            for (int y = 0; y <= 5; y++) {
                for (int z = 0; z <= 8; z++) {
                    boolean shell = (x == 0 || x == 8 || y == 0 || y == 5 || z == 0 || z == 8);
                    h.setBlock(new BlockPos(ox + x, oy + y, oz + z), shell ? Blocks.BRICKS : Blocks.AIR);
                }
            }
        }
        BlockPos unrelatedAnchorAbs = h.absolutePos(new BlockPos(ox + 4, oy + 2, oz + 4));
        mgr.loadFromSavedData(new SpaceIndustrySavedData());
        mgr.forceRescan(List.of(unrelatedAnchorAbs));
        RoomWorldManager.RuntimeRoom unrelated = mgr.roomAt(unrelatedAnchorAbs);
        h.assertTrue(unrelated != null && unrelated.status == RoomStatus.CLOSED && !unrelated.frozen,
                "unrelated room must be CLOSED and active");
        mgr.injectHeat(unrelatedAnchorAbs, 6000.0);
        double unrelatedHeatBefore = unrelated.storedHeatU;
        Set<Long> unrelatedChunks = new HashSet<>();
        for (VoxelPos v : unrelated.voxels) {
            int vcx = v.chunkX();
            int vcz = v.chunkZ();
            unrelatedChunks.add(SteamLoopRuntime.chunkKey(vcx, vcz));
            // Match RuntimeRoom.requiredChunks: border voxels also require the
            // adjacent chunk (its shell wall can live there).
            int lx = Math.floorMod(v.x(), 16);
            int lz = Math.floorMod(v.z(), 16);
            if (lx == 0) unrelatedChunks.add(SteamLoopRuntime.chunkKey(vcx - 1, vcz));
            if (lx == 15) unrelatedChunks.add(SteamLoopRuntime.chunkKey(vcx + 1, vcz));
            if (lz == 0) unrelatedChunks.add(SteamLoopRuntime.chunkKey(vcx, vcz - 1));
            if (lz == 15) unrelatedChunks.add(SteamLoopRuntime.chunkKey(vcx, vcz + 1));
        }

        // A FULL chunk may be outside simulation distance. Keep the unrelated room independent.
        int[] triple = findThreeChunkRow(level, unrelatedChunks, h.absolutePos(new BlockPos(0, 0, 0)));
        h.assertTrue(triple != null, "failed to locate three ticking chunks for the spanning loop");
        int cx0 = triple[0];
        int cz0 = triple[1];
        long[] chunkKeys = new long[]{
                SteamLoopRuntime.chunkKey(cx0, cz0),
                SteamLoopRuntime.chunkKey(cx0 + 1, cz0),
                SteamLoopRuntime.chunkKey(cx0 + 2, cz0)
        };

        // Place evaporator, piston and condenser in chunks A, B and C at y=20
        // (well above the GameTest template grid).
        BlockPos evapAbs = new BlockPos(cx0 * 16 + 8, 20, cz0 * 16 + 8);
        BlockPos pistonAbs = new BlockPos((cx0 + 1) * 16 + 8, 20, cz0 * 16 + 8);
        BlockPos condAbs = new BlockPos((cx0 + 2) * 16 + 8, 20, cz0 * 16 + 8);
        level.setBlock(evapAbs, ModBlocks.EVAPORATOR_CASING.get().defaultBlockState(), Block.UPDATE_CLIENTS);
        level.setBlock(pistonAbs, ModBlocks.STEAM_PISTON.get().defaultBlockState(), Block.UPDATE_CLIENTS);
        level.setBlock(condAbs, ModBlocks.CONDENSER_BANK.get().defaultBlockState(), Block.UPDATE_CLIENTS);
        h.assertTrue(level.getBlockEntity(evapAbs) instanceof EvaporatorCasingBlockEntity,
                "evaporator BE must exist at " + evapAbs);
        h.assertTrue(level.getBlockEntity(pistonAbs) instanceof SteamPistonBlockEntity,
                "piston BE must exist at " + pistonAbs);
        h.assertTrue(level.getBlockEntity(condAbs) instanceof CondenserBankBlockEntity,
                "condenser BE must exist at " + condAbs);

        Set<VoxelPos> portCells = new LinkedHashSet<>(List.of(
                NeoForgeWorldView.toVoxelPos(evapAbs),
                NeoForgeWorldView.toVoxelPos(pistonAbs),
                NeoForgeWorldView.toVoxelPos(condAbs)));
        Set<VoxelPos> chamberCells = new LinkedHashSet<>(portCells);
        chamberCells.add(new VoxelPos(cx0 * 16 + 9, 20, cz0 * 16 + 8));
        chamberCells.add(new VoxelPos((cx0 + 1) * 16 + 9, 20, cz0 * 16 + 8));
        chamberCells.add(new VoxelPos((cx0 + 2) * 16 + 9, 20, cz0 * 16 + 8));
        Set<Long> requiredChunks = SteamLoopRuntime.requiredChunksFor(chamberCells);
        h.assertTrue(requiredChunks.equals(Set.of(chunkKeys[0], chunkKeys[1], chunkKeys[2])),
                "spanning loop requiredChunks must be exactly the three chunks, got " + requiredChunks);

        SteamLoopTopologyScanner.LoopDescriptor descriptor = new SteamLoopTopologyScanner.LoopDescriptor(
                "loop-3chunk", portCells, chamberCells, requiredChunks,
                null, null, null, 1.0, 1, false, 0.0, 4.0, 2.0);
        mgr.steamLoops().applyTopology(List.of(descriptor));
        SteamLoopRuntime.ActiveLoop loop = mgr.steamLoops().loop("loop-3chunk");
        h.assertTrue(loop != null && !loop.frozen(),
                "spanning 3-chunk loop must be active while all three chunks and port BEs are ready");

        resetLoopState(loop, 2.0, 1.5, 1.0, 0.5, 500.0, 200.0);
        IFluidHandler evapHandler = fluidHandler(level, evapAbs);
        IFluidHandler condHandler = fluidHandler(level, condAbs);
        h.assertTrue(evapHandler != null, "evaporator capability must be registered");
        h.assertTrue(condHandler != null, "condenser capability must be registered");
        h.assertTrue(evapHandler.fill(new FluidStack(Fluids.WATER, 1000), IFluidHandler.FluidAction.SIMULATE) == 1000,
                "active evaporator port must preview a fill within its 4000 mB tank cap");
        h.assertTrue(condHandler.drain(new FluidStack(Fluids.WATER, 500), IFluidHandler.FluidAction.SIMULATE).getAmount() == 500,
                "active condenser port must preview draining available condensate");

        // Populate solver metrics for the piston and attach its Create kinetic network.
        mgr.stepThermalNetwork(0.25);
        SteamPistonBlockEntity piston = (SteamPistonBlockEntity) level.getBlockEntity(pistonAbs);
        h.assertTrue(loop.lastRpmTarget() > 0.0 && loop.lastSuOutput() > 0.0,
                "3-chunk loop step must produce positive rpm/SU, got rpm=" + loop.lastRpmTarget()
                        + " su=" + loop.lastSuOutput());
        piston.refreshKinetics();
        KineticNetwork network = piston.getOrCreateNetwork();
        h.assertTrue(network != null, "piston must belong to a Create KineticNetwork");

        double water = loop.state().waterMassKg();
        double cond = loop.state().condensateMassKg();
        double high = loop.state().highSteamMassKg();
        double low = loop.state().lowSteamMassKg();
        double highU = loop.state().highSteamInternalU();
        double lowU = loop.state().lowSteamInternalU();
        long generation = loop.state().generation();

        // Rotate-unload each chunk individually; only the loop freezes, M/U stays bitwise intact,
        // capabilities reject, and the unrelated room keeps ticking.
        for (int i = 0; i < 3; i++) {
            int cx = cx0 + i;
            mgr.onChunkUnload(cx, cz0);
            h.assertTrue(loop.frozen(), "unloading chunk " + i + " must freeze the spanning loop");
            assertLoopStateBitsEqual(h, loop, water, cond, high, low, highU, lowU, "after unloading chunk " + i);
            h.assertTrue(loop.state().generation() == generation,
                    "unloading must not advance topology generation");
            h.assertTrue(evapHandler.fill(new FluidStack(Fluids.WATER, 1000), IFluidHandler.FluidAction.EXECUTE) == 0,
                    "frozen loop evaporator fill must return 0");
            FluidStack drained = condHandler.drain(new FluidStack(Fluids.WATER, 500), IFluidHandler.FluidAction.EXECUTE);
            h.assertTrue(drained.isEmpty(), "frozen loop condenser drain must return empty");
            assertLoopStateBitsEqual(h, loop, water, cond, high, low, highU, lowU, "after rejected port ops chunk " + i);

            RoomWorldManager.RuntimeRoom stillActive = mgr.roomAt(unrelatedAnchorAbs);
            h.assertTrue(stillActive != null && !stillActive.frozen,
                    "unrelated room must not freeze when loop chunk " + i + " unloads");
            double before = stillActive.storedHeatU;
            mgr.stepThermalNetwork(0.25);
            h.assertTrue(stillActive.storedHeatU < before,
                    "unrelated room must keep ticking (heat loss) while loop chunk " + i + " is unloaded");
            mgr.onChunkLoad(cx, cz0);
        }

        h.assertTrue(loop.frozen(), "chunk load alone must not thaw the loop before verified rescan");
        assertLoopStateBitsEqual(h, loop, water, cond, high, low, highU, lowU, "after chunk loads");

        // Out-of-order double reload: C, B, A twice, plus duplicate events.
        int[] reloadOrder = new int[]{cx0 + 2, cx0 + 1, cx0, cx0 + 2, cx0 + 1, cx0};
        for (int cx : reloadOrder) {
            mgr.onChunkLoad(cx, cz0);
        }
        h.assertTrue(mgr.pendingRescanChunks().containsAll(Set.of(chunkKeys[0], chunkKeys[1], chunkKeys[2])),
                "out-of-order reloads must coalesce into pendingRescanChunks for the three loop chunks");
        h.assertTrue(loop.frozen(), "reloads must keep loop frozen until verified topology replay");
        assertLoopStateBitsEqual(h, loop, water, cond, high, low, highU, lowU, "after out-of-order double reload");

        // Piston chunk unload must zero its dynamic kinetic capacity and leave no unloaded capacity.
        mgr.onChunkUnload(cx0 + 1, cz0);
        piston.onChunkUnloaded();
        h.assertTrue(piston.getGeneratedSpeed() == 0.0f,
                "piston must report zero generated speed while its chunk/loop is frozen");
        h.assertTrue(piston.calculateAddedStressCapacity() == 0.0f,
                "piston must report zero added stress capacity while frozen");
        h.assertTrue(readUnloadedCapacity(network) == 0.0f,
                "KineticNetwork.unloadedCapacity must stay 0 when piston chunk unloads, got "
                        + readUnloadedCapacity(network));
        mgr.onChunkLoad(cx0 + 1, cz0);
        for (int cx = cx0; cx <= cx0 + 2; cx++) {
            mgr.onChunkLoad(cx, cz0);
        }

        // Idempotent verified topology replay twice thaws the loop without losing M/U or generation.
        mgr.steamLoops().applyTopology(List.of(descriptor));
        mgr.steamLoops().applyTopology(List.of(descriptor));
        h.assertTrue(mgr.steamLoops().loops().size() == 1
                        && mgr.steamLoops().loop("loop-3chunk") == loop,
                "verified replay must preserve the exact loop instance");
        h.assertTrue(!loop.frozen(), "verified replay must thaw the loop");
        h.assertTrue(loop.state().generation() == generation,
                "idempotent replay must preserve generation");
        assertLoopStateBitsEqual(h, loop, water, cond, high, low, highU, lowU, "after verified double replay");
        mgr.loadFromSavedData(new SpaceIndustrySavedData());
        h.succeed();
    }

    private static float readUnloadedCapacity(KineticNetwork network) {
        try {
            Field field = KineticNetwork.class.getDeclaredField("unloadedCapacity");
            field.setAccessible(true);
            return field.getFloat(network);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("failed to read KineticNetwork.unloadedCapacity", e);
        }
    }

    private static int[] findThreeChunkRow(ServerLevel level, Set<Long> forbidden, BlockPos originAbs) {
        int baseCx = Math.floorDiv(originAbs.getX(), 16);
        int baseCz = Math.floorDiv(originAbs.getZ(), 16);
        for (int dz = -2; dz <= 4; dz++) {
            for (int cx = baseCx - 4; cx <= baseCx + 2; cx++) {
                boolean ok = true;
                for (int i = 0; i < 3; i++) {
                    int ccx = cx + i;
                    long key = SteamLoopRuntime.chunkKey(ccx, baseCz + dz);
                    if (forbidden.contains(key)) {
                        ok = false;
                        break;
                    }
                    if (!level.getChunkSource().isPositionTicking(ChunkPos.asLong(ccx, baseCz + dz))) {
                        ok = false;
                        break;
                    }
                }
                if (ok) {
                    return new int[]{cx, baseCz + dz};
                }
            }
        }
        return null;
    }

    // ------------------------------------------------------------------
    // Minimal Scenario #3: dual condenser ports race for the last 1 mB
    // ------------------------------------------------------------------

    @GameTest(templateNamespace = SpaceIndustryMod.MOD_ID, template = TEMPLATE)
    public static void dualCondenserPortsRaceLast1mB(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        int ox = 1, oy = 1, oz = 2;
        buildDoubleRoom(h, ox, oy, oz);
        placeTwinRoomLoop(h, ox, oy, oz, false, true);
        RoomWorldManager mgr = RoomWorldManager.get(level);
        scanTwinRoom(h, ox, oy, oz);

        BlockPos condAAbs = h.absolutePos(rel(ox, oy, oz, 7, 2, 3));
        BlockPos condBAbs = h.absolutePos(rel(ox, oy, oz, 7, 2, 4));
        SteamLoopRuntime.ActiveLoop loop = mgr.steamLoopAt(condAAbs);
        h.assertTrue(loop != null && mgr.steamLoopAt(condBAbs) == loop,
                "both condenser banks must belong to the same steam loop");
        h.assertTrue(loop.condenserPipes() == 2, "two condenser banks must report 2 pipes, got " + loop.condenserPipes());
        loop.state().setCondensateMassKg(0.001);

        IFluidHandler portA = fluidHandler(level, condAAbs);
        IFluidHandler portB = fluidHandler(level, condBAbs);
        h.assertTrue(portA != null && portB != null, "both condenser ports must expose IFluidHandler");
        FluidStack water = new FluidStack(Fluids.WATER, 1000);

        // SIMULATE on both ports is pure read and does not mutate the tank.
        h.assertTrue(portA.drain(water, IFluidHandler.FluidAction.SIMULATE).getAmount() == 1,
                "port A simulate must preview exactly the last 1 mB");
        h.assertTrue(portB.drain(water, IFluidHandler.FluidAction.SIMULATE).getAmount() == 1,
                "port B simulate must preview exactly the last 1 mB");
        h.assertTrue(Double.doubleToLongBits(loop.state().condensateMassKg()) == Double.doubleToLongBits(0.001),
                "SIMULATE must not mutate M_cond");

        // Both ports drain in the same tick: only one may take the whole 1 mB.
        int drainedA = portA.drain(water, IFluidHandler.FluidAction.EXECUTE).getAmount();
        int drainedB = portB.drain(water, IFluidHandler.FluidAction.EXECUTE).getAmount();
        h.assertTrue(drainedA + drainedB == 1,
                "total drained across racing condenser ports must be exactly 1 mB, got " + drainedA + "+" + drainedB);
        h.assertTrue(loop.state().condensateMassKg() == 0.0,
                "M_cond must be exactly drained to 0, got " + loop.state().condensateMassKg());
        h.assertTrue(portA.drain(water, IFluidHandler.FluidAction.SIMULATE).isEmpty()
                        && portB.drain(water, IFluidHandler.FluidAction.SIMULATE).isEmpty(),
                "empty M_cond must drain empty");
        mgr.loadFromSavedData(new SpaceIndustrySavedData());
        h.succeed();
    }

    // ------------------------------------------------------------------
    // Piston zero-RPM / zero-deltaP reports zero base capacity
    // ------------------------------------------------------------------

    @GameTest(templateNamespace = SpaceIndustryMod.MOD_ID, template = TEMPLATE)
    public static void pistonZeroRpmReportsZeroBaseCap(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        int ox = 1, oy = 1, oz = 2;
        buildDoubleRoom(h, ox, oy, oz);
        placeTwinRoomLoop(h, ox, oy, oz, false, false);
        RoomWorldManager mgr = RoomWorldManager.get(level);
        RoomWorldManager.RuntimeRoom west = scanTwinRoom(h, ox, oy, oz);
        h.assertTrue(west != null, "west room must exist");

        BlockPos pistonAbs = h.absolutePos(rel(ox, oy, oz, 5, 2, 3));
        BlockPos westAnchorAbs = h.absolutePos(rel(ox, oy, oz, 2, 1, 2));
        BlockPos eastAnchorAbs = h.absolutePos(rel(ox, oy, oz, 9, 1, 2));
        SteamPistonBlockEntity piston = (SteamPistonBlockEntity) level.getBlockEntity(pistonAbs);
        h.assertTrue(piston != null, "steam piston BE must exist");
        SteamLoopRuntime.ActiveLoop loop = mgr.steamLoopAt(pistonAbs);
        h.assertTrue(loop != null, "piston must belong to a steam loop");

        // Before any committed solver step, no rpm/SU is reported.
        h.assertTrue(piston.getGeneratedSpeed() == 0.0f, "unstepped piston must report 0 RPM");
        h.assertTrue(piston.calculateAddedStressCapacity() == 0.0f, "unstepped piston must report 0 base capacity");

        // Zero-deltaP loop: no steam, ambient rooms -> target RPM is 0.
        resetLoopState(loop, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0);
        resetTwinRooms(mgr, westAnchorAbs, eastAnchorAbs, 20.0, 20.0);
        mgr.stepThermalNetwork(0.25);
        h.assertTrue(loop.lastRpmTarget() == 0.0, "zero-deltaP loop must target 0 RPM");
        h.assertTrue(piston.getGeneratedSpeed() == 0.0f, "zero-deltaP piston must report 0 RPM");
        h.assertTrue(piston.calculateAddedStressCapacity() == 0.0f, "zero-deltaP piston must report 0 capacity");

        // Positive-deltaP normal run reports positive RPM and SU/|RPM| base capacity.
        resetLoopState(loop, 20.0, 0.0, 1.0, 0.0, 500.0, 0.0);
        resetTwinRooms(mgr, westAnchorAbs, eastAnchorAbs, 130.0, 20.0);
        mgr.stepThermalNetwork(0.25);
        h.assertTrue(loop.lastRpmTarget() > 0.0, "normal loop must target positive RPM, got " + loop.lastRpmTarget());
        h.assertTrue(loop.lastSuOutput() > 0.0, "normal loop must produce positive SU, got " + loop.lastSuOutput());
        float expectedSpeed = (float) loop.lastRpmTarget();
        float expectedCap = (float) loop.lastBaseCapacity();
        h.assertTrue(Math.abs(piston.getGeneratedSpeed() - expectedSpeed) < 1e-3f,
                "piston must report solver RPM " + expectedSpeed + ", got " + piston.getGeneratedSpeed());
        h.assertTrue(Math.abs(piston.calculateAddedStressCapacity() - expectedCap) < 1e-3f,
                "piston must report baseCap = SU/|RPM| = " + expectedCap
                        + ", got " + piston.calculateAddedStressCapacity());
        h.assertTrue(Math.abs(expectedCap - (float) (loop.lastSuOutput() / Math.abs(loop.lastRpmTarget()))) < 1e-4f,
                "baseCap must equal SU_output / |RPM|");

        // Overload stall regime forces zero RPM and zero capacity even with charged steam.
        loop.setRegime(SteamWorkRegime.OVERLOAD_STALL);
        resetLoopState(loop, 20.0, 0.0, 1.0, 0.0, 500.0, 0.0);
        resetTwinRooms(mgr, westAnchorAbs, eastAnchorAbs, 130.0, 20.0);
        mgr.stepThermalNetwork(0.25);
        h.assertTrue(loop.lastRpmTarget() == 0.0, "stalled piston must target 0 RPM");
        h.assertTrue(loop.lastSuOutput() == 0.0, "stalled piston must produce 0 SU");
        h.assertTrue(piston.getGeneratedSpeed() == 0.0f, "stalled piston must report 0 generated speed");
        h.assertTrue(piston.calculateAddedStressCapacity() == 0.0f, "stalled piston must report 0 base capacity");
        mgr.loadFromSavedData(new SpaceIndustrySavedData());
        h.succeed();
    }

    // ------------------------------------------------------------------
    // Single port removal / move preserves surviving loop, invalidates stale caps
    // ------------------------------------------------------------------

    @GameTest(templateNamespace = SpaceIndustryMod.MOD_ID, template = TEMPLATE)
    public static void singlePortRemovalOrMovePreservesSurvivingLoopAndInvalidatesCap(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        int ox = 1, oy = 1, oz = 2;
        buildDoubleRoom(h, ox, oy, oz);
        placeTwinRoomLoop(h, ox, oy, oz, true, false); // two evaporator casings
        RoomWorldManager mgr = RoomWorldManager.get(level);
        scanTwinRoom(h, ox, oy, oz);

        BlockPos evap1Abs = h.absolutePos(rel(ox, oy, oz, 6, 2, 3));
        BlockPos evap2Abs = h.absolutePos(rel(ox, oy, oz, 4, 2, 3));
        BlockPos westAnchorAbs = h.absolutePos(rel(ox, oy, oz, 2, 1, 2));
        BlockPos eastAnchorAbs = h.absolutePos(rel(ox, oy, oz, 9, 1, 2));
        SteamLoopRuntime.ActiveLoop loop = mgr.steamLoopAt(evap1Abs);
        h.assertTrue(loop != null && mgr.steamLoopAt(evap2Abs) == loop,
                "both evaporator casings must belong to the same loop");
        h.assertTrue(Math.round(loop.plateArea()) == 2, "two evaporator casings must report area 2");
        long generationBefore = loop.state().generation();

        IFluidHandler oldHandler = fluidHandler(level, evap1Abs);
        h.assertTrue(oldHandler != null, "evaporator casing must expose a FluidHandler");
        int filled = oldHandler.fill(new FluidStack(Fluids.WATER, 2000), IFluidHandler.FluidAction.EXECUTE);
        h.assertTrue(filled == 2000, "first 2000 mB fill must succeed, got " + filled);
        h.assertTrue(loop.state().waterMassKg() == 2.0, "M_water must be 2.0 kg after 2000 mB");

        // Break the second evaporator casing: drops are only the block item, never whole-loop water.
        BlockState evap2State = level.getBlockState(evap2Abs);
        List<ItemStack> drops = Block.getDrops(evap2State, level, evap2Abs, null);
        h.assertTrue(drops.size() == 1 && drops.getFirst().is(ModItems.EVAPORATOR_CASING.get())
                        && drops.getFirst().getCount() == 1,
                "breaking evaporator must drop only its block item, got " + drops);
        h.assertTrue(level.destroyBlock(evap2Abs, false), "destroying second evaporator casing must succeed");
        h.assertTrue(loop.state().waterMassKg() == 2.0,
                "port teardown must not drop or mutate whole-loop water");
        h.assertTrue(oldHandler.fill(new FluidStack(Fluids.WATER, 100), IFluidHandler.FluidAction.EXECUTE) == 0
                        || mgr.steamLoopAt(evap1Abs) == null,
                "removed port must not silently change loop state");

        mgr.forceRescan(List.of(westAnchorAbs, eastAnchorAbs));
        SteamLoopRuntime.ActiveLoop surviving = mgr.steamLoopAt(evap1Abs);
        h.assertTrue(surviving != null && mgr.steamLoops().loops().size() == 1,
                "single evaporator removal must keep exactly one surviving loop");
        h.assertTrue(surviving.state().waterMassKg() == 2.0,
                "surviving loop must retain 2.0 kg water, got " + surviving.state().waterMassKg());
        h.assertTrue(surviving.state().generation() == generationBefore + 1,
                "1:1 port edit must advance generation by exactly 1");
        h.assertTrue(Math.round(surviving.plateArea()) == 1,
                "surviving loop must report 1 evaporator casing, got " + surviving.plateArea());

        // Held stale capability reference self-checks generation and rejects further fills.
        int staleFill = oldHandler.fill(new FluidStack(Fluids.WATER, 500), IFluidHandler.FluidAction.EXECUTE);
        h.assertTrue(staleFill == 0, "stale capability must reject fill after generation advance, got " + staleFill);
        h.assertTrue(surviving.state().waterMassKg() == 2.0,
                "stale capability must not mutate surviving loop water");
        IFluidHandler fresh = fluidHandler(level, evap1Abs);
        h.assertTrue(fresh != null && fresh.fill(new FluidStack(Fluids.WATER, 500), IFluidHandler.FluidAction.EXECUTE) == 500,
                "fresh capability for surviving port must accept fill");
        h.assertTrue(surviving.state().waterMassKg() == 2.5,
                "surviving loop must accumulate fresh fill to 2.5 kg");

        // Move the second evaporator to a new adjacent interior cell and rescan.
        BlockPos movedAbs = h.absolutePos(rel(ox, oy, oz, 5, 2, 2));
        level.setBlock(movedAbs, ModBlocks.EVAPORATOR_CASING.get().defaultBlockState(), Block.UPDATE_CLIENTS);
        mgr.forceRescan(List.of(westAnchorAbs, eastAnchorAbs));
        SteamLoopRuntime.ActiveLoop movedLoop = mgr.steamLoopAt(evap1Abs);
        h.assertTrue(movedLoop != null && mgr.steamLoops().loops().size() == 1,
                "moving evaporator must keep one surviving loop");
        h.assertTrue(movedLoop.state().waterMassKg() == 2.5,
                "moving a port must preserve surviving loop water, got " + movedLoop.state().waterMassKg());
        h.assertTrue(movedLoop.portCells().contains(NeoForgeWorldView.toVoxelPos(movedAbs)),
                "moved evaporator must be indexed as a loop port");
        h.assertTrue(oldHandler.fill(new FluidStack(Fluids.WATER, 100), IFluidHandler.FluidAction.SIMULATE) == 0,
                "original stale capability must stay invalid after the move");
        mgr.loadFromSavedData(new SpaceIndustrySavedData());
        h.succeed();
    }

    // ------------------------------------------------------------------
    // Full condensate tank stalls piston in cold 20C room
    // ------------------------------------------------------------------

    @GameTest(templateNamespace = SpaceIndustryMod.MOD_ID, template = TEMPLATE)
    public static void fullCondensateTankStallsPistonInColdRoom(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        int ox = 1, oy = 1, oz = 2;
        buildDoubleRoom(h, ox, oy, oz);
        placeTwinRoomLoop(h, ox, oy, oz, false, false);
        RoomWorldManager mgr = RoomWorldManager.get(level);
        scanTwinRoom(h, ox, oy, oz);

        BlockPos evapAbs = h.absolutePos(rel(ox, oy, oz, 6, 2, 3));
        BlockPos pistonAbs = h.absolutePos(rel(ox, oy, oz, 5, 2, 3));
        BlockPos westAnchorAbs = h.absolutePos(rel(ox, oy, oz, 2, 1, 2));
        BlockPos eastAnchorAbs = h.absolutePos(rel(ox, oy, oz, 9, 1, 2));
        SteamLoopRuntime.ActiveLoop loop = mgr.steamLoopAt(evapAbs);
        h.assertTrue(loop != null, "loop must exist for twin-room steam fixture");
        SteamPistonBlockEntity piston = (SteamPistonBlockEntity) level.getBlockEntity(pistonAbs);
        h.assertTrue(piston != null, "piston BE must exist");
        double condCapKg = loop.condenserPipes() * mgr.params().steamParams().condCapKgPerPipe();
        h.assertTrue(condCapKg > 0.0, "condenser capacity must be positive");

        int steps = 24;

        // Baseline: empty condensate tank, cold room held at 20 C, hot room held at 130 C.
        resetLoopState(loop, 50.0, 0.0, 1.0, 0.0, 500.0, 0.0);
        double baselineSu = 0.0;
        double baselinePLow = 0.0;
        for (int i = 0; i < steps; i++) {
            resetTwinRooms(mgr, westAnchorAbs, eastAnchorAbs, 130.0, 20.0);
            mgr.stepThermalNetwork(0.25);
            baselineSu = loop.lastSuOutput();
            baselinePLow = loop.state().gaugePressureLowKpa(mgr.params().steamParams());
        }
        h.assertTrue(baselineSu > 0.0, "baseline loop must produce positive SU, got " + baselineSu);

        // Full condensate tank: M_cond pinned at cap; cold room still at 20 C.
        resetLoopState(loop, 50.0, condCapKg, 1.0, 0.0, 500.0, 0.0);
        double fullSu = 0.0;
        double fullPLow = 0.0;
        for (int i = 0; i < steps; i++) {
            resetTwinRooms(mgr, westAnchorAbs, eastAnchorAbs, 130.0, 20.0);
            mgr.stepThermalNetwork(0.25);
            fullSu = loop.lastSuOutput();
            fullPLow = loop.state().gaugePressureLowKpa(mgr.params().steamParams());
        }
        h.assertTrue(loop.state().condensateMassKg() == condCapKg,
                "full condensate tank must remain pinned at cap " + condCapKg
                        + ", got " + loop.state().condensateMassKg());
        h.assertTrue(fullPLow > baselinePLow,
                "full condensate tank must raise P_low: baseline=" + baselinePLow + " full=" + fullPLow);
        h.assertTrue(fullSu < baselineSu,
                "full condensate tank must collapse piston SU: baseline=" + baselineSu + " full=" + fullSu);
        h.assertTrue(Math.abs(piston.getGeneratedSpeed() - (float) loop.lastRpmTarget()) < 1e-3f,
                "piston generated speed must reflect the stalled loop RPM");
        h.assertTrue(piston.calculateAddedStressCapacity() == 0.0f
                        || Math.abs(piston.calculateAddedStressCapacity() - (float) loop.lastBaseCapacity()) < 1e-3f,
                "piston base capacity must stay consistent with last committed metrics");
        mgr.loadFromSavedData(new SpaceIndustrySavedData());
        h.succeed();
    }

    // ------------------------------------------------------------------
    // Wall thermometer comparator output scales monotonically with room temperature
    // ------------------------------------------------------------------

    @GameTest(templateNamespace = SpaceIndustryMod.MOD_ID, template = TEMPLATE)
    public static void wallThermometerComparatorOutputsRoomTempRatio(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        int ox = 1, oy = 1, oz = 2;
        // Sealed 5x3x5 interior room.
        for (int x = 0; x <= 6; x++) {
            for (int y = 0; y <= 4; y++) {
                for (int z = 0; z <= 6; z++) {
                    boolean shell = (x == 0 || x == 6 || y == 0 || y == 4 || z == 0 || z == 6);
                    h.setBlock(new BlockPos(ox + x, oy + y, oz + z), shell ? Blocks.BRICKS : Blocks.AIR);
                }
            }
        }
        BlockPos thermometerRel = new BlockPos(ox + 3, oy + 2, oz + 3);
        h.setBlock(thermometerRel, ModBlocks.WALL_THERMOMETER.get().defaultBlockState());
        BlockPos anchorAbs = h.absolutePos(new BlockPos(ox + 2, oy + 1, oz + 2));
        BlockPos thermometerAbs = h.absolutePos(thermometerRel);

        RoomWorldManager mgr = RoomWorldManager.get(level);
        mgr.loadFromSavedData(new SpaceIndustrySavedData());
        mgr.forceRescan(List.of(anchorAbs));
        RoomWorldManager.RuntimeRoom room = mgr.roomAt(anchorAbs);
        h.assertTrue(room != null && room.status == RoomStatus.CLOSED,
                "thermometer room must be CLOSED");
        double capacity = room.scan.effectiveHeatCapacityU(mgr.params());

        BlockState state = level.getBlockState(thermometerAbs);
        h.assertTrue(state.hasAnalogOutputSignal(), "wall thermometer must expose an analog output signal");

        double[] temps = new double[]{20.0, 60.0, 100.0, 140.0, 160.0};
        int[] outputs = new int[temps.length];
        double currentTemp = 20.0;
        for (int i = 0; i < temps.length; i++) {
            mgr.injectHeat(anchorAbs, capacity * (temps[i] - currentTemp));
            currentTemp = temps[i];
            outputs[i] = level.getBlockState(thermometerAbs).getAnalogOutputSignal(level, thermometerAbs);
        }
        h.assertTrue(outputs[0] == 0, "room at ambient 20 C must output 0, got " + outputs[0]);
        h.assertTrue(outputs[outputs.length - 1] == 15,
                "room >= 150 C must output full comparator 15, got " + outputs[outputs.length - 1]);
        int strictIncreases = 0;
        for (int i = 1; i < outputs.length; i++) {
            h.assertTrue(outputs[i] >= outputs[i - 1],
                    "comparator output must be monotonically non-decreasing: " + java.util.Arrays.toString(outputs));
            if (outputs[i] > outputs[i - 1]) {
                strictIncreases++;
            }
        }
        h.assertTrue(strictIncreases >= 3,
                "comparator output must scale across the temperature range, got " + java.util.Arrays.toString(outputs));
        h.assertTrue(outputs[1] >= 3 && outputs[1] <= 6,
                "60 C room should map into the 3..6 band, got " + outputs[1]);
        h.assertTrue(outputs[2] >= 9 && outputs[2] <= 12,
                "100 C room should map into the 9..12 band, got " + outputs[2]);
        h.assertTrue(outputs[3] >= 13 && outputs[3] <= 14,
                "140 C room should map into the 13..14 band, got " + outputs[3]);
        h.assertTrue(WallThermometerBlock.analogOutputForTempC(20.0) == 0
                        && WallThermometerBlock.analogOutputForTempC(160.0) == 15,
                "temperature ratio helper must clamp ambient to 0 and >=150 C to 15");
        mgr.loadFromSavedData(new SpaceIndustrySavedData());
        h.succeed();
    }

    // ------------------------------------------------------------------
    // M3: independent loops stay distinct across a louver and when sharing a room
    // ------------------------------------------------------------------

    @GameTest(templateNamespace = SpaceIndustryMod.MOD_ID, template = TEMPLATE)
    public static void separateLoopsAcrossLouverStayDistinct(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        int ox = 1, oy = 1, oz = 2;
        buildDoubleRoom(h, ox, oy, oz);
        // Shared-wall thermal louver linking the two rooms thermally.
        h.setBlock(rel(ox, oy, oz, 6, 2, 1), ModBlocks.THERMAL_LOUVER.get().defaultBlockState()
                .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.EAST)
                .setValue(ThermalLouverBlock.OPENING, 40));

        // Independent loop entirely inside each room (evaporator-piston-condenser chain).
        BlockPos westEvapRel = rel(ox, oy, oz, 2, 1, 2);
        h.setBlock(westEvapRel, ModBlocks.EVAPORATOR_CASING.get().defaultBlockState());
        h.setBlock(rel(ox, oy, oz, 3, 1, 2), ModBlocks.STEAM_PISTON.get().defaultBlockState());
        h.setBlock(rel(ox, oy, oz, 4, 1, 2), ModBlocks.CONDENSER_BANK.get().defaultBlockState());
        BlockPos eastEvapRel = rel(ox, oy, oz, 8, 1, 2);
        h.setBlock(eastEvapRel, ModBlocks.EVAPORATOR_CASING.get().defaultBlockState());
        h.setBlock(rel(ox, oy, oz, 9, 1, 2), ModBlocks.STEAM_PISTON.get().defaultBlockState());
        h.setBlock(rel(ox, oy, oz, 10, 1, 2), ModBlocks.CONDENSER_BANK.get().defaultBlockState());

        RoomWorldManager mgr = RoomWorldManager.get(level);
        mgr.loadFromSavedData(new SpaceIndustrySavedData());
        BlockPos westAnchorAbs = h.absolutePos(rel(ox, oy, oz, 2, 3, 3));
        BlockPos eastAnchorAbs = h.absolutePos(rel(ox, oy, oz, 9, 3, 3));
        RoomScanner.ScanNetworkResult net = mgr.forceRescan(List.of(westAnchorAbs, eastAnchorAbs));
        RoomWorldManager.RuntimeRoom west = mgr.roomAt(westAnchorAbs);
        RoomWorldManager.RuntimeRoom east = mgr.roomAt(eastAnchorAbs);
        h.assertTrue(west != null && west.status == RoomStatus.CLOSED && west.voxels.size() == 100,
                "west room must stay CLOSED with 100 voxels");
        h.assertTrue(east != null && east.status == RoomStatus.CLOSED && east.voxels.size() == 100,
                "east room must stay CLOSED with 100 voxels");
        h.assertTrue(net.directGrilles().size() == 1,
                "louver must produce one directGrille link between the rooms, got " + net.directGrilles().size());

        h.assertTrue(mgr.steamLoops().loops().size() == 2,
                "two independent loops connected only by a louver must stay 2 distinct loops, got "
                        + mgr.steamLoops().loops().size());
        SteamLoopRuntime.ActiveLoop westLoop = mgr.steamLoopAt(h.absolutePos(westEvapRel));
        SteamLoopRuntime.ActiveLoop eastLoop = mgr.steamLoopAt(h.absolutePos(eastEvapRel));
        h.assertTrue(westLoop != null && eastLoop != null && westLoop != eastLoop,
                "each room must own its own loop");
        h.assertTrue(westLoop.hotRoomId().equals(west.roomId)
                        && westLoop.coldRoomId().equals(west.roomId)
                        && westLoop.pistonRoomId().equals(west.roomId),
                "west loop must be coupled only to the west room");
        h.assertTrue(eastLoop.hotRoomId().equals(east.roomId)
                        && eastLoop.coldRoomId().equals(east.roomId)
                        && eastLoop.pistonRoomId().equals(east.roomId),
                "east loop must be coupled only to the east room");
        h.assertTrue(westLoop.portCells().size() == 3 && eastLoop.portCells().size() == 3,
                "each loop must own exactly 3 physically adjacent component ports");
        for (VoxelPos cell : westLoop.portCells()) {
            h.assertTrue(!eastLoop.portCells().contains(cell), "loop port sets must be disjoint");
        }
        h.assertTrue(westLoop.chamberCells().containsAll(west.voxels)
                        && !westLoop.chamberCells().containsAll(east.voxels),
                "west loop chamber cells must stay within the west room only");
        mgr.loadFromSavedData(new SpaceIndustrySavedData());
        h.succeed();
    }

    @GameTest(templateNamespace = SpaceIndustryMod.MOD_ID, template = TEMPLATE)
    public static void scannerGroupsByPhysicalAdjacencyNotRoomLinks(GameTestHelper h) {
        SteamLoopTopologyScanner scanner = new SteamLoopTopologyScanner();
        SimParams params = SimParams.defaults();

        // Two complete independent loops sharing one CLOSED room, physically separated.
        Set<VoxelPos> sharedVoxels = new LinkedHashSet<>();
        for (int x = 0; x <= 15; x++) {
            sharedVoxels.add(new VoxelPos(x, 1, 1));
        }
        Set<VoxelPos> evaps = Set.of(new VoxelPos(1, 1, 1), new VoxelPos(11, 1, 1));
        Set<VoxelPos> pistons = Set.of(new VoxelPos(2, 1, 1), new VoxelPos(12, 1, 1));
        Set<VoxelPos> condensers = Set.of(new VoxelPos(3, 1, 1), new VoxelPos(13, 1, 1));
        ScannedRoom sharedRoom = scannedRoom(sharedVoxels, evaps, condensers, pistons, Set.of());
        RoomScanner.ScanNetworkResult net = new RoomScanner.ScanNetworkResult(
                List.of(sharedRoom), List.of(), List.of(), List.of());
        List<SteamLoopTopologyScanner.LoopDescriptor> descs =
                scanner.scan(params, net, List.of("shared-room"), List.of());
        h.assertTrue(descs.size() == 2,
                "two physically separate loops sharing a room must yield 2 descriptors, got " + descs.size());
        h.assertTrue(!descs.get(0).loopId().equals(descs.get(1).loopId()),
                "independent loops must have distinct deterministic loopIds");
        for (SteamLoopTopologyScanner.LoopDescriptor d : descs) {
            h.assertTrue("shared-room".equals(d.hotRoomId())
                            && "shared-room".equals(d.coldRoomId())
                            && "shared-room".equals(d.pistonRoomId()),
                    "each loop must reference the shared room roles");
            h.assertTrue(d.portCells().size() == 3 && d.condenserPipes() == 1 && d.plateArea() == 1.0,
                    "each loop must contain its own 3 adjacent ports");
        }
        h.assertTrue(java.util.Collections.disjoint(
                        descs.get(0).portCells(), descs.get(1).portCells()),
                "shared-room loops must not share port cells");

        // Two loops in separate rooms connected only by a thermal room link (louver) stay distinct.
        Set<VoxelPos> roomAVoxels = new LinkedHashSet<>(List.of(
                new VoxelPos(1, 1, 1), new VoxelPos(2, 1, 1), new VoxelPos(3, 1, 1)));
        Set<VoxelPos> roomBVoxels = new LinkedHashSet<>(List.of(
                new VoxelPos(11, 1, 1), new VoxelPos(12, 1, 1), new VoxelPos(13, 1, 1)));
        ScannedRoom roomA = scannedRoom(roomAVoxels,
                Set.of(new VoxelPos(1, 1, 1)), Set.of(new VoxelPos(3, 1, 1)),
                Set.of(new VoxelPos(2, 1, 1)), Set.of());
        ScannedRoom roomB = scannedRoom(roomBVoxels,
                Set.of(new VoxelPos(11, 1, 1)), Set.of(new VoxelPos(13, 1, 1)),
                Set.of(new VoxelPos(12, 1, 1)), Set.of());
        RoomScanner.ScanNetworkResult twoRooms = new RoomScanner.ScanNetworkResult(
                List.of(roomA, roomB), List.of(), List.of(), List.of());
        List<SteamLoopTopologyScanner.LoopDescriptor> louverLinked = scanner.scan(
                params, twoRooms, List.of("room-a", "room-b"),
                List.of(new SteamLoopTopologyScanner.RoomLink(0, 1)));
        h.assertTrue(louverLinked.size() == 2,
                "thermal room links (louver/grille/duct) must not merge independent steam loops, got "
                        + louverLinked.size());

        // Cross-room physical adjacency (evaporator in shared wall touching condenser across the wall)
        // joins both rooms into one loop with hot and cold room roles.
        Set<VoxelPos> hotVoxels = new LinkedHashSet<>(List.of(new VoxelPos(5, 2, 3), new VoxelPos(5, 2, 4)));
        Set<VoxelPos> coldVoxels = new LinkedHashSet<>(List.of(new VoxelPos(7, 2, 3), new VoxelPos(7, 2, 4)));
        ScannedRoom hotRoom = scannedRoom(hotVoxels,
                Set.of(new VoxelPos(6, 2, 3)), Set.of(), Set.of(new VoxelPos(5, 2, 3)), Set.of());
        ScannedRoom coldRoom = scannedRoom(coldVoxels,
                Set.of(), Set.of(new VoxelPos(7, 2, 3)), Set.of(), Set.of());
        RoomScanner.ScanNetworkResult cross = new RoomScanner.ScanNetworkResult(
                List.of(hotRoom, coldRoom), List.of(), List.of(), List.of());
        List<SteamLoopTopologyScanner.LoopDescriptor> joined =
                scanner.scan(params, cross, List.of("hot-room", "cold-room"), List.of());
        h.assertTrue(joined.size() == 1,
                "physically adjacent components across a shared wall must form one loop, got " + joined.size());
        h.assertTrue("hot-room".equals(joined.getFirst().hotRoomId())
                        && "cold-room".equals(joined.getFirst().coldRoomId())
                        && "hot-room".equals(joined.getFirst().pistonRoomId()),
                "cross-room loop must assign hot/cold/piston room roles");
        h.assertTrue(joined.getFirst().portCells().size() == 3 && joined.getFirst().condenserPipes() == 1,
                "cross-room loop must include evaporator, piston and condenser");
        h.succeed();
    }

    // ------------------------------------------------------------------
    // All 8 components registered, goggle info, blackbody property, loot & capabilities
    // ------------------------------------------------------------------

    @GameTest(templateNamespace = SpaceIndustryMod.MOD_ID, template = TEMPLATE)
    public static void allEightComponentsRegisteredWithGoggleInfoAndResources(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        List<Block> blocks = List.of(
                ModBlocks.FIREBOX_GRATE.get(),
                ModBlocks.CONDUCTIVE_PLATE.get(),
                ModBlocks.THERMAL_LOUVER.get(),
                ModBlocks.EVAPORATOR_CASING.get(),
                ModBlocks.STEAM_PISTON.get(),
                ModBlocks.PRESSURE_RELIEF_VALVE.get(),
                ModBlocks.CONDENSER_BANK.get(),
                ModBlocks.WALL_THERMOMETER.get());
        for (int i = 0; i < blocks.size(); i++) {
            Block block = blocks.get(i);
            h.assertTrue(block instanceof IHaveGoggleInformation,
                    block + " must implement IHaveGoggleInformation");
            h.assertTrue(block.asItem() != Items.AIR, block + " must have a registered block item");
            BlockPos relPos = new BlockPos(1 + i % 8, 2 + i / 8, 2);
            h.setBlock(relPos, block.defaultBlockState());
            BlockPos absPos = h.absolutePos(relPos);
            BlockEntity be = level.getBlockEntity(absPos);
            h.assertTrue(be instanceof IHaveGoggleInformation,
                    block + " BE must implement IHaveGoggleInformation");
            List<Component> tooltip = new ArrayList<>();
            boolean added = ((IHaveGoggleInformation) be).addToGoggleTooltip(tooltip, false);
            h.assertTrue(added && !tooltip.isEmpty(),
                    block + " goggle tooltip must add at least one line");
            List<ItemStack> drops = Block.getDrops(block.defaultBlockState(), level, absPos, null);
            h.assertTrue(drops.size() == 1 && drops.getFirst().is(block.asItem()),
                    block + " must have a loot-table self drop, got " + drops);
        }

        // Fluid/Item capabilities are registered for the single-responsibility ports.
        BlockPos evapAbs = h.absolutePos(new BlockPos(4, 2, 2));
        BlockPos condAbs = h.absolutePos(new BlockPos(7, 2, 2));
        BlockPos fireboxAbs = h.absolutePos(new BlockPos(1, 2, 2));
        h.assertTrue(level.getCapability(Capabilities.FluidHandler.BLOCK, evapAbs, Direction.UP) != null,
                "evaporator casing must register a FluidHandler capability");
        h.assertTrue(level.getCapability(Capabilities.FluidHandler.BLOCK, condAbs, Direction.UP) != null,
                "condenser bank must register a FluidHandler capability");
        h.assertTrue(level.getCapability(Capabilities.ItemHandler.BLOCK, fireboxAbs, Direction.UP) != null,
                "firebox grate must register an ItemHandler capability");

        // BLACKBODY_LEVEL 0..15 property on conductive_plate, evaporator_casing and firebox_grate.
        for (Block block : List.of(ModBlocks.CONDUCTIVE_PLATE.get(),
                ModBlocks.EVAPORATOR_CASING.get(), ModBlocks.FIREBOX_GRATE.get())) {
            var property = block.getStateDefinition().getProperty("blackbody_level");
            h.assertTrue(property instanceof IntegerProperty ip
                            && ip.getPossibleValues().size() == 16
                            && ip.getPossibleValues().contains(0)
                            && ip.getPossibleValues().contains(15),
                    block + " must expose BLACKBODY_LEVEL 0..15, got " + property);
        }
        h.assertTrue(BlackbodyGlow.levelForTempC(20.0) == 0 && BlackbodyGlow.levelForTempC(44.0) == 0,
                "temperatures below 45 C must map to blackbody level 0");
        int warm = BlackbodyGlow.levelForTempC(70.0);
        int hot = BlackbodyGlow.levelForTempC(100.0);
        int veryHot = BlackbodyGlow.levelForTempC(130.0);
        h.assertTrue(warm >= 3 && warm <= 6, "60-85 C must map to blackbody 3..6, got " + warm);
        h.assertTrue(hot >= 9 && hot <= 12, "85-120 C must map to blackbody 9..12, got " + hot);
        h.assertTrue(veryHot >= 13 && veryHot <= 14, "120-150 C must map to blackbody 13..14, got " + veryHot);
        h.assertTrue(BlackbodyGlow.levelForTempC(150.0) == 15 && BlackbodyGlow.levelForTempC(300.0) == 15,
                ">=150 C must map to blackbody 15");
        h.succeed();
    }

    // ------------------------------------------------------------------
    // Thermal louver manual / redstone / shaft drive + analyzer non-toggle
    // ------------------------------------------------------------------

    @GameTest(templateNamespace = SpaceIndustryMod.MOD_ID, template = TEMPLATE)
    public static void louverManualRedstoneShaftAndAnalyzerInteraction(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos relPos = new BlockPos(2, 2, 2);
        h.setBlock(relPos, ModBlocks.THERMAL_LOUVER.get().defaultBlockState()
                .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.EAST)
                .setValue(ThermalLouverBlock.OPENING, 0));
        BlockPos absPos = h.absolutePos(relPos);
        BlockState state = level.getBlockState(absPos);
        h.assertTrue(state.getBlock() instanceof ThermalLouverBlock, "louver block must be placed");
        h.assertTrue(state.getBlock() instanceof IRotate, "thermal louver must be a Create IRotate kinetic block");
        ThermalLouverBlockEntity be = (ThermalLouverBlockEntity) level.getBlockEntity(absPos);
        h.assertTrue(be != null, "thermal louver BE must exist");
        Player player = mockSurvivalPlayer(h);
        BlockHitResult hit = hitAt(level, absPos);

        h.assertTrue(ThermalLouverBlock.getOpeningFraction(state) == 0.0, "default opening must be 0");
        // Empty-hand right click nudges +10%.
        state.useWithoutItem(level, player, hit);
        h.assertTrue(level.getBlockState(absPos).getValue(ThermalLouverBlock.OPENING) == 10,
                "empty-hand click must nudge opening to 10%");
        // Sneak right click nudges -10%.
        player.setShiftKeyDown(true);
        level.getBlockState(absPos).useWithoutItem(level, player, hit);
        player.setShiftKeyDown(false);
        h.assertTrue(level.getBlockState(absPos).getValue(ThermalLouverBlock.OPENING) == 0,
                "sneak click must nudge opening back to 0%");
        // Two normal clicks to 20%.
        level.getBlockState(absPos).useWithoutItem(level, player, hit);
        level.getBlockState(absPos).useWithoutItem(level, player, hit);
        h.assertTrue(level.getBlockState(absPos).getValue(ThermalLouverBlock.OPENING) == 20,
                "two clicks must reach 20%");
        // Holding engineering_analyzer must NOT toggle.
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(ModItems.ENGINEERING_ANALYZER.get()));
        level.getBlockState(absPos).useWithoutItem(level, player, hit);
        h.assertTrue(level.getBlockState(absPos).getValue(ThermalLouverBlock.OPENING) == 20,
                "holding engineering_analyzer must not toggle the louver");
        // Holding any other item must NOT toggle either.
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.COAL));
        level.getBlockState(absPos).useWithoutItem(level, player, hit);
        h.assertTrue(level.getBlockState(absPos).getValue(ThermalLouverBlock.OPENING) == 20,
                "holding an item must not toggle the louver");
        player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);

        // Analog redstone signal (15) drives 100% opening.
        h.setBlock(new BlockPos(2, 2, 3), Blocks.REDSTONE_BLOCK);
        be.updateOpeningFromDrivers();
        h.assertTrue(level.getBlockState(absPos).getValue(ThermalLouverBlock.OPENING) == 100,
                "redstone signal 15 must drive louver to 100%, got "
                        + level.getBlockState(absPos).getValue(ThermalLouverBlock.OPENING));
        // Remove redstone, drive with Create rotational speed: 64 RPM / 256 max = 25%.
        h.setBlock(new BlockPos(2, 2, 3), Blocks.AIR);
        be.setSpeed(64.0f);
        be.updateOpeningFromDrivers();
        h.assertTrue(level.getBlockState(absPos).getValue(ThermalLouverBlock.OPENING) == 25,
                "64 RPM shaft speed must map to 25% opening, got "
                        + level.getBlockState(absPos).getValue(ThermalLouverBlock.OPENING));
        // Static continuous mappings.
        h.assertTrue(ThermalLouverBlock.openingFromRpm(0.0f) == 0
                        && ThermalLouverBlock.openingFromRpm(128.0f) == 50
                        && ThermalLouverBlock.openingFromRpm(256.0f) == 100
                        && ThermalLouverBlock.openingFromRpm(-64.0f) == 25
                        && ThermalLouverBlock.openingFromRpm(999.0f) == 100,
                "RPM->opening mapping must be continuous and clamped 0..100");
        h.assertTrue(ThermalLouverBlock.openingFromRedstone(0) == 0
                        && ThermalLouverBlock.openingFromRedstone(15) == 100,
                "redstone->opening mapping must span 0..100");
        int mid = ThermalLouverBlock.openingFromRedstone(7);
        h.assertTrue(mid > 40 && mid < 50, "redstone 7 should map to ~47%, got " + mid);
        h.succeed();
    }

    // ------------------------------------------------------------------
    // Evaporator fill-only capped view + condenser drain-only fractional remainder
    // ------------------------------------------------------------------

    @GameTest(templateNamespace = SpaceIndustryMod.MOD_ID, template = TEMPLATE)
    public static void evaporatorFillCapAndCondenserDrainOnlyView(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        int ox = 1, oy = 1, oz = 2;
        buildDoubleRoom(h, ox, oy, oz);
        placeTwinRoomLoop(h, ox, oy, oz, false, false);
        RoomWorldManager mgr = RoomWorldManager.get(level);
        scanTwinRoom(h, ox, oy, oz);
        BlockPos evapAbs = h.absolutePos(rel(ox, oy, oz, 6, 2, 3));
        BlockPos condAbs = h.absolutePos(rel(ox, oy, oz, 7, 2, 3));
        SteamLoopRuntime.ActiveLoop loop = mgr.steamLoopAt(evapAbs);
        h.assertTrue(loop != null, "loop must exist");
        h.assertTrue(Math.round(loop.plateArea()) == 1, "one evaporator casing must cap at 4000 mB");

        IFluidHandler evap = fluidHandler(level, evapAbs);
        IFluidHandler cond = fluidHandler(level, condAbs);
        FluidStack water = new FluidStack(Fluids.WATER, 5000);
        h.assertTrue(evap.getTanks() == 1 && evap.getTankCapacity(0) >= 4000,
                "evaporator tank capacity must cover 4000 mB per casing");
        h.assertTrue(evap.isFluidValid(0, new FluidStack(Fluids.WATER, 1)), "water must be valid");
        h.assertTrue(!evap.isFluidValid(0, new FluidStack(Fluids.LAVA, 1)), "lava must be invalid");
        // Preview is capped by N_evap * 4000 mB headroom.
        h.assertTrue(evap.fill(water, IFluidHandler.FluidAction.SIMULATE) == 4000,
                "fill preview must cap at 4000 mB, got " + evap.fill(water, IFluidHandler.FluidAction.SIMULATE));
        h.assertTrue(loop.state().waterMassKg() == 0.0, "SIMULATE must not mutate M_water");
        h.assertTrue(evap.fill(new FluidStack(Fluids.WATER, 3000), IFluidHandler.FluidAction.EXECUTE) == 3000,
                "3000 mB fill must succeed");
        h.assertTrue(loop.state().waterMassKg() == 3.0, "M_water must be 3.0 kg");
        h.assertTrue(evap.fill(new FluidStack(Fluids.WATER, 3000), IFluidHandler.FluidAction.EXECUTE) == 1000,
                "second fill must be capped by remaining 1000 mB headroom");
        h.assertTrue(loop.state().waterMassKg() == 4.0, "M_water must be capped at 4.0 kg");
        h.assertTrue(evap.fill(water, IFluidHandler.FluidAction.SIMULATE) == 0,
                "full water tank must report zero headroom");
        h.assertTrue(evap.drain(new FluidStack(Fluids.WATER, 100), IFluidHandler.FluidAction.EXECUTE).isEmpty(),
                "evaporator port must be fill-only");
        h.assertTrue(loop.state().waterMassKg() == 4.0, "fill-only port must not drain M_water");

        // Condenser bank is drain-only and keeps fractional sub-mB remainder in M_cond.
        loop.state().setCondensateMassKg(0.0025);
        h.assertTrue(cond.fill(new FluidStack(Fluids.WATER, 1000), IFluidHandler.FluidAction.EXECUTE) == 0,
                "condenser port must reject fill");
        h.assertTrue(loop.state().condensateMassKg() == 0.0025, "rejected fill must not mutate M_cond");
        h.assertTrue(cond.getFluidInTank(0).getAmount() == 2,
                "2.5 mB condensate must expose 2 whole mB, got " + cond.getFluidInTank(0).getAmount());
        FluidStack preview = cond.drain(new FluidStack(Fluids.WATER, 1), IFluidHandler.FluidAction.SIMULATE);
        h.assertTrue(preview.getAmount() == 1 && loop.state().condensateMassKg() == 0.0025,
                "SIMULATE drain must be pure read");
        FluidStack drained = cond.drain(new FluidStack(Fluids.WATER, 1), IFluidHandler.FluidAction.EXECUTE);
        h.assertTrue(drained.getAmount() == 1, "1 mB drain must succeed");
        h.assertTrue(loop.state().condensateMassKg() == 0.0015,
                "M_cond must retain exact 0.0015 kg after draining 1 mB, got " + loop.state().condensateMassKg());
        FluidStack rest = cond.drain(1000, IFluidHandler.FluidAction.EXECUTE);
        h.assertTrue(rest.getAmount() == 1, "remaining 1 whole mB must drain, got " + rest.getAmount());
        h.assertTrue(loop.state().condensateMassKg() == 0.0005,
                "fractional 0.5 mB remainder must stay in M_cond, got " + loop.state().condensateMassKg());
        h.assertTrue(cond.drain(1000, IFluidHandler.FluidAction.EXECUTE).isEmpty(),
                "below 1 mB remainder must not drain");
        h.assertTrue(loop.state().condensateMassKg() == 0.0005, "remainder must be preserved");

        // Zero duplicate BE tank NBT: port BEs persist no tank inventory.
        BlockEntity evapBe = level.getBlockEntity(evapAbs);
        BlockEntity condBe = level.getBlockEntity(condAbs);
        h.assertTrue(evapBe.saveWithoutMetadata(level.registryAccess()).isEmpty(),
                "evaporator BE must not persist duplicate tank NBT");
        h.assertTrue(condBe.saveWithoutMetadata(level.registryAccess()).isEmpty(),
                "condenser BE must not persist duplicate tank NBT");
        mgr.loadFromSavedData(new SpaceIndustrySavedData());
        h.succeed();
    }

    // ------------------------------------------------------------------
    // Firebox grate fuel input, heat injection and one-shot teardown reset
    // ------------------------------------------------------------------

    @GameTest(templateNamespace = SpaceIndustryMod.MOD_ID, template = TEMPLATE)
    public static void fireboxFuelInputAndTeardownClearsState(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        int ox = 1, oy = 1, oz = 2;
        for (int x = 0; x <= 6; x++) {
            for (int y = 0; y <= 4; y++) {
                for (int z = 0; z <= 6; z++) {
                    boolean shell = (x == 0 || x == 6 || y == 0 || y == 4 || z == 0 || z == 6);
                    h.setBlock(new BlockPos(ox + x, oy + y, oz + z), shell ? Blocks.BRICKS : Blocks.AIR);
                }
            }
        }
        BlockPos fireboxRel = new BlockPos(ox + 3, oy + 1, oz + 3);
        BlockPos fireboxAbs = h.absolutePos(fireboxRel);
        h.setBlock(fireboxRel, ModBlocks.FIREBOX_GRATE.get().defaultBlockState());
        BlockPos anchorAbs = h.absolutePos(new BlockPos(ox + 2, oy + 2, oz + 2));
        RoomWorldManager mgr = RoomWorldManager.get(level);
        mgr.loadFromSavedData(new SpaceIndustrySavedData());
        mgr.forceRescan(List.of(anchorAbs));
        RoomWorldManager.RuntimeRoom room = mgr.roomAt(anchorAbs);
        h.assertTrue(room != null && room.status == RoomStatus.CLOSED && !room.frozen,
                "firebox room must be CLOSED and active");

        FireboxGrateBlockEntity be = (FireboxGrateBlockEntity) level.getBlockEntity(fireboxAbs);
        h.assertTrue(be != null, "firebox grate BE must exist");
        // Top/side hopper/chute input through the registered ItemHandler capability.
        IItemHandler itemHandler = level.getCapability(Capabilities.ItemHandler.BLOCK, fireboxAbs, Direction.UP);
        h.assertTrue(itemHandler != null && itemHandler.getSlots() >= 2,
                "firebox must expose an ItemHandler for hopper/chute input");
        ItemStack remainder = itemHandler.insertItem(0, new ItemStack(Items.COAL, 2), false);
        h.assertTrue(remainder.isEmpty(), "top-side coal insertion must be accepted, remainder " + remainder);
        h.assertTrue(be.getItem(0).getCount() == 2 && be.fireboxState().coalSlotCount() == 2,
                "coal slot must hold 2 items");
        ItemStack briqRemainder = itemHandler.insertItem(1, new ItemStack(ModItems.BIOMASS_BRIQUETTE.get(), 1), false);
        h.assertTrue(briqRemainder.isEmpty() && be.fireboxState().briquetteSlotCount() == 1,
                "briquette slot must accept biomass briquette");

        double heatBefore = room.storedHeatU;
        double fuelLedgerBefore = mgr.savedData().fuelHeat();
        be.serverTick();
        h.assertTrue(be.fireboxState().activeFuel() == FuelType.BRIQUETTE,
                "burner must ignite the priority briquette on first server tick");
        h.assertTrue(be.fireboxState().coalSlotCount() == 2 && be.fireboxState().briquetteSlotCount() == 0,
                "ignition must consume exactly one briquette while leaving the two unignited coal alone");
        h.assertTrue(room.storedHeatU > heatBefore && mgr.savedData().fuelHeat() > fuelLedgerBefore,
                "firebox tick must inject real fuel heat into its CLOSED room");

        // Force smothering at >=150 C, then capture the underlying BurnerState reference.
        BurnerState retainedBurner = be.fireboxState().burner();
        be.fireboxState().tick(0.05, 160.0, false, false, 1.0);
        h.assertTrue(retainedBurner.isSmothered() && retainedBurner.activeFuel() == FuelType.BRIQUETTE,
                "burner must be lit and smothered before teardown");
        h.assertTrue(retainedBurner.briquetteBurnedSeconds() > 0.0, "pre-teardown burner stats must be non-zero");

        h.assertTrue(level.destroyBlock(fireboxAbs, false), "breaking firebox must succeed");
        h.assertTrue(be.fireboxState().isRemoved(), "teardown must mark FireboxGrateState removed");
        // Retained references must never leak stale lit fuel / smothered / stats state.
        h.assertTrue(retainedBurner.activeFuel() == FuelType.NONE
                        && retainedBurner.remainingFuelSeconds() == 0.0
                        && !retainedBurner.isSmothered()
                        && retainedBurner.coalBuffer() == 0
                        && retainedBurner.briquetteBuffer() == 0
                        && retainedBurner.coalBurnedSeconds() == 0.0,
                "onRemoved() must reset the underlying BurnerState (retained ref leaked stale state)");
        h.assertTrue(be.fireboxState().coalSlotCount() == 0 && be.fireboxState().briquetteSlotCount() == 0,
                "removed firebox slots must read empty");
        // Only the 2 unignited coal items drop; the lit briquette is never refunded.
        int droppedCoal = 0;
        int droppedBriquette = 0;
        AABB box = new AABB(fireboxAbs).inflate(2.0);
        for (ItemEntity entity : level.getEntitiesOfClass(ItemEntity.class, box)) {
            ItemStack s = entity.getItem();
            if (s.is(Items.COAL)) {
                droppedCoal += s.getCount();
            } else if (s.is(ModItems.BIOMASS_BRIQUETTE.get())) {
                droppedBriquette += s.getCount();
            }
        }
        h.assertTrue(droppedCoal == 2,
                "teardown must drop the 2 unignited coal items, got " + droppedCoal);
        h.assertTrue(droppedBriquette == 0,
                "teardown must not refund the lit briquette, got " + droppedBriquette);
        // One-shot: a second teardown call must not duplicate anything.
        be.teardownOnce();
        h.assertTrue(be.fireboxState().coalSlotCount() == 0 && be.fireboxState().briquetteSlotCount() == 0,
                "second teardown must be a no-op");
        mgr.loadFromSavedData(new SpaceIndustrySavedData());
        h.succeed();
    }

    // ------------------------------------------------------------------
    // Pressure relief valve adjustable setpoint on right-click
    // ------------------------------------------------------------------

    @GameTest(templateNamespace = SpaceIndustryMod.MOD_ID, template = TEMPLATE)
    public static void reliefValveRightClickAdjustsSetpoint(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        int ox = 1, oy = 1, oz = 2;
        buildDoubleRoom(h, ox, oy, oz);
        placeTwinRoomLoop(h, ox, oy, oz, false, false);
        RoomWorldManager mgr = RoomWorldManager.get(level);
        scanTwinRoom(h, ox, oy, oz);
        BlockPos valveAbs = h.absolutePos(rel(ox, oy, oz, 5, 2, 4));
        BlockPos evapAbs = h.absolutePos(rel(ox, oy, oz, 6, 2, 3));
        SteamLoopRuntime.ActiveLoop loop = mgr.steamLoopAt(evapAbs);
        PressureReliefValveBlockEntity valve = (PressureReliefValveBlockEntity) level.getBlockEntity(valveAbs);
        h.assertTrue(loop != null && valve != null, "relief valve and steam loop must exist");
        double defaultSetpoint = mgr.params().steamParams().pReliefDefaultKpa();
        valve.syncSetpoint();
        h.assertTrue(valve.setpointKpa() == defaultSetpoint,
                "valve default setpoint must equal P_relief default " + defaultSetpoint
                        + ", got " + valve.setpointKpa());
        h.assertTrue(loop.reliefSetpointKpa() == defaultSetpoint,
                "loop must adopt valve default setpoint");

        Player player = mockSurvivalPlayer(h);
        BlockHitResult hit = hitAt(level, valveAbs);
        level.getBlockState(valveAbs).useWithoutItem(level, player, hit);
        h.assertTrue(valve.setpointKpa() == defaultSetpoint + 50.0,
                "right-click must raise relief setpoint by 50 kPa, got " + valve.setpointKpa());
        h.assertTrue(loop.reliefSetpointKpa() == defaultSetpoint + 50.0,
                "loop relief setpoint must follow the valve, got " + loop.reliefSetpointKpa());
        player.setShiftKeyDown(true);
        level.getBlockState(valveAbs).useWithoutItem(level, player, hit);
        player.setShiftKeyDown(false);
        h.assertTrue(valve.setpointKpa() == defaultSetpoint,
                "sneak right-click must lower relief setpoint back, got " + valve.setpointKpa());
        List<Component> tooltip = new ArrayList<>();
        h.assertTrue(valve.addToGoggleTooltip(tooltip, false) && !tooltip.isEmpty(),
                "relief valve must provide goggle tooltip lines");
        mgr.loadFromSavedData(new SpaceIndustrySavedData());
        h.succeed();
    }

    // ------------------------------------------------------------------
    // F-2/O4: conductive plates counted once globally in RoomWorldManager
    // ------------------------------------------------------------------

    @GameTest(templateNamespace = SpaceIndustryMod.MOD_ID, template = TEMPLATE)
    public static void conductivePlateConductsOnceGloballyInThermalStep(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        int ox = 1, oy = 1, oz = 2;
        buildDoubleRoom(h, ox, oy, oz);
        h.setBlock(rel(ox, oy, oz, 6, 2, 3), ModBlocks.CONDUCTIVE_PLATE.get().defaultBlockState());
        // Also replace one west exterior shell brick with a conductive plate.
        h.setBlock(rel(ox, oy, oz, 0, 2, 3), ModBlocks.CONDUCTIVE_PLATE.get().defaultBlockState());
        RoomWorldManager mgr = RoomWorldManager.get(level);
        RoomWorldManager.RuntimeRoom west = scanTwinRoom(h, ox, oy, oz);
        h.assertTrue(west != null, "west room must exist");
        BlockPos westAnchorAbs = h.absolutePos(rel(ox, oy, oz, 2, 1, 2));
        BlockPos eastAnchorAbs = h.absolutePos(rel(ox, oy, oz, 9, 1, 2));
        RoomWorldManager.RuntimeRoom east = mgr.roomAt(eastAnchorAbs);
        VoxelPos sharedPlate = NeoForgeWorldView.toVoxelPos(
                h.absolutePos(rel(ox, oy, oz, 6, 2, 3)));
        VoxelPos shellPlate = NeoForgeWorldView.toVoxelPos(
                h.absolutePos(rel(ox, oy, oz, 0, 2, 3)));
        h.assertTrue(west.scan.conductivePlateInteriorPositions().contains(sharedPlate)
                        && east.scan.conductivePlateInteriorPositions().contains(sharedPlate),
                "shared-wall plate must be classified interior for both rooms");
        h.assertTrue(west.scan.conductivePlateShellPositions().contains(shellPlate)
                        && !east.scan.conductivePlateShellPositions().contains(shellPlate),
                "exterior plate must be classified as west shell only");

        double plateG = MaterialClassifier.classify(
                ModBlocks.CONDUCTIVE_PLATE.get().defaultBlockState()).tier().conductancePerFace();
        SimParams params = mgr.params();
        double capW = west.scan.effectiveHeatCapacityU(params);
        double capE = east.scan.effectiveHeatCapacityU(params);
        double storedW = capW * (100.0 - params.ambientTempC());
        double storedE = capE * (20.0 - params.ambientTempC());
        resetTwinRooms(mgr, westAnchorAbs, eastAnchorAbs, 100.0, 20.0);

        // Exact expectation: one physical shared plate edge (not double counted)
        // and each shell plate charged once (already present once in scanner
        // exposedConductance after our subtract + re-route).
        ThermalNetworkSolver core = new ThermalNetworkSolver(params);
        var expWE = core.step(0.25, new double[]{capW, capE},
                new double[]{storedW, storedE},
                new double[]{west.scan.exposedConductance(), east.scan.exposedConductance()},
                new double[]{0.0, 0.0},
                List.of(new ThermalEdge.ConductivePlate(0, 1, plateG)));
        var expEW = core.step(0.25, new double[]{capE, capW},
                new double[]{storedE, storedW},
                new double[]{east.scan.exposedConductance(), west.scan.exposedConductance()},
                new double[]{0.0, 0.0},
                List.of(new ThermalEdge.ConductivePlate(0, 1, plateG)));

        mgr.stepThermalNetwork(0.25);
        double wAfter = mgr.roomAt(westAnchorAbs).lastTempC;
        double eAfter = mgr.roomAt(eastAnchorAbs).lastTempC;
        boolean matchWE = Math.abs(wAfter - expWE.endTempC()[0]) < 1e-9
                && Math.abs(eAfter - expWE.endTempC()[1]) < 1e-9;
        boolean matchEW = Math.abs(eAfter - expEW.endTempC()[0]) < 1e-9
                && Math.abs(wAfter - expEW.endTempC()[1]) < 1e-9;
        h.assertTrue(matchWE || matchEW,
                "RoomWorldManager step must match exactly one plate conductance edge and one shell charge: "
                        + "got west=" + wAfter + " east=" + eAfter
                        + " expectedWE=[" + expWE.endTempC()[0] + "," + expWE.endTempC()[1] + "]");
        h.assertTrue(eAfter > 20.01,
                "shared interior conductive plate must conduct heat from west to east, got east=" + eAfter);
        mgr.loadFromSavedData(new SpaceIndustrySavedData());
        h.succeed();
    }

    // ------------------------------------------------------------------
    // H1: Create speed propagation through an adjacent Create shaft
    // ------------------------------------------------------------------

    @GameTest(templateNamespace = SpaceIndustryMod.MOD_ID, template = TEMPLATE)
    public static void pistonStopsWholeTrainBeforeCreateValidationAndReconnects(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        RoomWorldManager mgr = RoomWorldManager.get(level);
        buildDoubleRoom(h, 1, 1, 2);
        placeTwinRoomLoop(h, 1, 1, 2, false, false);
        BlockPos pos = h.absolutePos(new BlockPos(6, 3, 5));
        BlockState axle = AllBlocks.SHAFT.getDefaultState().setValue(BlockStateProperties.AXIS, Direction.Axis.Y);
        level.setBlockAndUpdate(pos.above(), axle);
        level.setBlockAndUpdate(pos.above(2), axle);
        scanTwinRoom(h, 1, 1, 2);
        SteamPistonBlockEntity piston = (SteamPistonBlockEntity) level.getBlockEntity(pos);
        KineticBlockEntity near = (KineticBlockEntity) level.getBlockEntity(pos.above());
        KineticBlockEntity far = (KineticBlockEntity) level.getBlockEntity(pos.above(2));
        BlockPos west = pos.west(3).below();
        BlockPos east = pos.east(4).below();
        resetTwinRooms(mgr, west, east, 130, 20);
        resetLoopState(mgr.steamLoopAt(pos), 20, 0, 1, 0, 500, 0);
        mgr.stepThermalNetwork(0.25);
        piston.refreshKinetics();
        float initial = piston.getSpeed();
        h.assertTrue(initial > 0 && near.getSpeed() == initial && far.getSpeed() == initial,
                "steam must drive both shafts before the freeze");

        // The first real Create tick validates a newly placed source. Freeze after
        // it starts, but before this tick, without touching Create's private timer.
        mgr.onBlockChanged(west.east(2).above());
        h.assertTrue(mgr.steamLoopAt(pos).frozen() && piston.getGeneratedSpeed() == 0,
                "topology invalidation must cut the generated signal");
        piston.tick();
        h.assertTrue(piston.getTheoreticalSpeed() == 0 && near.getTheoreticalSpeed() == 0
                        && far.getTheoreticalSpeed() == 0 && !near.hasSource() && !far.hasSource(),
                "T19 stale drive after validation, RPM piston/near/far = " + piston.getTheoreticalSpeed()
                        + "/" + near.getTheoreticalSpeed() + "/" + far.getTheoreticalSpeed());

        mgr.forceRescan(List.of(west, east));
        resetTwinRooms(mgr, west, east, 130, 20);
        resetLoopState(mgr.steamLoopAt(pos), 20, 0, 2, 0, 1000, 0);
        mgr.stepThermalNetwork(0.25);
        piston.tick();
        h.assertTrue(piston.getSpeed() > initial && near.getSpeed() == piston.getSpeed()
                        && far.getSpeed() == piston.getSpeed() && far.hasNetwork() && piston.hasNetwork()
                        && near.hasNetwork() && near.getOrCreateNetwork() == piston.getOrCreateNetwork()
                        && far.getOrCreateNetwork() == piston.getOrCreateNetwork()
                        && level.getBlockEntity(pos) == piston && level.getBlockEntity(pos.above()) == near
                        && level.getBlockEntity(pos.above(2)) == far,
                "T19 must restart on one network at the new RPM with all original parts");
        h.succeed();
    }

    @GameTest(templateNamespace = SpaceIndustryMod.MOD_ID, template = TEMPLATE)
    public static void frozenPistonLeavesAnExternalMotorInCharge(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        RoomWorldManager mgr = RoomWorldManager.get(level);
        buildDoubleRoom(h, 1, 1, 2);
        placeTwinRoomLoop(h, 1, 1, 2, false, false);
        BlockPos pos = h.absolutePos(new BlockPos(6, 3, 5));
        level.setBlockAndUpdate(pos.above(),
                AllBlocks.SHAFT.getDefaultState().setValue(BlockStateProperties.AXIS, Direction.Axis.Y));
        level.setBlockAndUpdate(pos.below(),
                AllBlocks.CREATIVE_MOTOR.getDefaultState().setValue(BlockStateProperties.FACING, Direction.UP));
        scanTwinRoom(h, 1, 1, 2);
        SteamPistonBlockEntity piston = (SteamPistonBlockEntity) level.getBlockEntity(pos);
        KineticBlockEntity shaft = (KineticBlockEntity) level.getBlockEntity(pos.above());
        CreativeMotorBlockEntity motor = (CreativeMotorBlockEntity) level.getBlockEntity(pos.below());
        motor.generatedSpeed.setValue(96);
        motor.updateGeneratedRotation();
        h.assertTrue(piston.hasSource() && shaft.getSpeed() == 96, "external motor must drive the train");
        mgr.onBlockChanged(pos);
        piston.tick();
        piston.tick();
        h.assertTrue(mgr.steamLoopAt(pos).frozen() && piston.getGeneratedSpeed() == 0 && piston.hasSource()
                        && shaft.getSpeed() == 96 && piston.getSpeed() == 96 && motor.getSpeed() == 96
                        && shaft.getOrCreateNetwork() == motor.getOrCreateNetwork(),
                "T19 must not disconnect an externally driven train on freeze");
        h.succeed();
    }

    private static BlockPos scanRoomWithItemInterface(GameTestHelper h, int ox) {
        buildDoubleRoom(h, ox, 1, 2);
        placeTwinRoomLoop(h, ox, 1, 2, false, false);
        BlockPos dock = h.absolutePos(new BlockPos(ox + 9, 3, 5));
        h.getLevel().setBlockAndUpdate(dock,
                AllBlocks.PORTABLE_STORAGE_INTERFACE.getDefaultState().setValue(BlockStateProperties.FACING, Direction.WEST));
        scanTwinRoom(h, ox, 1, 2);
        return dock;
    }

    private static void notifyAt(ServerLevel level, BlockPos pos) {
        EventHooks.onNeighborNotify(level, pos, level.getBlockState(pos), EnumSet.allOf(Direction.class), false);
    }

    @GameTest(templateNamespace = SpaceIndustryMod.MOD_ID, template = TEMPLATE)
    public static void unchangedItemInterfaceKeepsRoomAndLoopRunningAndNotifiesOthers(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        RoomWorldManager mgr = RoomWorldManager.get(level);
        BlockPos dock = scanRoomWithItemInterface(h, 1);
        var loop = mgr.steamLoopAt(dock.west(4));
        long generation = mgr.topologyGeneration();
        int[] delivered = {0};
        Consumer<BlockEvent.NeighborNotifyEvent> downstream = event -> {
            if (event.getLevel() == level && event.getPos().equals(dock) && !event.isCanceled()) {
                delivered[0]++;
            }
        };
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, BlockEvent.NeighborNotifyEvent.class, downstream);
        try {
            for (int i = 0; i < 8; i++) {
                notifyAt(level, dock);
                h.assertTrue(!mgr.roomAt(dock).frozen && !loop.frozen() && !loop.needsReloadVerification(),
                        "T20 unchanged item interface froze a verified room or steam loop");
            }
        } finally {
            NeoForge.EVENT_BUS.unregister(downstream);
        }
        h.assertTrue(delivered[0] == 8, "T20 downstream observers must receive every notification");
        for (int i = 0; i < 25; i++) mgr.tick();
        h.assertTrue(mgr.topologyGeneration() == generation && mgr.steamLoopAt(dock.west(4)) == loop,
                "repeated transfers must not schedule a delayed rescan");
        level.setBlockAndUpdate(dock, Blocks.AIR.defaultBlockState());
        h.assertTrue(mgr.roomAt(dock).frozen && loop.frozen(), "real interface removal must still freeze");
        h.succeed();
    }

    @GameTest(templateNamespace = SpaceIndustryMod.MOD_ID, template = TEMPLATE)
    public static void itemInterfaceRequiresMatchingStateEntityAndSurroundings(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        RoomWorldManager mgr = RoomWorldManager.get(level);
        BlockPos dock = scanRoomWithItemInterface(h, 1);
        BlockPos piston = dock.west(4);
        BlockState state = level.getBlockState(dock);
        BlockEntity original = level.getBlockEntity(dock);
        level.removeBlockEntity(dock);
        level.setBlockEntity(AllBlocks.PORTABLE_STORAGE_INTERFACE.get().newBlockEntity(dock, state));
        h.assertTrue(!mgr.steamLoopAt(piston).frozen() && level.getBlockEntity(dock) != original,
                "fixture must replace the BE without a block change");
        notifyAt(level, dock);
        h.assertTrue(mgr.steamLoopAt(piston).frozen(), "same-state replacement must invalidate the scan");

        mgr.forceRescan(List.of());
        level.setBlock(dock, state.setValue(BlockStateProperties.FACING, Direction.NORTH), Block.UPDATE_CLIENTS);
        notifyAt(level, dock);
        h.assertTrue(mgr.steamLoopAt(piston).frozen(), "interface rotation must invalidate the scan");

        mgr.forceRescan(List.of());
        level.setBlock(dock.east(), Blocks.BRICKS.defaultBlockState(), Block.UPDATE_CLIENTS);
        h.assertTrue(!mgr.steamLoopAt(piston).frozen(), "silent neighbor edit should wait for a notification");
        notifyAt(level, dock);
        h.assertTrue(mgr.steamLoopAt(piston).frozen(), "changed adjacent structure must invalidate the scan");

        mgr.forceRescan(List.of());
        notifyAt(level, dock);
        h.assertTrue(!mgr.steamLoopAt(piston).frozen(), "a new scan must recognize the replacement interface");
        mgr.onBlockChanged(dock);
        h.assertTrue(mgr.steamLoopAt(piston).frozen(), "explicit placement or break must bypass the filter");
        h.succeed();
    }

    @GameTest(templateNamespace = SpaceIndustryMod.MOD_ID, template = "empty_32x12x16")
    public static void interfaceAcrossChunkBoundaryStaysFrozenUntilVerified(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        RoomWorldManager mgr = RoomWorldManager.get(level);
        int ox = 1 + Math.floorMod(-h.absolutePos(new BlockPos(10, 3, 5)).getX(), 16);
        BlockPos dock = scanRoomWithItemInterface(h, ox);
        BlockPos piston = dock.west(4);
        int cx = dock.getX() >> 4;
        int cz = dock.getZ() >> 4;
        h.assertTrue((piston.getX() >> 4) != cx, "test must span a real chunk boundary");
        var loop = mgr.steamLoopAt(piston);
        resetLoopState(loop, 2.5, 0.125, 0.25, 0.0625, 125, 31.25);
        loop.state().setPendingReturnKg(0.0125);
        mgr.injectHeat(dock, 1800);
        long generation = loop.state().generation();
        long nonce = loop.state().lastCommitNonce();
        double heat = mgr.roomAt(dock).storedHeatU;
        notifyAt(level, dock);
        h.assertTrue(!loop.frozen(), "verified border dock should be safe");
        mgr.onChunkUnload(cx, cz);
        mgr.onChunkUnload(cx, cz);
        mgr.stepThermalNetwork(0.25);
        h.assertTrue(loop.frozen() && loop.needsReloadVerification() && mgr.roomAt(dock).frozen,
                "a missing dependent chunk must suspend the whole loop");
        mgr.onChunkLoad(cx, cz);
        mgr.onChunkLoad(cx, cz);
        notifyAt(level, dock);
        h.assertTrue(loop.frozen() && mgr.roomAt(dock).frozen, "notifications cannot thaw an unverified room");
        mgr.forceRescan(List.of());
        notifyAt(level, dock);
        h.assertTrue(mgr.steamLoopAt(piston) == loop && !loop.frozen() && !mgr.roomAt(dock).frozen,
                "reverification must refresh the border dock without replacing the loop");
        assertLoopStateBitsEqual(h, loop, 2.5, 0.125, 0.25, 0.0625, 125, 31.25, "T20 border reload");
        h.assertTrue(loop.state().pendingReturnKg() == 0.0125 && loop.state().generation() == generation
                        && loop.state().lastCommitNonce() == nonce && Math.abs(mgr.roomAt(dock).storedHeatU - heat) < 1e-8,
                "reload must not replay work, heat or pending return");
        h.succeed();
    }

    @GameTest(templateNamespace = SpaceIndustryMod.MOD_ID, template = TEMPLATE)
    public static void interfaceFilterNeverHidesRoofWallOrSteamPortEdits(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        RoomWorldManager mgr = RoomWorldManager.get(level);
        BlockPos dock = scanRoomWithItemInterface(h, 1);
        BlockPos piston = dock.west(4);
        BlockPos roof = dock.above(3);
        level.setBlockAndUpdate(roof, Blocks.GLASS.defaultBlockState());
        h.assertTrue(mgr.roomAt(dock).frozen && mgr.steamLoopAt(piston).frozen(), "skylight edit must freeze");
        mgr.forceRescan(List.of());
        notifyAt(level, dock);
        h.assertTrue(!mgr.steamLoopAt(piston).frozen(), "intact skylight must reverify");
        BlockPos wall = dock.east(3);
        level.setBlockAndUpdate(wall, Blocks.AIR.defaultBlockState());
        h.assertTrue(mgr.roomAt(dock).frozen && mgr.steamLoopAt(piston).frozen(), "wall opening must freeze");
        level.setBlockAndUpdate(wall, Blocks.BRICKS.defaultBlockState());
        mgr.forceRescan(List.of());
        BlockPos condenser = dock.west(2);
        h.assertTrue(!mgr.steamLoopAt(piston).frozen() && level.getBlockState(condenser).is(ModBlocks.CONDENSER_BANK.get()),
                "wall must be closed with a real condenser");
        level.setBlockAndUpdate(condenser, Blocks.AIR.defaultBlockState());
        h.assertTrue(mgr.steamLoopAt(piston).frozen(), "removing a steam port must freeze");
        h.succeed();
    }

    @GameTest(templateNamespace = SpaceIndustryMod.MOD_ID, template = TEMPLATE)
    public static void pistonKineticPropagationUpdatesShaftOnRpmChangeAndZeroOnStallAndFreeze(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        int ox = 1, oy = 1, oz = 2;
        buildDoubleRoom(h, ox, oy, oz);
        placeTwinRoomLoop(h, ox, oy, oz, false, false);
        RoomWorldManager mgr = RoomWorldManager.get(level);
        scanTwinRoom(h, ox, oy, oz);
        BlockPos westAnchorAbs = h.absolutePos(rel(ox, oy, oz, 2, 1, 2));
        BlockPos eastAnchorAbs = h.absolutePos(rel(ox, oy, oz, 9, 1, 2));
        BlockPos pistonAbs = h.absolutePos(rel(ox, oy, oz, 5, 2, 3));
        BlockPos shaftAbs = h.absolutePos(rel(ox, oy, oz, 5, 3, 3));
        SteamPistonBlockEntity piston = (SteamPistonBlockEntity) level.getBlockEntity(pistonAbs);
        h.assertTrue(piston != null, "steam piston BE must exist");
        SteamLoopRuntime.ActiveLoop loop = mgr.steamLoopAt(pistonAbs);
        h.assertTrue(loop != null, "piston must belong to a steam loop");

        // Place the adjacent Create shaft AFTER the room scan (a shaft is not a
        // full-cube voxel) using UPDATE_CLIENTS so no neighbour-notify rescan
        // freezes the room/loop.
        BlockState shaftState = AllBlocks.SHAFT.get().defaultBlockState()
                .setValue(BlockStateProperties.AXIS, Direction.Axis.Y);
        level.setBlock(shaftAbs, shaftState, Block.UPDATE_CLIENTS);
        h.assertTrue(level.getBlockEntity(shaftAbs) instanceof KineticBlockEntity,
                "adjacent Create shaft BE must exist at " + shaftAbs);
        KineticBlockEntity shaft = (KineticBlockEntity) level.getBlockEntity(shaftAbs);

        // Phase 1: modest high-side steam -> RPM_1.
        loop.setRegime(SteamWorkRegime.NORMAL);
        resetLoopState(loop, 20.0, 0.0, 1.0, 0.0, 500.0, 0.0);
        resetTwinRooms(mgr, westAnchorAbs, eastAnchorAbs, 130.0, 20.0);
        mgr.stepThermalNetwork(0.25);
        double rpm1 = loop.lastRpmTarget();
        h.assertTrue(rpm1 > 1.0, "phase 1 must produce positive RPM, got " + rpm1);
        piston.refreshKinetics();
        h.assertTrue(shaft.getSpeed() > 0.0f,
                "connected shaft must spin after first refresh, got " + shaft.getSpeed());
        h.assertTrue(Math.abs(shaft.getSpeed() - (float) rpm1) < 1e-2f,
                "shaft speed must match RPM_1=" + rpm1 + ", got " + shaft.getSpeed());
        h.assertTrue(shaft.hasNetwork(), "shaft must join the piston's kinetic network");
        h.assertTrue(Math.abs(piston.getGeneratedSpeed() - (float) rpm1) < 1e-3f,
                "piston must report RPM_1=" + rpm1 + ", got " + piston.getGeneratedSpeed());

        // Phase 2: doubled high-side steam -> higher RPM_2; shaft must update.
        resetLoopState(loop, 20.0, 0.0, 2.0, 0.0, 1000.0, 0.0);
        resetTwinRooms(mgr, westAnchorAbs, eastAnchorAbs, 130.0, 20.0);
        mgr.stepThermalNetwork(0.25);
        double rpm2 = loop.lastRpmTarget();
        h.assertTrue(rpm2 > rpm1 + 1.0,
                "phase 2 RPM must differ from RPM_1: rpm1=" + rpm1 + " rpm2=" + rpm2);
        piston.refreshKinetics();
        h.assertTrue(Math.abs(shaft.getSpeed() - (float) rpm2) < 1e-2f,
                "shaft speed must update from RPM_1=" + rpm1 + " to RPM_2=" + rpm2
                        + ", got " + shaft.getSpeed());
        h.assertTrue(Math.abs(shaft.getSpeed() - (float) rpm1) > 1.0f,
                "shaft must not stay stuck at RPM_1=" + rpm1 + ", got " + shaft.getSpeed());

        // Stall: OVERLOAD_STALL targets 0 RPM; connected shaft drops to 0.
        loop.setRegime(SteamWorkRegime.OVERLOAD_STALL);
        resetLoopState(loop, 20.0, 0.0, 1.0, 0.0, 500.0, 0.0);
        resetTwinRooms(mgr, westAnchorAbs, eastAnchorAbs, 130.0, 20.0);
        mgr.stepThermalNetwork(0.25);
        h.assertTrue(loop.lastRpmTarget() == 0.0, "stalled loop must target 0 RPM");
        piston.refreshKinetics();
        h.assertTrue(piston.getGeneratedSpeed() == 0.0f, "stalled piston must report 0 RPM");
        h.assertTrue(shaft.getSpeed() == 0.0f,
                "connected shaft must drop to 0 on stall, got " + shaft.getSpeed());

        // Restore normal operation, spin again, then freeze via chunk unload.
        loop.setRegime(SteamWorkRegime.NORMAL);
        resetLoopState(loop, 20.0, 0.0, 1.0, 0.0, 500.0, 0.0);
        resetTwinRooms(mgr, westAnchorAbs, eastAnchorAbs, 130.0, 20.0);
        mgr.stepThermalNetwork(0.25);
        double rpm3 = loop.lastRpmTarget();
        h.assertTrue(rpm3 > 1.0, "restored loop must spin again, got " + rpm3);
        piston.refreshKinetics();
        h.assertTrue(Math.abs(shaft.getSpeed() - (float) rpm3) < 1e-2f,
                "restored shaft speed must match " + rpm3 + ", got " + shaft.getSpeed());
        int pistonChunkX = Math.floorDiv(pistonAbs.getX(), 16);
        int pistonChunkZ = Math.floorDiv(pistonAbs.getZ(), 16);
        mgr.onChunkUnload(pistonChunkX, pistonChunkZ);
        h.assertTrue(loop.frozen(), "unloading piston chunk must freeze the loop");
        piston.refreshKinetics();
        h.assertTrue(piston.getGeneratedSpeed() == 0.0f, "frozen piston must report 0 RPM");
        h.assertTrue(shaft.getSpeed() == 0.0f,
                "connected shaft must drop to 0 on freeze, got " + shaft.getSpeed());
        mgr.loadFromSavedData(new SpaceIndustrySavedData());
        h.succeed();
    }

    // ------------------------------------------------------------------
    // H2 + M2: exact plate charge stripping (corner / junction / multi-face)
    // ------------------------------------------------------------------

    private static void fillSolidBricks(GameTestHelper h, int ox, int oy, int oz,
                                        int x0, int y0, int z0, int x1, int y1, int z1) {
        for (int x = x0; x <= x1; x++) {
            for (int y = y0; y <= y1; y++) {
                for (int z = z0; z <= z1; z++) {
                    h.setBlock(rel(ox, oy, oz, x, y, z), Blocks.BRICKS);
                }
            }
        }
    }

    private static void carveAirBox(GameTestHelper h, int ox, int oy, int oz,
                                    int x0, int y0, int z0, int x1, int y1, int z1) {
        for (int x = x0; x <= x1; x++) {
            for (int y = y0; y <= y1; y++) {
                for (int z = z0; z <= z1; z++) {
                    h.setBlock(rel(ox, oy, oz, x, y, z), Blocks.AIR);
                }
            }
        }
    }

    private static void buildBrickShellRoom(GameTestHelper h, int ox, int oy, int oz,
                                            int x0, int y0, int z0, int x1, int y1, int z1) {
        for (int x = x0; x <= x1; x++) {
            for (int y = y0; y <= y1; y++) {
                for (int z = z0; z <= z1; z++) {
                    boolean shell = x == x0 || x == x1 || y == y0 || y == y1 || z == z0 || z == z1;
                    h.setBlock(rel(ox, oy, oz, x, y, z), shell ? Blocks.BRICKS : Blocks.AIR);
                }
            }
        }
    }

    private static List<RoomWorldManager.RuntimeRoom> activeRooms(RoomWorldManager mgr) {
        List<RoomWorldManager.RuntimeRoom> active = new ArrayList<>();
        for (RoomWorldManager.RuntimeRoom rr : mgr.allRooms()) {
            if (rr.status == RoomStatus.CLOSED && !rr.frozen && !rr.voxels.isEmpty()) {
                active.add(rr);
            }
        }
        return active;
    }

    @GameTest(templateNamespace = SpaceIndustryMod.MOD_ID, template = TEMPLATE)
    public static void cornerConductivePlateStripsExactCharge(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        int ox = 1, oy = 1, oz = 1;
        // Solid block box x=3..9, y=0..4, z=0..6.
        fillSolidBricks(h, ox, oy, oz, 3, 0, 0, 9, 4, 6);
        // Room A north of plate at (6,2,3): x=4..8, y=2..3, z=1..2 (20 voxels).
        carveAirBox(h, ox, oy, oz, 4, 2, 1, 8, 3, 2);
        // Room B directly below plate: x=4..8, y=1, z=3..5 (15 voxels).
        carveAirBox(h, ox, oy, oz, 4, 1, 3, 8, 1, 5);
        BlockPos plateRel = rel(ox, oy, oz, 6, 2, 3);
        h.setBlock(plateRel, ModBlocks.CONDUCTIVE_PLATE.get().defaultBlockState());
        BlockPos plateAbs = h.absolutePos(plateRel);
        BlockPos anchorA = h.absolutePos(rel(ox, oy, oz, 5, 2, 1));
        BlockPos anchorB = h.absolutePos(rel(ox, oy, oz, 5, 1, 4));
        VoxelPos plateVoxel = NeoForgeWorldView.toVoxelPos(plateAbs);
        NeoForgeWorldView view = new NeoForgeWorldView(level);
        h.assertTrue(view.getCellKind(plateVoxel) == CellKind.SOLID_WALL,
                "corner plate must be SOLID_WALL via opposite structural W/E walls, got "
                        + view.getCellKind(plateVoxel));

        RoomWorldManager mgr = RoomWorldManager.get(level);
        mgr.loadFromSavedData(new SpaceIndustrySavedData());
        mgr.forceRescan(List.of(anchorA, anchorB));
        RoomWorldManager.RuntimeRoom roomA = mgr.roomAt(anchorA);
        RoomWorldManager.RuntimeRoom roomB = mgr.roomAt(anchorB);
        h.assertTrue(roomA != null && roomA.status == RoomStatus.CLOSED && roomA.voxels.size() == 20,
                "room A must be CLOSED with 20 voxels, got "
                        + (roomA == null ? "null" : roomA.status + "/" + roomA.voxels.size()));
        h.assertTrue(roomB != null && roomB.status == RoomStatus.CLOSED && roomB.voxels.size() == 15,
                "room B must be CLOSED with 15 voxels, got "
                        + (roomB == null ? "null" : roomB.status + "/" + roomB.voxels.size()));
        double plateG = MaterialClassifier.classify(
                ModBlocks.CONDUCTIVE_PLATE.get().defaultBlockState()).tier().conductancePerFace();
        h.assertTrue(Math.abs(plateG - 0.24) < 1e-12, "plate T4 conductance must be 0.24, got " + plateG);
        h.assertTrue(roomA.scan.conductivePlateInteriorPositions().contains(plateVoxel)
                        && roomB.scan.conductivePlateInteriorPositions().contains(plateVoxel),
                "corner plate must be interior for both rooms");
        h.assertTrue(Math.abs(roomA.scan.conductivePlateExposedConductance() - plateG) < 1e-12,
                "room A exact plate charge must be one T4 face, got "
                        + roomA.scan.conductivePlateExposedConductance());
        h.assertTrue(Math.abs(roomB.scan.conductivePlateExposedConductance() - plateG) < 1e-12,
                "room B exact plate charge must be one T4 face, got "
                        + roomB.scan.conductivePlateExposedConductance());

        SimParams params = mgr.params();
        roomA.storedHeatU = roomA.scan.effectiveHeatCapacityU(params) * (100.0 - params.ambientTempC());
        roomA.lastTempC = 100.0;
        roomB.storedHeatU = roomB.scan.effectiveHeatCapacityU(params) * (20.0 - params.ambientTempC());
        roomB.lastTempC = 20.0;
        List<RoomWorldManager.RuntimeRoom> active = activeRooms(mgr);
        h.assertTrue(active.size() == 2, "two active rooms expected, got " + active.size());
        double[] caps = new double[2];
        double[] stored = new double[2];
        double[] env = new double[2];
        for (int i = 0; i < 2; i++) {
            RoomWorldManager.RuntimeRoom rr = active.get(i);
            caps[i] = rr.scan.effectiveHeatCapacityU(params);
            stored[i] = rr.storedHeatU;
            env[i] = rr.scan.exposedConductance() - rr.scan.conductivePlateExposedConductance();
        }
        int idxA = active.indexOf(roomA);
        int idxB = active.indexOf(roomB);
        ThermalNetworkSolver core = new ThermalNetworkSolver(params);
        var expected = core.step(0.25, caps, stored, env, new double[]{0.0, 0.0},
                List.of(new ThermalEdge.ConductivePlate(0, 1, plateG)));
        // Old buggy total (0.72 = 2*0.24 unstripped scanner charges + 0.24 edge).
        var overCounted = core.step(0.25, caps, stored,
                new double[]{roomA.scan.exposedConductance(), roomB.scan.exposedConductance()},
                new double[]{0.0, 0.0},
                List.of(new ThermalEdge.ConductivePlate(0, 1, plateG)));
        mgr.stepThermalNetwork(0.25);
        h.assertTrue(Math.abs(roomA.lastTempC - expected.endTempC()[idxA]) < 1e-9
                        && Math.abs(roomB.lastTempC - expected.endTempC()[idxB]) < 1e-9,
                "corner plate step must match total conductance 0.24 once: got A=" + roomA.lastTempC
                        + " B=" + roomB.lastTempC + " expected A=" + expected.endTempC()[idxA]
                        + " B=" + expected.endTempC()[idxB]);
        h.assertTrue(Math.abs(roomA.lastTempC - overCounted.endTempC()[idxA]) > 1e-6
                        || Math.abs(roomB.lastTempC - overCounted.endTempC()[idxB]) > 1e-6,
                "corner plate must not total 0.72 (un-stripped scanner charges + edge)");
        h.assertTrue(roomB.lastTempC > 20.01,
                "corner plate must conduct heat from north room into lower room, got B=" + roomB.lastTempC);

        // Active-room guard: freeze room B; room A must keep its original
        // scanner plate charge (0.24) instead of losing it silently.
        roomB.frozen = true;
        roomA.storedHeatU = roomA.scan.effectiveHeatCapacityU(params) * (100.0 - params.ambientTempC());
        roomA.lastTempC = 100.0;
        double capA = roomA.scan.effectiveHeatCapacityU(params);
        double storedA = roomA.storedHeatU;
        var expectedFrozen = core.step(0.25, new double[]{capA}, new double[]{storedA},
                new double[]{roomA.scan.exposedConductance()}, new double[]{0.0}, List.of());
        mgr.stepThermalNetwork(0.25);
        h.assertTrue(Math.abs(roomA.lastTempC - expectedFrozen.endTempC()[0]) < 1e-9,
                "active room must keep original scanner plate charge when bordering room freezes: got "
                        + roomA.lastTempC + " expected " + expectedFrozen.endTempC()[0]);
        double strippedOnlyTemp = core.step(0.25, new double[]{capA}, new double[]{storedA},
                new double[]{roomA.scan.exposedConductance() - roomA.scan.conductivePlateExposedConductance()},
                new double[]{0.0}, List.of()).endTempC()[0];
        h.assertTrue(Math.abs(roomA.lastTempC - strippedOnlyTemp) > 1e-6,
                "active room must not drop its original scanner plate charge when neighbour is frozen");
        mgr.loadFromSavedData(new SpaceIndustrySavedData());
        h.succeed();
    }

    @GameTest(templateNamespace = SpaceIndustryMod.MOD_ID, template = TEMPLATE)
    public static void junctionConductivePlateStripsExactCharge(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        int ox = 1, oy = 1, oz = 1;
        fillSolidBricks(h, ox, oy, oz, 3, 0, 0, 9, 4, 6);
        // Room A north, room B south (opposite rooms), room C below plate.
        carveAirBox(h, ox, oy, oz, 4, 2, 1, 8, 3, 2);
        carveAirBox(h, ox, oy, oz, 4, 2, 4, 8, 3, 5);
        carveAirBox(h, ox, oy, oz, 4, 1, 3, 8, 1, 3);
        BlockPos plateRel = rel(ox, oy, oz, 6, 2, 3);
        h.setBlock(plateRel, ModBlocks.CONDUCTIVE_PLATE.get().defaultBlockState());
        BlockPos plateAbs = h.absolutePos(plateRel);
        BlockPos anchorA = h.absolutePos(rel(ox, oy, oz, 5, 2, 1));
        BlockPos anchorB = h.absolutePos(rel(ox, oy, oz, 5, 2, 4));
        BlockPos anchorC = h.absolutePos(rel(ox, oy, oz, 5, 1, 3));
        VoxelPos plateVoxel = NeoForgeWorldView.toVoxelPos(plateAbs);
        NeoForgeWorldView view = new NeoForgeWorldView(level);
        h.assertTrue(view.getCellKind(plateVoxel) == CellKind.SOLID_WALL,
                "junction plate must be SOLID_WALL via opposite structural W/E walls, got "
                        + view.getCellKind(plateVoxel));

        RoomWorldManager mgr = RoomWorldManager.get(level);
        mgr.loadFromSavedData(new SpaceIndustrySavedData());
        mgr.forceRescan(List.of(anchorA, anchorB, anchorC));
        RoomWorldManager.RuntimeRoom roomA = mgr.roomAt(anchorA);
        RoomWorldManager.RuntimeRoom roomB = mgr.roomAt(anchorB);
        RoomWorldManager.RuntimeRoom roomC = mgr.roomAt(anchorC);
        h.assertTrue(roomA != null && roomA.status == RoomStatus.CLOSED && roomA.voxels.size() == 20,
                "room A must be CLOSED with 20 voxels");
        h.assertTrue(roomB != null && roomB.status == RoomStatus.CLOSED && roomB.voxels.size() == 20,
                "room B must be CLOSED with 20 voxels");
        h.assertTrue(roomC != null && roomC.status == RoomStatus.CLOSED && roomC.voxels.size() == 5,
                "room C must be CLOSED with 5 voxels");
        double plateG = MaterialClassifier.classify(
                ModBlocks.CONDUCTIVE_PLATE.get().defaultBlockState()).tier().conductancePerFace();
        h.assertTrue(roomA.scan.conductivePlateInteriorPositions().contains(plateVoxel)
                        && roomB.scan.conductivePlateInteriorPositions().contains(plateVoxel)
                        && roomC.scan.conductivePlateInteriorPositions().contains(plateVoxel),
                "junction plate must be interior for all three rooms");
        h.assertTrue(roomA.scan.conductivePlateExposedConductance() == 0.0,
                "room A opposite face is room B, so its plate scanner charge must be 0");
        h.assertTrue(roomB.scan.conductivePlateExposedConductance() == 0.0,
                "room B opposite face is room A, so its plate scanner charge must be 0");
        h.assertTrue(Math.abs(roomC.scan.conductivePlateExposedConductance() - plateG) < 1e-12,
                "room C below plate must accumulate exactly one T4 face, got "
                        + roomC.scan.conductivePlateExposedConductance());

        SimParams params = mgr.params();
        roomA.storedHeatU = roomA.scan.effectiveHeatCapacityU(params) * (110.0 - params.ambientTempC());
        roomA.lastTempC = 110.0;
        roomB.storedHeatU = roomB.scan.effectiveHeatCapacityU(params) * (30.0 - params.ambientTempC());
        roomB.lastTempC = 30.0;
        roomC.storedHeatU = roomC.scan.effectiveHeatCapacityU(params) * (80.0 - params.ambientTempC());
        roomC.lastTempC = 80.0;
        List<RoomWorldManager.RuntimeRoom> active = activeRooms(mgr);
        h.assertTrue(active.size() == 3, "three active rooms expected, got " + active.size());
        double[] caps = new double[3];
        double[] stored = new double[3];
        double[] env = new double[3];
        for (int i = 0; i < 3; i++) {
            RoomWorldManager.RuntimeRoom rr = active.get(i);
            caps[i] = rr.scan.effectiveHeatCapacityU(params);
            stored[i] = rr.storedHeatU;
            env[i] = rr.scan.exposedConductance() - rr.scan.conductivePlateExposedConductance();
        }
        double share = plateG / 2.0;
        ThermalNetworkSolver core = new ThermalNetworkSolver(params);
        var expected = core.step(0.25, caps, stored, env, new double[]{0.0, 0.0, 0.0},
                List.of(new ThermalEdge.ConductivePlate(0, 1, share),
                        new ThermalEdge.ConductivePlate(0, 2, share)));
        var overCounted = core.step(0.25, caps, stored,
                new double[]{roomA.scan.exposedConductance(),
                        roomB.scan.exposedConductance(),
                        roomC.scan.exposedConductance()},
                new double[]{0.0, 0.0, 0.0},
                List.of(new ThermalEdge.ConductivePlate(0, 1, share),
                        new ThermalEdge.ConductivePlate(0, 2, share)));
        mgr.stepThermalNetwork(0.25);
        int idxA = active.indexOf(roomA);
        int idxB = active.indexOf(roomB);
        int idxC = active.indexOf(roomC);
        h.assertTrue(Math.abs(roomA.lastTempC - expected.endTempC()[idxA]) < 1e-9
                        && Math.abs(roomB.lastTempC - expected.endTempC()[idxB]) < 1e-9
                        && Math.abs(roomC.lastTempC - expected.endTempC()[idxC]) < 1e-9,
                "junction plate step must match total conductance 0.24 once: got A=" + roomA.lastTempC
                        + " B=" + roomB.lastTempC + " C=" + roomC.lastTempC);
        h.assertTrue(Math.abs(roomC.lastTempC - overCounted.endTempC()[idxC]) > 1e-6
                        || Math.abs(roomA.lastTempC - overCounted.endTempC()[idxA]) > 1e-6,
                "junction plate must not total 0.48 (kept scanner charge + edge)");
        mgr.loadFromSavedData(new SpaceIndustrySavedData());
        h.succeed();
    }

    @GameTest(templateNamespace = SpaceIndustryMod.MOD_ID, template = TEMPLATE)
    public static void multiFaceShellConductivePlateCountsEnvOnce(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        int ox = 1, oy = 1, oz = 1;
        // Sealed 7x3x5 room (x=4..10, y=1..3, z=1..5) within shell x=3..11, y=0..4, z=0..6.
        buildBrickShellRoom(h, ox, oy, oz, 3, 0, 0, 11, 4, 6);
        // Internal wall stub at z=3, x=5..9, y=1..3 so the single room wraps
        // around both ends and touches the plate on two opposite faces.
        for (int x = 5; x <= 9; x++) {
            for (int y = 1; y <= 3; y++) {
                h.setBlock(rel(ox, oy, oz, x, y, 3), Blocks.BRICKS);
            }
        }
        BlockPos plateRel = rel(ox, oy, oz, 7, 2, 3);
        h.setBlock(plateRel, ModBlocks.CONDUCTIVE_PLATE.get().defaultBlockState());
        BlockPos plateAbs = h.absolutePos(plateRel);
        BlockPos anchor = h.absolutePos(rel(ox, oy, oz, 5, 1, 1));
        VoxelPos plateVoxel = NeoForgeWorldView.toVoxelPos(plateAbs);
        NeoForgeWorldView view = new NeoForgeWorldView(level);
        h.assertTrue(view.getCellKind(plateVoxel) == CellKind.SOLID_WALL,
                "stub plate must be SOLID_WALL via opposite structural W/E neighbours, got "
                        + view.getCellKind(plateVoxel));

        RoomWorldManager mgr = RoomWorldManager.get(level);
        mgr.loadFromSavedData(new SpaceIndustrySavedData());
        mgr.forceRescan(List.of(anchor));
        RoomWorldManager.RuntimeRoom room = mgr.roomAt(anchor);
        h.assertTrue(room != null && room.status == RoomStatus.CLOSED && room.voxels.size() == 90,
                "wrapped room must be CLOSED with 90 voxels, got "
                        + (room == null ? "null" : room.status + "/" + room.voxels.size()));
        double plateG = MaterialClassifier.classify(
                ModBlocks.CONDUCTIVE_PLATE.get().defaultBlockState()).tier().conductancePerFace();
        h.assertTrue(room.scan.conductivePlateInteriorPositions().isEmpty()
                        && room.scan.conductivePlateShellPositions().contains(plateVoxel),
                "multi-face plate in a single wrapped room must be shell only");
        h.assertTrue(Math.abs(room.scan.conductivePlateExposedConductance() - 2.0 * plateG) < 1e-12,
                "scanner must accumulate both exposed faces (2*0.24), got "
                        + room.scan.conductivePlateExposedConductance());
        h.assertTrue(Math.abs(room.scan.conductivePlateFaceCharges().getOrDefault(plateVoxel, 0.0)
                - 2.0 * plateG) < 1e-12,
                "per-plate charge must track both faces");

        SimParams params = mgr.params();
        double cap = room.scan.effectiveHeatCapacityU(params);
        room.storedHeatU = cap * (100.0 - params.ambientTempC());
        room.lastTempC = 100.0;
        double envOnce = room.scan.exposedConductance() - 2.0 * plateG + plateG;
        ThermalNetworkSolver core = new ThermalNetworkSolver(params);
        var expected = core.step(0.25, new double[]{cap}, new double[]{room.storedHeatU},
                new double[]{envOnce}, new double[]{0.0}, List.of());
        var overCounted = core.step(0.25, new double[]{cap}, new double[]{room.storedHeatU},
                new double[]{room.scan.exposedConductance()}, new double[]{0.0}, List.of());
        mgr.stepThermalNetwork(0.25);
        h.assertTrue(Math.abs(room.lastTempC - expected.endTempC()[0]) < 1e-9,
                "multi-face shell plate env conductance must count 0.24 once: got " + room.lastTempC
                        + " expected " + expected.endTempC()[0]);
        h.assertTrue(Math.abs(room.lastTempC - overCounted.endTempC()[0]) > 1e-6,
                "multi-face shell plate must not count N*0.24 (0.48) to environment");
        mgr.loadFromSavedData(new SpaceIndustrySavedData());
        h.succeed();
    }

    // ------------------------------------------------------------------
    // M2: interior corner component stays room voxel; wall chain seals room
    // ------------------------------------------------------------------

    @GameTest(templateNamespace = SpaceIndustryMod.MOD_ID, template = TEMPLATE)
    public static void interiorCornerConductivePlateStaysInteriorVoxel(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        int ox = 1, oy = 1, oz = 2;
        buildBrickShellRoom(h, ox, oy, oz, 0, 0, 0, 6, 4, 6);
        // Interior corner cell touching perpendicular N (z=0) and W (x=0) walls.
        BlockPos plateRel = rel(ox, oy, oz, 1, 2, 1);
        h.setBlock(plateRel, ModBlocks.CONDUCTIVE_PLATE.get().defaultBlockState());
        BlockPos plateAbs = h.absolutePos(plateRel);
        VoxelPos plateVoxel = NeoForgeWorldView.toVoxelPos(plateAbs);
        NeoForgeWorldView view = new NeoForgeWorldView(level);
        h.assertTrue(view.getCellKind(plateVoxel) == CellKind.INTERIOR_DEVICE_OR_STORAGE,
                "interior corner plate (perpendicular N+W walls) must stay INTERIOR_DEVICE_OR_STORAGE, got "
                        + view.getCellKind(plateVoxel));

        BlockPos anchor = h.absolutePos(rel(ox, oy, oz, 3, 1, 3));
        RoomWorldManager mgr = RoomWorldManager.get(level);
        mgr.loadFromSavedData(new SpaceIndustrySavedData());
        mgr.forceRescan(List.of(anchor));
        RoomWorldManager.RuntimeRoom room = mgr.roomAt(anchor);
        h.assertTrue(room != null && room.status == RoomStatus.CLOSED,
                "room with interior corner plate must stay CLOSED");
        h.assertTrue(room.voxels.size() == 75 && room.voxels.contains(plateVoxel),
                "interior corner plate must remain a room voxel (75 voxels), got " + room.voxels.size());
        h.assertTrue(room.scan.conductivePlateInteriorPositions().isEmpty()
                        && room.scan.conductivePlateShellPositions().isEmpty(),
                "interior corner plate must belong to neither interior nor shell plate channel");
        h.assertTrue(room.scan.conductivePlateExposedConductance() == 0.0
                        && room.scan.conductivePlateFaceCharges().isEmpty(),
                "interior corner plate must not leak any plate charge into exposedConductance");
        double brickG = MaterialClassifier.classify(Blocks.BRICKS.defaultBlockState())
                .tier().conductancePerFace();
        h.assertTrue(room.scan.exposedFaces() == 110,
                "5x3x5 room must expose 110 faces, got " + room.scan.exposedFaces());
        h.assertTrue(Math.abs(room.scan.exposedConductance() - 110 * brickG) < 1e-9,
                "interior corner plate must not change envelope conductance: got "
                        + room.scan.exposedConductance() + " expected " + (110 * brickG));
        mgr.loadFromSavedData(new SpaceIndustrySavedData());
        h.succeed();
    }

    @GameTest(templateNamespace = SpaceIndustryMod.MOD_ID, template = TEMPLATE)
    public static void threeBlockWallChainSealsRoomWithoutBreach(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        int ox = 1, oy = 1, oz = 2;
        buildBrickShellRoom(h, ox, oy, oz, 0, 0, 0, 6, 4, 6);
        // Replace three adjacent north-wall bricks with a horizontal component chain.
        BlockPos evapLeftRel = rel(ox, oy, oz, 2, 2, 0);
        BlockPos plateRel = rel(ox, oy, oz, 3, 2, 0);
        BlockPos evapRightRel = rel(ox, oy, oz, 4, 2, 0);
        h.setBlock(evapLeftRel, ModBlocks.EVAPORATOR_CASING.get().defaultBlockState());
        h.setBlock(plateRel, ModBlocks.CONDUCTIVE_PLATE.get().defaultBlockState());
        h.setBlock(evapRightRel, ModBlocks.EVAPORATOR_CASING.get().defaultBlockState());
        NeoForgeWorldView view = new NeoForgeWorldView(level);
        VoxelPos evapLeftVoxel = NeoForgeWorldView.toVoxelPos(h.absolutePos(evapLeftRel));
        VoxelPos plateVoxel = NeoForgeWorldView.toVoxelPos(h.absolutePos(plateRel));
        VoxelPos evapRightVoxel = NeoForgeWorldView.toVoxelPos(h.absolutePos(evapRightRel));
        h.assertTrue(view.getCellKind(evapLeftVoxel) == CellKind.SOLID_WALL,
                "chain evaporator (left) must be SOLID_WALL, got " + view.getCellKind(evapLeftVoxel));
        h.assertTrue(view.getCellKind(plateVoxel) == CellKind.SOLID_WALL,
                "chain conductive plate must be SOLID_WALL, got " + view.getCellKind(plateVoxel));
        h.assertTrue(view.getCellKind(evapRightVoxel) == CellKind.SOLID_WALL,
                "chain evaporator (right) must be SOLID_WALL, got " + view.getCellKind(evapRightVoxel));

        BlockPos anchor = h.absolutePos(rel(ox, oy, oz, 3, 1, 3));
        RoomWorldManager mgr = RoomWorldManager.get(level);
        mgr.loadFromSavedData(new SpaceIndustrySavedData());
        mgr.forceRescan(List.of(anchor));
        RoomWorldManager.RuntimeRoom room = mgr.roomAt(anchor);
        h.assertTrue(room != null && room.status == RoomStatus.CLOSED,
                "3-block wall component chain must seal the room (no breach), got "
                        + (room == null ? "null" : room.status));
        h.assertTrue(room.voxels.size() == 75,
                "3-block wall chain must stay outside room voxels (75 voxels expected), got "
                        + room.voxels.size());
        h.assertTrue(!room.voxels.contains(plateVoxel)
                        && !room.voxels.contains(evapLeftVoxel)
                        && !room.voxels.contains(evapRightVoxel),
                "wall chain cells must not be room voxels");
        double plateG = MaterialClassifier.classify(
                ModBlocks.CONDUCTIVE_PLATE.get().defaultBlockState()).tier().conductancePerFace();
        h.assertTrue(room.scan.conductivePlateShellPositions().contains(plateVoxel)
                        && !room.scan.conductivePlateInteriorPositions().contains(plateVoxel),
                "exterior chain plate must be shell, not interior");
        h.assertTrue(Math.abs(room.scan.conductivePlateExposedConductance() - plateG) < 1e-12,
                "exterior chain plate must charge exactly one T4 face, got "
                        + room.scan.conductivePlateExposedConductance());
        h.assertTrue(room.scan.evaporatorPositions().size() == 2,
                "both wall-chain evaporators must be collected as room components, got "
                        + room.scan.evaporatorPositions().size());
        h.assertTrue(room.scan.exposedFaces() == 110,
                "sealed 5x3x5 room must expose 110 faces, got " + room.scan.exposedFaces());
        mgr.loadFromSavedData(new SpaceIndustrySavedData());
        h.succeed();
    }
}
