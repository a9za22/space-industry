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

    public static final DeferredItem<BlockItem> FIREBOX_GRATE = ITEMS.registerSimpleBlockItem(ModBlocks.FIREBOX_GRATE);
    public static final DeferredItem<BlockItem> CONDUCTIVE_PLATE = ITEMS.registerSimpleBlockItem(ModBlocks.CONDUCTIVE_PLATE);
    public static final DeferredItem<BlockItem> THERMAL_LOUVER = ITEMS.registerSimpleBlockItem(ModBlocks.THERMAL_LOUVER);
    public static final DeferredItem<BlockItem> EVAPORATOR_CASING = ITEMS.registerSimpleBlockItem(ModBlocks.EVAPORATOR_CASING);
    public static final DeferredItem<BlockItem> STEAM_PISTON = ITEMS.registerSimpleBlockItem(ModBlocks.STEAM_PISTON);
    public static final DeferredItem<BlockItem> PRESSURE_RELIEF_VALVE = ITEMS.registerSimpleBlockItem(ModBlocks.PRESSURE_RELIEF_VALVE);
    public static final DeferredItem<BlockItem> CONDENSER_BANK = ITEMS.registerSimpleBlockItem(ModBlocks.CONDENSER_BANK);
    public static final DeferredItem<BlockItem> WALL_THERMOMETER = ITEMS.registerSimpleBlockItem(ModBlocks.WALL_THERMOMETER);
    public static final DeferredItem<BlockItem> THERMAL_DUCT = ITEMS.registerSimpleBlockItem(ModBlocks.THERMAL_DUCT);
    public static final DeferredItem<BlockItem> THERMAL_HEARTH_BED = ITEMS.registerSimpleBlockItem(ModBlocks.THERMAL_HEARTH_BED);

    public static final DeferredItem<EngineeringAnalyzerItem> ENGINEERING_ANALYZER = ITEMS.register(
            "engineering_analyzer",
            () -> new EngineeringAnalyzerItem(new Item.Properties().stacksTo(1))
    );

    private ModItems() {
    }
}
