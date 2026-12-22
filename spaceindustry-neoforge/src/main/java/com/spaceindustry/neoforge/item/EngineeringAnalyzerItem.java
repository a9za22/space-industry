package com.spaceindustry.neoforge.item;

import com.spaceindustry.neoforge.state.RoomWorldManager;
import com.simibubi.create.api.equipment.goggles.IHaveGoggleInformation;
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
import net.minecraft.world.level.block.entity.BlockEntity;

import java.util.ArrayList;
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
            RoomWorldManager mgr = RoomWorldManager.get(serverLevel);
            List<String> report = mgr.buildAnalyzerReport(context.getClickedPos(), context.getClickedFace());
            for (String line : report) {
                player.displayClientMessage(Component.literal(line), false);
            }
            BlockEntity be = level.getBlockEntity(context.getClickedPos());
            if (be instanceof IHaveGoggleInformation goggle) {
                List<Component> goggleLines = new ArrayList<>();
                if (goggle.addToGoggleTooltip(goggleLines, player.isShiftKeyDown())) {
                    for (Component line : goggleLines) {
                        player.displayClientMessage(line, false);
                    }
                }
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
