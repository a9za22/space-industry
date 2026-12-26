package com.spaceindustry.neoforge.state;

import com.mojang.logging.LogUtils;
import com.spaceindustry.core.config.SimParams;
import com.spaceindustry.core.sim.DebouncedAlert;
import com.spaceindustry.core.spatial.DuctScanResult;
import com.spaceindustry.core.spatial.DuctScanner;
import com.spaceindustry.core.spatial.RoomReconciler;
import com.spaceindustry.core.spatial.RoomScanner;
import com.spaceindustry.core.spatial.RoomStatus;
import com.spaceindustry.core.spatial.ScannedRoom;
import com.spaceindustry.core.spatial.SkylightResult;
import com.spaceindustry.core.steam.ComponentThermalSteamSolver;
import com.spaceindustry.core.steam.ComponentThermalSteamSolver.ComponentInput;
import com.spaceindustry.core.steam.ConductivePlateAccounting;
import com.spaceindustry.core.steam.SolverStepResult;
import com.spaceindustry.core.steam.SteamBranchSpec;
import com.spaceindustry.core.steam.SteamFluidPortController;
import com.spaceindustry.core.steam.SteamLoopState;
import com.spaceindustry.core.steam.SteamParams;
import com.spaceindustry.core.thermal.ThermalEdge;
import com.spaceindustry.core.world.CellKind;
import com.spaceindustry.core.world.Direction6;
import com.spaceindustry.core.world.VoxelPos;
import com.spaceindustry.neoforge.block.components.EvaporatorCasingBlock;
import com.spaceindustry.neoforge.block.components.PressureReliefValveBlockEntity;
import com.spaceindustry.neoforge.block.components.ThermalHearthBedBlockEntity;
import com.spaceindustry.neoforge.block.components.ThermalLouverBlock;
import com.spaceindustry.neoforge.network.RoomVisualSyncPayload;
import com.spaceindustry.neoforge.network.SteamLoopVisualSyncPayload;
import com.spaceindustry.neoforge.network.VisualSyncFilter;
import com.spaceindustry.neoforge.registry.ModBlocks;
import com.spaceindustry.neoforge.world.MaterialClassifier;
import com.spaceindustry.neoforge.world.NeoForgeWorldView;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.network.PacketDistributor;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;

/**
 * Authoritative server-side room & steam-loop manager per {@link ServerLevel}.
 *
 * <p>Separates durable authoritative topology edges
 * ({@link ThermalEdge.DirectGrille}, {@link ThermalEdge.DuctLink},
 * {@link ThermalEdge.OpenSharedDoor}) from transient {@link #observedFlows()}.
 * Required chunks of a room or steam loop freeze only the affected entity when
 * they unload (preserving M/U, no offline catch-up); unknown boundaries retain
 * old linkage rather than treating a pipe as broken. Chunk loads only enqueue a
 * rescan that runs once all required chunks are FULL and block entities are
 * ready. Every 5 ticks the coupled
 * {@link ComponentThermalSteamSolver} evolves rooms and active steam loops.</p>
 */
public final class RoomWorldManager {
    private static final Map<ServerLevel, RoomWorldManager> INSTANCES = new WeakHashMap<>();
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final double ROOM_HEAT_STRESS_ON_C = 150.0;
    private static final double ROOM_HEAT_STRESS_OFF_C = 140.0;
    private static final double SURGE_RATIO_ON = 0.5;
    private static final double SURGE_RATIO_OFF = 0.4;
    private static final double DRY_BURN_TEMP_C = 100.0;
    private static final double FLAG_ON = 0.5;
    private static final double FLAG_OFF = 0.4;

    private final ServerLevel level;
    private final SimParams params = SimParams.defaults();
    private final RoomScanner scanner = new RoomScanner(params);
    private final RoomReconciler reconciler = new RoomReconciler(params);
    private final DuctScanner ductScanner = new DuctScanner(params);
    private final ComponentThermalSteamSolver componentSolver = new ComponentThermalSteamSolver(params);
    private final SteamLoopTopologyScanner topologyScanner = new SteamLoopTopologyScanner();
    private final SpaceIndustrySavedData savedData;
    private final SteamLoopRuntime steamLoops;

    private final Map<String, RuntimeRoom> rooms = new LinkedHashMap<>();
    private final Map<VoxelPos, String> voxelToRoomId = new HashMap<>();

    private final List<String> topologyRoomOrder = new ArrayList<>();
    private final List<RuntimeRoom> topologyRooms = new ArrayList<>();
    private final List<EdgeRecord> edgeRecords = new ArrayList<>();
    private final List<ThermalEdge> authoritativeEdges = new ArrayList<>();
    private final List<GrilleFlow> observedFlows = new ArrayList<>();

    private final Set<VoxelPos> dirtySeeds = new LinkedHashSet<>();
    private final Set<UUID> heatViewPlayers = new HashSet<>();
    private final Set<Long> pendingRescanChunks = new LinkedHashSet<>();

    private int rescanCooldownTicks = -1;
    private long tickCounter;
    private double maxSubstepResidualPerSec;
    private double maxMassResidualKg;

    private final Map<String, VisualSyncFilter.RoomSample> latestRoomSamples = new LinkedHashMap<>();
    private final Map<String, VisualSyncFilter.LoopSample> latestLoopSamples = new LinkedHashMap<>();
    private final Map<String, VisualSyncFilter.RoomSample> lastEmittedRoomSamples = new LinkedHashMap<>();
    private final Map<String, VisualSyncFilter.LoopSample> lastEmittedLoopSamples = new LinkedHashMap<>();
    private final Map<String, DebouncedAlert> roomHeatAlerts = new LinkedHashMap<>();
    private final Map<String, LoopVisualTracker> loopVisualTrackers = new LinkedHashMap<>();
    private final Map<String, Integer> roomEmitCounts = new LinkedHashMap<>();
    private final Map<String, Integer> loopEmitCounts = new LinkedHashMap<>();
    private int totalRoomEmits;
    private int totalLoopEmits;
    private long topologyGeneration;
    private ProcessHeatHook processHeatHook;

    /**
     * Optional process-heat contributor (e.g. the Create hot-air fan adapter).
     * Proposals are added to the same per-room proposal/floor accounting as the
     * thermal hearth beds and clamped atomically against room available heat
     * above the highest process floor, so no two consumers can double-spend a
     * room's heat pool.
     */
    public interface ProcessHeatHook {
        void proposeProcessHeat(ProcessHeatCollector collector, double dt);

        void commitProcessHeat(List<AcceptedProcessHeat> accepted);
    }

    /** One accepted/rejected process-heat proposal reported after a committed solver step. */
    public record AcceptedProcessHeat(Object token, double proposedU, double acceptedU) {
    }

    private record FanHeatProposal(int roomIndex, double proposedU, Object token) {
    }

    /**
     * Collector handed to {@link ProcessHeatHook#proposeProcessHeat} inside
     * {@link #stepThermalNetwork(double)}. Only rooms active in this step are
     * accepted; proposals for other rooms are ignored.
     */
    public static final class ProcessHeatCollector {
        private final Map<String, Integer> idToIndex;
        private final double[] roomProposedU;
        private final double[] roomProcessFloorC;
        private final List<FanHeatProposal> proposals = new ArrayList<>();

        private ProcessHeatCollector(
                Map<String, Integer> idToIndex,
                double[] roomProposedU,
                double[] roomProcessFloorC) {
            this.idToIndex = idToIndex;
            this.roomProposedU = roomProposedU;
            this.roomProcessFloorC = roomProcessFloorC;
        }

        public void addProposal(String roomId, double proposedU, double floorC, Object token) {
            if (roomId == null || token == null || !(proposedU > 0.0) || !Double.isFinite(proposedU)) {
                return;
            }
            Integer roomIndex = idToIndex.get(roomId);
            if (roomIndex == null) {
                return;
            }
            int i = roomIndex;
            roomProposedU[i] += proposedU;
            if (Double.isFinite(floorC)
                    && (Double.isNaN(roomProcessFloorC[i]) || floorC > roomProcessFloorC[i])) {
                roomProcessFloorC[i] = floorC;
            }
            proposals.add(new FanHeatProposal(i, proposedU, token));
        }

        private List<FanHeatProposal> proposals() {
            return proposals;
        }
    }

    private static final class LoopVisualTracker {
        final DebouncedAlert reliefAlert;
        final DebouncedAlert surgeAlert;
        final DebouncedAlert dryBurnAlert;

        LoopVisualTracker(double debounceSeconds) {
            this.reliefAlert = new DebouncedAlert(FLAG_ON, FLAG_OFF, true, debounceSeconds);
            this.surgeAlert = new DebouncedAlert(SURGE_RATIO_ON, SURGE_RATIO_OFF, true, debounceSeconds);
            this.dryBurnAlert = new DebouncedAlert(FLAG_ON, FLAG_OFF, true, debounceSeconds);
        }
    }

    public record GrilleFlow(VoxelPos pos, String roomAId, String roomBId, double opening, double powerAToB) {
    }

    public static final class RuntimeRoom {
        public String roomId;
        public RoomStatus status;
        public VoxelPos anchor;
        public ScannedRoom scan;
        public Set<VoxelPos> voxels;
        public double storedHeatU;
        public double lastTempC;
        public double prevTempC;
        public long greenhouseGrowthStages;
        public boolean frozen;
        public boolean needsReloadVerification;
        private final Set<ChunkPos> requiredChunks = new HashSet<>();
        private final Map<BlockPos, ScannedItemInterface> itemInterfaces = new HashMap<>();

        RuntimeRoom(String roomId, RoomStatus status, VoxelPos anchor, ScannedRoom scan, Set<VoxelPos> voxels,
                    double storedHeatU, boolean needsReloadVerification, SimParams params) {
            this.roomId = roomId;
            this.status = status;
            this.anchor = anchor;
            this.scan = scan;
            this.voxels = voxels;
            // Include the shell: the last wall can be in a neighbouring chunk.
            for (VoxelPos v : voxels) {
                int cx = v.chunkX(), cz = v.chunkZ();
                requiredChunks.add(new ChunkPos(cx, cz));
                if ((v.x() & 15) == 0) requiredChunks.add(new ChunkPos(cx - 1, cz));
                if ((v.x() & 15) == 15) requiredChunks.add(new ChunkPos(cx + 1, cz));
                if ((v.z() & 15) == 0) requiredChunks.add(new ChunkPos(cx, cz - 1));
                if ((v.z() & 15) == 15) requiredChunks.add(new ChunkPos(cx, cz + 1));
            }
            this.storedHeatU = storedHeatU;
            this.needsReloadVerification = needsReloadVerification;
            this.lastTempC = computeTemp(params);
            this.prevTempC = this.lastTempC;
        }

        public double computeTemp(SimParams params) {
            if (voxels.isEmpty()) {
                return params.ambientTempC();
            }
            double capacity = (scan != null)
                    ? scan.effectiveHeatCapacityU(params)
                    : params.heatCapacityPerVoxel() * voxels.size();
            if (!(capacity > 0.0)) {
                return params.ambientTempC();
            }
            return params.ambientTempC() + storedHeatU / capacity;
        }

        public String trendArrow() {
            double delta = lastTempC - prevTempC;
            if (delta > 0.01) {
                return "升温 ↑";
            }
            if (delta < -0.01) {
                return "降温 ↓";
            }
            return "稳定 →";
        }
    }

    private enum EdgeKind {
        DIRECT_GRILLE,
        OPEN_SHARED_DOOR,
        DUCT_LINK
    }

    /**
     * Durable topology edge record addressed by stable room IDs. Indices are
     * derived only when materializing the public {@link #authoritativeEdges()}
     * list against the stable topology room order.
     */
    private record EdgeRecord(
            EdgeKind kind,
            String roomAId,
            String roomBId,
            VoxelPos pos,
            double openingA,
            double openingB,
            int doorCount,
            int ductLength,
            double totalShellConductanceK,
            boolean valid,
            Set<Long> requiredChunks
    ) {
        EdgeRecord {
            requiredChunks = requiredChunks == null ? Set.of() : Set.copyOf(requiredChunks);
        }

        String key() {
            return kind.name() + '|' + roomAId + '|' + roomBId + '|' + (pos == null ? 0L : pos.asLong());
        }

        ThermalEdge toThermalEdge(int idxA, int idxB) {
            return switch (kind) {
                case DIRECT_GRILLE -> new ThermalEdge.DirectGrille(idxA, idxB, openingA);
                case OPEN_SHARED_DOOR -> new ThermalEdge.OpenSharedDoor(idxA, idxB, doorCount);
                case DUCT_LINK -> new ThermalEdge.DuctLink(
                        idxA, idxB, ductLength, openingA, openingB, totalShellConductanceK, valid);
            };
        }
    }

    private record HearthBedProposal(
            ThermalHearthBedBlockEntity bed,
            int roomIndex,
            double proposedU,
            double powerU
    ) {
    }

    private RoomWorldManager(ServerLevel level) {
        this.level = level;
        this.savedData = level.getDataStorage().computeIfAbsent(
                SpaceIndustrySavedData.FACTORY,
                SpaceIndustrySavedData.DATA_NAME
        );
        this.steamLoops = new SteamLoopRuntime(level, params, savedData);
        loadFromSavedData(this.savedData);
    }

    public static RoomWorldManager get(ServerLevel level) {
        synchronized (INSTANCES) {
            return INSTANCES.computeIfAbsent(level, RoomWorldManager::new);
        }
    }

    public static void clearCache() {
        synchronized (INSTANCES) {
            for (RoomWorldManager manager : INSTANCES.values()) {
                manager.clearVisualSyncState();
            }
            INSTANCES.clear();
        }
    }

    /** Evicts one unloaded server level and clears its cached visual trackers. */
    public static void evictLevel(ServerLevel level) {
        if (level == null) {
            return;
        }
        synchronized (INSTANCES) {
            RoomWorldManager manager = INSTANCES.remove(level);
            if (manager != null) {
                manager.clearVisualSyncState();
            }
        }
    }

    public SimParams params() {
        return params;
    }

    public SpaceIndustrySavedData savedData() {
        return savedData;
    }

    public SteamLoopRuntime steamLoops() {
        return steamLoops;
    }

    public Map<Long, Set<String>> chunkToLoops() {
        return steamLoops.chunkToLoops();
    }

    public Map<VoxelPos, String> portToLoop() {
        return steamLoops.portToLoop();
    }

    public SteamLoopRuntime.ActiveLoop steamLoopAt(BlockPos pos) {
        return pos == null ? null : steamLoops.loopAt(NeoForgeWorldView.toVoxelPos(pos));
    }

    public RuntimeRoom roomById(String roomId) {
        return roomId == null ? null : rooms.get(roomId);
    }

    public long topologyGeneration() {
        return topologyGeneration;
    }

    public ProcessHeatHook processHeatHook() {
        return processHeatHook;
    }

    public void setProcessHeatHook(ProcessHeatHook hook) {
        this.processHeatHook = hook;
    }

    /**
     * Returns the explicit {@code requiredChunks} set of the topology edge whose
     * canonical position equals {@code edgePos} (grille position for
     * DirectGrille, lower door position for OpenSharedDoor, first grille for
     * DuctLink), or an empty set when no edge matches.
     */
    public Set<Long> edgeRequiredChunksAt(BlockPos edgePos) {
        if (edgePos == null) {
            return Set.of();
        }
        VoxelPos vp = NeoForgeWorldView.toVoxelPos(edgePos);
        for (EdgeRecord record : edgeRecords) {
            if (record.pos != null && record.pos.equals(vp)) {
                return record.requiredChunks;
            }
        }
        return Set.of();
    }

    public double maxSubstepResidualPerSec() {
        return maxSubstepResidualPerSec;
    }

    public double maxMassResidualKg() {
        return maxMassResidualKg;
    }

    public Collection<RuntimeRoom> allRooms() {
        return rooms.values();
    }

    public RuntimeRoom roomAt(BlockPos pos) {
        String id = voxelToRoomId.get(NeoForgeWorldView.toVoxelPos(pos));
        return id == null ? null : rooms.get(id);
    }

    public List<ThermalEdge> authoritativeEdges() {
        return Collections.unmodifiableList(authoritativeEdges);
    }

    public List<GrilleFlow> observedFlows() {
        return Collections.unmodifiableList(observedFlows);
    }

    public Set<Long> pendingRescanChunks() {
        return Set.copyOf(pendingRescanChunks);
    }

    public GrilleFlow grilleFlowAt(BlockPos pos) {
        VoxelPos vp = NeoForgeWorldView.toVoxelPos(pos);
        for (GrilleFlow gf : observedFlows) {
            if (gf.pos().equals(vp)) {
                return gf;
            }
        }
        return null;
    }

    public void loadFromSavedData(SpaceIndustrySavedData data) {
        rooms.clear();
        voxelToRoomId.clear();
        edgeRecords.clear();
        authoritativeEdges.clear();
        observedFlows.clear();
        topologyRooms.clear();
        topologyRoomOrder.clear();
        dirtySeeds.clear();
        pendingRescanChunks.clear();
        rescanCooldownTicks = -1;
        tickCounter = 0L;
        maxSubstepResidualPerSec = 0.0;
        maxMassResidualKg = 0.0;
        steamLoops.clearUnloadedChunks();
        clearVisualSyncState();
        topologyGeneration++;

        for (SpaceIndustrySavedData.PersistedRoom pr : data.rooms()) {
            ScannedRoom placeholder = ScannedRoom.simple(pr.status(), pr.voxels(), 0, 0, pr.exposedConductance());
            RuntimeRoom rr = new RuntimeRoom(pr.roomId(), pr.status(), pr.anchor(), placeholder,
                    pr.voxels(), pr.storedHeatU(), true, params);
            rr.frozen = true;
            rooms.put(rr.roomId, rr);
            for (VoxelPos v : rr.voxels) {
                voxelToRoomId.put(v, rr.roomId);
            }
        }
        steamLoops.restoreFromPersisted(data.steamLoops());
        rebuildTopologyRooms();
    }

    public void injectHeat(BlockPos roomPos, double heatU) {
        RuntimeRoom r = roomAt(roomPos);
        if (r != null && r.status == RoomStatus.CLOSED) {
            r.storedHeatU += heatU;
            r.lastTempC = r.computeTemp(params);
            savedData.addInjectedHeat(heatU);
            persistToSavedData();
        }
    }

    /**
     * Injects real firebox combustion heat into the room owning (or adjacent
     * to) the firebox position and accounts it in the fuel-heat ledger.
     */
    public void injectFuelHeat(BlockPos sourcePos, double heatU) {
        RuntimeRoom r = roomForInjection(sourcePos);
        if (r != null && r.status == RoomStatus.CLOSED) {
            r.storedHeatU += heatU;
            r.lastTempC = r.computeTemp(params);
            savedData.addFuelHeat(heatU);
            // Persistence is throttled: the 5-tick thermal step calls
            // persistToSavedData() after committing, so a burning firebox does
            // not rebuild the persisted room/loop lists 20x per second.
        }
    }

    private RuntimeRoom roomForInjection(BlockPos pos) {
        RuntimeRoom r = roomAt(pos);
        if (r != null) {
            return r;
        }
        for (Direction dir : Direction.values()) {
            r = roomAt(pos.relative(dir));
            if (r != null && r.status == RoomStatus.CLOSED) {
                return r;
            }
        }
        return null;
    }

    /**
     * Updates the observed opening of an existing direct-louver/grille thermal
     * edge without triggering a full rescan or freezing the room.
     */
    public void updateLouverOpening(BlockPos pos, double opening) {
        if (pos == null) {
            return;
        }
        VoxelPos vp = NeoForgeWorldView.toVoxelPos(pos);
        double clamped = Math.max(0.0, Math.min(1.0, opening));
        boolean changed = false;
        for (int i = 0; i < edgeRecords.size(); i++) {
            EdgeRecord record = edgeRecords.get(i);
            if (record.kind == EdgeKind.DIRECT_GRILLE && vp.equals(record.pos)) {
                edgeRecords.set(i, new EdgeRecord(
                        record.kind, record.roomAId, record.roomBId, record.pos,
                        clamped, record.openingB, record.doorCount, record.ductLength,
                        record.totalShellConductanceK, record.valid, record.requiredChunks));
                changed = true;
            }
        }
        if (changed) {
            rebuildTopologyRooms();
        }
    }

    public boolean toggleHeatView(UUID playerId) {
        if (heatViewPlayers.contains(playerId)) {
            heatViewPlayers.remove(playerId);
            return false;
        }
        heatViewPlayers.add(playerId);
        return true;
    }

    /** Ignore transfer pulses only in this subscriber. Explicit edits always use onBlockChanged. */
    public void onNeighborNotify(BlockPos pos, BlockState state) {
        RuntimeRoom room = roomAt(pos);
        if (room != null && !room.frozen && !room.needsReloadVerification) {
            ScannedItemInterface dock = room.itemInterfaces.get(pos);
            if (dock != null && dock.matches(level, pos, state)) {
                return;
            }
        }
        onBlockChanged(pos);
    }

    public void onBlockChanged(BlockPos pos) {
        VoxelPos vp = NeoForgeWorldView.toVoxelPos(pos);
        boolean affected = false;
        for (RuntimeRoom rr : rooms.values()) {
            if (touchesRoomShell(rr, vp)
                    || rr.scan.bedSkylights().keySet().stream()
                            .anyMatch(b -> b.x() == vp.x() && b.z() == vp.z() && b.y() < vp.y())
                    || rr.scan.farmlandSkylights().keySet().stream()
                            .anyMatch(b -> b.x() == vp.x() && b.z() == vp.z() && b.y() < vp.y())) {
                rr.frozen = true;
                dirtySeeds.add(rr.anchor);
                affected = true;
            }
        }
        boolean loopAffected = steamLoops.freezeLoopsTouching(vp);
        if (affected || loopAffected) {
            rescanCooldownTicks = 20;
        }
    }

    public void onAnchorPlaced(BlockPos pos) {
        onBlockChanged(pos);
        dirtySeeds.add(NeoForgeWorldView.toVoxelPos(pos));
        rescanCooldownTicks = 20;
    }

    public void onGrilleAdjusted(BlockPos pos) {
        onBlockChanged(pos);
        forceRescan(List.of());
    }

    /**
     * Freezes only rooms and loops whose required chunk set contains the
     * unloaded chunk. Loop M/U is preserved untouched (no offline catch-up);
     * duplicate unload events are idempotent.
     */
    public void onChunkUnload(int chunkX, int chunkZ) {
        steamLoops.onChunkUnload(chunkX, chunkZ);
        for (RuntimeRoom rr : rooms.values()) {
            if (touchesChunk(rr, chunkX, chunkZ)) {
                rr.itemInterfaces.clear();
                rr.status = RoomStatus.PENDING_UNLOADED;
                rr.frozen = true;
                rr.needsReloadVerification = true;
            }
        }
        persistToSavedData();
    }

    /**
     * Chunk load only enqueues a rescan. Rooms and loops stay frozen and M/U
     * untouched until all required chunks are FULL and BEs are ready, at which
     * point {@link #tick()} executes the rescan. Duplicate load events coalesce
     * in one pending-rescan set entry.
     */
    public void onChunkLoad(int chunkX, int chunkZ) {
        long key = SteamLoopRuntime.chunkKey(chunkX, chunkZ);
        steamLoops.onChunkLoad(chunkX, chunkZ);
        boolean relevant = false;
        for (RuntimeRoom rr : rooms.values()) {
            if (touchesChunk(rr, chunkX, chunkZ)
                    && (rr.status == RoomStatus.PENDING_UNLOADED || rr.needsReloadVerification || rr.frozen)) {
                dirtySeeds.add(rr.anchor);
                relevant = true;
            }
        }
        for (SteamLoopRuntime.ActiveLoop loop : steamLoops.loops()) {
            if (loop.requiredChunks().contains(key)) {
                relevant = true;
                break;
            }
        }
        for (EdgeRecord edge : edgeRecords) {
            if (edge.requiredChunks.contains(key)) {
                relevant = true;
                break;
            }
        }
        if (relevant) {
            pendingRescanChunks.add(key);
        }
    }

    public void tick() {
        tickCounter++;
        if (!pendingRescanChunks.isEmpty() && canExecutePendingRescan()) {
            forceRescan(List.of());
        }
        if (rescanCooldownTicks >= 0) {
            if (rescanCooldownTicks == 0) {
                forceRescan(List.of());
                rescanCooldownTicks = -1;
            } else {
                rescanCooldownTicks--;
            }
        }
        // Check reload-pending rooms/loops whose chunks are all loaded and ready
        if (tickCounter % 20 == 0) {
            boolean anyReady = false;
            for (RuntimeRoom rr : rooms.values()) {
                if (rr.needsReloadVerification && allChunksTicking(rr)) {
                    dirtySeeds.add(rr.anchor);
                    anyReady = true;
                }
            }
            boolean anyLoopReady = false;
            for (SteamLoopRuntime.ActiveLoop loop : steamLoops.loops()) {
                if (loop.needsReloadVerification() && steamLoops.isReady(loop)) {
                    anyLoopReady = true;
                    break;
                }
            }
            if (anyReady || anyLoopReady) {
                forceRescan(List.of());
            }
        }

        // FULL permits inspection, not processing. Block entities can stop
        // ticking before ChunkEvent.Unload, or resume without a new Load event.
        for (RuntimeRoom room : rooms.values()) {
            if (!room.frozen && room.status == RoomStatus.CLOSED && !allChunksTicking(room)) {
                room.frozen = true;
                room.needsReloadVerification = true;
            }
        }
        steamLoops.suspendNonTickingLoops();

        // Fixed 4 substeps per second (every 5 game ticks = 0.25 s)
        if (tickCounter % 5 == 0) {
            stepThermalNetwork(params.substepSeconds());
        }
    }

    private boolean canExecutePendingRescan() {
        for (Long key : pendingRescanChunks) {
            if (!steamLoops.isChunkTicking(SteamLoopRuntime.chunkX(key), SteamLoopRuntime.chunkZ(key))) {
                return false;
            }
        }
        for (RuntimeRoom rr : rooms.values()) {
            if (touchesAnyRoomChunk(rr.requiredChunks, pendingRescanChunks) && !allChunksTicking(rr)) {
                return false;
            }
        }
        for (SteamLoopRuntime.ActiveLoop loop : steamLoops.loops()) {
            if (touchesAnyLoopChunk(loop.requiredChunks(), pendingRescanChunks)
                    && !steamLoops.isReady(loop)) {
                return false;
            }
        }
        return true;
    }

    public RoomScanner.ScanNetworkResult forceRescan(Collection<BlockPos> extraSeeds) {
        rescanCooldownTicks = -1;
        pendingRescanChunks.clear();
        topologyGeneration++;
        steamLoops.refreshFrozenForUnavailableDependencies();

        // A scan of an unloaded seed has no voxels. Never reconcile that against a saved factory.
        Set<RuntimeRoom> suspended = new LinkedHashSet<>();
        Set<VoxelPos> seeds = new LinkedHashSet<>(dirtySeeds);
        dirtySeeds.clear();
        for (RuntimeRoom rr : rooms.values()) {
            if (!allChunksTicking(rr)) {
                rr.status = RoomStatus.PENDING_UNLOADED;
                rr.frozen = true;
                rr.needsReloadVerification = true;
                suspended.add(rr);
            } else if (rr.anchor != null) {
                seeds.add(rr.anchor);
            }
        }
        for (BlockPos bp : extraSeeds) {
            seeds.add(NeoForgeWorldView.toVoxelPos(bp));
        }
        for (RuntimeRoom rr : suspended) seeds.removeAll(rr.voxels);
        seeds.removeIf(seed -> !steamLoops.isChunkTicking(seed.chunkX(), seed.chunkZ()));

        NeoForgeWorldView view = new NeoForgeWorldView(level);
        // F-6: authoritative physics always uses the multi-seed network scan,
        // never the single-seed scanRoom helper (only previewReadOnly uses it).
        RoomScanner.ScanNetworkResult network = scanner.scanNetwork(view, seeds);

        List<RoomReconciler.RoomHeatState> oldStates = new ArrayList<>();
        for (RuntimeRoom rr : rooms.values()) {
            if (suspended.contains(rr)) continue;
            oldStates.add(new RoomReconciler.RoomHeatState(rr.roomId, rr.status, rr.voxels, rr.storedHeatU));
        }

        RoomReconciler.ReconcileResult rec = reconciler.reconcile(oldStates, network.rooms());
        savedData.addConstructionHeat(rec.constructionHeatRemoved());
        savedData.addBreachHeat(rec.breachHeatReleased());

        List<String> scannedRoomIds = new ArrayList<>(network.rooms().size());
        Set<String> rescannedIds = new LinkedHashSet<>();
        Map<VoxelPos, String> scannedVoxelToRoom = new HashMap<>();
        rooms.clear();
        voxelToRoomId.clear();
        for (int i = 0; i < network.rooms().size(); i++) {
            ScannedRoom scan = network.rooms().get(i);
            if (scan.voxels().isEmpty()) {
                scannedRoomIds.add(null);
                continue;
            }
            RoomReconciler.RoomHeatState hs = rec.rooms().get(i);
            scannedRoomIds.add(hs.roomId());
            rescannedIds.add(hs.roomId());
            VoxelPos anchor = scan.minCoord();
            RuntimeRoom rr = new RuntimeRoom(hs.roomId(), scan.status(), anchor, scan, scan.voxels(),
                    hs.storedHeatU(), false, params);
            rr.frozen = scan.status() == RoomStatus.PENDING_UNLOADED;
            rooms.put(rr.roomId, rr);
            for (VoxelPos v : rr.voxels) {
                voxelToRoomId.put(v, rr.roomId);
                scannedVoxelToRoom.put(v, rr.roomId);
            }
        }
        for (RuntimeRoom rr : suspended) {
            rooms.put(rr.roomId, rr);
            for (VoxelPos v : rr.voxels) voxelToRoomId.put(v, rr.roomId);
        }

        rebuildEdgeRecords(network, scannedRoomIds, rescannedIds, scannedVoxelToRoom, view);
        rebuildTopologyRooms();

        // Reconcile steam loop topology from scanned v0.5 component roles and
        // authoritative room links. Unknown-loop boundaries are preserved frozen
        // inside SteamLoopRuntime.applyTopology.
        List<SteamLoopTopologyScanner.RoomLink> roomLinks = new ArrayList<>();
        Map<String, Integer> scanIdToIndex = new HashMap<>();
        for (int i = 0; i < scannedRoomIds.size(); i++) {
            String roomId = scannedRoomIds.get(i);
            if (roomId != null) {
                scanIdToIndex.put(roomId, i);
            }
        }
        for (EdgeRecord edge : edgeRecords) {
            Integer ia = scanIdToIndex.get(edge.roomAId);
            Integer ib = scanIdToIndex.get(edge.roomBId);
            if (ia != null && ib != null && !ia.equals(ib)) {
                roomLinks.add(new SteamLoopTopologyScanner.RoomLink(ia, ib));
            }
        }
        List<SteamLoopTopologyScanner.LoopDescriptor> descriptors =
                topologyScanner.scan(params, network, scannedRoomIds, roomLinks);
        Set<String> suspendedRoomIds = new LinkedHashSet<>();
        for (RuntimeRoom rr : suspended) {
            if (rr.roomId != null) {
                suspendedRoomIds.add(rr.roomId);
            }
        }
        steamLoops.applyTopology(descriptors, suspendedRoomIds);
        for (VoxelPos cell : view.observedStorageInterfaces()) {
            RuntimeRoom room = rooms.get(scannedVoxelToRoom.get(cell));
            if (room != null && room.status == RoomStatus.CLOSED) {
                BlockPos pos = NeoForgeWorldView.toBlockPos(cell);
                ScannedItemInterface dock = ScannedItemInterface.capture(level, pos);
                if (dock != null) {
                    room.itemInterfaces.put(pos, dock);
                }
            }
        }
        resyncReliefValveSetpoints();

        observedFlows.clear();
        persistToSavedData();
        // Emit the fresh topology snapshot for goggle/visual clients; alerts
        // are not advanced without a committed thermal step.
        updateVisualSync(List.of(), List.of(), 0.0);
        return network;
    }

    /**
     * Re-syncs every loaded relief valve BE setpoint into its live loop right
     * after a topology rescan. The topology scanner emits {@code 0.0} (default)
     * for valve setpoints, so without this immediate push one solver step could
     * use the 450 kPa default instead of the valve's configured setpoint.
     */
    private void resyncReliefValveSetpoints() {
        Set<BlockPos> valvePositions = new LinkedHashSet<>();
        for (RuntimeRoom rr : rooms.values()) {
            if (rr.scan == null) {
                continue;
            }
            for (VoxelPos cell : rr.scan.reliefValvePositions()) {
                valvePositions.add(NeoForgeWorldView.toBlockPos(cell));
            }
        }
        for (SteamLoopRuntime.ActiveLoop loop : steamLoops.loops()) {
            for (VoxelPos cell : loop.portCells()) {
                valvePositions.add(NeoForgeWorldView.toBlockPos(cell));
            }
        }
        for (BlockPos pos : valvePositions) {
            if (level.getChunkSource().isPositionTicking(ChunkPos.asLong(pos))
                    && level.getBlockEntity(pos) instanceof PressureReliefValveBlockEntity valve) {
                valve.syncSetpoint();
            }
        }
    }

    private void rebuildEdgeRecords(
            RoomScanner.ScanNetworkResult network,
            List<String> scannedRoomIds,
            Set<String> rescannedIds,
            Map<VoxelPos, String> scannedVoxelToRoom,
            NeoForgeWorldView view
    ) {
        Map<String, EdgeRecord> next = new LinkedHashMap<>();
        // Retain old edges whose endpoint was not rescanned (suspended/unknown boundary).
        for (EdgeRecord old : edgeRecords) {
            boolean aScanned = rescannedIds.contains(old.roomAId);
            boolean bScanned = rescannedIds.contains(old.roomBId);
            boolean unknownChunkBoundary = !(aScanned && bScanned) || anyChunkUnavailable(old.requiredChunks);
            if (unknownChunkBoundary
                    && rooms.containsKey(old.roomAId) && rooms.containsKey(old.roomBId)) {
                next.putIfAbsent(old.key(), old);
            }
        }
        // Direct grilles between two scanned CLOSED rooms.
        for (RoomScanner.GrilleLink gl : network.directGrilles()) {
            String idA = scannedRoomIds.get(gl.roomA());
            String idB = scannedRoomIds.get(gl.roomB());
            if (idA == null || idB == null || idA.equals(idB)) {
                continue;
            }
            Set<VoxelPos> grilleCells = new HashSet<>();
            grilleCells.add(gl.grillePos());
            addBorderingRoomCells(grilleCells, gl.grillePos(), idA, idB, scannedVoxelToRoom);
            EdgeRecord edge = new EdgeRecord(
                    EdgeKind.DIRECT_GRILLE, idA, idB, gl.grillePos(),
                    gl.opening(), 0.0, 0, 0, 0.0, true,
                    SteamLoopRuntime.requiredChunksFor(grilleCells));
            next.put(edge.key(), edge);
        }
        // Open shared doors between two scanned CLOSED rooms.
        for (RoomScanner.SharedDoorLink dl : network.openSharedDoors()) {
            String idA = scannedRoomIds.get(dl.roomA());
            String idB = scannedRoomIds.get(dl.roomB());
            if (idA == null || idB == null || idA.equals(idB)) {
                continue;
            }
            Set<VoxelPos> doorCells = new HashSet<>();
            doorCells.add(dl.doorLowerPos());
            VoxelPos doorUpper = dl.doorLowerPos().offset(0, 1, 0);
            doorCells.add(doorUpper);
            addBorderingRoomCells(doorCells, dl.doorLowerPos(), idA, idB, scannedVoxelToRoom);
            addBorderingRoomCells(doorCells, doorUpper, idA, idB, scannedVoxelToRoom);
            EdgeRecord edge = new EdgeRecord(
                    EdgeKind.OPEN_SHARED_DOOR, idA, idB, dl.doorLowerPos(),
                    0.0, 0.0, dl.doorCount(), 0, 0.0, true,
                    SteamLoopRuntime.requiredChunksFor(doorCells));
            next.put(edge.key(), edge);
        }
        // Duct links: scan outward from every boundary grille adjacent to a duct.
        Set<VoxelPos> visitedGrilles = new HashSet<>();
        for (int i = 0; i < network.rooms().size(); i++) {
            ScannedRoom scan = network.rooms().get(i);
            if (scan.status() != RoomStatus.CLOSED) {
                continue;
            }
            for (VoxelPos voxel : scan.voxels()) {
                for (Direction6 dir : Direction6.values()) {
                    VoxelPos neighbour = voxel.offset(dir);
                    if (scan.voxels().contains(neighbour)) {
                        continue;
                    }
                    if (!view.isPosLoaded(neighbour) || view.getCellKind(neighbour) != CellKind.GRILLE) {
                        continue;
                    }
                    if (!visitedGrilles.add(neighbour)) {
                        continue;
                    }
                    DuctScanResult duct = ductScanner.scanFromGrille(
                            view, neighbour, scannedVoxelToRoom::get);
                    if (!duct.valid()) {
                        continue;
                    }
                    String idA = duct.roomAId();
                    String idB = duct.roomBId();
                    if (idA == null || idB == null || idA.equals(idB)) {
                        continue;
                    }
                    if (idA.compareTo(idB) > 0) {
                        String tmp = idA;
                        idA = idB;
                        idB = tmp;
                    }
                    double opening1 = view.getGrilleOpening(duct.grilleA());
                    double opening2 = view.getGrilleOpening(duct.grilleB());
                    double openingMin = Math.min(opening1, opening2);
                    double openingMax = Math.max(opening1, opening2);
                    VoxelPos canonicalPos = duct.grilleA().compareTo(duct.grilleB()) <= 0
                            ? duct.grilleA() : duct.grilleB();
                    Set<VoxelPos> ductCells = new HashSet<>(duct.ductCells());
                    ductCells.add(duct.grilleA());
                    ductCells.add(duct.grilleB());
                    EdgeRecord edge = new EdgeRecord(
                            EdgeKind.DUCT_LINK, idA, idB, canonicalPos,
                            openingMin, openingMax, 0, duct.length(),
                            duct.totalShellConductanceK(), true,
                            SteamLoopRuntime.requiredChunksFor(ductCells));
                    next.put(edge.key(), edge);
                }
            }
        }
        edgeRecords.clear();
        edgeRecords.addAll(next.values());
    }

    /**
     * Adds face-neighbour cells of {@code edgePos} that belong to either
     * bordering scanned room, so the edge's requiredChunks covers the edge
     * cell plus its bordering room cells (matching DuctLink).
     */
    private static void addBorderingRoomCells(
            Set<VoxelPos> cells,
            VoxelPos edgePos,
            String roomAId,
            String roomBId,
            Map<VoxelPos, String> scannedVoxelToRoom) {
        if (edgePos == null) {
            return;
        }
        for (Direction6 dir : Direction6.values()) {
            VoxelPos neighbour = edgePos.offset(dir);
            String roomId = scannedVoxelToRoom.get(neighbour);
            if (roomId != null && (roomId.equals(roomAId) || roomId.equals(roomBId))) {
                cells.add(neighbour);
            }
        }
    }

    private void rebuildTopologyRooms() {
        topologyRoomOrder.removeIf(id -> !rooms.containsKey(id));
        for (RuntimeRoom rr : rooms.values()) {
            if (!topologyRoomOrder.contains(rr.roomId)) {
                topologyRoomOrder.add(rr.roomId);
            }
        }
        topologyRooms.clear();
        Map<String, Integer> indexById = new HashMap<>();
        for (String id : topologyRoomOrder) {
            RuntimeRoom rr = rooms.get(id);
            if (rr != null) {
                indexById.put(id, topologyRooms.size());
                topologyRooms.add(rr);
            }
        }
        List<EdgeRecord> kept = new ArrayList<>();
        authoritativeEdges.clear();
        for (EdgeRecord record : edgeRecords) {
            Integer ia = indexById.get(record.roomAId);
            Integer ib = indexById.get(record.roomBId);
            if (ia == null || ib == null || ia.equals(ib)) {
                continue;
            }
            kept.add(record);
            authoritativeEdges.add(record.toThermalEdge(ia, ib));
        }
        edgeRecords.clear();
        edgeRecords.addAll(kept);
    }

    private boolean anyChunkUnavailable(Set<Long> chunks) {
        for (Long key : chunks) {
            if (!steamLoops.isChunkTicking(SteamLoopRuntime.chunkX(key), SteamLoopRuntime.chunkZ(key))) {
                return true;
            }
        }
        return false;
    }

    public ScannedRoom previewReadOnly(BlockPos pos) {
        // Read-only single-room preview only; authoritative physics always uses
        // the multi-seed scanNetwork path inside forceRescan (F-6).
        NeoForgeWorldView view = new NeoForgeWorldView(level);
        return scanner.scanRoom(view, NeoForgeWorldView.toVoxelPos(pos));
    }

    public void stepThermalNetwork(double dt) {
        List<RuntimeRoom> active = new ArrayList<>();
        Map<String, Integer> idToIndex = new HashMap<>();
        for (RuntimeRoom rr : rooms.values()) {
            if (rr.status == RoomStatus.CLOSED && !rr.frozen && !rr.voxels.isEmpty()) {
                idToIndex.put(rr.roomId, active.size());
                active.add(rr);
            }
        }
        List<SteamLoopRuntime.ActiveLoop> activeLoopList = steamLoops.activeLoops(idToIndex::containsKey);
        if (active.isEmpty() && activeLoopList.isEmpty()) {
            return;
        }

        int n = active.size();
        double[] caps = new double[n];
        double[] storedBefore = new double[n];
        double[] envG = new double[n];
        double[] explicitQ = new double[n];
        // F-2/O4: classify every physical conductive plate once globally across
        // the active network (interior precedence over exterior shell).
        List<ScannedRoom> activeScans = new ArrayList<>(n);
        for (RuntimeRoom rr : active) {
            activeScans.add(rr.scan);
        }
        Map<VoxelPos, ConductivePlateAccounting> networkPlates =
                ConductivePlateAccounting.classifyNetworkPlates(activeScans);
        double plateConductance = MaterialClassifier.classify(
                ModBlocks.CONDUCTIVE_PLATE.get().defaultBlockState()).tier().conductancePerFace();
        for (int i = 0; i < n; i++) {
            RuntimeRoom rr = active.get(i);
            caps[i] = rr.scan.effectiveHeatCapacityU(params);
            storedBefore[i] = rr.storedHeatU;
            // F-2/O4 (H2): strip exactly the plate-face charges the scanner
            // included in exposedConductance (corner/junction/multi-face
            // included); routed plates are added back once globally below,
            // unrouted interior plates keep their original scanner charge.
            envG[i] = Math.max(0.0,
                    rr.scan.exposedConductance() - rr.scan.conductivePlateExposedConductance());
        }

        // Map authoritative topology edges (DirectGrille / DuctLink / OpenSharedDoor)
        // onto the current active room indices.
        List<ThermalEdge> activeEdges = new ArrayList<>();
        List<EdgeRecord> activeBindings = new ArrayList<>();
        for (EdgeRecord record : edgeRecords) {
            Integer ia = idToIndex.get(record.roomAId);
            Integer ib = idToIndex.get(record.roomBId);
            if (ia == null || ib == null || ia.equals(ib)) {
                continue;
            }
            activeEdges.add(record.toThermalEdge(ia, ib));
            activeBindings.add(record);
        }

        // Route each unique physical plate to exactly one channel (interior
        // edge conductance or exterior shell conductance) at most once.
        for (Map.Entry<VoxelPos, ConductivePlateAccounting> entry : networkPlates.entrySet()) {
            VoxelPos platePos = entry.getKey();
            ConductivePlateAccounting accounting = entry.getValue();
            List<Integer> bordering = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                ScannedRoom scan = active.get(i).scan;
                if (scan.conductivePlateInteriorPositions().contains(platePos)
                        || scan.conductivePlateShellPositions().contains(platePos)) {
                    bordering.add(i);
                }
            }
            if (bordering.isEmpty()) {
                continue;
            }
            ConductivePlateAccounting.PlateSplit split = accounting.split(plateConductance);
            if (split.exteriorEnvConductanceUPerC() > 0.0) {
                envG[bordering.get(0)] += split.exteriorEnvConductanceUPerC();
            } else if (split.interiorConductanceUPerC() > 0.0) {
                if (bordering.size() >= 2) {
                    double share = split.interiorConductanceUPerC() / (bordering.size() - 1);
                    int first = bordering.get(0);
                    for (int k = 1; k < bordering.size(); k++) {
                        activeEdges.add(new ThermalEdge.ConductivePlate(first, bordering.get(k), share));
                        activeBindings.add(null);
                    }
                } else {
                    // Only one active room borders this interior plate (another
                    // bordering room is frozen/suspended): no inter-room edge
                    // can be added this step, so keep the active room's
                    // original scanner charge instead of silently dropping it.
                    int only = bordering.get(0);
                    double scannerCharge = active.get(only).scan
                            .conductivePlateFaceCharges().getOrDefault(platePos, 0.0);
                    envG[only] += scannerCharge;
                }
            }
        }

        List<SteamBranchSpec> branches = steamLoops.branchSpecs(activeLoopList, idToIndex);
        List<SteamLoopState> loopStates = steamLoops.statesOf(activeLoopList);

        // Hearth beds propose process heat absorption before the coupled solver
        // step. Accepted energy is proportional to each room's available heat
        // above the bed's process floor and is passed as explicit energy over dt
        // (ComponentThermalSteamSolver.explicitHeatU is an energy packet in U).
        List<HearthBedProposal> hearthProposals = new ArrayList<>();
        double[] roomProposedU = new double[n];
        double[] roomProcessFloorC = new double[n];
        Arrays.fill(roomProcessFloorC, Double.NaN);
        for (int i = 0; i < n; i++) {
            RuntimeRoom rr = active.get(i);
            if (rr.scan == null || rr.scan.hearthBedPositions().isEmpty()) {
                continue;
            }
            List<VoxelPos> bedCells = new ArrayList<>(rr.scan.hearthBedPositions());
            bedCells.sort(VoxelPos::compareTo);
            for (VoxelPos cell : bedCells) {
                BlockPos bedPos = NeoForgeWorldView.toBlockPos(cell);
                if (!level.isLoaded(bedPos)) {
                    continue;
                }
                if (!(level.getBlockEntity(bedPos) instanceof ThermalHearthBedBlockEntity bed)) {
                    continue;
                }
                if (bed.isTornDown()) {
                    continue;
                }
                double proposed = bed.proposeHeatAbsorptionU(params, rr.lastTempC, dt);
                double powerU = bed.activePowerU(params);
                hearthProposals.add(new HearthBedProposal(bed, i, proposed, powerU));
                if (proposed > 0.0) {
                    double floor = bed.activeProcessFloorTempC(params);
                    if (Double.isFinite(floor)) {
                        roomProposedU[i] += proposed;
                        if (Double.isNaN(roomProcessFloorC[i]) || floor > roomProcessFloorC[i]) {
                            roomProcessFloorC[i] = floor;
                        }
                    }
                }
            }
        }
        double[] roomAcceptFactor = new double[n];
        ProcessHeatCollector processHeatCollector =
                new ProcessHeatCollector(idToIndex, roomProposedU, roomProcessFloorC);
        if (processHeatHook != null) {
            processHeatHook.proposeProcessHeat(processHeatCollector, dt);
        }
        List<FanHeatProposal> fanHeatProposals = processHeatCollector.proposals();
        for (int i = 0; i < n; i++) {
            if (!(roomProposedU[i] > 0.0)) {
                continue;
            }
            double floor = Double.isNaN(roomProcessFloorC[i])
                    ? params.ambientTempC() : roomProcessFloorC[i];
            double availableU = Math.max(0.0, (active.get(i).lastTempC - floor) * caps[i]);
            roomAcceptFactor[i] = Math.min(1.0, availableU / roomProposedU[i]);
            if (!(roomAcceptFactor[i] > 0.0) || !Double.isFinite(roomAcceptFactor[i])) {
                roomAcceptFactor[i] = 0.0;
            }
            explicitQ[i] -= roomProposedU[i] * roomAcceptFactor[i];
        }

        SolverStepResult res = componentSolver.stepComponent(
                dt,
                new ComponentInput(params, caps, storedBefore, envG, explicitQ, activeEdges, branches, loopStates));
        if (!res.committed()) {
            LOGGER.warn(
                    "Thermal-steam component solver preserved snapshot (solverFault={}, iterations={}, subsplits={})",
                    res.solverFault(), res.iterationsUsed(), res.subsplitsUsed());
            if (processHeatHook != null) {
                processHeatHook.commitProcessHeat(List.of());
            }
            return;
        }

        double sumEnv = 0.0;
        double sumDuct = 0.0;
        for (int i = 0; i < n; i++) {
            RuntimeRoom rr = active.get(i);
            rr.prevTempC = rr.lastTempC;
            rr.storedHeatU = res.roomStoredHeatAfter()[i];
            rr.lastTempC = res.roomEndTempC()[i];
            sumEnv += res.envLoss()[i];
            sumDuct += res.ductLoss()[i];
        }
        if (res.maxHeatResidualPerSec() > maxSubstepResidualPerSec) {
            maxSubstepResidualPerSec = res.maxHeatResidualPerSec();
        }
        if (res.maxMassResidualKg() > maxMassResidualKg) {
            maxMassResidualKg = res.maxMassResidualKg();
        }
        savedData.addEnvLoss(sumEnv);
        savedData.addDuctLoss(sumDuct);
        steamLoops.afterCommittedStep(activeLoopList, res.loopMetrics());

        double totalProcessHeatU = 0.0;
        for (HearthBedProposal proposal : hearthProposals) {
            double factor = roomAcceptFactor[proposal.roomIndex()];
            double acceptedU = proposal.proposedU() * factor;
            if (!(acceptedU > 0.0) || !Double.isFinite(acceptedU)) {
                acceptedU = 0.0;
            }
            totalProcessHeatU += acceptedU;
            double acceptedDt = proposal.powerU() > 0.0 ? acceptedU / proposal.powerU() : 0.0;
            RuntimeRoom rr = active.get(proposal.roomIndex());
            boolean roomHeatStress = rr.lastTempC >= ROOM_HEAT_STRESS_ON_C;
            proposal.bed().commitProcessedStep(params, acceptedDt, rr.lastTempC, roomHeatStress);
        }
        List<AcceptedProcessHeat> acceptedFan = new ArrayList<>(fanHeatProposals.size());
        for (FanHeatProposal proposal : fanHeatProposals) {
            double factor = roomAcceptFactor[proposal.roomIndex()];
            double acceptedU = proposal.proposedU() * factor;
            if (!(acceptedU > 0.0) || !Double.isFinite(acceptedU)) {
                acceptedU = 0.0;
            }
            totalProcessHeatU += acceptedU;
            acceptedFan.add(new AcceptedProcessHeat(
                    proposal.token(), proposal.proposedU(), acceptedU));
        }
        if (totalProcessHeatU > 0.0) {
            savedData.addProductionHeat(totalProcessHeatU);
        }
        if (processHeatHook != null) {
            processHeatHook.commitProcessHeat(acceptedFan);
        }

        updateVisualSync(active, activeLoopList, dt);

        // Observed flows are transient: rebuilt after each committed step from
        // authoritative edges; they never drive topology.
        observedFlows.clear();
        for (int e = 0; e < activeBindings.size(); e++) {
            EdgeRecord record = activeBindings.get(e);
            if (record == null) {
                continue;
            }
            if (record.kind == EdgeKind.DIRECT_GRILLE && record.pos != null) {
                double powerAToB = res.edgeHeatAtoB()[e] / dt;
                observedFlows.add(new GrilleFlow(
                        record.pos, record.roomAId, record.roomBId, record.openingA, powerAToB));
            }
        }
        persistToSavedData();
    }

    // ------------------------------------------------------------------
    // Bandwidth-capped client visual sync (design §6.1)
    // ------------------------------------------------------------------

    public VisualSyncFilter.LoopSample visualLoopSample(String loopId) {
        return loopId == null ? null : latestLoopSamples.get(loopId);
    }

    public VisualSyncFilter.RoomSample visualRoomSample(String roomId) {
        return roomId == null ? null : latestRoomSamples.get(roomId);
    }

    public int loopVisualEmitCount(String loopId) {
        return loopId == null ? 0 : loopEmitCounts.getOrDefault(loopId, 0);
    }

    public int roomVisualEmitCount(String roomId) {
        return roomId == null ? 0 : roomEmitCounts.getOrDefault(roomId, 0);
    }

    public int totalLoopVisualEmits() {
        return totalLoopEmits;
    }

    public int totalRoomVisualEmits() {
        return totalRoomEmits;
    }

    /**
     * Builds room snapshots covering {@code chunkPos}, including border-adjacent
     * chunks, for per-player initial sync. Does not consult the dirty filter and
     * falls back to a non-mutating sample computation when no cached sample
     * exists yet (e.g. restored rooms before the first rescan/step).
     */
    public List<RoomVisualSyncPayload> roomVisualSnapshotsForChunk(ChunkPos chunkPos) {
        if (chunkPos == null) {
            return List.of();
        }
        long targetChunk = SteamLoopRuntime.chunkKey(chunkPos.x, chunkPos.z);
        List<RoomVisualSyncPayload> snapshots = new ArrayList<>();
        for (RuntimeRoom rr : rooms.values()) {
            if (rr.roomId == null || rr.anchor == null) {
                continue;
            }
            if (!roomChunks(rr).contains(targetChunk)) {
                continue;
            }
            VisualSyncFilter.RoomSample sample = latestRoomSamples.get(rr.roomId);
            if (sample == null || rr.frozen || rr.status != RoomStatus.CLOSED
                    || rr.voxels == null || rr.voxels.isEmpty()) {
                // Frozen/inactive/empty rooms must not emit a cached heatStress=true
                // sample; computeRoomSample clears stale alerts for them while
                // preserving the live debounced state of active rooms.
                sample = computeRoomSample(rr, false, 0.0);
            }
            snapshots.add(buildRoomPayload(rr, sample));
        }
        return snapshots;
    }

    /**
     * Builds steam-loop snapshots covering {@code chunkPos}, including
     * border-adjacent chunks, for per-player initial sync. Idle/steady loops
     * are never skipped.
     */
    public List<SteamLoopVisualSyncPayload> loopVisualSnapshotsForChunk(ChunkPos chunkPos) {
        if (chunkPos == null) {
            return List.of();
        }
        long targetChunk = SteamLoopRuntime.chunkKey(chunkPos.x, chunkPos.z);
        List<SteamLoopVisualSyncPayload> snapshots = new ArrayList<>();
        for (SteamLoopRuntime.ActiveLoop loop : steamLoops.loops()) {
            if (!loopChunks(loop).contains(targetChunk)) {
                continue;
            }
            VisualSyncFilter.LoopSample sample = latestLoopSamples.get(loop.loopId());
            if (sample == null) {
                sample = computeLoopSample(loop, false, 0.0);
            }
            snapshots.add(buildLoopPayload(loop, sample));
        }
        return snapshots;
    }

    /**
     * Sends initial room/loop snapshots for {@code chunkPos} to a player who has
     * just started tracking that chunk. No packets are sent when there are no
     * matching snapshots.
     */
    public void sendVisualSnapshotsForChunk(ServerPlayer player, ChunkPos chunkPos) {
        if (player == null || chunkPos == null) {
            return;
        }
        for (RoomVisualSyncPayload payload : roomVisualSnapshotsForChunk(chunkPos)) {
            PacketDistributor.sendToPlayer(player, payload);
        }
        for (SteamLoopVisualSyncPayload payload : loopVisualSnapshotsForChunk(chunkPos)) {
            PacketDistributor.sendToPlayer(player, payload);
        }
    }

    private void clearVisualSyncState() {
        latestRoomSamples.clear();
        latestLoopSamples.clear();
        lastEmittedRoomSamples.clear();
        lastEmittedLoopSamples.clear();
        roomHeatAlerts.clear();
        loopVisualTrackers.clear();
        roomEmitCounts.clear();
        loopEmitCounts.clear();
        totalRoomEmits = 0;
        totalLoopEmits = 0;
    }

    /**
     * Evaluates the dirty-threshold filter for every tracked room and steam loop
     * and emits payloads to players tracking the relevant chunks only when the
     * filter accepts the snapshot. Called after every committed thermal substep
     * (4 Hz) and once after topology rescans; discrete flag flips and the first
     * snapshot emit immediately.
     */
    private void updateVisualSync(
            List<RuntimeRoom> activeRooms,
            List<SteamLoopRuntime.ActiveLoop> activeLoops,
            double dt) {
        Set<String> activeRoomIds = new HashSet<>();
        if (activeRooms != null) {
            for (RuntimeRoom rr : activeRooms) {
                if (rr.roomId != null) {
                    activeRoomIds.add(rr.roomId);
                }
            }
        }
        Set<String> activeLoopIds = new HashSet<>();
        if (activeLoops != null) {
            for (SteamLoopRuntime.ActiveLoop loop : activeLoops) {
                activeLoopIds.add(loop.loopId());
            }
        }

        Set<String> liveRoomIds = new LinkedHashSet<>();
        for (RuntimeRoom rr : rooms.values()) {
            if (rr.roomId == null || rr.anchor == null) {
                continue;
            }
            liveRoomIds.add(rr.roomId);
            VisualSyncFilter.RoomSample sample =
                    computeRoomSample(rr, activeRoomIds.contains(rr.roomId), dt);
            latestRoomSamples.put(rr.roomId, sample);
            VisualSyncFilter.RoomSample previous = lastEmittedRoomSamples.get(rr.roomId);
            if (VisualSyncFilter.shouldEmitRoom(previous, sample)) {
                RoomVisualSyncPayload payload = buildRoomPayload(rr, sample);
                sendRoomPayload(payload, rr);
                lastEmittedRoomSamples.put(rr.roomId, sample);
                roomEmitCounts.merge(rr.roomId, 1, Integer::sum);
                totalRoomEmits++;
            }
        }
        latestRoomSamples.keySet().retainAll(liveRoomIds);
        lastEmittedRoomSamples.keySet().retainAll(liveRoomIds);
        roomHeatAlerts.keySet().retainAll(liveRoomIds);

        Set<String> liveLoopIds = new LinkedHashSet<>();
        for (SteamLoopRuntime.ActiveLoop loop : steamLoops.loops()) {
            liveLoopIds.add(loop.loopId());
            VisualSyncFilter.LoopSample sample =
                    computeLoopSample(loop, activeLoopIds.contains(loop.loopId()), dt);
            latestLoopSamples.put(loop.loopId(), sample);
            VisualSyncFilter.LoopSample previous = lastEmittedLoopSamples.get(loop.loopId());
            if (VisualSyncFilter.shouldEmitLoop(previous, sample)) {
                SteamLoopVisualSyncPayload payload = buildLoopPayload(loop, sample);
                sendLoopPayload(payload, loop);
                lastEmittedLoopSamples.put(loop.loopId(), sample);
                loopEmitCounts.merge(loop.loopId(), 1, Integer::sum);
                totalLoopEmits++;
            }
        }
        latestLoopSamples.keySet().retainAll(liveLoopIds);
        lastEmittedLoopSamples.keySet().retainAll(liveLoopIds);
        loopVisualTrackers.keySet().retainAll(liveLoopIds);
    }

    private VisualSyncFilter.RoomSample computeRoomSample(
            RuntimeRoom rr, boolean updateAlert, double dt) {
        boolean heatStress = false;
        if (rr.frozen || rr.status != RoomStatus.CLOSED
                || rr.voxels == null || rr.voxels.isEmpty()) {
            // Inactive/frozen/empty rooms must not hold a stale heat-stress alert forever.
            roomHeatAlerts.remove(rr.roomId);
        } else {
            DebouncedAlert heatAlert = roomHeatAlerts.computeIfAbsent(rr.roomId,
                    id -> new DebouncedAlert(
                            ROOM_HEAT_STRESS_ON_C, ROOM_HEAT_STRESS_OFF_C, true,
                            params.alertDebounceSeconds()));
            if (updateAlert && dt > 0.0) {
                heatStress = heatAlert.update(rr.lastTempC, dt);
            } else {
                // Preserve the debounced alert state across topology rescans and
                // chunk-watch snapshot fallbacks so an unrelated block edit never
                // clears an active hot room's heatStress alert.
                heatStress = heatAlert.isActive();
            }
            heatStress |= !rr.scan.farmlandSkylights().isEmpty()
                    && rr.lastTempC > com.spaceindustry.neoforge.event.GreenhouseCropHandler.HEAT_STRESS_C;
        }
        String status = rr.status == null ? "" : rr.status.name();
        return new VisualSyncFilter.RoomSample(rr.lastTempC, heatStress, rr.frozen, status);
    }

    private VisualSyncFilter.LoopSample computeLoopSample(
            SteamLoopRuntime.ActiveLoop loop, boolean updateAlerts, double dt) {
        SteamParams sp = params.steamParams();
        SteamLoopState state = loop.state();
        double pHigh = state.gaugePressureHighKpa(sp);
        double pLow = state.gaugePressureLowKpa(sp);
        RuntimeRoom hotRoom = loop.hotRoomId() == null ? null : rooms.get(loop.hotRoomId());
        RuntimeRoom coldRoom = loop.coldRoomId() == null ? null : rooms.get(loop.coldRoomId());
        double hotTemp = hotRoom != null ? hotRoom.lastTempC : params.ambientTempC();
        double coldTemp = coldRoom != null ? coldRoom.lastTempC : params.ambientTempC();
        boolean frozenLoop = loop.frozen() || loop.needsReloadVerification();

        LoopVisualTracker tracker = loopVisualTrackers.computeIfAbsent(loop.loopId(),
                id -> new LoopVisualTracker(params.alertDebounceSeconds()));
        boolean reliefActive;
        boolean surging;
        boolean dryBurn;
        if (updateAlerts && dt > 0.0) {
            double venting = loop.lastDmRelief() > 1e-12 ? 1.0 : 0.0;
            reliefActive = tracker.reliefAlert.update(venting, dt);
            double ratio = pHigh > 1e-9 ? Math.max(0.0, pLow) / pHigh : 0.0;
            if (!Double.isFinite(ratio)) {
                ratio = 0.0;
            }
            surging = tracker.surgeAlert.update(Math.min(1.0, ratio), dt);
            double dry = (state.waterMassKg() <= 1e-9 && hotTemp > DRY_BURN_TEMP_C) ? 1.0 : 0.0;
            dryBurn = tracker.dryBurnAlert.update(dry, dt);
        } else {
            reliefActive = tracker.reliefAlert.isActive();
            surging = tracker.surgeAlert.isActive();
            dryBurn = tracker.dryBurnAlert.isActive();
        }
        DebouncedAlert hotAlert = hotRoom == null ? null : roomHeatAlerts.get(hotRoom.roomId);
        boolean heatStress = hotAlert != null && hotAlert.isActive();
        String regime = loop.regime() == null ? "" : loop.regime().name();
        return new VisualSyncFilter.LoopSample(
                pHigh, pLow, loop.lastRpmTarget(), loop.lastSuOutput(),
                dryBurn, reliefActive, surging, heatStress, frozenLoop,
                regime, effectiveReliefSetpoint(loop), hotTemp, coldTemp);
    }

    private double effectiveReliefSetpoint(SteamLoopRuntime.ActiveLoop loop) {
        double setpoint = loop.reliefSetpointKpa();
        return setpoint > 0.0 ? setpoint : params.steamParams().pReliefDefaultKpa();
    }

    private RoomVisualSyncPayload buildRoomPayload(
            RuntimeRoom rr, VisualSyncFilter.RoomSample sample) {
        int minX = rr.anchor.x();
        int minY = rr.anchor.y();
        int minZ = rr.anchor.z();
        int maxX = rr.anchor.x();
        int maxY = rr.anchor.y();
        int maxZ = rr.anchor.z();
        if (rr.voxels != null && !rr.voxels.isEmpty()) {
            minX = Integer.MAX_VALUE;
            minY = Integer.MAX_VALUE;
            minZ = Integer.MAX_VALUE;
            maxX = Integer.MIN_VALUE;
            maxY = Integer.MIN_VALUE;
            maxZ = Integer.MIN_VALUE;
            for (VoxelPos v : rr.voxels) {
                minX = Math.min(minX, v.x());
                minY = Math.min(minY, v.y());
                minZ = Math.min(minZ, v.z());
                maxX = Math.max(maxX, v.x());
                maxY = Math.max(maxY, v.y());
                maxZ = Math.max(maxZ, v.z());
            }
        }
        String status = rr.status == null ? "" : rr.status.name();
        return new RoomVisualSyncPayload(
                rr.roomId, NeoForgeWorldView.toBlockPos(rr.anchor), minX, minY, minZ, maxX, maxY, maxZ,
                rr.lastTempC, rr.prevTempC, status, rr.frozen, sample.heatStress());
    }

    private SteamLoopVisualSyncPayload buildLoopPayload(
            SteamLoopRuntime.ActiveLoop loop, VisualSyncFilter.LoopSample sample) {
        SteamLoopState state = loop.state();
        List<BlockPos> ports = new ArrayList<>(loop.portCells().size());
        for (VoxelPos cell : loop.portCells()) {
            ports.add(NeoForgeWorldView.toBlockPos(cell));
        }
        ports.sort(Comparator.comparingLong(BlockPos::asLong));
        int casings = evaporatorCasingCount(loop);
        int waterCapMb = SteamFluidPortController.waterTankCapacityMb(casings);
        int waterMb = SteamFluidPortController.availableMillibuckets(state.waterMassKg());
        double condCapKg = loop.condenserPipes() * params.steamParams().condCapKgPerPipe();
        double deltaP = Math.max(0.0, sample.pHighKpa() - sample.pLowKpa());
        return new SteamLoopVisualSyncPayload(
                loop.loopId(), ports,
                sample.pHighKpa(), sample.pLowKpa(), deltaP,
                sample.rpm(), sample.suOutput(), loop.lastBaseCapacity(),
                state.waterMassKg(), state.condensateMassKg(),
                waterMb, waterCapMb, condCapKg,
                sample.reliefSetpointKpa(), sample.hotRoomTempC(), sample.coldRoomTempC(),
                sample.regime(),
                sample.dryBurn(), sample.reliefActive(), sample.surging(),
                sample.heatStress(), sample.frozen());
    }

    private int evaporatorCasingCount(SteamLoopRuntime.ActiveLoop loop) {
        int count = 0;
        for (VoxelPos cell : loop.portCells()) {
            BlockPos pos = NeoForgeWorldView.toBlockPos(cell);
            if (level.isLoaded(pos) && level.getBlockState(pos).getBlock() instanceof EvaporatorCasingBlock) {
                count++;
            }
        }
        if (count <= 0) {
            count = Math.max(1, (int) Math.round(loop.plateArea()));
        }
        return count;
    }

    private void sendRoomPayload(RoomVisualSyncPayload payload, RuntimeRoom rr) {
        sendPayloadToTrackingPlayers(roomChunks(rr), payload);
    }

    private void sendLoopPayload(SteamLoopVisualSyncPayload payload, SteamLoopRuntime.ActiveLoop loop) {
        sendPayloadToTrackingPlayers(loopChunks(loop), payload);
    }

    private void sendPayloadToTrackingPlayers(Set<Long> chunkKeys, CustomPacketPayload payload) {
        if (chunkKeys == null || chunkKeys.isEmpty() || payload == null) {
            return;
        }
        Set<UUID> sentTo = new HashSet<>();
        for (long key : chunkKeys) {
            int cx = SteamLoopRuntime.chunkX(key);
            int cz = SteamLoopRuntime.chunkZ(key);
            if (!level.getChunkSource().hasChunk(cx, cz)) {
                continue;
            }
            for (ServerPlayer player : level.getChunkSource().chunkMap.getPlayers(new ChunkPos(cx, cz), false)) {
                if (player != null && sentTo.add(player.getUUID())) {
                    PacketDistributor.sendToPlayer(player, payload);
                }
            }
        }
    }

    private static Set<Long> roomChunks(RuntimeRoom rr) {
        return chunksOfVoxels(rr.voxels, rr.anchor);
    }

    private static Set<Long> loopChunks(SteamLoopRuntime.ActiveLoop loop) {
        Set<Long> chunks = chunksOfVoxels(loop.portCells(), null);
        if (chunks.isEmpty()) {
            chunks = chunksOfVoxels(loop.chamberCells(), null);
        }
        return chunks;
    }

    /**
     * Distinct chunk keys covering {@code voxels} plus border-adjacent chunks
     * when a voxel sits on a chunk edge (a neighbouring wall/component can live
     * in the adjacent chunk). Falls back to {@code fallback} when empty.
     */
    private static Set<Long> chunksOfVoxels(Set<VoxelPos> voxels, VoxelPos fallback) {
        Set<Long> chunks = new LinkedHashSet<>();
        if (voxels != null) {
            for (VoxelPos cell : voxels) {
                if (cell == null) {
                    continue;
                }
                int cx = cell.chunkX();
                int cz = cell.chunkZ();
                chunks.add(SteamLoopRuntime.chunkKey(cx, cz));
                int lx = Math.floorMod(cell.x(), 16);
                int lz = Math.floorMod(cell.z(), 16);
                if (lx == 0) {
                    chunks.add(SteamLoopRuntime.chunkKey(cx - 1, cz));
                }
                if (lx == 15) {
                    chunks.add(SteamLoopRuntime.chunkKey(cx + 1, cz));
                }
                if (lz == 0) {
                    chunks.add(SteamLoopRuntime.chunkKey(cx, cz - 1));
                }
                if (lz == 15) {
                    chunks.add(SteamLoopRuntime.chunkKey(cx, cz + 1));
                }
            }
        }
        if (chunks.isEmpty() && fallback != null) {
            chunks.add(SteamLoopRuntime.chunkKey(fallback.chunkX(), fallback.chunkZ()));
        }
        return chunks;
    }

    private boolean touchesRoomShell(RuntimeRoom rr, VoxelPos pos) {
        if (rr.voxels.contains(pos)) {
            return true;
        }
        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (Math.abs(dx) + Math.abs(dy) + Math.abs(dz) == 1) {
                        if (rr.voxels.contains(pos.offset(dx, dy, dz))) {
                            return true;
                        }
                    }
                }
            }
        }
        return false;
    }

    private boolean touchesChunk(RuntimeRoom rr, int chunkX, int chunkZ) {
        return rr.requiredChunks.contains(new ChunkPos(chunkX, chunkZ));
    }

    private boolean allChunksTicking(RuntimeRoom rr) {
        for (ChunkPos chunk : rr.requiredChunks) {
            if (!steamLoops.isChunkTicking(chunk.x, chunk.z)) {
                return false;
            }
        }
        return true;
    }

    private static boolean touchesAnyRoomChunk(Set<ChunkPos> required, Set<Long> keys) {
        for (ChunkPos cp : required) {
            if (keys.contains(SteamLoopRuntime.chunkKey(cp.x, cp.z))) {
                return true;
            }
        }
        return false;
    }

    private static boolean touchesAnyLoopChunk(Set<Long> loopChunks, Set<Long> keys) {
        for (Long key : loopChunks) {
            if (keys.contains(key)) {
                return true;
            }
        }
        return false;
    }

    private void persistToSavedData() {
        List<SpaceIndustrySavedData.PersistedRoom> out = new ArrayList<>();
        for (RuntimeRoom rr : rooms.values()) {
            out.add(new SpaceIndustrySavedData.PersistedRoom(
                    rr.roomId,
                    rr.status,
                    rr.storedHeatU,
                    rr.scan != null ? rr.scan.exposedConductance() : 0.0,
                    rr.anchor,
                    rr.voxels,
                    rr.needsReloadVerification
            ));
        }
        savedData.replaceRooms(out);
        savedData.replaceSteamLoops(steamLoops.toPersistedLoops());
    }

    public List<String> buildAnalyzerReport(BlockPos clicked, Direction hitFace) {
        if (roomAt(clicked) != null || (level.isLoaded(clicked)
                && level.getBlockState(clicked).getBlock() instanceof ThermalLouverBlock)) {
            return buildAnalyzerReport(clicked);
        }
        BlockPos near = clicked.relative(hitFace);
        BlockPos far = clicked.relative(hitFace.getOpposite());
        // A player can inspect registered buildings from the outside, including through the roof.
        return buildAnalyzerReport(roomAt(near) == null && roomAt(far) != null ? far : near);
    }

    public List<String> buildAnalyzerReport(BlockPos targetPos) {
        List<String> lines = new ArrayList<>();
        if (level.isLoaded(targetPos)) {
            BlockState state = level.getBlockState(targetPos);
            if (state.getBlock() instanceof ThermalLouverBlock) return grilleReport(targetPos, state);
        }

        RuntimeRoom room = roomAt(targetPos);
        boolean preview = false;
        ScannedRoom scan;
        double tempC = params.ambientTempC();
        String trend = "稳定 →";
        if (room != null && room.scan != null) {
            scan = room.scan;
            tempC = room.lastTempC;
            trend = room.trendArrow();
        } else {
            scan = previewReadOnly(targetPos);
            preview = true;
        }

        String statusLabel = switch (scan.status()) {
            case CLOSED -> preview ? "空房预检 · 已封闭" : "房间 · 已封闭";
            case BREACHED -> "房间 · 破封";
            case OVER_LIMIT_OR_OPEN -> "房间 · 超限或开放";
            case PENDING_UNLOADED -> "房间 · 待加载";
        };
        lines.add(String.format("%s · %s · %.2f°C", statusLabel, trend, tempC));
        lines.add(String.format("容积 %d 格 · 内面 %d · 外露 %d · 热导 %.2f U/(s·°C)",
                scan.voxels().size(), scan.totalInteriorFaces(), scan.exposedFaces(), scan.exposedConductance()));
        int totalSkylights = scan.bedSkylights().size() + scan.farmlandSkylights().size();
        if (totalSkylights > 0) {
            long sunlit = scan.bedSkylights().values().stream().filter(SkylightResult::seesSky).count()
                    + scan.farmlandSkylights().values().stream().filter(SkylightResult::seesSky).count();
            lines.add(String.format("见天苗床/耕地 %d/%d", sunlit, totalSkylights));
            if (room != null && !scan.farmlandSkylights().isEmpty()) {
                lines.add("温室生长阶段 +" + room.greenhouseGrowthStages);
            }
        }

        VoxelPos vp = NeoForgeWorldView.toVoxelPos(targetPos);
        SkylightResult sky = scan.farmlandSkylights().get(vp);
        if (sky == null) {
            sky = scan.bedSkylights().get(vp);
        }
        if (sky != null) {
            lines.add(sky.seesSky()
                    ? "耕地/苗床 · 见天 (光照 1.0x)"
                    : "耕地/苗床 · 被遮挡 (光照 0.15x) · " + sky.reason() + " " + sky.blockerPos());
        }
        for (String d : scan.diagnostics()) {
            lines.add("提示 · " + d);
        }
        return lines;
    }

    private List<String> grilleReport(BlockPos pos, BlockState state) {
        Direction front = state.getValue(ThermalLouverBlock.FACING);
        Direction back = front.getOpposite();
        RuntimeRoom a = roomAt(pos.relative(back));
        RuntimeRoom b = roomAt(pos.relative(front));
        List<String> lines = new ArrayList<>();
        String flowText = "未连接两个封闭房间";
        if (a != null && b != null && a != b) {
            if (a.frozen || b.frozen) {
                flowText = "等待房间复核";
            } else {
                GrilleFlow flow = grilleFlowAt(pos);
                if (flow != null) {
                    double signedPower = flow.roomAId().equals(a.roomId) ? flow.powerAToB() : -flow.powerAToB();
                    flowText = Math.abs(signedPower) <= 0.1 ? "无定向热流"
                            : String.format("%s → %s · %.2f U/s",
                                    side(signedPower > 0 ? back : front), side(signedPower > 0 ? front : back),
                                    Math.abs(signedPower));
                }
            }
        }
        lines.add(String.format("机械风门 · 开度 %d%% · %s", state.getValue(ThermalLouverBlock.OPENING), flowText));
        lines.add(grilleSide(back, a));
        lines.add(grilleSide(front, b));
        return lines;
    }

    private static String grilleSide(Direction direction, RuntimeRoom room) {
        if (room == null || room.status != RoomStatus.CLOSED) return side(direction) + " · 无封闭房间";
        if (room.frozen) return side(direction) + " · 等待复核";
        return String.format("%s · %.2f°C · %s", side(direction), room.lastTempC, room.trendArrow());
    }

    private static String side(Direction direction) {
        return switch (direction) {
            case NORTH -> "北侧";
            case SOUTH -> "南侧";
            case EAST -> "东侧";
            case WEST -> "西侧";
            default -> throw new IllegalArgumentException("Expected a horizontal grille");
        };
    }
}
