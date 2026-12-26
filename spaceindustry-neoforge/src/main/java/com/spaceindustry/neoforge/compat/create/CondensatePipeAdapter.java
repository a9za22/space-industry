package com.spaceindustry.neoforge.compat.create;

import com.simibubi.create.content.fluids.FluidPropagator;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.neoforged.neoforge.fluids.FluidStack;

/** Rebind only Create pipes currently extracting from a revalidated condenser. */
public final class CondensatePipeAdapter {
    private CondensatePipeAdapter() {
    }

    public static void invalidateSource(ServerLevel level, BlockPos condenser) {
        for (Direction side : Direction.values()) {
            BlockPos pipePos = condenser.relative(side);
            if (!level.getChunkSource().isPositionTicking(ChunkPos.asLong(pipePos))) continue;
            var pipe = FluidPropagator.getPipe(level, pipePos);
            if (pipe == null) continue;
            var connection = pipe.getConnection(side.getOpposite());
            if (connection == null || !connection.hasNetwork()) continue;

            // Create 6.0.10 keeps the original capability provider for the
            // lifetime of a flowing source. resetNetwork() only clears routes.
            // Reject the expired source for this evaluation so Create ends that
            // flow and obtains a fresh provider next tick. No fluid is moved.
            connection.manageFlows(level, pipePos, FluidStack.EMPTY, fluid -> false);
        }
    }
}
