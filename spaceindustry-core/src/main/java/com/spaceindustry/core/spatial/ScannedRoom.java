package com.spaceindustry.core.spatial;

import com.spaceindustry.core.config.SimParams;
import com.spaceindustry.core.world.VoxelPos;

import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

public record ScannedRoom(
        RoomStatus status,
        Set<VoxelPos> voxels,
        VoxelPos minCoord,
        int totalInteriorFaces,
        int exposedFaces,
        double exposedConductance,
        int openExteriorDoors,
        int unclassifiedWallFaces,
        Map<VoxelPos, SkylightResult> bedSkylights,
        Map<VoxelPos, ClearanceResult> smelterClearances,
        Set<VoxelPos> burnerPositions,
        Set<VoxelPos> dryerPositions,
        List<String> diagnostics,
        int thermalMassBrickCount,
        Set<VoxelPos> fireboxPositions,
        Set<VoxelPos> evaporatorPositions,
        Set<VoxelPos> condenserPositions,
        Set<VoxelPos> pistonPositions,
        Set<VoxelPos> reliefValvePositions,
        Set<VoxelPos> hearthBedPositions,
        Set<VoxelPos> thermometerPositions,
        Set<VoxelPos> conductivePlateInteriorPositions,
        Set<VoxelPos> conductivePlateShellPositions,
        Map<VoxelPos, SkylightResult> farmlandSkylights,
        double conductivePlateExposedConductance,
        Map<VoxelPos, Double> conductivePlateFaceCharges
) {
    public ScannedRoom {
        if (!Double.isFinite(conductivePlateExposedConductance)
                || conductivePlateExposedConductance < 0.0) {
            throw new IllegalArgumentException(
                    "conductivePlateExposedConductance must be finite and >= 0, got "
                            + conductivePlateExposedConductance);
        }
        voxels = copySet(voxels);
        bedSkylights = copyMap(bedSkylights);
        smelterClearances = copyMap(smelterClearances);
        burnerPositions = copySet(burnerPositions);
        dryerPositions = copySet(dryerPositions);
        diagnostics = diagnostics == null ? List.of() : List.copyOf(diagnostics);
        fireboxPositions = copySet(fireboxPositions);
        evaporatorPositions = copySet(evaporatorPositions);
        condenserPositions = copySet(condenserPositions);
        pistonPositions = copySet(pistonPositions);
        reliefValvePositions = copySet(reliefValvePositions);
        hearthBedPositions = copySet(hearthBedPositions);
        thermometerPositions = copySet(thermometerPositions);
        conductivePlateInteriorPositions = copySet(conductivePlateInteriorPositions);
        conductivePlateShellPositions = copySet(conductivePlateShellPositions);
        farmlandSkylights = copyMap(farmlandSkylights);
        conductivePlateFaceCharges = copyChargeMap(conductivePlateFaceCharges);
        for (VoxelPos pos : conductivePlateInteriorPositions) {
            if (conductivePlateShellPositions.contains(pos)) {
                throw new IllegalArgumentException(
                        "conductive plate position cannot be both interior and shell: " + pos);
            }
        }
    }

    private static <T> Set<T> copySet(Set<T> source) {
        return source == null ? Set.of() : Set.copyOf(source);
    }

    private static <K, V> Map<K, V> copyMap(Map<K, V> source) {
        return source == null ? Map.of() : Map.copyOf(source);
    }

    private static Map<VoxelPos, Double> copyChargeMap(Map<VoxelPos, Double> source) {
        if (source == null || source.isEmpty()) {
            return Map.of();
        }
        Map<VoxelPos, Double> copy = new LinkedHashMap<>();
        for (Map.Entry<VoxelPos, Double> entry : source.entrySet()) {
            VoxelPos pos = entry.getKey();
            Double charge = entry.getValue();
            if (pos == null || charge == null || !Double.isFinite(charge) || charge < 0.0) {
                throw new IllegalArgumentException(
                        "conductivePlateFaceCharges entries must be finite and >= 0");
            }
            copy.put(pos, charge);
        }
        return Map.copyOf(copy);
    }

    public double effectiveHeatCapacityU(SimParams params) {
        return params.heatCapacityPerVoxel() * voxels.size()
                + thermalMassBrickCount * params.steamParams().solidThermalMassPerBrick();
    }

    /**
     * Backward-compatible v0.4 constructor leaving all v0.5 component fields empty.
     */
    public ScannedRoom(
            RoomStatus status,
            Set<VoxelPos> voxels,
            VoxelPos minCoord,
            int totalInteriorFaces,
            int exposedFaces,
            double exposedConductance,
            int openExteriorDoors,
            int unclassifiedWallFaces,
            Map<VoxelPos, SkylightResult> bedSkylights,
            Map<VoxelPos, ClearanceResult> smelterClearances,
            Set<VoxelPos> burnerPositions,
            Set<VoxelPos> dryerPositions,
            List<String> diagnostics
    ) {
        this(status, voxels, minCoord, totalInteriorFaces, exposedFaces, exposedConductance,
                openExteriorDoors, unclassifiedWallFaces, bedSkylights, smelterClearances,
                burnerPositions, dryerPositions, diagnostics,
                0, Set.of(), Set.of(), Set.of(), Set.of(), Set.of(), Set.of(), Set.of(),
                Set.of(), Set.of(), Map.of(), 0.0, Map.of());
    }

    /**
     * v0.5 constructor compatible with callers that predate the exact
     * conductive-plate exposed-conductance accumulator (defaults to 0.0).
     */
    public ScannedRoom(
            RoomStatus status,
            Set<VoxelPos> voxels,
            VoxelPos minCoord,
            int totalInteriorFaces,
            int exposedFaces,
            double exposedConductance,
            int openExteriorDoors,
            int unclassifiedWallFaces,
            Map<VoxelPos, SkylightResult> bedSkylights,
            Map<VoxelPos, ClearanceResult> smelterClearances,
            Set<VoxelPos> burnerPositions,
            Set<VoxelPos> dryerPositions,
            List<String> diagnostics,
            int thermalMassBrickCount,
            Set<VoxelPos> fireboxPositions,
            Set<VoxelPos> evaporatorPositions,
            Set<VoxelPos> condenserPositions,
            Set<VoxelPos> pistonPositions,
            Set<VoxelPos> reliefValvePositions,
            Set<VoxelPos> hearthBedPositions,
            Set<VoxelPos> thermometerPositions,
            Set<VoxelPos> conductivePlateInteriorPositions,
            Set<VoxelPos> conductivePlateShellPositions,
            Map<VoxelPos, SkylightResult> farmlandSkylights
    ) {
        this(status, voxels, minCoord, totalInteriorFaces, exposedFaces, exposedConductance,
                openExteriorDoors, unclassifiedWallFaces, bedSkylights, smelterClearances,
                burnerPositions, dryerPositions, diagnostics,
                thermalMassBrickCount, fireboxPositions, evaporatorPositions, condenserPositions,
                pistonPositions, reliefValvePositions, hearthBedPositions, thermometerPositions,
                conductivePlateInteriorPositions, conductivePlateShellPositions, farmlandSkylights,
                0.0, Map.of());
    }

    /**
     * Constructor exposing the exact exposed plate charge without per-face
     * breakdown.
     */
    public ScannedRoom(
            RoomStatus status,
            Set<VoxelPos> voxels,
            VoxelPos minCoord,
            int totalInteriorFaces,
            int exposedFaces,
            double exposedConductance,
            int openExteriorDoors,
            int unclassifiedWallFaces,
            Map<VoxelPos, SkylightResult> bedSkylights,
            Map<VoxelPos, ClearanceResult> smelterClearances,
            Set<VoxelPos> burnerPositions,
            Set<VoxelPos> dryerPositions,
            List<String> diagnostics,
            int thermalMassBrickCount,
            Set<VoxelPos> fireboxPositions,
            Set<VoxelPos> evaporatorPositions,
            Set<VoxelPos> condenserPositions,
            Set<VoxelPos> pistonPositions,
            Set<VoxelPos> reliefValvePositions,
            Set<VoxelPos> hearthBedPositions,
            Set<VoxelPos> thermometerPositions,
            Set<VoxelPos> conductivePlateInteriorPositions,
            Set<VoxelPos> conductivePlateShellPositions,
            Map<VoxelPos, SkylightResult> farmlandSkylights,
            double conductivePlateExposedConductance
    ) {
        this(status, voxels, minCoord, totalInteriorFaces, exposedFaces, exposedConductance,
                openExteriorDoors, unclassifiedWallFaces, bedSkylights, smelterClearances,
                burnerPositions, dryerPositions, diagnostics,
                thermalMassBrickCount, fireboxPositions, evaporatorPositions, condenserPositions,
                pistonPositions, reliefValvePositions, hearthBedPositions, thermometerPositions,
                conductivePlateInteriorPositions, conductivePlateShellPositions, farmlandSkylights,
                conductivePlateExposedConductance, Map.of());
    }

    public static ScannedRoom simple(
            RoomStatus status,
            Set<VoxelPos> voxels,
            int totalInteriorFaces,
            int exposedFaces,
            double exposedConductance
    ) {
        VoxelPos min = voxels == null
                ? new VoxelPos(0, 0, 0)
                : voxels.stream().min(VoxelPos::compareTo).orElse(new VoxelPos(0, 0, 0));
        return new ScannedRoom(status, voxels, min, totalInteriorFaces, exposedFaces,
                exposedConductance, 0, 0, Map.of(), Map.of(), Set.of(), Set.of(), List.of());
    }
}
