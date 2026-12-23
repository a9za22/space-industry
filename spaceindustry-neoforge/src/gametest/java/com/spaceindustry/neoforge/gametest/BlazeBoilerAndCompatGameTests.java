package com.spaceindustry.neoforge.gametest;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.api.boiler.BoilerHeater;
import com.simibubi.create.content.fluids.tank.BoilerData;
import com.simibubi.create.content.fluids.tank.FluidTankBlockEntity;
import com.simibubi.create.content.processing.basin.BasinBlockEntity;
import com.simibubi.create.content.processing.burner.BlazeBurnerBlock;
import com.spaceindustry.neoforge.SpaceIndustryMod;
import com.spaceindustry.neoforge.config.SpaceIndustryConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(SpaceIndustryMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class BlazeBoilerAndCompatGameTests {
    private BlazeBoilerAndCompatGameTests() {}

    @GameTest(templateNamespace = SpaceIndustryMod.MOD_ID, template = "empty_16x10x16")
    public static void boilerToggleOnlySuppressesCreateBlazeBurner(GameTestHelper helper) {
        BlockPos tankPos = new BlockPos(4, 4, 4);
        BlockPos heater = tankPos.below();
        helper.setBlock(tankPos, AllBlocks.FLUID_TANK.get());
        FluidTankBlockEntity tank = (FluidTankBlockEntity) helper.getBlockEntity(tankPos);
        BoilerData boiler = new BoilerData();
        boolean previous = SpaceIndustryConfig.DISABLE_VANILLA_BLAZE_BOILERS.get();
        try {
            for (var heat : new BlazeBurnerBlock.HeatLevel[]{ BlazeBurnerBlock.HeatLevel.KINDLED,
                    BlazeBurnerBlock.HeatLevel.SEETHING, BlazeBurnerBlock.HeatLevel.SMOULDERING }) {
                var state = AllBlocks.BLAZE_BURNER.getDefaultState().setValue(BlazeBurnerBlock.HEAT_LEVEL, heat);
                helper.setBlock(heater, state);
                SpaceIndustryConfig.DISABLE_VANILLA_BLAZE_BOILERS.set(false);
                boiler.updateTemperature(tank);
                float vanilla = BoilerHeater.findHeat(helper.getLevel(), helper.absolutePos(heater), state);
                helper.assertTrue(boiler.activeHeat == Math.max(0, (int) vanilla)
                        && (vanilla != 0 || boiler.passiveHeat), "default boiler must use Create heat");

                SpaceIndustryConfig.DISABLE_VANILLA_BLAZE_BOILERS.set(true);
                boiler.updateTemperature(tank);
                helper.assertTrue(boiler.activeHeat == 0 && !boiler.passiveHeat,
                        "suppressed blaze heat must be NO_HEAT, not passive heat");
                helper.assertTrue(BasinBlockEntity.getHeatLevelOf(state) == heat,
                        "Basin heat query must retain Create behavior");
            }
            helper.setBlock(heater, Blocks.LAVA);
            boiler.updateTemperature(tank);
            boolean enabledPassive = boiler.passiveHeat;
            int enabledActive = boiler.activeHeat;
            SpaceIndustryConfig.DISABLE_VANILLA_BLAZE_BOILERS.set(false);
            boiler.updateTemperature(tank);
            helper.assertTrue(boiler.passiveHeat == enabledPassive && boiler.activeHeat == enabledActive,
                    "non-blaze boiler heater must be unaffected");
        } finally {
            SpaceIndustryConfig.DISABLE_VANILLA_BLAZE_BOILERS.set(previous);
        }
        helper.succeed();
    }
}
