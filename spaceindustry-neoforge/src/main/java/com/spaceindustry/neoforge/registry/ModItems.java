package com.spaceindustry.neoforge.registry;

import com.spaceindustry.neoforge.SpaceIndustryMod;
import com.spaceindustry.neoforge.item.EngineeringAnalyzerItem;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class ModItems {
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(SpaceIndustryMod.MOD_ID);
    public static final DeferredItem<Item> BIOMASS_BRIQUETTE = ITEMS.registerSimpleItem("biomass_briquette");

    public static final DeferredItem<BlockItem> BURNER_CORE = ITEMS.registerSimpleBlockItem(ModBlocks.BURNER_CORE);
    public static final DeferredItem<BlockItem> SMELTING_BENCH = ITEMS.registerSimpleBlockItem(ModBlocks.SMELTING_BENCH);
    public static final DeferredItem<BlockItem> CROP_BED = ITEMS.registerSimpleBlockItem(ModBlocks.CROP_BED);
    public static final DeferredItem<BlockItem> BIOMASS_DRYER = ITEMS.registerSimpleBlockItem(ModBlocks.BIOMASS_DRYER);
    public static final DeferredItem<BlockItem> HEAT_GRILLE = ITEMS.registerSimpleBlockItem(ModBlocks.HEAT_GRILLE);
    public static final DeferredItem<BlockItem> THERMAL_DUCT = ITEMS.registerSimpleBlockItem(ModBlocks.THERMAL_DUCT);

    public static final DeferredItem<EngineeringAnalyzerItem> ENGINEERING_ANALYZER = ITEMS.register(
            "engineering_analyzer",
            () -> new EngineeringAnalyzerItem(new Item.Properties().stacksTo(1))
    );

    private ModItems() {
    }
}
