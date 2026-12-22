package com.spaceindustry.neoforge.registry;

import com.spaceindustry.neoforge.SpaceIndustryMod;
import com.spaceindustry.neoforge.block.ThermalDuctBlock;
import com.spaceindustry.neoforge.block.components.CondenserBankBlock;
import com.spaceindustry.neoforge.block.components.ConductivePlateBlock;
import com.spaceindustry.neoforge.block.components.EvaporatorCasingBlock;
import com.spaceindustry.neoforge.block.components.FireboxGrateBlock;
import com.spaceindustry.neoforge.block.components.PressureReliefValveBlock;
import com.spaceindustry.neoforge.block.components.SteamPistonBlock;
import com.spaceindustry.neoforge.block.components.ThermalHearthBedBlock;
import com.spaceindustry.neoforge.block.components.ThermalLouverBlock;
import com.spaceindustry.neoforge.block.components.WallThermometerBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class ModBlocks {
    public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(SpaceIndustryMod.MOD_ID);

    public static final DeferredBlock<FireboxGrateBlock> FIREBOX_GRATE = BLOCKS.register(
            "firebox_grate",
            () -> new FireboxGrateBlock(BlockBehaviour.Properties.of().strength(2.0f).sound(SoundType.METAL))
    );

    public static final DeferredBlock<ConductivePlateBlock> CONDUCTIVE_PLATE = BLOCKS.register(
            "conductive_plate",
            () -> new ConductivePlateBlock(BlockBehaviour.Properties.of().strength(2.5f).sound(SoundType.METAL))
    );

    public static final DeferredBlock<ThermalLouverBlock> THERMAL_LOUVER = BLOCKS.register(
            "thermal_louver",
            () -> new ThermalLouverBlock(BlockBehaviour.Properties.of().strength(2.5f).sound(SoundType.METAL))
    );

    public static final DeferredBlock<EvaporatorCasingBlock> EVAPORATOR_CASING = BLOCKS.register(
            "evaporator_casing",
            () -> new EvaporatorCasingBlock(BlockBehaviour.Properties.of().strength(3.0f).sound(SoundType.METAL))
    );

    public static final DeferredBlock<SteamPistonBlock> STEAM_PISTON = BLOCKS.register(
            "steam_piston",
            () -> new SteamPistonBlock(BlockBehaviour.Properties.of().strength(3.0f).sound(SoundType.METAL))
    );

    public static final DeferredBlock<PressureReliefValveBlock> PRESSURE_RELIEF_VALVE = BLOCKS.register(
            "pressure_relief_valve",
            () -> new PressureReliefValveBlock(BlockBehaviour.Properties.of().strength(2.5f).sound(SoundType.METAL))
    );

    public static final DeferredBlock<CondenserBankBlock> CONDENSER_BANK = BLOCKS.register(
            "condenser_bank",
            () -> new CondenserBankBlock(BlockBehaviour.Properties.of().strength(2.5f).sound(SoundType.METAL))
    );

    public static final DeferredBlock<WallThermometerBlock> WALL_THERMOMETER = BLOCKS.register(
            "wall_thermometer",
            () -> new WallThermometerBlock(BlockBehaviour.Properties.of().strength(1.5f).sound(SoundType.METAL))
    );

    public static final DeferredBlock<ThermalDuctBlock> THERMAL_DUCT = BLOCKS.register(
            "thermal_duct",
            () -> new ThermalDuctBlock(BlockBehaviour.Properties.of().strength(2.0f).sound(SoundType.METAL))
    );

    public static final DeferredBlock<ThermalHearthBedBlock> THERMAL_HEARTH_BED = BLOCKS.register(
            "thermal_hearth_bed",
            () -> new ThermalHearthBedBlock(BlockBehaviour.Properties.of()
                    .strength(1.5f).sound(SoundType.METAL).noOcclusion())
    );

    private ModBlocks() {
    }
}
