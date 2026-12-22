package com.spaceindustry.neoforge.network;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Lightweight client-side cache of the latest synced room and steam-loop
 * snapshots (design §6.1). Also read by component block entity goggle
 * tooltips when {@code level.isClientSide} so hovering any Phase-1 component
 * shows live {@code T}, {@code P_high}, {@code P_low}, {@code ΔP}, water /
 * condensate levels, {@code SU}/{@code RPM}, setpoint and warnings (Task 7
 * carry-over M1).
 *
 * <p>This class intentionally references only common Minecraft types (no
 * {@code net.minecraft.client.*}, no Flywheel imports), so block entities can
 * call its query methods without dragging client-only classes onto a
 * dedicated server. Mutations happen on the client thread via
 * {@code IPayloadContext.enqueueWork} or directly in server-side GameTests.</p>
 */
public final class ClientVisualSyncHandler {
    private static final Map<ResourceKey<Level>, ConcurrentHashMap<String, RoomSnapshot>> ROOMS =
            new ConcurrentHashMap<>();
    private static final Map<ResourceKey<Level>, ConcurrentHashMap<String, LoopSnapshot>> LOOPS =
            new ConcurrentHashMap<>();
    private static final Map<ResourceKey<Level>, ConcurrentHashMap<BlockPos, String>> PORT_TO_LOOP =
            new ConcurrentHashMap<>();
    /** Maximum distance (blocks) from a room bounding box to still resolve as that room. */
    private static final double ROOM_MATCH_TOLERANCE = 1.0;

    private ClientVisualSyncHandler() {
    }

    public record RoomSnapshot(
            String roomId,
            BlockPos anchor,
            int minX,
            int minY,
            int minZ,
            int maxX,
            int maxY,
            int maxZ,
            double tempC,
            double prevTempC,
            String status,
            boolean frozen,
            boolean heatStress
    ) {
        public RoomSnapshot {
            roomId = roomId == null ? "" : roomId;
            anchor = anchor == null ? BlockPos.ZERO : anchor;
            status = status == null ? "" : status;
        }

        public double distanceSquaredTo(BlockPos pos) {
            double dx = 0.0;
            if (pos.getX() < minX) {
                dx = minX - pos.getX();
            } else if (pos.getX() > maxX) {
                dx = pos.getX() - maxX;
            }
            double dy = 0.0;
            if (pos.getY() < minY) {
                dy = minY - pos.getY();
            } else if (pos.getY() > maxY) {
                dy = pos.getY() - maxY;
            }
            double dz = 0.0;
            if (pos.getZ() < minZ) {
                dz = minZ - pos.getZ();
            } else if (pos.getZ() > maxZ) {
                dz = pos.getZ() - maxZ;
            }
            return dx * dx + dy * dy + dz * dz;
        }
    }

    public record LoopSnapshot(
            String loopId,
            List<BlockPos> portCells,
            double pHighKpa,
            double pLowKpa,
            double deltaPKpa,
            double rpm,
            double suOutput,
            double baseCapacity,
            double waterKg,
            double condKg,
            int waterMb,
            int waterCapMb,
            double condCapKg,
            double reliefSetpointKpa,
            double hotRoomTempC,
            double coldRoomTempC,
            String regime,
            boolean dryBurn,
            boolean reliefActive,
            boolean surging,
            boolean heatStress,
            boolean frozen
    ) {
        public LoopSnapshot {
            loopId = loopId == null ? "" : loopId;
            portCells = portCells == null ? List.of() : List.copyOf(portCells);
            regime = regime == null ? "" : regime;
        }
    }

    public static void applyRoom(ResourceKey<Level> dimension, RoomVisualSyncPayload payload) {
        if (dimension == null || payload == null) {
            return;
        }
        RoomSnapshot snapshot = new RoomSnapshot(
                payload.roomId(), payload.anchor(),
                payload.minX(), payload.minY(), payload.minZ(),
                payload.maxX(), payload.maxY(), payload.maxZ(),
                payload.tempC(), payload.prevTempC(), payload.status(),
                payload.frozen(), payload.heatStress());
        ROOMS.computeIfAbsent(dimension, k -> new ConcurrentHashMap<>()).put(snapshot.roomId(), snapshot);
    }

    public static void applyLoop(ResourceKey<Level> dimension, SteamLoopVisualSyncPayload payload) {
        if (dimension == null || payload == null) {
            return;
        }
        LoopSnapshot snapshot = new LoopSnapshot(
                payload.loopId(), payload.portCells(),
                payload.pHighKpa(), payload.pLowKpa(), payload.deltaPKpa(),
                payload.rpm(), payload.suOutput(), payload.baseCapacity(),
                payload.waterKg(), payload.condKg(),
                payload.waterMb(), payload.waterCapMb(), payload.condCapKg(),
                payload.reliefSetpointKpa(), payload.hotRoomTempC(), payload.coldRoomTempC(),
                payload.regime(),
                payload.dryBurn(), payload.reliefActive(), payload.surging(),
                payload.heatStress(), payload.frozen());
        ConcurrentHashMap<String, LoopSnapshot> loops =
                LOOPS.computeIfAbsent(dimension, k -> new ConcurrentHashMap<>());
        loops.put(snapshot.loopId(), snapshot);
        ConcurrentHashMap<BlockPos, String> ports =
                PORT_TO_LOOP.computeIfAbsent(dimension, k -> new ConcurrentHashMap<>());
        // Drop stale port mappings belonging to this loop before re-registering.
        List<BlockPos> stalePorts = new ArrayList<>();
        for (Map.Entry<BlockPos, String> entry : ports.entrySet()) {
            if (snapshot.loopId().equals(entry.getValue())) {
                stalePorts.add(entry.getKey());
            }
        }
        for (BlockPos stale : stalePorts) {
            ports.remove(stale, snapshot.loopId());
        }
        for (BlockPos port : snapshot.portCells()) {
            ports.put(port.immutable(), snapshot.loopId());
        }
    }

    /**
     * Resolves the room snapshot whose bounding box contains {@code pos}, or the
     * nearest room within a 1-block wall-component tolerance. Ties break on
     * roomId for deterministic goggle output.
     */
    public static RoomSnapshot roomAt(ResourceKey<Level> dimension, BlockPos pos) {
        if (dimension == null || pos == null) {
            return null;
        }
        Map<String, RoomSnapshot> rooms = ROOMS.get(dimension);
        if (rooms == null || rooms.isEmpty()) {
            return null;
        }
        double toleranceSq = ROOM_MATCH_TOLERANCE * ROOM_MATCH_TOLERANCE;
        RoomSnapshot best = null;
        double bestDist = Double.POSITIVE_INFINITY;
        for (RoomSnapshot snapshot : rooms.values()) {
            double dist = snapshot.distanceSquaredTo(pos);
            if (dist > toleranceSq) {
                continue;
            }
            if (dist < bestDist || (dist == bestDist && best != null
                    && snapshot.roomId().compareTo(best.roomId()) < 0)) {
                best = snapshot;
                bestDist = dist;
            }
        }
        return best;
    }

    public static double roomTempC(ResourceKey<Level> dimension, BlockPos pos, double fallbackC) {
        RoomSnapshot snapshot = roomAt(dimension, pos);
        return snapshot != null ? snapshot.tempC() : fallbackC;
    }

    public static LoopSnapshot loopAtPort(ResourceKey<Level> dimension, BlockPos pos) {
        if (dimension == null || pos == null) {
            return null;
        }
        Map<BlockPos, String> ports = PORT_TO_LOOP.get(dimension);
        if (ports == null) {
            return null;
        }
        String loopId = ports.get(pos);
        if (loopId == null) {
            return null;
        }
        Map<String, LoopSnapshot> loops = LOOPS.get(dimension);
        return loops == null ? null : loops.get(loopId);
    }

    /**
     * Resolves a loop touching {@code pos} or any of its six face neighbours
     * (used by the wall thermometer's optional dP needle / goggle line).
     */
    public static LoopSnapshot adjacentLoop(ResourceKey<Level> dimension, BlockPos pos) {
        if (dimension == null || pos == null) {
            return null;
        }
        LoopSnapshot direct = loopAtPort(dimension, pos);
        if (direct != null) {
            return direct;
        }
        for (Direction direction : Direction.values()) {
            LoopSnapshot neighbour = loopAtPort(dimension, pos.relative(direction));
            if (neighbour != null) {
                return neighbour;
            }
        }
        return null;
    }

    public static LoopSnapshot loopById(ResourceKey<Level> dimension, String loopId) {
        if (dimension == null || loopId == null) {
            return null;
        }
        Map<String, LoopSnapshot> loops = LOOPS.get(dimension);
        return loops == null ? null : loops.get(loopId);
    }

    public static Collection<RoomSnapshot> rooms(ResourceKey<Level> dimension) {
        if (dimension == null) {
            return List.of();
        }
        Map<String, RoomSnapshot> rooms = ROOMS.get(dimension);
        return rooms == null ? List.of() : new ArrayList<>(rooms.values());
    }

    public static Collection<LoopSnapshot> loops(ResourceKey<Level> dimension) {
        if (dimension == null) {
            return List.of();
        }
        Map<String, LoopSnapshot> loops = LOOPS.get(dimension);
        return loops == null ? List.of() : new ArrayList<>(loops.values());
    }

    public static void clearDimension(ResourceKey<Level> dimension) {
        if (dimension == null) {
            return;
        }
        ROOMS.remove(dimension);
        LOOPS.remove(dimension);
        PORT_TO_LOOP.remove(dimension);
    }

    public static void clearAll() {
        ROOMS.clear();
        LOOPS.clear();
        PORT_TO_LOOP.clear();
    }
}
