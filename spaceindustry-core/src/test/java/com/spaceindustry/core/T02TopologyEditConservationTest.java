package com.spaceindustry.core;

import com.spaceindustry.core.config.SimParams;
import com.spaceindustry.core.spatial.RoomReconciler;
import com.spaceindustry.core.spatial.RoomStatus;
import com.spaceindustry.core.spatial.ScannedRoom;
import com.spaceindustry.core.world.VoxelPos;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class T02TopologyEditConservationTest {

    private static Set<VoxelPos> box(int x0, int y0, int z0, int x1, int y1, int z1) {
        Set<VoxelPos> set = new HashSet<>();
        for (int x = x0; x <= x1; x++) {
            for (int y = y0; y <= y1; y++) {
                for (int z = z0; z <= z1; z++) {
                    set.add(new VoxelPos(x, y, z));
                }
            }
        }
        return set;
    }

    private static ScannedRoom room(Set<VoxelPos> voxels, RoomStatus status) {
        return ScannedRoom.simple(status, voxels, 100, 100, 4.0);
    }

    @Test
    void section61HandCalculationMergeAndReseal() {
        SimParams params = SimParams.defaults();
        RoomReconciler reconciler = new RoomReconciler(params);

        Set<VoxelPos> west = box(1, 1, 1, 5, 4, 5); // 100 voxels
        Set<VoxelPos> east = box(7, 1, 1, 11, 4, 5); // 100 voxels
        VoxelPos doorGap = new VoxelPos(6, 1, 3);

        List<RoomReconciler.RoomHeatState> initial = List.of(
                new RoomReconciler.RoomHeatState("r-west", RoomStatus.CLOSED, west, 120.0 * 60.0),
                new RoomReconciler.RoomHeatState("r-east", RoomStatus.CLOSED, east, 120.0 * 60.0)
        );

        // Merge by opening one wall voxel
        Set<VoxelPos> merged = new HashSet<>(west);
        merged.addAll(east);
        merged.add(doorGap);
        assertEquals(201, merged.size());

        RoomReconciler.ReconcileResult afterMerge = reconciler.reconcile(initial, List.of(room(merged, RoomStatus.CLOSED)));
        assertEquals(1, afterMerge.rooms().size());
        double mergedE = afterMerge.rooms().getFirst().storedHeatU();
        assertEquals(14400.0, mergedE, 1e-6);
        assertEquals(79.701492537, 20.0 + mergedE / (1.2 * 201), 1e-4);
        assertEquals(0.0, afterMerge.constructionHeatRemoved(), 1e-9);
        assertEquals(0.0, afterMerge.breachHeatReleased(), 1e-9);

        // Reseal the single gap voxel
        RoomReconciler.ReconcileResult afterReseal = reconciler.reconcile(
                afterMerge.rooms(),
                List.of(room(west, RoomStatus.CLOSED), room(east, RoomStatus.CLOSED)));
        assertEquals(2, afterReseal.rooms().size());
        double totalAfter = afterReseal.rooms().stream().mapToDouble(RoomReconciler.RoomHeatState::storedHeatU).sum();
        assertEquals(14400.0 / 201.0, afterReseal.constructionHeatRemoved(), 1e-4);
        assertEquals(14400.0 - 14400.0 / 201.0, totalAfter, 1e-4);
        assertEquals(14400.0, totalAfter + afterReseal.constructionHeatRemoved(), 1e-8);
    }

    @Test
    void hundredRepeatedOpenCloseCyclesNeverCreateFreeHeat() {
        SimParams params = SimParams.defaults();
        RoomReconciler reconciler = new RoomReconciler(params);

        Set<VoxelPos> west = box(1, 1, 1, 5, 4, 5);
        Set<VoxelPos> east = box(7, 1, 1, 11, 4, 5);
        Set<VoxelPos> merged = new HashSet<>(west);
        merged.addAll(east);
        merged.add(new VoxelPos(6, 1, 3));

        double initialTotal = 14400.0;
        double cumConstruction = 0.0;
        double cumBreach = 0.0;
        List<RoomReconciler.RoomHeatState> current = List.of(
                new RoomReconciler.RoomHeatState("r1", RoomStatus.CLOSED, west, 10000.0),
                new RoomReconciler.RoomHeatState("r2", RoomStatus.CLOSED, east, 4400.0)
        );

        for (int i = 0; i < 100; i++) {
            RoomReconciler.ReconcileResult m = reconciler.reconcile(current, List.of(room(merged, RoomStatus.CLOSED)));
            cumConstruction += m.constructionHeatRemoved();
            cumBreach += m.breachHeatReleased();
            assertTrue(m.discreteResidual() < 1e-8);

            RoomReconciler.ReconcileResult s = reconciler.reconcile(m.rooms(), List.of(room(west, RoomStatus.CLOSED), room(east, RoomStatus.CLOSED)));
            cumConstruction += s.constructionHeatRemoved();
            cumBreach += s.breachHeatReleased();
            assertTrue(s.discreteResidual() < 1e-8);
            current = s.rooms();
        }

        double currentTotal = current.stream().mapToDouble(RoomReconciler.RoomHeatState::storedHeatU).sum();
        assertTrue(currentTotal < initialTotal, "Repeated wall edits should lose heat to construction, never create it");
        assertEquals(initialTotal, currentTotal + cumConstruction + cumBreach, 1e-6);
    }

    @Test
    void reloadWithUnchangedStructureIsIdempotentAndPreservesId() {
        SimParams params = SimParams.defaults();
        RoomReconciler reconciler = new RoomReconciler(params);
        Set<VoxelPos> west = box(1, 1, 1, 5, 4, 5);
        List<RoomReconciler.RoomHeatState> oldState = List.of(
                new RoomReconciler.RoomHeatState("room-alpha", RoomStatus.CLOSED, west, 6216.0)
        );

        RoomReconciler.ReconcileResult result = reconciler.reconcile(oldState, List.of(room(west, RoomStatus.CLOSED)));
        assertEquals(1, result.rooms().size());
        assertEquals("room-alpha", result.rooms().getFirst().roomId());
        assertEquals(6216.0, result.rooms().getFirst().storedHeatU(), 1e-9);
        assertEquals(0.0, result.constructionHeatRemoved(), 1e-9);
        assertEquals(0.0, result.breachHeatReleased(), 1e-9);
    }

    @Test
    void breachedRoomReleasesStoredHeatWithoutDuplicatingOnReseal() {
        SimParams params = SimParams.defaults();
        RoomReconciler reconciler = new RoomReconciler(params);
        Set<VoxelPos> west = box(1, 1, 1, 5, 4, 5);
        List<RoomReconciler.RoomHeatState> oldState = List.of(
                new RoomReconciler.RoomHeatState("room-west", RoomStatus.CLOSED, west, 7200.0)
        );

        RoomReconciler.ReconcileResult breached = reconciler.reconcile(oldState, List.of(room(west, RoomStatus.BREACHED)));
        assertEquals(7200.0, breached.breachHeatReleased(), 1e-9);
        assertEquals(0.0, breached.rooms().getFirst().storedHeatU(), 1e-9);

        RoomReconciler.ReconcileResult resealed = reconciler.reconcile(breached.rooms(), List.of(room(west, RoomStatus.CLOSED)));
        assertEquals(0.0, resealed.rooms().getFirst().storedHeatU(), 1e-9);
        assertEquals(0.0, resealed.breachHeatReleased(), 1e-9);
    }

    @Test
    void minCoordShiftPreservesIdentityAndHeat() {
        SimParams params = SimParams.defaults();
        RoomReconciler reconciler = new RoomReconciler(params);
        Set<VoxelPos> base = box(2, 1, 2, 4, 3, 4); // 27 voxels
        Set<VoxelPos> shifted = new HashSet<>(base);
        shifted.add(new VoxelPos(1, 1, 2)); // new min coord, 28 voxels

        List<RoomReconciler.RoomHeatState> oldState = List.of(
                new RoomReconciler.RoomHeatState("room-keep", RoomStatus.CLOSED, base, 3240.0)
        );
        RoomReconciler.ReconcileResult res = reconciler.reconcile(oldState, List.of(room(shifted, RoomStatus.CLOSED)));
        assertEquals("room-keep", res.rooms().getFirst().roomId());
        assertEquals(3240.0, res.rooms().getFirst().storedHeatU(), 1e-9);
        assertEquals(0.0, res.constructionHeatRemoved(), 1e-9);
    }
}
