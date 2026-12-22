package com.spaceindustry.core.steam;

import com.spaceindustry.core.world.VoxelPos;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Deterministic topology split/merge settlement for steam loops.
 *
 * <p>Splitting a confirmed loop allocates each phase proportionally by phase
 * and chamber volume: liquid inventories ({@code M_water}, {@code M_cond}) by
 * each partition's total chamber volume share, high-pressure steam
 * ({@code M_high}, {@code U_high}) by each partition's high-chamber volume
 * share, and low-pressure steam ({@code M_low}, {@code U_low}) by each
 * partition's low-chamber volume share. Floating-point rounding remainders are
 * assigned to the partition owning the lowest {@link VoxelPos} among positive
 * volume owners, so allocations stay deterministic and conserve mass.</p>
 *
 * <p>When partitions do not cover the old loop's full chamber volume, the
 * unowned liquid share is routed to the lowest-{@link VoxelPos} partition's
 * {@code pendingReturnKg}, while unowned steam mass and enthalpy are logged as
 * {@code mOpenExhaust} and {@code qBreach}. For every split,
 * {@code oldTotalMass == sum(newParts four-phase mass) + pendingReturnKg +
 * mOpenExhaust} and {@code oldSteamU == sum(newParts steam U) + qBreach} close
 * within floating-point rounding ({@code < 1e-9}). Merging sums all phases and
 * pending returns into a fresh loop identity and volumes, from which pressure
 * is re-derived by {@link SteamLoopState}'s closed-form EOS.</p>
 */
public final class SteamTopologyReconciler {

    /**
     * One resulting chamber partition of a split, carrying its new loop
     * identity, generation, high/low chamber volumes and owned chamber cells.
     */
    public record ChamberPartition(
            String loopId,
            long generation,
            double highChamberVolume,
            double lowChamberVolume,
            Set<VoxelPos> chamberCells
    ) {
        public ChamberPartition {
            Objects.requireNonNull(loopId, "loopId");
            if (loopId.isBlank()) {
                throw new IllegalArgumentException("loopId must not be blank");
            }
            if (generation < 0L) {
                throw new IllegalArgumentException("generation must be >= 0, got " + generation);
            }
            requireNonNegativeFinite(highChamberVolume, "highChamberVolume");
            requireNonNegativeFinite(lowChamberVolume, "lowChamberVolume");
            if (!(highChamberVolume + lowChamberVolume > 0.0)) {
                throw new IllegalArgumentException("chamber partition must have positive total chamber volume");
            }
            Objects.requireNonNull(chamberCells, "chamberCells");
            if (chamberCells.isEmpty()) {
                throw new IllegalArgumentException("chamberCells must not be empty");
            }
            Set<VoxelPos> copy = new HashSet<>(chamberCells.size());
            for (VoxelPos cell : chamberCells) {
                if (cell == null) {
                    throw new IllegalArgumentException("chamberCells must not contain null");
                }
                copy.add(cell);
            }
            chamberCells = Collections.unmodifiableSet(copy);
        }

        /**
         * Convenience constructor for a partition with equal high/low chamber volumes.
         */
        public ChamberPartition(String loopId, long generation, double chamberVolume, Set<VoxelPos> chamberCells) {
            this(loopId, generation, chamberVolume, chamberVolume, chamberCells);
        }

        public double totalChamberVolume() {
            return highChamberVolume + lowChamberVolume;
        }

        public VoxelPos lowestCell() {
            return Collections.min(chamberCells);
        }
    }

    /**
     * Result of a deterministic split.
     *
     * @param parts          new loop states (one per input partition, in input order)
     * @param pendingReturnKg total pending-return liquid mass carried by parts
     *                        (equals sum of part {@code pendingReturnKg}); if
     *                        {@code parts} is empty it holds all liquid mass that
     *                        has no surviving part
     * @param mOpenExhaust   unowned steam mass vented as open exhaust, kg
     * @param qBreach        unowned steam enthalpy lost to breach, U
     */
    public record SplitResult(
            List<SteamLoopState> parts,
            double pendingReturnKg,
            double mOpenExhaust,
            double qBreach
    ) {
        public SplitResult {
            Objects.requireNonNull(parts, "parts");
            List<SteamLoopState> copy = new ArrayList<>(parts.size());
            for (SteamLoopState part : parts) {
                copy.add(Objects.requireNonNull(part, "part"));
            }
            parts = Collections.unmodifiableList(copy);
            requireNonNegativeFinite(pendingReturnKg, "pendingReturnKg");
            requireNonNegativeFinite(mOpenExhaust, "mOpenExhaust");
            requireNonNegativeFinite(qBreach, "qBreach");
        }

        public double totalPartMassKg() {
            double sum = 0.0;
            for (SteamLoopState part : parts) {
                sum += part.waterMassKg() + part.condensateMassKg()
                        + part.highSteamMassKg() + part.lowSteamMassKg();
            }
            return sum;
        }

        public double totalPartSteamU() {
            double sum = 0.0;
            for (SteamLoopState part : parts) {
                sum += part.highSteamInternalU() + part.lowSteamInternalU();
            }
            return sum;
        }
    }

    public SplitResult split(SteamLoopState old, List<ChamberPartition> partitions) {
        Objects.requireNonNull(old, "old");
        Objects.requireNonNull(partitions, "partitions");
        validateLoopState(old, "old");

        int count = partitions.size();
        if (count == 0) {
            double liquidKg = old.waterMassKg() + old.condensateMassKg() + old.pendingReturnKg();
            double ventedKg = old.highSteamMassKg() + old.lowSteamMassKg();
            double breachU = old.highSteamInternalU() + old.lowSteamInternalU();
            return new SplitResult(List.of(), liquidKg, ventedKg, breachU);
        }

        Set<String> loopIds = new HashSet<>();
        for (int i = 0; i < count; i++) {
            ChamberPartition partition = Objects.requireNonNull(partitions.get(i), "partition");
            if (!loopIds.add(partition.loopId())) {
                throw new IllegalArgumentException("duplicate partition loopId " + partition.loopId());
            }
        }

        VoxelPos[] lowestCells = new VoxelPos[count];
        double[] highVols = new double[count];
        double[] lowVols = new double[count];
        double[] totalVols = new double[count];
        double sumHighVol = 0.0;
        double sumLowVol = 0.0;
        double sumTotalVol = 0.0;
        int overallLowestIdx = 0;
        for (int i = 0; i < count; i++) {
            ChamberPartition partition = partitions.get(i);
            lowestCells[i] = partition.lowestCell();
            highVols[i] = partition.highChamberVolume();
            lowVols[i] = partition.lowChamberVolume();
            totalVols[i] = highVols[i] + lowVols[i];
            sumHighVol += highVols[i];
            sumLowVol += lowVols[i];
            sumTotalVol += totalVols[i];
            if (lowestCells[i].compareTo(lowestCells[overallLowestIdx]) < 0) {
                overallLowestIdx = i;
            }
        }

        double oldTotalVol = old.highChamberVolume() + old.lowChamberVolume();
        int liquidRemainderIdx = lowestPositiveOwner(lowestCells, totalVols, overallLowestIdx);
        int highRemainderIdx = lowestPositiveOwner(lowestCells, highVols, overallLowestIdx);
        int lowRemainderIdx = lowestPositiveOwner(lowestCells, lowVols, overallLowestIdx);

        // Liquid phases: water and condensate split by total chamber volume share.
        Allocation waterAlloc = allocate(old.waterMassKg(), totalVols, sumTotalVol, oldTotalVol,
                liquidRemainderIdx);
        Allocation condAlloc = allocate(old.condensateMassKg(), totalVols, sumTotalVol, oldTotalVol,
                liquidRemainderIdx);
        double orphanLiquidKg = waterAlloc.orphan + condAlloc.orphan;

        // Old pendingReturn is already orphaned liquid; carry it intact across the
        // surviving parts proportional to their surviving total chamber volume (no new loss).
        double[] carriedPending = allocateFully(old.pendingReturnKg(), totalVols, sumTotalVol,
                liquidRemainderIdx);
        double[] partPending = carriedPending.clone();
        partPending[overallLowestIdx] += orphanLiquidKg;

        // Steam phases: high split by high-chamber volumes, low by low-chamber volumes.
        Allocation highMassAlloc = allocate(old.highSteamMassKg(), highVols, sumHighVol,
                old.highChamberVolume(), highRemainderIdx);
        Allocation highUAlloc = allocate(old.highSteamInternalU(), highVols, sumHighVol,
                old.highChamberVolume(), highRemainderIdx);
        Allocation lowMassAlloc = allocate(old.lowSteamMassKg(), lowVols, sumLowVol,
                old.lowChamberVolume(), lowRemainderIdx);
        Allocation lowUAlloc = allocate(old.lowSteamInternalU(), lowVols, sumLowVol,
                old.lowChamberVolume(), lowRemainderIdx);

        List<SteamLoopState> parts = new ArrayList<>(count);
        double pendingTotal = 0.0;
        for (int i = 0; i < count; i++) {
            ChamberPartition partition = partitions.get(i);
            pendingTotal += partPending[i];
            parts.add(new SteamLoopState(
                    partition.loopId(), partition.generation(), 0L,
                    waterAlloc.perPart[i], condAlloc.perPart[i],
                    highMassAlloc.perPart[i], lowMassAlloc.perPart[i],
                    highUAlloc.perPart[i], lowUAlloc.perPart[i],
                    highVols[i], lowVols[i], partPending[i]));
        }
        double mOpenExhaust = highMassAlloc.orphan + lowMassAlloc.orphan;
        double qBreach = highUAlloc.orphan + lowUAlloc.orphan;
        return new SplitResult(parts, pendingTotal, mOpenExhaust, qBreach);
    }

    public SteamLoopState merge(
            String newId,
            long newGeneration,
            List<SteamLoopState> parts,
            double newHighVol,
            double newLowVol
    ) {
        Objects.requireNonNull(newId, "newId");
        if (newId.isBlank()) {
            throw new IllegalArgumentException("newId must not be blank");
        }
        if (newGeneration < 0L) {
            throw new IllegalArgumentException("newGeneration must be >= 0, got " + newGeneration);
        }
        Objects.requireNonNull(parts, "parts");
        requireNonNegativeFinite(newHighVol, "newHighVol");
        requireNonNegativeFinite(newLowVol, "newLowVol");
        Set<String> loopIds = new HashSet<>();
        Long expectedGeneration = null;
        for (int i = 0; i < parts.size(); i++) {
            SteamLoopState part = Objects.requireNonNull(parts.get(i), "part");
            validateLoopState(part, "part[" + i + "]");
            if (!loopIds.add(part.loopId())) {
                throw new IllegalArgumentException("duplicate part loopId " + part.loopId());
            }
            if (expectedGeneration == null) {
                expectedGeneration = part.generation();
            } else if (part.generation() != expectedGeneration) {
                throw new IllegalArgumentException(
                        "mismatched part generation: expected " + expectedGeneration
                                + " but part " + part.loopId() + " has " + part.generation());
            }
        }
        double water = sumParts(parts, SteamLoopState::waterMassKg);
        double cond = sumParts(parts, SteamLoopState::condensateMassKg);
        double high = sumParts(parts, SteamLoopState::highSteamMassKg);
        double low = sumParts(parts, SteamLoopState::lowSteamMassKg);
        double highU = sumParts(parts, SteamLoopState::highSteamInternalU);
        double lowU = sumParts(parts, SteamLoopState::lowSteamInternalU);
        double pending = sumParts(parts, SteamLoopState::pendingReturnKg);
        return new SteamLoopState(
                newId, newGeneration, 0L,
                water, cond, high, low, highU, lowU,
                newHighVol, newLowVol, pending);
    }

    private record Allocation(double[] perPart, double orphan) {
    }

    /**
     * Allocates {@code totalQty} across parts proportional to each part's volume
     * weight relative to the effective denominator, routing the uncovered share
     * to {@code orphan} and any floating-point rounding residual to
     * {@code remainderIdx}.
     */
    private static Allocation allocate(
            double totalQty,
            double[] partVols,
            double sumPartVols,
            double oldVol,
            int remainderIdx
    ) {
        int count = partVols.length;
        double[] perPart = new double[count];
        if (totalQty == 0.0) {
            return new Allocation(perPart, 0.0);
        }
        if (!(sumPartVols > 0.0)) {
            return new Allocation(perPart, totalQty);
        }
        double denominator;
        double coveredFraction;
        if (oldVol <= 0.0 || sumPartVols >= oldVol) {
            coveredFraction = 1.0;
            denominator = sumPartVols;
        } else {
            coveredFraction = sumPartVols / oldVol;
            denominator = oldVol;
        }
        double orphan = totalQty * (1.0 - coveredFraction);
        double distributedTotal = totalQty - orphan;
        double sum = 0.0;
        for (int i = 0; i < count; i++) {
            double share = totalQty * (partVols[i] / denominator);
            perPart[i] = share;
            sum += share;
        }
        double residual = distributedTotal - sum;
        if (residual != 0.0) {
            double adjusted = perPart[remainderIdx] + residual;
            if (adjusted >= 0.0) {
                perPart[remainderIdx] = adjusted;
            } else {
                // Residual is only round-off; choose the largest positive bucket if the
                // designated owner cannot absorb it without going negative.
                int fallback = -1;
                for (int i = 0; i < count; i++) {
                    if (perPart[i] + residual >= 0.0 && (fallback < 0 || perPart[i] > perPart[fallback])) {
                        fallback = i;
                    }
                }
                if (fallback >= 0) {
                    perPart[fallback] += residual;
                }
            }
        }
        return new Allocation(perPart, orphan);
    }

    /**
     * Allocates {@code totalQty} fully across parts by volume weight (used to
     * carry pre-existing pendingReturn mass without any orphan loss).
     */
    private static double[] allocateFully(
            double totalQty,
            double[] partVols,
            double sumPartVols,
            int remainderIdx
    ) {
        int count = partVols.length;
        double[] perPart = new double[count];
        if (totalQty == 0.0) {
            return perPart;
        }
        if (!(sumPartVols > 0.0)) {
            perPart[remainderIdx] = totalQty;
            return perPart;
        }
        double sum = 0.0;
        for (int i = 0; i < count; i++) {
            perPart[i] = totalQty * (partVols[i] / sumPartVols);
            sum += perPart[i];
        }
        double residual = totalQty - sum;
        if (residual != 0.0) {
            double adjusted = perPart[remainderIdx] + residual;
            if (adjusted >= 0.0) {
                perPart[remainderIdx] = adjusted;
            } else {
                int fallback = -1;
                for (int i = 0; i < count; i++) {
                    if (perPart[i] + residual >= 0.0 && (fallback < 0 || perPart[i] > perPart[fallback])) {
                        fallback = i;
                    }
                }
                if (fallback >= 0) {
                    perPart[fallback] += residual;
                }
            }
        }
        return perPart;
    }

    private static int lowestPositiveOwner(VoxelPos[] lowestCells, double[] volumes, int fallbackIdx) {
        int best = -1;
        for (int i = 0; i < volumes.length; i++) {
            if (volumes[i] > 0.0 && (best < 0 || lowestCells[i].compareTo(lowestCells[best]) < 0)) {
                best = i;
            }
        }
        return (best >= 0) ? best : fallbackIdx;
    }

    private static double sumParts(
            List<SteamLoopState> parts,
            java.util.function.ToDoubleFunction<SteamLoopState> extractor
    ) {
        double sum = 0.0;
        double compensation = 0.0;
        for (SteamLoopState part : parts) {
            double value = extractor.applyAsDouble(part) - compensation;
            double next = sum + value;
            compensation = (next - sum) - value;
            sum = next;
        }
        return sum;
    }

    private static void validateLoopState(SteamLoopState state, String label) {
        requireNonNegativeFinite(state.waterMassKg(), label + ".waterMassKg");
        requireNonNegativeFinite(state.condensateMassKg(), label + ".condensateMassKg");
        requireNonNegativeFinite(state.highSteamMassKg(), label + ".highSteamMassKg");
        requireNonNegativeFinite(state.lowSteamMassKg(), label + ".lowSteamMassKg");
        requireNonNegativeFinite(state.highSteamInternalU(), label + ".highSteamInternalU");
        requireNonNegativeFinite(state.lowSteamInternalU(), label + ".lowSteamInternalU");
        requireNonNegativeFinite(state.highChamberVolume(), label + ".highChamberVolume");
        requireNonNegativeFinite(state.lowChamberVolume(), label + ".lowChamberVolume");
        requireNonNegativeFinite(state.pendingReturnKg(), label + ".pendingReturnKg");
    }

    private static void requireNonNegativeFinite(double value, String name) {
        if (!Double.isFinite(value) || value < 0.0) {
            throw new IllegalArgumentException(name + " must be finite and >= 0, got " + value);
        }
    }
}
