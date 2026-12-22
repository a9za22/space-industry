package com.spaceindustry.neoforge.block.components;

import com.spaceindustry.core.steam.SteamWorkRegime;
import com.spaceindustry.neoforge.compat.create.SteamKineticAdapter;
import com.spaceindustry.neoforge.registry.ModBlockEntities;
import com.spaceindustry.neoforge.state.RoomWorldManager;
import com.spaceindustry.neoforge.state.SteamLoopRuntime;
import com.spaceindustry.neoforge.world.NeoForgeWorldView;
import com.simibubi.create.api.equipment.goggles.IHaveGoggleInformation;
import com.simibubi.create.content.kinetics.base.GeneratingKineticBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;

/**
 * Steam piston kinetic BE. Extends Create's {@code GeneratingKineticBlockEntity}
 * (a {@code KineticBlockEntity} subclass) so the dynamic source reports
 * {@code getGeneratedSpeed()} and {@code baseCap = SU_output / |RPM|} across
 * {@code NO_LOAD}, {@code NORMAL}, {@code OVERLOAD_STALL} and
 * {@code BACK_DRIVEN} regimes.
 */
public class SteamPistonBlockEntity extends GeneratingKineticBlockEntity
        implements IHaveGoggleInformation, ComponentLifecycle.Teardownable {
    private float lastAppliedSpeed = Float.NaN;
    private float lastAppliedCapacity = Float.NaN;
    private boolean tornDown;

    public SteamPistonBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    public SteamPistonBlockEntity(BlockPos pos, BlockState state) {
        this(ModBlockEntities.STEAM_PISTON.get(), pos, state);
    }

    @Override
    public void addBehaviours(List<com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour> behaviours) {
    }

    private SteamLoopRuntime.ActiveLoop activeLoop() {
        if (!(level instanceof ServerLevel server)) {
            return null;
        }
        return RoomWorldManager.get(server).steamLoops().loopAt(NeoForgeWorldView.toVoxelPos(worldPosition));
    }

    private boolean loopAvailable(SteamLoopRuntime.ActiveLoop loop) {
        return loop != null
                && !loop.frozen()
                && !loop.needsReloadVerification()
                && !isChunkUnloaded()
                && !isRemoved()
                && !tornDown;
    }

    @Override
    public float getGeneratedSpeed() {
        SteamLoopRuntime.ActiveLoop loop = activeLoop();
        if (!loopAvailable(loop)) {
            return 0.0f;
        }
        return SteamKineticAdapter.generatedSpeed(loop.regime(), loop.lastRpmTarget(), true);
    }

    @Override
    public float calculateAddedStressCapacity() {
        SteamLoopRuntime.ActiveLoop loop = activeLoop();
        if (!loopAvailable(loop)) {
            lastCapacityProvided = 0.0f;
            return 0.0f;
        }
        float cap = SteamKineticAdapter.baseCapacity(
                loop.regime(), loop.lastSuOutput(), loop.lastRpmTarget(), true);
        lastCapacityProvided = cap;
        return cap;
    }

    @Override
    public void tick() {
        super.tick();
        if (level != null && !level.isClientSide) {
            refreshKinetics();
        }
    }

    /**
     * Pushes the latest committed loop regime/RPM/SU onto the Create kinetic
     * network. Called every server tick and directly by tests.
     *
     * <p>This never writes {@code speed} directly: when the desired speed or
     * stress capacity differs from the last applied values it delegates to
     * Create's {@link GeneratingKineticBlockEntity#updateGeneratedRotation()},
     * which compares {@code getGeneratedSpeed()} with the tracked speed, runs
     * {@code applyNewSpeed()} (detach/setSpeed/setNetwork/attach through
     * {@code RotationPropagator}) on speed changes, and refreshes
     * {@code notifyStressCapacityChange}/{@code updateStress} plus
     * {@code onSpeedChanged}/{@code sendData} even when only the SU capacity
     * changed.</p>
     */
    public void refreshKinetics() {
        if (tornDown || level == null || level.isClientSide
                || isChunkUnloaded() || isRemoved()) {
            return;
        }
        float desiredSpeed = getGeneratedSpeed();
        float desiredCapacity = calculateAddedStressCapacity();
        boolean speedChanged = Float.compare(desiredSpeed, lastAppliedSpeed) != 0;
        boolean capacityChanged = Float.compare(desiredCapacity, lastAppliedCapacity) != 0;
        if (!speedChanged && !capacityChanged) {
            if (desiredSpeed <= 0.0f || hasNetwork()) {
                return;
            }
        }
        lastAppliedSpeed = desiredSpeed;
        lastAppliedCapacity = desiredCapacity;
        updateGeneratedRotation();
    }

    @Override
    public void onChunkUnloaded() {
        super.onChunkUnloaded();
        lastAppliedSpeed = 0.0f;
        lastAppliedCapacity = 0.0f;
        // Do NOT recalculate the Create KineticNetwork or call
        // updateGeneratedRotation() here: KineticNetwork.calculateCapacity()
        // calls level.getBlockEntity for every member, which re-enters chunk
        // loading while the server is unloading chunks (world shutdown hang).
        // getGeneratedSpeed()/calculateAddedStressCapacity() already report 0
        // through the isChunkUnloaded()/frozen-loop guards, and Create prunes
        // stale members on its next normal network update.
        speed = 0.0f;
    }

    @Override
    public void teardownOnce() {
        if (tornDown) {
            return;
        }
        tornDown = true;
        lastAppliedSpeed = 0.0f;
        lastAppliedCapacity = 0.0f;
        // tornDown makes getGeneratedSpeed() return 0, so updateGeneratedRotation
        // takes Create's normal old-speed -> 0 path (detachKinetics propagates
        // the missing source and zeros connected shafts, then the network is
        // cleared). Skip all network work while unloading/removing to avoid
        // re-entering chunk loading during shutdown.
        if (level != null && !level.isClientSide
                && !isChunkUnloaded() && !isRemoved()) {
            updateGeneratedRotation();
        } else {
            speed = 0.0f;
        }
    }

    @Override
    public boolean addToGoggleTooltip(List<Component> tooltip, boolean isPlayerSneaking) {
        SteamLoopRuntime.ActiveLoop loop = activeLoop();
        if (loop == null) {
            tooltip.add(Component.literal("往复热压活塞 · 未连接蒸汽回路"));
            return true;
        }
        SteamWorkRegime regime = loop.regime();
        tooltip.add(Component.literal(String.format("往复热压活塞 · 工况 %s · RPM %.2f · SU %.3f",
                regime, getGeneratedSpeed(), loop.lastSuOutput())));
        tooltip.add(Component.literal(String.format("基础容量 %.4f · P_high %.2f kPa · P_low %.2f kPa",
                calculateAddedStressCapacity(),
                loop.state().gaugePressureHighKpa(RoomWorldManager.get((ServerLevel) level).params().steamParams()),
                loop.state().gaugePressureLowKpa(RoomWorldManager.get((ServerLevel) level).params().steamParams()))));
        return true;
    }
}
