package com.spaceindustry.neoforge.block.components;

import com.spaceindustry.core.steam.SteamFluidPortController;
import com.spaceindustry.core.world.VoxelPos;
import com.spaceindustry.neoforge.network.ClientVisualSyncHandler;
import com.spaceindustry.neoforge.registry.ModBlockEntities;
import com.spaceindustry.neoforge.registry.ModBlocks;
import com.spaceindustry.neoforge.state.RoomWorldManager;
import com.spaceindustry.neoforge.state.SteamLoopRuntime;
import com.spaceindustry.neoforge.world.NeoForgeWorldView;
import com.simibubi.create.api.equipment.goggles.IHaveGoggleInformation;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;

import java.util.List;

/**
 * Evaporator casing BE: a thin fill-only {@link IFluidHandler} view delegating
 * directly to {@link SteamFluidPortController} on the loop-owned
 * {@code SteamLoopState} (zero duplicate BE tank NBT). Stale capability
 * references self-check topology generation and frozen state.
 */
public class EvaporatorCasingBlockEntity extends BlockEntity
        implements IHaveGoggleInformation, ComponentLifecycle.Teardownable {
    private boolean tornDown;

    public EvaporatorCasingBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.EVAPORATOR_CASING.get(), pos, state);
    }

    public IFluidHandler getFluidHandler(Direction side) {
        return new EvaporatorFluidView();
    }

    public void serverTick() {
        if (tornDown || level == null || level.isClientSide) {
            return;
        }
        double tempC = ComponentLifecycle.roomTempC(level, worldPosition);
        BlackbodyGlow.updateIfChanged(level, worldPosition, tempC);
    }

    @Override
    public void teardownOnce() {
        // One-shot teardown: rejects stale capability views and never drops or
        // mutates whole-loop M_water / M_cond from a single port.
        tornDown = true;
    }

    @Override
    public boolean addToGoggleTooltip(List<Component> tooltip, boolean isPlayerSneaking) {
        if (level != null && level.isClientSide) {
            return addSyncedGoggleTooltip(tooltip, isPlayerSneaking);
        }
        SteamLoopRuntime.ActiveLoop loop = liveLoop();
        double tempC = ComponentLifecycle.roomTempC(level, worldPosition);
        if (loop == null) {
            tooltip.add(Component.literal(String.format("蒸发壁 · T_hot %.2f°C · 未连接蒸汽回路", tempC)));
            return true;
        }
        int casings = evaporatorCount(loop);
        int capacityMb = SteamFluidPortController.waterTankCapacityMb(casings);
        int waterMb = SteamFluidPortController.availableMillibuckets(loop.state().waterMassKg());
        tooltip.add(Component.literal(String.format("蒸发壁 · T_hot %.2f°C · P_high %.2f kPa",
                tempC, loop.state().gaugePressureHighKpa(RoomWorldManager.get((ServerLevel) level).params().steamParams()))));
        tooltip.add(Component.literal("水位 " + waterMb + " / " + capacityMb + " mB"
                + (loop.state().waterMassKg() <= 0.0 && tempC > 100.0 ? " · 干烧警告!" : "")));
        return true;
    }

    /**
     * Client-side (or GameTest-invoked) goggle rendering from the synced loop
     * snapshot: T_hot, P_high, water level and dry-burn warning.
     */
    public boolean addSyncedGoggleTooltip(List<Component> tooltip, boolean isPlayerSneaking) {
        ClientVisualSyncHandler.LoopSnapshot snapshot = level == null ? null
                : ClientVisualSyncHandler.loopAtPort(level.dimension(), worldPosition);
        if (snapshot == null) {
            double tempC = ComponentLifecycle.roomTempC(level, worldPosition);
            tooltip.add(Component.literal(String.format("蒸发壁 · T_hot %.2f°C · 未连接蒸汽回路", tempC)));
            return true;
        }
        double tempC = snapshot.hotRoomTempC();
        boolean dryBurn = snapshot.dryBurn() || (snapshot.waterMb() <= 0 && tempC > 100.0);
        tooltip.add(Component.literal(String.format("蒸发壁 · T_hot %.2f°C · P_high %.2f kPa",
                tempC, snapshot.pHighKpa())));
        tooltip.add(Component.literal("水位 " + snapshot.waterMb() + " / " + snapshot.waterCapMb() + " mB"
                + (dryBurn ? " · 干烧警告!" : "")));
        return true;
    }

    private SteamLoopRuntime.ActiveLoop liveLoop() {
        if (!(level instanceof ServerLevel server)) {
            return null;
        }
        return RoomWorldManager.get(server).steamLoopAt(worldPosition);
    }

    private int evaporatorCount(SteamLoopRuntime.ActiveLoop loop) {
        int count = 0;
        if (level != null) {
            for (VoxelPos cell : loop.portCells()) {
                BlockPos pos = NeoForgeWorldView.toBlockPos(cell);
                if (level.isLoaded(pos) && level.getBlockState(pos).getBlock() instanceof EvaporatorCasingBlock) {
                    count++;
                }
            }
        }
        if (count <= 0) {
            count = Math.max(1, (int) Math.round(loop.plateArea()));
        }
        return count;
    }

    private final class EvaporatorFluidView implements IFluidHandler {
        private final String loopId;
        private final long expectedGeneration;
        private final BlockPos portPos;

        private EvaporatorFluidView() {
            SteamLoopRuntime.ActiveLoop loop = liveLoop();
            this.loopId = loop != null ? loop.loopId() : null;
            this.expectedGeneration = loop != null ? loop.state().generation() : -1L;
            this.portPos = worldPosition;
        }

        private SteamLoopRuntime.ActiveLoop resolve() {
            if (tornDown || isRemoved() || loopId == null) {
                return null;
            }
            if (!(level instanceof ServerLevel server)) {
                return null;
            }
            if (server.getBlockEntity(portPos) != EvaporatorCasingBlockEntity.this) {
                return null;
            }
            RoomWorldManager mgr = RoomWorldManager.get(server);
            SteamLoopRuntime.ActiveLoop loop = mgr.steamLoops().loop(loopId);
            if (loop == null) {
                return null;
            }
            if (loop.state().generation() != expectedGeneration) {
                return null;
            }
            if (loop.frozen() || loop.needsReloadVerification()) {
                return null;
            }
            return loop;
        }

        @Override
        public int getTanks() {
            return 1;
        }

        @Override
        public FluidStack getFluidInTank(int tank) {
            SteamLoopRuntime.ActiveLoop loop = resolve();
            if (loop == null || tank != 0) {
                return FluidStack.EMPTY;
            }
            int amount = SteamFluidPortController.availableMillibuckets(loop.state().waterMassKg());
            return amount > 0 ? new FluidStack(Fluids.WATER, amount) : FluidStack.EMPTY;
        }

        @Override
        public int getTankCapacity(int tank) {
            if (tank != 0) {
                return 0;
            }
            if (!(level instanceof ServerLevel server)) {
                return 0;
            }
            SteamLoopRuntime.ActiveLoop loop = server.getBlockEntity(portPos) == EvaporatorCasingBlockEntity.this
                    ? RoomWorldManager.get(server).steamLoops().loopAt(NeoForgeWorldView.toVoxelPos(portPos))
                    : null;
            if (loop == null) {
                return 0;
            }
            return SteamFluidPortController.waterTankCapacityMb(evaporatorCount(loop));
        }

        @Override
        public boolean isFluidValid(int tank, FluidStack stack) {
            return tank == 0 && !stack.isEmpty() && stack.is(Fluids.WATER);
        }

        @Override
        public int fill(FluidStack resource, FluidAction action) {
            if (resource == null || resource.isEmpty() || !resource.is(Fluids.WATER)) {
                return 0;
            }
            SteamLoopRuntime.ActiveLoop loop = resolve();
            if (loop == null || !(level instanceof ServerLevel server)) {
                return 0;
            }
            RoomWorldManager mgr = RoomWorldManager.get(server);
            int casings = evaporatorCount(loop);
            int headroomMb = SteamFluidPortController.waterHeadroomMb(loop.state(), casings);
            if (headroomMb <= 0) {
                return 0;
            }
            int request = Math.min(resource.getAmount(), headroomMb);
            if (request <= 0) {
                return 0;
            }
            return mgr.steamLoops().fluidPortController().fill(
                    loop.state(), expectedGeneration, loop.frozen(), request, headroomMb, action.execute());
        }

        @Override
        public FluidStack drain(FluidStack resource, FluidAction action) {
            return FluidStack.EMPTY;
        }

        @Override
        public FluidStack drain(int maxDrain, FluidAction action) {
            return FluidStack.EMPTY;
        }
    }
}
