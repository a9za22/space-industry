package com.spaceindustry.core.steam;

import com.spaceindustry.core.config.SimParams;
import com.spaceindustry.core.sim.BurnerState;
import com.spaceindustry.core.sim.FuelType;

import java.util.Objects;

/**
 * Firebox grate fuel-slot wrapper around {@link BurnerState}.
 *
 * <p>Ignition deducts exactly one fuel item once from the unlit slot when
 * {@link BurnerState#tick} starts a new burn. Breaking the block (mid-burn or
 * otherwise) calls {@link #onRemoved()}, which returns only the unignited slot
 * items; the currently burning item is never refunded as a whole item.</p>
 */
public final class FireboxGrateState {
    private final BurnerState burner;
    private boolean removed;

    public FireboxGrateState(SimParams params) {
        this(new BurnerState(Objects.requireNonNull(params, "params")));
    }

    public FireboxGrateState(BurnerState burner) {
        this.burner = Objects.requireNonNull(burner, "burner");
    }

    public record RemovedFuel(int coal, int briquette) {
        public RemovedFuel {
            if (coal < 0 || briquette < 0) {
                throw new IllegalArgumentException("removed fuel counts must be >= 0");
            }
        }

        public int total() {
            return coal + briquette;
        }
    }

    public BurnerState burner() {
        return burner;
    }

    public boolean isRemoved() {
        return removed;
    }

    public int loadCoal(int count) {
        if (removed) {
            return 0;
        }
        return burner.addCoal(count);
    }

    public int loadBriquette(int count) {
        if (removed) {
            return 0;
        }
        return burner.addBriquette(count);
    }

    public int extractCoal(int count) {
        if (removed || count <= 0) {
            return 0;
        }
        int taken = Math.min(count, burner.coalBuffer());
        burner.setCoalBuffer(burner.coalBuffer() - taken);
        return taken;
    }

    public int extractBriquette(int count) {
        if (removed || count <= 0) {
            return 0;
        }
        int taken = Math.min(count, burner.briquetteBuffer());
        burner.setBriquetteBuffer(burner.briquetteBuffer() - taken);
        return taken;
    }

    public void setUnlimitedCoal(boolean unlimitedCoal) {
        if (!removed) {
            burner.setUnlimitedCoal(unlimitedCoal);
        }
    }

    public int coalSlotCount() {
        return removed ? 0 : burner.coalBuffer();
    }

    public int briquetteSlotCount() {
        return removed ? 0 : burner.briquetteBuffer();
    }

    public int unignitedSlotCount() {
        return coalSlotCount() + briquetteSlotCount();
    }

    public FuelType activeFuel() {
        return removed ? FuelType.NONE : burner.activeFuel();
    }

    public double remainingFuelSeconds() {
        return removed ? 0.0 : burner.remainingFuelSeconds();
    }

    public boolean isSmothered() {
        return !removed && burner.isSmothered();
    }

    /**
     * Advances the wrapped burner; ignition consumes exactly one item once from
     * the slot, and the lit item continues burning across subsequent ticks.
     */
    public BurnerState.BurnStep tick(
            double dt,
            double roomTempC,
            boolean breached,
            boolean frozen,
            double currentSimTime
    ) {
        if (removed) {
            return new BurnerState.BurnStep(0.0, 0.0, 0.0, 0.0);
        }
        return burner.tick(dt, roomTempC, breached, frozen, currentSimTime);
    }

    /**
     * One-shot teardown: returns only unignited slot items and clears the slot.
     * The currently burning item (if any) is discarded without refund.
     */
    public RemovedFuel onRemoved() {
        if (removed) {
            return new RemovedFuel(0, 0);
        }
        int coal = burner.coalBuffer();
        int briquette = burner.briquetteBuffer();
        // Reset the underlying BurnerState in place so retained references never
        // observe stale lit fuel, smothered state or burn statistics.
        burner.reset();
        removed = true;
        return new RemovedFuel(coal, briquette);
    }
}
