package com.spaceindustry.neoforge.client;

import com.spaceindustry.neoforge.SpaceIndustryMod;
import com.spaceindustry.neoforge.registry.ModBlockEntities;
import com.spaceindustry.neoforge.registry.ModBlocks;
import dev.engine_room.flywheel.lib.visualization.SimpleBlockEntityVisualizer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterColorHandlersEvent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * Dedicated client-only bootstrap. Loaded strictly on the physical client via
 * {@code @EventBusSubscriber(value = Dist.CLIENT)} so no {@code client.*} or
 * Flywheel visual class is ever resolved on a dedicated server. Registers
 * Flywheel block entity visualizers, blackbody block colors and the per-tick
 * particle/audio drivers.
 */
@EventBusSubscriber(modid = SpaceIndustryMod.MOD_ID, value = Dist.CLIENT)
public final class ClientSetup {
    private ClientSetup() {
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
        });
    }

    @SubscribeEvent
    public static void onRegisterBlockColors(RegisterColorHandlersEvent.Block event) {
        event.register(BlackbodyTintProvider.INSTANCE,
                ModBlocks.FIREBOX_GRATE.get(),
                ModBlocks.CONDUCTIVE_PLATE.get(),
                ModBlocks.EVAPORATOR_CASING.get());
    }

    private static void onClientTick(ClientTickEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        ClientLevel level = minecraft.level;
        if (level == null || minecraft.player == null || minecraft.isPaused()) {
            return;
        }
        ThermalParticleEmitter.tick(level, minecraft.player);
        ThermalAudioController.tick(level, minecraft.player);
    }
}
