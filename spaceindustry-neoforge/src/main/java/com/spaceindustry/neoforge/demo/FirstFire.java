package com.spaceindustry.neoforge.demo;

import com.spaceindustry.neoforge.SpaceIndustryMod;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

/**
 * Minimal First Fire command stub retained until Task 13 rebuilds the v0.5
 * steam dual-room demo scenario on the new single-responsibility components.
 */
@EventBusSubscriber(modid = SpaceIndustryMod.MOD_ID)
public final class FirstFire {
    private FirstFire() {
    }

    @SubscribeEvent
    public static void commands(RegisterCommandsEvent event) {
        var root = Commands.literal("firstfire").requires(source -> source.hasPermission(2))
                .then(Commands.literal("build").executes(ctx -> stub(ctx.getSource())))
                .then(Commands.literal("start").executes(ctx -> stub(ctx.getSource())))
                .then(Commands.literal("cut").executes(ctx -> stub(ctx.getSource())))
                .then(Commands.literal("stop").executes(ctx -> stub(ctx.getSource())));
        event.getDispatcher().register(root);
    }

    private static int stub(CommandSourceStack source) {
        source.sendFailure(Component.literal("《初燃·蒸汽双房》示范场景将在 v0.5 后续任务中重建（v0.4 黑盒机器已退场）。"));
        return 0;
    }
}