package com.spaceindustry.neoforge.gametest;

import com.spaceindustry.core.config.SimParams;
import com.spaceindustry.core.spatial.RoomStatus;
import com.spaceindustry.core.steam.SteamLoopState;
import com.spaceindustry.core.thermal.ThermalEdge;
import com.spaceindustry.core.world.VoxelPos;
import com.spaceindustry.neoforge.SpaceIndustryMod;
import com.spaceindustry.neoforge.block.components.ThermalLouverBlock;
import com.spaceindustry.neoforge.registry.ModBlocks;
import com.spaceindustry.neoforge.state.RoomWorldManager;
import com.spaceindustry.neoforge.state.SpaceIndustrySavedData;
import com.spaceindustry.neoforge.state.SteamLoopRuntime;
import com.spaceindustry.neoforge.state.SteamLoopTopologyScanner;
import com.spaceindustry.neoforge.world.NeoForgeWorldView;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

@GameTestHolder(SpaceIndustryMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class SchemaMigrationAndFreezeGameTests {
    private SchemaMigrationAndFreezeGameTests() {
    }

    @GameTest(templateNamespace = SpaceIndustryMod.MOD_ID, template = "empty_16x10x16")
    public static void legacyV04SavedDataLogsWarningAndDiscardsCleanly(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        CompoundTag legacy = new CompoundTag();
        // Legacy v0.4 save: no schemaVersion tag, old rooms list with stored heat.
        legacy.putDouble("constructionHeat", 321.0);
        ListTag oldRooms = new ListTag();
        CompoundTag oldRoom = new CompoundTag();
        VoxelPos legacyVoxel = new VoxelPos(1, 2, 3);
        oldRoom.putString("id", "v04-room");
        oldRoom.putString("status", "CLOSED");
        oldRoom.putDouble("storedHeatU", 777.0);
        oldRoom.putDouble("exposedG", 2.5);
        oldRoom.putLong("anchor", legacyVoxel.asLong());
        oldRoom.putLongArray("voxels", new long[]{legacyVoxel.asLong()});
        oldRooms.add(oldRoom);
        legacy.put("rooms", oldRooms);

        SpaceIndustrySavedData loaded = SpaceIndustrySavedData.load(legacy, level.registryAccess());
        helper.assertTrue(SpaceIndustrySavedData.SCHEMA_VERSION == 2,
                "SCHEMA_VERSION must be 2, got " + SpaceIndustrySavedData.SCHEMA_VERSION);
        helper.assertTrue(loaded.schemaVersion() == 2,
                "discarded legacy load must report schemaVersion 2, got " + loaded.schemaVersion());
        helper.assertTrue(loaded.discardedLegacySave(),
                "loading a save without schemaVersion 2 must flag discardedLegacySave");
        helper.assertTrue(loaded.rooms().isEmpty(),
                "obsolete v0.4 rooms must be discarded, got " + loaded.rooms().size());
        helper.assertTrue(loaded.steamLoops().isEmpty(),
                "obsolete v0.4 save must not invent steam loops, got " + loaded.steamLoops().size());

        CompoundTag savedClean = loaded.save(new CompoundTag(), level.registryAccess());
        helper.assertTrue(savedClean.getInt("schemaVersion") == 2,
                "clean save must persist schemaVersion=2, got " + savedClean.getInt("schemaVersion"));
        helper.assertTrue(savedClean.getList("rooms", Tag.TAG_COMPOUND).isEmpty(),
                "clean save must persist an empty rooms list");
        helper.assertTrue(savedClean.getList("steamLoops", Tag.TAG_COMPOUND).isEmpty(),
                "clean save must persist an empty steamLoops list");

        SpaceIndustrySavedData reloaded = SpaceIndustrySavedData.load(savedClean, level.registryAccess());
        helper.assertTrue(!reloaded.discardedLegacySave(),
                "reloading a schemaVersion=2 save must not be treated as legacy");
        helper.assertTrue(reloaded.schemaVersion() == 2, "reloaded save must stay at schemaVersion 2");
        helper.assertTrue(reloaded.rooms().isEmpty() && reloaded.steamLoops().isEmpty(),
                "reloaded clean save must contain no legacy data");
        helper.succeed();
    }

    @GameTest(templateNamespace = SpaceIndustryMod.MOD_ID, template = "empty_32x12x16")
    public static void authoritativeEdgesSurviveTemporarilyUnloadedNeighbour(GameTestHelper helper) {
        BlockPos origin = helper.absolutePos(new BlockPos(0, 0, 0));
        int relBoundary = 16 - Math.floorMod(origin.getX(), 16);
        if (relBoundary < 6) {
            relBoundary += 16;
        }
        int wallRel = relBoundary - 1;

        // Pair A: two rooms sharing one wall (direct grille + open shared door) across a chunk boundary.
        placeRoom(helper, wallRel - 5, wallRel, 1, 5, 1, 5,
                wallRel - 4, wallRel - 1, 2, 4, 2, 4);
        placeRoom(helper, wallRel, relBoundary + 3, 1, 5, 1, 5,
                relBoundary, relBoundary + 2, 2, 4, 2, 4);
        placeGrille(helper, new BlockPos(wallRel, 3, 3), Direction.EAST, 4);
        placeOpenDoor(helper, new BlockPos(wallRel, 2, 4), Direction.EAST);

        // Pair B: two rooms connected by a 20-cell insulated duct crossing chunk boundaries.
        placeRoom(helper, 1, 5, 1, 5, 8, 12, 2, 4, 2, 4, 9, 11);
        placeRoom(helper, 26, 30, 1, 5, 8, 12, 27, 29, 2, 4, 9, 11);
        for (int x = 6; x <= 25; x++) {
            helper.setBlock(new BlockPos(x, 3, 10), ModBlocks.THERMAL_DUCT.get());
            helper.setBlock(new BlockPos(x, 2, 10), Blocks.BRICKS);
            helper.setBlock(new BlockPos(x, 4, 10), Blocks.BRICKS);
            helper.setBlock(new BlockPos(x, 3, 9), Blocks.BRICKS);
            helper.setBlock(new BlockPos(x, 3, 11), Blocks.BRICKS);
        }
        placeGrille(helper, new BlockPos(5, 3, 10), Direction.EAST, 6);
        placeGrille(helper, new BlockPos(26, 3, 10), Direction.EAST, 6);

        BlockPos westAAnchor = helper.absolutePos(new BlockPos(wallRel - 2, 3, 3));
        BlockPos eastAAnchor = helper.absolutePos(new BlockPos(relBoundary + 1, 3, 3));
        BlockPos westBAnchor = helper.absolutePos(new BlockPos(3, 3, 10));
        BlockPos eastBAnchor = helper.absolutePos(new BlockPos(28, 3, 10));

        ServerLevel level = helper.getLevel();
        RoomWorldManager mgr = RoomWorldManager.get(level);
        mgr.loadFromSavedData(new SpaceIndustrySavedData());
        mgr.forceRescan(List.of(westAAnchor, eastAAnchor, westBAnchor, eastBAnchor));

        RoomWorldManager.RuntimeRoom westA = mgr.roomAt(westAAnchor);
        RoomWorldManager.RuntimeRoom eastA = mgr.roomAt(eastAAnchor);
        RoomWorldManager.RuntimeRoom westB = mgr.roomAt(westBAnchor);
        RoomWorldManager.RuntimeRoom eastB = mgr.roomAt(eastBAnchor);
        helper.assertTrue(westA != null && westA.status == RoomStatus.CLOSED && westA.voxels.size() == 36,
                "west room A must be CLOSED with 36 voxels");
        helper.assertTrue(eastA != null && eastA.status == RoomStatus.CLOSED && eastA.voxels.size() == 27,
                "east room A must be CLOSED with 27 voxels");
        helper.assertTrue(westB != null && westB.status == RoomStatus.CLOSED && westB.voxels.size() == 27,
                "west room B must be CLOSED with 27 voxels");
        helper.assertTrue(eastB != null && eastB.status == RoomStatus.CLOSED && eastB.voxels.size() == 27,
                "east room B must be CLOSED with 27 voxels");

        helper.assertTrue(countEdges(mgr, ThermalEdge.DirectGrille.class) == 1,
                "expected one authoritative DirectGrille edge, got " + countEdges(mgr, ThermalEdge.DirectGrille.class));
        helper.assertTrue(countEdges(mgr, ThermalEdge.OpenSharedDoor.class) == 1,
                "expected one authoritative OpenSharedDoor edge, got " + countEdges(mgr, ThermalEdge.OpenSharedDoor.class));
        helper.assertTrue(countEdges(mgr, ThermalEdge.DuctLink.class) == 1,
                "expected one authoritative DuctLink edge, got " + countEdges(mgr, ThermalEdge.DuctLink.class));

        // Unload only the east room A chunk: west A must stay active while the authoritative
        // grille/door edges touching the suspended side remain recorded.
        VoxelPos eastAVoxel = NeoForgeWorldView.toVoxelPos(eastAAnchor);
        int cxA = eastAVoxel.chunkX();
        int czA = eastAVoxel.chunkZ();
        long eastAKey = SteamLoopRuntime.chunkKey(cxA, czA);
        mgr.onChunkUnload(cxA, czA);
        RoomWorldManager.RuntimeRoom westAAfterUnload = mgr.roomAt(westAAnchor);
        RoomWorldManager.RuntimeRoom eastAAfterUnload = mgr.roomAt(eastAAnchor);
        helper.assertTrue(westAAfterUnload != null && westAAfterUnload.status == RoomStatus.CLOSED
                && !westAAfterUnload.frozen, "unaffected west room A must keep ticking");
        helper.assertTrue(eastAAfterUnload != null && eastAAfterUnload.status == RoomStatus.PENDING_UNLOADED
                && eastAAfterUnload.frozen, "east room A must freeze as PENDING_UNLOADED");
        helper.assertTrue(countEdges(mgr, ThermalEdge.DirectGrille.class) == 1
                        && countEdges(mgr, ThermalEdge.OpenSharedDoor.class) == 1
                        && countEdges(mgr, ThermalEdge.DuctLink.class) == 1,
                "DirectGrille / OpenSharedDoor / DuctLink must remain in authoritativeEdges while a neighbour is suspended");

        // Duplicate load events are idempotent; rescan executes once all required chunks are FULL.
        mgr.onChunkLoad(cxA, czA);
        mgr.onChunkLoad(cxA, czA);
        helper.assertTrue(mgr.pendingRescanChunks().size() == 1
                        && mgr.pendingRescanChunks().contains(eastAKey),
                "duplicate chunk load must enqueue exactly one rescan for the chunk, got " + mgr.pendingRescanChunks());
        mgr.tick();
        helper.assertTrue(mgr.pendingRescanChunks().isEmpty(),
                "queued rescan must execute when required chunks are FULL and BEs are ready");
        RoomWorldManager.RuntimeRoom eastAReloaded = mgr.roomAt(eastAAnchor);
        helper.assertTrue(eastAReloaded != null && eastAReloaded.status == RoomStatus.CLOSED
                && !eastAReloaded.frozen, "east room A must verify CLOSED after chunk reload");
        helper.assertTrue(countEdges(mgr, ThermalEdge.DirectGrille.class) == 1
                        && countEdges(mgr, ThermalEdge.OpenSharedDoor.class) == 1
                        && countEdges(mgr, ThermalEdge.DuctLink.class) == 1,
                "all three authoritative edge types must still be present after reload");

        // Unload the east room B chunk only: the DuctLink survives while west B keeps running.
        VoxelPos eastBVoxel = NeoForgeWorldView.toVoxelPos(eastBAnchor);
        int cxB = eastBVoxel.chunkX();
        int czB = eastBVoxel.chunkZ();
        mgr.onChunkUnload(cxB, czB);
        RoomWorldManager.RuntimeRoom westBAfterUnload = mgr.roomAt(westBAnchor);
        RoomWorldManager.RuntimeRoom eastBAfterUnload = mgr.roomAt(eastBAnchor);
        helper.assertTrue(westBAfterUnload != null && westBAfterUnload.status == RoomStatus.CLOSED
                && !westBAfterUnload.frozen, "unaffected west room B must keep ticking");
        helper.assertTrue(eastBAfterUnload != null && eastBAfterUnload.status == RoomStatus.PENDING_UNLOADED
                && eastBAfterUnload.frozen, "east room B must freeze as PENDING_UNLOADED");
        helper.assertTrue(countEdges(mgr, ThermalEdge.DuctLink.class) == 1,
                "DuctLink must remain in authoritativeEdges while one side is suspended");
        mgr.onChunkLoad(cxB, czB);
        mgr.onChunkLoad(cxB, czB);
        mgr.tick();
        helper.assertTrue(mgr.pendingRescanChunks().isEmpty(),
                "queued reload rescan for east room B must execute");
        RoomWorldManager.RuntimeRoom eastBReloaded = mgr.roomAt(eastBAnchor);
        helper.assertTrue(eastBReloaded != null && eastBReloaded.status == RoomStatus.CLOSED
                && !eastBReloaded.frozen, "east room B must verify CLOSED after reload");
        helper.assertTrue(countEdges(mgr, ThermalEdge.DuctLink.class) == 1,
                "DuctLink must still be present and valid after reload");

        // After reload, the retained authoritative edges actually drive heat flow again.
        BlockPos grilleAbs = helper.absolutePos(new BlockPos(wallRel, 3, 3));
        mgr.injectHeat(westAAnchor, 5000.0);
        double eastBefore = mgr.roomAt(eastAAnchor).lastTempC;
        for (int i = 0; i < 4; i++) {
            mgr.stepThermalNetwork(0.25);
        }
        helper.assertTrue(mgr.roomAt(eastAAnchor).lastTempC > eastBefore,
                "reloaded grille/door edges must conduct heat into east room A");
        RoomWorldManager.GrilleFlow flow = mgr.grilleFlowAt(grilleAbs);
        helper.assertTrue(flow != null && Math.abs(flow.powerAToB()) > 0.1,
                "observed grille flow must be recorded from authoritative edge, got " + flow);
        helper.assertTrue(!mgr.observedFlows().isEmpty(),
                "observedFlows must be populated from the thermal step");
        helper.assertTrue(mgr.maxSubstepResidualPerSec() < 0.01,
                "thermal residual must stay below 0.01 U/s, got " + mgr.maxSubstepResidualPerSec());
        mgr.loadFromSavedData(new SpaceIndustrySavedData());
        helper.succeed();
    }

    @GameTest(templateNamespace = SpaceIndustryMod.MOD_ID, template = "empty_16x10x16")
    public static void duplicateUnloadAndLoadEventsAreIdempotentByGeneration(GameTestHelper helper) {
        BlockPos origin = helper.absolutePos(new BlockPos(0, 0, 0));
        int baseX = findSafeInteriorBase(origin.getX());
        int baseZ = findSafeInteriorBase(origin.getZ());
        helper.assertTrue(baseX > 0 && baseZ > 0, "failed to locate chunk-interior safe room base");
        placeRoom(helper, baseX - 1, baseX + 3, 1, 5, baseZ - 1, baseZ + 3,
                baseX, baseX + 2, 2, 4, baseZ, baseZ + 2);
        BlockPos anchorAbs = helper.absolutePos(new BlockPos(baseX + 1, 3, baseZ + 1));

        ServerLevel level = helper.getLevel();
        RoomWorldManager mgr = RoomWorldManager.get(level);
        mgr.loadFromSavedData(new SpaceIndustrySavedData());
        mgr.forceRescan(List.of(anchorAbs));
        RoomWorldManager.RuntimeRoom room = mgr.roomAt(anchorAbs);
        helper.assertTrue(room != null && room.status == RoomStatus.CLOSED,
                "freeze test room must be CLOSED");

        VoxelPos portVoxel = NeoForgeWorldView.toVoxelPos(anchorAbs);
        long chunkKey = SteamLoopRuntime.chunkKey(portVoxel.chunkX(), portVoxel.chunkZ());
        Set<VoxelPos> portCells = Set.of(portVoxel);
        Set<VoxelPos> chamberCells = Set.of(portVoxel, portVoxel.offset(1, 0, 0));
        Set<Long> requiredChunks = Set.of(chunkKey);
        SpaceIndustrySavedData.PersistedSteamLoop persisted = new SpaceIndustrySavedData.PersistedSteamLoop(
                "loop-freeze-test", 7L, portCells, chamberCells, requiredChunks,
                5.0, 2.0, 1.0, 0.5, 500.0, 250.0, 4.0, 2.0, 0.25, 42L);

        // PersistedSteamLoop must round-trip all fields with schemaVersion=2.
        SpaceIndustrySavedData roundTripData = new SpaceIndustrySavedData();
        roundTripData.replaceSteamLoops(List.of(persisted));
        CompoundTag loopTag = roundTripData.save(new CompoundTag(), level.registryAccess());
        SpaceIndustrySavedData reloadedData = SpaceIndustrySavedData.load(loopTag, level.registryAccess());
        helper.assertTrue(reloadedData.schemaVersion() == 2 && !reloadedData.discardedLegacySave(),
                "saved schemaVersion=2 loop data must load cleanly");
        helper.assertTrue(reloadedData.steamLoops().size() == 1,
                "expected one persisted steam loop, got " + reloadedData.steamLoops().size());
        SpaceIndustrySavedData.PersistedSteamLoop rehydrated = reloadedData.steamLoops().getFirst();
        helper.assertTrue(rehydrated.loopId().equals("loop-freeze-test")
                        && rehydrated.generation() == 7L && rehydrated.lastCommitNonce() == 42L
                        && rehydrated.waterKg() == 5.0 && rehydrated.condKg() == 2.0
                        && rehydrated.highKg() == 1.0 && rehydrated.lowKg() == 0.5
                        && rehydrated.highU() == 500.0 && rehydrated.lowU() == 250.0
                        && rehydrated.highVol() == 4.0 && rehydrated.lowVol() == 2.0
                        && rehydrated.pendingReturnKg() == 0.25
                        && rehydrated.portCells().equals(portCells)
                        && rehydrated.chamberCells().equals(chamberCells)
                        && rehydrated.requiredChunks().equals(requiredChunks),
                "PersistedSteamLoop fields must round-trip exactly");

        SteamLoopRuntime.ActiveLoop loop = mgr.steamLoops().registerLoop(persisted);
        helper.assertTrue(!loop.frozen(), "registered loop must be active while its chunk is loaded");
        helper.assertTrue("loop-freeze-test".equals(mgr.portToLoop().get(portVoxel)),
                "portToLoop must index the registered loop's port cells");
        helper.assertTrue(mgr.chunkToLoops().getOrDefault(chunkKey, Set.of()).contains("loop-freeze-test"),
                "chunkToLoops must index every required chunk of the loop");

        double waterBefore = loop.state().waterMassKg();
        double condBefore = loop.state().condensateMassKg();
        double highBefore = loop.state().highSteamMassKg();
        double lowBefore = loop.state().lowSteamMassKg();
        double highUBefore = loop.state().highSteamInternalU();
        double lowUBefore = loop.state().lowSteamInternalU();
        double highVolBefore = loop.state().highChamberVolume();
        double lowVolBefore = loop.state().lowChamberVolume();
        double pendingBefore = loop.state().pendingReturnKg();

        int cx = portVoxel.chunkX();
        int cz = portVoxel.chunkZ();
        mgr.onChunkUnload(cx, cz);
        mgr.onChunkUnload(cx, cz);
        helper.assertTrue(loop.frozen(), "loop must freeze when a required chunk unloads");
        RoomWorldManager.RuntimeRoom frozenRoom = mgr.roomAt(anchorAbs);
        helper.assertTrue(frozenRoom != null && frozenRoom.frozen && frozenRoom.status == RoomStatus.PENDING_UNLOADED,
                "the room in the unloaded chunk must freeze as PENDING_UNLOADED");
        assertLoopStateUnchanged(helper, loop.state(), waterBefore, condBefore, highBefore, lowBefore,
                highUBefore, lowUBefore, highVolBefore, lowVolBefore, pendingBefore, 7L, 42L,
                "after duplicate chunk unload");
        helper.assertTrue(mgr.chunkToLoops().getOrDefault(chunkKey, Set.of()).contains("loop-freeze-test"),
                "unloading must not erase chunkToLoops index");
        helper.assertTrue("loop-freeze-test".equals(mgr.portToLoop().get(portVoxel)),
                "unloading must not erase portToLoop index");

        // Frozen loops must not advance M/U on thermal substeps (no offline catch-up).
        for (int i = 0; i < 8; i++) {
            mgr.stepThermalNetwork(0.25);
        }
        assertLoopStateUnchanged(helper, loop.state(), waterBefore, condBefore, highBefore, lowBefore,
                highUBefore, lowUBefore, highVolBefore, lowVolBefore, pendingBefore, 7L, 42L,
                "after thermal steps while frozen");

        mgr.onChunkLoad(cx, cz);
        mgr.onChunkLoad(cx, cz);
        helper.assertTrue(mgr.pendingRescanChunks().size() == 1
                        && mgr.pendingRescanChunks().contains(chunkKey),
                "duplicate chunk load must enqueue a single rescan, got " + mgr.pendingRescanChunks());
        helper.assertTrue(loop.frozen(),
                "chunk load only enqueues a rescan; loop stays frozen until the rescan verifies it");
        assertLoopStateUnchanged(helper, loop.state(), waterBefore, condBefore, highBefore, lowBefore,
                highUBefore, lowUBefore, highVolBefore, lowVolBefore, pendingBefore, 7L, 42L,
                "after duplicate chunk load (no double settlement)");

        // Replaying the exact same verified topology descriptor must be idempotent:
        // it thaws the loop without changing M/U or advancing generation/nonce.
        SteamLoopTopologyScanner.LoopDescriptor verified = new SteamLoopTopologyScanner.LoopDescriptor(
                "loop-freeze-test", portCells, chamberCells, requiredChunks,
                room.roomId, null, null, 0.0, 0, false, 0.0, 4.0, 2.0);
        mgr.steamLoops().applyTopology(List.of(verified));
        assertLoopStateUnchanged(helper, loop.state(), waterBefore, condBefore, highBefore, lowBefore,
                highUBefore, lowUBefore, highVolBefore, lowVolBefore, pendingBefore, 7L, 42L,
                "after first verified topology replay");
        mgr.steamLoops().applyTopology(List.of(verified));
        assertLoopStateUnchanged(helper, loop.state(), waterBefore, condBefore, highBefore, lowBefore,
                highUBefore, lowUBefore, highVolBefore, lowVolBefore, pendingBefore, 7L, 42L,
                "after duplicate verified topology replay");
        helper.assertTrue(loop.portCells().equals(portCells) && loop.loopId().equals("loop-freeze-test"),
                "idempotent replay must preserve loop identity and port cells");
        mgr.loadFromSavedData(new SpaceIndustrySavedData());
        helper.succeed();
    }

    @GameTest(templateNamespace = SpaceIndustryMod.MOD_ID, template = "empty_16x10x16")
    public static void partialRescanWithUnloadedMiddleChunkKeepsSpanningLoopFrozenIntact(
            GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        RoomWorldManager mgr = RoomWorldManager.get(level);
        mgr.loadFromSavedData(new SpaceIndustrySavedData());

        BlockPos origin = helper.absolutePos(new BlockPos(0, 0, 0));
        int[] triple = findThreeConsecutiveFullChunks(level, origin.getX(), origin.getZ());
        if (triple == null) {
            int cx = Math.floorDiv(origin.getX(), 16) - 1;
            int cz = Math.floorDiv(origin.getZ(), 16);
            for (int dx = 0; dx < 3; dx++) {
                level.getChunk(cx + dx, cz);
            }
            triple = new int[]{cx, cz};
        }
        int chunkAx = triple[0];
        int chunkBx = triple[0] + 1;
        int chunkCx = triple[0] + 2;
        int chunkZ = triple[1];
        mgr.onChunkLoad(chunkAx, chunkZ);
        mgr.onChunkLoad(chunkBx, chunkZ);
        mgr.onChunkLoad(chunkCx, chunkZ);
        helper.assertTrue(mgr.steamLoops().isChunkFull(chunkAx, chunkZ)
                        && mgr.steamLoops().isChunkFull(chunkBx, chunkZ)
                        && mgr.steamLoops().isChunkFull(chunkCx, chunkZ),
                "spanning loop test requires three loaded FULL chunks A, B, C");

        VoxelPos portA = cellInChunk(chunkAx, chunkZ, 8, 3, 8);
        VoxelPos portB = cellInChunk(chunkBx, chunkZ, 8, 3, 8);
        VoxelPos portC = cellInChunk(chunkCx, chunkZ, 8, 3, 8);
        VoxelPos chamberA = cellInChunk(chunkAx, chunkZ, 9, 4, 8);
        VoxelPos chamberC = cellInChunk(chunkCx, chunkZ, 9, 4, 8);
        Set<VoxelPos> portCells = Set.of(portA, portB, portC);
        Set<VoxelPos> chamberCells = Set.of(portA, chamberA, portC, chamberC);
        Set<VoxelPos> allCells = new HashSet<>(portCells);
        allCells.addAll(chamberCells);
        Set<Long> requiredChunks = SteamLoopRuntime.requiredChunksFor(allCells);
        long chunkAKey = SteamLoopRuntime.chunkKey(chunkAx, chunkZ);
        long chunkBKey = SteamLoopRuntime.chunkKey(chunkBx, chunkZ);
        long chunkCKey = SteamLoopRuntime.chunkKey(chunkCx, chunkZ);
        helper.assertTrue(requiredChunks.equals(Set.of(chunkAKey, chunkBKey, chunkCKey)),
                "spanning loop requiredChunks must cover chunks A, B and C, got " + requiredChunks);

        SpaceIndustrySavedData.PersistedSteamLoop persisted = new SpaceIndustrySavedData.PersistedSteamLoop(
                "spanning-loop", 11L, portCells, chamberCells, requiredChunks,
                4.0, 1.5, 2.0, 0.75, 400.0, 150.0, 3.0, 2.0, 0.5, 33L);
        SteamLoopRuntime.ActiveLoop loop = mgr.steamLoops().registerLoop(persisted);
        helper.assertTrue(!loop.frozen(),
                "registered spanning loop must be ready while chunks A, B and C are loaded");

        mgr.onChunkUnload(chunkBx, chunkZ);
        helper.assertTrue(loop.frozen(),
                "spanning loop must freeze when its middle required chunk B unloads");
        mgr.forceRescan(List.of());
        assertSpanningLoopIntact(helper, mgr, loop, portCells, chamberCells, requiredChunks,
                "after forceRescan with middle chunk B unloaded");

        // Task 6 has no v0.5 component blocks yet, so no partial scanner
        // descriptor is emitted; inject the partial A+C descriptor directly.
        SteamLoopTopologyScanner.LoopDescriptor partialAC = new SteamLoopTopologyScanner.LoopDescriptor(
                "partial-ac",
                Set.of(portA, portC),
                Set.of(portA, chamberA, portC, chamberC),
                SteamLoopRuntime.requiredChunksFor(Set.of(portA, chamberA, portC, chamberC)),
                null, null, null, 2.0, 1, false, 0.0, 3.0, 2.0);
        mgr.steamLoops().applyTopology(List.of(partialAC), Set.of("suspended-room-b"));
        assertSpanningLoopIntact(helper, mgr, loop, portCells, chamberCells, requiredChunks,
                "after partial A+C descriptor with suspended room B");
        helper.assertTrue(mgr.steamLoops().loop("partial-ac") == null,
                "partial A+C descriptor must not create a replacement loop");

        SteamLoopTopologyScanner.LoopDescriptor partialA = new SteamLoopTopologyScanner.LoopDescriptor(
                "partial-a",
                Set.of(portA),
                Set.of(portA, chamberA),
                SteamLoopRuntime.requiredChunksFor(Set.of(portA, chamberA)),
                null, null, null, 1.0, 0, true, 0.0, 3.0, 2.0);
        mgr.steamLoops().applyTopology(List.of(partialA));
        assertSpanningLoopIntact(helper, mgr, loop, portCells, chamberCells, requiredChunks,
                "after partial A-only descriptor");
        helper.assertTrue(mgr.steamLoops().loop("partial-a") == null,
                "partial A-only descriptor must not create a replacement loop");

        mgr.onChunkLoad(chunkBx, chunkZ);
        mgr.loadFromSavedData(new SpaceIndustrySavedData());
        helper.succeed();
    }

    @GameTest(templateNamespace = SpaceIndustryMod.MOD_ID, template = "empty_16x10x16")
    public static void confirmedLoopRemovalAccountsHeatOpenExhaustAndOrphanLiquid(
            GameTestHelper helper) {
        BlockPos origin = helper.absolutePos(new BlockPos(0, 0, 0));
        int baseX = findSafeInteriorBase(origin.getX());
        int baseZ = findSafeInteriorBase(origin.getZ());
        helper.assertTrue(baseX > 0 && baseZ > 0, "failed to locate chunk-interior safe base");
        VoxelPos portVoxel = NeoForgeWorldView.toVoxelPos(
                helper.absolutePos(new BlockPos(baseX, 3, baseZ)));
        Set<VoxelPos> portCells = Set.of(portVoxel);
        Set<VoxelPos> chamberCells = Set.of(portVoxel, portVoxel.offset(1, 0, 0));
        Set<Long> requiredChunks = SteamLoopRuntime.requiredChunksFor(chamberCells);

        SpaceIndustrySavedData savedData = new SpaceIndustrySavedData();
        SteamLoopRuntime runtime = new SteamLoopRuntime(
                helper.getLevel(), SimParams.defaults(), savedData);
        SpaceIndustrySavedData.PersistedSteamLoop record = new SpaceIndustrySavedData.PersistedSteamLoop(
                "loop-removal-accounting", 3L, portCells, chamberCells, requiredChunks,
                5.0, 2.0, 1.0, 0.5, 500.0, 250.0, 4.0, 2.0, 0.25, 9L);
        SteamLoopRuntime.ActiveLoop loop = runtime.registerLoop(record);
        helper.assertTrue(!loop.frozen(),
                "registered removal-accounting loop must be loaded and ready");

        double expectedBreachHeat = 500.0 + 250.0;
        double expectedOpenExhaustKg = 1.0 + 0.5;
        double expectedOrphanLiquidKg = 5.0 + 2.0 + 0.25;
        runtime.applyTopology(List.of(), Set.of());
        helper.assertTrue(runtime.loops().isEmpty(),
                "confirmed removal must retire the loop");
        helper.assertTrue(Double.doubleToLongBits(savedData.totalBreachHeat())
                        == Double.doubleToLongBits(expectedBreachHeat),
                "totalBreachHeat must equal loop steam enthalpy, got " + savedData.totalBreachHeat());
        helper.assertTrue(Double.doubleToLongBits(savedData.totalOpenExhaustKg())
                        == Double.doubleToLongBits(expectedOpenExhaustKg),
                "totalOpenExhaustKg must equal loop vented steam mass, got "
                        + savedData.totalOpenExhaustKg());
        helper.assertTrue(Double.doubleToLongBits(savedData.totalOrphanLiquidKg())
                        == Double.doubleToLongBits(expectedOrphanLiquidKg),
                "totalOrphanLiquidKg must equal loop liquid mass, got "
                        + savedData.totalOrphanLiquidKg());

        CompoundTag saved = savedData.save(new CompoundTag(), helper.getLevel().registryAccess());
        SpaceIndustrySavedData reloaded = SpaceIndustrySavedData.load(
                saved, helper.getLevel().registryAccess());
        helper.assertTrue(reloaded.totalBreachHeat() == expectedBreachHeat
                        && reloaded.totalOpenExhaustKg() == expectedOpenExhaustKg
                        && reloaded.totalOrphanLiquidKg() == expectedOrphanLiquidKg,
                "removal heat/exhaust/orphan-liquid totals must round-trip in NBT");
        helper.succeed();
    }

    private static void assertSpanningLoopIntact(
            GameTestHelper helper,
            RoomWorldManager mgr,
            SteamLoopRuntime.ActiveLoop loop,
            Set<VoxelPos> portCells,
            Set<VoxelPos> chamberCells,
            Set<Long> requiredChunks,
            String label
    ) {
        helper.assertTrue(mgr.steamLoops().loops().size() == 1
                        && mgr.steamLoops().loop("spanning-loop") == loop,
                label + ": spanning loop must remain the only loop");
        helper.assertTrue(loop.frozen() && loop.needsReloadVerification(),
                label + ": unresolved spanning loop must stay frozen pending reload verification");
        helper.assertTrue(loop.portCells().equals(portCells)
                        && loop.chamberCells().equals(chamberCells)
                        && loop.requiredChunks().equals(requiredChunks),
                label + ": loop cells and requiredChunks must stay verbatim");
        assertLoopStateUnchanged(helper, loop.state(),
                4.0, 1.5, 2.0, 0.75, 400.0, 150.0, 3.0, 2.0, 0.5, 11L, 33L, label);
        for (Long key : requiredChunks) {
            helper.assertTrue(mgr.chunkToLoops().getOrDefault(key, Set.of()).contains("spanning-loop"),
                    label + ": chunkToLoops must keep spanning-loop for all required chunks");
        }
        for (VoxelPos port : portCells) {
            helper.assertTrue("spanning-loop".equals(mgr.portToLoop().get(port)),
                    label + ": portToLoop must keep spanning-loop port index");
        }
    }

    private static int[] findThreeConsecutiveFullChunks(ServerLevel level, int originX, int originZ) {
        int baseCx = Math.floorDiv(originX, 16);
        int baseCz = Math.floorDiv(originZ, 16);
        for (int dz = -2; dz <= 2; dz++) {
            int cz = baseCz + dz;
            for (int cx = baseCx - 4; cx <= baseCx + 2; cx++) {
                if (isChunkFullNow(level, cx, cz)
                        && isChunkFullNow(level, cx + 1, cz)
                        && isChunkFullNow(level, cx + 2, cz)) {
                    return new int[]{cx, cz};
                }
            }
        }
        return null;
    }

    private static boolean isChunkFullNow(ServerLevel level, int chunkX, int chunkZ) {
        LevelChunk chunk = level.getChunkSource().getChunkNow(chunkX, chunkZ);
        return chunk != null && chunk.getFullStatus().isOrAfter(FullChunkStatus.FULL);
    }

    private static VoxelPos cellInChunk(int chunkX, int chunkZ, int localX, int y, int localZ) {
        return new VoxelPos(chunkX * 16 + localX, y, chunkZ * 16 + localZ);
    }

    private static void assertLoopStateUnchanged(
            GameTestHelper helper,
            SteamLoopState state,
            double water, double cond, double high, double low,
            double highU, double lowU, double highVol, double lowVol, double pending,
            long generation, long lastCommitNonce,
            String label
    ) {
        helper.assertTrue(Double.doubleToLongBits(state.waterMassKg()) == Double.doubleToLongBits(water),
                label + ": water mass changed");
        helper.assertTrue(Double.doubleToLongBits(state.condensateMassKg()) == Double.doubleToLongBits(cond),
                label + ": condensate mass changed");
        helper.assertTrue(Double.doubleToLongBits(state.highSteamMassKg()) == Double.doubleToLongBits(high),
                label + ": high steam mass changed");
        helper.assertTrue(Double.doubleToLongBits(state.lowSteamMassKg()) == Double.doubleToLongBits(low),
                label + ": low steam mass changed");
        helper.assertTrue(Double.doubleToLongBits(state.highSteamInternalU()) == Double.doubleToLongBits(highU),
                label + ": high steam U changed");
        helper.assertTrue(Double.doubleToLongBits(state.lowSteamInternalU()) == Double.doubleToLongBits(lowU),
                label + ": low steam U changed");
        helper.assertTrue(Double.doubleToLongBits(state.highChamberVolume()) == Double.doubleToLongBits(highVol),
                label + ": high chamber volume changed");
        helper.assertTrue(Double.doubleToLongBits(state.lowChamberVolume()) == Double.doubleToLongBits(lowVol),
                label + ": low chamber volume changed");
        helper.assertTrue(Double.doubleToLongBits(state.pendingReturnKg()) == Double.doubleToLongBits(pending),
                label + ": pending return mass changed");
        helper.assertTrue(state.generation() == generation,
                label + ": generation changed from " + generation + " to " + state.generation());
        helper.assertTrue(state.lastCommitNonce() == lastCommitNonce,
                label + ": lastCommitNonce changed from " + lastCommitNonce + " to " + state.lastCommitNonce());
    }

    private static long countEdges(RoomWorldManager mgr, Class<? extends ThermalEdge> type) {
        long count = 0L;
        for (ThermalEdge edge : mgr.authoritativeEdges()) {
            if (type.isInstance(edge)) {
                count++;
            }
        }
        return count;
    }

    private static int findSafeInteriorBase(int originCoord) {
        for (int rel = 1; rel <= 12; rel++) {
            boolean safe = true;
            for (int d = 0; d < 3; d++) {
                int mod = Math.floorMod(originCoord + rel + d, 16);
                if (mod == 0 || mod == 15) {
                    safe = false;
                    break;
                }
            }
            if (safe) {
                return rel;
            }
        }
        return -1;
    }

    private static void placeRoom(
            GameTestHelper helper,
            int sx0, int sx1, int sy0, int sy1, int sz0, int sz1,
            int ix0, int ix1, int iy0, int iy1, int iz0, int iz1
    ) {
        for (int x = sx0; x <= sx1; x++) {
            for (int y = sy0; y <= sy1; y++) {
                for (int z = sz0; z <= sz1; z++) {
                    boolean interior = x >= ix0 && x <= ix1 && y >= iy0 && y <= iy1
                            && z >= iz0 && z <= iz1;
                    helper.setBlock(new BlockPos(x, y, z), interior ? Blocks.AIR : Blocks.BRICKS);
                }
            }
        }
    }

    private static void placeGrille(GameTestHelper helper, BlockPos pos, Direction facing, int opening) {
        helper.setBlock(pos, ModBlocks.THERMAL_LOUVER.get().defaultBlockState()
                .setValue(ThermalLouverBlock.FACING, facing)
                .setValue(ThermalLouverBlock.OPENING, opening * 10));
    }

    private static void placeOpenDoor(GameTestHelper helper, BlockPos lowerPos, Direction facing) {
        BlockState lower = Blocks.OAK_DOOR.defaultBlockState()
                .setValue(DoorBlock.FACING, facing)
                .setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER)
                .setValue(DoorBlock.OPEN, true);
        helper.setBlock(lowerPos, lower);
        helper.setBlock(lowerPos.above(), lower.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER));
    }
}
