package com.spaceindustry.neoforge.block.components;

import com.spaceindustry.neoforge.registry.ModBlockEntities;
import com.spaceindustry.neoforge.network.ClientVisualSyncHandler;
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
        if (level != null && level.isClientSide) {
            return addSyncedGoggleTooltip(tooltip, isPlayerSneaking);
        }
        double tempC = ComponentLifecycle.roomTempC(level, worldPosition);
        SteamLoopRuntime.ActiveLoop loop = adjacentLoop();
        if (loop != null && level instanceof ServerLevel server) {
            var p = RoomWorldManager.get(server).params().steamParams();
            double pHigh = loop.state().gaugePressureHighKpa(p);
            double pLow = loop.state().gaugePressureLowKpa(p);
            double deltaP = Math.max(0.0, pHigh - pLow);
            var sample = RoomWorldManager.get(server).visualLoopSample(loop.loopId());
            appendThermometerLines(tooltip, tempC, deltaP, pHigh, pLow,
                    sample != null && sample.heatStress(),
                    sample != null && sample.surging(),
                    sample != null && sample.reliefActive(),
                    sample != null && sample.dryBurn());
        } else {
            appendThermometerLines(tooltip, tempC, null, null, null, false, false, false, false);
        }
        return true;
    }

    /**
     * Client-side (or GameTest-invoked) goggle rendering from the synced room
     * temperature and adjacent steam-loop snapshot (dP + warnings).
     */
    public boolean addSyncedGoggleTooltip(List<Component> tooltip, boolean isPlayerSneaking) {
        double tempC = level == null
                ? com.spaceindustry.core.config.SimParams.defaults().ambientTempC()
                : ClientVisualSyncHandler.roomTempC(
                        level.dimension(), worldPosition,
                        com.spaceindustry.core.config.SimParams.defaults().ambientTempC());
        ClientVisualSyncHandler.LoopSnapshot snapshot = level == null ? null
                : ClientVisualSyncHandler.adjacentLoop(level.dimension(), worldPosition);
        if (snapshot == null) {
            appendThermometerLines(tooltip, tempC, null, null, null, false, false, false, false);
        } else {
            double deltaP = Math.max(0.0, snapshot.pHighKpa() - snapshot.pLowKpa());
            appendThermometerLines(tooltip, tempC, deltaP, snapshot.pHighKpa(), snapshot.pLowKpa(),
                    snapshot.heatStress(), snapshot.surging(), snapshot.reliefActive(), snapshot.dryBurn());
        }
        return true;
    }

    private static void appendThermometerLines(
            List<Component> tooltip,
            double tempC,
            Double deltaP,
            Double pHigh,
            Double pLow,
            boolean heatStress,
            boolean surging,
            boolean reliefActive,
            boolean dryBurn
    ) {
        tooltip.add(Component.literal(String.format("墙面温度表 · 室温 %.2f°C · 红石档 %d/15%s",
                tempC, WallThermometerBlock.analogOutputForTempC(tempC),
                heatStress ? " · 热应激!" : "")));
        if (deltaP != null && pHigh != null && pLow != null) {
            StringBuilder line = new StringBuilder(String.format(
                    "相邻蒸汽回路 ΔP %.2f kPa · P_high %.2f · P_low %.2f kPa", deltaP, pHigh, pLow));
            if (surging) {
                line.append(" · 喘振!");
            }
            if (reliefActive) {
                line.append(" · 泄压!");
            }
            if (dryBurn) {
                line.append(" · 干烧!");
            }
            tooltip.add(Component.literal(line.toString()));
        }
    }
}
