package com.spaceindustry.neoforge.demo;

import com.spaceindustry.neoforge.SpaceIndustryMod;
import com.spaceindustry.neoforge.registry.ModBlocks;
import com.spaceindustry.neoforge.state.RoomWorldManager;
import com.spaceindustry.neoforge.world.NeoForgeWorldView;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

import java.util.Comparator;
import java.util.stream.Stream;

@EventBusSubscriber(modid = SpaceIndustryMod.MOD_ID)
public final class FirstFire {
    private static final String MODE = "spaceindustry:first_fire";
    private static final String BOTH = "start", COAL_ONLY = "cut", OFF = "stop";

    @SubscribeEvent
    public static void commands(RegisterCommandsEvent event) {
        var root = Commands.literal("firstfire").requires(source -> source.hasPermission(2))
                .then(Commands.literal("build").executes(ctx -> build(ctx.getSource())));
        for (String mode : new String[]{BOTH, COAL_ONLY, OFF}) {
            root.then(Commands.literal(mode).executes(ctx -> switchMode(ctx.getSource(), mode)));
        }
        event.getDispatcher().register(root);
    }

    private static int build(CommandSourceStack source) {
        var layout = new FirstFireLayout(source.getLevel(), BlockPos.containing(source.getPosition()).offset(2, 0, -3));
        String obstruction = layout.obstruction();
        if (obstruction != null) {
            source.sendFailure(Component.literal(obstruction));
            return 0;
        }
        layout.build();
        setMode(layout.level().getBlockEntity(layout.burner()), OFF);
        source.sendSuccess(() -> Component.literal("《第一炉》已生成。到西门外北桶取工具和建材，试着用一座炉芯让两间房都稳定工作。东墙有梯子可以上屋顶。"), false);
        return 1;
    }

    private static void setMode(BlockEntity burner, String mode) {
        burner.getPersistentData().putString(MODE, mode);
        burner.setChanged();
    }

    // Only the tagged burner of a generated scenario can operate a feeder.
    private static Stream<BlockEntity> burners(ServerLevel level) {
        return RoomWorldManager.get(level).allRooms().stream()
                .flatMap(room -> room.scan.burnerPositions().stream())
                .map(NeoForgeWorldView::toBlockPos)
                .filter(level::isLoaded)
                .map(level::getBlockEntity)
                .filter(be -> be != null && be.getBlockState().is(ModBlocks.BURNER_CORE.get())
                        && be.getPersistentData().contains(MODE));
    }

    private static int switchMode(CommandSourceStack source, String mode) {
        BlockPos here = BlockPos.containing(source.getPosition());
        BlockEntity burner = burners(source.getLevel())
                .filter(be -> be.getBlockPos().closerThan(here, 12))
                .min(Comparator.comparingDouble(be -> be.getBlockPos().distSqr(here))).orElse(null);
        if (burner == null) {
            source.sendFailure(Component.literal("请靠近《第一炉》中已识别的炉芯（12 格内）。"));
            return 0;
        }
        setMode(burner, mode);
        refill(source.getLevel(), burner);
        String message = switch (mode) {
            case BOTH -> "已开启限量补矿和补煤";
            case COAL_ONLY -> "已停矿，继续补煤";
            default -> "已停止全部补给";
        };
        source.sendSuccess(() -> Component.literal(message + "，炉芯 " + burner.getBlockPos().toShortString()), false);
        return 1;
    }

    @SubscribeEvent
    public static void onTick(LevelTickEvent.Post event) {
        if (event.getLevel() instanceof ServerLevel level && level.getGameTime() % 20 == 0) {
            burners(level).forEach(be -> refill(level, be));
        }
    }

    private static void refill(ServerLevel level, BlockEntity burner) {
        String mode = burner.getPersistentData().getString(MODE);
        BlockPos core = burner.getBlockPos();
        var room = RoomWorldManager.get(level).roomAt(core);
        if (room == null || room.frozen) return;
        if (BOTH.equals(mode)) {
            replenish(level, core.offset(-3, 1, -1), Items.RAW_IRON);
            replenish(level, core.offset(-3, 1, 1), Items.RAW_IRON);
        }
        if (BOTH.equals(mode) || COAL_ONLY.equals(mode)) {
            replenish(level, core, Items.COAL);
        }
    }

    private static void replenish(ServerLevel level, BlockPos base, Item item) {
        if (!level.isLoaded(base) || !level.getBlockState(base.above(2)).is(Blocks.BARREL)
                || !level.getBlockState(base).is(item == Items.COAL ? ModBlocks.BURNER_CORE.get() : ModBlocks.SMELTING_BENCH.get())
                || !(level.getBlockEntity(base) instanceof Container machine)
                || !(level.getBlockEntity(base.above()) instanceof Container hopper)
                || !(level.getBlockEntity(base.above(2)) instanceof Container barrel)) {
            return;
        }
        var funnel = level.getBlockState(base.above());
        if (!funnel.is(Blocks.HOPPER) || funnel.getValue(HopperBlock.FACING) != Direction.DOWN) return;
        ItemStack input = machine.getItem(0);
        int count = barrel.countItem(item) + hopper.countItem(item) + (input.is(item) ? input.getCount() : 0);
        int add = item == Items.COAL ? 2 - count : count <= 2 ? 2 : 0;
        if (add <= 0) return;
        ItemStack supply = new ItemStack(item, add);
        for (int i = 0; i < barrel.getContainerSize(); i++) {
            ItemStack existing = barrel.getItem(i);
            if (existing.isEmpty() || ItemStack.isSameItemSameComponents(existing, supply)) {
                barrel.setItem(i, supply.copyWithCount(existing.getCount() + add));
                barrel.setChanged();
                return;
            }
        }
    }
}
