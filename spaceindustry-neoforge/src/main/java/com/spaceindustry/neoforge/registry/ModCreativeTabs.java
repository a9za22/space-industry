package com.spaceindustry.neoforge.registry;

import com.spaceindustry.neoforge.SpaceIndustryMod;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class ModCreativeTabs {
    public static final DeferredRegister<CreativeModeTab> TABS =
            DeferredRegister.create(Registries.CREATIVE_MODE_TAB, SpaceIndustryMod.MOD_ID);

    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> MAIN_TAB = TABS.register("main",
            () -> CreativeModeTab.builder()
                    .title(Component.translatable("itemGroup.spaceindustry"))
                    .icon(() -> new ItemStack(ModItems.STEAM_PISTON.get()))
                    .displayItems((params, output) -> {
                        output.accept(ModItems.BIOMASS_BRIQUETTE.get());
                        output.accept(ModItems.FIREBOX_GRATE.get());
                        output.accept(ModItems.CONDUCTIVE_PLATE.get());
                        output.accept(ModItems.THERMAL_HEARTH_BED.get());
                        output.accept(ModItems.THERMAL_LOUVER.get());
                        output.accept(ModItems.EVAPORATOR_CASING.get());
                        output.accept(ModItems.STEAM_PISTON.get());
                        output.accept(ModItems.PRESSURE_RELIEF_VALVE.get());
                        output.accept(ModItems.CONDENSER_BANK.get());
                        output.accept(ModItems.WALL_THERMOMETER.get());
                        output.accept(ModItems.THERMAL_DUCT.get());
                        output.accept(ModItems.ENGINEERING_ANALYZER.get());
                    })
                    .build());

    private ModCreativeTabs() {
    }
}
