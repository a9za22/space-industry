package com.spaceindustry.core.sim;

import java.util.OptionalDouble;

public record ProductionMetrics(
        double coalBurnedSeconds,
        double briquetteBurnedSeconds,
        double flameoutSeconds,
        double smotherSeconds,
        double coalBurnSecondsPerItem,
        int ingotsProduced,
        double reserveBurnableSeconds
) {
    public double totalCoalEquivUsed() {
        return coalBurnedSeconds / coalBurnSecondsPerItem;
    }

    public double totalActiveBurnSeconds() {
        return coalBurnedSeconds + briquetteBurnedSeconds;
    }

    public OptionalDouble biofuelRatio() {
        double active = totalActiveBurnSeconds();
        if (active <= 1e-12) {
            return OptionalDouble.empty();
        }
        return OptionalDouble.of(briquetteBurnedSeconds / active);
    }

    public boolean zeroExternalCoal() {
        return coalBurnedSeconds <= 1e-12;
    }

    public OptionalDouble ingotsPerCoal() {
        if (zeroExternalCoal()) {
            return OptionalDouble.empty();
        }
        return OptionalDouble.of(ingotsProduced / totalCoalEquivUsed());
    }
}
