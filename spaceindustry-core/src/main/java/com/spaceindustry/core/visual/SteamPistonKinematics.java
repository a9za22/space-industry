package com.spaceindustry.core.visual;

/**
 * Pure visual kinematics for the Victorian reciprocating steam piston:
 * exact RPM-to-rad/tick conversion (fixing the 20x speed error), continuous
 * phase integration without RPM-change phase jumps, exact 2:1 counter-rotating
 * 16-tooth / 8-tooth gear meshing, exact slider-crank connecting-rod closure,
 * smooth startup/coast-down inertia, and alternating TDC/BDC stroke triggers
 * for dual-side exhaust jets.
 *
 * <p>Contains zero Minecraft or Flywheel dependencies so it can be thoroughly
 * unit-tested in {@code spaceindustry-core} while keeping dedicated-server
 * classloading completely isolated from {@code client.*}.</p>
 */
public final class SteamPistonKinematics {
    /** Exact angular speed per RPM in radians per Minecraft tick (20 ticks/s * 60 s/min = 1200 ticks/min). */
    public static final double OMEGA_PER_RPM_TICK = (2.0 * Math.PI) / 1200.0;
    /** Exact gear ratio between the 16-tooth brass main gear and the 8-tooth pinion. */
    public static final double GEAR_RATIO = 2.0;
    /**
     * Half-tooth phase offset for the 8-tooth pinion (22.5 deg = pi/8 rad) so
     * that when the 16-tooth main gear points a tooth at +X (angle 0), the
     * pinion presents a tooth valley at -X (angle pi).
     */
    public static final double PINION_PHASE_OFFSET_RAD = Math.PI / 8.0;

    /** Pitch radii & center spacing in model pixels (1 block = 16 px). */
    public static final double MAIN_GEAR_PITCH_PX = 3.6;
    public static final double PINION_PITCH_PX = 1.8;
    public static final double GEAR_CENTER_DISTANCE_PX = MAIN_GEAR_PITCH_PX + PINION_PITCH_PX; // 5.4 px

    /** Slider-crank geometry in model pixels (centered at block center X=8, Z=8). */
    public static final double CRANK_CENTER_X_PX = 8.0;
    public static final double CRANK_CENTER_Z_PX = 8.0;
    public static final double CRANK_RADIUS_PX = 1.4;
    public static final double CONROD_LENGTH_PX = 3.2;

    /** Maximum frame delta-time clamp in ticks to survive client lag spikes cleanly. */
    public static final double MAX_DT_TICKS = 5.0;
    private static final double TWO_PI = 2.0 * Math.PI;
    private static final double ACCEL_RATE_PER_TICK = 0.16;
    private static final double COAST_RATE_PER_TICK = 0.10;
    private static final double STOP_SNAP_RPM = 0.15;

    private SteamPistonKinematics() {
    }

    public enum VisualRegime {
        STOPPED,
        STARTUP,
        LOADED,
        SURGING,
        RELIEF
    }

    /**
     * Exact kinematic pose for a single rendered frame in canonical {@code axis=y}
     * local pixel/radian coordinates.
     */
    public record Pose(
            double largeGearAngleRad,
            double smallGearAngleRad,
            double flywheelAngleRad,
            double crankPinXPx,
            double crankPinZPx,
            double crossheadXPx,
            double conrodTiltRad,
            double surgingWobbleRad,
            double visualRpm,
            VisualRegime regime,
            boolean tdcExhaustA,
            boolean bdcExhaustB
    ) {
    }

    /** Computes the exact instantaneous pose at a given unwrapped or wrapped crank phase. */
    public static Pose poseAt(
            double phaseRad,
            double visualRpm,
            double timeTicks,
            VisualRegime regime,
            boolean surging,
            boolean tdcExhaustA,
            boolean bdcExhaustB) {
        double wrapped = wrapAngle(phaseRad);
        double smallAngle = -GEAR_RATIO * wrapped + PINION_PHASE_OFFSET_RAD;
        double cosT = Math.cos(wrapped);
        double sinT = Math.sin(wrapped);
        double pinX = CRANK_CENTER_X_PX + CRANK_RADIUS_PX * cosT;
        double pinZ = CRANK_CENTER_Z_PX - CRANK_RADIUS_PX * sinT;
        double lateral = CRANK_RADIUS_PX * sinT;
        double dx = Math.sqrt(Math.max(0.0, CONROD_LENGTH_PX * CONROD_LENGTH_PX - lateral * lateral));
        double crossheadX = pinX - dx;
        double sinTilt = Math.max(-1.0, Math.min(1.0, lateral / CONROD_LENGTH_PX));
        double rodTiltRad = Math.asin(sinTilt);
        double wobble = (surging && visualRpm > 0.5)
                ? 0.045 * Math.sin(timeTicks * 1.65)
                : 0.0;
        return new Pose(
                wrapped,
                smallAngle,
                wrapped,
                pinX,
                pinZ,
                crossheadX,
                rodTiltRad,
                wobble,
                visualRpm,
                regime,
                tdcExhaustA,
                bdcExhaustB
        );
    }

    public static double wrapAngle(double angleRad) {
        if (!Double.isFinite(angleRad)) {
            return 0.0;
        }
        double wrapped = angleRad % TWO_PI;
        return wrapped < 0.0 ? wrapped + TWO_PI : wrapped;
    }

    /**
     * Stateful per-piston animator that integrates continuous phase without
     * jumping when synced RPM changes, ramps smoothly on startup/stop, and
     * reports alternating TDC/BDC stroke crossings for side exhaust jets.
     */
    public static final class Animator {
        private double phaseRad;
        private double visualRpm;
        private double lastTimeTicks = Double.NaN;

        public Animator() {
        }

        public Animator(double initialPhaseRad) {
            this.phaseRad = wrapAngle(initialPhaseRad);
        }

        public double phaseRad() {
            return phaseRad;
        }

        public double visualRpm() {
            return visualRpm;
        }

        public Pose update(double timeTicks, double targetRpm, boolean surging,
                           boolean reliefActive, boolean frozen) {
            double safeTime = Double.isFinite(timeTicks) ? timeTicks : 0.0;
            double dt;
            if (Double.isNaN(lastTimeTicks)) {
                dt = 0.0;
            } else {
                dt = safeTime - lastTimeTicks;
                if (!Double.isFinite(dt) || dt < 0.0) {
                    dt = 0.0;
                } else if (dt > MAX_DT_TICKS) {
                    dt = MAX_DT_TICKS;
                }
            }
            lastTimeTicks = safeTime;

            double cleanTarget = (frozen || !Double.isFinite(targetRpm) || targetRpm <= 0.0)
                    ? 0.0 : Math.abs(targetRpm);

            if (frozen) {
                visualRpm = 0.0;
            } else if (dt > 0.0) {
                double rate = cleanTarget >= visualRpm ? ACCEL_RATE_PER_TICK : COAST_RATE_PER_TICK;
                double alpha = 1.0 - Math.exp(-dt * rate);
                visualRpm += (cleanTarget - visualRpm) * alpha;
                if (cleanTarget == 0.0 && visualRpm < STOP_SNAP_RPM) {
                    visualRpm = 0.0;
                }
            } else if (visualRpm == 0.0 && cleanTarget > 0.0 && Double.isFinite(cleanTarget)) {
                // First frame on an already-running piston starts cleanly from rest
                // so startup acceleration is visible without an initial phase jump.
                visualRpm = 0.0;
            }

            boolean tdcCrossed = false;
            boolean bdcCrossed = false;
            if (!frozen && dt > 0.0 && visualRpm > 0.0) {
                double omega = visualRpm * OMEGA_PER_RPM_TICK;
                if (surging && visualRpm > 0.5) {
                    // Rhythmic backpressure stutter while keeping forward rotation.
                    omega *= (1.0 + 0.28 * Math.sin(safeTime * 0.85));
                }
                double deltaPhase = Math.max(0.0, omega * dt);
                double prev = phaseRad;
                double next = prev + deltaPhase;
                if (deltaPhase > 0.0) {
                    if (prev < Math.PI && next >= Math.PI) {
                        tdcCrossed = true;
                    }
                    if (next >= TWO_PI) {
                        bdcCrossed = true;
                        if (next - TWO_PI >= Math.PI) {
                            tdcCrossed = true;
                        }
                    }
                }
                phaseRad = wrapAngle(next);
            }

            VisualRegime regime = classifyRegime(cleanTarget, visualRpm, surging, reliefActive, frozen);
            return poseAt(phaseRad, visualRpm, safeTime, regime, surging && !frozen, tdcCrossed, bdcCrossed);
        }

        /**
         * Snaps visual RPM immediately (useful for deterministic unit tests
         * verifying steady-state angular velocity without ramp transient).
         */
        public void snapRpmForTest(double rpm) {
            this.visualRpm = Math.max(0.0, rpm);
        }

        private static VisualRegime classifyRegime(
                double targetRpm, double visualRpm, boolean surging, boolean reliefActive, boolean frozen) {
            if (frozen || (targetRpm <= 0.5 && visualRpm <= 0.5)) {
                return VisualRegime.STOPPED;
            }
            if (surging) {
                return VisualRegime.SURGING;
            }
            if (reliefActive) {
                return VisualRegime.RELIEF;
            }
            if (targetRpm > 1.0 && visualRpm < targetRpm * 0.82) {
                return VisualRegime.STARTUP;
            }
            return VisualRegime.LOADED;
        }
    }
}
