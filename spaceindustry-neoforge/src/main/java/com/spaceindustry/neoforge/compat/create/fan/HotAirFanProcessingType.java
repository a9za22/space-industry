package com.spaceindustry.neoforge.compat.create.fan;

import com.spaceindustry.core.config.SimParams;
import com.spaceindustry.core.spatial.RoomStatus;
import com.spaceindustry.neoforge.SpaceIndustryMod;
import com.spaceindustry.neoforge.block.components.ConductivePlateBlock;
import com.spaceindustry.neoforge.block.components.ThermalLouverBlock;
import com.spaceindustry.neoforge.network.ClientVisualSyncHandler;
import com.spaceindustry.neoforge.registry.ModItems;
import com.spaceindustry.neoforge.state.RoomWorldManager;
import com.simibubi.create.api.registry.CreateRegistries;
import com.simibubi.create.content.kinetics.fan.processing.AllFanProcessingTypes;
import com.simibubi.create.content.kinetics.fan.processing.FanProcessingType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.ArrayList;
import java.util.List;

/**
 * Temperature-banded Create {@code FAN_PROCESSING_TYPE} entries for the
 * Encased Fan hot-air adapter.
 *
 * <p><strong>Recipes (also shown in the thermal louver goggle tooltip):</strong></p>
 * <ul>
 *   <li><strong>{@code spaceindustry:drying_hot_air}</strong> ({@code 45.0-65.0 C},
 *       priority {@value #DRYING_PRIORITY}): {@code 4 WHEAT -> 1 BIOMASS_BRIQUETTE}
 *       (matching {@link SimParams#dryerInputPerBatch()} / {@link SimParams#dryerOutputPerBatch()}).
 *       A stack of {@code 4n + r} wheat converts to {@code n} briquettes plus a
 *       {@code r}-wheat remainder; stacks with fewer than 4 wheat return
 *       {@code canProcess == false} and {@code process == null} so partial wheat
 *       is never destroyed.</li>
 *   <li><strong>{@code spaceindustry:kiln_hot_air}</strong> ({@code >= 75.0 C},
 *       priority {@value #KILN_PRIORITY}): {@code 1 RAW_IRON -> 1 IRON_INGOT}
 *       (per-item 1:1).</li>
 * </ul>
 *
 * <p>Both priorities are strictly below Create's vanilla {@code BLASTING} (100),
 * {@code SMOKING} (200), {@code HAUNTING} (300) and {@code SPLASHING} (400), and
 * {@link #isValidAt(Level, BlockPos)} immediately defers whenever any vanilla
 * type is valid at the queried cell. Water washing, campfire smoking, lava
 * blasting and soul-fire haunting therefore remain untouched.</p>
 *
 * <p>{@link #isValidAt(Level, BlockPos)} classifies a position as hot air when it
 * holds an open {@link ThermalLouverBlock} ({@code OPENING > 0}) bordering a
 * CLOSED, non-frozen room whose temperature is inside this type's band, or when
 * it is a passable/air cell immediately adjacent to a hot
 * {@link ConductivePlateBlock} bordering such a room. Speed scaling and real
 * room heat deduction are enforced server-side by
 * {@link ThermalAirCurrentAdapter}; {@link #process(ItemStack, Level)} itself
 * stays safe on its own.</p>
 */
public final class HotAirFanProcessingType {
    public static final String DRYING_ID = SpaceIndustryMod.MOD_ID + ":drying_hot_air";
    public static final String KILN_ID = SpaceIndustryMod.MOD_ID + ":kiln_hot_air";

    /** Priority ordering: KILN_HOT_AIR (80) > DRYING_HOT_AIR (60), both < vanilla BLASTING (100). */
    public static final int DRYING_PRIORITY = 60;
    public static final int KILN_PRIORITY = 80;

    public static final double DRYING_MIN_C = 45.0;
    public static final double DRYING_MAX_C = 65.0;
    /** Drying heat-pool floor: available heat above this temperature may be absorbed. */
    public static final double DRYING_FLOOR_C = 45.0;

    public static final double KILN_MIN_C = 75.0;
    /** Kiln heat-pool floor: available heat above this temperature may be absorbed. */
    public static final double KILN_FLOOR_C = 75.0;
    /** Speed ramp saturates at/above this upstream temperature. */
    public static final double KILN_FULL_SPEED_C = 145.0;

    public static final int DRYING_INPUT_PER_BATCH = 4;
    public static final int DRYING_OUTPUT_PER_BATCH = 1;

    /** Continuous speed multiplier endpoints (piecewise linear inside each band). */
    public static final double DRYING_SPEED_MIN = 0.5;
    public static final double DRYING_SPEED_MAX = 1.5;
    public static final double KILN_SPEED_MIN = 1.0;
    public static final double KILN_SPEED_MAX = 2.0;

    public static final String TOOLTIP_LINE =
            "热风配方: 4 小麦→1 生物质压块 (45-65°C) · 1 原铁→1 铁锭 (≥75°C)";

    public static final DeferredRegister<FanProcessingType> FAN_PROCESSING_TYPES =
            DeferredRegister.create(CreateRegistries.FAN_PROCESSING_TYPE, SpaceIndustryMod.MOD_ID);

    public static final DeferredHolder<FanProcessingType, DryingHotAir> DRYING_HOT_AIR =
            FAN_PROCESSING_TYPES.register("drying_hot_air", DryingHotAir::new);
    public static final DeferredHolder<FanProcessingType, KilnHotAir> KILN_HOT_AIR =
            FAN_PROCESSING_TYPES.register("kiln_hot_air", KilnHotAir::new);

    private HotAirFanProcessingType() {
    }

    // ------------------------------------------------------------------
    // Band / recipe helpers shared with the adapter, tooltips and tests
    // ------------------------------------------------------------------

    public static boolean isDryingBand(double tempC) {
        return Double.isFinite(tempC) && tempC >= DRYING_MIN_C && tempC <= DRYING_MAX_C;
    }

    public static boolean isKilnBand(double tempC) {
        return Double.isFinite(tempC) && tempC >= KILN_MIN_C;
    }

    public static FanProcessingType typeForTemp(double tempC) {
        if (!Double.isFinite(tempC)) {
            return null;
        }
        if (isDryingBand(tempC)) {
            return DRYING_HOT_AIR.get();
        }
        if (isKilnBand(tempC)) {
            return KILN_HOT_AIR.get();
        }
        return null;
    }

    public static boolean isHotAirType(FanProcessingType type) {
        return type != null && (type == DRYING_HOT_AIR.get() || type == KILN_HOT_AIR.get());
    }

    public static FanProcessingType typeForNbtId(String typeId) {
        if (typeId == null || typeId.isEmpty()) {
            return null;
        }
        if (DRYING_ID.equals(typeId)) {
            return DRYING_HOT_AIR.get();
        }
        if (KILN_ID.equals(typeId)) {
            return KILN_HOT_AIR.get();
        }
        return null;
    }

    public static double floorTempC(FanProcessingType type) {
        if (type == DRYING_HOT_AIR.get()) {
            return DRYING_FLOOR_C;
        }
        if (type == KILN_HOT_AIR.get()) {
            return KILN_FLOOR_C;
        }
        return Double.NaN;
    }

    public static double basePowerU(SimParams params, FanProcessingType type) {
        if (params == null) {
            return 0.0;
        }
        if (type == DRYING_HOT_AIR.get()) {
            return params.dryerPowerU();
        }
        if (type == KILN_HOT_AIR.get()) {
            return params.smelterPowerU();
        }
        return 0.0;
    }

    /**
     * Continuous speed multiplier for a hot-air band:
     * <ul>
     *   <li>DRYING_HOT_AIR: piecewise linear {@code 0.5x} at 45 C to {@code 1.5x} at 65 C.</li>
     *   <li>KILN_HOT_AIR: piecewise linear {@code 1.0x} at 75 C to {@code 2.0x} at 145 C,
     *       saturated at {@code 2.0x} above 145 C.</li>
     * </ul>
     * Returns {@code 0.0} outside the band or for non-hot-air types.
     */
    public static double speedMultiplier(FanProcessingType type, double tempC) {
        if (!Double.isFinite(tempC) || type == null) {
            return 0.0;
        }
        if (type == DRYING_HOT_AIR.get()) {
            if (!isDryingBand(tempC)) {
                return 0.0;
            }
            double t = (tempC - DRYING_MIN_C) / (DRYING_MAX_C - DRYING_MIN_C);
            return DRYING_SPEED_MIN + Math.max(0.0, Math.min(1.0, t)) * (DRYING_SPEED_MAX - DRYING_SPEED_MIN);
        }
        if (type == KILN_HOT_AIR.get()) {
            if (!isKilnBand(tempC)) {
                return 0.0;
            }
            double t = (tempC - KILN_MIN_C) / (KILN_FULL_SPEED_C - KILN_MIN_C);
            return KILN_SPEED_MIN + Math.max(0.0, Math.min(1.0, t)) * (KILN_SPEED_MAX - KILN_SPEED_MIN);
        }
        return 0.0;
    }

    private static boolean isPassableAirCell(Level level, BlockPos pos, BlockState state) {
        if (state.isAir()) {
            return true;
        }
        return state.getCollisionShape(level, pos).isEmpty();
    }

    // ------------------------------------------------------------------
    // Shared FanProcessingType base
    // ------------------------------------------------------------------

    public abstract static class BaseHotAirType implements FanProcessingType {
        @Override
        public boolean isValidAt(Level level, BlockPos pos) {
            if (level == null || pos == null) {
                return false;
            }
            // Immediately defer to every vanilla Create catalyst so water washing,
            // campfire smoking, lava blasting and soul-fire haunting are untouched.
            if (AllFanProcessingTypes.SPLASHING.isValidAt(level, pos)
                    || AllFanProcessingTypes.SMOKING.isValidAt(level, pos)
                    || AllFanProcessingTypes.BLASTING.isValidAt(level, pos)
                    || AllFanProcessingTypes.HAUNTING.isValidAt(level, pos)) {
                return false;
            }
            if (!level.isLoaded(pos)) {
                return false;
            }
            BlockState state = level.getBlockState(pos);
            if (state.getBlock() instanceof ThermalLouverBlock) {
                if (state.getValue(ThermalLouverBlock.OPENING) <= 0) {
                    return false;
                }
                return louverBordersMatchingRoom(level, pos, state);
            }
            if (!isPassableAirCell(level, pos, state)) {
                return false;
            }
            for (Direction dir : Direction.values()) {
                BlockPos platePos = pos.relative(dir);
                if (!level.isLoaded(platePos)) {
                    continue;
                }
                BlockState plateState = level.getBlockState(platePos);
                if (plateState.getBlock() instanceof ConductivePlateBlock
                        && plateBordersMatchingRoom(level, platePos)) {
                    return true;
                }
            }
            return false;
        }

        private boolean louverBordersMatchingRoom(Level level, BlockPos louverPos, BlockState state) {
            // Any face neighbour first.
            for (Direction dir : Direction.values()) {
                if (neighborRoomMatches(level, louverPos.relative(dir))) {
                    return true;
                }
            }
            // A fan block may sit directly against the room-side louver cell; check
            // 2..3 cells along the louver facing axis as well.
            Direction facing = state.getValue(ThermalLouverBlock.FACING);
            for (Direction dir : new Direction[]{facing, facing.getOpposite()}) {
                for (int k = 1; k <= 3; k++) {
                    BlockPos probe = louverPos.relative(dir, k);
                    if (!level.isLoaded(probe)) {
                        break;
                    }
                    if (neighborRoomMatches(level, probe)) {
                        return true;
                    }
                }
            }
            return false;
        }

        private boolean plateBordersMatchingRoom(Level level, BlockPos platePos) {
            for (Direction dir : Direction.values()) {
                if (neighborRoomMatches(level, platePos.relative(dir))) {
                    return true;
                }
            }
            return false;
        }

        private boolean neighborRoomMatches(Level level, BlockPos roomCell) {
            if (roomCell == null || !level.isLoaded(roomCell)) {
                return false;
            }
            if (level.isClientSide) {
                ClientVisualSyncHandler.RoomSnapshot snapshot =
                        ClientVisualSyncHandler.roomAt(level.dimension(), roomCell);
                return snapshot != null
                        && !snapshot.frozen()
                        && RoomStatus.CLOSED.name().equals(snapshot.status())
                        && matchesBand(snapshot.tempC());
            }
            if (!(level instanceof ServerLevel server)) {
                return false;
            }
            RoomWorldManager manager = RoomWorldManager.get(server);
            RoomWorldManager.RuntimeRoom room = manager.roomAt(roomCell);
            return room != null
                    && room.status == RoomStatus.CLOSED
                    && !room.frozen
                    && room.scan != null
                    && matchesBand(room.lastTempC);
        }

        protected abstract boolean matchesBand(double tempC);

        @Override
        public void spawnProcessingParticles(Level level, Vec3 pos) {
            if (level == null || pos == null || level.random.nextInt(8) != 0) {
                return;
            }
            double jitterX = (level.random.nextDouble() - 0.5) * 0.35;
            double jitterZ = (level.random.nextDouble() - 0.5) * 0.35;
            level.addParticle(ParticleTypes.SMOKE,
                    pos.x + jitterX, pos.y + 0.15, pos.z + jitterZ,
                    0.0, 0.02, 0.0);
        }

        @Override
        public void morphAirFlow(AirFlowParticleAccess access, RandomSource random) {
            if (access == null) {
                return;
            }
            access.setColor(airflowColor());
            access.setAlpha(0.75f);
            if (random != null && random.nextInt(6) == 0) {
                access.spawnExtraParticle(ParticleTypes.SMOKE, 0.05f);
            }
        }

        protected abstract int airflowColor();

        @Override
        public void affectEntity(Entity entity, Level level) {
            // Hot air does not apply mob effects or damage; processing stays item-only.
        }
    }

    // ------------------------------------------------------------------
    // DRYING_HOT_AIR (45-65 C, 4 wheat -> 1 biomass briquette)
    // ------------------------------------------------------------------

    public static final class DryingHotAir extends BaseHotAirType {
        @Override
        public int getPriority() {
            return DRYING_PRIORITY;
        }

        @Override
        protected boolean matchesBand(double tempC) {
            return isDryingBand(tempC);
        }

        @Override
        protected int airflowColor() {
            return 0xD9A066;
        }

        @Override
        public boolean canProcess(ItemStack stack, Level level) {
            return stack != null && !stack.isEmpty()
                    && stack.is(Items.WHEAT)
                    && stack.getCount() >= DRYING_INPUT_PER_BATCH;
        }

        @Override
        public List<ItemStack> process(ItemStack stack, Level level) {
            if (!canProcess(stack, level)) {
                // Never destroy partial wheat (< 4): returning null makes Create leave it untouched.
                return null;
            }
            int batches = stack.getCount() / DRYING_INPUT_PER_BATCH;
            int remainder = stack.getCount() % DRYING_INPUT_PER_BATCH;
            List<ItemStack> results = new ArrayList<>(2);
            results.add(new ItemStack(ModItems.BIOMASS_BRIQUETTE.get(),
                    batches * DRYING_OUTPUT_PER_BATCH));
            if (remainder > 0) {
                results.add(new ItemStack(Items.WHEAT, remainder));
            }
            return results;
        }
    }

    // ------------------------------------------------------------------
    // KILN_HOT_AIR (>= 75 C, 1 raw iron -> 1 iron ingot)
    // ------------------------------------------------------------------

    public static final class KilnHotAir extends BaseHotAirType {
        @Override
        public int getPriority() {
            return KILN_PRIORITY;
        }

        @Override
        protected boolean matchesBand(double tempC) {
            return isKilnBand(tempC);
        }

        @Override
        protected int airflowColor() {
            return 0xFF7A2F;
        }

        @Override
        public boolean canProcess(ItemStack stack, Level level) {
            return stack != null && !stack.isEmpty() && stack.is(Items.RAW_IRON);
        }

        @Override
        public List<ItemStack> process(ItemStack stack, Level level) {
            if (!canProcess(stack, level)) {
                return null;
            }
            // Create's item-entity path calls results.remove(0); return a mutable list.
            List<ItemStack> results = new ArrayList<>(1);
            results.add(new ItemStack(Items.IRON_INGOT, stack.getCount()));
            return results;
        }
    }
}
