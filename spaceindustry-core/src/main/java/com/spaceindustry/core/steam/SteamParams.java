package com.spaceindustry.core.steam;

/**
 * Immutable steam-cycle parameter set shared by the pure-Java core.
 *
 * <p>Units: gauge pressure in kPa, mass in kg, thermal energy in U, specific
 * enthalpy in U/kg, heat conductance in U/(s*C).</p>
 */
public record SteamParams(
        double pAtmKpa,
        double pMaxKpa,
        double latentHeatHfg,
        double kEvap,
        double kCond,
        double kEos,
        double vCell,
        double vMin,
        double condCapKgPerPipe,
        double dPiston,
        double etaMech,
        double etaCap,
        double etaLoss,
        double kSuPerU,
        double kRpm,
        double pRatedKpa,
        double rpmMax,
        double pReliefDefaultKpa,
        double solidThermalMassPerBrick,
        double openExhaustCoeff,
        double reliefCoeff,
        int maxIter,
        int maxSubsplits,
        SaturationCurve saturationCurve
) {
    public static final double STANDARD_ATMOSPHERE_KPA = 101.325;
    public static final double MAX_ETA_CAP_PLUS_LOSS = 0.95;

    public SteamParams {
        if (!Double.isFinite(pAtmKpa)
                || Math.abs(pAtmKpa - STANDARD_ATMOSPHERE_KPA) > 1e-9) {
            throw new IllegalArgumentException(
                    "pAtmKpa must equal " + STANDARD_ATMOSPHERE_KPA + " kPa, got " + pAtmKpa);
        }
        // Finite guards (M-1) close the NaN loophole in comparisons. The 1e-9
        // tolerance absorbs decimal rounding of legal sums such as 0.85 + 0.10,
        // which evaluate to 0.9500000000000001 in binary floating point.
        if (!Double.isFinite(etaCap) || !Double.isFinite(etaLoss)
                || etaCap < 0.0 || etaLoss < 0.0
                || etaCap + etaLoss > MAX_ETA_CAP_PLUS_LOSS + 1e-9) {
            throw new IllegalArgumentException(
                    "etaCap + etaLoss must be within [0, " + MAX_ETA_CAP_PLUS_LOSS + "], got "
                            + etaCap + " + " + etaLoss);
        }
        if (!Double.isFinite(pMaxKpa) || !(pMaxKpa > 0.0)) {
            throw new IllegalArgumentException("pMaxKpa must be positive, got " + pMaxKpa);
        }
        if (!Double.isFinite(latentHeatHfg) || !(latentHeatHfg > 0.0)) {
            throw new IllegalArgumentException("latentHeatHfg must be positive, got " + latentHeatHfg);
        }
        if (!Double.isFinite(vMin) || !(vMin > 0.0)) {
            throw new IllegalArgumentException("vMin must be positive, got " + vMin);
        }
        if (saturationCurve == null) {
            throw new IllegalArgumentException("saturationCurve must not be null");
        }
    }

    /**
     * Frozen Phase 0 calibrated defaults. The dual-room reachability sweep
     * (west hot room 108-138 C, east cold room 38-44 C with one 540 U/s
     * firebox_grate, a 5 m2 evaporator plate, one base condenser pipe doubled
     * to two, and closed louver) selected these candidate constants while
     * keeping T14 conservation/stability tests green. Global invariants
     * (pAtmKpa = 101.325, etaCap + etaLoss <= 0.95, maxIter = 8,
     * maxSubsplits = 4 and fixed saturation knots) remain pinned.
     */
    public static SteamParams defaults() {
        double pMaxKpa = 600.0;
        return new SteamParams(
                STANDARD_ATMOSPHERE_KPA,
                pMaxKpa,
                500.0,
                4.0,
                1.5,
                300.0,
                1.0,
                0.25,
                1.0,
                0.003,
                0.75,
                0.85,
                0.08,
                1.0,
                64.0,
                100.0,
                256.0,
                450.0,
                24.0,
                0.2,
                0.05,
                8,
                4,
                new SaturationCurve(pMaxKpa)
        );
    }
}
