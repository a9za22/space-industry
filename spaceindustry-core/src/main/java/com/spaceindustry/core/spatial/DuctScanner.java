package com.spaceindustry.core.spatial;

import com.spaceindustry.core.config.MaterialTier;
import com.spaceindustry.core.config.SimParams;
import com.spaceindustry.core.world.CellKind;
import com.spaceindustry.core.world.Direction6;
import com.spaceindustry.core.world.VoxelPos;
import com.spaceindustry.core.world.WorldView;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

/**
 * Thermal duct path scanner (Demo v0.4 §6.3 & T09).
 */
public final class DuctScanner {
    private final SimParams params;

    public DuctScanner(SimParams params) {
        this.params = params;
    }

    public DuctScanResult scanFromGrille(WorldView world, VoxelPos startGrille, Function<VoxelPos, String> roomLookup) {
        if (!world.isPosLoaded(startGrille) || world.getCellKind(startGrille) != CellKind.GRILLE) {
            return invalid(startGrille, "起点不是有效格栅", startGrille);
        }

        // Locate connected room side and duct side along grille axis
        Direction6 axis = world.getGrilleAxis(startGrille);
        VoxelPos side1 = startGrille.offset(axis);
        VoxelPos side2 = startGrille.offset(axis.opposite());
        String r1 = world.isPosLoaded(side1) ? roomLookup.apply(side1) : null;
        String r2 = world.isPosLoaded(side2) ? roomLookup.apply(side2) : null;

        VoxelPos firstDuct;
        String roomAId;
        if (world.isPosLoaded(side1) && world.getCellKind(side1) == CellKind.DUCT) {
            firstDuct = side1;
            roomAId = r2;
        } else if (world.isPosLoaded(side2) && world.getCellKind(side2) == CellKind.DUCT) {
            firstDuct = side2;
            roomAId = r1;
        } else {
            return invalid(startGrille, "格栅未连接导热风管", startGrille);
        }

        List<VoxelPos> path = new ArrayList<>();
        Set<VoxelPos> visited = new HashSet<>();
        visited.add(startGrille);

        VoxelPos prev = startGrille;
        VoxelPos curr = firstDuct;
        VoxelPos endGrille = null;
        double totalK = 0.0;

        while (true) {
            if (!world.isPosLoaded(curr)) {
                return invalid(startGrille, "风管触及未加载区块", curr);
            }
            if (world.getCellKind(curr) == CellKind.GRILLE) {
                endGrille = curr;
                break;
            }
            if (world.getCellKind(curr) != CellKind.DUCT) {
                return invalid(startGrille, "风管缺少端点格栅", curr);
            }
            if (!visited.add(curr)) {
                return invalid(startGrille, "风管存在闭环", curr);
            }
            path.add(curr);
            if (path.size() > params.ductMaxLength()) {
                return invalid(startGrille, "风管长度超过上限 " + params.ductMaxLength() + " 格", curr);
            }

            List<VoxelPos> nextCandidates = new ArrayList<>();
            List<Direction6> linkDirs = new ArrayList<>();
            for (Direction6 dir : Direction6.values()) {
                VoxelPos n = curr.offset(dir);
                if (n.equals(prev)) {
                    linkDirs.add(dir);
                    continue;
                }
                if (!world.isPosLoaded(n)) {
                    return invalid(startGrille, "风管邻格未加载", n);
                }
                CellKind nk = world.getCellKind(n);
                if (nk == CellKind.DUCT || nk == CellKind.GRILLE) {
                    nextCandidates.add(n);
                    linkDirs.add(dir);
                }
            }
            if (nextCandidates.size() > 1) {
                return invalid(startGrille, "风管存在分叉", curr);
            }
            if (nextCandidates.isEmpty()) {
                return invalid(startGrille, "风管缺少端点格栅", curr);
            }

            // Insulation check: exclude the two link directions; all remaining 4 sides must be T1
            boolean allT1 = true;
            for (Direction6 dir : Direction6.values()) {
                if (linkDirs.contains(dir)) {
                    continue;
                }
                VoxelPos shell = curr.offset(dir);
                if (!world.isPosLoaded(shell)
                        || world.getCellKind(shell) != CellKind.SOLID_WALL
                        || world.getWallTier(shell) != MaterialTier.T1) {
                    allT1 = false;
                    break;
                }
            }
            totalK += allT1 ? params.ductInsulatedLossPerCell() : params.ductUninsulatedLossPerCell();

            prev = curr;
            curr = nextCandidates.getFirst();
        }

        if (path.isEmpty()) {
            return invalid(startGrille, "风管中间格数为 0", startGrille);
        }

        // Determine roomB on opposite side of endGrille from prev
        String roomBId = null;
        for (Direction6 dir : Direction6.values()) {
            VoxelPos n = endGrille.offset(dir);
            if (!n.equals(prev) && world.isPosLoaded(n)) {
                String candidate = roomLookup.apply(n);
                if (candidate != null) {
                    roomBId = candidate;
                    break;
                }
            }
        }
        if (roomAId == null || roomBId == null) {
            return invalid(startGrille, "风管端点未接通封闭房间", roomAId == null ? startGrille : endGrille);
        }
        if (roomAId.equals(roomBId)) {
            return invalid(startGrille, "风管回接同一房间", endGrille);
        }

        return new DuctScanResult(true, startGrille, endGrille, roomAId, roomBId,
                List.copyOf(path), path.size(), totalK, null, null);
    }

    private static DuctScanResult invalid(VoxelPos start, String reason, VoxelPos faultPos) {
        return new DuctScanResult(false, start, null, null, null, List.of(), 0, 0.0, reason, faultPos);
    }
}
