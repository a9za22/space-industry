package com.spaceindustry.neoforge;

import com.spaceindustry.neoforge.event.RoomEventHandlers;
import com.spaceindustry.neoforge.gametest.SpaceIndustryGameTests;
import com.spaceindustry.neoforge.registry.ModBlockEntities;
import com.spaceindustry.neoforge.registry.ModBlocks;
import com.spaceindustry.neoforge.registry.ModCreativeTabs;
import com.spaceindustry.neoforge.registry.ModItems;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;

@Mod(SpaceIndustryMod.MOD_ID)
public final class SpaceIndustryMod {
    public static final String MOD_ID = "spaceindustry";

    public SpaceIndustryMod(IEventBus modEventBus) {
        ModBlocks.BLOCKS.register(modEventBus);
        ModBlockEntities.BLOCK_ENTITIES.register(modEventBus);
        ModItems.ITEMS.register(modEventBus);
        ModCreativeTabs.TABS.register(modEventBus);
        modEventBus.addListener(SpaceIndustryMod::onRegisterGameTests);

        NeoForge.EVENT_BUS.addListener(RoomEventHandlers::onLevelTickPost);
        NeoForge.EVENT_BUS.addListener(RoomEventHandlers::onBlockBreak);
        NeoForge.EVENT_BUS.addListener(RoomEventHandlers::onBlockPlace);
        NeoForge.EVENT_BUS.addListener(RoomEventHandlers::onMultiPlace);
        NeoForge.EVENT_BUS.addListener(RoomEventHandlers::onNeighborNotify);
        NeoForge.EVENT_BUS.addListener(RoomEventHandlers::onChunkLoad);
        NeoForge.EVENT_BUS.addListener(RoomEventHandlers::onChunkUnload);
    }

    private static void onRegisterGameTests(RegisterGameTestsEvent event) {
        event.register(SpaceIndustryGameTests.class);
    }
}
