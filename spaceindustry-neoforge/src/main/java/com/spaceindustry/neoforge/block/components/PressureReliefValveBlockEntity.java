package com.spaceindustry.neoforge.block.components;

import com.spaceindustry.core.config.SimParams;
import com.spaceindustry.neoforge.network.ClientVisualSyncHandler;
import com.spaceindustry.neoforge.registry.ModBlockEntities;
import com.spaceindustry.neoforge.state.RoomWorldManager;
import com.spaceindustry.neoforge.state.SteamLoopRuntime;
import com.spaceindustry.neoforge.world.NeoForgeWorldView;
import com.simibubi.create.api.equipment.goggles.IHaveGoggleInformation;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;

public class PressureReliefValveBlockEntity extends BlockEntity
        implements IHaveGoggleInformation, ComponentLifecycle.Teardownable {
    public static final double SETPOINT_STEP_KPA = 50.0;
    public static final double MIN_SETPOINT_KPA = 10.0;

    private double setpointKpa = SimParams.defaults().steamParams().pReliefDefaultKpa();
    private boolean tornDown;

    public PressureReliefValveBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.PRESSURE_RELIEF_VALVE.get(), pos, state);
    }

    public double setpointKpa() {
        return setpointKpa;
    }

    /**
     * Sanitizes persisted NBT setpoints to a finite value inside
     * {@code [MIN_SETPOINT_KPA, pMaxKpa]}; non-finite garbage falls back to the
     * default relief setpoint so a corrupted save cannot tick-throw.
     */
    public static double sanitizeSetpointKpa(double raw) {
        var steamParams = SimParams.defaults().steamParams();
        if (!Double.isFinite(raw)) {
            return steamParams.pReliefDefaultKpa();
        }
        return Math.max(MIN_SETPOINT_KPA, Math.min(steamParams.pMaxKpa(), raw));
    }

    public double adjustSetpoint(boolean decrease) {
        double max = SimParams.defaults().steamParams().pMaxKpa();
        double next = setpointKpa + (decrease ? -SETPOINT_STEP_KPA : SETPOINT_STEP_KPA);
        setpointKpa = Math.max(MIN_SETPOINT_KPA, Math.min(max, next));
        syncSetpoint();
        setChanged();
        syncToClients();
        return setpointKpa;
    }

    private void syncToClients() {
        if (level instanceof ServerLevel server) {
            server.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(),
                    net.minecraft.world.level.block.Block.UPDATE_CLIENTS);
        }
    }

    /** Pushes the local setpoint into the owning steam loop when present. */
    public void syncSetpoint() {
        SteamLoopRuntime.ActiveLoop loop = activeLoop();
        if (loop != null) {
            loop.setReliefSetpointKpa(setpointKpa);
        }
    }

    public void serverTick() {
        if (tornDown || level == null || level.isClientSide) {
            return;
        }
        syncSetpoint();
    }

    private SteamLoopRuntime.ActiveLoop activeLoop() {
        if (!(level instanceof ServerLevel server)) {
            return null;
        }
        return RoomWorldManager.get(server).steamLoops().loopAt(NeoForgeWorldView.toVoxelPos(worldPosition));
    }

    @Override
    public void teardownOnce() {
        tornDown = true;
    }

    @Override
    public boolean addToGoggleTooltip(List<Component> tooltip, boolean isPlayerSneaking) {
        if (level != null && level.isClientSide) {
            return addSyncedGoggleTooltip(tooltip, isPlayerSneaking);
        }
        SteamLoopRuntime.ActiveLoop loop = activeLoop();
        String pressure = loop == null ? "n/a"
                : String.format("%.2f kPa", loop.state().gaugePressureHighKpa(
                        RoomWorldManager.get((ServerLevel) level).params().steamParams()));
        boolean relieving = false;
        if (loop != null) {
            var sample = RoomWorldManager.get((ServerLevel) level).visualLoopSample(loop.loopId());
            relieving = sample != null && sample.reliefActive();
        }
        tooltip.add(Component.literal(String.format("泄压哨阀 · 设定 %.0f kPa · P_high %s%s",
                setpointKpa, pressure, relieving ? " · 泄压中!" : "")));
        return true;
    }

    /**
     * Client-side (or GameTest-invoked) goggle rendering: setpoint from the
     * synced BE NBT, P_high and relief flag from the synced loop snapshot.
     */
    public boolean addSyncedGoggleTooltip(List<Component> tooltip, boolean isPlayerSneaking) {
        ClientVisualSyncHandler.LoopSnapshot snapshot = level == null ? null
                : ClientVisualSyncHandler.loopAtPort(level.dimension(), worldPosition);
        String pressure = snapshot == null ? "n/a" : String.format("%.2f kPa", snapshot.pHighKpa());
        boolean relieving = snapshot != null && snapshot.reliefActive();
        tooltip.add(Component.literal(String.format("泄压哨阀 · 设定 %.0f kPa · P_high %s%s",
                setpointKpa, pressure, relieving ? " · 泄压中!" : "")));
        return true;
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return saveWithoutMetadata(registries);
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putDouble("SetpointKpa", setpointKpa);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.contains("SetpointKpa")) {
            setpointKpa = sanitizeSetpointKpa(tag.getDouble("SetpointKpa"));
        }
    }
}
