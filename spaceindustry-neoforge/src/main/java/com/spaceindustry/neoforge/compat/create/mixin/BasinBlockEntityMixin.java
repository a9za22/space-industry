package com.spaceindustry.neoforge.compat.create.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.processing.basin.BasinBlockEntity;
import com.simibubi.create.content.processing.burner.BlazeBurnerBlock.HeatLevel;
import com.spaceindustry.neoforge.block.components.BlackbodyGlow;
import com.spaceindustry.neoforge.config.SpaceIndustryConfig;
import com.spaceindustry.neoforge.registry.ModBlocks;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = BasinBlockEntity.class, remap = false)
abstract class BasinBlockEntityMixin {
    @WrapOperation(method = "getHeatLevel", at = @At(value = "INVOKE",
            target = "Lcom/simibubi/create/content/processing/basin/BasinBlockEntity;getHeatLevelOf(Lnet/minecraft/world/level/block/state/BlockState;)Lcom/simibubi/create/content/processing/burner/BlazeBurnerBlock$HeatLevel;"),
            require = 1)
    private HeatLevel spaceindustry$basinHeat(BlockState below, Operation<HeatLevel> original) {
        if (SpaceIndustryConfig.REPLACE_BLAZE_BURNER_FOR_BASIN.get()) {
            if (below.is(AllBlocks.BLAZE_BURNER.get())) {
                return HeatLevel.NONE;
            }
            if (below.is(ModBlocks.CONDUCTIVE_PLATE.get())) {
                // The plate publishes its thermal band on both logical sides every server tick.
                int glow = below.getValue(BlackbodyGlow.BLACKBODY_LEVEL);
                if (glow >= 15) {
                    return HeatLevel.SEETHING;
                }
                return glow >= 9 ? HeatLevel.KINDLED : HeatLevel.NONE;
            }
        }
        return original.call(below);
    }
}
