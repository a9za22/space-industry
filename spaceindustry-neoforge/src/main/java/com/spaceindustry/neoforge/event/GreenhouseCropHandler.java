package com.spaceindustry.neoforge.event;

import com.spaceindustry.core.spatial.RoomStatus;
import com.spaceindustry.core.spatial.SkylightResult;
import com.spaceindustry.neoforge.state.RoomWorldManager;
import com.spaceindustry.neoforge.world.NeoForgeWorldView;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.FarmBlock;
import net.neoforged.neoforge.event.level.block.CropGrowEvent;

public final class GreenhouseCropHandler {
    public static final double HEAT_STRESS_C = 43.0;

    private GreenhouseCropHandler() {}

    public static void beforeGrowth(CropGrowEvent.Pre event) {
        if (!(event.getLevel() instanceof ServerLevel level)
                || event.getResult() != CropGrowEvent.Pre.Result.DEFAULT
                || !(event.getState().getBlock() instanceof CropBlock crop)
                || crop.isMaxAge(event.getState())) {
            return;
        }
        BlockPos pos = event.getPos();
        RoomWorldManager manager = RoomWorldManager.get(level);
        var room = greenhouseAt(level, manager, pos);
        if (room == null) {
            return;
        }
        SkylightResult skylight = room.scan.farmlandSkylights().get(NeoForgeWorldView.toVoxelPos(pos.below()));
        if (room.lastTempC > HEAT_STRESS_C || skylight == null || !skylight.seesSky()) {
            event.setResult(CropGrowEvent.Pre.Result.DO_NOT_GROW);
            return;
        }
        float growthSpeed = CropBlock.getGrowthSpeed(event.getState(), level, pos);
        double vanillaChance = 1.0 / ((int) (25.0f / growthSpeed) + 1);
        double targetChance = manager.params().cropCurve().sample(room.lastTempC);
        if (targetChance > vanillaChance
                && level.random.nextDouble() < (targetChance - vanillaChance) / (1.0 - vanillaChance)) {
            event.setResult(CropGrowEvent.Pre.Result.GROW);
        }
    }

    public static void afterGrowth(CropGrowEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level)
                || !(event.getState().getBlock() instanceof CropBlock crop)
                || event.getOriginalState().getBlock() != crop) {
            return;
        }
        var room = greenhouseAt(level, RoomWorldManager.get(level), event.getPos());
        if (room != null) {
            room.greenhouseGrowthStages += Math.max(0,
                    crop.getAge(event.getState()) - crop.getAge(event.getOriginalState()));
        }
    }

    private static RoomWorldManager.RuntimeRoom greenhouseAt(ServerLevel level, RoomWorldManager manager, BlockPos crop) {
        BlockPos soil = crop.below();
        if (!(level.getBlockState(soil).getBlock() instanceof FarmBlock)) {
            return null;
        }
        var room = manager.roomAt(soil);
        return room != null && !room.frozen && room.status == RoomStatus.CLOSED ? room : null;
    }
}
