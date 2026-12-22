package com.spaceindustry.core.math;

import java.util.Arrays;

/**
 * Piecewise linear curve with endpoint clamping.
 */
public final class PiecewiseLinearCurve {
    private final double[] temps;
    private final double[] values;

    public PiecewiseLinearCurve(double[] temps, double[] values) {
        if (temps == null || values == null || temps.length == 0 || temps.length != values.length) {
            throw new IllegalArgumentException("Curve points must be non-empty and matched in length");
        }
        for (int i = 1; i < temps.length; i++) {
            if (temps[i] <= temps[i - 1]) {
                throw new IllegalArgumentException("Curve temperatures must be strictly increasing");
            }
        }
        this.temps = Arrays.copyOf(temps, temps.length);
        this.values = Arrays.copyOf(values, values.length);
    }

    public double sample(double tempC) {
        if (tempC <= temps[0]) {
            return values[0];
        }
        int last = temps.length - 1;
        if (tempC >= temps[last]) {
            return values[last];
        }
        for (int i = 0; i < last; i++) {
            double t0 = temps[i];
            double t1 = temps[i + 1];
            if (tempC >= t0 && tempC <= t1) {
                double frac = (tempC - t0) / (t1 - t0);
                return values[i] + (values[i + 1] - values[i]) * frac;
            }
        }
        return values[last];
    }
}
