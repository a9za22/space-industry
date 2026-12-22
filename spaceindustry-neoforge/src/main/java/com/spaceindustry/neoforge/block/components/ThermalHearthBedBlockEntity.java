package com.spaceindustry.neoforge.block.components;

import com.spaceindustry.core.config.SimParams;
import com.spaceindustry.core.math.PiecewiseLinearCurve;
import com.spaceindustry.neoforge.registry.ModBlockEntities;
import com.spaceindustry.neoforge.registry.ModItems;
import com.spaceindustry.neoforge.state.RoomWorldManager;
import com.simibubi.create.api.equipment.goggles.IHaveGoggleInformation;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.items.IItemHandler;

import java.util.ArrayList;
import java.util.List;

/**
 * Open, GUI-free 3D thermal processing surface ({@code thermal_hearth_bed}).
 *
 * <p><strong>Recipes / batch sizes (documented in the goggle tooltip too):</strong></p>
 * <ul>
 *   <li><strong>Smelting</strong>: {@code 1 RAW_IRON -> 1 IRON_INGOT}. The ramp is
 *       {@code 62..70 C (0.0 -> 1.0)}, full {@code 1.0x} across {@code 70..145 C},
 *       dropping to {@code 0} at {@code >= 150 C} (scorch on, pause) with recovery at
 *       {@code <= 140 C}. Power draw is {@link SimParams#smelterPowerU()} and the
 *       per-item duration is {@link SimParams#smelterBaseSeconds()} divided by
 *       {@link SimParams#smelterInputPerBatch()} (default 10 s at 60 U/s = 600 U per
 *       raw iron, matching the legacy per-ore heat load).</li>
 *   <li><strong>Drying</strong>: {@code params.dryerInputPerBatch()} (4) {@code WHEAT ->}
 *       {@code params.dryerOutputPerBatch()} (1) {@code BIOMASS_BRIQUETTE}. Rate uses
 *       {@link SimParams#dryerCurve()} (positive across 38..62 C), power draws
 *       {@link SimParams#dryerPowerU()} for {@link SimParams#dryerBaseSeconds()} per
 *       batch; scorches at {@code >= params.dryerScorchOnC()} (68 C) and recovers at
 *       {@code <= params.dryerScorchOffC()} (62 C).</li>
 * </ul>
 *
 * <p>Heat absorption is proposed to {@link RoomWorldManager} before the coupled
 * thermal-steam solver step and committed only when the solver commits, so a failed
 * solver step never advances progress, consumes input, or produces output.</p>
 */
public class ThermalHearthBedBlockEntity extends BlockEntity
        implements IHaveGoggleInformation, ComponentLifecycle.Teardownable {
    public static final int SLOT_INPUT = 0;
    public static final int SLOT_OUTPUT = 1;
    public static final int SLOT_COUNT = 2;
    public static final int MAX_STACK = 64;

    public static final double SMELT_RAMP_START_C = 62.0;
    public static final double SMELT_FULL_START_C = 70.0;
    public static final double SMELT_FULL_END_C = 145.0;
    public static final double SMELT_SCORCH_ON_C = 150.0;
    public static final double SMELT_SCORCH_OFF_C = 140.0;
    public static final double DRY_FLOOR_C = 35.0;
    public static final int SMELT_INPUT_PER_BATCH = 1;
    public static final int SMELT_OUTPUT_PER_BATCH = 1;

    public static final PiecewiseLinearCurve SMELT_CURVE = new PiecewiseLinearCurve(
            new double[]{SMELT_RAMP_START_C, SMELT_FULL_START_C, SMELT_FULL_END_C, SMELT_SCORCH_ON_C},
            new double[]{0.0, 1.0, 1.0, 0.0});

    public enum ProcessMode {
        NONE,
        SMELT,
        DRY
    }

    private ItemStack inputStack = ItemStack.EMPTY;
    private ItemStack outputStack = ItemStack.EMPTY;
    private boolean locked;
    private ProcessMode lockedMode = ProcessMode.NONE;
    private int lockedInputCount;
    private double progress;
    private boolean scorched;
    private double lastTempC = SimParams.defaults().ambientTempC();
    private boolean lastRoomHeatStress;
    private ProcessMode processMode = ProcessMode.NONE;
    private boolean tornDown;
    private List<ItemStack> pendingDrops = List.of();
    private int clientSyncCooldown;
    private int lastSyncedDiscreteSignature = Integer.MIN_VALUE;
    private int lastSyncedFullSignature = Integer.MIN_VALUE;
    private final IItemHandler itemHandler = new HearthItemHandler();

    public ThermalHearthBedBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.THERMAL_HEARTH_BED.get(), pos, state);
    }

    // ------------------------------------------------------------------
    // Recipe helpers (shared with RoomWorldManager / renderer / tests)
    // ------------------------------------------------------------------

    public static boolean isValidInput(ItemStack stack) {
        return stack != null && !stack.isEmpty()
                && (stack.is(Items.RAW_IRON) || stack.is(Items.WHEAT));
    }

    public static ProcessMode modeForInput(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return ProcessMode.NONE;
        }
        if (stack.is(Items.RAW_IRON)) {
            return ProcessMode.SMELT;
        }
        if (stack.is(Items.WHEAT)) {
            return ProcessMode.DRY;
        }
        return ProcessMode.NONE;
    }

    private static ProcessMode modeForOutput(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return ProcessMode.NONE;
        }
        if (stack.is(Items.IRON_INGOT)) {
            return ProcessMode.SMELT;
        }
        if (stack.is(ModItems.BIOMASS_BRIQUETTE.get())) {
            return ProcessMode.DRY;
        }
        return ProcessMode.NONE;
    }

    public static Item outputItem(ProcessMode mode) {
        return switch (mode) {
            case SMELT -> Items.IRON_INGOT;
            case DRY -> ModItems.BIOMASS_BRIQUETTE.get();
            case NONE -> Items.AIR;
        };
    }

    public static double powerU(SimParams params, ProcessMode mode) {
        return switch (mode) {
            case SMELT -> params.smelterPowerU();
            case DRY -> params.dryerPowerU();
            case NONE -> 0.0;
        };
    }

    public static double durationSeconds(SimParams params, ProcessMode mode) {
        return switch (mode) {
            case SMELT -> params.smelterBaseSeconds() / Math.max(1, params.smelterInputPerBatch());
            case DRY -> params.dryerBaseSeconds();
            case NONE -> 0.0;
        };
    }

    public static int inputPerBatch(SimParams params, ProcessMode mode) {
        return switch (mode) {
            case SMELT -> SMELT_INPUT_PER_BATCH;
            case DRY -> params.dryerInputPerBatch();
            case NONE -> 0;
        };
    }

    public static int outputPerBatch(SimParams params, ProcessMode mode) {
        return switch (mode) {
            case SMELT -> SMELT_OUTPUT_PER_BATCH;
            case DRY -> params.dryerOutputPerBatch();
            case NONE -> 0;
        };
    }

    public static double processFloorTempC(SimParams params, ProcessMode mode) {
        return switch (mode) {
            case SMELT -> SMELT_RAMP_START_C;
            case DRY -> DRY_FLOOR_C;
            case NONE -> Double.NaN;
        };
    }

    public static double scorchOnTempC(SimParams params, ProcessMode mode) {
        return switch (mode) {
            case SMELT -> SMELT_SCORCH_ON_C;
            case DRY -> params.dryerScorchOnC();
            case NONE -> Double.POSITIVE_INFINITY;
        };
    }

    public static double scorchOffTempC(SimParams params, ProcessMode mode) {
        return switch (mode) {
            case SMELT -> SMELT_SCORCH_OFF_C;
            case DRY -> params.dryerScorchOffC();
            case NONE -> Double.NEGATIVE_INFINITY;
        };
    }

    public static PiecewiseLinearCurve curve(SimParams params, ProcessMode mode) {
        return switch (mode) {
            case SMELT -> SMELT_CURVE;
            case DRY -> params.dryerCurve();
            case NONE -> null;
        };
    }

    // ------------------------------------------------------------------
    // Solver-facing thermal process API
    // ------------------------------------------------------------------

    /**
     * Mode that would process in the current state: an already locked batch keeps
     * its mode; otherwise the input slot item type determines the mode.
     */
    public ProcessMode activeProcessMode() {
        if (tornDown) {
            return ProcessMode.NONE;
        }
        if (locked) {
            return lockedMode;
        }
        return modeForInput(inputStack);
    }

    public double activePowerU(SimParams params) {
        return powerU(params, activeProcessMode());
    }

    public double activeProcessFloorTempC(SimParams params) {
        return processFloorTempC(params, activeProcessMode());
    }

    private boolean canAcceptOutput(Item item, int count) {
        if (count <= 0) {
            return true;
        }
        if (outputStack.isEmpty()) {
            return count <= MAX_STACK;
        }
        return outputStack.is(item) && outputStack.getCount() + count <= MAX_STACK;
    }

    private boolean hasProcessableMaterial(SimParams params, ProcessMode mode) {
        if (mode == ProcessMode.NONE) {
            return false;
        }
        int outCount = outputPerBatch(params, mode);
        Item outItem = outputItem(mode);
        if (!canAcceptOutput(outItem, outCount)) {
            return false;
        }
        if (locked) {
            return lockedMode == mode;
        }
        return modeForInput(inputStack) == mode && inputStack.getCount() >= inputPerBatch(params, mode);
    }

    private boolean isPausedForScorch(double tempC, ProcessMode mode, SimParams params) {
        if (mode == ProcessMode.NONE) {
            return false;
        }
        if (scorched) {
            return tempC > scorchOffTempC(params, mode);
        }
        return tempC >= scorchOnTempC(params, mode);
    }

    /**
     * Heat absorption proposed for one thermal step, in thermal units {@code U}
     * over {@code dt}. Returns 0 when idle, paused/scorched, below the curve
     * floor, over the scorch threshold, or when the output slot cannot accept
     * the finished batch. The proposal is capped at the remaining energy needed
     * to finish the current batch so an accepted packet cannot overshoot.
     */
    public double proposeHeatAbsorptionU(SimParams params, double roomTempC, double dt) {
        if (tornDown || !(dt > 0.0) || !Double.isFinite(dt) || !Double.isFinite(roomTempC)) {
            return 0.0;
        }
        ProcessMode mode = activeProcessMode();
        if (mode == ProcessMode.NONE || !hasProcessableMaterial(params, mode)) {
            return 0.0;
        }
        if (isPausedForScorch(roomTempC, mode, params)) {
            return 0.0;
        }
        PiecewiseLinearCurve curve = curve(params, mode);
        if (curve == null) {
            return 0.0;
        }
        double rate = curve.sample(roomTempC);
        if (!(rate > 0.0) || !Double.isFinite(rate)) {
            return 0.0;
        }
        double power = powerU(params, mode);
        double duration = durationSeconds(params, mode);
        if (!(power > 0.0) || !(duration > 0.0)) {
            return 0.0;
        }
        double remainingFraction = locked ? Math.max(0.0, 1.0 - progress) : 1.0;
        if (!(remainingFraction > 0.0)) {
            return 0.0;
        }
        double maxEnergy = remainingFraction * power * duration;
        double stepEnergy = power * rate * dt;
        return Math.min(stepEnergy, maxEnergy);
    }

    /**
     * Commits one accepted processing slice after the coupled solver committed.
     *
     * @param acceptedDt full-power-equivalent seconds of accepted heat
     *                   ({@code acceptedHeatU / powerU}); progress advances by
     *                   {@code acceptedDt / durationSeconds(mode)} so accepted
     *                   heat always matches progress exactly
     * @param tempC      committed room temperature used for scorch state
     * @param roomHeatStress whether the room is in heat-stress (>=150 C)
     */
    public void commitProcessedStep(SimParams params, double acceptedDt, double tempC, boolean roomHeatStress) {
        if (tornDown || (level != null && level.isClientSide)) {
            return;
        }
        boolean changed = false;
        if (Double.isFinite(tempC) && Double.compare(lastTempC, tempC) != 0) {
            lastTempC = tempC;
            changed = true;
        }
        if (lastRoomHeatStress != roomHeatStress) {
            lastRoomHeatStress = roomHeatStress;
            changed = true;
        }
        ProcessMode mode = activeProcessMode();
        boolean hasMaterial = mode != ProcessMode.NONE && hasProcessableMaterial(params, mode);
        if (!hasMaterial) {
            if (scorched) {
                scorched = false;
                changed = true;
            }
            refreshProcessMode();
            if (changed) {
                setChanged();
            }
            return;
        }
        if (isPausedForScorch(tempC, mode, params)) {
            if (!scorched) {
                scorched = true;
                changed = true;
            }
            if (changed) {
                setChanged();
            }
            return;
        }
        if (scorched) {
            // isPausedForScorch() is false while scorched only at/below recovery threshold.
            scorched = false;
            changed = true;
        }
        if (!(acceptedDt > 0.0) || !Double.isFinite(acceptedDt)) {
            if (changed) {
                setChanged();
            }
            return;
        }
        if (!locked) {
            int batchIn = inputPerBatch(params, mode);
            if (modeForInput(inputStack) != mode || inputStack.getCount() < batchIn
                    || !canAcceptOutput(outputItem(mode), outputPerBatch(params, mode))) {
                if (changed) {
                    setChanged();
                }
                return;
            }
            inputStack.shrink(batchIn);
            if (inputStack.isEmpty()) {
                inputStack = ItemStack.EMPTY;
            }
            locked = true;
            lockedMode = mode;
            lockedInputCount = batchIn;
            progress = 0.0;
            changed = true;
        } else if (lockedMode != mode) {
            if (changed) {
                setChanged();
            }
            return;
        }
        double duration = durationSeconds(params, mode);
        if (!(duration > 0.0)) {
            if (changed) {
                setChanged();
            }
            return;
        }
        progress += acceptedDt / duration;
        changed = true;
        if (progress >= 1.0 - 1e-9) {
            progress = 0.0;
            locked = false;
            lockedInputCount = 0;
            int outCount = outputPerBatch(params, mode);
            Item outItem = outputItem(mode);
            if (outputStack.isEmpty()) {
                outputStack = new ItemStack(outItem, outCount);
            } else {
                outputStack.grow(outCount);
            }
            lockedMode = ProcessMode.NONE;
        }
        refreshProcessMode();
        if (changed) {
            setChanged();
        }
    }

    // ------------------------------------------------------------------
    // Tick / sync / persistence
    // ------------------------------------------------------------------

    public void serverTick() {
        if (tornDown || level == null || level.isClientSide) {
            return;
        }
        if (!(level instanceof ServerLevel server)) {
            return;
        }
        RoomWorldManager.RuntimeRoom room = ComponentLifecycle.findRoom(level, worldPosition);
        if (room != null && Double.isFinite(room.lastTempC)
                && Math.abs(room.lastTempC - lastTempC) > 0.01) {
            lastTempC = room.lastTempC;
            setChanged();
        }
        syncClientIfNeeded(server);
    }

    private void syncClientIfNeeded(ServerLevel server) {
        int inId = inputStack.isEmpty() ? 0 : BuiltInRegistries.ITEM.getId(inputStack.getItem()) + 1;
        int outId = outputStack.isEmpty() ? 0 : BuiltInRegistries.ITEM.getId(outputStack.getItem()) + 1;
        int discreteSignature = ((((inId * 31 + inputStack.getCount()) * 31 + outId) * 31
                + outputStack.getCount()) * 2 + (scorched ? 1 : 0)) * 3 + processMode.ordinal();
        int fullSignature = ((discreteSignature * 101 + (int) Math.round(progress * 100.0)) * 401
                + (int) Math.round(lastTempC * 2.0)) * 2 + (locked ? 1 : 0);
        boolean discreteChanged = discreteSignature != lastSyncedDiscreteSignature;
        if (clientSyncCooldown > 0) {
            clientSyncCooldown--;
        }
        if ((discreteChanged || fullSignature != lastSyncedFullSignature)
                && (discreteChanged || clientSyncCooldown <= 0)) {
            lastSyncedDiscreteSignature = discreteSignature;
            lastSyncedFullSignature = fullSignature;
            clientSyncCooldown = 5;
            server.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
        }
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
        if (!inputStack.isEmpty()) {
            tag.put("InputStack", inputStack.save(registries));
        }
        if (!outputStack.isEmpty()) {
            tag.put("OutputStack", outputStack.save(registries));
        }
        tag.putDouble("Progress", progress);
        tag.putBoolean("Scorched", scorched);
        tag.putDouble("LastTempC", lastTempC);
        tag.putString("ProcessMode", processMode.name());
        tag.putBoolean("Locked", locked);
        tag.putString("LockedMode", lockedMode.name());
        tag.putInt("LockedInputCount", lockedInputCount);
        tag.putBoolean("LastRoomHeatStress", lastRoomHeatStress);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        inputStack = tag.contains("InputStack")
                ? ItemStack.parse(registries, tag.get("InputStack")).orElse(ItemStack.EMPTY)
                : ItemStack.EMPTY;
        outputStack = tag.contains("OutputStack")
                ? ItemStack.parse(registries, tag.get("OutputStack")).orElse(ItemStack.EMPTY)
                : ItemStack.EMPTY;
        double loadedProgress = tag.getDouble("Progress");
        progress = Double.isFinite(loadedProgress)
                ? Math.max(0.0, Math.min(1.0, loadedProgress)) : 0.0;
        scorched = tag.getBoolean("Scorched");
        double loadedTemp = tag.getDouble("LastTempC");
        lastTempC = Double.isFinite(loadedTemp) ? loadedTemp : SimParams.defaults().ambientTempC();
        processMode = parseMode(tag.getString("ProcessMode"));
        locked = tag.getBoolean("Locked");
        lockedMode = parseMode(tag.getString("LockedMode"));
        int loadedLockedCount = Math.max(0, tag.getInt("LockedInputCount"));
        int expectedBatch = inputPerBatch(SimParams.defaults(), lockedMode);
        if (!locked || expectedBatch <= 0 || loadedLockedCount <= 0) {
            locked = false;
            lockedMode = ProcessMode.NONE;
            lockedInputCount = 0;
            progress = 0.0;
        } else {
            lockedInputCount = Math.min(expectedBatch, loadedLockedCount);
        }
        lastRoomHeatStress = tag.getBoolean("LastRoomHeatStress");
        if (!locked) {
            progress = 0.0;
        }
        refreshProcessMode();
    }

    private static ProcessMode parseMode(String raw) {
        try {
            return ProcessMode.valueOf(raw);
        } catch (RuntimeException e) {
            return ProcessMode.NONE;
        }
    }

    private void refreshProcessMode() {
        if (tornDown) {
            processMode = ProcessMode.NONE;
            return;
        }
        if (locked && lockedMode != ProcessMode.NONE) {
            processMode = lockedMode;
            return;
        }
        ProcessMode fromInput = modeForInput(inputStack);
        if (fromInput != ProcessMode.NONE) {
            processMode = fromInput;
            return;
        }
        ProcessMode fromOutput = modeForOutput(outputStack);
        processMode = fromOutput != ProcessMode.NONE ? fromOutput : ProcessMode.NONE;
    }

    // ------------------------------------------------------------------
    // Teardown (single-shot, no duplication of a mid-process batch)
    // ------------------------------------------------------------------

    @Override
    public void teardownOnce() {
        if (tornDown) {
            return;
        }
        tornDown = true;
        List<ItemStack> drops = new ArrayList<>(3);
        if (locked && lockedMode != ProcessMode.NONE && lockedInputCount > 0) {
            Item rawInput = lockedMode == ProcessMode.SMELT ? Items.RAW_IRON : Items.WHEAT;
            drops.add(new ItemStack(rawInput, lockedInputCount));
        }
        if (!inputStack.isEmpty()) {
            drops.add(inputStack.copy());
        }
        if (!outputStack.isEmpty()) {
            drops.add(outputStack.copy());
        }
        pendingDrops = drops;
        inputStack = ItemStack.EMPTY;
        outputStack = ItemStack.EMPTY;
        locked = false;
        lockedMode = ProcessMode.NONE;
        lockedInputCount = 0;
        progress = 0.0;
        scorched = false;
        processMode = ProcessMode.NONE;
        setChanged();
    }

    @Override
    public List<ItemStack> teardownDrops() {
        if (pendingDrops.isEmpty()) {
            return List.of();
        }
        List<ItemStack> out = pendingDrops;
        pendingDrops = List.of();
        return out;
    }

    // ------------------------------------------------------------------
    // Item capability / manual interaction helpers
    // ------------------------------------------------------------------

    public IItemHandler getItemHandler(Direction side) {
        if (tornDown || isRemoved()) {
            return null;
        }
        return itemHandler;
    }

    public ItemStack getInputStack() {
        return inputStack.isEmpty() ? ItemStack.EMPTY : inputStack.copy();
    }

    public ItemStack getOutputStack() {
        return outputStack.isEmpty() ? ItemStack.EMPTY : outputStack.copy();
    }

    public ItemStack getItem(int slot) {
        if (tornDown) {
            return ItemStack.EMPTY;
        }
        if (slot == SLOT_INPUT) {
            return getInputStack();
        }
        if (slot == SLOT_OUTPUT) {
            return getOutputStack();
        }
        return ItemStack.EMPTY;
    }

    public int getInputCount() {
        return inputStack.getCount();
    }

    public int getOutputCount() {
        return outputStack.getCount();
    }

    /** Copies up to a full stack from the player's held input stack into the input slot. */
    public int insertFromPlayer(ItemStack stack) {
        if (tornDown || (level != null && level.isClientSide) || !isValidInput(stack)) {
            return 0;
        }
        if (!inputStack.isEmpty() && !inputStack.is(stack.getItem())) {
            return 0;
        }
        int space = MAX_STACK - inputStack.getCount();
        int take = Math.min(space, stack.getCount());
        if (take <= 0) {
            return 0;
        }
        if (inputStack.isEmpty()) {
            inputStack = stack.copyWithCount(take);
        } else {
            inputStack.grow(take);
        }
        refreshProcessMode();
        setChanged();
        return take;
    }

    /** Removes the finished output stack, or the raw input stack when no output exists. */
    public ItemStack extractOneStackForPlayer() {
        if (tornDown || (level != null && level.isClientSide)) {
            return ItemStack.EMPTY;
        }
        if (!outputStack.isEmpty()) {
            ItemStack out = outputStack.copy();
            outputStack = ItemStack.EMPTY;
            refreshProcessMode();
            setChanged();
            return out;
        }
        if (!inputStack.isEmpty()) {
            ItemStack out = inputStack.copy();
            inputStack = ItemStack.EMPTY;
            refreshProcessMode();
            setChanged();
            return out;
        }
        return ItemStack.EMPTY;
    }

    public ProcessMode processMode() {
        return processMode;
    }

    public boolean isLocked() {
        return locked;
    }

    public boolean isBatchLocked() {
        return locked;
    }

    public ProcessMode lockedMode() {
        return lockedMode;
    }

    public int lockedInputCount() {
        return lockedInputCount;
    }

    public double progress() {
        return progress;
    }

    public boolean isScorched() {
        return scorched;
    }

    public double lastTempC() {
        return lastTempC;
    }

    public boolean isLastRoomHeatStress() {
        return lastRoomHeatStress;
    }

    public boolean isTornDown() {
        return tornDown;
    }

    public boolean isActivelyProcessing() {
        return !tornDown && locked && !scorched;
    }

    private final class HearthItemHandler implements IItemHandler {
        @Override
        public int getSlots() {
            return SLOT_COUNT;
        }

        @Override
        public ItemStack getStackInSlot(int slot) {
            return getItem(slot);
        }

        @Override
        public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
            if (tornDown || stack == null || stack.isEmpty()
                    || slot != SLOT_INPUT || !isValidInput(stack)) {
                return stack == null ? ItemStack.EMPTY : stack;
            }
            if (!inputStack.isEmpty() && !inputStack.is(stack.getItem())) {
                return stack;
            }
            int space = MAX_STACK - inputStack.getCount();
            int take = Math.min(space, stack.getCount());
            if (take <= 0) {
                return stack;
            }
            ItemStack remainder = stack.copyWithCount(stack.getCount() - take);
            if (!simulate) {
                if (level != null && level.isClientSide) {
                    return stack;
                }
                if (inputStack.isEmpty()) {
                    inputStack = stack.copyWithCount(take);
                } else {
                    inputStack.grow(take);
                }
                refreshProcessMode();
                setChanged();
            }
            return remainder;
        }

        @Override
        public ItemStack extractItem(int slot, int amount, boolean simulate) {
            if (tornDown || amount <= 0 || slot != SLOT_OUTPUT || outputStack.isEmpty()) {
                return ItemStack.EMPTY;
            }
            int take = Math.min(amount, outputStack.getCount());
            ItemStack out = outputStack.copyWithCount(take);
            if (!simulate) {
                if (level != null && level.isClientSide) {
                    return ItemStack.EMPTY;
                }
                outputStack.shrink(take);
                if (outputStack.isEmpty()) {
                    outputStack = ItemStack.EMPTY;
                }
                refreshProcessMode();
                setChanged();
            }
            return out;
        }

        @Override
        public int getSlotLimit(int slot) {
            return MAX_STACK;
        }

        @Override
        public boolean isItemValid(int slot, ItemStack stack) {
            return slot == SLOT_INPUT && isValidInput(stack)
                    && (inputStack.isEmpty() || inputStack.is(stack.getItem()));
        }
    }

    // ------------------------------------------------------------------
    // Goggle information
    // ------------------------------------------------------------------

    @Override
    public boolean addToGoggleTooltip(List<Component> tooltip, boolean isPlayerSneaking) {
        if (level != null && level.isClientSide) {
            return addSyncedGoggleTooltip(tooltip, isPlayerSneaking);
        }
        double tempC = ComponentLifecycle.roomTempC(level, worldPosition);
        return appendHearthLines(tooltip, tempC);
    }

    public boolean addSyncedGoggleTooltip(List<Component> tooltip, boolean isPlayerSneaking) {
        double tempC = level == null
                ? SimParams.defaults().ambientTempC()
                : ComponentLifecycle.roomTempC(level, worldPosition);
        return appendHearthLines(tooltip, tempC);
    }

    private boolean appendHearthLines(List<Component> tooltip, double tempC) {
        String modeLabel = switch (processMode) {
            case SMELT -> "冶炼";
            case DRY -> "烘干";
            case NONE -> "待料";
        };
        tooltip.add(Component.literal(String.format("开放热工床 · 模式 %s · 进度 %.0f%%%s",
                modeLabel, progress * 100.0, scorched ? " · 焦停!" : "")));
        tooltip.add(Component.literal(
                "配方: 1 原铁→1 铁锭 (70-145°C 满速, ≥150°C 焦停, ≤140°C 恢复) · "
                        + "4 小麦→1 压块 (38-62°C, ≥68°C 焦停, ≤62°C 恢复)"));
        tooltip.add(Component.literal(String.format("料槽 原铁/小麦 %d · 出料 %d · 所在房间 %.2f°C%s",
                inputStack.getCount(), outputStack.getCount(), tempC,
                tempC >= 150.0 || lastRoomHeatStress ? " · 热应激!" : "")));
        return true;
    }
}
