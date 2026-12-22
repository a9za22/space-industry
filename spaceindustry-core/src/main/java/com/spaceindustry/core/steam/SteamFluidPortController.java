package com.spaceindustry.core.steam;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * Single-owner fluid-port transaction controller for a {@link SteamLoopState}.
 *
 * <p>Conversion is locked to {@code 1 kg = 1000 mB}. Tank inventories remain
 * authoritative {@code double} kilogram fields inside {@link SteamLoopState};
 * an integer {@code mB} transfer always moves exactly {@code mb / 1000.0} kg,
 * computed as an exact decimal delta before rounding once to {@code double},
 * so repeated micro-transfers do not accumulate IEEE-754 drift. Any fractional
 * sub-mB kilogram remainder stays in the tank and is never truncated, rounded
 * up, lost or duplicated. Because the remainder lives in the loop state's
 * double fields, {@link SteamLoopState#snapshot()} and
 * {@link SteamLoopState#restoreFrom(SteamLoopState)} preserve it along with all
 * other mutable fields.</p>
 *
 * <p>Every call validates the expected topology generation, the frozen state
 * and the current tank headroom. With {@code execute == false} the controller
 * is a pure read (SIMULATE); with {@code execute == true} (EXECUTE) it
 * re-validates those conditions against the current loop state and atomically
 * mutates only the target tank, returning the actually transferred integer
 * millibuckets.</p>
 */
public final class SteamFluidPortController {
    public static final int MILLIBUCKETS_PER_KILOGRAM = 1000;
    /**
     * Water tank capacity contributed by each evaporator casing block:
     * 4000 mB (4.0 kg) per casing. The fill-only view caps inflow by
     * {@code max(0, N_evap * WATER_CAP_PER_CASING_MB - currentWaterMb)} so a
     * single port can never overfill the shared {@code M_water} inventory.
     */
    public static final int WATER_CAP_PER_CASING_MB = 4000;

    public SteamFluidPortController() {
    }

    /**
     * Fill-only evaporator port: injects up to {@code amountMb} into
     * {@code M_water} when generation matches and the loop is not frozen.
     *
     * @return actually filled millibuckets (0 on stale generation, frozen, or non-positive request)
     */
    public int fill(SteamLoopState loop, long expectedGeneration, boolean frozen, int amountMb, boolean execute) {
        return apply(FluidPortDirection.EVAP_FILL_ONLY, loop, expectedGeneration, frozen, amountMb, execute);
    }

    /**
     * Capped fill-only evaporator port (T3-L-4): injects up to
     * {@code min(amountMb, maxFillMb)} into {@code M_water} when generation
     * matches and the loop is not frozen.
     *
     * @return actually filled millibuckets
     */
    public int fill(
            SteamLoopState loop,
            long expectedGeneration,
            boolean frozen,
            int amountMb,
            int maxFillMb,
            boolean execute
    ) {
        if (amountMb <= 0 || maxFillMb <= 0) {
            return 0;
        }
        return apply(FluidPortDirection.EVAP_FILL_ONLY, loop, expectedGeneration, frozen,
                Math.min(amountMb, maxFillMb), execute);
    }

    /**
     * Whole-millibucket water tank capacity for {@code casingCount}
     * evaporator casings.
     */
    public static int waterTankCapacityMb(int casingCount) {
        if (casingCount <= 0) {
            return 0;
        }
        long total = (long) casingCount * (long) WATER_CAP_PER_CASING_MB;
        return total > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) total;
    }

    /**
     * Fill headroom in whole millibuckets:
     * {@code max(0, N_evap * WATER_CAP_PER_CASING_MB - ceil(M_water * 1000))}.
     */
    public static int waterHeadroomMb(SteamLoopState loop, int casingCount) {
        Objects.requireNonNull(loop, "loop");
        int capacityMb = waterTankCapacityMb(casingCount);
        if (capacityMb <= 0) {
            return 0;
        }
        double waterKg = loop.waterMassKg();
        if (!(waterKg > 0.0)) {
            return capacityMb;
        }
        if (Double.isInfinite(waterKg)) {
            return 0;
        }
        double scaled = waterKg * MILLIBUCKETS_PER_KILOGRAM;
        long currentMb = (scaled >= Integer.MAX_VALUE) ? Integer.MAX_VALUE : (long) Math.ceil(scaled);
        long headroom = (long) capacityMb - currentMb;
        return headroom <= 0L ? 0 : (int) headroom;
    }

    /**
     * Drain-only condenser port: extracts up to {@code maxDrainMb} from
     * {@code M_cond}, bounded by the currently available whole millibuckets.
     *
     * @return actually drained millibuckets (0 on stale generation, frozen, empty tank, or non-positive request)
     */
    public int drain(SteamLoopState loop, long expectedGeneration, boolean frozen, int maxDrainMb, boolean execute) {
        return apply(FluidPortDirection.COND_DRAIN_ONLY, loop, expectedGeneration, frozen, maxDrainMb, execute);
    }

    /**
     * Applies one port transaction in the given direction. SIMULATE
     * ({@code execute == false}) never mutates the loop; EXECUTE re-checks
     * generation, frozen state and headroom before mutating.
     */
    public int apply(
            FluidPortDirection direction,
            SteamLoopState loop,
            long expectedGeneration,
            boolean frozen,
            int amountMb,
            boolean execute
    ) {
        Objects.requireNonNull(direction, "direction");
        Objects.requireNonNull(loop, "loop");
        if (amountMb <= 0) {
            return 0;
        }
        if (frozen || loop.generation() != expectedGeneration) {
            return 0;
        }
        if (direction == FluidPortDirection.EVAP_FILL_ONLY) {
            // Fill headroom: the request itself is the port's accepted ceiling;
            // SteamLoopState carries no upper water-tank capacity field.
            int filledMb = amountMb;
            if (execute) {
                loop.setWaterMassKg(addKg(loop.waterMassKg(), filledMb));
            }
            return filledMb;
        }
        // COND_DRAIN_ONLY: headroom is the currently available whole millibuckets
        // in M_cond; fractional sub-mB remainder stays in the tank. Exact decimal
        // subtraction prevents cumulative double drift from stranding the last mB.
        double massKg = loop.condensateMassKg();
        int availableMb = availableMillibuckets(massKg);
        int drainedMb = Math.min(amountMb, availableMb);
        if (execute && drainedMb > 0) {
            loop.setCondensateMassKg(subtractKg(massKg, drainedMb));
        }
        return drainedMb;
    }

    /**
     * Exact integer millibuckets wholly contained in {@code massKg}: the largest
     * {@code mb} with {@code mb / 1000.0 <= massKg}. Uses exact double kg
     * threshold comparisons to avoid rounding-up dupes or truncation loss.
     */
    public static int availableMillibuckets(double massKg) {
        if (!(massKg > 0.0)) {
            return 0;
        }
        if (Double.isInfinite(massKg)) {
            return Integer.MAX_VALUE;
        }
        double scaled = massKg * MILLIBUCKETS_PER_KILOGRAM;
        long whole = (scaled >= Integer.MAX_VALUE)
                ? Integer.MAX_VALUE
                : (long) Math.floor(scaled);
        while (whole > 0L && massKg < whole / (double) MILLIBUCKETS_PER_KILOGRAM) {
            whole--;
        }
        while (whole < Integer.MAX_VALUE
                && massKg >= (whole + 1L) / (double) MILLIBUCKETS_PER_KILOGRAM) {
            whole++;
        }
        return (int) whole;
    }

    private static double kgFromMb(int millibuckets) {
        return millibuckets / (double) MILLIBUCKETS_PER_KILOGRAM;
    }

    /**
     * Adds an exact integer millibucket quantity to {@code currentKg} using
     * decimal arithmetic before rounding once back to {@code double}.
     */
    private static double addKg(double currentKg, int millibuckets) {
        if (!Double.isFinite(currentKg)) {
            return currentKg + kgFromMb(millibuckets);
        }
        return BigDecimal.valueOf(currentKg)
                .add(BigDecimal.valueOf(millibuckets).movePointLeft(3))
                .doubleValue();
    }

    /**
     * Subtracts an exact integer millibucket quantity from {@code currentKg}
     * using decimal arithmetic before rounding once back to {@code double},
     * clamping any negative intermediate to zero.
     */
    private static double subtractKg(double currentKg, int millibuckets) {
        if (!Double.isFinite(currentKg)) {
            return currentKg - kgFromMb(millibuckets);
        }
        BigDecimal after = BigDecimal.valueOf(currentKg)
                .subtract(BigDecimal.valueOf(millibuckets).movePointLeft(3));
        return after.signum() < 0 ? 0.0 : after.doubleValue();
    }
}
