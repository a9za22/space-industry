package com.spaceindustry.core;

import com.spaceindustry.core.config.MaterialTier;
import com.spaceindustry.core.config.SimParams;
import com.spaceindustry.core.spatial.RoomScanner;
import com.spaceindustry.core.spatial.RoomStatus;
import com.spaceindustry.core.spatial.ScannedRoom;
import com.spaceindustry.core.spatial.SkylightResult;
import com.spaceindustry.core.world.DeviceRole;
import com.spaceindustry.core.world.Direction6;
import com.spaceindustry.core.world.InMemoryVoxelWorld;
import com.spaceindustry.core.world.VoxelPos;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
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

        int volume = withBricks.voxels().size();
        double cSolid = params.steamParams().solidThermalMassPerBrick();
        double baseCapacity = 1.2 * volume;
        double effectiveCapacity = baseCapacity
                + withBricks.thermalMassBrickCount() * cSolid;
        assertEquals(1.2 * volume + bricks.size() * cSolid, effectiveCapacity, 1e-9);
        assertEquals(1.2 * plain.voxels().size(), baseCapacity,
                "baseline heat capacity must be 1.2 * V");
        assertTrue(effectiveCapacity > baseCapacity);
        assertEquals(baseCapacity + bricks.size() * cSolid,
                effectiveCapacity, 1e-9, "each brick adds exactly C_solid");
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
}
