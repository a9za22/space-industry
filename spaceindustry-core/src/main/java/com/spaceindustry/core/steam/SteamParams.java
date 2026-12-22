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
        if (Math.abs(pAtmKpa - STANDARD_ATMOSPHERE_KPA) > 1e-9) {
            throw new IllegalArgumentException(
                    "pAtmKpa must equal " + STANDARD_ATMOSPHERE_KPA + " kPa, got " + pAtmKpa);
        }
        if (etaCap < 0.0 || etaLoss < 0.0 || etaCap + etaLoss > MAX_ETA_CAP_PLUS_LOSS + 1e-9) {
            throw new IllegalArgumentException(
                    "etaCap + etaLoss must be within [0, " + MAX_ETA_CAP_PLUS_LOSS + "], got "
                            + etaCap + " + " + etaLoss);
        }
        if (!(pMaxKpa > 0.0)) {
            throw new IllegalArgumentException("pMaxKpa must be positive, got " + pMaxKpa);
        }
        if (!(latentHeatHfg > 0.0)) {
            throw new IllegalArgumentException("latentHeatHfg must be positive, got " + latentHeatHfg);
        }
        if (!(vMin > 0.0)) {
            throw new IllegalArgumentException("vMin must be positive, got " + vMin);
        }
        if (saturationCurve == null) {
            throw new IllegalArgumentException("saturationCurve must not be null");
        }
    }

    public static SteamParams defaults() {
        double pMaxKpa = 600.0;
        return new SteamParams(
                STANDARD_ATMOSPHERE_KPA,
                pMaxKpa,
                500.0,
                3.0,
                3.0,
                300.0,
                1.0,
                0.25,
                1.0,
                0.002,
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
