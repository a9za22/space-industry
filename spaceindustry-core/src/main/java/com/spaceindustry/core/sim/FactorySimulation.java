package com.spaceindustry.core.sim;

import com.spaceindustry.core.config.SimParams;
import com.spaceindustry.core.thermal.ThermalEdge;
import com.spaceindustry.core.thermal.ThermalNetworkSolver;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.DoubleUnaryOperator;

/**
 * Multi-step double/single room simulation implementing Demo v0.4 §4.3 timeline.
 */
public final class FactorySimulation {
    private static final double DEFAULT_WHEAT_DELAY = 2.0;
    private static final double DEFAULT_BRICK_DELAY = 1.0;

    private final SimParams params;
    private final ThermalNetworkSolver solver;
    private final int smeltVolume;
    private final int greenVolume;
    private final double smeltEnvG;
    private final double greenEnvG;
    private final boolean singleRoom;

    private double opening;
    private DoubleUnaryOperator grilleSchedule;
    private boolean recirculateBriquettes = true;
    private double wheatDelay = DEFAULT_WHEAT_DELAY;
    private double brickDelay = DEFAULT_BRICK_DELAY;

    private final BurnerState burner;
    private final List<SmelterState> smelters = new ArrayList<>();
    private final List<CropBedState> beds = new ArrayList<>();
    private final List<DryerState> dryers = new ArrayList<>();
    private final List<TransitItem> transit = new ArrayList<>();
    private int sharedWheatBuffer;

    private final DebouncedAlert cropHeatAlert;
    private final DebouncedAlert smelterOverheatAlert;
    private final DebouncedAlert dryerNearScorchAlert;
    private final DebouncedAlert dryerScorchStopAlert;

    private double storedSmeltU;
    private double storedGreenU;
    private double timeSeconds;
    private final HeatLedger ledger;
    private final Map<String, Double> events = new LinkedHashMap<>();
    private final List<Sample> samples = new ArrayList<>();

    private record TransitItem(double arriveAt, boolean isBriquette) {
    }

    public record Sample(
            double timeSeconds,
            double smeltTempC,
            double greenTempC,
            double smeltRate,
            double cropRate,
            int activeSmelters
    ) {
    }

    public record WindowStats(
            double avgSmeltTempC,
            double avgGreenTempC,
            double minGreenTempC,
            double maxGreenTempC,
            double avgSmeltRate,
            double avgCropRate
    ) {
    }

    private FactorySimulation(
            SimParams params,
            double opening,
            int smeltVolume,
            int greenVolume,
            double smeltEnvG,
            double greenEnvG,
            int nSmelters,
            int nBeds,
            int nDryers,
            boolean staggerBeds,
            boolean singleRoom
    ) {
        this.params = params;
        this.solver = new ThermalNetworkSolver(params);
        this.opening = ThermalEdge.clamp01(opening);
        this.smeltVolume = smeltVolume;
        this.greenVolume = greenVolume;
        this.smeltEnvG = smeltEnvG;
        this.greenEnvG = greenEnvG;
        this.singleRoom = singleRoom;
        this.burner = new BurnerState(params);
        for (int i = 0; i < nSmelters; i++) {
            smelters.add(new SmelterState(params, true));
        }
        for (int i = 0; i < nBeds; i++) {
            CropBedState bed = new CropBedState(params, true);
            bed.setProgressForTest(staggerBeds ? ((double) i / nBeds) : 0.0);
            beds.add(bed);
        }
        for (int i = 0; i < nDryers; i++) {
            dryers.add(new DryerState(params));
        }
        this.cropHeatAlert = new DebouncedAlert(params.cropHeatStressOnC(), params.cropHeatStressOffC(), true, params.alertDebounceSeconds());
        this.smelterOverheatAlert = new DebouncedAlert(params.smelterOverheatOnC(), params.smelterOverheatOffC(), true, params.alertDebounceSeconds());
        this.dryerNearScorchAlert = new DebouncedAlert(params.dryerNearScorchOnC(), params.dryerScorchOffC(), true, params.alertDebounceSeconds());
        this.dryerScorchStopAlert = new DebouncedAlert(params.dryerScorchOnC(), params.dryerScorchOffC(), true, params.alertDebounceSeconds());
        this.ledger = new HeatLedger(0.0);
    }

    public static FactorySimulation createSection7DoubleRoom(SimParams params, double opening, boolean staggerBeds) {
        return new FactorySimulation(params, opening, 100, 100, 4.64, 8.64, 2, 6, 1, staggerBeds, false);
    }

    public static FactorySimulation createCustomDoubleRoom(
            SimParams params,
            double opening,
            int nSmelters,
            int nBeds,
            int nDryers,
            boolean staggerBeds
    ) {
        return new FactorySimulation(params, opening, 100, 100, 4.64, 8.64, nSmelters, nBeds, nDryers, staggerBeds, false);
    }

    public static FactorySimulation createSingleRoom(SimParams params, int volume, double envConductance, int nSmelters) {
        return new FactorySimulation(params, 0.0, volume, 0, envConductance, 0.0, nSmelters, 0, 0, false, true);
    }

    public void setOpening(double opening) {
        this.opening = ThermalEdge.clamp01(opening);
    }

    public void setGrilleSchedule(DoubleUnaryOperator schedule) {
        this.grilleSchedule = schedule;
    }

    public void setRecirculateBriquettes(boolean recirculate) {
        this.recirculateBriquettes = recirculate;
    }

    public void setCoal(int count) {
        burner.setUnlimitedCoal(false);
        burner.setCoalBuffer(count);
    }

    public void setUnlimitedCoal(boolean unlimited) {
        burner.setUnlimitedCoal(unlimited);
    }

    public int removeAllRemainingCoal() {
        return burner.removeAllCoal();
    }

    public void setUnlimitedOre(boolean unlimited) {
        for (SmelterState s : smelters) {
            s.setUnlimitedOre(unlimited);
        }
    }

    public void setUnlimitedOutput(boolean unlimited) {
        for (SmelterState s : smelters) {
            s.setUnlimitedOutput(unlimited);
        }
        for (DryerState d : dryers) {
            d.setUnlimitedOutput(unlimited);
        }
    }

    public double timeSeconds() {
        return timeSeconds;
    }

    public double smeltTempC() {
        return params.ambientTempC() + storedSmeltU / (params.heatCapacityPerVoxel() * smeltVolume);
    }

    public double greenTempC() {
        if (singleRoom) {
            return params.ambientTempC();
        }
        return params.ambientTempC() + storedGreenU / (params.heatCapacityPerVoxel() * greenVolume);
    }

    public BurnerState burner() {
        return burner;
    }

    public HeatLedger ledger() {
        return ledger;
    }

    public boolean allSmeltersIdle() {
        for (SmelterState s : smelters) {
            if (s.isLocked()) {
                return false;
            }
        }
        return true;
    }

    public boolean hasEvent(String name) {
        return events.containsKey(name);
    }

    public double eventTime(String name) {
        Double val = events.get(name);
        if (val == null) {
            throw new IllegalStateException("Event not recorded: " + name);
        }
        return val;
    }

    private void mark(String name) {
        events.putIfAbsent(name, timeSeconds);
    }

    public int smelterBatchesCompleted() {
        int sum = 0;
        for (SmelterState s : smelters) {
            sum += s.batchesCompleted();
        }
        return sum;
    }

    public int ingotsProduced() {
        int sum = 0;
        for (SmelterState s : smelters) {
            sum += s.ingotsProduced();
        }
        return sum;
    }

    public int bricksMade() {
        int sum = 0;
        for (DryerState d : dryers) {
            sum += d.briquettesProduced();
        }
        return sum;
    }

    public boolean dryerNearScorchAlertActive() {
        return dryerNearScorchAlert.isActive();
    }

    public boolean dryerScorchStopAlertActive() {
        return dryerScorchStopAlert.isActive();
    }

    public double reserveBurnableSeconds() {
        double r = (burner.activeFuel() == FuelType.BRIQUETTE) ? burner.remainingFuelSeconds() : 0.0;
        double brickCount = burner.briquetteBuffer();
        double wheatEquiv = sharedWheatBuffer;
        for (TransitItem item : transit) {
            if (item.isBriquette()) {
                brickCount += 1.0;
            } else {
                wheatEquiv += 1.0;
            }
        }
        for (DryerState d : dryers) {
            wheatEquiv += d.inputWheat();
            if (d.isLocked()) {
                wheatEquiv += params.dryerInputPerBatch();
            }
            brickCount += d.outputBriquettes();
        }
        for (CropBedState bed : beds) {
            wheatEquiv += bed.progress();
        }
        return r + params.briquetteBurnSeconds() * brickCount + (params.briquetteBurnSeconds() / params.dryerInputPerBatch()) * wheatEquiv;
    }

    public ProductionMetrics metrics() {
        return new ProductionMetrics(
                burner.coalBurnedSeconds(),
                burner.briquetteBurnedSeconds(),
                burner.flameoutSeconds(),
                burner.smotherSeconds(),
                params.coalBurnSeconds(),
                ingotsProduced(),
                reserveBurnableSeconds()
        );
    }

    public void step() {
        double dt = params.substepSeconds();
        if (grilleSchedule != null) {
            opening = ThermalEdge.clamp01(grilleSchedule.applyAsDouble(timeSeconds));
        }

        // Deliver arrived transit items
        Iterator<TransitItem> it = transit.iterator();
        while (it.hasNext()) {
            TransitItem item = it.next();
            if (item.arriveAt() <= timeSeconds + 1e-12) {
                if (item.isBriquette()) {
                    burner.addBriquetteUnbounded(1);
                } else {
                    sharedWheatBuffer++;
                }
                it.remove();
            }
        }

        // Snapshot temperatures at start of substep
        double ts = smeltTempC();
        double tg = greenTempC();

        BurnerState.BurnStep burnStep = burner.tick(dt, ts, false, false, timeSeconds);
        if (burner.hasFirstBriquetteBurned()) {
            events.putIfAbsent("first_brick_burn", burner.firstBriquetteBurnTime());
        }

        double rs = params.smelterCurve().sample(ts);
        double qSmelt = 0.0;
        int activeSmelters = 0;
        for (SmelterState s : smelters) {
            int beforeBatches = s.batchesCompleted();
            qSmelt += s.tick(dt, ts, false);
            if (s.batchesCompleted() > beforeBatches) {
                mark("first_ingot");
            }
            if (s.isLocked()) {
                activeSmelters++;
            }
        }

        double rc = singleRoom ? 0.0 : params.cropCurve().sample(tg);
        for (CropBedState bed : beds) {
            int harvested = bed.tick(dt, tg, true);
            if (harvested > 0) {
                transit.add(new TransitItem(timeSeconds + wheatDelay, false));
                mark("first_wheat");
            }
        }

        double qDry = 0.0;
        for (DryerState d : dryers) {
            if (!d.isLocked() && sharedWheatBuffer >= params.dryerInputPerBatch()) {
                sharedWheatBuffer -= params.dryerInputPerBatch();
                d.addWheatUnbounded(params.dryerInputPerBatch());
            }
            qDry += d.tick(dt, tg, false, () -> {
                mark("first_brick");
                if (recirculateBriquettes) {
                    transit.add(new TransitItem(timeSeconds + brickDelay, true));
                }
            });
        }

        double envLoss;
        double ductLoss = 0.0;
        if (singleRoom) {
            ThermalNetworkSolver.StepResult res = solver.step(
                    dt,
                    new double[]{params.heatCapacityPerVoxel() * smeltVolume},
                    new double[]{storedSmeltU},
                    new double[]{smeltEnvG},
                    new double[]{burnStep.heatEmitted() - qSmelt},
                    List.of()
            );
            storedSmeltU = res.storedHeatAfter()[0];
            envLoss = res.envHeatLoss()[0];
        } else {
            ThermalNetworkSolver.StepResult res = solver.step(
                    dt,
                    new double[]{params.heatCapacityPerVoxel() * smeltVolume, params.heatCapacityPerVoxel() * greenVolume},
                    new double[]{storedSmeltU, storedGreenU},
                    new double[]{smeltEnvG, greenEnvG},
                    new double[]{burnStep.heatEmitted() - qSmelt, -qDry},
                    List.of(new ThermalEdge.DirectGrille(0, 1, opening))
            );
            storedSmeltU = res.storedHeatAfter()[0];
            storedGreenU = res.storedHeatAfter()[1];
            envLoss = res.envHeatLoss()[0] + res.envHeatLoss()[1];
            ductLoss = res.ductHeatLoss()[0] + res.ductHeatLoss()[1];
        }

        double totalStored = storedSmeltU + storedGreenU;
        ledger.recordSubstep(dt, totalStored, burnStep.heatEmitted(), envLoss, ductLoss, qSmelt + qDry, burnStep.breachHeat());

        double endTs = smeltTempC();
        double endTg = greenTempC();
        if (endTs >= params.smelterOverheatOnC()) {
            mark("first_overheat");
        }
        smelterOverheatAlert.update(endTs, dt);
        if (!singleRoom) {
            cropHeatAlert.update(endTg, dt);
            dryerNearScorchAlert.update(endTg, dt);
            dryerScorchStopAlert.update(endTg, dt);
        }

        timeSeconds += dt;
        samples.add(new Sample(timeSeconds, endTs, endTg, rs, rc, activeSmelters));
    }

    public void runSeconds(double durationSeconds) {
        runUntil(timeSeconds + durationSeconds);
    }

    public void runUntil(double targetTimeSeconds) {
        while (timeSeconds < targetTimeSeconds - 1e-9) {
            step();
        }
    }

    public List<Sample> samplesInWindow(double t0, double t1) {
        List<Sample> out = new ArrayList<>();
        for (Sample s : samples) {
            if (s.timeSeconds() > t0 + 1e-9 && s.timeSeconds() <= t1 + 1e-9) {
                out.add(s);
            }
        }
        return out;
    }

    public WindowStats windowStats(double t0, double t1) {
        List<Sample> w = samplesInWindow(t0, t1);
        if (w.isEmpty()) {
            throw new IllegalStateException("No samples in window (" + t0 + ", " + t1 + "]");
        }
        double sumTs = 0.0;
        double sumTg = 0.0;
        double minTg = Double.POSITIVE_INFINITY;
        double maxTg = Double.NEGATIVE_INFINITY;
        double sumRs = 0.0;
        double sumRc = 0.0;
        for (Sample s : w) {
            sumTs += s.smeltTempC();
            sumTg += s.greenTempC();
            minTg = Math.min(minTg, s.greenTempC());
            maxTg = Math.max(maxTg, s.greenTempC());
            sumRs += s.smeltRate();
            sumRc += s.cropRate();
        }
        int count = w.size();
        return new WindowStats(sumTs / count, sumTg / count, minTg, maxTg, sumRs / count, sumRc / count);
    }
}
