package com.spaceindustry.neoforge.demo;

import com.simibubi.create.content.kinetics.belt.BeltBlockEntity;
import com.simibubi.create.content.kinetics.belt.behaviour.TransportedItemStackHandlerBehaviour;
import com.simibubi.create.content.kinetics.belt.behaviour.TransportedItemStackHandlerBehaviour.TransportedResult;
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour;
import com.spaceindustry.neoforge.registry.ModBlocks;
import com.spaceindustry.neoforge.registry.ModItems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Containers;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemHandlerHelper;

/**
 * Bridges the two low-profile open hearth beds to their adjacent real
 * Create/vanilla transport: the west ore belt end inserts into the smelting
 * bed, and finished briquettes leave the east drying bed into its adjacent
 * return hopper. Harvesting, portable-interface transfer, the belt and the
 * hopper chains are driven by their own Create/vanilla block entities.
 */
final class FirstFireLogistics {
    private FirstFireLogistics() {}

    private static boolean ticking(ServerLevel level, BlockPos pos) {
        // A FULL chunk can already be leaving simulation distance. A Level read
        // there would renew its temporary ticket on every logistics tick.
        return level.getChunkSource().isPositionTicking(ChunkPos.asLong(pos));
    }

    static void tick(ServerLevel level, BlockPos origin) {
        var beltEnd = origin.offset(3, 1, 4);
        var ironBed = beltEnd.west();
        if (ticking(level, beltEnd) && ticking(level, ironBed)
                && level.getBlockState(ironBed).is(ModBlocks.THERMAL_HEARTH_BED.get())
                && level.getBlockEntity(beltEnd) instanceof BeltBlockEntity belt && belt.getSpeed() != 0.0f
                && belt.getMovementFacing() == Direction.WEST) {
            unloadOre(level, beltEnd, ironBed);
        }

        var fuelGate = origin.offset(2, 2, 2);
        if (!ticking(level, fuelGate) || !level.getBlockState(fuelGate).isAir()) {
            return;
        }
        var dryer = origin.offset(10, 1, 4);
        var fuelReturn = origin.offset(9, 1, 4);
        if (ticking(level, dryer) && ticking(level, fuelReturn)
                && level.getBlockState(dryer).is(ModBlocks.THERMAL_HEARTH_BED.get())
                && level.getBlockState(fuelReturn).is(Blocks.HOPPER)) {
            advance(level, dryer, fuelReturn, ModItems.BIOMASS_BRIQUETTE.get());
        }
    }

    private static void unloadOre(ServerLevel level, BlockPos beltEnd, BlockPos bed) {
        var target = level.getCapability(Capabilities.ItemHandler.BLOCK, bed, Direction.EAST);
        var beltHandler = BlockEntityBehaviour.get(level, beltEnd, TransportedItemStackHandlerBehaviour.TYPE);
        if (target == null || beltHandler == null) {
            return;
        }
        beltHandler.handleCenteredProcessingOnAllItems(0.49f, item -> {
            if (!item.stack.is(Items.RAW_IRON)) {
                return TransportedResult.doNothing();
            }
            var rest = ItemHandlerHelper.insertItem(target, item.stack.copy(), false);
            if (rest.getCount() == item.stack.getCount()) {
                return TransportedResult.doNothing();
            }
            if (rest.isEmpty()) {
                return TransportedResult.removeItem();
            }
            var carry = item.copy();
            carry.stack = rest;
            return TransportedResult.convertTo(carry);
        });
    }

    private static void advance(ServerLevel level, BlockPos from, BlockPos to, Item filter) {
        IItemHandler source = level.getCapability(Capabilities.ItemHandler.BLOCK, from, Direction.DOWN);
        IItemHandler destination = level.getCapability(Capabilities.ItemHandler.BLOCK, to, Direction.UP);
        if (source == null || destination == null) {
            return;
        }
        for (int slot = 0; slot < source.getSlots(); slot++) {
            var sample = source.extractItem(slot, 1, true);
            if (!sample.is(filter) || !ItemHandlerHelper.insertItem(destination, sample, true).isEmpty()) {
                continue;
            }
            var extracted = source.extractItem(slot, 1, false);
            var leftover = ItemHandlerHelper.insertItem(destination, extracted, false);
            if (!leftover.isEmpty()) {
                Containers.dropItemStack(level, from.getX() + 0.5, from.getY() + 0.5, from.getZ() + 0.5, leftover);
            }
            return;
        }
    }
}
