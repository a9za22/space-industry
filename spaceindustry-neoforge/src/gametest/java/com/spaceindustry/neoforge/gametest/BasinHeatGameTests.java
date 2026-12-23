package com.spaceindustry.neoforge.gametest;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.fluids.tank.BoilerData;
import com.simibubi.create.content.fluids.tank.FluidTankBlockEntity;
import com.simibubi.create.content.kinetics.mixer.MixingRecipe;
import com.simibubi.create.content.processing.basin.BasinBlockEntity;
import com.simibubi.create.content.processing.basin.BasinRecipe;
import com.simibubi.create.content.processing.burner.BlazeBurnerBlock;
import com.simibubi.create.content.processing.recipe.HeatCondition;
import com.simibubi.create.content.processing.recipe.StandardProcessingRecipe;
import com.spaceindustry.neoforge.SpaceIndustryMod;
import com.spaceindustry.neoforge.block.components.BlackbodyGlow;
import com.spaceindustry.neoforge.config.SpaceIndustryConfig;
import com.spaceindustry.neoforge.registry.ModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(SpaceIndustryMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class BasinHeatGameTests {
    private BasinHeatGameTests() {}

    @GameTest(templateNamespace = SpaceIndustryMod.MOD_ID, template = "empty_16x10x16")
    public static void basinAndBoilerTogglesAreIndependent(GameTestHelper helper) {
        BlockPos basinPos = new BlockPos(3, 4, 3);
        BlockPos tankPos = new BlockPos(8, 4, 3);
        var burner = AllBlocks.BLAZE_BURNER.getDefaultState()
                .setValue(BlazeBurnerBlock.HEAT_LEVEL, BlazeBurnerBlock.HeatLevel.SEETHING);
        helper.setBlock(basinPos.below(), burner);
        helper.setBlock(tankPos.below(), burner);
        helper.setBlock(tankPos, AllBlocks.FLUID_TANK.get());
        FluidTankBlockEntity tank = (FluidTankBlockEntity) helper.getBlockEntity(tankPos);
        BoilerData boiler = new BoilerData();
        BasinBlockEntity basin = placeBasin(helper, basinPos);
        MixingRecipe superheated = recipe(HeatCondition.SUPERHEATED);
        helper.assertTrue(BasinBlockEntity.getHeatLevelOf(Blocks.LAVA.defaultBlockState())
                        == BlazeBurnerBlock.HeatLevel.SMOULDERING,
                "non-Blaze passive heaters must keep Create's original heat level");
        boolean previousBasin = SpaceIndustryConfig.REPLACE_BLAZE_BURNER_FOR_BASIN.get();
        boolean previousBoiler = SpaceIndustryConfig.DISABLE_VANILLA_BLAZE_BOILERS.get();
        try {
            for (boolean replaceBasin : new boolean[]{false, true}) {
                SpaceIndustryConfig.REPLACE_BLAZE_BURNER_FOR_BASIN.set(replaceBasin);
                for (boolean disableBoiler : new boolean[]{false, true}) {
                    SpaceIndustryConfig.DISABLE_VANILLA_BLAZE_BOILERS.set(disableBoiler);
                    basin.tick();
                    boiler.updateTemperature(tank);
                    helper.assertTrue(BasinRecipe.match(basin, superheated) == !replaceBasin,
                            "only the Basin toggle may suppress Basin Blaze heat");
                    helper.assertTrue((boiler.activeHeat > 0) == !disableBoiler && !boiler.passiveHeat,
                            "only the boiler toggle may suppress boiler Blaze heat");
                }
            }
        } finally {
            SpaceIndustryConfig.REPLACE_BLAZE_BURNER_FOR_BASIN.set(previousBasin);
            SpaceIndustryConfig.DISABLE_VANILLA_BLAZE_BOILERS.set(previousBoiler);
        }
        helper.succeed();
    }

    @GameTest(templateNamespace = SpaceIndustryMod.MOD_ID, template = "empty_16x10x16")
    public static void basinRecipesFollowConductivePlateHeatBands(GameTestHelper helper) {
        BlockPos basinPos = new BlockPos(3, 4, 3);
        BlockPos plate = helper.absolutePos(basinPos.below());
        helper.setBlock(basinPos.below(), ModBlocks.CONDUCTIVE_PLATE.get());
        BasinBlockEntity basin = placeBasin(helper, basinPos);
        MixingRecipe heated = recipe(HeatCondition.HEATED);
        MixingRecipe superheated = recipe(HeatCondition.SUPERHEATED);
        boolean previous = SpaceIndustryConfig.REPLACE_BLAZE_BURNER_FOR_BASIN.get();
        try {
            SpaceIndustryConfig.REPLACE_BLAZE_BURNER_FOR_BASIN.set(true);
            for (double temp : new double[]{84.9, 85, 149.9, 150, 35}) {
                BlackbodyGlow.updateIfChanged(helper.getLevel(), plate, temp);
                basin.tick();
                helper.assertTrue(BasinRecipe.match(basin, heated) == (temp >= 85),
                        "heated recipe mismatch at " + temp + " C");
                helper.assertTrue(BasinRecipe.match(basin, superheated) == (temp >= 150),
                        "superheated recipe mismatch at " + temp + " C");
            }
            SpaceIndustryConfig.REPLACE_BLAZE_BURNER_FOR_BASIN.set(false);
            BlackbodyGlow.updateIfChanged(helper.getLevel(), plate, 150);
            basin.tick();
            helper.assertTrue(!BasinRecipe.match(basin, heated), "plate must be inactive when opted out");
        } finally {
            SpaceIndustryConfig.REPLACE_BLAZE_BURNER_FOR_BASIN.set(previous);
        }
        helper.succeed();
    }

    private static BasinBlockEntity placeBasin(GameTestHelper helper, BlockPos pos) {
        helper.setBlock(pos, AllBlocks.BASIN.get());
        BasinBlockEntity basin = (BasinBlockEntity) helper.getBlockEntity(pos);
        basin.getInputInventory().setStackInSlot(0, new ItemStack(Items.WHEAT));
        return basin;
    }

    private static MixingRecipe recipe(HeatCondition heat) {
        return new StandardProcessingRecipe.Builder<>(MixingRecipe::new,
                ResourceLocation.fromNamespaceAndPath(SpaceIndustryMod.MOD_ID, "test_" + heat.getSerializedName()))
                .require(Items.WHEAT).output(Items.BREAD).requiresHeat(heat).build();
    }
}
