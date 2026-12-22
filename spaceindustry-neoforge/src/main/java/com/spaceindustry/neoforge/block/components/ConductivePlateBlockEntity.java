package com.spaceindustry.neoforge.block.components;

import com.spaceindustry.neoforge.registry.ModBlockEntities;
import com.simibubi.create.api.equipment.goggles.IHaveGoggleInformation;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;

public class ConductivePlateBlockEntity extends BlockEntity
        implements IHaveGoggleInformation, ComponentLifecycle.Teardownable {
    private boolean tornDown;

    public ConductivePlateBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.CONDUCTIVE_PLATE.get(), pos, state);
    }

    public void serverTick() {
        if (tornDown || level == null || level.isClientSide) {
            return;
        }
        double tempC = ComponentLifecycle.roomTempC(level, worldPosition);
        BlackbodyGlow.updateIfChanged(level, worldPosition, tempC);
    }

    @Override
    public void teardownOnce() {
        tornDown = true;
    }

    @Override
    public boolean addToGoggleTooltip(List<Component> tooltip, boolean isPlayerSneaking) {
        double tempC = ComponentLifecycle.roomTempC(level, worldPosition);
        tooltip.add(Component.literal(String.format("定向导热板 · 表面 %.2f°C · 黑体亮度 %d",
                tempC, BlackbodyGlow.levelForTempC(tempC))));
        return true;
    }
}
