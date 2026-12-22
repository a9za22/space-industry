package com.spaceindustry.core;

import com.spaceindustry.core.config.SimParams;
import com.spaceindustry.core.sim.FactorySimulation;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class T04ColdStartTest {

    @Test
    void tutorialClosedUntil240sThen40PercentMatchesAppendixA3() {
        SimParams params = SimParams.defaults();
        FactorySimulation sim = FactorySimulation.createSection7DoubleRoom(params, 0.0, false);
        sim.setCoal(6);
        sim.setUnlimitedOre(true);
        sim.setUnlimitedOutput(true);
        sim.setGrilleSchedule(t -> t < 240.0 ? 0.0 : 0.4);
        sim.runSeconds(1200.0);

        assertEquals(34.0, sim.eventTime("first_ingot"), 0.5);
        assertEquals(37.75, sim.eventTime("first_overheat"), 0.5);
        assertEquals(239.75, sim.eventTime("first_wheat"), 0.5);
        assertEquals(265.0, sim.eventTime("first_brick"), 1.0);
        assertEquals(320.0, sim.eventTime("first_brick_burn"), 1.0);
        assertTrue(sim.bricksMade() >= 9);
    }

    @Test
    void oneTwoThreeCoalFrom40PercentMatchAppendixA3() {
        SimParams params = SimParams.defaults();

        FactorySimulation c1 = FactorySimulation.createSection7DoubleRoom(params, 0.4, false);
        c1.setCoal(1);
        c1.setUnlimitedOre(true);
        c1.setUnlimitedOutput(true);
        c1.runSeconds(1200.0);
        assertEquals(41.5, c1.eventTime("first_ingot"), 0.5);
        assertEquals(74.75, c1.eventTime("first_wheat"), 0.5);
        assertEquals(0, c1.bricksMade());
        assertFalse(c1.hasEvent("first_brick_burn"));

        FactorySimulation c2 = FactorySimulation.createSection7DoubleRoom(params, 0.4, false);
        c2.setCoal(2);
        c2.setUnlimitedOre(true);
        c2.setUnlimitedOutput(true);
        c2.runSeconds(1200.0);
        assertEquals(41.5, c2.eventTime("first_ingot"), 0.5);
        assertEquals(74.75, c2.eventTime("first_wheat"), 0.5);
        assertEquals(103.25, c2.eventTime("first_brick"), 1.0);
        assertEquals(160.0, c2.eventTime("first_brick_burn"), 1.0);

        FactorySimulation c3 = FactorySimulation.createSection7DoubleRoom(params, 0.4, false);
        c3.setCoal(3);
        c3.setUnlimitedOre(true);
        c3.setUnlimitedOutput(true);
        c3.runSeconds(1200.0);
        assertEquals(103.25, c3.eventTime("first_brick"), 1.0);
        assertEquals(160.0, c3.eventTime("first_brick_burn"), 1.0);
        // Cross-checked against sim_v03.py (implicit=True): 3-coal cold start produces 6 briquettes (90 ingots).
        // Explicit Euler baseline in Appendix A.3 produced 7 because implicit damping cools past 35C slightly earlier.
        assertEquals(6, c3.bricksMade());
    }
}
