package com.spaceindustry.neoforge.block.components;

import com.spaceindustry.core.steam.SteamFluidPortController;
import com.spaceindustry.neoforge.network.ClientVisualSyncHandler;
import com.spaceindustry.neoforge.registry.ModBlockEntities;
import com.spaceindustry.neoforge.state.RoomWorldManager;
import com.spaceindustry.neoforge.state.SteamLoopRuntime;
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
 * Condenser bank BE: a thin drain-only {@link IFluidHandler} view delegating
 * directly to {@link SteamFluidPortController} on the loop-owned
 * {@code SteamLoopState} (zero duplicate BE tank NBT). Stale capability
 * references self-check topology generation and frozen state.
 */
public class CondenserBankBlockEntity extends BlockEntity
        implements IHaveGoggleInformation, ComponentLifecycle.Teardownable {
    private boolean tornDown;

    public CondenserBankBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.CONDENSER_BANK.get(), pos, state);
    }

    public IFluidHandler getFluidHandler(Direction side) {
        return new CondenserFluidView();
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
        if (loop == null) {
            tooltip.add(Component.literal("冷凝管排 · 未连接蒸汽回路"));
            return true;
        }
        double condCapKg = condenserCapacityKg(loop);
        tooltip.add(Component.literal(String.format("冷凝管排 · P_low %.2f kPa · 凝水 %.3f / %.3f kg",
                loop.state().gaugePressureLowKpa(RoomWorldManager.get((ServerLevel) level).params().steamParams()),
                loop.state().condensateMassKg(), condCapKg)));
        return true;
    }

    /**
     * Client-side (or GameTest-invoked) goggle rendering from the synced loop
     * snapshot: P_low and condensate level/capacity.
     */
    public boolean addSyncedGoggleTooltip(List<Component> tooltip, boolean isPlayerSneaking) {
        ClientVisualSyncHandler.LoopSnapshot snapshot = level == null ? null
                : ClientVisualSyncHandler.loopAtPort(level.dimension(), worldPosition);
        if (snapshot == null) {
            tooltip.add(Component.literal("冷凝管排 · 未连接蒸汽回路"));
            return true;
        }
        tooltip.add(Component.literal(String.format("冷凝管排 · P_low %.2f kPa · 凝水 %.3f / %.3f kg",
                snapshot.pLowKpa(), snapshot.condKg(), snapshot.condCapKg())));
        return true;
    }

    private double condenserCapacityKg(SteamLoopRuntime.ActiveLoop loop) {
        if (level instanceof ServerLevel server) {
            return loop.condenserPipes() * RoomWorldManager.get(server).params().steamParams().condCapKgPerPipe();
        }
        return 0.0;
    }

    private SteamLoopRuntime.ActiveLoop liveLoop() {
        if (!(level instanceof ServerLevel server)) {
            return null;
        }
        return RoomWorldManager.get(server).steamLoopAt(worldPosition);
    }

    private final class CondenserFluidView implements IFluidHandler {
        private final String loopId;
        private final long expectedGeneration;
        private final BlockPos portPos;

        private CondenserFluidView() {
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
            if (server.getBlockEntity(portPos) != CondenserBankBlockEntity.this) {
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
            int amount = SteamFluidPortController.availableMillibuckets(loop.state().condensateMassKg());
            return amount > 0 ? new FluidStack(Fluids.WATER, amount) : FluidStack.EMPTY;
        }

        @Override
        public int getTankCapacity(int tank) {
            if (tank != 0 || !(level instanceof ServerLevel server)) {
                return 0;
            }
            SteamLoopRuntime.ActiveLoop loop = server.getBlockEntity(portPos) == CondenserBankBlockEntity.this
                    ? RoomWorldManager.get(server).steamLoops().loopAt(com.spaceindustry.neoforge.world.NeoForgeWorldView.toVoxelPos(portPos))
                    : null;
            if (loop == null) {
                return 0;
            }
            double capKg = loop.condenserPipes() * RoomWorldManager.get(server).params().steamParams().condCapKgPerPipe();
            return (int) Math.round(capKg * SteamFluidPortController.MILLIBUCKETS_PER_KILOGRAM);
        }

        @Override
        public boolean isFluidValid(int tank, FluidStack stack) {
            return false;
        }

        @Override
        public int fill(FluidStack resource, FluidAction action) {
            return 0;
        }

        @Override
        public FluidStack drain(FluidStack resource, FluidAction action) {
            if (resource == null || resource.isEmpty() || !resource.is(Fluids.WATER)) {
                return FluidStack.EMPTY;
            }
            return drainAmount(resource.getAmount(), action);
        }

        @Override
        public FluidStack drain(int maxDrain, FluidAction action) {
            if (maxDrain <= 0) {
                return FluidStack.EMPTY;
            }
            return drainAmount(maxDrain, action);
        }

        private FluidStack drainAmount(int maxDrainMb, FluidAction action) {
            SteamLoopRuntime.ActiveLoop loop = resolve();
            if (loop == null || maxDrainMb <= 0) {
                return FluidStack.EMPTY;
            }
            ServerLevel server = (ServerLevel) level;
            RoomWorldManager mgr = RoomWorldManager.get(server);
            int available = SteamFluidPortController.availableMillibuckets(loop.state().condensateMassKg());
            if (available <= 0) {
                return FluidStack.EMPTY;
            }
            int request = Math.min(maxDrainMb, available);
            int drained = mgr.steamLoops().fluidPortController().drain(
                    loop.state(), expectedGeneration, loop.frozen(), request, action.execute());
            return drained > 0 ? new FluidStack(Fluids.WATER, drained) : FluidStack.EMPTY;
        }
    }
}
