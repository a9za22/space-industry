package com.spaceindustry.neoforge.block.components;

import com.spaceindustry.core.steam.SteamWorkRegime;
import com.spaceindustry.neoforge.compat.create.SteamKineticAdapter;
import com.spaceindustry.neoforge.network.ClientVisualSyncHandler;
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
    private static final int SPEED_UPDATE_TICKS = 12;
    private float lastAppliedSpeed = Float.NaN;
    private float lastAppliedCapacity = Float.NaN;
    private long lastSpeedUpdateTick;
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

    private ClientVisualSyncHandler.LoopSnapshot clientLoopSnapshot() {
        if (level == null || !level.isClientSide) {
            return null;
        }
        return ClientVisualSyncHandler.loopAtPort(level.dimension(), worldPosition);
    }

    private static SteamWorkRegime parseRegime(String name) {
        try {
            return SteamWorkRegime.valueOf(name == null ? "" : name);
        } catch (RuntimeException e) {
            return SteamWorkRegime.NORMAL;
        }
    }

    @Override
    public float getGeneratedSpeed() {
        if (level != null && level.isClientSide) {
            ClientVisualSyncHandler.LoopSnapshot snapshot = clientLoopSnapshot();
            if (snapshot == null || snapshot.frozen()) {
                return 0.0f;
            }
            return SteamKineticAdapter.generatedSpeed(
                    parseRegime(snapshot.regime()), snapshot.rpm(), true);
        }
        SteamLoopRuntime.ActiveLoop loop = activeLoop();
        if (!loopAvailable(loop)) {
            return 0.0f;
        }
        return SteamKineticAdapter.generatedSpeed(loop.regime(), loop.lastRpmTarget(), true);
    }

    @Override
    public float calculateAddedStressCapacity() {
        if (level != null && level.isClientSide) {
            ClientVisualSyncHandler.LoopSnapshot snapshot = clientLoopSnapshot();
            float cap = (snapshot == null || snapshot.frozen())
                    ? 0.0f : (float) snapshot.baseCapacity();
            lastCapacityProvided = cap;
            return cap;
        }
        SteamLoopRuntime.ActiveLoop loop = activeLoop();
        if (!loopAvailable(loop)) {
            lastCapacityProvided = 0.0f;
            return 0.0f;
        }
        float targetSpeed = getGeneratedSpeed();
        float speed = targetSpeed > 0.0f && lastAppliedSpeed > 0.0f ? lastAppliedSpeed : targetSpeed;
        float cap = SteamKineticAdapter.baseCapacity(loop.regime(), loop.lastSuOutput(), speed, true);
        lastCapacityProvided = cap;
        return cap;
    }

    private boolean canRefreshKinetics() {
        return level != null && !level.isClientSide && !tornDown && !isChunkUnloaded() && !isRemoved();
    }

    private boolean needsSourceStop(float target) {
        // An overstressed network has zero effective speed but still has a drive.
        return target == 0.0f && !hasSource() && getTheoreticalSpeed() != 0.0f;
    }

    @Override
    public void tick() {
        // Create's periodic validation can zero only the generator's local speed.
        // Propagate a real stop while Create can still see the old speed, otherwise
        // the next start can collide with the previous speed on downstream shafts.
        boolean stopping = canRefreshKinetics() && needsSourceStop(getGeneratedSpeed());
        if (stopping) {
            lastSpeedUpdateTick = level.getGameTime();
            refreshKinetics();
        }
        super.tick();
        if (!stopping && canRefreshKinetics()) {
            float target = getGeneratedSpeed();
            long now = level.getGameTime();
            if (target > 0.0f && lastAppliedSpeed > 0.0f && target != lastAppliedSpeed
                    && now - lastSpeedUpdateTick < SPEED_UPDATE_TICKS && hasNetwork()) {
                // Reattaching every thermal step trips Create's flicker guard on connected shafts.
                // Keep the currently applied RPM until the next update, while recomputing SU.
                float capacity = calculateAddedStressCapacity();
                if (Float.compare(capacity, lastAppliedCapacity) != 0) {
                    lastAppliedCapacity = capacity;
                    notifyStressCapacityChange(capacity);
                    sendData();
                }
            } else {
                if (Float.compare(target, lastAppliedSpeed) != 0) {
                    lastSpeedUpdateTick = now;
                }
                refreshKinetics();
            }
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
        if (!canRefreshKinetics()) {
            return;
        }
        float desiredSpeed = getGeneratedSpeed();
        boolean speedChanged = Float.compare(desiredSpeed, lastAppliedSpeed) != 0
                || needsSourceStop(desiredSpeed);
        lastAppliedSpeed = desiredSpeed;
        float desiredCapacity = calculateAddedStressCapacity();
        boolean capacityChanged = Float.compare(desiredCapacity, lastAppliedCapacity) != 0;
        if (!speedChanged && !capacityChanged) {
            if (desiredSpeed <= 0.0f || hasNetwork()) {
                return;
            }
        }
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
        if (level != null && level.isClientSide) {
            return addSyncedGoggleTooltip(tooltip, isPlayerSneaking);
        }
        SteamLoopRuntime.ActiveLoop loop = activeLoop();
        if (loop == null) {
            tooltip.add(Component.literal("往复热压活塞 · 未连接蒸汽回路"));
            return true;
        }
        SteamWorkRegime regime = loop.regime();
        var sample = RoomWorldManager.get((ServerLevel) level).visualLoopSample(loop.loopId());
        String warnings = sample == null ? "" : warningSuffix(
                sample.dryBurn(), sample.surging(), sample.reliefActive(), sample.heatStress());
        tooltip.add(Component.literal(String.format("往复热压活塞 · 工况 %s · RPM %.2f · SU %.3f%s",
                regime, getGeneratedSpeed(), loop.lastSuOutput(), warnings)));
        tooltip.add(Component.literal(String.format("基础容量 %.4f · P_high %.2f kPa · P_low %.2f kPa%s",
                calculateAddedStressCapacity(),
                loop.state().gaugePressureHighKpa(RoomWorldManager.get((ServerLevel) level).params().steamParams()),
                loop.state().gaugePressureLowKpa(RoomWorldManager.get((ServerLevel) level).params().steamParams()),
                sample != null && sample.frozen() ? " · 冻结" : "")));
        // Create's own generator stats use a client-only font lookup in
        // LangBuilder.forGoggles; mirror the same stress figure safely on the
        // server path while the client path calls super below.
        appendCreateGeneratorStats(tooltip, calculateAddedStressCapacity(), getGeneratedSpeed());
        return true;
    }

    /**
     * Client-side (or GameTest-invoked) goggle rendering from the synced loop
     * snapshot plus Create's generator stats via {@code super.addToGoggleTooltip}.
     */
    public boolean addSyncedGoggleTooltip(List<Component> tooltip, boolean isPlayerSneaking) {
        ClientVisualSyncHandler.LoopSnapshot snapshot = level == null ? null
                : ClientVisualSyncHandler.loopAtPort(level.dimension(), worldPosition);
        if (snapshot == null) {
            tooltip.add(Component.literal("往复热压活塞 · 未连接蒸汽回路"));
            if (level != null && level.isClientSide) {
                super.addToGoggleTooltip(tooltip, isPlayerSneaking);
            }
            return true;
        }
        String warnings = warningSuffix(
                snapshot.dryBurn(), snapshot.surging(), snapshot.reliefActive(), snapshot.heatStress());
        tooltip.add(Component.literal(String.format("往复热压活塞 · 工况 %s · RPM %.2f · SU %.3f%s",
                snapshot.regime(), snapshot.rpm(), snapshot.suOutput(), warnings)));
        tooltip.add(Component.literal(String.format("基础容量 %.4f · P_high %.2f kPa · P_low %.2f kPa%s",
                snapshot.baseCapacity(), snapshot.pHighKpa(), snapshot.pLowKpa(),
                snapshot.frozen() ? " · 冻结" : "")));
        if (level != null && level.isClientSide) {
            // Real client goggle overlay: keep Create's generator/stress stats.
            super.addToGoggleTooltip(tooltip, isPlayerSneaking);
        } else {
            // Dedicated-server / GameTest invocation: same figures without
            // touching Create's client-only LangBuilder formatting.
            appendCreateGeneratorStats(tooltip, (float) snapshot.baseCapacity(), (float) snapshot.rpm());
        }
        return true;
    }

    private static void appendCreateGeneratorStats(
            List<Component> tooltip, float baseCapacity, float theoreticalSpeed) {
        if (Math.abs(baseCapacity) <= 1e-9f) {
            return;
        }
        float stress = baseCapacity * Math.abs(theoreticalSpeed);
        tooltip.add(Component.literal(String.format(
                "Create 发电机应力输出 %.3f SU (容量 %.4f × |RPM| %.2f)",
                stress, baseCapacity, Math.abs(theoreticalSpeed))));
    }

    private static String warningSuffix(
            boolean dryBurn, boolean surging, boolean reliefActive, boolean heatStress) {
        StringBuilder sb = new StringBuilder();
        if (dryBurn) {
            sb.append(" · 警告: 干烧");
        }
        if (surging) {
            sb.append(" · 警告: 喘振");
        }
        if (reliefActive) {
            sb.append(" · 警告: 泄压");
        }
        if (heatStress) {
            sb.append(" · 警告: 热应激");
        }
        return sb.toString();
    }
}
