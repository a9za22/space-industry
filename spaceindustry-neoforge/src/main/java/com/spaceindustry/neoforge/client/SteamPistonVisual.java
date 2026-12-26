package com.spaceindustry.neoforge.client;

import com.spaceindustry.core.visual.SteamPistonKinematics;
import com.spaceindustry.core.visual.SteamPistonKinematics.Animator;
import com.spaceindustry.core.visual.SteamPistonKinematics.Pose;
import com.spaceindustry.core.visual.SteamPistonKinematics.VisualRegime;
import com.spaceindustry.neoforge.SpaceIndustryMod;
import com.spaceindustry.neoforge.block.components.SteamPistonBlock;
import com.spaceindustry.neoforge.block.components.SteamPistonBlockEntity;
import com.spaceindustry.neoforge.network.ClientVisualSyncHandler;
import dev.engine_room.flywheel.api.instance.Instance;
import dev.engine_room.flywheel.api.model.Model;
import dev.engine_room.flywheel.api.visual.DynamicVisual;
import dev.engine_room.flywheel.api.visualization.VisualizationContext;
import dev.engine_room.flywheel.lib.instance.InstanceTypes;
import dev.engine_room.flywheel.lib.instance.TransformedInstance;
import dev.engine_room.flywheel.lib.model.Models;
import dev.engine_room.flywheel.lib.model.baked.PartialModel;
import dev.engine_room.flywheel.lib.visual.AbstractBlockEntityVisual;
import dev.engine_room.flywheel.lib.visual.SimpleDynamicVisual;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;

import java.util.function.Consumer;

/**
 * Client-only Flywheel visual for the Victorian reciprocating steam piston:
 * open-window cast-iron gantry base plus 16-tooth brass main gear meshing a
 * counter-rotating 8-tooth pinion (2:1 exact ratio), eccentric crank-pin
 * driving a tilting connecting rod and linear piston crosshead, and a rear
 * circular spoked flywheel. Driven by exact continuous RPM phase integration
 * with distinct startup, loaded, surging, relief, and stopped visual states.
 */
public class SteamPistonVisual extends AbstractBlockEntityVisual<SteamPistonBlockEntity>
        implements SimpleDynamicVisual {
    private static final PartialModel GEAR_LARGE = PartialModel.of(
            ResourceLocation.fromNamespaceAndPath(SpaceIndustryMod.MOD_ID, "block/steam_piston_gear_large"));
    private static final PartialModel GEAR_SMALL = PartialModel.of(
            ResourceLocation.fromNamespaceAndPath(SpaceIndustryMod.MOD_ID, "block/steam_piston_gear_small"));
    private static final PartialModel CRANK = PartialModel.of(
            ResourceLocation.fromNamespaceAndPath(SpaceIndustryMod.MOD_ID, "block/steam_piston_crank"));
    private static final PartialModel CONROD = PartialModel.of(
            ResourceLocation.fromNamespaceAndPath(SpaceIndustryMod.MOD_ID, "block/steam_piston_conrod"));
    private static final PartialModel ROD = PartialModel.of(
            ResourceLocation.fromNamespaceAndPath(SpaceIndustryMod.MOD_ID, "block/steam_piston_rod"));
    private static final PartialModel FLYWHEEL = PartialModel.of(
            ResourceLocation.fromNamespaceAndPath(SpaceIndustryMod.MOD_ID, "block/steam_piston_flywheel"));

    private static final float PINION_OFFSET_BLOCKS = (float) (SteamPistonKinematics.GEAR_CENTER_DISTANCE_PX / 16.0);
    private static final float HALF_PI = (float) (Math.PI / 2.0);

    private final TransformedInstance base;
    private final TransformedInstance largeGear;
    private final TransformedInstance smallGear;
    private final TransformedInstance crank;
    private final TransformedInstance conrod;
    private final TransformedInstance rod;
    private final TransformedInstance flywheel;
    private final Animator animator;

    /** Eagerly triggers static PartialModel registration before Flywheel bakes additional models. */
    public static void initPartialModels() {
        // Static fields above are initialized when this class is loaded.
    }

    public SteamPistonVisual(VisualizationContext context, SteamPistonBlockEntity blockEntity, float partialTick) {
        super(context, blockEntity, partialTick);
        this.base = createInstance(context, Models.block(blockState));
        this.largeGear = createInstance(context, Models.partial(GEAR_LARGE));
        this.smallGear = createInstance(context, Models.partial(GEAR_SMALL));
        this.crank = createInstance(context, Models.partial(CRANK));
        this.conrod = createInstance(context, Models.partial(CONROD));
        this.rod = createInstance(context, Models.partial(ROD));
        this.flywheel = createInstance(context, Models.partial(FLYWHEEL));
        // Deterministic resting phase seed per block position so adjacent pistons do not lockstep identically.
        double phaseSeed = ((pos.getX() * 31 + pos.getY() * 17 + pos.getZ() * 13) & 15) * (Math.PI / 8.0);
        this.animator = new Animator(phaseSeed);
        updateTransform(partialTick);
        updateLight(partialTick);
    }

    private static TransformedInstance createInstance(VisualizationContext context, Model model) {
        TransformedInstance instance = context.instancerProvider()
                .instancer(InstanceTypes.TRANSFORMED, model)
                .createInstance();
        instance.color(1.0f, 1.0f, 1.0f, 1.0f);
        return instance;
    }

    /**
     * Aligns canonical {@code axis=y} partial-model space with the blockstate
     * orientation in {@code blockstates/steam_piston.json}:
     * {@code axis=y} identity, {@code axis=z} x=90 ({@code rotateX(-90)}),
     * {@code axis=x} x=90 y=90 ({@code rotateY(-90) * rotateX(-90)}).
     */
    private static void beginCanonicalPart(TransformedInstance instance, int vx, int vy, int vz, Direction.Axis axis) {
        instance.setIdentityTransform();
        instance.translate(vx, vy, vz);
        instance.translate(0.5f, 0.5f, 0.5f);
        switch (axis) {
            case Y -> {
                // Canonical orientation.
            }
            case Z -> instance.rotateX(-HALF_PI);
            case X -> {
                instance.rotateY(-HALF_PI);
                instance.rotateX(-HALF_PI);
            }
        }
    }

    private void updateTransform(float partialTick) {
        ClientVisualSyncHandler.LoopSnapshot snapshot = level == null ? null
                : ClientVisualSyncHandler.loopAtPort(level.dimension(), pos);
        boolean frozen = snapshot == null || snapshot.frozen();
        double targetRpm = (!frozen && Double.isFinite(snapshot.rpm())) ? Math.abs(snapshot.rpm()) : 0.0;
        boolean surging = !frozen && snapshot.surging();
        boolean relieving = !frozen && snapshot.reliefActive();
        double timeTicks = (level == null ? 0.0 : level.getGameTime()) + partialTick;

        Pose pose = animator.update(timeTicks, targetRpm, surging, relieving, frozen);
        float largeAngle = (float) pose.largeGearAngleRad();
        float smallAngle = (float) pose.smallGearAngleRad();
        float flywheelAngle = (float) pose.flywheelAngleRad();
        float crossheadShiftBlocks = (float) ((pose.crossheadXPx() - SteamPistonKinematics.CRANK_CENTER_X_PX) / 16.0);
        float conrodTilt = (float) pose.conrodTiltRad();
        float wobble = (float) pose.surgingWobbleRad();

        int vx = visualPos.getX();
        int vy = visualPos.getY();
        int vz = visualPos.getZ();
        Direction.Axis axis = blockState.hasProperty(SteamPistonBlock.AXIS)
                ? blockState.getValue(SteamPistonBlock.AXIS) : Direction.Axis.Y;

        // Static gantry base (already oriented by Models.block(blockState)).
        base.setIdentityTransform();
        base.translate(vx, vy, vz);
        base.setChanged();

        // 16-tooth brass main gear + central drive shaft.
        beginCanonicalPart(largeGear, vx, vy, vz, axis);
        largeGear.rotateY(largeAngle);
        if (wobble != 0.0f) {
            largeGear.rotateZ(wobble * 0.5f);
        }
        largeGear.translate(-0.5f, -0.5f, -0.5f);
        applyGearTint(largeGear, pose.regime());
        largeGear.setChanged();

        // 8-tooth counter-rotating pinion meshing cleanly at +5.4 px along +X.
        beginCanonicalPart(smallGear, vx, vy, vz, axis);
        smallGear.translate(PINION_OFFSET_BLOCKS, 0.0f, 0.0f);
        smallGear.rotateY(smallAngle);
        smallGear.translate(-0.5f, -0.5f, -0.5f);
        applyGearTint(smallGear, pose.regime());
        smallGear.setChanged();

        // Eccentric crank-web & brass crank-pin orbiting with the main gear.
        beginCanonicalPart(crank, vx, vy, vz, axis);
        crank.rotateY(largeAngle);
        if (wobble != 0.0f) {
            crank.rotateX(wobble);
        }
        crank.translate(-0.5f, -0.5f, -0.5f);
        applyCrankTint(crank, pose.regime());
        crank.setChanged();

        // Tilting forged connecting rod linking crosshead pin to crank-pin.
        beginCanonicalPart(conrod, vx, vy, vz, axis);
        conrod.translate(crossheadShiftBlocks, 0.0f, 0.0f);
        conrod.rotateY(conrodTilt);
        conrod.translate(-0.5f, -0.5f, -0.5f);
        applyCrankTint(conrod, pose.regime());
        conrod.setChanged();

        // Reciprocating steel piston rod & brass crosshead sliding into cylinder.
        beginCanonicalPart(rod, vx, vy, vz, axis);
        rod.translate(crossheadShiftBlocks, 0.0f, 0.0f);
        rod.translate(-0.5f, -0.5f, -0.5f);
        rod.color(1.0f, 1.0f, 1.0f, 1.0f);
        rod.setChanged();

        // Rear heavy circular spoked cast-iron & brass flywheel.
        beginCanonicalPart(flywheel, vx, vy, vz, axis);
        flywheel.rotateY(flywheelAngle);
        if (wobble != 0.0f) {
            flywheel.rotateZ(-wobble * 0.65f);
        }
        flywheel.translate(-0.5f, -0.5f, -0.5f);
        applyFlywheelTint(flywheel, pose.regime());
        flywheel.setChanged();
    }

    private static void applyGearTint(TransformedInstance instance, VisualRegime regime) {
        switch (regime) {
            case STOPPED -> instance.color(0.86f, 0.84f, 0.80f, 1.0f);
            case STARTUP -> instance.color(1.0f, 0.96f, 0.85f, 1.0f);
            case LOADED -> instance.color(1.0f, 0.94f, 0.78f, 1.0f);
            case RELIEF -> instance.color(1.0f, 0.84f, 0.56f, 1.0f);
            case SURGING -> instance.color(1.0f, 0.62f, 0.44f, 1.0f);
        }
    }

    private static void applyCrankTint(TransformedInstance instance, VisualRegime regime) {
        switch (regime) {
            case STOPPED -> instance.color(0.88f, 0.86f, 0.82f, 1.0f);
            case STARTUP -> instance.color(1.0f, 0.95f, 0.84f, 1.0f);
            case LOADED -> instance.color(1.0f, 0.92f, 0.74f, 1.0f);
            case RELIEF -> instance.color(1.0f, 0.78f, 0.48f, 1.0f);
            case SURGING -> instance.color(1.0f, 0.45f, 0.30f, 1.0f);
        }
    }

    private static void applyFlywheelTint(TransformedInstance instance, VisualRegime regime) {
        switch (regime) {
            case STOPPED -> instance.color(0.84f, 0.84f, 0.84f, 1.0f);
            case STARTUP -> instance.color(0.98f, 0.95f, 0.88f, 1.0f);
            case LOADED -> instance.color(1.0f, 0.95f, 0.84f, 1.0f);
            case RELIEF -> instance.color(1.0f, 0.78f, 0.46f, 1.0f);
            case SURGING -> instance.color(1.0f, 0.60f, 0.42f, 1.0f);
        }
    }

    @Override
    public void beginFrame(DynamicVisual.Context context) {
        updateTransform(context.partialTick());
    }

    @Override
    public void updateLight(float partialTick) {
        relight(base, largeGear, smallGear, crank, conrod, rod, flywheel);
    }

    @Override
    protected void _delete() {
        base.delete();
        largeGear.delete();
        smallGear.delete();
        crank.delete();
        conrod.delete();
        rod.delete();
        flywheel.delete();
    }

    @Override
    public void collectCrumblingInstances(Consumer<Instance> consumer) {
        consumer.accept(base);
        consumer.accept(largeGear);
        consumer.accept(smallGear);
        consumer.accept(crank);
        consumer.accept(conrod);
        consumer.accept(rod);
        consumer.accept(flywheel);
    }
}
