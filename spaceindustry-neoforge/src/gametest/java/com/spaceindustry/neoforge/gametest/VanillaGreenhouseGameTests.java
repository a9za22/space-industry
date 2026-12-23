package com.spaceindustry.neoforge.gametest;

import com.spaceindustry.core.spatial.RoomStatus;
import com.spaceindustry.neoforge.SpaceIndustryMod;
import com.spaceindustry.neoforge.state.RoomWorldManager;
import com.spaceindustry.neoforge.state.SpaceIndustrySavedData;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.block.CropGrowEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;

@GameTestHolder(SpaceIndustryMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class VanillaGreenhouseGameTests {
    private VanillaGreenhouseGameTests() {}

    @GameTest(batch = "greenhouse", templateNamespace = SpaceIndustryMod.MOD_ID, template = "empty_16x10x16")
    public static void realWheatGrowsInWarmGlassRoomWithoutRescan(GameTestHelper helper) {
        var level = helper.getLevel();
        var manager = RoomWorldManager.get(level);
        manager.loadFromSavedData(new SpaceIndustrySavedData());
        for (int x = 2; x <= 6; x++) {
            for (int z = 2; z <= 6; z++) {
                for (int y = 2; y <= 6; y++) {
                    if (y == 6) {
                        helper.setBlock(new BlockPos(x, y, z), Blocks.GLASS);
                    } else if (x == 2 || x == 6 || z == 2 || z == 6 || y == 2) {
                        helper.setBlock(new BlockPos(x, y, z), Blocks.BRICKS);
                    }
                }
            }
        }
        BlockPos crop = new BlockPos(4, 4, 4);
        helper.setBlock(crop.below(), Blocks.FARMLAND);
        helper.setBlock(crop, Blocks.WHEAT);
        BlockPos absolute = helper.absolutePos(crop);
        manager.forceRescan(List.of(absolute));
        var room = manager.roomAt(absolute);
        helper.assertTrue(room != null && room.status == RoomStatus.CLOSED, "planted wheat must not breach its room");
        room.lastTempC = 40.0;
        long generation = manager.topologyGeneration();
        var pre = NeoForge.EVENT_BUS.post(new CropGrowEvent.Pre(level, absolute, level.getBlockState(absolute)));
        helper.assertTrue(pre.getResult() == CropGrowEvent.Pre.Result.GROW, "optimal greenhouse must accelerate wheat");
        var before = level.getBlockState(absolute);
        var after = before.setValue(CropBlock.AGE, 1);
        level.setBlockAndUpdate(absolute, after);
        NeoForge.EVENT_BUS.post(new CropGrowEvent.Post(level, absolute, before, after));
        helper.assertTrue(room.greenhouseGrowthStages == 1, "post event must observe a real age increment");
        helper.assertTrue(!room.frozen && manager.topologyGeneration() == generation,
                "crop age update must not freeze or rescan a room");
        room.lastTempC = 44.0;
        pre = NeoForge.EVENT_BUS.post(new CropGrowEvent.Pre(level, absolute, after));
        helper.assertTrue(pre.getResult() == CropGrowEvent.Pre.Result.DO_NOT_GROW, "heat stress must halt growth");
        helper.setBlock(new BlockPos(4, 6, 4), Blocks.BRICKS);
        manager.forceRescan(List.of(absolute));
        manager.roomAt(absolute).lastTempC = 40.0;
        pre = NeoForge.EVENT_BUS.post(new CropGrowEvent.Pre(level, absolute, after));
        helper.assertTrue(pre.getResult() == CropGrowEvent.Pre.Result.DO_NOT_GROW, "blocked skylight must halt growth");
        manager.loadFromSavedData(new SpaceIndustrySavedData());
        helper.succeed();
    }
}
