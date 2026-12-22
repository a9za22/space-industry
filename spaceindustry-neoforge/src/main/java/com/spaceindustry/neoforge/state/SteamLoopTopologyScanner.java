package com.spaceindustry.neoforge.state;

import com.spaceindustry.core.config.SimParams;
import com.spaceindustry.core.spatial.RoomScanner;
import com.spaceindustry.core.spatial.RoomStatus;
import com.spaceindustry.core.spatial.ScannedRoom;
import com.spaceindustry.core.world.Direction6;
import com.spaceindustry.core.world.VoxelPos;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Derives deterministic steam-loop topology descriptors from a scanned room
 * network.
 *
 * <p>M3: steam components are grouped by <strong>physical adjacency</strong>
 * (face-adjacent steam-component blocks: evaporator casings, steam pistons,
 * pressure relief valves and condenser banks). Thermal room links
 * (grille/louver/duct/open door) are deliberately ignored for loop grouping so
 * two independent steam loops that merely share a room or are connected only
 * through a thermal louver stay distinct loops. Rooms only contribute chamber
 * cells for the components physically belonging to the loop: every component
 * cell is owned by at most one CLOSED room (interior or single-owner boundary)
 * and the loop chamber cells are the union of those owning rooms' voxels.</p>
 *
 * <p><strong>Connectivity contract (M3):</strong> components only form one
 * loop when they are reachable through face-adjacent steam components. A
 * single room that contains an evaporator and a condenser with an air gap
 * between them (no contiguous component chain) yields <em>two half-loops</em>:
 * the evaporator/piston/relief-valve half runs with {@code openExhaust = true}
 * and no condenser, while the condenser-only half is an orphan with no
 * evaporator. There is no implicit teleport bridge across air or rooms;
 * bridging non-adjacent components requires a future steam pipe/adjacency
 * source (Task 8/13).</p>
 *
 * <p>Loop IDs are deterministic hashes of the component topology so an
 * unchanged rescan round-trips to identical descriptors and never bumps
 * generation.</p>
 */
public final class SteamLoopTopologyScanner {

    /**
     * One scanned loop candidate. {@code hotRoomId}/{@code coldRoomId}/
     * {@code pistonRoomId} reference runtime room IDs; {@code null} means the
     * loop has no component coupled to that room role.
     */
    public record LoopDescriptor(
            String loopId,
            Set<VoxelPos> portCells,
            Set<VoxelPos> chamberCells,
            Set<Long> requiredChunks,
            String hotRoomId,
            String coldRoomId,
            String pistonRoomId,
            double plateArea,
            int condenserPipes,
            boolean openExhaust,
            double reliefSetpointKpa,
            double highChamberVolume,
            double lowChamberVolume
    ) {
        public LoopDescriptor {
            Objects.requireNonNull(loopId, "loopId");
            if (loopId.isBlank()) {
                throw new IllegalArgumentException("loopId must not be blank");
            }
            portCells = portCells == null ? Set.of() : Set.copyOf(portCells);
            chamberCells = chamberCells == null ? Set.of() : Set.copyOf(chamberCells);
            requiredChunks = requiredChunks == null ? Set.of() : Set.copyOf(requiredChunks);
            if (!Double.isFinite(plateArea) || plateArea < 0.0) {
                throw new IllegalArgumentException("plateArea must be finite and >= 0");
            }
            if (condenserPipes < 0) {
                throw new IllegalArgumentException("condenserPipes must be >= 0");
            }
            if (!Double.isFinite(reliefSetpointKpa)) {
                throw new IllegalArgumentException("reliefSetpointKpa must be finite");
            }
            if (!Double.isFinite(highChamberVolume) || highChamberVolume < 0.0
                    || !Double.isFinite(lowChamberVolume) || lowChamberVolume < 0.0
                    || !(highChamberVolume + lowChamberVolume > 0.0)) {
                throw new IllegalArgumentException("chamber volumes must be finite and positive in total");
            }
        }
    }

    /**
     * Undirected room-index adjacency. Retained for API compatibility; loop
     * grouping intentionally ignores thermal room links (M3).
     */
    public record RoomLink(int roomA, int roomB) {
    }

    private enum Role {
        EVAPORATOR,
        PISTON,
        RELIEF_VALVE,
        CONDENSER
    }

    private record ComponentEntry(VoxelPos pos, Role role, int roomIndex, String roomId) {
    }

    public List<LoopDescriptor> scan(
            SimParams params,
            RoomScanner.ScanNetworkResult network,
            List<String> roomIds,
            List<RoomLink> roomLinks
    ) {
        Objects.requireNonNull(params, "params");
        Objects.requireNonNull(network, "network");
        Objects.requireNonNull(roomIds, "roomIds");
        int roomCount = network.rooms().size();
        if (roomIds.size() != roomCount) {
            throw new IllegalArgumentException(
                    "roomIds size " + roomIds.size() + " != scanned rooms " + roomCount);
        }
        if (roomCount == 0) {
            return List.of();
        }

        // Collect every steam component position in the CLOSED rooms. Each
        // physical component is keyed once (lowest room index wins) so a
        // shared-wall component is never double-owned.
        TreeMap<VoxelPos, ComponentEntry> components = new TreeMap<>();
        for (int i = 0; i < roomCount; i++) {
            ScannedRoom room = network.rooms().get(i);
            String roomId = roomIds.get(i);
            if (roomId == null || room.status() != RoomStatus.CLOSED) {
                continue;
            }
            collect(room.evaporatorPositions(), Role.EVAPORATOR, i, roomId, components);
            collect(room.pistonPositions(), Role.PISTON, i, roomId, components);
            collect(room.reliefValvePositions(), Role.RELIEF_VALVE, i, roomId, components);
            collect(room.condenserPositions(), Role.CONDENSER, i, roomId, components);
        }
        if (components.isEmpty()) {
            return List.of();
        }

        // Union-find over physical face adjacency only (thermal room links ignored).
        List<ComponentEntry> entries = new ArrayList<>(components.values());
        Map<VoxelPos, Integer> indexByPos = new HashMap<>(entries.size() * 2);
        for (int i = 0; i < entries.size(); i++) {
            indexByPos.put(entries.get(i).pos(), i);
        }
        int[] parent = new int[entries.size()];
        for (int i = 0; i < parent.length; i++) {
            parent[i] = i;
        }
        for (int i = 0; i < entries.size(); i++) {
            VoxelPos pos = entries.get(i).pos();
            for (Direction6 dir : Direction6.values()) {
                Integer neighbour = indexByPos.get(pos.offset(dir));
                if (neighbour != null) {
                    union(parent, i, neighbour);
                }
            }
        }

        Map<Integer, List<ComponentEntry>> groups = new LinkedHashMap<>();
        for (int i = 0; i < entries.size(); i++) {
            int root = find(parent, i);
            groups.computeIfAbsent(root, k -> new ArrayList<>()).add(entries.get(i));
        }

        List<LoopDescriptor> descriptors = new ArrayList<>();
        for (List<ComponentEntry> group : groups.values()) {
            LoopDescriptor descriptor = buildDescriptor(params, network, roomIds, group);
            if (descriptor != null) {
                descriptors.add(descriptor);
            }
        }
        descriptors.sort((a, b) -> a.loopId().compareTo(b.loopId()));
        return List.copyOf(descriptors);
    }

    private static void collect(
            Set<VoxelPos> positions,
            Role role,
            int roomIndex,
            String roomId,
            Map<VoxelPos, ComponentEntry> target
    ) {
        for (VoxelPos pos : positions) {
            target.putIfAbsent(pos, new ComponentEntry(pos, role, roomIndex, roomId));
        }
    }

    private static LoopDescriptor buildDescriptor(
            SimParams params,
            RoomScanner.ScanNetworkResult network,
            List<String> roomIds,
            List<ComponentEntry> group
    ) {
        TreeSet<VoxelPos> evaporators = new TreeSet<>();
        TreeSet<VoxelPos> pistons = new TreeSet<>();
        TreeSet<VoxelPos> reliefValves = new TreeSet<>();
        TreeSet<VoxelPos> condensers = new TreeSet<>();
        Map<VoxelPos, String> ownerRoom = new HashMap<>();
        Set<String> componentRoomIds = new TreeSet<>();
        TreeSet<Integer> componentRoomIndices = new TreeSet<>();

        for (ComponentEntry entry : group) {
            switch (entry.role()) {
                case EVAPORATOR -> evaporators.add(entry.pos());
                case PISTON -> pistons.add(entry.pos());
                case RELIEF_VALVE -> reliefValves.add(entry.pos());
                case CONDENSER -> condensers.add(entry.pos());
            }
            ownerRoom.put(entry.pos(), entry.roomId());
            if (entry.roomId() != null) {
                componentRoomIds.add(entry.roomId());
            }
            componentRoomIndices.add(entry.roomIndex());
        }

        TreeSet<VoxelPos> portCells = new TreeSet<>();
        portCells.addAll(evaporators);
        portCells.addAll(pistons);
        portCells.addAll(reliefValves);
        portCells.addAll(condensers);
        if (portCells.isEmpty()) {
            return null;
        }

        TreeSet<VoxelPos> chamberCells = new TreeSet<>();
        for (int roomIndex : componentRoomIndices) {
            if (roomIndex < 0 || roomIndex >= network.rooms().size()) {
                continue;
            }
            ScannedRoom room = network.rooms().get(roomIndex);
            if (room.status() == RoomStatus.CLOSED) {
                chamberCells.addAll(room.voxels());
            }
        }
        if (chamberCells.isEmpty()) {
            chamberCells.addAll(portCells);
        }

        String hotRoomId = representativeRoom(evaporators, ownerRoom);
        if (hotRoomId == null) {
            hotRoomId = representativeRoom(pistons, ownerRoom);
        }
        if (hotRoomId == null) {
            hotRoomId = representativeRoom(reliefValves, ownerRoom);
        }
        String coldRoomId = representativeRoom(condensers, ownerRoom);
        String pistonRoomId = representativeRoom(pistons, ownerRoom);

        TreeSet<VoxelPos> highChamberCells = new TreeSet<>();
        highChamberCells.addAll(evaporators);
        highChamberCells.addAll(pistons);
        highChamberCells.addAll(reliefValves);
        double vCell = params.steamParams().vCell();
        double vMin = params.steamParams().vMin();
        double highVol = Math.max(vMin, highChamberCells.size() * vCell);
        double lowVol = Math.max(vMin, condensers.size() * vCell);

        Set<VoxelPos> allRequiredCells = new TreeSet<>(portCells);
        allRequiredCells.addAll(chamberCells);
        Set<Long> requiredChunks = SteamLoopRuntime.requiredChunksFor(allRequiredCells);

        // Keep the roomIds parameter validation meaningful for callers.
        if (roomIds.size() != network.rooms().size()) {
            throw new IllegalArgumentException("roomIds size mismatch");
        }

        String loopId = deterministicLoopId(portCells, componentRoomIds);
        return new LoopDescriptor(
                loopId,
                Set.copyOf(portCells),
                Set.copyOf(chamberCells),
                requiredChunks,
                hotRoomId,
                coldRoomId,
                pistonRoomId,
                evaporators.size(),
                condensers.size(),
                condensers.isEmpty(),
                0.0,
                highVol,
                lowVol
        );
    }

    private static String representativeRoom(
            TreeSet<VoxelPos> positions,
            Map<VoxelPos, String> ownerRoom
    ) {
        for (VoxelPos pos : positions) {
            String roomId = ownerRoom.get(pos);
            if (roomId != null) {
                return roomId;
            }
        }
        return null;
    }

    private static String deterministicLoopId(TreeSet<VoxelPos> portCells, Set<String> roomIds) {
        long hash = 0xcbf29ce484222325L;
        for (VoxelPos pos : portCells) {
            hash ^= pos.asLong();
            hash *= 0x100000001b3L;
        }
        for (String roomId : roomIds) {
            for (int i = 0; i < roomId.length(); i++) {
                hash ^= roomId.charAt(i);
                hash *= 0x100000001b3L;
            }
            hash ^= 0x1fL;
            hash *= 0x100000001b3L;
        }
        return "steam-" + Long.toUnsignedString(hash, 16);
    }

    private static int find(int[] parent, int x) {
        int root = x;
        while (parent[root] != root) {
            root = parent[root];
        }
        int current = x;
        while (parent[current] != current) {
            int next = parent[current];
            parent[current] = root;
            current = next;
        }
        return root;
    }

    private static void union(int[] parent, int a, int b) {
        int ra = find(parent, a);
        int rb = find(parent, b);
        if (ra != rb) {
            int min = Math.min(ra, rb);
            int max = Math.max(ra, rb);
            parent[max] = min;
        }
    }
}
