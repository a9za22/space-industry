package com.spaceindustry.neoforge.compat.create.fan;

import com.spaceindustry.core.spatial.RoomStatus;
import com.spaceindustry.core.world.Direction6;
import com.spaceindustry.core.world.VoxelPos;
import com.spaceindustry.neoforge.block.components.ConductivePlateBlock;
import com.spaceindustry.neoforge.block.components.ThermalLouverBlock;
import com.spaceindustry.neoforge.state.RoomWorldManager;
import com.spaceindustry.neoforge.state.RoomWorldManager.AcceptedProcessHeat;
import com.spaceindustry.neoforge.world.NeoForgeWorldView;
import com.simibubi.create.content.kinetics.belt.behaviour.TransportedItemStackHandlerBehaviour;
import com.simibubi.create.content.kinetics.belt.behaviour.TransportedItemStackHandlerBehaviour.TransportedResult;
import com.simibubi.create.content.kinetics.belt.transport.TransportedItemStack;
import com.simibubi.create.content.kinetics.fan.AirCurrent;
import com.simibubi.create.content.kinetics.fan.EncasedFanBlockEntity;
import com.simibubi.create.content.kinetics.fan.processing.FanProcessingType;
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour;
import com.simibubi.create.infrastructure.config.AllConfigs;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import org.apache.commons.lang3.tuple.Pair;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;

/**
 * Server-side Create Encased Fan hot-air adapter. Zero Mixins, zero client or
 * Flywheel imports.
 *
 * <p><strong>Discovery:</strong> active {@link RoomWorldManager} rooms are
 * scanned for boundary {@link ThermalLouverBlock} / {@link ConductivePlateBlock}
 * port cells, and only local, bounded fan positions aligned with those ports
 * (within Create's configured fan distance) are probed for
 * {@link EncasedFanBlockEntity} instances. No world-wide chunk or entity scan
 * is ever performed.</p>
 *
 * <p><strong>Stream validity per tick:</strong> a fan stream is a hot-air stream
 * only when the fan is moving and {@code airCurrent.pushing == true},
 * {@code airCurrent.direction == facing}, the port is open/passable and lies
 * inside {@code airCurrent.maxDistance}, the upstream room is CLOSED and not
 * frozen, and its temperature matches a hot-air band. Reversed RPM
 * ({@code pushing == false}), a closed louver ({@code Shapes.block()}), a
 * frozen room, or below-band temperature immediately invalidate the stream.</p>
 *
 * <p><strong>Heat accounting:</strong> inside
 * {@link RoomWorldManager#stepThermalNetwork(double)} every active work unit
 * (a typed item entity or transported stack in a valid stream) proposes
 * {@code powerU/s * speedMultiplier(T) * dt} into the shared per-room proposal
 * pool via {@code explicitQ}. The manager clamps all proposals (hot air and
 * hearth beds together) proportionally to
 * {@code max(0, (T - floorC) * C_room)} and commits atomically only when the
 * coupled solver commits. Multiple fans drawing from one room are sorted by
 * {@code fanPos.asLong()} and split the pool fairly; a target is claimed only
 * once per step so no heat or progress is double-counted.</p>
 *
 * <p><strong>Processing-time control:</strong> before Create's native
 * {@code AirCurrent.tick()} each server tick, this adapter rewrites the
 * remaining processing countdown for hot-air-typed targets. A target only
 * advances while a committed grant for its room/stream exists; otherwise its
 * countdown is frozen at a visible value {@code >= 5} ticks ({@code >= 6}
 * before Create's decrement), so Create's native processing can never complete
 * hot-air processing for free. Accepted heat scales progress continuously by
 * the band's temperature speed multiplier and the granted heat fraction.</p>
 */
public final class ThermalAirCurrentAdapter {
    private static final Map<ServerLevel, AdapterState> STATES =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final int DEFAULT_MAX_FAN_RANGE = 20;
    private static final int FREEZE_VISIBLE_MIN = 6;
    private static final int TRACK_RETENTION_TICKS = 200;
    private static final Field AFFECTED_HANDLERS_FIELD = findAffectedHandlersField();

    private enum PortKind {
        LOUVER,
        PLATE
    }

    private record FanPortCandidate(
            BlockPos fanPos,
            Direction direction,
            BlockPos portPos,
            PortKind kind,
            int portOffset,
            String upstreamRoomId,
            BlockPos portAirCell
    ) {
        String key() {
            return fanPos.asLong() + "|" + direction.ordinal() + "|" + kind.ordinal()
                    + "|" + portOffset + "|" + portPos.asLong() + "|" + upstreamRoomId;
        }
    }

    private record LiveStream(
            FanPortCandidate candidate,
            EncasedFanBlockEntity fan,
            AirCurrent airCurrent,
            String roomId,
            FanProcessingType bandType,
            double tempC,
            double speedMultiplier,
            long generation
    ) {
    }

    private record Grant(
            BlockPos fanPos,
            String roomId,
            FanProcessingType type,
            double fraction,
            long generation
    ) {
    }

    private record ProposalToken(
            UUID itemId,
            TransportedItemStack beltStack,
            FanProcessingType type,
            String roomId,
            BlockPos fanPos
    ) {
    }

    private static final class TrackedItem {
        WeakReference<ItemEntity> entity;
        double remaining;
        FanProcessingType type;
        int missingTicks;

        TrackedItem(ItemEntity entity, double remaining, FanProcessingType type) {
            this.entity = new WeakReference<>(entity);
            this.remaining = remaining;
            this.type = type;
        }
    }

    private static final class TrackedBelt {
        double remaining;
        FanProcessingType type;
        int missingTicks;

        TrackedBelt(double remaining, FanProcessingType type) {
            this.remaining = remaining;
            this.type = type;
        }
    }

    private static final class AdapterState {
        final WeakReference<ServerLevel> levelRef;
        final RoomWorldManager.ProcessHeatHook hook;
        long lastGeneration = Long.MIN_VALUE;
        long cachedCandidatesGeneration = Long.MIN_VALUE;
        List<FanPortCandidate> cachedCandidates = List.of();
        final Map<String, FanPortCandidate> knownCandidates = new LinkedHashMap<>();
        final Map<UUID, Grant> itemGrants = new HashMap<>();
        final IdentityHashMap<TransportedItemStack, Grant> beltGrants = new IdentityHashMap<>();
        final Map<UUID, TrackedItem> itemTracks = new HashMap<>();
        final IdentityHashMap<TransportedItemStack, TrackedBelt> beltTracks = new IdentityHashMap<>();

        AdapterState(ServerLevel level) {
            this.levelRef = new WeakReference<>(level);
            this.hook = new RoomWorldManager.ProcessHeatHook() {
                @Override
                public void proposeProcessHeat(RoomWorldManager.ProcessHeatCollector collector, double dt) {
                    ServerLevel lvl = levelRef.get();
                    if (lvl == null) {
                        return;
                    }
                    ThermalAirCurrentAdapter.proposeProcessHeat(
                            lvl, AdapterState.this, collector, dt);
                }

                @Override
                public void commitProcessHeat(List<AcceptedProcessHeat> accepted) {
                    ServerLevel lvl = levelRef.get();
                    if (lvl == null) {
                        AdapterState.this.itemGrants.clear();
                        AdapterState.this.beltGrants.clear();
                        return;
                    }
                    ThermalAirCurrentAdapter.commitAccepted(lvl, AdapterState.this, accepted);
                }
            };
        }
    }

    private static final Comparator<FanPortCandidate> CANDIDATE_ORDER = Comparator
            .comparingLong((FanPortCandidate c) -> c.fanPos().asLong())
            .thenComparingInt(FanPortCandidate::portOffset)
            .thenComparingInt(c -> c.direction().ordinal())
            .thenComparingLong(c -> c.portPos().asLong());

    private ThermalAirCurrentAdapter() {
    }

    private static Field findAffectedHandlersField() {
        try {
            Field field = AirCurrent.class.getDeclaredField("affectedItemHandlers");
            field.setAccessible(true);
            return field;
        } catch (Throwable ignored) {
            return null;
        }
    }

    // ------------------------------------------------------------------
    // Event entry point
    // ------------------------------------------------------------------

    /** Server-side listener body registered on {@code LevelTickEvent.Pre}. */
    public static void onLevelTickPre(LevelTickEvent.Pre event) {
        if (event == null) {
            return;
        }
        Level level = event.getLevel();
        if (level == null || level.isClientSide() || !(level instanceof ServerLevel server)) {
            return;
        }
        tickLevel(server);
    }

    /**
     * Per-tick Pre body: ensures the thermal hook is installed, refreshes
     * candidates on topology generation changes, validates live streams, and
     * controls item/transported-stack processing countdowns.
     */
    public static void tickLevel(ServerLevel level) {
        if (level == null) {
            return;
        }
        RoomWorldManager manager = RoomWorldManager.get(level);
        AdapterState state = stateFor(level);
        if (manager.processHeatHook() != state.hook) {
            manager.setProcessHeatHook(state.hook);
        }
        long generation = manager.topologyGeneration();
        if (state.lastGeneration != generation) {
            state.lastGeneration = generation;
            clearGrantsAndTracks(state);
        }
        List<FanPortCandidate> candidates = candidatesFor(level, manager, state, generation);
        Map<BlockPos, LiveStream> liveByFan = validateAll(level, manager, candidates, generation);
        applyControl(level, state, candidates, liveByFan, generation);
    }

    public static void invalidateCandidates(ServerLevel level) {
        AdapterState state = STATES.get(level);
        if (state != null) {
            state.cachedCandidatesGeneration = Long.MIN_VALUE;
        }
    }

    public static void evictLevel(ServerLevel level) {
        STATES.remove(level);
    }

    /**
     * Called whenever a louver's {@code OPENING} changes across the
     * {@code 0 <-> >0} boundary (manual interaction or driver update). Finds
     * aligned fans along the louver's facing/opposite axis within a bounded
     * range, flips {@code blockInFrontChanged()} and rebuilds their
     * {@link AirCurrent} so closing a louver stops hot air immediately.
     */
    public static void onLouverOpeningChanged(
            Level level, BlockPos louverPos, BlockState state, int oldOpening, int newOpening) {
        if (level == null || level.isClientSide || !(level instanceof ServerLevel)) {
            return;
        }
        if (louverPos == null || state == null) {
            return;
        }
        if ((oldOpening <= 0) == (newOpening <= 0)) {
            return;
        }
        if (!state.hasProperty(ThermalLouverBlock.FACING)) {
            return;
        }
        Direction facing = state.getValue(ThermalLouverBlock.FACING);
        int range = Math.min(64, Math.max(24, maxFanRange()));
        for (Direction dir : new Direction[]{facing, facing.getOpposite()}) {
            for (int k = 1; k <= range; k++) {
                BlockPos pos = louverPos.relative(dir, k);
                if (!level.isLoaded(pos)) {
                    break;
                }
                if (level.getBlockEntity(pos) instanceof EncasedFanBlockEntity fan) {
                    fan.blockInFrontChanged();
                    AirCurrent airCurrent = fan.getAirCurrent();
                    if (airCurrent != null) {
                        airCurrent.rebuild();
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------------
    // State / candidate discovery
    // ------------------------------------------------------------------

    private static AdapterState stateFor(ServerLevel level) {
        synchronized (STATES) {
            AdapterState state = STATES.get(level);
            if (state == null) {
                state = new AdapterState(level);
                STATES.put(level, state);
            }
            return state;
        }
    }

    private static void clearGrantsAndTracks(AdapterState state) {
        state.itemGrants.clear();
        state.beltGrants.clear();
        state.itemTracks.clear();
        state.beltTracks.clear();
    }

    private static List<FanPortCandidate> candidatesFor(
            ServerLevel level, RoomWorldManager manager, AdapterState state, long generation) {
        if (state.cachedCandidatesGeneration == generation) {
            return state.cachedCandidates;
        }
        List<FanPortCandidate> fresh = discoverCandidates(level, manager);
        Map<String, FanPortCandidate> merged = new LinkedHashMap<>();
        // Retain candidates for currently suspended/frozen rooms so stale Create
        // air currents can still be clamped while the room is frozen.
        for (Map.Entry<String, FanPortCandidate> entry : state.knownCandidates.entrySet()) {
            FanPortCandidate old = entry.getValue();
            RoomWorldManager.RuntimeRoom room = manager.roomById(old.upstreamRoomId());
            boolean roomSuspended = room != null && (room.frozen || room.status != RoomStatus.CLOSED);
            boolean fanExists = level.isLoaded(old.fanPos())
                    && level.getBlockEntity(old.fanPos()) instanceof EncasedFanBlockEntity;
            if (roomSuspended && fanExists) {
                merged.put(entry.getKey(), old);
            }
        }
        for (FanPortCandidate candidate : fresh) {
            merged.put(candidate.key(), candidate);
        }
        state.knownCandidates.clear();
        state.knownCandidates.putAll(merged);
        List<FanPortCandidate> sorted = new ArrayList<>(merged.values());
        sorted.sort(CANDIDATE_ORDER);
        state.cachedCandidates = sorted;
        state.cachedCandidatesGeneration = generation;
        return sorted;
    }

    private static List<FanPortCandidate> discoverCandidates(ServerLevel level, RoomWorldManager manager) {
        int maxRange = maxFanRange();
        Map<String, FanPortCandidate> found = new LinkedHashMap<>();
        for (RoomWorldManager.RuntimeRoom room : manager.allRooms()) {
            if (room == null || room.roomId == null || room.status != RoomStatus.CLOSED
                    || room.frozen || room.scan == null || room.voxels == null || room.voxels.isEmpty()) {
                continue;
            }
            Set<VoxelPos> louverPorts = new HashSet<>();
            Set<VoxelPos> platePorts = new HashSet<>();
            for (VoxelPos voxel : room.voxels) {
                for (Direction6 dir : Direction6.values()) {
                    VoxelPos neighbour = voxel.offset(dir);
                    BlockPos neighbourPos = NeoForgeWorldView.toBlockPos(neighbour);
                    if (!level.isLoaded(neighbourPos)) {
                        continue;
                    }
                    BlockState state = level.getBlockState(neighbourPos);
                    if (state.getBlock() instanceof ThermalLouverBlock) {
                        louverPorts.add(neighbour);
                    } else if (state.getBlock() instanceof ConductivePlateBlock) {
                        platePorts.add(neighbour);
                    }
                    // A flush full-block fan can occupy the cell next to a louver.
                    Direction axis = Direction.fromDelta(dir.dx(), dir.dy(), dir.dz());
                    for (int distance = 2; distance <= 3; distance++) {
                        BlockPos probe = neighbourPos.relative(axis, distance - 1);
                        if (!level.isLoaded(probe)) {
                            break;
                        }
                        BlockState probeState = level.getBlockState(probe);
                        if (probeState.getBlock() instanceof ThermalLouverBlock
                                && probeState.getValue(ThermalLouverBlock.FACING).getAxis()
                                == axis.getAxis()) {
                            louverPorts.add(NeoForgeWorldView.toVoxelPos(probe));
                        }
                    }
                }
            }
            List<VoxelPos> louverList = new ArrayList<>(louverPorts);
            louverList.sort(VoxelPos::compareTo);
            for (VoxelPos portVoxel : louverList) {
                addLouverCandidates(level, room, portVoxel, maxRange, found);
            }
            List<VoxelPos> plateList = new ArrayList<>(platePorts);
            plateList.sort(VoxelPos::compareTo);
            for (VoxelPos plateVoxel : plateList) {
                addPlateCandidates(level, room, plateVoxel, maxRange, found);
            }
        }
        return new ArrayList<>(found.values());
    }

    private static void addLouverCandidates(
            ServerLevel level,
            RoomWorldManager.RuntimeRoom room,
            VoxelPos portVoxel,
            int maxRange,
            Map<String, FanPortCandidate> found) {
        BlockPos louverPos = NeoForgeWorldView.toBlockPos(portVoxel);
        BlockState state = level.getBlockState(louverPos);
        if (!(state.getBlock() instanceof ThermalLouverBlock)) {
            return;
        }
        Direction facing = state.getValue(ThermalLouverBlock.FACING);
        for (Direction flowDir : new Direction[]{facing, facing.getOpposite()}) {
            for (int k = 1; k <= maxRange; k++) {
                BlockPos fanPos = louverPos.relative(flowDir.getOpposite(), k);
                if (!level.isLoaded(fanPos)) {
                    break;
                }
                if (level.getBlockEntity(fanPos) instanceof EncasedFanBlockEntity) {
                    FanPortCandidate candidate = new FanPortCandidate(
                            fanPos, flowDir, louverPos, PortKind.LOUVER, k, room.roomId, null);
                    found.putIfAbsent(candidate.key(), candidate);
                }
            }
        }
    }

    private static void addPlateCandidates(
            ServerLevel level,
            RoomWorldManager.RuntimeRoom room,
            VoxelPos plateVoxel,
            int maxRange,
            Map<String, FanPortCandidate> found) {
        BlockPos platePos = NeoForgeWorldView.toBlockPos(plateVoxel);
        for (Direction outward : Direction.values()) {
            BlockPos airCell = platePos.relative(outward);
            if (!level.isLoaded(airCell)) {
                continue;
            }
            BlockState airState = level.getBlockState(airCell);
            if (!isPassableAirCell(level, airCell, airState)) {
                continue;
            }
            for (Direction flowDir : Direction.values()) {
                for (int k = 1; k <= maxRange; k++) {
                    BlockPos fanPos = airCell.relative(flowDir.getOpposite(), k);
                    if (!level.isLoaded(fanPos)) {
                        break;
                    }
                    if (level.getBlockEntity(fanPos) instanceof EncasedFanBlockEntity) {
                        FanPortCandidate candidate = new FanPortCandidate(
                                fanPos, flowDir, platePos, PortKind.PLATE, k, room.roomId, airCell);
                        found.putIfAbsent(candidate.key(), candidate);
                    }
                }
            }
        }
    }

    private static int maxFanRange() {
        try {
            int push = AllConfigs.server().kinetics.fanPushDistance.get();
            int pull = AllConfigs.server().kinetics.fanPullDistance.get();
            return Math.max(3, Math.min(64, Math.max(push, pull)));
        } catch (Throwable ignored) {
            return DEFAULT_MAX_FAN_RANGE;
        }
    }

    // ------------------------------------------------------------------
    // Live stream validation
    // ------------------------------------------------------------------

    private static Map<BlockPos, LiveStream> validateAll(
            ServerLevel level, RoomWorldManager manager,
            List<FanPortCandidate> candidates, long generation) {
        Map<BlockPos, LiveStream> liveByFan = new HashMap<>();
        for (FanPortCandidate candidate : candidates) {
            LiveStream live = validateCandidate(level, manager, candidate, generation);
            if (live != null && !liveByFan.containsKey(candidate.fanPos())) {
                liveByFan.put(candidate.fanPos(), live);
            }
        }
        return liveByFan;
    }

    private static LiveStream validateCandidate(
            ServerLevel level, RoomWorldManager manager, FanPortCandidate candidate, long generation) {
        EncasedFanBlockEntity fan = loadedFan(level, candidate.fanPos());
        if (fan == null) {
            return null;
        }
        float speed = fan.getSpeed();
        if (!Float.isFinite(speed) || Math.abs(speed) <= 1e-3f) {
            return null;
        }
        AirCurrent airCurrent = fan.getAirCurrent();
        if (airCurrent == null || airCurrent.direction != candidate.direction()
                || !airCurrent.pushing || !(airCurrent.maxDistance > 0.0f)) {
            return null;
        }
        if (!portPassesFlow(level, candidate, airCurrent)) {
            return null;
        }
        RoomWorldManager.RuntimeRoom room = manager.roomById(candidate.upstreamRoomId());
        if (room == null || room.status != RoomStatus.CLOSED || room.frozen || room.scan == null) {
            return null;
        }
        double tempC = room.lastTempC;
        FanProcessingType expected = HotAirFanProcessingType.typeForTemp(tempC);
        if (expected == null) {
            return null;
        }
        float probeDepth = candidate.portOffset() - 0.5f;
        FanProcessingType segmentType = airCurrent.getTypeAt(probeDepth);
        if (segmentType != expected) {
            // Refresh segments when room band or port state changed since last rebuild.
            airCurrent.rebuild();
            if (airCurrent.direction != candidate.direction() || !airCurrent.pushing) {
                return null;
            }
            if (!portPassesFlow(level, candidate, airCurrent)) {
                return null;
            }
            segmentType = airCurrent.getTypeAt(probeDepth);
            if (segmentType != expected) {
                return null;
            }
        }
        double multiplier = HotAirFanProcessingType.speedMultiplier(expected, tempC);
        if (!(multiplier > 0.0) || !Double.isFinite(multiplier)) {
            return null;
        }
        return new LiveStream(
                candidate, fan, airCurrent, room.roomId, expected, tempC, multiplier, generation);
    }

    private static boolean portPassesFlow(
            ServerLevel level, FanPortCandidate candidate, AirCurrent airCurrent) {
        if (!(airCurrent.maxDistance + 1e-4f >= candidate.portOffset())) {
            return false;
        }
        if (!level.isLoaded(candidate.portPos())) {
            return false;
        }
        if (candidate.kind() == PortKind.LOUVER) {
            BlockState portState = level.getBlockState(candidate.portPos());
            if (!(portState.getBlock() instanceof ThermalLouverBlock)) {
                return false;
            }
            if (portState.getValue(ThermalLouverBlock.OPENING) <= 0) {
                return false;
            }
            return portState.getValue(ThermalLouverBlock.FACING).getAxis()
                    == candidate.direction().getAxis();
        }
        if (!(level.getBlockState(candidate.portPos()).getBlock() instanceof ConductivePlateBlock)) {
            return false;
        }
        BlockPos airCell = candidate.portAirCell();
        if (airCell == null || !level.isLoaded(airCell)) {
            return false;
        }
        return isPassableAirCell(level, airCell, level.getBlockState(airCell));
    }

    // ------------------------------------------------------------------
    // Per-tick processing control
    // ------------------------------------------------------------------

    private static void applyControl(
            ServerLevel level,
            AdapterState state,
            List<FanPortCandidate> candidates,
            Map<BlockPos, LiveStream> liveByFan,
            long generation) {
        int range = maxFanRange();
        Set<UUID> seenItems = new HashSet<>();
        IdentityHashMap<TransportedItemStack, Boolean> seenBelts = new IdentityHashMap<>();
        for (FanPortCandidate candidate : candidates) {
            EncasedFanBlockEntity fan = loadedFan(level, candidate.fanPos());
            if (fan == null) {
                continue;
            }
            AABB search = extendedSearchBounds(candidate.fanPos(), candidate.direction(), range);
            List<ItemEntity> items = new ArrayList<>(level.getEntitiesOfClass(ItemEntity.class, search));
            items.sort(Comparator.comparingLong((ItemEntity e) -> e.getUUID().getMostSignificantBits())
                    .thenComparingLong(e -> e.getUUID().getLeastSignificantBits()));
            for (ItemEntity item : items) {
                if (item == null || !item.isAlive() || item.isRemoved()) {
                    continue;
                }
                if (!seenItems.add(item.getUUID())) {
                    continue;
                }
                manageItem(level, state, item, liveByFan, generation);
            }
            AirCurrent airCurrent = fan.getAirCurrent();
            if (airCurrent == null) {
                continue;
            }
            for (Pair<TransportedItemStackHandlerBehaviour, FanProcessingType> pair
                    : affectedHandlers(level, fan, airCurrent)) {
                if (pair == null) {
                    continue;
                }
                TransportedItemStackHandlerBehaviour handler = pair.getLeft();
                if (handler == null) {
                    continue;
                }
                FanProcessingType handlerType = pair.getRight();
                handler.handleProcessingOnAllItems(ts -> {
                    if (ts == null || ts.stack == null || ts.stack.isEmpty()) {
                        return TransportedResult.doNothing();
                    }
                    if (seenBelts.containsKey(ts)) {
                        return TransportedResult.doNothing();
                    }
                    seenBelts.put(ts, Boolean.TRUE);
                    manageBelt(level, state, ts, handlerType, liveByFan, generation);
                    return TransportedResult.doNothing();
                });
            }
        }
        // Tracked items outside current candidate search boxes: freeze/preserve or drop.
        for (Iterator<Map.Entry<UUID, TrackedItem>> it = state.itemTracks.entrySet().iterator();
                it.hasNext();) {
            Map.Entry<UUID, TrackedItem> entry = it.next();
            if (seenItems.contains(entry.getKey())) {
                entry.getValue().missingTicks = 0;
                continue;
            }
            TrackedItem tracked = entry.getValue();
            ItemEntity item = tracked.entity.get();
            if (item == null || !item.isAlive() || item.isRemoved()) {
                it.remove();
                continue;
            }
            FanProcessingType itemType = itemTypedHotType(item);
            if (itemType == null || itemType != tracked.type
                    || !itemType.canProcess(item.getItem(), level)) {
                it.remove();
                continue;
            }
            writeItemTime(item, frozenVisible(tracked.remaining));
            tracked.missingTicks++;
            if (tracked.missingTicks > TRACK_RETENTION_TICKS) {
                it.remove();
            }
        }
        // Tracked transported stacks not seen in any current affected handler.
        for (Iterator<Map.Entry<TransportedItemStack, TrackedBelt>> it = state.beltTracks.entrySet().iterator();
                it.hasNext();) {
            Map.Entry<TransportedItemStack, TrackedBelt> entry = it.next();
            TransportedItemStack stack = entry.getKey();
            TrackedBelt tracked = entry.getValue();
            if (seenBelts.containsKey(stack)) {
                tracked.missingTicks = 0;
                continue;
            }
            if (stack.processedBy == null || !HotAirFanProcessingType.isHotAirType(stack.processedBy)
                    || stack.processedBy != tracked.type || !tracked.type.canProcess(stack.stack, level)) {
                it.remove();
                continue;
            }
            stack.processingTime = frozenVisible(tracked.remaining);
            tracked.missingTicks++;
            if (tracked.missingTicks > TRACK_RETENTION_TICKS) {
                it.remove();
            }
        }
    }

    private static void manageItem(
            ServerLevel level,
            AdapterState state,
            ItemEntity item,
            Map<BlockPos, LiveStream> liveByFan,
            long generation) {
        UUID uuid = item.getUUID();
        FanProcessingType itemType = itemTypedHotType(item);
        if (itemType == null || !itemType.canProcess(item.getItem(), level)) {
            state.itemTracks.remove(uuid);
            return;
        }
        TrackedItem tracked = state.itemTracks.get(uuid);
        int currentTime = itemProcessingTime(item);
        if (tracked == null || tracked.type != itemType) {
            tracked = new TrackedItem(item, currentTime > 0 ? currentTime : 1.0, itemType);
            state.itemTracks.put(uuid, tracked);
        } else {
            tracked.entity = new WeakReference<>(item);
        }
        Grant grant = state.itemGrants.get(uuid);
        double decay = 0.0;
        if (grant != null && grant.fraction() > 0.0 && grant.type() == itemType
                && grant.generation() == generation && grant.fanPos() != null) {
            LiveStream live = liveByFan.get(grant.fanPos());
            if (live != null && live.bandType() == itemType && live.generation() == generation
                    && live.roomId().equals(grant.roomId())) {
                AirCurrent airCurrent = live.airCurrent();
                if (airCurrent != null && !isEmptyBounds(airCurrent.bounds)
                        && airCurrent.bounds.contains(item.position())) {
                    double depth = depth(item.position(), live.candidate().fanPos(),
                            live.candidate().direction());
                    if (airCurrent.getTypeAt((float) depth) == itemType) {
                        double mult = HotAirFanProcessingType.speedMultiplier(itemType, live.tempC());
                        if (mult > 0.0 && Double.isFinite(mult)) {
                            decay = mult * grant.fraction();
                        }
                    }
                }
            }
        }
        if (decay > 0.0) {
            tracked.remaining -= decay;
            if (tracked.remaining <= 0.0) {
                // Let Create's native decrement reach 0 and run process() this tick.
                writeItemTime(item, 1);
            } else {
                writeItemTime(item, Math.max(2, (int) Math.ceil(tracked.remaining) + 1));
            }
        } else {
            writeItemTime(item, frozenVisible(tracked.remaining));
        }
    }

    private static void manageBelt(
            ServerLevel level,
            AdapterState state,
            TransportedItemStack stack,
            FanProcessingType handlerType,
            Map<BlockPos, LiveStream> liveByFan,
            long generation) {
        FanProcessingType type = stack.processedBy;
        if (!HotAirFanProcessingType.isHotAirType(type) || !type.canProcess(stack.stack, level)) {
            state.beltTracks.remove(stack);
            state.beltGrants.remove(stack);
            return;
        }
        TrackedBelt tracked = state.beltTracks.get(stack);
        int currentTime = stack.processingTime;
        if (tracked == null || tracked.type != type) {
            tracked = new TrackedBelt(currentTime > 0 ? currentTime : 1.0, type);
            state.beltTracks.put(stack, tracked);
        }
        Grant grant = state.beltGrants.get(stack);
        double decay = 0.0;
        if (grant != null && grant.fraction() > 0.0 && grant.type() == type
                && grant.generation() == generation && handlerType == type
                && grant.fanPos() != null) {
            LiveStream live = liveByFan.get(grant.fanPos());
            if (live != null && live.bandType() == type && live.generation() == generation
                    && live.roomId().equals(grant.roomId())) {
                double mult = HotAirFanProcessingType.speedMultiplier(type, live.tempC());
                if (mult > 0.0 && Double.isFinite(mult)) {
                    decay = mult * grant.fraction();
                }
            }
        }
        if (decay > 0.0) {
            tracked.remaining -= decay;
            if (tracked.remaining <= 0.0) {
                // Create's belt applyProcessing decrements in place and calls process()
                // when the pre-decrement value was <= 0; 0 triggers process this tick.
                stack.processingTime = 0;
            } else {
                stack.processingTime = Math.max(2, (int) Math.ceil(tracked.remaining) + 1);
            }
        } else {
            stack.processingTime = frozenVisible(tracked.remaining);
        }
    }

    // ------------------------------------------------------------------
    // Heat proposal / commit hook
    // ------------------------------------------------------------------

    private static void proposeProcessHeat(
            ServerLevel level,
            AdapterState state,
            RoomWorldManager.ProcessHeatCollector collector,
            double dt) {
        if (!(dt > 0.0) || !Double.isFinite(dt)) {
            return;
        }
        RoomWorldManager manager = RoomWorldManager.get(level);
        long generation = manager.topologyGeneration();
        List<FanPortCandidate> candidates = candidatesFor(level, manager, state, generation);
        Map<BlockPos, LiveStream> liveByFan = validateAll(level, manager, candidates, generation);
        List<LiveStream> streams = new ArrayList<>(liveByFan.values());
        streams.sort(Comparator
                .comparingLong((LiveStream s) -> s.candidate().fanPos().asLong())
                .thenComparingInt(s -> s.candidate().direction().ordinal())
                .thenComparingLong(s -> s.candidate().portPos().asLong()));

        Set<UUID> claimedItems = new HashSet<>();
        IdentityHashMap<TransportedItemStack, Boolean> claimedBelts = new IdentityHashMap<>();
        for (LiveStream stream : streams) {
            FanProcessingType bandType = stream.bandType();
            double mult = HotAirFanProcessingType.speedMultiplier(bandType, stream.tempC());
            if (!(mult > 0.0) || !Double.isFinite(mult)) {
                continue;
            }
            double basePower = HotAirFanProcessingType.basePowerU(manager.params(), bandType);
            if (!(basePower > 0.0) || !Double.isFinite(basePower)) {
                continue;
            }
            double proposalU = basePower * mult * dt;
            if (!(proposalU > 0.0) || !Double.isFinite(proposalU)) {
                continue;
            }
            double floorC = HotAirFanProcessingType.floorTempC(bandType);
            EncasedFanBlockEntity fan = stream.fan();
            AirCurrent airCurrent = stream.airCurrent();
            if (fan == null || airCurrent == null) {
                continue;
            }
            if (!isEmptyBounds(airCurrent.bounds)) {
                List<ItemEntity> items = new ArrayList<>(
                        level.getEntitiesOfClass(ItemEntity.class, airCurrent.bounds));
                items.sort(Comparator.comparing(e -> e.getUUID().toString()));
                for (ItemEntity item : items) {
                    if (item == null || !item.isAlive() || item.isRemoved()) {
                        continue;
                    }
                    FanProcessingType itemType = itemTypedHotType(item);
                    if (itemType != bandType || !bandType.canProcess(item.getItem(), level)) {
                        continue;
                    }
                    if (!claimedItems.add(item.getUUID())) {
                        continue;
                    }
                    double depth = depth(item.position(), stream.candidate().fanPos(),
                            stream.candidate().direction());
                    if (airCurrent.getTypeAt((float) depth) != bandType) {
                        claimedItems.remove(item.getUUID());
                        continue;
                    }
                    collector.addProposal(stream.roomId(), proposalU, floorC,
                            new ProposalToken(item.getUUID(), null, bandType,
                                    stream.roomId(), stream.candidate().fanPos()));
                }
            }
            for (Pair<TransportedItemStackHandlerBehaviour, FanProcessingType> pair
                    : affectedHandlers(level, fan, airCurrent)) {
                if (pair == null || pair.getRight() != bandType) {
                    continue;
                }
                TransportedItemStackHandlerBehaviour handler = pair.getLeft();
                if (handler == null) {
                    continue;
                }
                List<TransportedItemStack> stacks = new ArrayList<>();
                handler.handleProcessingOnAllItems(ts -> {
                    if (ts != null) {
                        stacks.add(ts);
                    }
                    return TransportedResult.doNothing();
                });
                for (TransportedItemStack stack : stacks) {
                    if (stack.processedBy != bandType || !bandType.canProcess(stack.stack, level)) {
                        continue;
                    }
                    if (claimedBelts.putIfAbsent(stack, Boolean.TRUE) != null) {
                        continue;
                    }
                    collector.addProposal(stream.roomId(), proposalU, floorC,
                            new ProposalToken(null, stack, bandType,
                                    stream.roomId(), stream.candidate().fanPos()));
                }
            }
        }
    }

    private static void commitAccepted(
            ServerLevel level, AdapterState state, List<AcceptedProcessHeat> accepted) {
        RoomWorldManager manager = RoomWorldManager.get(level);
        long generation = manager.topologyGeneration();
        if (state.lastGeneration != generation) {
            state.lastGeneration = generation;
            state.itemTracks.clear();
            state.beltTracks.clear();
        }
        state.itemGrants.clear();
        state.beltGrants.clear();
        if (accepted == null || accepted.isEmpty()) {
            return;
        }
        for (AcceptedProcessHeat acceptedHeat : accepted) {
            if (acceptedHeat == null || !(acceptedHeat.proposedU() > 0.0)
                    || !(acceptedHeat.acceptedU() > 0.0)) {
                continue;
            }
            if (!(acceptedHeat.token() instanceof ProposalToken token)) {
                continue;
            }
            double fraction = acceptedHeat.acceptedU() / acceptedHeat.proposedU();
            if (!(fraction > 0.0) || !Double.isFinite(fraction)) {
                continue;
            }
            fraction = Math.min(1.0, fraction);
            Grant grant = new Grant(token.fanPos(), token.roomId(), token.type(),
                    fraction, generation);
            if (token.itemId() != null) {
                state.itemGrants.put(token.itemId(), grant);
            } else if (token.beltStack() != null) {
                state.beltGrants.put(token.beltStack(), grant);
            }
        }
    }

    // ------------------------------------------------------------------
    // AirCurrent / target helpers
    // ------------------------------------------------------------------

    @SuppressWarnings("unchecked")
    private static List<Pair<TransportedItemStackHandlerBehaviour, FanProcessingType>> affectedHandlers(
            ServerLevel level, EncasedFanBlockEntity fan, AirCurrent airCurrent) {
        if (AFFECTED_HANDLERS_FIELD != null) {
            try {
                Object value = AFFECTED_HANDLERS_FIELD.get(airCurrent);
                if (value instanceof List<?> list) {
                    return (List<Pair<TransportedItemStackHandlerBehaviour, FanProcessingType>>) list;
                }
            } catch (Throwable ignored) {
                // Fall through to bounded local scan below.
            }
        }
        return scanAffectedHandlers(level, fan, airCurrent);
    }

    private static List<Pair<TransportedItemStackHandlerBehaviour, FanProcessingType>> scanAffectedHandlers(
            ServerLevel level, EncasedFanBlockEntity fan, AirCurrent airCurrent) {
        List<Pair<TransportedItemStackHandlerBehaviour, FanProcessingType>> out = new ArrayList<>();
        Direction direction = airCurrent.direction;
        if (direction == null || !(airCurrent.maxDistance > 0.0f)) {
            return out;
        }
        BlockPos fanPos = fan.getAirCurrentPos();
        int limit = (int) Math.ceil(airCurrent.maxDistance);
        for (int i = 1; i <= limit; i++) {
            FanProcessingType segmentType = airCurrent.getTypeAt(i - 1);
            int belowMax = direction.getAxis().isVertical() ? 1 : 2;
            for (int below = 0; below < belowMax; below++) {
                BlockPos handlerPos = fanPos.relative(direction, i).below(below);
                if (!level.isLoaded(handlerPos)) {
                    continue;
                }
                TransportedItemStackHandlerBehaviour handler = BlockEntityBehaviour.get(
                        level, handlerPos, TransportedItemStackHandlerBehaviour.TYPE);
                if (handler == null) {
                    continue;
                }
                FanProcessingType type = FanProcessingType.getAt(level, handlerPos);
                if (type == null) {
                    type = segmentType;
                }
                out.add(Pair.of(handler, type));
            }
        }
        return out;
    }

    private static EncasedFanBlockEntity loadedFan(ServerLevel level, BlockPos fanPos) {
        if (fanPos == null || !level.isLoaded(fanPos)) {
            return null;
        }
        BlockEntity be = level.getBlockEntity(fanPos);
        if (be instanceof EncasedFanBlockEntity fan && !fan.isRemoved()) {
            return fan;
        }
        return null;
    }

    private static AABB extendedSearchBounds(BlockPos fanPos, Direction direction, int range) {
        BlockPos first = fanPos.relative(direction);
        AABB box = new AABB(first);
        double distance = Math.max(0, range - 1);
        Vec3 expand = Vec3.atLowerCornerOf(direction.getNormal()).scale(distance);
        return box.expandTowards(expand);
    }

    private static boolean isEmptyBounds(AABB bounds) {
        return bounds == null || (bounds.getXsize() <= 0.0 && bounds.getYsize() <= 0.0
                && bounds.getZsize() <= 0.0);
    }

    private static boolean isPassableAirCell(ServerLevel level, BlockPos pos, BlockState state) {
        if (state.isAir()) {
            return true;
        }
        return state.getCollisionShape(level, pos).isEmpty();
    }

    private static double depth(Vec3 entityPos, BlockPos fanPos, Direction direction) {
        Direction.Axis axis = direction.getAxis();
        double coord = switch (axis) {
            case X -> entityPos.x;
            case Y -> entityPos.y;
            case Z -> entityPos.z;
        };
        double reference = fanPos.get(axis)
                + (direction.getAxisDirection() == Direction.AxisDirection.POSITIVE ? 1.0 : 0.0);
        return Math.abs(coord - reference);
    }

    private static FanProcessingType itemTypedHotType(ItemEntity item) {
        if (item == null) {
            return null;
        }
        CompoundTag persistent = item.getPersistentData();
        if (!persistent.contains("CreateData")) {
            return null;
        }
        CompoundTag createData = persistent.getCompound("CreateData");
        if (!createData.contains("Processing")) {
            return null;
        }
        CompoundTag processing = createData.getCompound("Processing");
        if (!processing.contains("Type")) {
            return null;
        }
        return HotAirFanProcessingType.typeForNbtId(processing.getString("Type"));
    }

    private static int itemProcessingTime(ItemEntity item) {
        CompoundTag persistent = item.getPersistentData();
        if (!persistent.contains("CreateData")) {
            return -1;
        }
        CompoundTag createData = persistent.getCompound("CreateData");
        if (!createData.contains("Processing")) {
            return -1;
        }
        return createData.getCompound("Processing").getInt("Time");
    }

    private static void writeItemTime(ItemEntity item, int value) {
        CompoundTag persistent = item.getPersistentData();
        CompoundTag createData = persistent.contains("CreateData")
                ? persistent.getCompound("CreateData") : new CompoundTag();
        CompoundTag processing = createData.contains("Processing")
                ? createData.getCompound("Processing") : new CompoundTag();
        processing.putInt("Time", value);
        createData.put("Processing", processing);
        persistent.put("CreateData", createData);
    }

    private static int frozenVisible(double remaining) {
        int base = (int) Math.ceil(Math.max(0.0, remaining)) + 1;
        return Math.max(FREEZE_VISIBLE_MIN, base);
    }
}
