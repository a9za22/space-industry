package com.spaceindustry.neoforge.state;

import com.spaceindustry.core.config.SimParams;
import com.spaceindustry.core.spatial.RoomScanner;
import com.spaceindustry.core.spatial.RoomStatus;
import com.spaceindustry.core.spatial.ScannedRoom;
import com.spaceindustry.core.world.VoxelPos;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/**
 * Derives deterministic steam-loop topology descriptors from a scanned room
 * network plus the authoritative room-to-room thermal links.
 *
 * <p>Rooms connected through grilles/louvers, ducts or open shared doors form one
 * thermal component. Every v0.5 steam component block inside those CLOSED rooms
 * (evaporator casing, steam piston, pressure relief valve, condenser bank) is
 * assigned to exactly one loop; port cells are the component positions and
 * chamber cells are the coupled room voxels. Loop IDs are deterministic hashes
 * of the component topology so an unchanged rescan round-trips to identical
 * descriptors and never bumps generation.</p>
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
     * Undirected room-index adjacency used only for loop grouping.
     */
    public record RoomLink(int roomA, int roomB) {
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
        Objects.requireNonNull(roomLinks, "roomLinks");
        int roomCount = network.rooms().size();
        if (roomIds.size() != roomCount) {
            throw new IllegalArgumentException(
                    "roomIds size " + roomIds.size() + " != scanned rooms " + roomCount);
        }
        if (roomCount == 0) {
            return List.of();
        }

        int[] parent = new int[roomCount];
        for (int i = 0; i < roomCount; i++) {
            parent[i] = i;
        }
        for (RoomLink link : roomLinks) {
            if (link == null) {
                continue;
            }
            int a = link.roomA();
            int b = link.roomB();
            if (a < 0 || b < 0 || a >= roomCount || b >= roomCount || a == b) {
                continue;
            }
            union(parent, a, b);
        }

        Map<Integer, List<Integer>> components = new LinkedHashMap<>();
        for (int i = 0; i < roomCount; i++) {
            int root = find(parent, i);
            components.computeIfAbsent(root, k -> new ArrayList<>()).add(i);
        }

        List<LoopDescriptor> descriptors = new ArrayList<>();
        for (List<Integer> component : components.values()) {
            component.sort(Integer::compareTo);
            LoopDescriptor descriptor = scanComponent(params, network, roomIds, component);
            if (descriptor != null) {
                descriptors.add(descriptor);
            }
        }
        descriptors.sort((a, b) -> a.loopId().compareTo(b.loopId()));
        return List.copyOf(descriptors);
    }

    private static LoopDescriptor scanComponent(
            SimParams params,
            RoomScanner.ScanNetworkResult network,
            List<String> roomIds,
            List<Integer> component
    ) {
        TreeSet<VoxelPos> evaporators = new TreeSet<>();
        TreeSet<VoxelPos> condensers = new TreeSet<>();
        TreeSet<VoxelPos> pistons = new TreeSet<>();
        TreeSet<VoxelPos> reliefValves = new TreeSet<>();
        TreeSet<VoxelPos> chamberCells = new TreeSet<>();
        Map<VoxelPos, String> ownerRoom = new HashMap<>();
        Map<VoxelPos, String> role = new HashMap<>();
        Set<String> componentRoomIds = new TreeSet<>();

        for (int idx : component) {
            ScannedRoom room = network.rooms().get(idx);
            String roomId = roomIds.get(idx);
            if (roomId == null) {
                continue;
            }
            if (room.status() != RoomStatus.CLOSED) {
                continue;
            }
            componentRoomIds.add(roomId);
            chamberCells.addAll(room.voxels());
            collect(room.evaporatorPositions(), evaporators, "hot", ownerRoom, role, roomId);
            collect(room.pistonPositions(), pistons, "piston", ownerRoom, role, roomId);
            collect(room.reliefValvePositions(), reliefValves, "relief", ownerRoom, role, roomId);
            collect(room.condenserPositions(), condensers, "cold", ownerRoom, role, roomId);
        }

        TreeSet<VoxelPos> portCells = new TreeSet<>();
        portCells.addAll(evaporators);
        portCells.addAll(pistons);
        portCells.addAll(reliefValves);
        portCells.addAll(condensers);
        if (portCells.isEmpty()) {
            return null;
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

        Set<VoxelPos> allRequiredCells = new HashSet<>(portCells);
        allRequiredCells.addAll(chamberCells);
        Set<Long> requiredChunks = SteamLoopRuntime.requiredChunksFor(allRequiredCells);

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

    private static void collect(
            Set<VoxelPos> positions,
            TreeSet<VoxelPos> target,
            String roleName,
            Map<VoxelPos, String> ownerRoom,
            Map<VoxelPos, String> role,
            String roomId
    ) {
        for (VoxelPos pos : positions) {
            target.add(pos);
            String existingRole = role.get(pos);
            if (existingRole == null || roleName.compareTo(existingRole) < 0
                    || (roleName.equals(existingRole) && roomId.compareTo(ownerRoom.get(pos)) < 0)) {
                role.put(pos, roleName);
                ownerRoom.put(pos, roomId);
            }
        }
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
