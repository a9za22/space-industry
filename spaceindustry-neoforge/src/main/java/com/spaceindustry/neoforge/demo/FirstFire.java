package com.spaceindustry.neoforge.demo;

import com.spaceindustry.neoforge.SpaceIndustryMod;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.minecraft.server.level.ServerLevel;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.Map;

@EventBusSubscriber(modid = SpaceIndustryMod.MOD_ID)
public final class FirstFire {
    private FirstFire() {}

    @SubscribeEvent
    public static void commands(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("firstfire").requires(source -> source.hasPermission(2))
                .then(Commands.literal("build")
                        .executes(ctx -> build(ctx.getSource(), BlockPos.containing(ctx.getSource().getPosition())
                                .offset(2, 1, 3)))
                        .then(Commands.argument("origin", BlockPosArgument.blockPos())
                                .executes(ctx -> build(ctx.getSource(), BlockPosArgument.getLoadedBlockPos(ctx, "origin")))))
                .then(Commands.literal("start").executes(ctx -> change(ctx.getSource(), Action.START)))
                .then(Commands.literal("cut").executes(ctx -> change(ctx.getSource(), Action.CUT)))
                .then(Commands.literal("seal").executes(ctx -> change(ctx.getSource(), Action.SEAL)))
                .then(Commands.literal("unseal").executes(ctx -> change(ctx.getSource(), Action.UNSEAL)))
                .then(Commands.literal("stop").executes(ctx -> change(ctx.getSource(), Action.STOP))));
    }

    private static int build(CommandSourceStack source, BlockPos origin) {
        DemoData data = data(source);
        var layout = new FirstFireLayout(source.getLevel(), origin);
        String obstruction = layout.obstruction();
        if (obstruction != null) {
            return failure(source, obstruction);
        }
        layout.build();
        data.sites.put(origin.immutable(), false);
        data.setDirty();
        source.sendSuccess(() -> Component.literal("《初燃·蒸汽双房》已建造。取西门外木桶的分析仪，执行 /firstfire start。"), false);
        return 1;
    }

    private static int change(CommandSourceStack source, Action action) {
        DemoData data = data(source);
        BlockPos position = BlockPos.containing(source.getPosition());
        BlockPos origin = data.sites.keySet().stream().filter(site -> site.distSqr(position) <= 96 * 96)
                .min(Comparator.comparingDouble(site -> site.distSqr(position))).orElse(null);
        if (origin == null) {
            return failure(source, "附近没有初燃示范，请先在空地执行 /firstfire build。");
        }
        var layout = new FirstFireLayout(source.getLevel(), origin);
        boolean primed = data.sites.get(origin);
        boolean applied = switch (action) {
            case START -> layout.start(!primed);
            case CUT -> layout.stop(false);
            case STOP -> layout.stop(true);
            case SEAL -> layout.seal(true);
            case UNSEAL -> layout.seal(false);
        };
        if (!applied) {
            return failure(source, "示范区未加载、原位构件已改动或当前无法注水。请检查现场。");
        }
        if (action == Action.START && !primed) {
            data.sites.put(origin, true);
            data.setDirty();
        }
        source.sendSuccess(() -> Component.literal(action.feedback), false);
        return 1;
    }

    private static DemoData data(CommandSourceStack source) {
        return source.getLevel().getDataStorage().computeIfAbsent(DemoData.FACTORY, "spaceindustry_first_fire");
    }

    @SubscribeEvent
    public static void tickLogistics(LevelTickEvent.Post event) {
        if (event.getLevel() instanceof ServerLevel level) {
            DemoData data = level.getDataStorage().get(DemoData.FACTORY, "spaceindustry_first_fire");
            if (data != null) {
                data.sites.forEach((origin, started) -> {
                    if (started) {
                        FirstFireLogistics.tick(level, origin);
                    }
                });
            }
        }
    }

    private static int failure(CommandSourceStack source, String reason) {
        source.sendFailure(Component.literal(reason));
        return 0;
    }

    private enum Action {
        START("供煤、供矿已开启。观察西室升温和活塞起转。"),
        CUT("供矿已暂停，炉排继续燃烧。等在制矿批耗尽后观察温压。"),
        STOP("停止补煤和供矿，已点燃的燃料与在制批次自然结算。"),
        SEAL("东室六块天窗已替换为砖，观察围护改造后的温度与背压。"),
        UNSEAL("东室六块天窗已恢复。");

        private final String feedback;

        Action(String feedback) {
            this.feedback = feedback;
        }
    }

    private static final class DemoData extends SavedData {
        private static final Factory<DemoData> FACTORY = new Factory<>(DemoData::new, DemoData::load);
        private final Map<BlockPos, Boolean> sites = new LinkedHashMap<>();

        private static DemoData load(CompoundTag tag, HolderLookup.Provider registries) {
            DemoData data = new DemoData();
            ListTag savedSites = tag.getList("sites", Tag.TAG_COMPOUND);
            for (int i = 0; i < savedSites.size(); i++) {
                CompoundTag site = savedSites.getCompound(i);
                data.sites.put(BlockPos.of(site.getLong("origin")), site.getBoolean("primed"));
            }
            return data;
        }

        @Override
        public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
            ListTag savedSites = new ListTag();
            for (var entry : sites.entrySet()) {
                CompoundTag site = new CompoundTag();
                site.putLong("origin", entry.getKey().asLong());
                site.putBoolean("primed", entry.getValue());
                savedSites.add(site);
            }
            tag.put("sites", savedSites);
            return tag;
        }
    }
}
