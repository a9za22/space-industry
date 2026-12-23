package com.spaceindustry.neoforge.compat.create.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.api.boiler.BoilerHeater;
import com.simibubi.create.content.fluids.tank.BoilerData;
import com.spaceindustry.neoforge.config.SpaceIndustryConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = BoilerData.class, remap = false)
abstract class BoilerDataMixin {
    @WrapOperation(method = "updateTemperature", at = @At(value = "INVOKE",
            target = "Lcom/simibubi/create/api/boiler/BoilerHeater;findHeat(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)F"),
            require = 1)
    private float spaceindustry$boilerHeat(Level level, BlockPos pos, BlockState state, Operation<Float> original) {
        if (SpaceIndustryConfig.DISABLE_VANILLA_BLAZE_BOILERS.get() && state.is(AllBlocks.BLAZE_BURNER.get())) {
            return BoilerHeater.NO_HEAT;
        }
        return original.call(level, pos, state);
    }
}
