package com.spaceindustry.core;

import com.spaceindustry.core.config.MaterialTier;
import com.spaceindustry.core.config.SimParams;
import com.spaceindustry.core.spatial.RoomScanner;
import com.spaceindustry.core.spatial.RoomStatus;
import com.spaceindustry.core.spatial.ScannedRoom;
import com.spaceindustry.core.spatial.SkylightResult;
import com.spaceindustry.core.world.CellKind;
import com.spaceindustry.core.world.DeviceRole;
import com.spaceindustry.core.world.Direction6;
import com.spaceindustry.core.world.InMemoryVoxelWorld;
import com.spaceindustry.core.world.VoxelPos;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class T07AndT11SpatialScannerCoreTest {

    public static InMemoryVoxelWorld buildSection7DoubleRoom() {
        InMemoryVoxelWorld world = new InMemoryVoxelWorld();
        // Outer shell x=0..12, y=0..5, z=0..6, shared wall x=6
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
        // Greenhouse roof glass x=8..11, z=1..5 (20 blocks)
        for (int x = 8; x <= 11; x++) {
            for (int z = 1; z <= 5; z++) {
                world.setSkylightGlass(new VoxelPos(x, 5, z), MaterialTier.T4);
            }
        }
        // Exterior doors: west (0,1..2,3), east (12,1..2,3)
        world.setDoor(new VoxelPos(0, 1, 3), false, true);
        world.setDoor(new VoxelPos(0, 2, 3), false, false);
        world.setDoor(new VoxelPos(12, 1, 3), false, true);
        world.setDoor(new VoxelPos(12, 2, 3), false, false);

        // Smelting room devices
        world.setDevice(new VoxelPos(2, 4, 2), DeviceRole.STORAGE);
        world.setDevice(new VoxelPos(2, 4, 4), DeviceRole.STORAGE);
        world.setDevice(new VoxelPos(2, 3, 2), DeviceRole.HOPPER);
        world.setDevice(new VoxelPos(2, 3, 4), DeviceRole.HOPPER);
        world.setDevice(new VoxelPos(5, 3, 3), DeviceRole.STORAGE);
        world.setDevice(new VoxelPos(2, 2, 2), DeviceRole.SMELTER);
        world.setDevice(new VoxelPos(2, 2, 4), DeviceRole.SMELTER);
        world.setDevice(new VoxelPos(5, 2, 3), DeviceRole.HOPPER);
        world.setDevice(new VoxelPos(3, 1, 2), DeviceRole.STORAGE);
        world.setDevice(new VoxelPos(3, 1, 4), DeviceRole.STORAGE);
        world.setDevice(new VoxelPos(2, 1, 2), DeviceRole.HOPPER);
        world.setDevice(new VoxelPos(2, 1, 4), DeviceRole.HOPPER);
        world.setDevice(new VoxelPos(5, 1, 3), DeviceRole.BURNER);

        // Shared wall grille at (6,2,4) and pass-through hopper at (6,1,3) facing WEST
        world.setGrille(new VoxelPos(6, 2, 4), Direction6.EAST, 0.4);
        world.setHopper(new VoxelPos(6, 1, 3), Direction6.WEST);

        // Greenhouse crop beds at y=4, x in {8,9}, z in {1,3,5}
        for (int x : new int[]{8, 9}) {
            for (int z : new int[]{1, 3, 5}) {
                world.setDevice(new VoxelPos(x, 4, z), DeviceRole.CROP_BED);
                world.setDevice(new VoxelPos(x, 3, z), DeviceRole.HOPPER);
            }
        }
        // Hopper line in greenhouse y=3
        world.setDevice(new VoxelPos(7, 3, 1), DeviceRole.HOPPER);
        world.setDevice(new VoxelPos(7, 3, 2), DeviceRole.HOPPER);
        world.setDevice(new VoxelPos(7, 3, 3), DeviceRole.HOPPER);
        world.setDevice(new VoxelPos(7, 3, 4), DeviceRole.HOPPER);
        world.setDevice(new VoxelPos(7, 3, 5), DeviceRole.HOPPER);
        world.setDevice(new VoxelPos(7, 2, 3), DeviceRole.DRYER);
        world.setDevice(new VoxelPos(7, 1, 3), DeviceRole.HOPPER);

        return world;
    }

    @Test
    void section7DoubleRoomMatchesExactVoxelFacesConductanceAndSkylight() {
        InMemoryVoxelWorld world = buildSection7DoubleRoom();
        RoomScanner scanner = new RoomScanner(SimParams.defaults());

        RoomScanner.ScanNetworkResult network = scanner.scanNetwork(world,
                List.of(new VoxelPos(5, 1, 3), new VoxelPos(7, 2, 3)));
        assertEquals(2, network.rooms().size());

        ScannedRoom west = network.roomContaining(new VoxelPos(5, 1, 3));
        ScannedRoom east = network.roomContaining(new VoxelPos(7, 2, 3));
        assertNotNull(west);
        assertNotNull(east);

        assertEquals(RoomStatus.CLOSED, west.status());
        assertEquals(100, west.voxels().size());
        assertEquals(130, west.totalInteriorFaces());
        assertEquals(110, west.exposedFaces());
        assertEquals(4.64, west.exposedConductance(), 1e-9);
        assertEquals(2, west.smelterClearances().size());
        assertTrue(west.smelterClearances().values().stream().allMatch(c -> c.ok()));

        assertEquals(RoomStatus.CLOSED, east.status());
        assertEquals(100, east.voxels().size());
        assertEquals(130, east.totalInteriorFaces());
        assertEquals(110, east.exposedFaces());
        assertEquals(8.64, east.exposedConductance(), 1e-9);
        assertEquals(6, east.bedSkylights().size());
        assertTrue(east.bedSkylights().values().stream().allMatch(SkylightResult::seesSky));

        assertEquals(1, network.directGrilles().size());
        assertEquals(0.4, network.directGrilles().getFirst().opening(), 1e-9);
        assertEquals(1, network.confirmedPassThroughHoppers().size());
        assertEquals(new VoxelPos(6, 1, 3), network.confirmedPassThroughHoppers().getFirst());
    }

    @Test
    void sharedClosedDoorDoesNotLeakOpenDoorAdds12Once() {
        InMemoryVoxelWorld world = buildSection7DoubleRoom();
        world.setDoor(new VoxelPos(6, 2, 5), false, false);
        world.setDoor(new VoxelPos(6, 1, 5), false, true);
        RoomScanner scanner = new RoomScanner(SimParams.defaults());
        RoomScanner.ScanNetworkResult closed = scanner.scanNetwork(world,
                List.of(new VoxelPos(5, 1, 3), new VoxelPos(7, 2, 3)));
        assertTrue(closed.openSharedDoors().isEmpty());
        assertEquals(4.64, closed.roomContaining(new VoxelPos(5, 1, 3)).exposedConductance(), 1e-9);

        world.setDoor(new VoxelPos(6, 1, 5), true, true);
        world.setDoor(new VoxelPos(6, 2, 5), true, false);
        RoomScanner.ScanNetworkResult open = scanner.scanNetwork(world,
                List.of(new VoxelPos(5, 1, 3), new VoxelPos(7, 2, 3)));
        assertEquals(1, open.openSharedDoors().size());
        assertEquals(1, open.openSharedDoors().getFirst().doorCount());
    }

    @Test
    void perBedSkylightCoversAllFiveT11Cases() {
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
        // Case 1: clear skylight glass above bed (1,1,2)
        VoxelPos bedClear = new VoxelPos(1, 1, 2);
        world.setDevice(bedClear, DeviceRole.CROP_BED);
        world.setSkylightGlass(new VoxelPos(1, 6, 2), MaterialTier.T4);

        // Case 2: upper crop bed blocks lower crop bed at (2,1,2)
        VoxelPos bedLower = new VoxelPos(2, 1, 2);
        VoxelPos bedUpper = new VoxelPos(2, 3, 2);
        world.setDevice(bedLower, DeviceRole.CROP_BED);
        world.setDevice(bedUpper, DeviceRole.CROP_BED);
        world.setSkylightGlass(new VoxelPos(2, 6, 2), MaterialTier.T4);

        // Case 3: solid interior block above bed (3,1,2)
        VoxelPos bedSolid = new VoxelPos(3, 1, 2);
        world.setDevice(bedSolid, DeviceRole.CROP_BED);
        world.setSolid(new VoxelPos(3, 4, 2), MaterialTier.T1, false);
        world.setSkylightGlass(new VoxelPos(3, 6, 2), MaterialTier.T4);

        // Case 4: tinted glass roof (T4 heat, NOT skylight) above (4,1,2)
        VoxelPos bedTinted = new VoxelPos(4, 1, 2);
        world.setDevice(bedTinted, DeviceRole.CROP_BED);
        world.setSolid(new VoxelPos(4, 6, 2), MaterialTier.T4, false); // non-skylight T4

        // Case 5: roof glass with opaque block above roof (5,8,2)
        VoxelPos bedRoofCovered = new VoxelPos(5, 1, 2);
        world.setDevice(bedRoofCovered, DeviceRole.CROP_BED);
        world.setSkylightGlass(new VoxelPos(5, 6, 2), MaterialTier.T4);
        world.setSolid(new VoxelPos(5, 8, 2), MaterialTier.T1, false);

        ScannedRoom room = new RoomScanner(SimParams.defaults()).scanRoom(world, bedClear);
        assertEquals(RoomStatus.CLOSED, room.status());

        assertTrue(room.bedSkylights().get(bedClear).seesSky());
        assertEquals(1.0, room.bedSkylights().get(bedClear).multiplier(), 1e-9);

        assertFalse(room.bedSkylights().get(bedLower).seesSky());
        assertEquals(0.15, room.bedSkylights().get(bedLower).multiplier(), 1e-9);
        assertEquals(bedUpper, room.bedSkylights().get(bedLower).blockerPos());
        assertTrue(room.bedSkylights().get(bedUpper).seesSky());

        assertFalse(room.bedSkylights().get(bedSolid).seesSky());
        assertEquals(new VoxelPos(3, 4, 2), room.bedSkylights().get(bedSolid).blockerPos());

        assertFalse(room.bedSkylights().get(bedTinted).seesSky());
        assertEquals(new VoxelPos(4, 6, 2), room.bedSkylights().get(bedTinted).blockerPos());

        assertFalse(room.bedSkylights().get(bedRoofCovered).seesSky());
        assertEquals(new VoxelPos(5, 8, 2), room.bedSkylights().get(bedRoofCovered).blockerPos());
    }

    @Test
    void volumeLimit2048PassesAnd2049StopsSafely() {
        InMemoryVoxelWorld ok = new InMemoryVoxelWorld();
        // 16 x 8 x 16 = 2048 interior voxels
        fillBoxRoom(ok, 1, 1, 1, 16, 8, 16);
        ScannedRoom rOk = new RoomScanner(SimParams.defaults()).scanRoom(ok, new VoxelPos(1, 1, 1));
        assertEquals(RoomStatus.CLOSED, rOk.status());
        assertEquals(2048, rOk.voxels().size());

        // Expand by 1 voxel to 2049
        ok.setAir(new VoxelPos(17, 1, 1));
        ok.setSolid(new VoxelPos(18, 1, 1), MaterialTier.T1, false);
        ok.setSolid(new VoxelPos(17, 0, 1), MaterialTier.T1, false);
        ok.setSolid(new VoxelPos(17, 2, 1), MaterialTier.T1, false);
        ok.setSolid(new VoxelPos(17, 1, 0), MaterialTier.T1, false);
        ok.setSolid(new VoxelPos(17, 1, 2), MaterialTier.T1, false);
        ScannedRoom rOver = new RoomScanner(SimParams.defaults()).scanRoom(ok, new VoxelPos(1, 1, 1));
        assertEquals(RoomStatus.OVER_LIMIT_OR_OPEN, rOver.status());
    }

    @Test
    void unloadedNeighborReturnsPendingUnloadedAndNonFullBlockMarksGap() {
        InMemoryVoxelWorld world = buildSection7DoubleRoom();
        world.setChunkLoaded(0, 0, false);
        ScannedRoom pending = new RoomScanner(SimParams.defaults()).scanRoom(world, new VoxelPos(5, 1, 3));
        assertEquals(RoomStatus.PENDING_UNLOADED, pending.status());

        InMemoryVoxelWorld gapWorld = buildSection7DoubleRoom();
        gapWorld.setCellKind(new VoxelPos(0, 2, 2), CellKind.NON_FULL_GAP);
        ScannedRoom breached = new RoomScanner(SimParams.defaults()).scanRoom(gapWorld, new VoxelPos(5, 1, 3));
        assertEquals(RoomStatus.BREACHED, breached.status());
        assertFalse(breached.diagnostics().isEmpty());
    }

    @Test
    void adjacentEmptyCavityCountsAsSharedWallOnlyIfClosed() {
        InMemoryVoxelWorld world = buildSection7DoubleRoom();
        // Remove all devices from east room (now empty cavity)
        InMemoryVoxelWorld emptyAdj = new InMemoryVoxelWorld();
        fillBoxRoom(emptyAdj, 1, 1, 1, 3, 3, 3);
        fillBoxRoom(emptyAdj, 5, 1, 1, 7, 3, 3);
        // Share wall at x=4
        for (int y = 1; y <= 3; y++) {
            for (int z = 1; z <= 3; z++) {
                emptyAdj.setSolid(new VoxelPos(4, y, z), MaterialTier.T1, false);
            }
        }
        emptyAdj.setDevice(new VoxelPos(2, 1, 2), DeviceRole.BURNER);
        RoomScanner scanner = new RoomScanner(SimParams.defaults());
        ScannedRoom rClosedCavity = scanner.scanRoom(emptyAdj, new VoxelPos(2, 1, 2));
        // 54 faces total minus 9 shared wall faces = 45 exposed
        assertEquals(45, rClosedCavity.exposedFaces());

        // Punch a hole in the adjacent empty cavity so it is breached -> shared wall treated as exterior
        emptyAdj.setAir(new VoxelPos(8, 2, 2));
        ScannedRoom rOpenCavity = scanner.scanRoom(emptyAdj, new VoxelPos(2, 1, 2));
        assertEquals(54, rOpenCavity.exposedFaces());
    }

    private static void fillBoxRoom(InMemoryVoxelWorld world, int x0, int y0, int z0, int x1, int y1, int z1) {
        for (int x = x0 - 1; x <= x1 + 1; x++) {
            for (int y = y0 - 1; y <= y1 + 1; y++) {
                for (int z = z0 - 1; z <= z1 + 1; z++) {
                    boolean shell = (x == x0 - 1 || x == x1 + 1 || y == y0 - 1 || y == y1 + 1 || z == z0 - 1 || z == z1 + 1);
                    if (shell) {
                        world.setSolid(new VoxelPos(x, y, z), MaterialTier.T1, false);
                    } else {
                        world.setAir(new VoxelPos(x, y, z));
                    }
                }
            }
        }
    }
}
