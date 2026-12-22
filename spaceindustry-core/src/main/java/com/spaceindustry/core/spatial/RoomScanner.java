package com.spaceindustry.core.spatial;

import com.spaceindustry.core.config.MaterialTier;
import com.spaceindustry.core.config.SimParams;
import com.spaceindustry.core.world.CellKind;
import com.spaceindustry.core.world.DeviceRole;
import com.spaceindustry.core.world.Direction6;
import com.spaceindustry.core.world.VoxelPos;
import com.spaceindustry.core.world.WorldView;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;

/**
 * Flood-fill room scanner implementing Demo v0.4 §§4.2, 5.1, 5.2, 6.3.
 */
public final class RoomScanner {
    private final SimParams params;

    public RoomScanner(SimParams params) {
        this.params = params;
    }

    public record GrilleLink(VoxelPos grillePos, int roomA, int roomB, double opening) {
    }

    public record SharedDoorLink(VoxelPos doorLowerPos, int roomA, int roomB, int doorCount) {
    }

    public record ScanNetworkResult(
            List<ScannedRoom> rooms,
            List<GrilleLink> directGrilles,
            List<SharedDoorLink> openSharedDoors,
            List<VoxelPos> confirmedPassThroughHoppers
    ) {
        public ScannedRoom roomContaining(VoxelPos pos) {
            for (ScannedRoom room : rooms) {
                if (room.voxels().contains(pos)) {
                    return room;
                }
            }
            return null;
        }

        public int roomIndexContaining(VoxelPos pos) {
            for (int i = 0; i < rooms.size(); i++) {
                if (rooms.get(i).voxels().contains(pos)) {
                    return i;
                }
            }
            return -1;
        }
    }

    private record FloodOutcome(RoomStatus status, Set<VoxelPos> voxels, List<String> diagnostics, Set<VoxelPos> touchedHoppers) {
    }

    public ScannedRoom scanRoom(WorldView world, VoxelPos seed) {
        ScanNetworkResult net = scanNetwork(world, List.of(seed));
        ScannedRoom r = net.roomContaining(seed);
        if (r != null) {
            return r;
        }
        return net.rooms().isEmpty()
                ? ScannedRoom.simple(RoomStatus.BREACHED, Set.of(), 0, 0, 0.0)
                : net.rooms().getFirst();
    }

    public ScanNetworkResult scanNetwork(WorldView world, Collection<VoxelPos> seeds) {
        Set<VoxelPos> rejectedHoppers = new HashSet<>();
        List<FloodOutcome> floodResults;
        Map<VoxelPos, Integer> voxelToRoom;

        // Two-pass (converging) controlled pass-through hopper validation
        while (true) {
            floodResults = new ArrayList<>();
            voxelToRoom = new HashMap<>();
            Set<VoxelPos> touchedHoppers = new LinkedHashSet<>();

            for (VoxelPos seed : seeds) {
                if (voxelToRoom.containsKey(seed)) {
                    continue;
                }
                FloodOutcome outcome = floodFill(world, seed, rejectedHoppers);
                int idx = floodResults.size();
                floodResults.add(outcome);
                for (VoxelPos v : outcome.voxels()) {
                    voxelToRoom.put(v, idx);
                }
                touchedHoppers.addAll(outcome.touchedHoppers());
            }

            // Also scan opposite side of touched candidate hoppers if they might lead to an unseeded closed room
            boolean discoveredMore = true;
            while (discoveredMore) {
                discoveredMore = false;
                List<VoxelPos> toScan = new ArrayList<>();
                for (VoxelPos hp : touchedHoppers) {
                    if (rejectedHoppers.contains(hp)) {
                        continue;
                    }
                    Direction6 f = world.getHopperFacing(hp);
                    for (VoxelPos side : new VoxelPos[]{hp.offset(f), hp.offset(f.opposite())}) {
                        if (world.isPosLoaded(side) && world.getCellKind(side).isRoomVoxelCandidate()
                                && !voxelToRoom.containsKey(side)) {
                            toScan.add(side);
                        }
                    }
                }
                for (VoxelPos side : toScan) {
                    if (voxelToRoom.containsKey(side)) {
                        continue;
                    }
                    FloodOutcome outcome = floodFill(world, side, rejectedHoppers);
                    int idx = floodResults.size();
                    floodResults.add(outcome);
                    for (VoxelPos v : outcome.voxels()) {
                        voxelToRoom.put(v, idx);
                    }
                    if (touchedHoppers.addAll(outcome.touchedHoppers())) {
                        discoveredMore = true;
                    }
                }
            }

            // Validate every touched candidate hopper: both axial sides must be DIFFERENT valid CLOSED rooms
            boolean rejectedAny = false;
            for (VoxelPos hp : touchedHoppers) {
                if (rejectedHoppers.contains(hp)) {
                    continue;
                }
                Direction6 f = world.getHopperFacing(hp);
                Integer rA = voxelToRoom.get(hp.offset(f));
                Integer rB = voxelToRoom.get(hp.offset(f.opposite()));
                boolean valid = rA != null && rB != null && !rA.equals(rB)
                        && floodResults.get(rA).status() == RoomStatus.CLOSED
                        && floodResults.get(rB).status() == RoomStatus.CLOSED;
                if (!valid) {
                    rejectedHoppers.add(hp);
                    rejectedAny = true;
                }
            }
            if (!rejectedAny) {
                break;
            }
        }

        // Compute confirmed pass-through hoppers
        List<VoxelPos> confirmedHoppers = new ArrayList<>();
        Set<VoxelPos> confirmedHopperSet = new HashSet<>();
        for (FloodOutcome fo : floodResults) {
            for (VoxelPos hp : fo.touchedHoppers()) {
                if (!rejectedHoppers.contains(hp) && confirmedHopperSet.add(hp)) {
                    confirmedHoppers.add(hp);
                }
            }
        }

        // Read-only cache for empty adjacent cavities not in seeds
        Map<VoxelPos, Boolean> cavityClosedCache = new HashMap<>();

        List<ScannedRoom> rooms = new ArrayList<>();
        Map<String, GrilleLink> grilleMap = new LinkedHashMap<>();
        Map<String, SharedDoorLink> sharedDoorMap = new LinkedHashMap<>();

        for (int i = 0; i < floodResults.size(); i++) {
            FloodOutcome fo = floodResults.get(i);
            if (fo.status() != RoomStatus.CLOSED) {
                VoxelPos min = fo.voxels().stream().min(VoxelPos::compareTo).orElse(new VoxelPos(0, 0, 0));
                rooms.add(new ScannedRoom(fo.status(), Set.copyOf(fo.voxels()), min, 0, 0, 0.0,
                        0, 0, Map.of(), Map.of(), Set.of(), Set.of(), List.copyOf(fo.diagnostics())));
                continue;
            }

            List<String> diags = new ArrayList<>(fo.diagnostics());
            int totalFaces = 0;
            int exposedFaces = 0;
            double exposedG = 0.0;
            int openExtDoors = 0;
            int unclassified = 0;
            Map<VoxelPos, SkylightResult> skylights = new LinkedHashMap<>();
            Map<VoxelPos, ClearanceResult> clearances = new LinkedHashMap<>();
            Set<VoxelPos> burners = new LinkedHashSet<>();
            Set<VoxelPos> dryers = new LinkedHashSet<>();

            for (VoxelPos v : fo.voxels()) {
                DeviceRole role = world.getDeviceRole(v);
                if (role == DeviceRole.BURNER) {
                    burners.add(v);
                } else if (role == DeviceRole.DRYER) {
                    dryers.add(v);
                } else if (role == DeviceRole.CROP_BED) {
                    skylights.put(v, evaluateSkylight(world, v, fo.voxels()));
                } else if (role == DeviceRole.SMELTER) {
                    clearances.put(v, evaluateSmelterClearance(world, v));
                }

                for (Direction6 dir : Direction6.values()) {
                    VoxelPos n = v.offset(dir);
                    if (fo.voxels().contains(n)) {
                        continue;
                    }
                    totalFaces++;
                    CellKind nk = world.getCellKind(n);
                    if (confirmedHopperSet.contains(n)) {
                        // Confirmed pass-through hopper separates two CLOSED rooms; passive conductance is 0
                        continue;
                    }

                    // Check if neighbor is shared wall with another CLOSED room (or closed adjacent empty cavity)
                    VoxelPos beyond = n.offset(dir);
                    Integer otherIdx = voxelToRoom.get(beyond);
                    boolean otherKnownClosed = otherIdx != null && otherIdx != i
                            && floodResults.get(otherIdx).status() == RoomStatus.CLOSED;
                    boolean otherEmptyClosed = false;
                    if (!otherKnownClosed && otherIdx == null && world.isPosLoaded(beyond)
                            && world.getCellKind(beyond).isRoomVoxelCandidate()) {
                        otherEmptyClosed = isAdjacentCavityClosed(world, beyond, rejectedHoppers, cavityClosedCache);
                    }

                    if (otherKnownClosed || otherEmptyClosed) {
                        if (nk == CellKind.DOOR && world.isDoorOpen(n) && world.isPrimaryDoorHalf(n) && otherKnownClosed) {
                            int a = Math.min(i, otherIdx);
                            int b = Math.max(i, otherIdx);
                            String key = a + ":" + b + ":" + n.asLong();
                            sharedDoorMap.putIfAbsent(key, new SharedDoorLink(n, a, b, 1));
                        } else if (nk == CellKind.GRILLE && otherKnownClosed) {
                            int a = Math.min(i, otherIdx);
                            int b = Math.max(i, otherIdx);
                            String key = a + ":" + b + ":" + n.asLong();
                            grilleMap.putIfAbsent(key, new GrilleLink(n, a, b, world.getGrilleOpening(n)));
                        }
                        // Shared wall face (including closed shared door & connected grille) has 0 passive conductance
                        continue;
                    }

                    // Exposed exterior face
                    exposedFaces++;
                    if (nk == CellKind.SOLID_WALL) {
                        MaterialTier tier = world.getWallTier(n);
                        exposedG += tier.conductancePerFace();
                        if (world.isUnclassifiedFallback(n)) {
                            unclassified++;
                        }
                    } else if (nk == CellKind.DOOR) {
                        exposedG += MaterialTier.T3.conductancePerFace();
                        if (world.isDoorOpen(n) && world.isPrimaryDoorHalf(n)) {
                            openExtDoors++;
                            exposedG += params.openDoorExtraConductance();
                        }
                    } else if (nk == CellKind.GRILLE) {
                        exposedG += MaterialTier.T4.conductancePerFace();
                        diags.add("外墙格栅未连接对侧房间，按 T4 金属面处理: " + n);
                    } else if (nk == CellKind.DUCT) {
                        exposedG += MaterialTier.T4.conductancePerFace();
                    } else {
                        exposedG += MaterialTier.T2.conductancePerFace();
                    }
                }
            }
            if (unclassified > 0) {
                diags.add("包含 " + unclassified + " 个未分类完整方块外露面，暂按 T2 (0.08) 计");
            }
            VoxelPos min = fo.voxels().stream().min(VoxelPos::compareTo).orElse(new VoxelPos(0, 0, 0));
            rooms.add(new ScannedRoom(RoomStatus.CLOSED, Set.copyOf(fo.voxels()), min, totalFaces, exposedFaces,
                    exposedG, openExtDoors, unclassified, Map.copyOf(skylights), Map.copyOf(clearances),
                    Set.copyOf(burners), Set.copyOf(dryers), List.copyOf(diags)));
        }

        return new ScanNetworkResult(
                List.copyOf(rooms),
                List.copyOf(grilleMap.values()),
                List.copyOf(sharedDoorMap.values()),
                List.copyOf(confirmedHoppers)
        );
    }

    private boolean isAdjacentCavityClosed(
            WorldView world,
            VoxelPos start,
            Set<VoxelPos> rejectedHoppers,
            Map<VoxelPos, Boolean> cache
    ) {
        Boolean cached = cache.get(start);
        if (cached != null) {
            return cached;
        }
        FloodOutcome fo = floodFill(world, start, rejectedHoppers);
        boolean closed = fo.status() == RoomStatus.CLOSED;
        for (VoxelPos v : fo.voxels()) {
            cache.put(v, closed);
        }
        return closed;
    }

    private FloodOutcome floodFill(WorldView world, VoxelPos seed, Set<VoxelPos> rejectedHoppers) {
        List<String> diags = new ArrayList<>();
        Set<VoxelPos> touchedHoppers = new LinkedHashSet<>();

        if (!world.isPosLoaded(seed)) {
            return new FloodOutcome(RoomStatus.PENDING_UNLOADED, Set.of(), List.of("起点区块未加载"), touchedHoppers);
        }
        CellKind seedKind = world.getCellKind(seed);
        if (!seedKind.isRoomVoxelCandidate()) {
            return new FloodOutcome(RoomStatus.BREACHED, Set.of(), List.of("起点不是可通行室内格: " + seed), touchedHoppers);
        }

        Set<VoxelPos> visited = new HashSet<>();
        Queue<VoxelPos> queue = new ArrayDeque<>();
        visited.add(seed);
        queue.add(seed);
        boolean breached = false;
        boolean overLimit = false;
        int limit = params.maxRoomVolume();

        while (!queue.isEmpty()) {
            VoxelPos curr = queue.poll();
            if (curr.y() <= world.getMinBuildY() || curr.y() >= world.getMaxBuildY()) {
                breached = true;
                diags.add("触及世界边界: " + curr);
            }
            for (Direction6 dir : Direction6.values()) {
                VoxelPos n = curr.offset(dir);
                if (!world.isPosLoaded(n)) {
                    return new FloodOutcome(RoomStatus.PENDING_UNLOADED, visited, List.of("触及未加载区块: " + n), touchedHoppers);
                }
                CellKind nk = world.getCellKind(n);
                if (nk == CellKind.SOLID_WALL || nk == CellKind.DOOR || nk == CellKind.GRILLE || nk == CellKind.DUCT) {
                    continue;
                }
                if (nk == CellKind.HOPPER) {
                    if (!rejectedHoppers.contains(n) && isPassThroughHopperCandidate(world, n)) {
                        touchedHoppers.add(n);
                        continue;
                    }
                    breached = true;
                    diags.add("穿墙漏斗不符合受控条件，视为缺口: " + n);
                    continue;
                }
                if (nk == CellKind.NON_FULL_GAP) {
                    breached = true;
                    diags.add("非完整方块视为缺口，请更换为整块: " + n);
                    continue;
                }
                // INTERIOR_AIR or INTERIOR_DEVICE_OR_STORAGE
                if (visited.contains(n)) {
                    continue;
                }
                if (visited.size() >= limit) {
                    overLimit = true;
                    diags.add("室内体积超过上限 " + limit + " 格，扫描已中止");
                    break;
                }
                visited.add(n);
                queue.add(n);
            }
            if (overLimit) {
                break;
            }
        }

        if (overLimit && !breached) {
            return new FloodOutcome(RoomStatus.OVER_LIMIT_OR_OPEN, visited, diags, touchedHoppers);
        }
        if (breached) {
            return new FloodOutcome(RoomStatus.BREACHED, visited, diags, touchedHoppers);
        }
        return new FloodOutcome(RoomStatus.CLOSED, visited, diags, touchedHoppers);
    }

    private boolean isPassThroughHopperCandidate(WorldView world, VoxelPos pos) {
        Direction6 facing = world.getHopperFacing(pos);
        if (!facing.isHorizontal()) {
            return false;
        }
        for (Direction6 perp : facing.perpendiculars()) {
            VoxelPos w = pos.offset(perp);
            if (!world.isPosLoaded(w) || world.getCellKind(w) != CellKind.SOLID_WALL) {
                return false;
            }
        }
        VoxelPos front = pos.offset(facing);
        VoxelPos back = pos.offset(facing.opposite());
        return world.isPosLoaded(front) && world.isPosLoaded(back)
                && world.getCellKind(front) == CellKind.INTERIOR_DEVICE_OR_STORAGE
                && world.getCellKind(back) == CellKind.INTERIOR_DEVICE_OR_STORAGE;
    }

    private SkylightResult evaluateSkylight(WorldView world, VoxelPos bedPos, Set<VoxelPos> roomVoxels) {
        int maxY = world.getMaxBuildY();
        boolean passedRoofGlass = false;
        for (int y = bedPos.y() + 1; y <= maxY; y++) {
            VoxelPos p = new VoxelPos(bedPos.x(), y, bedPos.z());
            if (!world.isPosLoaded(p)) {
                return new SkylightResult(bedPos, false, params.cropDarkLightMultiplier(), "上方区块未加载", p);
            }
            if (!passedRoofGlass) {
                CellKind k = world.getCellKind(p);
                if (k == CellKind.INTERIOR_AIR && roomVoxels.contains(p)) {
                    continue;
                }
                if (world.isSkylightGlass(p)) {
                    passedRoofGlass = true;
                    continue;
                }
                DeviceRole r = world.getDeviceRole(p);
                String reason = (r == DeviceRole.CROP_BED) ? "被上层苗床遮挡" : "头顶无有效天窗玻璃";
                return new SkylightResult(bedPos, false, params.cropDarkLightMultiplier(), reason, p);
            } else {
                if (world.blocksSkyAbove(p)) {
                    return new SkylightResult(bedPos, false, params.cropDarkLightMultiplier(), "天窗玻璃上方被遮挡", p);
                }
            }
        }
        if (!passedRoofGlass) {
            return new SkylightResult(bedPos, false, params.cropDarkLightMultiplier(), "头顶无有效天窗玻璃", bedPos.offset(Direction6.UP));
        }
        return new SkylightResult(bedPos, true, 1.0, "见天", null);
    }

    private ClearanceResult evaluateSmelterClearance(WorldView world, VoxelPos smelterPos) {
        for (Direction6 dir : Direction6.HORIZONTALS) {
            VoxelPos n = smelterPos.offset(dir);
            if (!world.isPosLoaded(n) || world.getCellKind(n) != CellKind.INTERIOR_AIR) {
                return new ClearanceResult(smelterPos, false, n);
            }
        }
        return new ClearanceResult(smelterPos, true, null);
    }
}
