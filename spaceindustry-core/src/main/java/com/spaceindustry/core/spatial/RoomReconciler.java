package com.spaceindustry.core.spatial;

import com.spaceindustry.core.config.SimParams;
import com.spaceindustry.core.world.VoxelPos;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Conserves stored heat across arbitrary room merges, splits, resizes, breaches, and reloads
 * by exact voxel overlap allocation (Demo v0.4 §5.1, §6.1, T02).
 */
public final class RoomReconciler {
    private final SimParams params;

    public RoomReconciler(SimParams params) {
        this.params = params;
    }

    public record RoomHeatState(
            String roomId,
            RoomStatus status,
            Set<VoxelPos> voxels,
            double storedHeatU
    ) {
        public double temperatureC(SimParams params) {
            if (voxels.isEmpty()) {
                return params.ambientTempC();
            }
            return params.ambientTempC() + storedHeatU / (params.heatCapacityPerVoxel() * voxels.size());
        }
    }

    public record ReconcileResult(
            List<RoomHeatState> rooms,
            double constructionHeatRemoved,
            double breachHeatReleased,
            double discreteResidual
    ) {
    }

    public ReconcileResult reconcile(List<RoomHeatState> oldRooms, List<ScannedRoom> newScans) {
        double totalOldHeat = 0.0;
        Map<VoxelPos, Integer> oldOwner = new HashMap<>();
        double[] oldHeatPerVoxel = new double[oldRooms.size()];
        for (int i = 0; i < oldRooms.size(); i++) {
            RoomHeatState r = oldRooms.get(i);
            totalOldHeat += r.storedHeatU();
            if (!r.voxels().isEmpty()) {
                oldHeatPerVoxel[i] = r.storedHeatU() / r.voxels().size();
                for (VoxelPos v : r.voxels()) {
                    oldOwner.put(v, i);
                }
            }
        }

        // Map each voxel in newScans to new room index
        Map<VoxelPos, Integer> newOwner = new HashMap<>();
        for (int j = 0; j < newScans.size(); j++) {
            for (VoxelPos v : newScans.get(j).voxels()) {
                newOwner.put(v, j);
            }
        }

        double[] newHeat = new double[newScans.size()];
        int[][] overlapCounts = new int[newScans.size()][oldRooms.size()];
        double constructionHeat = 0.0;
        double breachHeat = 0.0;

        for (int i = 0; i < oldRooms.size(); i++) {
            RoomHeatState oldRoom = oldRooms.get(i);
            double hPerVoxel = oldHeatPerVoxel[i];
            for (VoxelPos v : oldRoom.voxels()) {
                Integer j = newOwner.get(v);
                if (j == null) {
                    // Voxel was replaced by wall/gap or left scanned region -> construction heat loss
                    constructionHeat += hPerVoxel;
                } else {
                    ScannedRoom target = newScans.get(j);
                    overlapCounts[j][i]++;
                    if (target.status() == RoomStatus.CLOSED || target.status() == RoomStatus.PENDING_UNLOADED) {
                        newHeat[j] += hPerVoxel;
                    } else {
                        // Target is BREACHED or OVER_LIMIT_OR_OPEN -> vent heat to environment
                        breachHeat += hPerVoxel;
                    }
                }
            }
        }

        // Assign stable room IDs by largest voxel overlap without reusing the same old ID twice
        Set<String> usedIds = new HashSet<>();
        List<RoomHeatState> resultRooms = new ArrayList<>(newScans.size());
        double totalNewHeat = 0.0;

        for (int j = 0; j < newScans.size(); j++) {
            ScannedRoom scan = newScans.get(j);
            String chosenId = null;
            int bestOverlap = 0;
            for (int i = 0; i < oldRooms.size(); i++) {
                String candidate = oldRooms.get(i).roomId();
                if (!usedIds.contains(candidate) && overlapCounts[j][i] > bestOverlap) {
                    bestOverlap = overlapCounts[j][i];
                    chosenId = candidate;
                }
            }
            if (chosenId == null) {
                chosenId = "room-" + UUID.randomUUID().toString().substring(0, 8);
            }
            usedIds.add(chosenId);

            double stored = (scan.status() == RoomStatus.CLOSED || scan.status() == RoomStatus.PENDING_UNLOADED)
                    ? newHeat[j]
                    : 0.0;
            totalNewHeat += stored;
            resultRooms.add(new RoomHeatState(chosenId, scan.status(), scan.voxels(), stored));
        }

        double residual = Math.abs((totalNewHeat - totalOldHeat) + constructionHeat + breachHeat);
        return new ReconcileResult(List.copyOf(resultRooms), constructionHeat, breachHeat, residual);
    }
}
