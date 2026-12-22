package com.spaceindustry.neoforge.client;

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
 * Client-only Flywheel visual for the reciprocating steam piston: static base
 * block plus crank/rod/flywheel moving parts whose stroke is driven by synced
 * loop RPM, with backpressure surging jitter when {@code surging} is flagged.
 */
public class SteamPistonVisual extends AbstractBlockEntityVisual<SteamPistonBlockEntity>
        implements SimpleDynamicVisual {
    private static final PartialModel ROD = PartialModel.of(
            ResourceLocation.fromNamespaceAndPath(SpaceIndustryMod.MOD_ID, "block/steam_piston_rod"));
    private static final PartialModel CRANK = PartialModel.of(
            ResourceLocation.fromNamespaceAndPath(SpaceIndustryMod.MOD_ID, "block/steam_piston_crank"));
    private static final PartialModel FLYWHEEL = PartialModel.of(
            ResourceLocation.fromNamespaceAndPath(SpaceIndustryMod.MOD_ID, "block/steam_piston_flywheel"));

    private final TransformedInstance base;
    private final TransformedInstance rod;
    private final TransformedInstance crank;
    private final TransformedInstance flywheel;

    public SteamPistonVisual(VisualizationContext context, SteamPistonBlockEntity blockEntity, float partialTick) {
        super(context, blockEntity, partialTick);
        this.base = createInstance(context, Models.block(blockState));
        this.rod = createInstance(context, Models.partial(ROD));
        this.crank = createInstance(context, Models.partial(CRANK));
        this.flywheel = createInstance(context, Models.partial(FLYWHEEL));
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

    private static void rotateAroundBlockCenter(TransformedInstance instance, Direction.Axis axis, float angle) {
        instance.translate(0.5f, 0.5f, 0.5f);
        switch (axis) {
            case X -> instance.rotateX(angle);
            case Y -> instance.rotateY(angle);
            case Z -> instance.rotateZ(angle);
        }
        instance.translate(-0.5f, -0.5f, -0.5f);
    }

    private void updateTransform(float partialTick) {
        ClientVisualSyncHandler.LoopSnapshot snapshot = level == null ? null
                : ClientVisualSyncHandler.loopAtPort(level.dimension(), pos);
        double rpm = 0.0;
        if (snapshot != null && !snapshot.frozen() && Double.isFinite(snapshot.rpm())) {
            rpm = Math.abs(snapshot.rpm());
        }
        boolean surging = snapshot != null && !snapshot.frozen() && snapshot.surging();
        boolean relieving = snapshot != null && !snapshot.frozen() && snapshot.reliefActive();
        double gameTime = (level == null ? 0.0 : level.getGameTime()) + partialTick;
        float phase = (float) (gameTime * rpm / 60.0 * Math.PI * 2.0);
        float stroke = (float) Math.sin(phase);
        if (surging) {
            float jitterPhase = (float) (gameTime * 0.9);
            stroke = 0.55f * (float) Math.sin(phase)
                    + 0.45f * (float) Math.sin(phase * 2.7f + jitterPhase);
        }
        float strokeOffset = stroke * 0.16f;
        int vx = visualPos.getX();
        int vy = visualPos.getY();
        int vz = visualPos.getZ();
        Direction.Axis axis = blockState.hasProperty(SteamPistonBlock.AXIS)
                ? blockState.getValue(SteamPistonBlock.AXIS) : Direction.Axis.Y;

        base.setIdentityTransform();
        base.translate(vx, vy, vz);
        base.setChanged();

        rod.setIdentityTransform();
        rod.translate(vx, vy, vz);
        switch (axis) {
            case Y -> rod.translate(0.0f, strokeOffset, 0.0f);
            case X -> {
                rod.translate(strokeOffset, 0.0f, 0.0f);
                rotateAroundBlockCenter(rod, Direction.Axis.Z, (float) (Math.PI / 2.0));
            }
            case Z -> {
                rod.translate(0.0f, 0.0f, strokeOffset);
                rotateAroundBlockCenter(rod, Direction.Axis.X, (float) (Math.PI / 2.0));
            }
        }
        rod.setChanged();

        crank.setIdentityTransform();
        crank.translate(vx, vy, vz);
        rotateAroundBlockCenter(crank, axis, phase * 0.85f);
        if (surging) {
            float wobble = 0.12f * (float) Math.sin(phase * 1.7f + gameTime * 0.6);
            rotateAroundBlockCenter(crank, axis == Direction.Axis.X ? Direction.Axis.Y : Direction.Axis.X, wobble);
        }
        crank.color(surging ? 1.0f : 1.0f, surging ? 0.45f : 0.86f, surging ? 0.3f : 0.62f, 1.0f);
        crank.setChanged();

        flywheel.setIdentityTransform();
        flywheel.translate(vx, vy, vz);
        rotateAroundBlockCenter(flywheel, axis, phase * 0.5f + (surging ? 0.15f * (float) Math.sin(gameTime * 0.8) : 0f));
        flywheel.color(1.0f, relieving ? 0.72f : 0.9f, relieving ? 0.4f : 0.7f, 1.0f);
        flywheel.setChanged();
    }

    @Override
    public void beginFrame(DynamicVisual.Context context) {
        updateTransform(context.partialTick());
    }

    @Override
    public void updateLight(float partialTick) {
        relight(base, rod, crank, flywheel);
    }

    @Override
    protected void _delete() {
        base.delete();
        rod.delete();
        crank.delete();
        flywheel.delete();
    }

    @Override
    public void collectCrumblingInstances(Consumer<Instance> consumer) {
        consumer.accept(base);
        consumer.accept(rod);
        consumer.accept(crank);
        consumer.accept(flywheel);
    }
}
