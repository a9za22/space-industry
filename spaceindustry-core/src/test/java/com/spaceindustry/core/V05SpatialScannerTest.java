package com.spaceindustry.core;

import com.spaceindustry.core.config.MaterialTier;
import com.spaceindustry.core.config.SimParams;
import com.spaceindustry.core.spatial.ClearanceResult;
import com.spaceindustry.core.spatial.RoomScanner;
import com.spaceindustry.core.spatial.RoomStatus;
import com.spaceindustry.core.spatial.ScannedRoom;
import com.spaceindustry.core.spatial.SkylightResult;
import com.spaceindustry.core.steam.ConductivePlateAccounting;
import com.spaceindustry.core.world.DeviceRole;
import com.spaceindustry.core.world.Direction6;
import com.spaceindustry.core.world.InMemoryVoxelWorld;
import com.spaceindustry.core.world.VoxelPos;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class V05SpatialScannerTest {

    private static void setWallDevice(
            InMemoryVoxelWorld world, VoxelPos pos, MaterialTier tier, DeviceRole role) {
        // InMemoryVoxelWorld.setSolid keeps the previously assigned DeviceRole while
        // restoring CellKind.SOLID_WALL, modelling a component embedded in a wall.
        world.setDevice(pos, role);
        world.setSolid(pos, tier, false);
    }

    private static InMemoryVoxelWorld buildDoubleRoom() {
        InMemoryVoxelWorld world = new InMemoryVoxelWorld();
        // Outer shell x=0..12, y=0..5, z=0..6 with shared partition wall at x=6.
        for (int x = 0; x <= 12; x++) {
            for (int y = 0; y <= 5; y++) {
                for (int z = 0; z <= 6; z++) {
                    boolean shell = (x == 0 || x == 12 || x == 6 || y == 0 || y == 5 || z == 0 || z == 6);
                    if (shell) {
                        world.setSolid(new VoxelPos(x, y, z), MaterialTier.T1, false);
                    } else {
                        world.setAir(new VoxelPos(x, y, z));
                    }
                }
            }
        }
        return world;
    }

    private static void fillBoxRoom(InMemoryVoxelWorld world,
                                    int x0, int y0, int z0, int x1, int y1, int z1) {
        for (int x = x0 - 1; x <= x1 + 1; x++) {
            for (int y = y0 - 1; y <= y1 + 1; y++) {
                for (int z = z0 - 1; z <= z1 + 1; z++) {
                    boolean shell = (x == x0 - 1 || x == x1 + 1
                            || y == y0 - 1 || y == y1 + 1
                            || z == z0 - 1 || z == z1 + 1);
                    if (shell) {
                        world.setSolid(new VoxelPos(x, y, z), MaterialTier.T1, false);
                    } else {
                        world.setAir(new VoxelPos(x, y, z));
                    }
                }
            }
        }
    }

    private static void assertNetworkPlateChannelsDisjoint(List<ScannedRoom> rooms) {
        Set<VoxelPos> allInterior = new HashSet<>();
        Set<VoxelPos> allShell = new HashSet<>();
        for (ScannedRoom room : rooms) {
            assertTrue(Collections.disjoint(
                            room.conductivePlateInteriorPositions(),
                            room.conductivePlateShellPositions()),
                    "plate channels must be disjoint within a room");
            allInterior.addAll(room.conductivePlateInteriorPositions());
            allShell.addAll(room.conductivePlateShellPositions());
        }
        assertTrue(Collections.disjoint(allInterior, allShell),
                "a plate must never be interior in one room and shell in another");
    }

    private static int plateOccurrences(List<ScannedRoom> rooms, VoxelPos pos) {
        int count = 0;
        for (ScannedRoom room : rooms) {
            if (room.conductivePlateInteriorPositions().contains(pos)
                    || room.conductivePlateShellPositions().contains(pos)) {
                count++;
            }
        }
        return count;
    }

    private static InMemoryVoxelWorld buildTwoRoomCornerPlateWorld(VoxelPos platePos) {
        InMemoryVoxelWorld world = new InMemoryVoxelWorld();
        for (int x = 0; x <= 3; x++) {
            for (int y = 0; y <= 4; y++) {
                for (int z = 0; z <= 3; z++) {
                    world.setSolid(new VoxelPos(x, y, z), MaterialTier.T1, false);
                }
            }
        }
        for (int y = 1; y <= 3; y++) {
            world.setAir(new VoxelPos(1, y, 2)); // Room A west of the plate
            world.setAir(new VoxelPos(2, y, 1)); // Room B north of the plate
        }
        setWallDevice(world, platePos, MaterialTier.T1, DeviceRole.CONDUCTIVE_PLATE);
        return world;
    }

    private static InMemoryVoxelWorld buildThreeRoomJunctionPlateWorld(VoxelPos platePos) {
        InMemoryVoxelWorld world = new InMemoryVoxelWorld();
        for (int x = 0; x <= 4; x++) {
            for (int y = 0; y <= 4; y++) {
                for (int z = 0; z <= 4; z++) {
                    world.setSolid(new VoxelPos(x, y, z), MaterialTier.T1, false);
                }
            }
        }
        for (int y = 1; y <= 3; y++) {
            world.setAir(new VoxelPos(1, y, 2)); // Room A west of the plate
            world.setAir(new VoxelPos(3, y, 2)); // Room B east of the plate
            world.setAir(new VoxelPos(2, y, 1)); // Room C north of the plate
        }
        setWallDevice(world, platePos, MaterialTier.T1, DeviceRole.CONDUCTIVE_PLATE);
        return world;
    }

    @Test
    void detectsAllNineV05ComponentRolesInsideAndBoundingClosedRoom() {
        InMemoryVoxelWorld world = buildDoubleRoom();

        // West hot room devices
        VoxelPos firebox = new VoxelPos(2, 1, 2);
        VoxelPos evaporator = new VoxelPos(2, 2, 2);
        VoxelPos piston = new VoxelPos(3, 1, 2);
        VoxelPos reliefValve = new VoxelPos(3, 2, 2);
        VoxelPos hearthBed = new VoxelPos(4, 1, 2);
        VoxelPos thermometer = new VoxelPos(0, 3, 3); // mounted on west exterior wall
        world.setDevice(firebox, DeviceRole.FIREBOX_GRATE);
        world.setDevice(evaporator, DeviceRole.EVAPORATOR_CASING);
        world.setDevice(piston, DeviceRole.STEAM_PISTON);
        world.setDevice(reliefValve, DeviceRole.PRESSURE_RELIEF_VALVE);
        world.setDevice(hearthBed, DeviceRole.THERMAL_HEARTH_BED);
        setWallDevice(world, thermometer, MaterialTier.T1, DeviceRole.WALL_THERMOMETER);

        // East cold room device
        VoxelPos condenser = new VoxelPos(8, 2, 2);
        world.setDevice(condenser, DeviceRole.CONDENSER_BANK);

        // Shared partition wall: conductive plate + thermal louver
        VoxelPos sharedPlate = new VoxelPos(6, 2, 2);
        VoxelPos louver = new VoxelPos(6, 2, 3);
        setWallDevice(world, sharedPlate, MaterialTier.T1, DeviceRole.CONDUCTIVE_PLATE);
        world.setDevice(louver, DeviceRole.THERMAL_LOUVER);
        world.setGrille(louver, Direction6.EAST, 0.35);

        // Exterior wall conductive plates
        VoxelPos westShellPlate = new VoxelPos(0, 2, 2);
        VoxelPos eastShellPlate = new VoxelPos(12, 2, 2);
        setWallDevice(world, westShellPlate, MaterialTier.T1, DeviceRole.CONDUCTIVE_PLATE);
        setWallDevice(world, eastShellPlate, MaterialTier.T1, DeviceRole.CONDUCTIVE_PLATE);

        RoomScanner scanner = new RoomScanner(SimParams.defaults());
        RoomScanner.ScanNetworkResult net = scanner.scanNetwork(world,
                List.of(new VoxelPos(5, 1, 3), new VoxelPos(7, 1, 3)));
        assertEquals(2, net.rooms().size());
        ScannedRoom west = net.roomContaining(new VoxelPos(5, 1, 3));
        ScannedRoom east = net.roomContaining(new VoxelPos(7, 1, 3));
        assertNotNull(west);
        assertNotNull(east);
        assertEquals(RoomStatus.CLOSED, west.status());
        assertEquals(RoomStatus.CLOSED, east.status());

        // 1. firebox_grate
        assertEquals(Set.of(firebox), west.fireboxPositions());
        // 2. conductive_plate: shared wall -> interior; exterior wall -> shell
        assertEquals(Set.of(sharedPlate), west.conductivePlateInteriorPositions());
        assertEquals(Set.of(westShellPlate), west.conductivePlateShellPositions());
        assertEquals(Set.of(sharedPlate), east.conductivePlateInteriorPositions());
        assertEquals(Set.of(eastShellPlate), east.conductivePlateShellPositions());
        assertTrue(Collections.disjoint(
                west.conductivePlateInteriorPositions(), west.conductivePlateShellPositions()));
        assertTrue(Collections.disjoint(
                east.conductivePlateInteriorPositions(), east.conductivePlateShellPositions()));
        // 3. thermal_louver is represented by the existing direct-grille link
        assertEquals(DeviceRole.THERMAL_LOUVER, world.getDeviceRole(louver));
        assertEquals(1, net.directGrilles().size());
        RoomScanner.GrilleLink louverLink = net.directGrilles().getFirst();
        assertEquals(louver, louverLink.grillePos());
        assertEquals(0.35, louverLink.opening(), 1e-9);
        // 4. evaporator_casing
        assertEquals(Set.of(evaporator), west.evaporatorPositions());
        // 5. steam_piston
        assertEquals(Set.of(piston), west.pistonPositions());
        // 6. pressure_relief_valve
        assertEquals(Set.of(reliefValve), west.reliefValvePositions());
        // 7. condenser_bank
        assertEquals(Set.of(condenser), east.condenserPositions());
        assertTrue(west.condenserPositions().isEmpty());
        // 8. thermal_hearth_bed
        assertEquals(Set.of(hearthBed), west.hearthBedPositions());
        // 9. wall_thermometer mounted on the bounding exterior wall
        assertEquals(Set.of(thermometer), west.thermometerPositions());
        assertTrue(east.thermometerPositions().isEmpty());
    }

    @Test
    void conductivePlateIsClassifiedStrictlyAsInteriorOrShellNeverBoth() {
        InMemoryVoxelWorld world = buildDoubleRoom();
        VoxelPos sharedA = new VoxelPos(6, 2, 2);
        VoxelPos sharedB = new VoxelPos(6, 3, 3);
        VoxelPos westShellPlate = new VoxelPos(0, 2, 2);
        VoxelPos eastShellPlate = new VoxelPos(12, 2, 2);
        setWallDevice(world, sharedA, MaterialTier.T1, DeviceRole.CONDUCTIVE_PLATE);
        setWallDevice(world, sharedB, MaterialTier.T1, DeviceRole.CONDUCTIVE_PLATE);
        setWallDevice(world, westShellPlate, MaterialTier.T1, DeviceRole.CONDUCTIVE_PLATE);
        setWallDevice(world, eastShellPlate, MaterialTier.T1, DeviceRole.CONDUCTIVE_PLATE);

        RoomScanner scanner = new RoomScanner(SimParams.defaults());
        RoomScanner.ScanNetworkResult net = scanner.scanNetwork(world,
                List.of(new VoxelPos(5, 1, 3), new VoxelPos(7, 1, 3)));
        ScannedRoom west = net.roomContaining(new VoxelPos(5, 1, 3));
        ScannedRoom east = net.roomContaining(new VoxelPos(7, 1, 3));
        assertNotNull(west);
        assertNotNull(east);

        assertEquals(Set.of(sharedA, sharedB), west.conductivePlateInteriorPositions());
        assertEquals(Set.of(westShellPlate), west.conductivePlateShellPositions());
        assertEquals(Set.of(sharedA, sharedB), east.conductivePlateInteriorPositions());
        assertEquals(Set.of(eastShellPlate), east.conductivePlateShellPositions());
        assertTrue(Collections.disjoint(
                west.conductivePlateInteriorPositions(), west.conductivePlateShellPositions()));
        assertTrue(Collections.disjoint(
                east.conductivePlateInteriorPositions(), east.conductivePlateShellPositions()));
        assertFalse(west.conductivePlateShellPositions().contains(sharedA));
        assertFalse(east.conductivePlateShellPositions().contains(sharedB));

        // A plate separating a closed room from an adjacent closed (unseeded) cavity is interior;
        // once that cavity is breached the same plate becomes part of the exterior shell.
        InMemoryVoxelWorld adjacent = new InMemoryVoxelWorld();
        fillBoxRoom(adjacent, 1, 1, 1, 3, 3, 3);
        fillBoxRoom(adjacent, 5, 1, 1, 7, 3, 3);
        VoxelPos sharedCavityPlate = new VoxelPos(4, 2, 2);
        setWallDevice(adjacent, sharedCavityPlate, MaterialTier.T1, DeviceRole.CONDUCTIVE_PLATE);

        ScannedRoom closedCavityRoom = scanner.scanRoom(adjacent, new VoxelPos(2, 1, 2));
        assertEquals(RoomStatus.CLOSED, closedCavityRoom.status());
        assertEquals(Set.of(sharedCavityPlate), closedCavityRoom.conductivePlateInteriorPositions());
        assertTrue(closedCavityRoom.conductivePlateShellPositions().isEmpty());

        adjacent.setAir(new VoxelPos(8, 2, 2));
        ScannedRoom openCavityRoom = scanner.scanRoom(adjacent, new VoxelPos(2, 1, 2));
        assertEquals(RoomStatus.CLOSED, openCavityRoom.status());
        assertTrue(openCavityRoom.conductivePlateInteriorPositions().isEmpty());
        assertEquals(Set.of(sharedCavityPlate), openCavityRoom.conductivePlateShellPositions());
    }

    private static InMemoryVoxelWorld buildSkylightRoom(DeviceRole cropRole) {
        InMemoryVoxelWorld world = new InMemoryVoxelWorld();
        // 7x5x3 interior room: x=1..7, y=1..5, z=1..3; roof at y=6
        for (int x = 0; x <= 8; x++) {
            for (int y = 0; y <= 6; y++) {
                for (int z = 0; z <= 4; z++) {
                    if (x == 0 || x == 8 || y == 0 || y == 6 || z == 0 || z == 4) {
                        world.setSolid(new VoxelPos(x, y, z), MaterialTier.T1, false);
                    } else {
                        world.setAir(new VoxelPos(x, y, z));
                    }
                }
            }
        }
        // Clear skylight above (1,1,2)
        world.setDevice(new VoxelPos(1, 1, 2), cropRole);
        world.setSkylightGlass(new VoxelPos(1, 6, 2), MaterialTier.T4);
        // Upper crop/farmland blocks lower one at (2,1,2); upper at (2,3,2) sees sky
        world.setDevice(new VoxelPos(2, 1, 2), cropRole);
        world.setDevice(new VoxelPos(2, 3, 2), cropRole);
        world.setSkylightGlass(new VoxelPos(2, 6, 2), MaterialTier.T4);
        // Solid interior block above (3,1,2)
        world.setDevice(new VoxelPos(3, 1, 2), cropRole);
        world.setSolid(new VoxelPos(3, 4, 2), MaterialTier.T1, false);
        world.setSkylightGlass(new VoxelPos(3, 6, 2), MaterialTier.T4);
        // Tinted (non-skylight) T4 glass roof above (4,1,2)
        world.setDevice(new VoxelPos(4, 1, 2), cropRole);
        world.setSolid(new VoxelPos(4, 6, 2), MaterialTier.T4, false);
        // Skylight glass with opaque block above roof at (5,8,2) over (5,1,2)
        world.setDevice(new VoxelPos(5, 1, 2), cropRole);
        world.setSkylightGlass(new VoxelPos(5, 6, 2), MaterialTier.T4);
        world.setSolid(new VoxelPos(5, 8, 2), MaterialTier.T1, false);
        // Solid roof without any skylight glass above (6,1,2)
        world.setDevice(new VoxelPos(6, 1, 2), cropRole);
        return world;
    }

    @Test
    void farmlandCropSkylightsMatchLegacyBedGlassSolidAndObstructionRulesPerBlock() {
        VoxelPos clearPos = new VoxelPos(1, 1, 2);
        VoxelPos lowerPos = new VoxelPos(2, 1, 2);
        VoxelPos upperPos = new VoxelPos(2, 3, 2);
        VoxelPos solidBlockedPos = new VoxelPos(3, 1, 2);
        VoxelPos tintedRoofPos = new VoxelPos(4, 1, 2);
        VoxelPos roofCoveredPos = new VoxelPos(5, 1, 2);
        VoxelPos unglazedPos = new VoxelPos(6, 1, 2);

        RoomScanner scanner = new RoomScanner(SimParams.defaults());
        ScannedRoom farmlandRoom = scanner.scanRoom(
                buildSkylightRoom(DeviceRole.FARMLAND_CROP), clearPos);
        ScannedRoom legacyBedRoom = scanner.scanRoom(
                buildSkylightRoom(DeviceRole.CROP_BED), clearPos);

        assertEquals(RoomStatus.CLOSED, farmlandRoom.status());
        assertEquals(RoomStatus.CLOSED, legacyBedRoom.status());
        assertTrue(farmlandRoom.bedSkylights().isEmpty());
        assertTrue(legacyBedRoom.farmlandSkylights().isEmpty());
        assertEquals(7, farmlandRoom.farmlandSkylights().size());
        assertEquals(legacyBedRoom.bedSkylights().keySet(),
                farmlandRoom.farmlandSkylights().keySet());

        // Every farmland block follows exactly the same glass/solid/obstruction rules as legacy beds.
        for (VoxelPos pos : legacyBedRoom.bedSkylights().keySet()) {
            SkylightResult expected = legacyBedRoom.bedSkylights().get(pos);
            SkylightResult actual = farmlandRoom.farmlandSkylights().get(pos);
            assertNotNull(actual, "missing farmland skylight result at " + pos);
            assertEquals(expected.seesSky(), actual.seesSky(), "seesSky mismatch at " + pos);
            assertEquals(expected.multiplier(), actual.multiplier(), 1e-9,
                    "multiplier mismatch at " + pos);
            assertEquals(expected.blockerPos(), actual.blockerPos(), "blocker mismatch at " + pos);
            assertEquals(expected.reason(), actual.reason(), "reason mismatch at " + pos);
            assertEquals(expected.bedPos(), actual.bedPos(), "bedPos mismatch at " + pos);
        }

        SkylightResult clear = farmlandRoom.farmlandSkylights().get(clearPos);
        assertTrue(clear.seesSky());
        assertEquals(1.0, clear.multiplier(), 1e-9);
        assertNull(clear.blockerPos());

        SkylightResult lower = farmlandRoom.farmlandSkylights().get(lowerPos);
        assertFalse(lower.seesSky());
        assertEquals(0.15, lower.multiplier(), 1e-9);
        assertEquals(upperPos, lower.blockerPos());
        assertTrue(farmlandRoom.farmlandSkylights().get(upperPos).seesSky());

        SkylightResult solidBlocked = farmlandRoom.farmlandSkylights().get(solidBlockedPos);
        assertFalse(solidBlocked.seesSky());
        assertEquals(0.15, solidBlocked.multiplier(), 1e-9);
        assertEquals(new VoxelPos(3, 4, 2), solidBlocked.blockerPos());

        SkylightResult tintedRoof = farmlandRoom.farmlandSkylights().get(tintedRoofPos);
        assertFalse(tintedRoof.seesSky());
        assertEquals(0.15, tintedRoof.multiplier(), 1e-9);
        assertEquals(new VoxelPos(4, 6, 2), tintedRoof.blockerPos());

        SkylightResult roofCovered = farmlandRoom.farmlandSkylights().get(roofCoveredPos);
        assertFalse(roofCovered.seesSky());
        assertEquals(0.15, roofCovered.multiplier(), 1e-9);
        assertEquals(new VoxelPos(5, 8, 2), roofCovered.blockerPos());

        SkylightResult unglazed = farmlandRoom.farmlandSkylights().get(unglazedPos);
        assertFalse(unglazed.seesSky());
        assertEquals(0.15, unglazed.multiplier(), 1e-9);
        assertEquals(new VoxelPos(6, 6, 2), unglazed.blockerPos());
    }

    @Test
    void thermalMassBrickCountIncrementsEffectiveHeatCapacity() {
        InMemoryVoxelWorld plainWorld = new InMemoryVoxelWorld();
        fillBoxRoom(plainWorld, 1, 1, 1, 4, 3, 4); // 48 interior voxels
        InMemoryVoxelWorld brickWorld = new InMemoryVoxelWorld();
        fillBoxRoom(brickWorld, 1, 1, 1, 4, 3, 4);

        List<VoxelPos> bricks = List.of(
                new VoxelPos(1, 1, 1),
                new VoxelPos(2, 1, 1),
                new VoxelPos(3, 1, 1),
                new VoxelPos(4, 1, 1),
                new VoxelPos(1, 2, 2)
        );
        for (VoxelPos brick : bricks) {
            brickWorld.setDevice(brick, DeviceRole.THERMAL_MASS_BRICK);
        }

        SimParams params = SimParams.defaults();
        RoomScanner scanner = new RoomScanner(params);
        ScannedRoom plain = scanner.scanRoom(plainWorld, new VoxelPos(1, 1, 1));
        ScannedRoom withBricks = scanner.scanRoom(brickWorld, new VoxelPos(1, 1, 1));

        assertEquals(RoomStatus.CLOSED, plain.status());
        assertEquals(RoomStatus.CLOSED, withBricks.status());
        assertEquals(0, plain.thermalMassBrickCount());
        assertEquals(bricks.size(), withBricks.thermalMassBrickCount());
        assertEquals(plain.voxels().size(), withBricks.voxels().size());

        double perVoxel = params.heatCapacityPerVoxel();
        double cSolid = params.steamParams().solidThermalMassPerBrick();
        int volume = withBricks.voxels().size();
        double baseline = plain.effectiveHeatCapacityU(params);
        double withBricksCapacity = withBricks.effectiveHeatCapacityU(params);
        assertEquals(perVoxel * volume, baseline, 1e-9);
        assertEquals(perVoxel * volume + bricks.size() * cSolid, withBricksCapacity, 1e-9);
        assertEquals(bricks.size() * cSolid, withBricksCapacity - baseline, 1e-9,
                "each brick adds exactly C_solid");
        assertTrue(withBricksCapacity > baseline);
    }

    @Test
    void legacyConstructorsAndSimpleLeaveV05FieldsAtDefaults() {
        ScannedRoom simple = ScannedRoom.simple(
                RoomStatus.CLOSED, Set.of(new VoxelPos(1, 1, 1)), 6, 6, 0.24);
        assertEquals(0, simple.thermalMassBrickCount());
        assertTrue(simple.fireboxPositions().isEmpty());
        assertTrue(simple.evaporatorPositions().isEmpty());
        assertTrue(simple.condenserPositions().isEmpty());
        assertTrue(simple.pistonPositions().isEmpty());
        assertTrue(simple.reliefValvePositions().isEmpty());
        assertTrue(simple.hearthBedPositions().isEmpty());
        assertTrue(simple.thermometerPositions().isEmpty());
        assertTrue(simple.conductivePlateInteriorPositions().isEmpty());
        assertTrue(simple.conductivePlateShellPositions().isEmpty());
        assertTrue(simple.farmlandSkylights().isEmpty());

        ScannedRoom legacy = new ScannedRoom(
                RoomStatus.BREACHED, Set.of(new VoxelPos(2, 2, 2)), new VoxelPos(2, 2, 2),
                12, 12, 1.0, 0, 0, Map.of(), Map.of(), Set.of(), Set.of(), List.of("legacy"));
        assertEquals(0, legacy.thermalMassBrickCount());
        assertTrue(legacy.fireboxPositions().isEmpty());
        assertTrue(legacy.evaporatorPositions().isEmpty());
        assertTrue(legacy.condenserPositions().isEmpty());
        assertTrue(legacy.pistonPositions().isEmpty());
        assertTrue(legacy.reliefValvePositions().isEmpty());
        assertTrue(legacy.hearthBedPositions().isEmpty());
        assertTrue(legacy.thermometerPositions().isEmpty());
        assertTrue(legacy.conductivePlateInteriorPositions().isEmpty());
        assertTrue(legacy.conductivePlateShellPositions().isEmpty());
        assertTrue(legacy.farmlandSkylights().isEmpty());
    }

    @Test
    void floorConductivePlateInsideRoomBelongsToNeitherPlateChannel() {
        RoomScanner scanner = new RoomScanner(SimParams.defaults());

        InMemoryVoxelWorld singleRoom = new InMemoryVoxelWorld();
        fillBoxRoom(singleRoom, 1, 1, 1, 4, 3, 4);
        VoxelPos floorPlate = new VoxelPos(2, 1, 2);
        singleRoom.setDevice(floorPlate, DeviceRole.CONDUCTIVE_PLATE);
        ScannedRoom single = scanner.scanRoom(singleRoom, new VoxelPos(1, 1, 1));
        assertEquals(RoomStatus.CLOSED, single.status());
        assertFalse(single.conductivePlateInteriorPositions().contains(floorPlate));
        assertFalse(single.conductivePlateShellPositions().contains(floorPlate));
        assertTrue(single.conductivePlateInteriorPositions().isEmpty());
        assertTrue(single.conductivePlateShellPositions().isEmpty());

        InMemoryVoxelWorld doubleRoom = buildDoubleRoom();
        VoxelPos floorInWest = new VoxelPos(3, 1, 3);
        VoxelPos sharedPlate = new VoxelPos(6, 2, 2);
        doubleRoom.setDevice(floorInWest, DeviceRole.CONDUCTIVE_PLATE);
        setWallDevice(doubleRoom, sharedPlate, MaterialTier.T1, DeviceRole.CONDUCTIVE_PLATE);
        RoomScanner.ScanNetworkResult net = scanner.scanNetwork(doubleRoom,
                List.of(new VoxelPos(5, 1, 3), new VoxelPos(7, 1, 3)));
        ScannedRoom west = net.roomContaining(new VoxelPos(5, 1, 3));
        ScannedRoom east = net.roomContaining(new VoxelPos(7, 1, 3));
        assertNotNull(west);
        assertNotNull(east);
        assertEquals(Set.of(sharedPlate), west.conductivePlateInteriorPositions());
        assertFalse(west.conductivePlateInteriorPositions().contains(floorInWest));
        assertFalse(west.conductivePlateShellPositions().contains(floorInWest));
        assertTrue(west.conductivePlateShellPositions().isEmpty());
        assertEquals(Set.of(sharedPlate), east.conductivePlateInteriorPositions());
        assertTrue(east.conductivePlateShellPositions().isEmpty());
        assertNetworkPlateChannelsDisjoint(net.rooms());
    }

    @Test
    void cornerAndJunctionPlatesAreClassifiedConsistentlyNetworkWide() {
        RoomScanner scanner = new RoomScanner(SimParams.defaults());

        // Two CLOSED rooms meet at one corner plate block (west face and north face).
        VoxelPos cornerPlate = new VoxelPos(2, 2, 2);
        InMemoryVoxelWorld cornerWorld = buildTwoRoomCornerPlateWorld(cornerPlate);
        VoxelPos cornerSeedA = new VoxelPos(1, 1, 2);
        VoxelPos cornerSeedB = new VoxelPos(2, 1, 1);
        RoomScanner.ScanNetworkResult cornerNet = scanner.scanNetwork(
                cornerWorld, List.of(cornerSeedA, cornerSeedB));
        assertEquals(2, cornerNet.rooms().size());
        ScannedRoom cornerA = cornerNet.roomContaining(cornerSeedA);
        ScannedRoom cornerB = cornerNet.roomContaining(cornerSeedB);
        assertNotNull(cornerA);
        assertNotNull(cornerB);
        assertEquals(RoomStatus.CLOSED, cornerA.status());
        assertEquals(RoomStatus.CLOSED, cornerB.status());
        assertEquals(Set.of(cornerPlate), cornerA.conductivePlateInteriorPositions());
        assertEquals(Set.of(cornerPlate), cornerB.conductivePlateInteriorPositions());
        assertFalse(cornerA.conductivePlateShellPositions().contains(cornerPlate));
        assertFalse(cornerB.conductivePlateShellPositions().contains(cornerPlate));
        assertNetworkPlateChannelsDisjoint(cornerNet.rooms());

        // Single-room scanRoom must inspect all 6 faces: the same corner plate touches
        // Room A and the perpendicular adjacent closed (unseeded) cavity B.
        ScannedRoom cornerSingleScan = scanner.scanRoom(cornerWorld, cornerSeedA);
        assertEquals(RoomStatus.CLOSED, cornerSingleScan.status());
        assertEquals(Set.of(cornerPlate), cornerSingleScan.conductivePlateInteriorPositions());
        assertFalse(cornerSingleScan.conductivePlateShellPositions().contains(cornerPlate));
        assertTrue(cornerSingleScan.conductivePlateShellPositions().isEmpty());

        // Three CLOSED rooms meet at one junction plate block (west, east, and north faces).
        VoxelPos junctionPlate = new VoxelPos(2, 2, 2);
        InMemoryVoxelWorld junctionWorld = buildThreeRoomJunctionPlateWorld(junctionPlate);
        VoxelPos seedA = new VoxelPos(1, 1, 2);
        VoxelPos seedB = new VoxelPos(3, 1, 2);
        VoxelPos seedC = new VoxelPos(2, 1, 1);
        RoomScanner.ScanNetworkResult junctionNet = scanner.scanNetwork(
                junctionWorld, List.of(seedA, seedB, seedC));
        assertEquals(3, junctionNet.rooms().size());
        ScannedRoom junctionA = junctionNet.roomContaining(seedA);
        ScannedRoom junctionB = junctionNet.roomContaining(seedB);
        ScannedRoom junctionC = junctionNet.roomContaining(seedC);
        assertNotNull(junctionA);
        assertNotNull(junctionB);
        assertNotNull(junctionC);
        assertEquals(RoomStatus.CLOSED, junctionA.status());
        assertEquals(RoomStatus.CLOSED, junctionB.status());
        assertEquals(RoomStatus.CLOSED, junctionC.status());
        assertEquals(Set.of(junctionPlate), junctionA.conductivePlateInteriorPositions());
        assertEquals(Set.of(junctionPlate), junctionB.conductivePlateInteriorPositions());
        assertEquals(Set.of(junctionPlate), junctionC.conductivePlateInteriorPositions());
        assertFalse(junctionA.conductivePlateShellPositions().contains(junctionPlate));
        assertFalse(junctionB.conductivePlateShellPositions().contains(junctionPlate));
        assertFalse(junctionC.conductivePlateShellPositions().contains(junctionPlate));
        assertNetworkPlateChannelsDisjoint(junctionNet.rooms());
    }

    @Test
    void conductivePlateAccountingClassifyUsesInteriorPrecedence() {
        assertEquals(ConductivePlateAccounting.SHARED_INTERIOR_WALL,
                ConductivePlateAccounting.classify(true, true),
                "a plate separating two closed rooms wins even when it also faces exterior");
        assertEquals(ConductivePlateAccounting.SHARED_INTERIOR_WALL,
                ConductivePlateAccounting.classify(true, false));
        assertEquals(ConductivePlateAccounting.EXTERIOR_SHELL,
                ConductivePlateAccounting.classify(false, true));
        assertThrows(IllegalArgumentException.class,
                () -> ConductivePlateAccounting.classify(false, false),
                "a plate that is neither shared interior nor exterior shell is rejected");
    }

    @Test
    void thermalLouverToUnseededClosedCavityIsInsulatedSharedWallNotExterior() {
        InMemoryVoxelWorld world = new InMemoryVoxelWorld();
        // Two closed rooms sharing a wall at x=4; only room A is seeded.
        fillBoxRoom(world, 1, 1, 1, 3, 3, 3);
        fillBoxRoom(world, 5, 1, 1, 7, 3, 3);
        VoxelPos louver = new VoxelPos(4, 2, 2);
        world.setGrille(louver, Direction6.EAST, 0.5);
        RoomScanner scanner = new RoomScanner(SimParams.defaults());
        RoomScanner.ScanNetworkResult net = scanner.scanNetwork(world, List.of(new VoxelPos(2, 1, 2)));
        assertEquals(1, net.rooms().size(), "unseeded closed cavity must not be invented as a room");
        ScannedRoom roomA = net.roomContaining(new VoxelPos(2, 1, 2));
        assertNotNull(roomA);
        assertEquals(RoomStatus.CLOSED, roomA.status());
        // The louver is a shared wall to an unseeded closed cavity: 0 passive conductance,
        // not counted as an exposed exterior face and not given a bogus room link.
        assertTrue(net.directGrilles().isEmpty(),
                "louver to unseeded cavity must not emit a directGrille link with an invalid room index");
        assertEquals(6 * 9 - 9, roomA.exposedFaces(),
                "shared louver face must not be charged as exterior envelope");
        assertEquals((6 * 9 - 9) * MaterialTier.T1.conductancePerFace(), roomA.exposedConductance(), 1e-9,
                "shared louver face must contribute zero passive exterior conductance");
        assertTrue(Collections.disjoint(roomA.conductivePlateInteriorPositions(),
                roomA.conductivePlateShellPositions()));
    }

    @Test
    void classifyNetworkPlatesCountsEachPhysicalPlateExactlyOnce() {
        RoomScanner scanner = new RoomScanner(SimParams.defaults());

        // 2-room shared wall: both rooms report the same plate; two exterior shell plates flank it.
        InMemoryVoxelWorld sharedWorld = buildDoubleRoom();
        VoxelPos sharedPlate = new VoxelPos(6, 2, 2);
        VoxelPos westShellPlate = new VoxelPos(0, 2, 2);
        VoxelPos eastShellPlate = new VoxelPos(12, 2, 2);
        setWallDevice(sharedWorld, sharedPlate, MaterialTier.T1, DeviceRole.CONDUCTIVE_PLATE);
        setWallDevice(sharedWorld, westShellPlate, MaterialTier.T1, DeviceRole.CONDUCTIVE_PLATE);
        setWallDevice(sharedWorld, eastShellPlate, MaterialTier.T1, DeviceRole.CONDUCTIVE_PLATE);
        RoomScanner.ScanNetworkResult sharedNet = scanner.scanNetwork(sharedWorld,
                List.of(new VoxelPos(5, 1, 3), new VoxelPos(7, 1, 3)));
        assertEquals(2, plateOccurrences(sharedNet.rooms(), sharedPlate),
                "both rooms border the shared plate");
        Map<VoxelPos, ConductivePlateAccounting> sharedPlates =
                ConductivePlateAccounting.classifyNetworkPlates(sharedNet.rooms());
        assertEquals(3, sharedPlates.size(), "each physical plate keyed once");
        assertEquals(ConductivePlateAccounting.SHARED_INTERIOR_WALL, sharedPlates.get(sharedPlate));
        assertEquals(ConductivePlateAccounting.EXTERIOR_SHELL, sharedPlates.get(westShellPlate));
        assertEquals(ConductivePlateAccounting.EXTERIOR_SHELL, sharedPlates.get(eastShellPlate));

        // 3-room junction: all three rooms report the junction plate, still counted once.
        VoxelPos junctionPlate = new VoxelPos(2, 2, 2);
        InMemoryVoxelWorld junctionWorld = buildThreeRoomJunctionPlateWorld(junctionPlate);
        RoomScanner.ScanNetworkResult junctionNet = scanner.scanNetwork(junctionWorld,
                List.of(new VoxelPos(1, 1, 2), new VoxelPos(3, 1, 2), new VoxelPos(2, 1, 1)));
        assertEquals(3, plateOccurrences(junctionNet.rooms(), junctionPlate),
                "all three rooms border the junction plate");
        Map<VoxelPos, ConductivePlateAccounting> junctionPlates =
                ConductivePlateAccounting.classifyNetworkPlates(junctionNet.rooms());
        assertEquals(1, junctionPlates.size(), "junction plate must not be triple counted");
        assertEquals(ConductivePlateAccounting.SHARED_INTERIOR_WALL, junctionPlates.get(junctionPlate));

        // Corner plate touching exterior: two closed rooms share it; interior wins.
        VoxelPos cornerPlate = new VoxelPos(2, 2, 2);
        InMemoryVoxelWorld cornerWorld = buildTwoRoomCornerPlateWorld(cornerPlate);
        RoomScanner.ScanNetworkResult cornerNet = scanner.scanNetwork(cornerWorld,
                List.of(new VoxelPos(1, 1, 2), new VoxelPos(2, 1, 1)));
        assertEquals(2, plateOccurrences(cornerNet.rooms(), cornerPlate));
        Map<VoxelPos, ConductivePlateAccounting> cornerPlates =
                ConductivePlateAccounting.classifyNetworkPlates(cornerNet.rooms());
        assertEquals(1, cornerPlates.size());
        assertEquals(ConductivePlateAccounting.SHARED_INTERIOR_WALL, cornerPlates.get(cornerPlate),
                "corner plate separating closed rooms keeps interior precedence");
        assertTrue(cornerPlates.keySet().stream().allMatch(cornerPlate::equals),
                "only the corner plate is classified");
    }

    @Test
    void sharedWallSingleOwnerComponentsAreOwnedByExactlyOneRoomRegardlessOfSeedOrder() {
        InMemoryVoxelWorld world = buildDoubleRoom();
        VoxelPos firebox = new VoxelPos(6, 2, 2);
        VoxelPos evaporator = new VoxelPos(6, 2, 3);
        VoxelPos piston = new VoxelPos(6, 2, 4);
        VoxelPos reliefValve = new VoxelPos(6, 3, 2);
        VoxelPos condenser = new VoxelPos(6, 3, 3);
        VoxelPos hearthBed = new VoxelPos(6, 3, 4);
        VoxelPos thermometer = new VoxelPos(6, 4, 2);
        setWallDevice(world, firebox, MaterialTier.T1, DeviceRole.FIREBOX_GRATE);
        setWallDevice(world, evaporator, MaterialTier.T1, DeviceRole.EVAPORATOR_CASING);
        setWallDevice(world, piston, MaterialTier.T1, DeviceRole.STEAM_PISTON);
        setWallDevice(world, reliefValve, MaterialTier.T1, DeviceRole.PRESSURE_RELIEF_VALVE);
        setWallDevice(world, condenser, MaterialTier.T1, DeviceRole.CONDENSER_BANK);
        setWallDevice(world, hearthBed, MaterialTier.T1, DeviceRole.THERMAL_HEARTH_BED);
        setWallDevice(world, thermometer, MaterialTier.T1, DeviceRole.WALL_THERMOMETER);

        VoxelPos westSeed = new VoxelPos(5, 1, 3);
        VoxelPos eastSeed = new VoxelPos(7, 1, 3);
        RoomScanner scanner = new RoomScanner(SimParams.defaults());

        for (List<VoxelPos> seeds : List.of(
                List.of(westSeed, eastSeed),
                List.of(eastSeed, westSeed))) {
            RoomScanner.ScanNetworkResult net = scanner.scanNetwork(world, seeds);
            assertEquals(2, net.rooms().size());
            ScannedRoom west = net.roomContaining(westSeed);
            ScannedRoom east = net.roomContaining(eastSeed);
            assertNotNull(west);
            assertNotNull(east);
            assertTrue(west.minCoord().compareTo(east.minCoord()) < 0);
            assertEquals(Set.of(firebox), west.fireboxPositions());
            assertEquals(Set.of(evaporator), west.evaporatorPositions());
            assertEquals(Set.of(piston), west.pistonPositions());
            assertEquals(Set.of(reliefValve), west.reliefValvePositions());
            assertEquals(Set.of(condenser), west.condenserPositions());
            assertEquals(Set.of(hearthBed), west.hearthBedPositions());
            assertEquals(Set.of(thermometer), west.thermometerPositions());
            assertTrue(east.fireboxPositions().isEmpty());
            assertTrue(east.evaporatorPositions().isEmpty());
            assertTrue(east.pistonPositions().isEmpty());
            assertTrue(east.reliefValvePositions().isEmpty());
            assertTrue(east.condenserPositions().isEmpty());
            assertTrue(east.hearthBedPositions().isEmpty());
            assertTrue(east.thermometerPositions().isEmpty());

            int fireboxOccurrences = 0;
            int evaporatorOccurrences = 0;
            for (ScannedRoom room : net.rooms()) {
                if (room.fireboxPositions().contains(firebox)) {
                    fireboxOccurrences++;
                }
                if (room.evaporatorPositions().contains(evaporator)) {
                    evaporatorOccurrences++;
                }
            }
            assertEquals(1, fireboxOccurrences);
            assertEquals(1, evaporatorOccurrences);
        }
    }

    @Test
    void scannedRoomDefensivelyCopiesCollectionsAndRejectsOverlappingPlateSets() {
        VoxelPos v1 = new VoxelPos(1, 1, 1);
        VoxelPos v2 = new VoxelPos(2, 2, 2);
        VoxelPos v3 = new VoxelPos(3, 3, 3);
        SkylightResult sky = new SkylightResult(v1, true, 1.0, "见天", null);
        ClearanceResult clearance = new ClearanceResult(v1, true, null);

        Set<VoxelPos> voxels = new HashSet<>(Set.of(v1));
        Map<VoxelPos, SkylightResult> bedSkylights = new HashMap<>(Map.of(v1, sky));
        Map<VoxelPos, ClearanceResult> smelterClearances = new HashMap<>(Map.of(v1, clearance));
        Set<VoxelPos> burners = new HashSet<>(Set.of(v1));
        Set<VoxelPos> dryers = new HashSet<>(Set.of(v1));
        List<String> diagnostics = new ArrayList<>(List.of("diag"));
        Set<VoxelPos> fireboxes = new HashSet<>(Set.of(v1));
        Set<VoxelPos> evaporators = new HashSet<>(Set.of(v1));
        Set<VoxelPos> condensers = new HashSet<>(Set.of(v1));
        Set<VoxelPos> pistons = new HashSet<>(Set.of(v1));
        Set<VoxelPos> reliefValves = new HashSet<>(Set.of(v1));
        Set<VoxelPos> hearthBeds = new HashSet<>(Set.of(v1));
        Set<VoxelPos> thermometers = new HashSet<>(Set.of(v1));
        Set<VoxelPos> plateInterior = new HashSet<>(Set.of(v1));
        Set<VoxelPos> plateShell = new HashSet<>(Set.of(v2));
        Map<VoxelPos, SkylightResult> farmlandSkylights = new HashMap<>(Map.of(v1, sky));

        ScannedRoom room = new ScannedRoom(
                RoomStatus.CLOSED, voxels, v1, 6, 6, 0.24, 0, 0,
                bedSkylights, smelterClearances, burners, dryers, diagnostics,
                2,
                fireboxes, evaporators, condensers, pistons, reliefValves,
                hearthBeds, thermometers, plateInterior, plateShell, farmlandSkylights);

        voxels.add(v2);
        burners.add(v2);
        dryers.add(v2);
        bedSkylights.put(v2, sky);
        smelterClearances.put(v2, clearance);
        diagnostics.add("mutated");
        fireboxes.add(v2);
        evaporators.add(v2);
        condensers.add(v2);
        pistons.add(v2);
        reliefValves.add(v2);
        hearthBeds.add(v2);
        thermometers.add(v2);
        plateInterior.add(v2);
        plateShell.add(v3);
        farmlandSkylights.clear();

        assertEquals(Set.of(v1), room.voxels());
        assertEquals(Map.of(v1, sky), room.bedSkylights());
        assertEquals(Map.of(v1, clearance), room.smelterClearances());
        assertEquals(Set.of(v1), room.burnerPositions());
        assertEquals(Set.of(v1), room.dryerPositions());
        assertEquals(List.of("diag"), room.diagnostics());
        assertEquals(2, room.thermalMassBrickCount());
        assertEquals(Set.of(v1), room.fireboxPositions());
        assertEquals(Set.of(v1), room.evaporatorPositions());
        assertEquals(Set.of(v1), room.condenserPositions());
        assertEquals(Set.of(v1), room.pistonPositions());
        assertEquals(Set.of(v1), room.reliefValvePositions());
        assertEquals(Set.of(v1), room.hearthBedPositions());
        assertEquals(Set.of(v1), room.thermometerPositions());
        assertEquals(Set.of(v1), room.conductivePlateInteriorPositions());
        assertEquals(Set.of(v2), room.conductivePlateShellPositions());
        assertEquals(Map.of(v1, sky), room.farmlandSkylights());

        assertThrows(UnsupportedOperationException.class, () -> room.voxels().add(v2));
        assertThrows(UnsupportedOperationException.class, () -> room.fireboxPositions().add(v2));
        assertThrows(UnsupportedOperationException.class, () -> room.bedSkylights().clear());
        assertThrows(UnsupportedOperationException.class, () -> room.diagnostics().add("x"));

        Set<VoxelPos> legacyVoxels = new HashSet<>(Set.of(v1));
        List<String> legacyDiagnostics = new ArrayList<>(List.of("legacy"));
        ScannedRoom legacy = new ScannedRoom(
                RoomStatus.BREACHED, legacyVoxels, v1, 6, 6, 0.0, 0, 0,
                Map.of(), Map.of(), Set.of(), Set.of(), legacyDiagnostics);
        legacyVoxels.add(v2);
        legacyDiagnostics.add("changed");
        assertEquals(Set.of(v1), legacy.voxels());
        assertEquals(List.of("legacy"), legacy.diagnostics());

        ScannedRoom nullCollections = new ScannedRoom(
                RoomStatus.BREACHED, null, v1, 0, 0, 0.0, 0, 0,
                null, null, null, null, null,
                0, null, null, null, null, null, null, null, null, null, null);
        assertTrue(nullCollections.voxels().isEmpty());
        assertTrue(nullCollections.bedSkylights().isEmpty());
        assertTrue(nullCollections.smelterClearances().isEmpty());
        assertTrue(nullCollections.burnerPositions().isEmpty());
        assertTrue(nullCollections.dryerPositions().isEmpty());
        assertTrue(nullCollections.diagnostics().isEmpty());
        assertTrue(nullCollections.fireboxPositions().isEmpty());
        assertTrue(nullCollections.evaporatorPositions().isEmpty());
        assertTrue(nullCollections.condenserPositions().isEmpty());
        assertTrue(nullCollections.pistonPositions().isEmpty());
        assertTrue(nullCollections.reliefValvePositions().isEmpty());
        assertTrue(nullCollections.hearthBedPositions().isEmpty());
        assertTrue(nullCollections.thermometerPositions().isEmpty());
        assertTrue(nullCollections.conductivePlateInteriorPositions().isEmpty());
        assertTrue(nullCollections.conductivePlateShellPositions().isEmpty());
        assertTrue(nullCollections.farmlandSkylights().isEmpty());

        assertThrows(IllegalArgumentException.class, () -> new ScannedRoom(
                RoomStatus.CLOSED, Set.of(v1), v1, 6, 6, 0.24, 0, 0,
                Map.of(), Map.of(), Set.of(), Set.of(), List.of(),
                0, Set.of(), Set.of(), Set.of(), Set.of(), Set.of(), Set.of(), Set.of(),
                Set.of(v3), Set.of(v3), Map.of()));
    }

    @Test
    void conductivePlateExposedConductanceAccumulatesExactFaceCharges() {
        RoomScanner scanner = new RoomScanner(SimParams.defaults());
        double faceG = MaterialTier.T1.conductancePerFace();

        // 2-room corner plate: both perpendicular room faces charge one T1 face each.
        VoxelPos cornerPlate = new VoxelPos(2, 2, 2);
        InMemoryVoxelWorld cornerWorld = buildTwoRoomCornerPlateWorld(cornerPlate);
        RoomScanner.ScanNetworkResult cornerNet = scanner.scanNetwork(cornerWorld,
                List.of(new VoxelPos(1, 1, 2), new VoxelPos(2, 1, 1)));
        assertEquals(2, cornerNet.rooms().size());
        for (ScannedRoom room : cornerNet.rooms()) {
            assertEquals(faceG, room.conductivePlateExposedConductance(), 1e-12,
                    "corner room must accumulate exactly its plate face charge");
            assertEquals(faceG, room.conductivePlateFaceCharges().get(cornerPlate), 1e-12);
            assertTrue(room.conductivePlateFaceCharges().keySet().stream().allMatch(cornerPlate::equals));
        }

        // 3-room junction plate: only the room whose opposite face is a wall is charged.
        VoxelPos junctionPlate = new VoxelPos(2, 2, 2);
        InMemoryVoxelWorld junctionWorld = buildThreeRoomJunctionPlateWorld(junctionPlate);
        VoxelPos seedA = new VoxelPos(1, 1, 2);
        VoxelPos seedB = new VoxelPos(3, 1, 2);
        VoxelPos seedC = new VoxelPos(2, 1, 1);
        RoomScanner.ScanNetworkResult junctionNet = scanner.scanNetwork(junctionWorld,
                List.of(seedA, seedB, seedC));
        assertEquals(3, junctionNet.rooms().size());
        assertEquals(0.0, junctionNet.roomContaining(seedA).conductivePlateExposedConductance(), 0.0);
        assertEquals(0.0, junctionNet.roomContaining(seedB).conductivePlateExposedConductance(), 0.0);
        ScannedRoom junctionC = junctionNet.roomContaining(seedC);
        assertEquals(faceG, junctionC.conductivePlateExposedConductance(), 1e-12);
        assertEquals(Map.of(junctionPlate, faceG), junctionC.conductivePlateFaceCharges());

        // Legacy constructors default the new fields to 0.0 / empty map.
        VoxelPos v = new VoxelPos(1, 1, 1);
        ScannedRoom legacy13 = new ScannedRoom(
                RoomStatus.CLOSED, Set.of(v), v, 6, 6, 0.48, 0, 0,
                Map.of(), Map.of(), Set.of(), Set.of(), List.of());
        assertEquals(0.0, legacy13.conductivePlateExposedConductance(), 0.0);
        assertTrue(legacy13.conductivePlateFaceCharges().isEmpty());
        ScannedRoom legacy24 = new ScannedRoom(
                RoomStatus.CLOSED, Set.of(v), v, 6, 6, 0.48, 0, 0,
                Map.of(), Map.of(), Set.of(), Set.of(), List.of(),
                0, Set.of(), Set.of(), Set.of(), Set.of(), Set.of(), Set.of(), Set.of(),
                Set.of(), Set.of(), Map.of());
        assertEquals(0.0, legacy24.conductivePlateExposedConductance(), 0.0);
        assertTrue(legacy24.conductivePlateFaceCharges().isEmpty());
        ScannedRoom withDouble = new ScannedRoom(
                RoomStatus.CLOSED, Set.of(v), v, 6, 6, 0.48, 0, 0,
                Map.of(), Map.of(), Set.of(), Set.of(), List.of(),
                0, Set.of(), Set.of(), Set.of(), Set.of(), Set.of(), Set.of(), Set.of(),
                Set.of(), Set.of(), Map.of(), 0.24);
        assertEquals(0.24, withDouble.conductivePlateExposedConductance(), 0.0);
        assertTrue(withDouble.conductivePlateFaceCharges().isEmpty());
    }
}
