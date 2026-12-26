package com.spaceindustry.neoforge.client;

import com.spaceindustry.neoforge.SpaceIndustryMod;
import com.spaceindustry.neoforge.network.ClientVisualSyncHandler;
import com.spaceindustry.neoforge.registry.ModBlockEntities;
import com.spaceindustry.neoforge.registry.ModBlocks;
import com.spaceindustry.neoforge.registry.ModItems;
import dev.engine_room.flywheel.lib.visualization.SimpleBlockEntityVisualizer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.event.RegisterColorHandlersEvent;
import net.neoforged.neoforge.common.NeoForge;

import java.lang.ref.WeakReference;

/**
 * Dedicated client-only bootstrap. Loaded strictly on the physical client via
 * {@code @EventBusSubscriber(value = Dist.CLIENT)} so no {@code client.*} or
 * Flywheel visual class is ever resolved on a dedicated server. Registers
 * Flywheel block entity visualizers, blackbody block colors and the per-tick
 * particle/audio drivers.
 */
@EventBusSubscriber(modid = SpaceIndustryMod.MOD_ID, value = Dist.CLIENT)
public final class ClientSetup {
    private static WeakReference<Level> lastClientLevel = new WeakReference<>(null);
    private static ResourceKey<Level> lastClientDimension;

    private ClientSetup() {
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onRegisterAdditionalModels(ModelEvent.RegisterAdditional event) {
        SteamPistonVisual.initPartialModels();
        ThermalLouverVisual.initPartialModels();
        WallThermometerVisual.initPartialModels();
    }

    @SubscribeEvent
    public static void onClientSetup(FMLClientSetupEvent event) {
        event.enqueueWork(() -> {
            SimpleBlockEntityVisualizer.builder(ModBlockEntities.STEAM_PISTON.get())
                    .factory(SteamPistonVisual::new)
                    .skipVanillaRender(be -> true)
                    .apply();
            SimpleBlockEntityVisualizer.builder(ModBlockEntities.THERMAL_LOUVER.get())
                    .factory(ThermalLouverVisual::new)
                    .skipVanillaRender(be -> true)
                    .apply();
            SimpleBlockEntityVisualizer.builder(ModBlockEntities.WALL_THERMOMETER.get())
                    .factory(WallThermometerVisual::new)
                    .skipVanillaRender(be -> true)
                    .apply();
            NeoForge.EVENT_BUS.addListener(ClientSetup::onClientTick);
            NeoForge.EVENT_BUS.addListener(ClientSetup::onClientLoggingOut);
        });
    }

    @SubscribeEvent
    public static void onRegisterBlockColors(RegisterColorHandlersEvent.Block event) {
        event.register(BlackbodyTintProvider.INSTANCE,
                ModBlocks.FIREBOX_GRATE.get(),
                ModBlocks.CONDUCTIVE_PLATE.get(),
                ModBlocks.EVAPORATOR_CASING.get());
    }

    @SubscribeEvent
    public static void onRegisterItemColors(RegisterColorHandlersEvent.Item event) {
        event.register(BlackbodyTintProvider.INSTANCE,
                ModItems.FIREBOX_GRATE.get(),
                ModItems.CONDUCTIVE_PLATE.get(),
                ModItems.EVAPORATOR_CASING.get());
    }

    @SubscribeEvent
    public static void onRegisterRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(ModBlockEntities.THERMAL_HEARTH_BED.get(),
                ThermalHearthBedRenderer::new);
    }

    private static void onClientTick(ClientTickEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        ClientLevel level = minecraft.level;
        if (level == null) {
            if (lastClientLevel.get() != null || lastClientDimension != null) {
                clearAllClientSyncState();
            }
            return;
        }
        ResourceKey<Level> dimension = level.dimension();
        Level trackedLevel = lastClientLevel.get();
        ResourceKey<Level> trackedDimension = lastClientDimension;
        if (trackedLevel != level) {
            // Initial join, world switch, or dimension change (ClientLevel is
            // replaced on dimension switch): drop all cached snapshots/audio
            // state from the previous level before polling tick drivers.
            clearAllClientSyncState();
            lastClientLevel = new WeakReference<>(level);
            lastClientDimension = dimension;
        } else if (!dimension.equals(trackedDimension)) {
            // Defensive: same ClientLevel instance with a changed dimension key.
            if (trackedDimension != null) {
                ClientVisualSyncHandler.clearDimension(trackedDimension);
                ThermalAudioController.clearDimension(trackedDimension);
                ThermalParticleEmitter.clearDimension(trackedDimension);
            }
            lastClientDimension = dimension;
        }
        if (minecraft.player == null || minecraft.isPaused()) {
            return;
        }
        ThermalParticleEmitter.tick(level, minecraft.player);
        ThermalAudioController.tick(level, minecraft.player);
    }

    private static void onClientLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        clearAllClientSyncState();
    }

    private static void clearAllClientSyncState() {
        ClientVisualSyncHandler.clearAll();
        ThermalAudioController.clearAll();
        ThermalParticleEmitter.clearAll();
        lastClientLevel = new WeakReference<>(null);
        lastClientDimension = null;
    }
}
