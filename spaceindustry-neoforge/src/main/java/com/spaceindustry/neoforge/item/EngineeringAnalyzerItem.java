package com.spaceindustry.neoforge.item;

import com.spaceindustry.neoforge.state.RoomWorldManager;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;

import java.util.List;

/**
 * Engineering Analyzer (Demo v0.4 §3):
 * - Right-click block/interior: read-only facts first (status, temp trend, volume, conductance, skylight, clearance, grille flow).
 * - Sneak-right-click: toggle heat-flow particle overlay for this player.
 */
public class EngineeringAnalyzerItem extends Item {
    public EngineeringAnalyzerItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Level level = context.getLevel();
        Player player = context.getPlayer();
        if (player != null && player.isShiftKeyDown()) {
            if (!level.isClientSide && level instanceof ServerLevel serverLevel) {
                boolean on = RoomWorldManager.get(serverLevel).toggleHeatView(player.getUUID());
                player.displayClientMessage(Component.literal(on ? "热流视图: 已开启" : "热流视图: 已关闭"), true);
            }
            return InteractionResult.sidedSuccess(level.isClientSide);
        }
        if (!level.isClientSide && level instanceof ServerLevel serverLevel && player != null) {
            BlockPos clicked = context.getClickedPos();
            RoomWorldManager mgr = RoomWorldManager.get(serverLevel);
            BlockPos inspectPos = mgr.grilleFlowAt(clicked) != null ? clicked : clicked.relative(context.getClickedFace());
            // If clicked a machine directly, inspect that block
            if (mgr.roomAt(clicked) != null) {
                inspectPos = clicked;
            }
            List<String> report = mgr.buildAnalyzerReport(inspectPos);
            for (String line : report) {
                player.displayClientMessage(Component.literal(line), false);
            }
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        if (player.isShiftKeyDown()) {
            if (!level.isClientSide && level instanceof ServerLevel serverLevel) {
                boolean on = RoomWorldManager.get(serverLevel).toggleHeatView(player.getUUID());
                player.displayClientMessage(Component.literal(on ? "热流视图: 已开启" : "热流视图: 已关闭"), true);
            }
            return InteractionResultHolder.sidedSuccess(player.getItemInHand(hand), level.isClientSide);
        }
        return super.use(level, player, hand);
    }
}
