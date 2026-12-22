package com.spaceindustry.neoforge.registry;

import com.spaceindustry.neoforge.SpaceIndustryMod;
import com.spaceindustry.neoforge.block.components.CondenserBankBlockEntity;
import com.spaceindustry.neoforge.block.components.ConductivePlateBlockEntity;
import com.spaceindustry.neoforge.block.components.EvaporatorCasingBlockEntity;
import com.spaceindustry.neoforge.block.components.FireboxGrateBlockEntity;
import com.spaceindustry.neoforge.block.components.PressureReliefValveBlockEntity;
import com.spaceindustry.neoforge.block.components.SteamPistonBlockEntity;
import com.spaceindustry.neoforge.block.components.ThermalHearthBedBlockEntity;
import com.spaceindustry.neoforge.block.components.ThermalLouverBlockEntity;
import com.spaceindustry.neoforge.block.components.WallThermometerBlockEntity;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class ModBlockEntities {
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, SpaceIndustryMod.MOD_ID);

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<FireboxGrateBlockEntity>> FIREBOX_GRATE =
            BLOCK_ENTITIES.register("firebox_grate", () -> BlockEntityType.Builder.of(
                    FireboxGrateBlockEntity::new, ModBlocks.FIREBOX_GRATE.get()).build(null));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<ConductivePlateBlockEntity>> CONDUCTIVE_PLATE =
            BLOCK_ENTITIES.register("conductive_plate", () -> BlockEntityType.Builder.of(
                    ConductivePlateBlockEntity::new, ModBlocks.CONDUCTIVE_PLATE.get()).build(null));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<ThermalLouverBlockEntity>> THERMAL_LOUVER =
            BLOCK_ENTITIES.register("thermal_louver", () -> BlockEntityType.Builder.of(
                    ThermalLouverBlockEntity::new, ModBlocks.THERMAL_LOUVER.get()).build(null));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<EvaporatorCasingBlockEntity>> EVAPORATOR_CASING =
            BLOCK_ENTITIES.register("evaporator_casing", () -> BlockEntityType.Builder.of(
                    EvaporatorCasingBlockEntity::new, ModBlocks.EVAPORATOR_CASING.get()).build(null));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<SteamPistonBlockEntity>> STEAM_PISTON =
            BLOCK_ENTITIES.register("steam_piston", () -> BlockEntityType.Builder.of(
                    SteamPistonBlockEntity::new, ModBlocks.STEAM_PISTON.get()).build(null));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<PressureReliefValveBlockEntity>> PRESSURE_RELIEF_VALVE =
            BLOCK_ENTITIES.register("pressure_relief_valve", () -> BlockEntityType.Builder.of(
                    PressureReliefValveBlockEntity::new, ModBlocks.PRESSURE_RELIEF_VALVE.get()).build(null));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<CondenserBankBlockEntity>> CONDENSER_BANK =
            BLOCK_ENTITIES.register("condenser_bank", () -> BlockEntityType.Builder.of(
                    CondenserBankBlockEntity::new, ModBlocks.CONDENSER_BANK.get()).build(null));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<WallThermometerBlockEntity>> WALL_THERMOMETER =
            BLOCK_ENTITIES.register("wall_thermometer", () -> BlockEntityType.Builder.of(
                    WallThermometerBlockEntity::new, ModBlocks.WALL_THERMOMETER.get()).build(null));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<ThermalHearthBedBlockEntity>> THERMAL_HEARTH_BED =
            BLOCK_ENTITIES.register("thermal_hearth_bed", () -> BlockEntityType.Builder.of(
                    ThermalHearthBedBlockEntity::new, ModBlocks.THERMAL_HEARTH_BED.get()).build(null));

    private ModBlockEntities() {
    }
}
