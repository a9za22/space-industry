package com.spaceindustry.core.steam;

import com.spaceindustry.core.math.PiecewiseLinearCurve;
import java.util.Objects;

/**
 * Monotone piecewise-linear saturation relation between gauge pressure and
 * saturation temperature. Endpoint clamped and NaN-safe.
 */
public final class SaturationCurve {
    private static final double MIN_PRESSURE_POINT_KPA = 0.0;
    private static final double MAX_PRESSURE_POINT_KPA = 600.0;
    private static final double MIN_TEMP_C = 100.0;
    private static final double MAX_TEMP_C = 165.0;
    private static final double[] PRESSURE_KPA_POINTS = {0.0, 100.0, 300.0, 600.0};
    private static final double[] TEMP_C_POINTS = {100.0, 120.0, 144.0, 165.0};

    private final PiecewiseLinearCurve pressureToTemp;
    private final PiecewiseLinearCurve tempToPressure;
    private final double maxGaugeKpa;

    public SaturationCurve(double maxGaugeKpa) {
        if (!Double.isFinite(maxGaugeKpa) || maxGaugeKpa < MAX_PRESSURE_POINT_KPA) {
            throw new IllegalArgumentException(
                    "maxGaugeKpa must be finite and >= " + MAX_PRESSURE_POINT_KPA + " kPa, got " + maxGaugeKpa);
        }
        this.maxGaugeKpa = maxGaugeKpa;
        this.pressureToTemp = new PiecewiseLinearCurve(PRESSURE_KPA_POINTS, TEMP_C_POINTS);
        this.tempToPressure = new PiecewiseLinearCurve(TEMP_C_POINTS, PRESSURE_KPA_POINTS);
    }

    public SaturationCurve() {
        this(MAX_PRESSURE_POINT_KPA);
    }

    public double maxGaugeKpa() {
        return maxGaugeKpa;
    }

    public double tSatFromGaugeKpa(double pGaugeKpa) {
        if (Double.isNaN(pGaugeKpa) || pGaugeKpa <= MIN_PRESSURE_POINT_KPA) {
            return MIN_TEMP_C;
        }
        double clamped = Math.min(pGaugeKpa, maxGaugeKpa);
        return pressureToTemp.sample(clamped);
    }

    public double gaugeKpaFromTSat(double tSatC) {
        if (Double.isNaN(tSatC) || tSatC <= MIN_TEMP_C) {
            return MIN_PRESSURE_POINT_KPA;
        }
        if (tSatC >= MAX_TEMP_C) {
            return MAX_PRESSURE_POINT_KPA;
        }
        return tempToPressure.sample(tSatC);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof SaturationCurve other)) {
            return false;
        }
        return Double.compare(maxGaugeKpa, other.maxGaugeKpa) == 0;
    }

    @Override
    public int hashCode() {
        return Objects.hash(Double.hashCode(maxGaugeKpa));
    }
}
