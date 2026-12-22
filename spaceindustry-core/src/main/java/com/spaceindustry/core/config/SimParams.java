package com.spaceindustry.core.config;

import com.spaceindustry.core.math.PiecewiseLinearCurve;
import com.spaceindustry.core.steam.SteamParams;

public record SimParams(
        double ambientTempC,
        double heatCapacityPerVoxel,
        int substepsPerSecond,
        double burnerPowerU,
        double coalBurnSeconds,
        double briquetteBurnSeconds,
        double smotherTriggerTempC,
        double smotherResumeTempC,
        double smelterPowerU,
        double smelterBaseSeconds,
        int smelterInputPerBatch,
        int smelterOutputPerBatch,
        double smelterOverheatOnC,
        double smelterOverheatOffC,
        double dryerPowerU,
        double dryerBaseSeconds,
        int dryerInputPerBatch,
        int dryerOutputPerBatch,
        double dryerNearScorchOnC,
        double dryerScorchOnC,
        double dryerScorchOffC,
        double cropBaseSeconds,
        double cropDarkLightMultiplier,
        double cropHeatStressOnC,
        double cropHeatStressOffC,
        double grilleConductanceFull,
        double ductLengthFactor,
        int ductMaxLength,
        double ductInsulatedLossPerCell,
        double ductUninsulatedLossPerCell,
        double openDoorExtraConductance,
        double alertDebounceSeconds,
        int maxRoomVolume,
        int bufferCapacity,
        PiecewiseLinearCurve smelterCurve,
        PiecewiseLinearCurve dryerCurve,
        PiecewiseLinearCurve cropCurve,
        SteamParams steamParams
) {
    public SimParams {
        if (steamParams == null) {
            steamParams = SteamParams.defaults();
        }
    }

    /**
     * Backward-compatible v0.4 constructor supplying default v0.5 steam parameters.
     */
    public SimParams(
            double ambientTempC,
            double heatCapacityPerVoxel,
            int substepsPerSecond,
            double burnerPowerU,
            double coalBurnSeconds,
            double briquetteBurnSeconds,
            double smotherTriggerTempC,
            double smotherResumeTempC,
            double smelterPowerU,
            double smelterBaseSeconds,
            int smelterInputPerBatch,
            int smelterOutputPerBatch,
            double smelterOverheatOnC,
            double smelterOverheatOffC,
            double dryerPowerU,
            double dryerBaseSeconds,
            int dryerInputPerBatch,
            int dryerOutputPerBatch,
            double dryerNearScorchOnC,
            double dryerScorchOnC,
            double dryerScorchOffC,
            double cropBaseSeconds,
            double cropDarkLightMultiplier,
            double cropHeatStressOnC,
            double cropHeatStressOffC,
            double grilleConductanceFull,
            double ductLengthFactor,
            int ductMaxLength,
            double ductInsulatedLossPerCell,
            double ductUninsulatedLossPerCell,
            double openDoorExtraConductance,
            double alertDebounceSeconds,
            int maxRoomVolume,
            int bufferCapacity,
            PiecewiseLinearCurve smelterCurve,
            PiecewiseLinearCurve dryerCurve,
            PiecewiseLinearCurve cropCurve
    ) {
        this(
                ambientTempC, heatCapacityPerVoxel, substepsPerSecond,
                burnerPowerU, coalBurnSeconds, briquetteBurnSeconds,
                smotherTriggerTempC, smotherResumeTempC,
                smelterPowerU, smelterBaseSeconds, smelterInputPerBatch, smelterOutputPerBatch,
                smelterOverheatOnC, smelterOverheatOffC,
                dryerPowerU, dryerBaseSeconds, dryerInputPerBatch, dryerOutputPerBatch,
                dryerNearScorchOnC, dryerScorchOnC, dryerScorchOffC,
                cropBaseSeconds, cropDarkLightMultiplier, cropHeatStressOnC, cropHeatStressOffC,
                grilleConductanceFull, ductLengthFactor, ductMaxLength,
                ductInsulatedLossPerCell, ductUninsulatedLossPerCell,
                openDoorExtraConductance, alertDebounceSeconds, maxRoomVolume, bufferCapacity,
                smelterCurve, dryerCurve, cropCurve, SteamParams.defaults()
        );
    }

    public static final PiecewiseLinearCurve SMELT_V04 = new PiecewiseLinearCurve(
            new double[]{62.0, 70.0, 84.0, 88.0, 96.0},
            new double[]{0.0, 1.0, 1.0, 0.95, 0.40}
    );

    public static final PiecewiseLinearCurve DRY_V04 = new PiecewiseLinearCurve(
            new double[]{35.0, 38.0, 43.0, 48.0, 62.0, 68.0},
            new double[]{0.0, 0.9, 0.9, 1.8, 1.8, 0.0}
    );

    public static final PiecewiseLinearCurve CROP_V04 = new PiecewiseLinearCurve(
            new double[]{20.0, 35.0, 38.0, 43.0, 46.0, 48.0},
            new double[]{0.25, 0.65, 1.0, 1.0, 0.7, 0.0}
    );

    public static SimParams defaults() {
        return new SimParams(
                20.0,
                1.2,
                4,
                540.0,
                80.0,
                16.0,
                150.0,
                140.0,
                60.0,
                20.0,
                2,
                3,
                96.0,
                93.0,
                15.0,
                24.0,
                4,
                1,
                65.0,
                68.0,
                62.0,
                60.0,
                0.15,
                43.0,
                42.0,
                14.0,
                0.04,
                24,
                0.05,
                0.16,
                1.2,
                3.0,
                2048,
                64,
                SMELT_V04,
                DRY_V04,
                CROP_V04,
                SteamParams.defaults()
        );
    }

    public double substepSeconds() {
        return 1.0 / substepsPerSecond;
    }

    public SimParams withBriquetteBurnSeconds(double seconds) {
        return new SimParams(
                ambientTempC, heatCapacityPerVoxel, substepsPerSecond,
                burnerPowerU, coalBurnSeconds, seconds, smotherTriggerTempC, smotherResumeTempC,
                smelterPowerU, smelterBaseSeconds, smelterInputPerBatch, smelterOutputPerBatch,
                smelterOverheatOnC, smelterOverheatOffC,
                dryerPowerU, dryerBaseSeconds, dryerInputPerBatch, dryerOutputPerBatch,
                dryerNearScorchOnC, dryerScorchOnC, dryerScorchOffC,
                cropBaseSeconds, cropDarkLightMultiplier, cropHeatStressOnC, cropHeatStressOffC,
                grilleConductanceFull, ductLengthFactor, ductMaxLength,
                ductInsulatedLossPerCell, ductUninsulatedLossPerCell,
                openDoorExtraConductance, alertDebounceSeconds, maxRoomVolume, bufferCapacity,
                smelterCurve, dryerCurve, cropCurve, steamParams
        );
    }

    public SimParams withSteamParams(SteamParams newSteamParams) {
        return new SimParams(
                ambientTempC, heatCapacityPerVoxel, substepsPerSecond,
                burnerPowerU, coalBurnSeconds, briquetteBurnSeconds, smotherTriggerTempC, smotherResumeTempC,
                smelterPowerU, smelterBaseSeconds, smelterInputPerBatch, smelterOutputPerBatch,
                smelterOverheatOnC, smelterOverheatOffC,
                dryerPowerU, dryerBaseSeconds, dryerInputPerBatch, dryerOutputPerBatch,
                dryerNearScorchOnC, dryerScorchOnC, dryerScorchOffC,
                cropBaseSeconds, cropDarkLightMultiplier, cropHeatStressOnC, cropHeatStressOffC,
                grilleConductanceFull, ductLengthFactor, ductMaxLength,
                ductInsulatedLossPerCell, ductUninsulatedLossPerCell,
                openDoorExtraConductance, alertDebounceSeconds, maxRoomVolume, bufferCapacity,
                smelterCurve, dryerCurve, cropCurve, newSteamParams
        );
    }
}
