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
 * Flood-fill room scanner implementing Demo v0.4 §§4.2, 5.1, 5.2, 6.3 and
 * v0.5 component/farmland role detection.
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

    /**
     * Accumulates v0.4 device roles and v0.5 component roles found inside a CLOSED
     * room and on the shell cells bounding it.
     */
    private final class ComponentCollector {
        private final WorldView world;
        private final Set<VoxelPos> roomVoxels;
        private final int roomIndex;
        private final NetworkClassifier classifier;
        private final Map<VoxelPos, SkylightResult> skylights = new LinkedHashMap<>();
        private final Map<VoxelPos, SkylightResult> farmlandSkylights = new LinkedHashMap<>();
        private final Map<VoxelPos, ClearanceResult> clearances = new LinkedHashMap<>();
        private final Set<VoxelPos> burners = new LinkedHashSet<>();
        private final Set<VoxelPos> dryers = new LinkedHashSet<>();
        private final Set<VoxelPos> fireboxes = new LinkedHashSet<>();
        private final Set<VoxelPos> evaporators = new LinkedHashSet<>();
        private final Set<VoxelPos> condensers = new LinkedHashSet<>();
        private final Set<VoxelPos> pistons = new LinkedHashSet<>();
        private final Set<VoxelPos> reliefValves = new LinkedHashSet<>();
        private final Set<VoxelPos> hearthBeds = new LinkedHashSet<>();
        private final Set<VoxelPos> thermometers = new LinkedHashSet<>();
        private final Set<VoxelPos> plateInterior = new LinkedHashSet<>();
        private final Set<VoxelPos> plateShell = new LinkedHashSet<>();
        private int thermalMassBrickCount;

        ComponentCollector(
                WorldView world,
                Set<VoxelPos> roomVoxels,
                int roomIndex,
                NetworkClassifier classifier
        ) {
            this.world = world;
            this.roomVoxels = roomVoxels;
            this.roomIndex = roomIndex;
            this.classifier = classifier;
        }

        void recordInterior(VoxelPos v) {
            DeviceRole role = world.getDeviceRole(v);
            switch (role) {
                case BURNER -> burners.add(v);
                case DRYER -> dryers.add(v);
                case CROP_BED -> skylights.put(v, evaluateSkylight(world, v, roomVoxels));
                case SMELTER -> clearances.put(v, evaluateSmelterClearance(world, v));
                case FIREBOX_GRATE -> fireboxes.add(v);
                case EVAPORATOR_CASING -> evaporators.add(v);
                case CONDENSER_BANK -> condensers.add(v);
                case STEAM_PISTON -> pistons.add(v);
                case PRESSURE_RELIEF_VALVE -> reliefValves.add(v);
                case THERMAL_HEARTH_BED -> hearthBeds.add(v);
                case WALL_THERMOMETER -> thermometers.add(v);
                case FARMLAND_CROP -> farmlandSkylights.put(v, evaluateSkylight(world, v, roomVoxels));
                case THERMAL_MASS_BRICK -> thermalMassBrickCount++;
                case CONDUCTIVE_PLATE -> {
                    // A floor/interior plate inside a single room belongs to neither plate channel.
                }
                case THERMAL_LOUVER -> {
                    // Embedded in a wall as CellKind.GRILLE; reported via ScanNetworkResult.directGrilles.
                }
                case NONE, STORAGE, HOPPER -> {
                }
            }
        }

        void recordBoundary(VoxelPos n) {
            DeviceRole role = world.getDeviceRole(n);
            switch (role) {
                case FIREBOX_GRATE -> addBoundaryIfOwner(n, fireboxes);
                case CONDUCTIVE_PLATE -> {
                    if (classifier.isInteriorPlate(n)) {
                        plateInterior.add(n);
                    } else {
                        plateShell.add(n);
                    }
                }
                case EVAPORATOR_CASING -> addBoundaryIfOwner(n, evaporators);
                case STEAM_PISTON -> addBoundaryIfOwner(n, pistons);
                case PRESSURE_RELIEF_VALVE -> addBoundaryIfOwner(n, reliefValves);
                case CONDENSER_BANK -> addBoundaryIfOwner(n, condensers);
                case THERMAL_HEARTH_BED -> addBoundaryIfOwner(n, hearthBeds);
                case WALL_THERMOMETER -> addBoundaryIfOwner(n, thermometers);
                case THERMAL_LOUVER -> {
                    // Embedded in a wall as CellKind.GRILLE; reported via ScanNetworkResult.directGrilles.
                }
                case NONE, BURNER, SMELTER, DRYER, CROP_BED, STORAGE, HOPPER, FARMLAND_CROP, THERMAL_MASS_BRICK -> {
                }
            }
        }

        private void addBoundaryIfOwner(VoxelPos pos, Set<VoxelPos> target) {
            if (classifier.ownerRoomOfBoundaryComponent(pos) == roomIndex) {
                target.add(pos);
            }
        }

        Set<VoxelPos> conductivePlateInteriorPositions() {
            return Set.copyOf(plateInterior);
        }

        Set<VoxelPos> conductivePlateShellPositions() {
            // Interior classification takes precedence so the two channels stay mutually disjoint.
            Set<VoxelPos> shell = new LinkedHashSet<>(plateShell);
            shell.removeAll(plateInterior);
            return Set.copyOf(shell);
        }
    }

    /**
     * Global per-position classification shared across every CLOSED room in one
     * network scan. Boundary plates and boundary single-owner components are
     * decided once from the full 6-neighbor topology so results do not depend on
     * seed order or room iteration order.
     */
    private final class NetworkClassifier {
        private final WorldView world;
        private final Set<VoxelPos> rejectedHoppers;
        private final Map<VoxelPos, Integer> voxelToRoom;
        private final List<FloodOutcome> floodResults;
        private final Map<VoxelPos, Integer> unseededRegionCache = new HashMap<>();
        private final Map<VoxelPos, Boolean> plateInteriorCache = new HashMap<>();
        private final Map<VoxelPos, Integer> boundaryOwnerCache = new HashMap<>();
        private final Map<Integer, VoxelPos> roomMinCoordCache = new HashMap<>();
        private int nextUnseededRegionId;

        NetworkClassifier(
                WorldView world,
                Set<VoxelPos> rejectedHoppers,
                Map<VoxelPos, Integer> voxelToRoom,
                List<FloodOutcome> floodResults
        ) {
            this.world = world;
            this.rejectedHoppers = rejectedHoppers;
            this.voxelToRoom = voxelToRoom;
            this.floodResults = floodResults;
            this.nextUnseededRegionId = floodResults.size();
        }

        boolean isInteriorPlate(VoxelPos platePos) {
            Boolean cached = plateInteriorCache.get(platePos);
            if (cached != null) {
                return cached;
            }
            Set<Integer> closedRegions = new HashSet<>();
            for (Direction6 dir : Direction6.values()) {
                int regionId = closedRegionIdAt(platePos.offset(dir));
                if (regionId >= 0) {
                    closedRegions.add(regionId);
                }
            }
            boolean interior = closedRegions.size() >= 2;
            plateInteriorCache.put(platePos, interior);
            return interior;
        }

        int ownerRoomOfBoundaryComponent(VoxelPos componentPos) {
            Integer cached = boundaryOwnerCache.get(componentPos);
            if (cached != null) {
                return cached;
            }
            Set<Integer> candidates = new HashSet<>();
            for (Direction6 dir : Direction6.values()) {
                Integer idx = voxelToRoom.get(componentPos.offset(dir));
                if (idx != null && isClosedOutcome(idx)) {
                    candidates.add(idx);
                }
            }
            int owner = -1;
            VoxelPos ownerMin = null;
            for (int idx : candidates) {
                VoxelPos min = roomMinCoord(idx);
                if (owner < 0 || min.compareTo(ownerMin) < 0) {
                    owner = idx;
                    ownerMin = min;
                }
            }
            boundaryOwnerCache.put(componentPos, owner);
            return owner;
        }

        private int closedRegionIdAt(VoxelPos voxel) {
            if (!world.isPosLoaded(voxel)) {
                return -1;
            }
            Integer idx = voxelToRoom.get(voxel);
            if (idx != null) {
                return isClosedOutcome(idx) ? idx : -1;
            }
            if (!world.getCellKind(voxel).isRoomVoxelCandidate()) {
                return -1;
            }
            Integer cached = unseededRegionCache.get(voxel);
            if (cached != null) {
                return cached;
            }
            FloodOutcome fo = floodFill(world, voxel, rejectedHoppers);
            if (fo.status() == RoomStatus.CLOSED) {
                int regionId = nextUnseededRegionId++;
                for (VoxelPos v : fo.voxels()) {
                    unseededRegionCache.put(v, regionId);
                }
                return regionId;
            }
            for (VoxelPos v : fo.voxels()) {
                unseededRegionCache.put(v, -1);
            }
            return -1;
        }

        private boolean isClosedOutcome(int idx) {
            return floodResults.get(idx).status() == RoomStatus.CLOSED;
        }

        private VoxelPos roomMinCoord(int idx) {
            VoxelPos cached = roomMinCoordCache.get(idx);
            if (cached != null) {
                return cached;
            }
            VoxelPos min = floodResults.get(idx).voxels().stream()
                    .min(VoxelPos::compareTo)
                    .orElse(new VoxelPos(0, 0, 0));
            roomMinCoordCache.put(idx, min);
            return min;
        }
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
        NetworkClassifier classifier = new NetworkClassifier(
                world, rejectedHoppers, voxelToRoom, floodResults);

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
            double plateExposedG = 0.0;
            Map<VoxelPos, Double> plateFaceCharges = new LinkedHashMap<>();
            int openExtDoors = 0;
            int unclassified = 0;
            ComponentCollector collector = new ComponentCollector(world, fo.voxels(), i, classifier);

            for (VoxelPos v : fo.voxels()) {
                collector.recordInterior(v);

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
                        collector.recordBoundary(n);
                        // Shared wall face (including closed shared door & connected grille) has 0 passive conductance
                        continue;
                    }

                    collector.recordBoundary(n);
                    // Exposed exterior face
                    exposedFaces++;
                    double faceG;
                    if (nk == CellKind.SOLID_WALL) {
                        MaterialTier tier = world.getWallTier(n);
                        faceG = tier.conductancePerFace();
                        exposedG += faceG;
                        if (world.isUnclassifiedFallback(n)) {
                            unclassified++;
                        }
                    } else if (nk == CellKind.DOOR) {
                        faceG = MaterialTier.T3.conductancePerFace();
                        if (world.isDoorOpen(n) && world.isPrimaryDoorHalf(n)) {
                            openExtDoors++;
                            faceG += params.openDoorExtraConductance();
                        }
                        exposedG += faceG;
                    } else if (nk == CellKind.GRILLE) {
                        faceG = MaterialTier.T4.conductancePerFace();
                        exposedG += faceG;
                        diags.add("外墙格栅未连接对侧房间，按 T4 金属面处理: " + n);
                    } else if (nk == CellKind.DUCT) {
                        faceG = MaterialTier.T4.conductancePerFace();
                        exposedG += faceG;
                    } else {
                        faceG = MaterialTier.T2.conductancePerFace();
                        exposedG += faceG;
                    }
                    // F-2/O4 (H2): accumulate the exact scanner charge added for
                    // every boundary face backed by a conductive plate so the
                    // global plate router can strip it exactly (including corner,
                    // junction and multi-face shell geometries).
                    if (world.getDeviceRole(n) == DeviceRole.CONDUCTIVE_PLATE) {
                        plateExposedG += faceG;
                        plateFaceCharges.merge(n, faceG, Double::sum);
                    }
                }
            }
            if (unclassified > 0) {
                diags.add("包含 " + unclassified + " 个未分类完整方块外露面，暂按 T2 (0.08) 计");
            }
            VoxelPos min = fo.voxels().stream().min(VoxelPos::compareTo).orElse(new VoxelPos(0, 0, 0));
            rooms.add(new ScannedRoom(RoomStatus.CLOSED, Set.copyOf(fo.voxels()), min, totalFaces, exposedFaces,
                    exposedG, openExtDoors, unclassified,
                    Map.copyOf(collector.skylights), Map.copyOf(collector.clearances),
                    Set.copyOf(collector.burners), Set.copyOf(collector.dryers), List.copyOf(diags),
                    collector.thermalMassBrickCount,
                    Set.copyOf(collector.fireboxes), Set.copyOf(collector.evaporators),
                    Set.copyOf(collector.condensers), Set.copyOf(collector.pistons),
                    Set.copyOf(collector.reliefValves), Set.copyOf(collector.hearthBeds),
                    Set.copyOf(collector.thermometers),
                    collector.conductivePlateInteriorPositions(),
                    collector.conductivePlateShellPositions(),
                    Map.copyOf(collector.farmlandSkylights),
                    plateExposedG,
                    plateFaceCharges));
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
                boolean bedLike = (r == DeviceRole.CROP_BED || r == DeviceRole.FARMLAND_CROP);
                String reason = bedLike ? "被上层苗床遮挡" : "头顶无有效天窗玻璃";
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
