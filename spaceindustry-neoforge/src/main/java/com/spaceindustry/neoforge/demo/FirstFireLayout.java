package com.spaceindustry.neoforge.demo;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.AllItems;
import com.simibubi.create.content.contraptions.glue.SuperGlueEntity;
import com.simibubi.create.content.kinetics.fan.EncasedFanBlock;
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlock;
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlockEntity;
import com.simibubi.create.content.kinetics.belt.item.BeltConnectorItem;
import com.simibubi.create.content.logistics.funnel.AbstractDirectionalFunnelBlock;
import com.simibubi.create.content.logistics.funnel.FunnelBlock;
import com.simibubi.create.content.fluids.pump.PumpBlock;
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour;
import com.simibubi.create.foundation.blockEntity.behaviour.filtering.FilteringBehaviour;
import com.spaceindustry.neoforge.block.components.EvaporatorCasingBlockEntity;
import com.spaceindustry.neoforge.block.components.PressureReliefValveBlockEntity;
import com.spaceindustry.neoforge.block.components.SteamPistonBlock;
import com.spaceindustry.neoforge.block.components.ThermalLouverBlock;
import com.spaceindustry.neoforge.registry.ModBlocks;
import com.spaceindustry.neoforge.registry.ModItems;
import com.spaceindustry.neoforge.state.RoomWorldManager;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FarmBlock;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction;

import java.util.List;

record FirstFireLayout(ServerLevel level, BlockPos origin) {
    private static final BlockPos EVAPORATOR = new BlockPos(3, 2, 0);
    private static final BlockPos ORE_GATE = new BlockPos(3, 2, 4);
    private static final BlockPos FUEL_GATE = new BlockPos(2, 2, 2);
    private static final BlockPos SUPPLY = new BlockPos(1, 1, -2);
    private static final int INITIAL_WATER_MB = 18_000;

    BlockPos at(int x, int y, int z) {
        return origin.offset(x, y, z);
    }

    private BlockPos at(BlockPos offset) {
        return origin.offset(offset);
    }

    String obstruction() {
        if (at(0, -1, 0).getY() < level.getMinBuildHeight() || at(0, 4, 0).getY() >= level.getMaxBuildHeight()) {
            return "示范超出世界高度。";
        }
        for (BlockPos cell : BlockPos.betweenClosed(at(-1, 0, -2), at(13, 4, 5))) {
            if (!level.getWorldBorder().isWithinBounds(cell) || !level.isLoaded(cell)) {
                return "示范范围超出边界或含未加载区块，向空地中央移动后重试。";
            }
            if (!level.getBlockState(cell).isAir()) {
                return "示范需要 15×5×8 格空地，首个障碍 " + cell.toShortString();
            }
        }
        BlockPos motor = at(9, -1, 2);
        if (!level.isLoaded(motor) || !level.getBlockState(motor).isAir()) {
            return "收割马达需要地板下方一格空位 " + motor.toShortString();
        }
        return null;
    }

    void build() {
        for (int x = 0; x <= 12; x++) {
            for (int y = 0; y <= 3; y++) {
                for (int z = 0; z <= 5; z++) {
                    if (x == 0 || x == 6 || x == 12 || y == 0 || y == 3 || z == 0 || z == 5) {
                        put(x, y, z, Blocks.BRICKS.defaultBlockState());
                    }
                }
            }
        }
        door(1);
        door(11);
        put(6, 2, 3, ModBlocks.THERMAL_LOUVER.get().defaultBlockState()
                .setValue(ThermalLouverBlock.FACING, Direction.EAST)
                .setValue(ThermalLouverBlock.OPENING, 3));
        put(6, 2, 4, ModBlocks.CONDUCTIVE_PLATE.get().defaultBlockState());
        put(0, 2, 3, ModBlocks.CONDUCTIVE_PLATE.get().defaultBlockState());
        put(1, 1, 2, ModBlocks.FIREBOX_GRATE.get().defaultBlockState());
        put(2, 1, 4, ModBlocks.THERMAL_HEARTH_BED.get().defaultBlockState());
        put(10, 1, 4, ModBlocks.THERMAL_HEARTH_BED.get().defaultBlockState());
        buildOreBelt();
        put(1, 2, 2, Blocks.HOPPER.defaultBlockState());
        put(2, 2, 5, ModBlocks.WALL_THERMOMETER.get().defaultBlockState());
        put(10, 2, 5, ModBlocks.WALL_THERMOMETER.get().defaultBlockState());
        put(3, 2, 0, ModBlocks.EVAPORATOR_CASING.get().defaultBlockState());
        put(3, 2, 1, ModBlocks.EVAPORATOR_CASING.get().defaultBlockState());
        put(4, 2, 1, ModBlocks.EVAPORATOR_CASING.get().defaultBlockState());
        put(4, 1, 1, ModBlocks.EVAPORATOR_CASING.get().defaultBlockState());
        put(5, 1, 1, ModBlocks.EVAPORATOR_CASING.get().defaultBlockState());
        put(5, 2, 1, ModBlocks.STEAM_PISTON.get().defaultBlockState()
                .setValue(SteamPistonBlock.AXIS, Direction.Axis.Z));
        put(5, 2, 2, AllBlocks.SHAFT.getDefaultState().setValue(BlockStateProperties.AXIS, Direction.Axis.Z));
        relief(6);
        relief(7);
        put(7, 2, 0, ModBlocks.CONDENSER_BANK.get().defaultBlockState());
        buildReturnPipe();
        put(-1, 2, 1, AllBlocks.ENCASED_FAN.getDefaultState()
                .setValue(EncasedFanBlock.FACING, Direction.SOUTH));
        motor(-1, 2, 0, Direction.SOUTH, 128);
        put(-1, 1, 4, AllBlocks.DEPOT.getDefaultState());
        for (int x = 8; x <= 10; x++) {
            for (int z = 2; z <= 3; z++) {
                put(x, 3, z, Blocks.GLASS.defaultBlockState());
                if (z != 2 || x == 8) {
                    put(x, 1, z, Blocks.FARMLAND.defaultBlockState().setValue(FarmBlock.MOISTURE, 7));
                    put(x, 2, z, Blocks.WHEAT.defaultBlockState());
                }
            }
        }
        put(11, 1, 1, Blocks.MANGROVE_ROOTS.defaultBlockState().setValue(BlockStateProperties.WATERLOGGED, true));
        buildHarvester();
        buildFuelReturn();
        setGate(ORE_GATE, true);
        setGate(FUEL_GATE, true);
        if (level.getBlockEntity(at(4, 2, 4)) instanceof Container ore) {
            ore.setItem(0, new ItemStack(Items.RAW_IRON, 8));
        }
        if (level.getBlockEntity(at(1, 2, 2)) instanceof Container fuel) {
            fuel.setItem(0, new ItemStack(Items.COAL, 8));
        }
        level.setBlockAndUpdate(at(SUPPLY), Blocks.BARREL.defaultBlockState());
        if (level.getBlockEntity(at(SUPPLY)) instanceof Container supplies) {
            supplies.setItem(0, new ItemStack(ModItems.ENGINEERING_ANALYZER.get()));
            supplies.setItem(1, new ItemStack(AllItems.GOGGLES.asItem()));
            supplies.setItem(2, new ItemStack(Items.RAW_IRON, 32));
            supplies.setItem(3, new ItemStack(Items.WHEAT_SEEDS, 8));
            supplies.setItem(4, new ItemStack(Items.COAL, 16));
            supplies.setItem(5, new ItemStack(Items.GLASS, 16));
            supplies.setItem(6, new ItemStack(Items.BRICKS, 32));
        }
        rescan();
    }

    private void buildOreBelt() {
        var shaft = AllBlocks.SHAFT.getDefaultState().setValue(BlockStateProperties.AXIS, Direction.Axis.Z);
        put(3, 1, 4, shaft);
        put(5, 1, 4, shaft);
        BeltConnectorItem.createBelts(level, at(3, 1, 4), at(5, 1, 4));
        put(4, 2, 4, Blocks.HOPPER.defaultBlockState());
        motor(5, 1, 3, Direction.SOUTH, 32);
    }

    private void buildHarvester() {
        put(9, 0, 2, AllBlocks.ANDESITE_ENCASED_SHAFT.getDefaultState()
                .setValue(BlockStateProperties.AXIS, Direction.Axis.Y));
        put(9, 1, 2, AllBlocks.MECHANICAL_BEARING.getDefaultState()
                .setValue(BlockStateProperties.FACING, Direction.UP));
        put(9, 2, 2, Blocks.BARREL.defaultBlockState());
        put(9, 2, 1, AllBlocks.MECHANICAL_HARVESTER.getDefaultState()
                .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH));
        put(10, 2, 2, AllBlocks.PORTABLE_STORAGE_INTERFACE.getDefaultState()
                .setValue(BlockStateProperties.FACING, Direction.EAST));
        put(12, 2, 2, AllBlocks.PORTABLE_STORAGE_INTERFACE.getDefaultState()
                .setValue(BlockStateProperties.FACING, Direction.WEST));
        put(11, 2, 2, AllBlocks.BRASS_FUNNEL.getDefaultState()
                .setValue(AbstractDirectionalFunnelBlock.FACING, Direction.WEST)
                .setValue(FunnelBlock.EXTRACTING, true));
        var wheatFilter = BlockEntityBehaviour.get(level, at(11, 2, 2), FilteringBehaviour.TYPE);
        if (wheatFilter != null) {
            wheatFilter.setFilter(new ItemStack(Items.WHEAT));
        }
        put(13, 2, 2, Blocks.BRICKS.defaultBlockState());
        var center = at(9, 2, 2);
        level.addFreshEntity(new SuperGlueEntity(level, SuperGlueEntity.span(center, center.north())));
        level.addFreshEntity(new SuperGlueEntity(level, SuperGlueEntity.span(center, center.east())));
        motor(9, -1, 2, Direction.UP, 12);
        hopper(11, 1, 2, Direction.SOUTH);
        hopper(11, 1, 3, Direction.SOUTH);
        hopper(11, 1, 4, Direction.WEST);
    }

    private void buildFuelReturn() {
        hopper(9, 1, 4, Direction.WEST);
        for (int x = 8; x >= 7; x--) {
            hopper(x, 1, 4, x == 7 ? Direction.NORTH : Direction.WEST);
        }
        hopper(7, 1, 3, Direction.NORTH);
        for (int x = 7; x >= 2; x--) {
            hopper(x, 1, 2, Direction.WEST);
        }
    }

    private void hopper(int x, int y, int z, Direction direction) {
        put(x, y, z, Blocks.HOPPER.defaultBlockState().setValue(HopperBlock.FACING, direction));
    }

    private void buildReturnPipe() {
        put(5, 2, -1, AllBlocks.MECHANICAL_PUMP.getDefaultState()
                .setValue(PumpBlock.FACING, Direction.WEST));
        for (int x : new int[]{3, 4, 6, 7}) {
            put(x, 2, -1, AllBlocks.FLUID_PIPE.getDefaultState());
        }
        for (int x : new int[]{3, 4, 6, 7}) {
            var pipe = AllBlocks.FLUID_PIPE.get();
            BlockPos pos = at(x, 2, -1);
            level.setBlockAndUpdate(pos, pipe.updateBlockState(level.getBlockState(pos), Direction.EAST, null, level, pos));
        }
        put(5, 3, -1, AllBlocks.COGWHEEL.getDefaultState().setValue(BlockStateProperties.AXIS, Direction.Axis.X));
        motor(6, 3, -1, Direction.WEST, 36);
    }

    private void relief(int x) {
        put(x, 2, 1, ModBlocks.PRESSURE_RELIEF_VALVE.get().defaultBlockState());
        if (level.getBlockEntity(at(x, 2, 1)) instanceof PressureReliefValveBlockEntity valve) {
            valve.setSetpointKpa(70.0);
        }
    }

    private void motor(int x, int y, int z, Direction facing, int speed) {
        put(x, y, z, AllBlocks.CREATIVE_MOTOR.getDefaultState().setValue(CreativeMotorBlock.FACING, facing));
        if (level.getBlockEntity(at(x, y, z)) instanceof CreativeMotorBlockEntity motor) {
            motor.generatedSpeed.setValue(speed);
            motor.updateGeneratedRotation();
        }
    }

    private void door(int x) {
        BlockState bottom = Blocks.IRON_DOOR.defaultBlockState().setValue(DoorBlock.FACING, Direction.NORTH);
        put(x, 1, 0, bottom);
        put(x, 2, 0, bottom.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER));
        put(x, 0, -1, Blocks.BRICKS.defaultBlockState());
        put(x, 1, -1, Blocks.STONE_PRESSURE_PLATE.defaultBlockState());
        put(x, 1, 1, Blocks.STONE_PRESSURE_PLATE.defaultBlockState());
    }

    private void put(int x, int y, int z, BlockState state) {
        level.setBlock(at(x, y, z), state, Block.UPDATE_ALL);
    }

    private boolean gateAvailable(BlockPos offset) {
        BlockPos gate = at(offset);
        return level.isLoaded(gate) && (level.getBlockState(gate).isAir() || level.getBlockState(gate).is(Blocks.REDSTONE_BLOCK));
    }

    private void setGate(BlockPos offset, boolean blocked) {
        level.setBlockAndUpdate(at(offset), blocked ? Blocks.REDSTONE_BLOCK.defaultBlockState() : Blocks.AIR.defaultBlockState());
    }

    boolean start(boolean prime) {
        if (!gateAvailable(ORE_GATE) || !gateAvailable(FUEL_GATE)
                || !(level.getBlockEntity(at(EVAPORATOR)) instanceof EvaporatorCasingBlockEntity evaporator)) {
            return false;
        }
        var manager = RoomWorldManager.get(level);
        if (prime) {
            var loop = manager.steamLoopAt(at(EVAPORATOR));
            if (loop == null || loop.frozen() || evaporator.getFluidHandler(Direction.NORTH)
                    .fill(new FluidStack(Fluids.WATER, INITIAL_WATER_MB), FluidAction.EXECUTE) <= 0) {
                return false;
            }
        }
        setGate(ORE_GATE, false);
        setGate(FUEL_GATE, false);
        rescan();
        return true;
    }

    boolean stop(boolean stopFuel) {
        if (!gateAvailable(ORE_GATE) || (stopFuel && !gateAvailable(FUEL_GATE))) {
            return false;
        }
        setGate(ORE_GATE, true);
        if (stopFuel) {
            setGate(FUEL_GATE, true);
        }
        rescan();
        return true;
    }

    boolean seal(boolean sealed) {
        Block required = sealed ? Blocks.GLASS : Blocks.BRICKS;
        for (int x = 8; x <= 10; x++) {
            for (int z = 2; z <= 3; z++) {
                BlockPos roof = at(x, 3, z);
                if (!level.isLoaded(roof) || !level.getBlockState(roof).is(required)) {
                    return false;
                }
            }
        }
        for (int x = 8; x <= 10; x++) {
            for (int z = 2; z <= 3; z++) {
                put(x, 3, z, (sealed ? Blocks.BRICKS : Blocks.GLASS).defaultBlockState());
            }
        }
        rescan();
        return true;
    }

    private void rescan() {
        RoomWorldManager.get(level).forceRescan(List.of(at(1, 2, 3), at(9, 2, 3)));
    }
}
