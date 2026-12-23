package com.spaceindustry.neoforge;

import com.spaceindustry.neoforge.event.RoomEventHandlers;
import com.spaceindustry.neoforge.event.GreenhouseCropHandler;
import com.spaceindustry.neoforge.compat.create.fan.HotAirFanProcessingType;
import com.spaceindustry.neoforge.compat.create.fan.ThermalAirCurrentAdapter;
import com.spaceindustry.neoforge.compat.temperature.TemperatureCompatBootstrap;
import com.spaceindustry.neoforge.config.SpaceIndustryConfig;
import com.spaceindustry.neoforge.network.RoomVisualSyncPayload;
import com.spaceindustry.neoforge.network.SteamLoopVisualSyncPayload;
import com.spaceindustry.neoforge.registry.ModBlockEntities;
import com.spaceindustry.neoforge.registry.ModBlocks;
import com.spaceindustry.neoforge.registry.ModCreativeTabs;
import com.spaceindustry.neoforge.registry.ModItems;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

@Mod(SpaceIndustryMod.MOD_ID)
public final class SpaceIndustryMod {
    public static final String MOD_ID = "spaceindustry";

    public SpaceIndustryMod(IEventBus modEventBus, ModContainer container) {
        container.registerConfig(ModConfig.Type.COMMON, SpaceIndustryConfig.SPEC);
        ModBlocks.BLOCKS.register(modEventBus);
        ModBlockEntities.BLOCK_ENTITIES.register(modEventBus);
        ModItems.ITEMS.register(modEventBus);
        HotAirFanProcessingType.FAN_PROCESSING_TYPES.register(modEventBus);
        ModCreativeTabs.TABS.register(modEventBus);
        modEventBus.addListener(SpaceIndustryMod::registerCapabilities);
        modEventBus.addListener(SpaceIndustryMod::registerPayloads);
        modEventBus.addListener(SpaceIndustryMod::commonSetup);

        NeoForge.EVENT_BUS.addListener(RoomEventHandlers::onLevelTickPost);
        NeoForge.EVENT_BUS.addListener(RoomEventHandlers::onBlockBreak);
        NeoForge.EVENT_BUS.addListener(RoomEventHandlers::onBlockPlace);
        NeoForge.EVENT_BUS.addListener(RoomEventHandlers::onMultiPlace);
        NeoForge.EVENT_BUS.addListener(RoomEventHandlers::onNeighborNotify);
        NeoForge.EVENT_BUS.addListener(RoomEventHandlers::onChunkLoad);
        NeoForge.EVENT_BUS.addListener(RoomEventHandlers::onChunkUnload);
        NeoForge.EVENT_BUS.addListener(RoomEventHandlers::onChunkWatchSent);
        NeoForge.EVENT_BUS.addListener(RoomEventHandlers::onLevelUnload);
        NeoForge.EVENT_BUS.addListener(RoomEventHandlers::onServerStopping);
        NeoForge.EVENT_BUS.addListener(ThermalAirCurrentAdapter::onLevelTickPre);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOW, GreenhouseCropHandler::beforeGrowth);
        NeoForge.EVENT_BUS.addListener(GreenhouseCropHandler::afterGrowth);
    }

    private static void commonSetup(FMLCommonSetupEvent event) {
        event.enqueueWork(TemperatureCompatBootstrap::init);
    }

    private static void registerCapabilities(RegisterCapabilitiesEvent event) {
        event.registerBlockEntity(Capabilities.FluidHandler.BLOCK,
                ModBlockEntities.EVAPORATOR_CASING.get(), (be, side) -> be.getFluidHandler(side));
        event.registerBlockEntity(Capabilities.FluidHandler.BLOCK,
                ModBlockEntities.CONDENSER_BANK.get(), (be, side) -> be.getFluidHandler(side));
        event.registerBlockEntity(Capabilities.ItemHandler.BLOCK,
                ModBlockEntities.FIREBOX_GRATE.get(), (be, side) -> be.getItemHandler(side));
        event.registerBlockEntity(Capabilities.ItemHandler.BLOCK,
                ModBlockEntities.THERMAL_HEARTH_BED.get(), (be, side) -> be.getItemHandler(side));
    }

    private static void registerPayloads(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1");
        registrar.playToClient(RoomVisualSyncPayload.TYPE,
                RoomVisualSyncPayload.STREAM_CODEC, RoomVisualSyncPayload::handle);
        registrar.playToClient(SteamLoopVisualSyncPayload.TYPE,
                SteamLoopVisualSyncPayload.STREAM_CODEC, SteamLoopVisualSyncPayload::handle);
    }
}
