package com.spaceindustry.neoforge.block.components;

import com.spaceindustry.neoforge.registry.ModBlockEntities;
import com.spaceindustry.neoforge.state.RoomWorldManager;
import com.spaceindustry.neoforge.state.SteamLoopRuntime;
import com.simibubi.create.api.equipment.goggles.IHaveGoggleInformation;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;

public class WallThermometerBlockEntity extends BlockEntity
        implements IHaveGoggleInformation, ComponentLifecycle.Teardownable {
    private boolean tornDown;

    public WallThermometerBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.WALL_THERMOMETER.get(), pos, state);
    }

    @Override
    public void teardownOnce() {
        tornDown = true;
    }

    private SteamLoopRuntime.ActiveLoop adjacentLoop() {
        if (!(level instanceof ServerLevel server)) {
            return null;
        }
        RoomWorldManager mgr = RoomWorldManager.get(server);
        SteamLoopRuntime.ActiveLoop loop = mgr.steamLoopAt(worldPosition);
        if (loop != null) {
            return loop;
        }
        for (Direction dir : Direction.values()) {
            loop = mgr.steamLoopAt(worldPosition.relative(dir));
            if (loop != null) {
                return loop;
            }
        }
        return null;
    }

    @Override
    public boolean addToGoggleTooltip(List<Component> tooltip, boolean isPlayerSneaking) {
        double tempC = ComponentLifecycle.roomTempC(level, worldPosition);
        tooltip.add(Component.literal(String.format("墙面温度表 · 室温 %.2f°C · 红石档 %d/15",
                tempC, WallThermometerBlock.analogOutputForTempC(tempC))));
        SteamLoopRuntime.ActiveLoop loop = adjacentLoop();
        if (loop != null && level instanceof ServerLevel server) {
            var p = RoomWorldManager.get(server).params().steamParams();
            double deltaP = Math.max(0.0, loop.state().gaugePressureHighKpa(p) - loop.state().gaugePressureLowKpa(p));
            tooltip.add(Component.literal(String.format("相邻蒸汽回路 ΔP %.2f kPa", deltaP)));
        }
        return true;
    }
}
