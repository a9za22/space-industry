package com.spaceindustry.neoforge.state;

import com.spaceindustry.core.config.SimParams;
import com.spaceindustry.core.spatial.ClearanceResult;
import com.spaceindustry.core.spatial.RoomReconciler;
import com.spaceindustry.core.spatial.RoomScanner;
import com.spaceindustry.core.spatial.RoomStatus;
import com.spaceindustry.core.spatial.ScannedRoom;
import com.spaceindustry.core.spatial.SkylightResult;
import com.spaceindustry.core.thermal.ThermalEdge;
import com.spaceindustry.core.thermal.ThermalNetworkSolver;
import com.spaceindustry.core.world.VoxelPos;
import com.spaceindustry.neoforge.world.NeoForgeWorldView;
import com.spaceindustry.neoforge.block.MachineBlock;
import com.spaceindustry.neoforge.block.MachineBlockEntity;
import com.spaceindustry.neoforge.block.HeatGrilleBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.Collection;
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
 * Authoritative server-side room manager per {@link ServerLevel}.
 * Handles dirty-flag coalescing (<=20 ticks), chunk unload suspension, breach/reseal conservation,
 * reload verification, fixed 4-substep/s implicit heat transfer, and heat-flow particle hints.
 */
public final class RoomWorldManager {
    private static final Map<ServerLevel, RoomWorldManager> INSTANCES = new WeakHashMap<>();

    private final ServerLevel level;
    private final SimParams params = SimParams.defaults();
    private final RoomScanner scanner = new RoomScanner(params);
    private final RoomReconciler reconciler = new RoomReconciler(params);
    private final ThermalNetworkSolver solver = new ThermalNetworkSolver(params);
    private final SpaceIndustrySavedData savedData;

    private final Map<String, RuntimeRoom> rooms = new LinkedHashMap<>();
    private final Map<VoxelPos, String> voxelToRoomId = new HashMap<>();
    private final List<GrilleFlow> lastGrilleFlows = new ArrayList<>();
    private final Set<VoxelPos> dirtySeeds = new LinkedHashSet<>();
    private final Set<UUID> heatViewPlayers = new HashSet<>();

    private int rescanCooldownTicks = -1;
    private long tickCounter;
    private double maxSubstepResidualPerSec;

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
        public boolean frozen;
        public boolean needsReloadVerification;
        private final List<VoxelPos> machines = new ArrayList<>();
        private final Set<ChunkPos> requiredChunks = new HashSet<>();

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
            return params.ambientTempC() + storedHeatU / (params.heatCapacityPerVoxel() * voxels.size());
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

    private RoomWorldManager(ServerLevel level) {
        this.level = level;
        this.savedData = level.getDataStorage().computeIfAbsent(
                SpaceIndustrySavedData.FACTORY,
                SpaceIndustrySavedData.DATA_NAME
        );
        loadFromSavedData(this.savedData);
    }

    public static RoomWorldManager get(ServerLevel level) {
        synchronized (INSTANCES) {
            return INSTANCES.computeIfAbsent(level, RoomWorldManager::new);
        }
    }

    public static void clearCache() {
        synchronized (INSTANCES) {
            INSTANCES.clear();
        }
    }

    public SimParams params() {
        return params;
    }

    public SpaceIndustrySavedData savedData() {
        return savedData;
    }

    public double maxSubstepResidualPerSec() {
        return maxSubstepResidualPerSec;
    }

    public Collection<RuntimeRoom> allRooms() {
        return rooms.values();
    }

    public RuntimeRoom roomAt(BlockPos pos) {
        String id = voxelToRoomId.get(NeoForgeWorldView.toVoxelPos(pos));
        return id == null ? null : rooms.get(id);
    }

    public GrilleFlow grilleFlowAt(BlockPos pos) {
        VoxelPos vp = NeoForgeWorldView.toVoxelPos(pos);
        for (GrilleFlow gf : lastGrilleFlows) {
            if (gf.pos().equals(vp)) {
                return gf;
            }
        }
        return null;
    }

    public void loadFromSavedData(SpaceIndustrySavedData data) {
        rooms.clear();
        voxelToRoomId.clear();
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

    public boolean toggleHeatView(UUID playerId) {
        if (heatViewPlayers.contains(playerId)) {
            heatViewPlayers.remove(playerId);
            return false;
        }
        heatViewPlayers.add(playerId);
        return true;
    }

    public void onBlockChanged(BlockPos pos) {
        VoxelPos vp = NeoForgeWorldView.toVoxelPos(pos);
        boolean affected = false;
        for (RuntimeRoom rr : rooms.values()) {
            if (touchesRoomShell(rr, vp) || rr.scan.bedSkylights().keySet().stream()
                    .anyMatch(b -> b.x() == vp.x() && b.z() == vp.z() && b.y() < vp.y())) {
                rr.frozen = true;
                dirtySeeds.add(rr.anchor);
                affected = true;
            }
        }
        if (affected) {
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

    public void onChunkUnload(int chunkX, int chunkZ) {
        for (RuntimeRoom rr : rooms.values()) {
            if (touchesChunk(rr, chunkX, chunkZ)) {
                rr.status = RoomStatus.PENDING_UNLOADED;
                rr.frozen = true;
            }
        }
        persistToSavedData();
    }

    public void onChunkLoad(int chunkX, int chunkZ) {
        for (RuntimeRoom rr : rooms.values()) {
            if ((rr.status == RoomStatus.PENDING_UNLOADED || rr.needsReloadVerification)
                    && touchesChunk(rr, chunkX, chunkZ)) {
                dirtySeeds.add(rr.anchor);
                rescanCooldownTicks = 10;
            }
        }
    }

    public void tick() {
        tickCounter++;
        if (rescanCooldownTicks >= 0) {
            if (rescanCooldownTicks == 0) {
                forceRescan(List.of());
                rescanCooldownTicks = -1;
            } else {
                rescanCooldownTicks--;
            }
        }
        // Check reload-pending rooms whose chunks are all loaded
        if (tickCounter % 20 == 0) {
            boolean anyReady = false;
            for (RuntimeRoom rr : rooms.values()) {
                if (rr.needsReloadVerification && allChunksLoaded(rr)) {
                    dirtySeeds.add(rr.anchor);
                    anyReady = true;
                }
            }
            if (anyReady) {
                forceRescan(List.of());
            }
        }

        // Fixed 4 substeps per second (every 5 game ticks = 0.25 s)
        if (tickCounter % 5 == 0) {
            stepThermalNetwork(params.substepSeconds());
        }
        if (tickCounter % 10 == 0 && !heatViewPlayers.isEmpty()) {
            spawnHeatParticles();
        }
    }

    public RoomScanner.ScanNetworkResult forceRescan(Collection<BlockPos> extraSeeds) {
        rescanCooldownTicks = -1;
        // A scan of an unloaded seed has no voxels. Never reconcile that against a saved factory.
        Set<RuntimeRoom> suspended = new LinkedHashSet<>();
        Set<VoxelPos> seeds = new LinkedHashSet<>(dirtySeeds);
        dirtySeeds.clear();
        for (RuntimeRoom rr : rooms.values()) {
            if (!allChunksLoaded(rr)) {
                rr.status = RoomStatus.PENDING_UNLOADED;
                rr.frozen = true;
                rr.needsReloadVerification = true;
                suspended.add(rr);
            } else if (rr.anchor != null) {
                seeds.add(rr.anchor);
                seeds.addAll(rr.machines);
            }
        }
        for (BlockPos bp : extraSeeds) {
            seeds.add(NeoForgeWorldView.toVoxelPos(bp));
        }
        for (RuntimeRoom rr : suspended) seeds.removeAll(rr.voxels);
        seeds.removeIf(seed -> !level.isLoaded(NeoForgeWorldView.toBlockPos(seed)));

        NeoForgeWorldView view = new NeoForgeWorldView(level);
        RoomScanner.ScanNetworkResult network = scanner.scanNetwork(view, seeds);

        List<RoomReconciler.RoomHeatState> oldStates = new ArrayList<>();
        for (RuntimeRoom rr : rooms.values()) {
            if (suspended.contains(rr)) continue;
            oldStates.add(new RoomReconciler.RoomHeatState(rr.roomId, rr.status, rr.voxels, rr.storedHeatU));
        }

        RoomReconciler.ReconcileResult rec = reconciler.reconcile(oldStates, network.rooms());
        savedData.addConstructionHeat(rec.constructionHeatRemoved());
        savedData.addBreachHeat(rec.breachHeatReleased());

        rooms.clear();
        voxelToRoomId.clear();
        for (int i = 0; i < network.rooms().size(); i++) {
            ScannedRoom scan = network.rooms().get(i);
            if (scan.voxels().isEmpty()) continue;
            RoomReconciler.RoomHeatState hs = rec.rooms().get(i);
            List<VoxelPos> machines = new ArrayList<>();
            if (scan.status() == RoomStatus.CLOSED) {
                machines.addAll(scan.burnerPositions());
                machines.addAll(scan.dryerPositions());
                machines.addAll(scan.smelterClearances().keySet());
                machines.addAll(scan.bedSkylights().keySet());
            } else {
                // Non-closed scans omit device metadata. Lit fuel still drains on confirmed breaches.
                for (VoxelPos voxel : scan.voxels()) {
                    BlockPos pos = NeoForgeWorldView.toBlockPos(voxel);
                    if (level.isLoaded(pos) && level.getBlockState(pos).getBlock() instanceof MachineBlock) {
                        machines.add(voxel);
                    }
                }
            }
            VoxelPos anchor = machines.isEmpty() ? scan.minCoord() : machines.getFirst();
            RuntimeRoom rr = new RuntimeRoom(hs.roomId(), scan.status(), anchor, scan, scan.voxels(),
                    hs.storedHeatU(), false, params);
            rr.machines.addAll(machines);
            rr.frozen = scan.status() == RoomStatus.PENDING_UNLOADED;
            rooms.put(rr.roomId, rr);
            for (VoxelPos v : rr.voxels) {
                voxelToRoomId.put(v, rr.roomId);
            }
        }

        for (RuntimeRoom rr : suspended) {
            rooms.put(rr.roomId, rr);
            for (VoxelPos v : rr.voxels) voxelToRoomId.put(v, rr.roomId);
        }

        // Rebuild grille link metadata (flow power filled on next thermal step)
        lastGrilleFlows.clear();
        for (RoomScanner.GrilleLink gl : network.directGrilles()) {
            String idA = rec.rooms().get(gl.roomA()).roomId();
            String idB = rec.rooms().get(gl.roomB()).roomId();
            lastGrilleFlows.add(new GrilleFlow(gl.grillePos(), idA, idB, gl.opening(), 0.0));
        }

        persistToSavedData();
        return network;
    }

    public ScannedRoom previewReadOnly(BlockPos pos) {
        NeoForgeWorldView view = new NeoForgeWorldView(level);
        return scanner.scanRoom(view, NeoForgeWorldView.toVoxelPos(pos));
    }

    private double runMachines(RuntimeRoom room, double dt, boolean breached) {
        double netHeat = 0;
        for (VoxelPos v : room.machines) {
            BlockPos pos = NeoForgeWorldView.toBlockPos(v);
            if (!level.isLoaded(pos) || roomAt(pos) != room
                    || !(level.getBlockEntity(pos) instanceof MachineBlockEntity machine)) continue;
            ClearanceResult clearance = room.scan.smelterClearances().get(v);
            SkylightResult sky = room.scan.bedSkylights().get(v);
            boolean condition = (clearance == null || clearance.ok()) && (sky == null || sky.seesSky());
            double energy = machine.step(dt, room.lastTempC, condition, breached);
            if (energy > 0) savedData.addFuelHeat(energy);
            if (energy < 0) savedData.addProductionHeat(-energy);
            netHeat += energy;
        }
        return netHeat;
    }

    public void stepThermalNetwork(double dt) {
        List<RuntimeRoom> active = new ArrayList<>();
        Map<String, Integer> idToIndex = new HashMap<>();
        for (RuntimeRoom rr : rooms.values()) {
            if (rr.status == RoomStatus.CLOSED && !rr.frozen && !rr.voxels.isEmpty()) {
                idToIndex.put(rr.roomId, active.size());
                active.add(rr);
            } else if (!rr.frozen && (rr.status == RoomStatus.BREACHED || rr.status == RoomStatus.OVER_LIMIT_OR_OPEN)) {
                double vented = runMachines(rr, dt, true);
                if (vented > 0) savedData.addBreachHeat(vented);
            }
        }
        if (active.isEmpty()) {
            return;
        }

        int n = active.size();
        double[] caps = new double[n];
        double[] storedBefore = new double[n];
        double[] envG = new double[n];
        double[] explicitQ = new double[n];
        double sumBefore = 0.0;
        for (int i = 0; i < n; i++) {
            RuntimeRoom rr = active.get(i);
            caps[i] = params.heatCapacityPerVoxel() * rr.voxels.size();
            storedBefore[i] = rr.storedHeatU;
            envG[i] = rr.scan.exposedConductance();
            explicitQ[i] = runMachines(rr, dt, false);
            sumBefore += rr.storedHeatU + explicitQ[i];
        }

        // Build edges between active CLOSED rooms
        NeoForgeWorldView view = new NeoForgeWorldView(level);
        List<ThermalEdge> edges = new ArrayList<>();
        List<GrilleFlow> activeGrilleMeta = new ArrayList<>();
        for (GrilleFlow gf : lastGrilleFlows) {
            Integer ia = idToIndex.get(gf.roomAId());
            Integer ib = idToIndex.get(gf.roomBId());
            if (ia != null && ib != null) {
                double open = view.getGrilleOpening(gf.pos());
                edges.add(new ThermalEdge.DirectGrille(ia, ib, open));
                activeGrilleMeta.add(new GrilleFlow(gf.pos(), gf.roomAId(), gf.roomBId(), open, 0.0));
            }
        }

        ThermalNetworkSolver.StepResult res = solver.step(dt, caps, storedBefore, envG, explicitQ, edges);
        double sumAfter = 0.0;
        double sumEnv = 0.0;
        double sumDuct = 0.0;
        for (int i = 0; i < n; i++) {
            RuntimeRoom rr = active.get(i);
            rr.prevTempC = rr.lastTempC;
            rr.storedHeatU = res.storedHeatAfter()[i];
            rr.lastTempC = res.endTempC()[i];
            sumAfter += rr.storedHeatU;
            sumEnv += res.envHeatLoss()[i];
            sumDuct += res.ductHeatLoss()[i];
        }
        double residPerSec = Math.abs((sumAfter - sumBefore) + sumEnv + sumDuct) / dt;
        if (residPerSec > maxSubstepResidualPerSec) {
            maxSubstepResidualPerSec = residPerSec;
        }
        savedData.addEnvLoss(sumEnv);
        savedData.addDuctLoss(sumDuct);

        // Update flow powers
        lastGrilleFlows.clear();
        for (int e = 0; e < activeGrilleMeta.size(); e++) {
            GrilleFlow meta = activeGrilleMeta.get(e);
            double powerAToB = res.edgeHeatAtoB()[e] / dt;
            lastGrilleFlows.add(new GrilleFlow(meta.pos(), meta.roomAId(), meta.roomBId(), meta.opening(), powerAToB));
        }
        persistToSavedData();
    }

    private void spawnHeatParticles() {
        for (GrilleFlow gf : lastGrilleFlows) {
            if (Math.abs(gf.powerAToB()) < 1.0) {
                continue;
            }
            RuntimeRoom a = rooms.get(gf.roomAId());
            RuntimeRoom b = rooms.get(gf.roomBId());
            if (a == null || b == null) {
                continue;
            }
            double dirX = Math.signum(b.anchor.x() - a.anchor.x()) * Math.signum(gf.powerAToB());
            double cx = gf.pos().x() + 0.5;
            double cy = gf.pos().y() + 0.5;
            double cz = gf.pos().z() + 0.5;
            for (UUID pid : heatViewPlayers) {
                ServerPlayer player = level.getServer().getPlayerList().getPlayer(pid);
                if (player != null && player.level() == level && player.distanceToSqr(cx, cy, cz) < 1024.0) {
                    level.sendParticles(player, ParticleTypes.FLAME, false, cx, cy, cz, 1, dirX * 0.25, 0.05, 0.0, 0.02);
                }
            }
        }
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

    private boolean allChunksLoaded(RuntimeRoom rr) {
        for (ChunkPos chunk : rr.requiredChunks) {
            if (!level.getChunkSource().hasChunk(chunk.x, chunk.z)) {
                return false;
            }
        }
        return true;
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
    }

    public List<String> buildAnalyzerReport(BlockPos clicked, Direction hitFace) {
        if (roomAt(clicked) != null || (level.isLoaded(clicked)
                && level.getBlockState(clicked).getBlock() instanceof HeatGrilleBlock)) {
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
            if (state.getBlock() instanceof HeatGrilleBlock) return grilleReport(targetPos, state);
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
        if (!scan.bedSkylights().isEmpty()) {
            long sunlit = scan.bedSkylights().values().stream().filter(SkylightResult::seesSky).count();
            lines.add(String.format("见天苗床 %d/%d", sunlit, scan.bedSkylights().size()));
        }

        VoxelPos vp = NeoForgeWorldView.toVoxelPos(targetPos);
        if (level.isLoaded(targetPos) && level.getBlockEntity(targetPos) instanceof MachineBlockEntity machine) {
            lines.add(machine.describe());
            String fuel = machine.fuelReport();
            if (!fuel.isEmpty()) lines.add(fuel);
        }
        SkylightResult sky = scan.bedSkylights().get(vp);
        if (sky != null) {
            lines.add(sky.seesSky()
                    ? "苗床 · 见天 (光照 1.0x)"
                    : "苗床 · 被遮挡 (光照 0.15x) · " + sky.reason() + " " + sky.blockerPos());
        }
        ClearanceResult clr = scan.smelterClearances().get(vp);
        if (clr != null) {
            lines.add(clr.ok()
                    ? "冶炼台 · 四向净空合格"
                    : "冶炼台 · 净空被挡: " + clr.blockerPos());
        }
        for (String d : scan.diagnostics()) {
            lines.add("提示 · " + d);
        }
        return lines;
    }

    private List<String> grilleReport(BlockPos pos, BlockState state) {
        Direction front = state.getValue(HeatGrilleBlock.FACING);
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
        lines.add(String.format("换热格栅 · 开度 %d%% · %s", state.getValue(HeatGrilleBlock.OPENING) * 10, flowText));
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
