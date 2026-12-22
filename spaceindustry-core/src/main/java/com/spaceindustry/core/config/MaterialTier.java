package com.spaceindustry.core.config;

public enum MaterialTier {
    T1(0.04),
    T2(0.08),
    T3(0.16),
    T4(0.24);

    private final double conductancePerFace;

    MaterialTier(double conductancePerFace) {
        this.conductancePerFace = conductancePerFace;
    }

    public double conductancePerFace() {
        return conductancePerFace;
    }
}
