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
                    .icon(() -> new ItemStack(ModItems.BURNER_CORE.get()))
                    .displayItems((params, output) -> {
                        output.accept(ModItems.BURNER_CORE.get());
                        output.accept(ModItems.SMELTING_BENCH.get());
                        output.accept(ModItems.CROP_BED.get());
                        output.accept(ModItems.BIOMASS_DRYER.get());
                        output.accept(ModItems.BIOMASS_BRIQUETTE.get());
                        output.accept(ModItems.HEAT_GRILLE.get());
                        output.accept(ModItems.THERMAL_DUCT.get());
                        output.accept(ModItems.ENGINEERING_ANALYZER.get());
                    })
                    .build());

    private ModCreativeTabs() {
    }
}
