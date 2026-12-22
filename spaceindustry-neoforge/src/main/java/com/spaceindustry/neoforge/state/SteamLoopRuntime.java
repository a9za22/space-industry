package com.spaceindustry.neoforge.state;

import com.mojang.logging.LogUtils;
import com.spaceindustry.core.config.SimParams;
import com.spaceindustry.core.steam.SteamBranchSpec;
import com.spaceindustry.core.steam.SteamFluidPortController;
import com.spaceindustry.core.steam.SteamLoopState;
import com.spaceindustry.core.steam.SteamTopologyReconciler;
import com.spaceindustry.core.steam.SteamTopologyReconciler.ChamberPartition;
import com.spaceindustry.core.steam.SteamTopologyReconciler.SplitResult;
import com.spaceindustry.core.steam.SolverStepResult.LoopStepMetrics;
import com.spaceindustry.core.steam.SteamWorkRegime;
import com.spaceindustry.core.world.Direction6;
import com.spaceindustry.core.world.VoxelPos;
import com.spaceindustry.neoforge.world.NeoForgeWorldView;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.slf4j.Logger;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;

/**
 * Server-side runtime owner of cross-chunk steam loops.
 *
 * <p>Each loop is the sole owner of its persistent {@link SteamLoopState}
 * ({@code M_water/M_cond/M_high/M_low/U_high/U_low/pendingReturnKg}),
 * topology cells and required chunk set. The runtime maintains
 * {@code chunk -> loops} and {@code port -> loop} indices, freezes only loops
 * affected by an unloaded required chunk while preserving M/U (no offline
 * catch-up), keeps old linkage across unknown boundaries, and reconciles
 * confirmed topology edits via {@link SteamTopologyReconciler}. All mutations
 * are idempotent with respect to the pair
 * {@code (generation, lastCommitNonce)}.</p>
 */
public final class SteamLoopRuntime {
    private static final Logger LOGGER = LogUtils.getLogger();

    private final ServerLevel level;
    private final SimParams params;
    private final SpaceIndustrySavedData savedData;
    private final SteamTopologyReconciler reconciler = new SteamTopologyReconciler();
    private final SteamFluidPortController fluidPortController = new SteamFluidPortController();

    private final Map<String, ActiveLoop> loops = new LinkedHashMap<>();
    private final Map<Long, Set<String>> chunkToLoops = new LinkedHashMap<>();
    private final Map<VoxelPos, String> portToLoop = new LinkedHashMap<>();
    private final Set<Long> unloadedChunks = new LinkedHashSet<>();

    public SteamLoopRuntime(ServerLevel level, SimParams params, SpaceIndustrySavedData savedData) {
        this.level = Objects.requireNonNull(level, "level");
        this.params = Objects.requireNonNull(params, "params");
        this.savedData = Objects.requireNonNull(savedData, "savedData");
    }

    /**
     * Live steam loop owned by this runtime. {@code state} is mutable and
     * persists across ticks; topology metadata is replaced atomically on rescan.
     */
    public static final class ActiveLoop {
        private final String loopId;
        private final SteamLoopState state;
        private Set<VoxelPos> portCells;
        private Set<VoxelPos> chamberCells;
        private Set<Long> requiredChunks;
        private String hotRoomId;
        private String coldRoomId;
        private String pistonRoomId;
        private double plateArea;
        private int condenserPipes;
        private boolean openExhaust;
        private double reliefSetpointKpa;
        private SteamWorkRegime regime = SteamWorkRegime.NORMAL;
        private boolean frozen;
        private boolean needsReloadVerification;
        private double lastSuOutput;
        private double lastRpmTarget;
        private double lastBaseCapacity;
        private double lastDmRelief;

        ActiveLoop(
                String loopId,
                SteamLoopState state,
                Set<VoxelPos> portCells,
                Set<VoxelPos> chamberCells,
                Set<Long> requiredChunks
        ) {
            this.loopId = Objects.requireNonNull(loopId, "loopId");
            this.state = Objects.requireNonNull(state, "state");
            this.portCells = copyVoxels(portCells);
            this.chamberCells = copyVoxels(chamberCells);
            this.requiredChunks = copyChunks(requiredChunks);
        }

        public String loopId() {
            return loopId;
        }

        public SteamLoopState state() {
            return state;
        }

        public Set<VoxelPos> portCells() {
            return portCells;
        }

        public Set<VoxelPos> chamberCells() {
            return chamberCells;
        }

        public Set<Long> requiredChunks() {
            return requiredChunks;
        }

        public String hotRoomId() {
            return hotRoomId;
        }

        public String coldRoomId() {
            return coldRoomId;
        }

        public String pistonRoomId() {
            return pistonRoomId;
        }

        public double plateArea() {
            return plateArea;
        }

        public int condenserPipes() {
            return condenserPipes;
        }

        public boolean openExhaust() {
            return openExhaust;
        }

        public double reliefSetpointKpa() {
            return reliefSetpointKpa;
        }

        public SteamWorkRegime regime() {
            return regime;
        }

        public void setRegime(SteamWorkRegime regime) {
            this.regime = Objects.requireNonNull(regime, "regime");
        }

        public double lastSuOutput() {
            return lastSuOutput;
        }

        public double lastRpmTarget() {
            return lastRpmTarget;
        }

        public double lastBaseCapacity() {
            return lastBaseCapacity;
        }

        public double lastDmRelief() {
            return lastDmRelief;
        }

        public void setReliefSetpointKpa(double reliefSetpointKpa) {
            if (!Double.isFinite(reliefSetpointKpa) || reliefSetpointKpa < 0.0) {
                throw new IllegalArgumentException(
                        "reliefSetpointKpa must be finite and >= 0, got " + reliefSetpointKpa);
            }
            this.reliefSetpointKpa = reliefSetpointKpa;
        }

        public boolean frozen() {
            return frozen;
        }

        public boolean needsReloadVerification() {
            return needsReloadVerification;
        }
    }

    public static long chunkKey(int chunkX, int chunkZ) {
        return ((long) chunkX << 32) | (chunkZ & 0xFFFFFFFFL);
    }

    public static int chunkX(long key) {
        return (int) (key >> 32);
    }

    public static int chunkZ(long key) {
        return (int) key;
    }

    /**
     * Required chunks for a set of loop cells, including neighbour chunks when
     * a cell touches a chunk border (its shell/neighbour can live there).
     */
    public static Set<Long> requiredChunksFor(Collection<VoxelPos> cells) {
        Objects.requireNonNull(cells, "cells");
        Set<Long> chunks = new LinkedHashSet<>();
        for (VoxelPos cell : cells) {
            if (cell == null) {
                continue;
            }
            int cx = cell.chunkX();
            int cz = cell.chunkZ();
            chunks.add(chunkKey(cx, cz));
            int lx = Math.floorMod(cell.x(), 16);
            int lz = Math.floorMod(cell.z(), 16);
            if (lx == 0) {
                chunks.add(chunkKey(cx - 1, cz));
            }
            if (lx == 15) {
                chunks.add(chunkKey(cx + 1, cz));
            }
            if (lz == 0) {
                chunks.add(chunkKey(cx, cz - 1));
            }
            if (lz == 15) {
                chunks.add(chunkKey(cx, cz + 1));
            }
        }
        return Collections.unmodifiableSet(chunks);
    }

    public SteamFluidPortController fluidPortController() {
        return fluidPortController;
    }

    public SimParams params() {
        return params;
    }

    public SpaceIndustrySavedData savedData() {
        return savedData;
    }

    public Collection<ActiveLoop> loops() {
        return Collections.unmodifiableCollection(loops.values());
    }

    public ActiveLoop loop(String loopId) {
        return loopId == null ? null : loops.get(loopId);
    }

    public ActiveLoop loopAt(VoxelPos pos) {
        if (pos == null) {
            return null;
        }
        String loopId = portToLoop.get(pos);
        return loopId == null ? null : loops.get(loopId);
    }

    public Map<Long, Set<String>> chunkToLoops() {
        return Collections.unmodifiableMap(chunkToLoops);
    }

    public Map<VoxelPos, String> portToLoop() {
        return Collections.unmodifiableMap(portToLoop);
    }

    public Set<Long> unloadedChunks() {
        return Collections.unmodifiableSet(unloadedChunks);
    }

    // ------------------------------------------------------------------
    // Persistence conversion
    // ------------------------------------------------------------------

    private static SteamLoopState stateFromPersisted(SpaceIndustrySavedData.PersistedSteamLoop p) {
        return new SteamLoopState(
                p.loopId(), p.generation(), p.lastCommitNonce(),
                p.waterKg(), p.condKg(), p.highKg(), p.lowKg(),
                p.highU(), p.lowU(), p.highVol(), p.lowVol(), p.pendingReturnKg());
    }

    /**
     * Restores persisted loops as frozen, pending verification. No state is
     * settled or mutated until a rescan confirms topology in loaded chunks.
     */
    public void restoreFromPersisted(List<SpaceIndustrySavedData.PersistedSteamLoop> persisted) {
        Objects.requireNonNull(persisted, "persisted");
        loops.clear();
        for (SpaceIndustrySavedData.PersistedSteamLoop record : persisted) {
            if (record == null) {
                continue;
            }
            ActiveLoop loop = new ActiveLoop(
                    record.loopId(),
                    stateFromPersisted(record),
                    record.portCells(),
                    record.chamberCells(),
                    record.requiredChunks());
            loop.frozen = true;
            loop.needsReloadVerification = true;
            loops.put(loop.loopId, loop);
        }
        rebuildIndices();
    }

    /**
     * Registers a programmatic/persisted loop record (used by tests and by
     * external topology contributors). The loop starts active only when all of
     * its required chunks are FULL and port block entities are present.
     */
    public ActiveLoop registerLoop(SpaceIndustrySavedData.PersistedSteamLoop record) {
        Objects.requireNonNull(record, "record");
        ActiveLoop loop = new ActiveLoop(
                record.loopId(),
                stateFromPersisted(record),
                record.portCells(),
                record.chamberCells(),
                record.requiredChunks());
        loop.frozen = !isReady(loop);
        loop.needsReloadVerification = loop.frozen;
        loops.put(loop.loopId, loop);
        rebuildIndices();
        return loop;
    }

    /**
     * Applies a persisted snapshot only if its identity fingerprint
     * {@code (generation, lastCommitNonce)} differs from the live loop. Duplicate
     * replays of the same snapshot are no-ops (no double settlement).
     *
     * @return true when the live runtime changed
     */
    public boolean applyPersistedSnapshotIfNewer(SpaceIndustrySavedData.PersistedSteamLoop snapshot) {
        Objects.requireNonNull(snapshot, "snapshot");
        ActiveLoop existing = loops.get(snapshot.loopId());
        if (existing != null
                && existing.state.generation() == snapshot.generation()
                && existing.state.lastCommitNonce() == snapshot.lastCommitNonce()) {
            return false;
        }
        SteamLoopState restored = stateFromPersisted(snapshot);
        if (existing != null) {
            existing.state.restoreFrom(restored);
            existing.portCells = copyVoxels(snapshot.portCells());
            existing.chamberCells = copyVoxels(snapshot.chamberCells());
            existing.requiredChunks = copyChunks(snapshot.requiredChunks());
            existing.frozen = true;
            existing.needsReloadVerification = true;
        } else {
            ActiveLoop loop = new ActiveLoop(
                    snapshot.loopId(), restored, snapshot.portCells(), snapshot.chamberCells(),
                    snapshot.requiredChunks());
            loop.frozen = true;
            loop.needsReloadVerification = true;
            loops.put(loop.loopId, loop);
        }
        rebuildIndices();
        return true;
    }

    public List<SpaceIndustrySavedData.PersistedSteamLoop> toPersistedLoops() {
        List<ActiveLoop> sorted = new ArrayList<>(loops.values());
        sorted.sort(Comparator.comparing(ActiveLoop::loopId));
        List<SpaceIndustrySavedData.PersistedSteamLoop> out = new ArrayList<>(sorted.size());
        for (ActiveLoop loop : sorted) {
            SteamLoopState s = loop.state;
            out.add(new SpaceIndustrySavedData.PersistedSteamLoop(
                    loop.loopId,
                    s.generation(),
                    Set.copyOf(loop.portCells),
                    Set.copyOf(loop.chamberCells),
                    Set.copyOf(loop.requiredChunks),
                    s.waterMassKg(),
                    s.condensateMassKg(),
                    s.highSteamMassKg(),
                    s.lowSteamMassKg(),
                    s.highSteamInternalU(),
                    s.lowSteamInternalU(),
                    s.highChamberVolume(),
                    s.lowChamberVolume(),
                    s.pendingReturnKg(),
                    s.lastCommitNonce()));
        }
        return List.copyOf(out);
    }

    private void rebuildIndices() {
        chunkToLoops.clear();
        portToLoop.clear();
        for (ActiveLoop loop : loops.values()) {
            for (Long key : loop.requiredChunks) {
                chunkToLoops.computeIfAbsent(key, k -> new LinkedHashSet<>()).add(loop.loopId);
            }
            for (VoxelPos port : loop.portCells) {
                portToLoop.put(port, loop.loopId);
            }
        }
    }

    // ------------------------------------------------------------------
    // Chunk lifecycle and readiness
    // ------------------------------------------------------------------

    public void onChunkUnload(int chunkX, int chunkZ) {
        long key = chunkKey(chunkX, chunkZ);
        unloadedChunks.add(key);
        for (ActiveLoop loop : loops.values()) {
            if (loopTouchesChunk(loop, key)) {
                loop.frozen = true;
                loop.needsReloadVerification = true;
            }
        }
    }

    /**
     * A chunk load only clears the unloaded marker. The loop stays frozen until
     * RoomWorldManager's queued rescan verifies required chunks are FULL and
     * block entities are ready; never thaw or settle state here.
     */
    public void onChunkLoad(int chunkX, int chunkZ) {
        unloadedChunks.remove(chunkKey(chunkX, chunkZ));
    }

    public boolean isChunkMarkedUnloaded(long key) {
        return unloadedChunks.contains(key);
    }

    public boolean isChunkFull(int chunkX, int chunkZ) {
        long key = chunkKey(chunkX, chunkZ);
        if (unloadedChunks.contains(key)) {
            return false;
        }
        LevelChunk chunk = level.getChunkSource().getChunkNow(chunkX, chunkZ);
        return chunk != null && chunk.getFullStatus().isOrAfter(FullChunkStatus.FULL);
    }

    public boolean allRequiredChunksReady(ActiveLoop loop) {
        for (Long key : loop.requiredChunks) {
            if (!isChunkFull(chunkX(key), chunkZ(key))) {
                return false;
            }
        }
        return true;
    }

    /**
     * "BEs ready" means every port cell is loaded and, if its block is an
     * EntityBlock, its BlockEntity exists and is live. In Task 6 no port blocks
     * are registered yet, so loaded non-BE cells are always ready.
     */
    public boolean blockEntitiesReady(ActiveLoop loop) {
        for (VoxelPos cell : loop.portCells) {
            BlockPos pos = NeoForgeWorldView.toBlockPos(cell);
            if (!level.isLoaded(pos)) {
                return false;
            }
            BlockState state = level.getBlockState(pos);
            if (state.getBlock() instanceof EntityBlock) {
                BlockEntity be = level.getBlockEntity(pos);
                if (be == null || be.isRemoved()) {
                    return false;
                }
            }
        }
        return true;
    }

    public boolean isReady(ActiveLoop loop) {
        return allRequiredChunksReady(loop) && blockEntitiesReady(loop);
    }

    /**
     * Re-evaluates chunk readiness; only loops with an unavailable required
     * chunk or missing BE are frozen (never touches M/U).
     */
    public void refreshFrozenForUnavailableDependencies() {
        for (ActiveLoop loop : loops.values()) {
            if (!isReady(loop)) {
                loop.frozen = true;
                loop.needsReloadVerification = true;
            }
        }
    }

    /**
     * Freezes loops whose port/chamber cells (or shell-adjacent neighbours)
     * include {@code pos} until a rescan confirms the edited topology.
     */
    public boolean freezeLoopsTouching(VoxelPos pos) {
        if (pos == null) {
            return false;
        }
        boolean affected = false;
        for (ActiveLoop loop : loops.values()) {
            if (loopTouchesPosition(loop, pos)) {
                loop.frozen = true;
                loop.needsReloadVerification = true;
                affected = true;
            }
        }
        return affected;
    }

    private static boolean loopTouchesChunk(ActiveLoop loop, long key) {
        if (loop.requiredChunks.contains(key)) {
            return true;
        }
        for (VoxelPos cell : loop.portCells) {
            if (chunkKey(cell.chunkX(), cell.chunkZ()) == key) {
                return true;
            }
        }
        for (VoxelPos cell : loop.chamberCells) {
            if (chunkKey(cell.chunkX(), cell.chunkZ()) == key) {
                return true;
            }
        }
        return false;
    }

    private static boolean loopTouchesPosition(ActiveLoop loop, VoxelPos pos) {
        if (loop.portCells.contains(pos) || loop.chamberCells.contains(pos)) {
            return true;
        }
        for (Direction6 dir : Direction6.values()) {
            VoxelPos neighbour = pos.offset(dir);
            if (loop.portCells.contains(neighbour) || loop.chamberCells.contains(neighbour)) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------
    // Topology reconciliation
    // ------------------------------------------------------------------

    /**
     * Reconciles live loops with the latest scanned loop descriptors.
     *
     * <p>Unchanged topology preserves the exact loop instance (same generation
     * and {@code lastCommitNonce}). Confirmed splits/merges settle phase
     * inventories through {@link SteamTopologyReconciler}. Old loops whose
     * required chunks are not ready are kept frozen with old linkage (unknown
     * boundary != broken pipe). Only loops confirmed gone are settled and
     * removed. Whenever a loop's topology generation advances or a loop is
     * created/removed, port capabilities are invalidated.</p>
     */
    public void applyTopology(List<SteamLoopTopologyScanner.LoopDescriptor> descriptors) {
        applyTopology(descriptors, Set.of());
    }

    /**
     * Overload receiving the room IDs suspended by the caller's rescan. Any old
     * loop that is unresolved (unready, required chunk not FULL, or referencing
     * a suspended room) is pinned verbatim frozen, and every partial descriptor
     * overlapping its port or chamber cells is excluded.
     */
    public void applyTopology(
            List<SteamLoopTopologyScanner.LoopDescriptor> descriptors,
            Set<String> suspendedRoomIds
    ) {
        Set<String> suspended = (suspendedRoomIds == null) ? Set.of() : Set.copyOf(suspendedRoomIds);
        List<SteamLoopTopologyScanner.LoopDescriptor> rawDescs =
                (descriptors == null) ? List.of() : new ArrayList<>(descriptors);
        List<ActiveLoop> oldList = new ArrayList<>(loops.values());
        Map<String, ActiveLoop> next = new LinkedHashMap<>();
        Set<VoxelPos> invalidateCells = new LinkedHashSet<>();

        // H1: pin unresolved old loops verbatim frozen and exclude every
        // descriptor overlapping their port or chamber cells so a partial scan
        // cannot edit/split/merge them or create partial replacement loops.
        Set<Integer> pinnedOld = new LinkedHashSet<>();
        Set<VoxelPos> pinnedCells = new LinkedHashSet<>();
        Set<String> pinnedLoopIds = new LinkedHashSet<>();
        for (int o = 0; o < oldList.size(); o++) {
            ActiveLoop old = oldList.get(o);
            if (isUnresolvedLoop(old, suspended)) {
                pinnedOld.add(o);
                pinnedCells.addAll(old.portCells);
                pinnedCells.addAll(old.chamberCells);
                pinnedLoopIds.add(old.loopId);
                old.frozen = true;
                old.needsReloadVerification = true;
                next.put(old.loopId, old);
            }
        }

        List<SteamLoopTopologyScanner.LoopDescriptor> descList = new ArrayList<>(rawDescs.size());
        List<SteamLoopTopologyScanner.LoopDescriptor> excludedDescs = new ArrayList<>();
        for (SteamLoopTopologyScanner.LoopDescriptor desc : rawDescs) {
            if (desc == null) {
                continue;
            }
            if (overlapsPinnedLoop(desc, pinnedLoopIds, pinnedCells)) {
                excludedDescs.add(desc);
            } else {
                descList.add(desc);
            }
        }

        Map<Integer, Set<Integer>> descToOld = new HashMap<>();
        Map<Integer, Set<Integer>> oldToDesc = new HashMap<>();
        for (int d = 0; d < descList.size(); d++) {
            SteamLoopTopologyScanner.LoopDescriptor desc = descList.get(d);
            Set<Integer> matched = new LinkedHashSet<>();
            for (int o = 0; o < oldList.size(); o++) {
                if (pinnedOld.contains(o)) {
                    continue;
                }
                ActiveLoop old = oldList.get(o);
                if (matchesDescriptor(old, desc)) {
                    matched.add(o);
                }
            }
            descToOld.put(d, matched);
            for (int o : matched) {
                oldToDesc.computeIfAbsent(o, k -> new LinkedHashSet<>()).add(d);
            }
        }

        boolean[] oldVisited = new boolean[oldList.size()];
        for (int o : pinnedOld) {
            oldVisited[o] = true;
        }
        boolean[] descVisited = new boolean[descList.size()];

        for (int o = 0; o < oldList.size(); o++) {
            if (oldVisited[o]) {
                continue;
            }
            Set<Integer> compOld = new LinkedHashSet<>();
            Set<Integer> compDesc = new LinkedHashSet<>();
            collectComponent(o, descToOld, oldToDesc, oldVisited, descVisited, compOld, compDesc);
            List<ActiveLoop> componentLoops = sortedOld(compOld, oldList);
            List<SteamLoopTopologyScanner.LoopDescriptor> componentDescs = sortedDesc(compDesc, descList);
            if (componentDescs.isEmpty()) {
                ActiveLoop old = oldList.get(o);
                if (isUnresolvedLoop(old, suspended) || matchesAnyExcluded(old, excludedDescs)) {
                    // Unknown boundary: retain old linkage, freeze only this loop.
                    old.frozen = true;
                    old.needsReloadVerification = true;
                    next.put(old.loopId, old);
                } else {
                    // Confirmed removal: settle with zero surviving partitions and
                    // account for heat, vented steam and orphaned liquid.
                    SplitResult gone = reconciler.split(old.state, List.of());
                    savedData.addBreachHeat(gone.qBreach());
                    savedData.addOpenExhaustKg(gone.mOpenExhaust());
                    savedData.addOrphanLiquidKg(gone.pendingReturnKg());
                    invalidateCells.addAll(old.portCells);
                    LOGGER.info(
                            "Retired steam loop {} on confirmed topology removal (liquid={} kg, vented={} kg)",
                            old.loopId, gone.pendingReturnKg(), gone.mOpenExhaust());
                }
                continue;
            }
            reconcileComponent(componentLoops, componentDescs, next, invalidateCells);
        }

        // Descriptors with no overlap against any old loop are brand-new loops.
        for (int d = 0; d < descList.size(); d++) {
            if (descVisited[d]) {
                continue;
            }
            descVisited[d] = true;
            ActiveLoop created = newLoopFromDescriptor(descList.get(d));
            next.put(created.loopId, created);
            invalidateCells.addAll(created.portCells);
        }

        loops.clear();
        loops.putAll(next);
        rebuildIndices();

        for (VoxelPos cell : invalidateCells) {
            BlockPos pos = NeoForgeWorldView.toBlockPos(cell);
            if (level.isLoaded(pos)) {
                level.invalidateCapabilities(pos);
            }
        }
    }

    private boolean isUnresolvedLoop(ActiveLoop loop, Set<String> suspendedRoomIds) {
        if (!isReady(loop)) {
            return true;
        }
        for (Long key : loop.requiredChunks) {
            if (!isChunkFull(chunkX(key), chunkZ(key))) {
                return true;
            }
        }
        if (!suspendedRoomIds.isEmpty()) {
            if ((loop.hotRoomId != null && suspendedRoomIds.contains(loop.hotRoomId))
                    || (loop.coldRoomId != null && suspendedRoomIds.contains(loop.coldRoomId))
                    || (loop.pistonRoomId != null && suspendedRoomIds.contains(loop.pistonRoomId))) {
                return true;
            }
        }
        return false;
    }

    private static boolean matchesDescriptor(ActiveLoop old, SteamLoopTopologyScanner.LoopDescriptor desc) {
        return old.loopId.equals(desc.loopId()) || intersects(old.portCells, desc.portCells());
    }

    private static boolean matchesAnyExcluded(
            ActiveLoop old,
            List<SteamLoopTopologyScanner.LoopDescriptor> excludedDescs
    ) {
        for (SteamLoopTopologyScanner.LoopDescriptor desc : excludedDescs) {
            if (matchesDescriptor(old, desc)) {
                return true;
            }
        }
        return false;
    }

    private static boolean overlapsPinnedLoop(
            SteamLoopTopologyScanner.LoopDescriptor desc,
            Set<String> pinnedLoopIds,
            Set<VoxelPos> pinnedCells
    ) {
        if (pinnedLoopIds.contains(desc.loopId())) {
            return true;
        }
        for (VoxelPos cell : desc.portCells()) {
            if (pinnedCells.contains(cell)) {
                return true;
            }
        }
        for (VoxelPos cell : desc.chamberCells()) {
            if (pinnedCells.contains(cell)) {
                return true;
            }
        }
        return false;
    }

    private void reconcileComponent(
            List<ActiveLoop> componentLoops,
            List<SteamLoopTopologyScanner.LoopDescriptor> componentDescs,
            Map<String, ActiveLoop> next,
            Set<VoxelPos> invalidateCells
    ) {
        if (componentLoops.size() == 1 && componentDescs.size() == 1) {
            ActiveLoop old = componentLoops.get(0);
            SteamLoopTopologyScanner.LoopDescriptor desc = componentDescs.get(0);
            if (sameTopology(old, desc)) {
                applyMetadata(old, desc);
                boolean ready = isReady(old);
                old.frozen = !ready;
                old.needsReloadVerification = !ready;
                next.put(old.loopId, old);
                return;
            }
            // A 1:1 topology edit (port added/removed or cell shape changed)
            // remains the same loop: preserve every phase inventory and only
            // advance the topology generation/volumes. Capabilities invalidate
            // for both old and new port cells.
            ActiveLoop edited = editedLoopFromDescriptor(old.state, desc);
            next.put(edited.loopId, edited);
            invalidateCells.addAll(edited.portCells);
            invalidateCells.addAll(old.portCells);
            return;
        }
        if (componentLoops.size() == 1) {
            ActiveLoop old = componentLoops.get(0);
            splitStateToDescriptors(old.state, componentDescs, next, invalidateCells);
            invalidateCells.addAll(old.portCells);
            return;
        }
        if (componentDescs.size() == 1) {
            mergeLoopsToDescriptor(componentLoops, componentDescs.get(0), next, invalidateCells);
            return;
        }
        // Simultaneous N -> M: merge all old loops into a temporary state, then split.
        long commonGeneration = maxGeneration(componentLoops);
        List<SteamLoopState> parts = new ArrayList<>(componentLoops.size());
        double mergedHigh = 0.0;
        double mergedLow = 0.0;
        StringBuilder mergeId = new StringBuilder("steam-merge");
        for (ActiveLoop old : componentLoops) {
            parts.add(copyWithGeneration(old.state, commonGeneration));
            mergedHigh += old.state.highChamberVolume();
            mergedLow += old.state.lowChamberVolume();
            mergeId.append('-').append(old.loopId);
            invalidateCells.addAll(old.portCells);
        }
        SteamLoopState merged = reconciler.merge(
                mergeId.toString(), commonGeneration + 1, parts, mergedHigh, mergedLow);
        splitStateToDescriptors(merged, componentDescs, next, invalidateCells);
    }

    private void splitStateToDescriptors(
            SteamLoopState source,
            List<SteamLoopTopologyScanner.LoopDescriptor> descriptors,
            Map<String, ActiveLoop> next,
            Set<VoxelPos> invalidateCells
    ) {
        long newGeneration = source.generation() + 1;
        List<ChamberPartition> partitions = new ArrayList<>(descriptors.size());
        for (SteamLoopTopologyScanner.LoopDescriptor desc : descriptors) {
            Set<VoxelPos> cells = desc.chamberCells().isEmpty() ? desc.portCells() : desc.chamberCells();
            partitions.add(new ChamberPartition(
                    desc.loopId(),
                    newGeneration,
                    desc.highChamberVolume(),
                    desc.lowChamberVolume(),
                    cells));
        }
        SplitResult split = reconciler.split(source, partitions);
        if (split.qBreach() > 0.0) {
            savedData.addBreachHeat(split.qBreach());
        }
        for (int i = 0; i < descriptors.size(); i++) {
            SteamLoopTopologyScanner.LoopDescriptor desc = descriptors.get(i);
            SteamLoopState partState = split.parts().get(i);
            ActiveLoop loop = new ActiveLoop(
                    desc.loopId(), partState, desc.portCells(), desc.chamberCells(), desc.requiredChunks());
            applyMetadata(loop, desc);
            boolean ready = isReady(loop);
            loop.frozen = !ready;
            loop.needsReloadVerification = !ready;
            next.put(loop.loopId, loop);
            invalidateCells.addAll(loop.portCells);
        }
    }

    private void mergeLoopsToDescriptor(
            List<ActiveLoop> componentLoops,
            SteamLoopTopologyScanner.LoopDescriptor desc,
            Map<String, ActiveLoop> next,
            Set<VoxelPos> invalidateCells
    ) {
        long commonGeneration = maxGeneration(componentLoops);
        List<SteamLoopState> parts = new ArrayList<>(componentLoops.size());
        for (ActiveLoop old : componentLoops) {
            parts.add(copyWithGeneration(old.state, commonGeneration));
            invalidateCells.addAll(old.portCells);
        }
        SteamLoopState merged = reconciler.merge(
                desc.loopId(),
                commonGeneration + 1,
                parts,
                desc.highChamberVolume(),
                desc.lowChamberVolume());
        ActiveLoop loop = new ActiveLoop(
                desc.loopId(), merged, desc.portCells(), desc.chamberCells(), desc.requiredChunks());
        applyMetadata(loop, desc);
        boolean ready = isReady(loop);
        loop.frozen = !ready;
        loop.needsReloadVerification = !ready;
        next.put(loop.loopId, loop);
        invalidateCells.addAll(loop.portCells);
    }

    private ActiveLoop newLoopFromDescriptor(SteamLoopTopologyScanner.LoopDescriptor desc) {
        SteamLoopState state = SteamLoopState.empty(
                desc.loopId(), 1L, desc.highChamberVolume(), desc.lowChamberVolume());
        ActiveLoop loop = new ActiveLoop(
                desc.loopId(), state, desc.portCells(), desc.chamberCells(), desc.requiredChunks());
        applyMetadata(loop, desc);
        boolean ready = isReady(loop);
        loop.frozen = !ready;
        loop.needsReloadVerification = !ready;
        return loop;
    }

    private ActiveLoop editedLoopFromDescriptor(
            SteamLoopState oldState,
            SteamLoopTopologyScanner.LoopDescriptor desc
    ) {
        SteamLoopState editedState = new SteamLoopState(
                desc.loopId(),
                oldState.generation() + 1,
                0L,
                oldState.waterMassKg(),
                oldState.condensateMassKg(),
                oldState.highSteamMassKg(),
                oldState.lowSteamMassKg(),
                oldState.highSteamInternalU(),
                oldState.lowSteamInternalU(),
                desc.highChamberVolume(),
                desc.lowChamberVolume(),
                oldState.pendingReturnKg());
        ActiveLoop loop = new ActiveLoop(
                desc.loopId(), editedState, desc.portCells(), desc.chamberCells(), desc.requiredChunks());
        applyMetadata(loop, desc);
        boolean ready = isReady(loop);
        loop.frozen = !ready;
        loop.needsReloadVerification = !ready;
        return loop;
    }

    private static boolean sameTopology(ActiveLoop loop, SteamLoopTopologyScanner.LoopDescriptor desc) {
        return loop.portCells.equals(desc.portCells())
                && loop.chamberCells.equals(desc.chamberCells())
                && loop.requiredChunks.equals(desc.requiredChunks())
                && Double.compare(loop.state.highChamberVolume(), desc.highChamberVolume()) == 0
                && Double.compare(loop.state.lowChamberVolume(), desc.lowChamberVolume()) == 0;
    }

    private static void applyMetadata(ActiveLoop loop, SteamLoopTopologyScanner.LoopDescriptor desc) {
        loop.hotRoomId = desc.hotRoomId();
        loop.coldRoomId = desc.coldRoomId();
        loop.pistonRoomId = desc.pistonRoomId();
        loop.plateArea = desc.plateArea();
        loop.condenserPipes = desc.condenserPipes();
        loop.openExhaust = desc.openExhaust();
        loop.reliefSetpointKpa = desc.reliefSetpointKpa();
    }

    private static SteamLoopState copyWithGeneration(SteamLoopState state, long generation) {
        return new SteamLoopState(
                state.loopId(), generation, state.lastCommitNonce(),
                state.waterMassKg(), state.condensateMassKg(),
                state.highSteamMassKg(), state.lowSteamMassKg(),
                state.highSteamInternalU(), state.lowSteamInternalU(),
                state.highChamberVolume(), state.lowChamberVolume(),
                state.pendingReturnKg());
    }

    private static long maxGeneration(List<ActiveLoop> componentLoops) {
        long max = 0L;
        for (ActiveLoop loop : componentLoops) {
            max = Math.max(max, loop.state.generation());
        }
        return max;
    }

    private static List<ActiveLoop> sortedOld(Set<Integer> indices, List<ActiveLoop> oldList) {
        List<ActiveLoop> sorted = new ArrayList<>(indices.size());
        TreeSet<Integer> ordered = new TreeSet<>(indices);
        for (int idx : ordered) {
            sorted.add(oldList.get(idx));
        }
        return sorted;
    }

    private static List<SteamLoopTopologyScanner.LoopDescriptor> sortedDesc(
            Set<Integer> indices,
            List<SteamLoopTopologyScanner.LoopDescriptor> descList
    ) {
        List<SteamLoopTopologyScanner.LoopDescriptor> sorted = new ArrayList<>(indices.size());
        TreeSet<Integer> ordered = new TreeSet<>(indices);
        for (int idx : ordered) {
            sorted.add(descList.get(idx));
        }
        return sorted;
    }

    private static boolean intersects(Set<VoxelPos> a, Set<VoxelPos> b) {
        for (VoxelPos cell : a) {
            if (b.contains(cell)) {
                return true;
            }
        }
        return false;
    }

    private static void collectComponent(
            int startOld,
            Map<Integer, Set<Integer>> descToOld,
            Map<Integer, Set<Integer>> oldToDesc,
            boolean[] oldVisited,
            boolean[] descVisited,
            Set<Integer> compOld,
            Set<Integer> compDesc
    ) {
        Deque<int[]> queue = new ArrayDeque<>();
        oldVisited[startOld] = true;
        compOld.add(startOld);
        queue.add(new int[]{0, startOld});
        while (!queue.isEmpty()) {
            int[] node = queue.poll();
            if (node[0] == 0) {
                for (int d : oldToDesc.getOrDefault(node[1], Set.of())) {
                    if (!descVisited[d]) {
                        descVisited[d] = true;
                        compDesc.add(d);
                        queue.add(new int[]{1, d});
                    }
                }
            } else {
                for (int o : descToOld.getOrDefault(node[1], Set.of())) {
                    if (!oldVisited[o]) {
                        oldVisited[o] = true;
                        compOld.add(o);
                        queue.add(new int[]{0, o});
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------------
    // Solver-facing API
    // ------------------------------------------------------------------

    /**
     * Loops eligible for the next coupled solver step: not frozen, all required
     * chunks FULL and BEs ready, and every referenced room currently active.
     * Returned order is canonical by loopId.
     */
    public List<ActiveLoop> activeLoops(Predicate<String> isRoomActive) {
        Objects.requireNonNull(isRoomActive, "isRoomActive");
        List<ActiveLoop> active = new ArrayList<>();
        for (ActiveLoop loop : loops.values()) {
            if (loop.frozen || loop.needsReloadVerification || !isReady(loop)) {
                continue;
            }
            if (loop.hotRoomId != null && !isRoomActive.test(loop.hotRoomId)) {
                continue;
            }
            if (loop.coldRoomId != null && !isRoomActive.test(loop.coldRoomId)) {
                continue;
            }
            if (loop.pistonRoomId != null && !isRoomActive.test(loop.pistonRoomId)) {
                continue;
            }
            active.add(loop);
        }
        active.sort(Comparator.comparing(ActiveLoop::loopId));
        return active;
    }

    public List<SteamBranchSpec> branchSpecs(List<ActiveLoop> active, Map<String, Integer> roomIndexById) {
        Objects.requireNonNull(active, "active");
        Objects.requireNonNull(roomIndexById, "roomIndexById");
        List<SteamBranchSpec> branches = new ArrayList<>(active.size());
        for (ActiveLoop loop : active) {
            branches.add(new SteamBranchSpec(
                    loop.loopId,
                    roomIndex(loop.hotRoomId, roomIndexById),
                    roomIndex(loop.coldRoomId, roomIndexById),
                    roomIndex(loop.pistonRoomId, roomIndexById),
                    loop.plateArea,
                    loop.condenserPipes,
                    loop.openExhaust,
                    loop.reliefSetpointKpa,
                    loop.regime));
        }
        return branches;
    }

    public List<SteamLoopState> statesOf(List<ActiveLoop> active) {
        List<SteamLoopState> states = new ArrayList<>(active.size());
        for (ActiveLoop loop : active) {
            states.add(loop.state);
        }
        return states;
    }

    /**
     * Advances commit nonce for loops whose solver step committed. Callers must
     * invoke this only after a committed solver result.
     */
    public void afterCommittedStep(List<ActiveLoop> stepped) {
        for (ActiveLoop loop : stepped) {
            loop.state.setLastCommitNonce(loop.state.lastCommitNonce() + 1L);
        }
    }

    /**
     * Advances commit nonce and records the latest committed per-loop solver
     * metrics (SU output, time-weighted RPM target, base capacity) for kinetic
     * component BEs. Callers must invoke this only after a committed step.
     */
    public void afterCommittedStep(List<ActiveLoop> stepped, Map<String, LoopStepMetrics> metrics) {
        Objects.requireNonNull(stepped, "stepped");
        Map<String, LoopStepMetrics> loopMetrics = (metrics == null) ? Map.of() : metrics;
        for (ActiveLoop loop : stepped) {
            loop.state.setLastCommitNonce(loop.state.lastCommitNonce() + 1L);
            LoopStepMetrics m = loopMetrics.get(loop.loopId);
            if (m != null) {
                loop.lastSuOutput = m.suOutput();
                loop.lastRpmTarget = m.rpmTarget();
                loop.lastBaseCapacity = m.baseCapacity();
                loop.lastDmRelief = m.dmRelief();
            } else {
                loop.lastDmRelief = 0.0;
            }
        }
    }

    private static int roomIndex(String roomId, Map<String, Integer> roomIndexById) {
        if (roomId == null) {
            return -1;
        }
        Integer index = roomIndexById.get(roomId);
        return index == null ? -1 : index;
    }

    private static Set<VoxelPos> copyVoxels(Set<VoxelPos> source) {
        return source == null ? Set.of() : Set.copyOf(source);
    }

    private static Set<Long> copyChunks(Set<Long> source) {
        return source == null ? Set.of() : Set.copyOf(source);
    }
}
