package com.spaceindustry.neoforge.client;

import com.spaceindustry.core.sim.FuelType;
import com.spaceindustry.core.visual.SteamPistonKinematics.Animator;
import com.spaceindustry.core.visual.SteamPistonKinematics.Pose;
import com.spaceindustry.core.visual.SteamPistonKinematics.VisualRegime;
import com.spaceindustry.neoforge.block.components.BlackbodyGlow;
import com.spaceindustry.neoforge.block.components.CondenserBankBlock;
import com.spaceindustry.neoforge.block.components.ConductivePlateBlockEntity;
import com.spaceindustry.neoforge.block.components.EvaporatorCasingBlock;
import com.spaceindustry.neoforge.block.components.FireboxGrateBlockEntity;
import com.spaceindustry.neoforge.block.components.PressureReliefValveBlock;
import com.spaceindustry.neoforge.block.components.SteamPistonBlock;
import com.spaceindustry.neoforge.block.components.ThermalHearthBedBlockEntity;
import com.spaceindustry.neoforge.block.components.ThermalLouverBlock;
import com.spaceindustry.neoforge.block.components.ThermalLouverBlockEntity;
import com.spaceindustry.neoforge.network.ClientVisualSyncHandler;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;

import java.util.HashMap;
import java.util.Map;

/**
 * Client-only particle field driven entirely from synced snapshots and local
 * client block entities (design §6: warm draft, condenser drips, tall relief
 * steam plume, stroke-synchronized dual-side piston exhaust jets, heat mist,
 * dry-burn smoke/sparks). Uses only vanilla particles — no custom
 * post-processing shaders (Iris/SolisShader safe).
 */
public final class ThermalParticleEmitter {
    private static final Map<PistonKey, TrackedPiston> PISTON_TRACKERS = new HashMap<>();
    private static final int MAX_TRACKED_PISTONS = 256;
    private static final long PRUNE_INTERVAL_TICKS = 200L;
    private static final long STALE_TICKS = 400L;

    private record PistonKey(ResourceKey<Level> dimension, long pos) {
    }

    private static final class TrackedPiston {
        final Animator animator;
        long lastSeenTick;

        TrackedPiston(double phaseSeed, long gameTime) {
            this.animator = new Animator(phaseSeed);
            this.lastSeenTick = gameTime;
        }
    }

    private ThermalParticleEmitter() {
    }

    public static void clearAll() {
        PISTON_TRACKERS.clear();
    }

    public static void clearDimension(ResourceKey<Level> dimension) {
        if (dimension == null) {
            return;
        }
        PISTON_TRACKERS.keySet().removeIf(key -> dimension.equals(key.dimension()));
    }

    public static void tick(ClientLevel level, LocalPlayer player) {
        if (level == null || player == null) {
            return;
        }
        ResourceKey<Level> dim = level.dimension();
        RandomSource random = level.random;
        long gameTime = level.getGameTime();
        if ((gameTime % PRUNE_INTERVAL_TICKS) == 0L || PISTON_TRACKERS.size() > MAX_TRACKED_PISTONS) {
            pruneStaleTrackers(dim, gameTime);
        }

        for (ClientVisualSyncHandler.LoopSnapshot loop : ClientVisualSyncHandler.loops(dim)) {
            if (loop.frozen()) {
                continue;
            }
            if (loop.reliefActive()) {
                emitReliefJet(level, random, loop);
            }
            for (BlockPos port : loop.portCells()) {
                if (!level.isLoaded(port)) {
                    continue;
                }
                BlockState state = level.getBlockState(port);
                if (state.getBlock() instanceof CondenserBankBlock) {
                    emitCondenser(level, random, port, loop);
                } else if (state.getBlock() instanceof EvaporatorCasingBlock) {
                    emitEvaporator(level, random, port, loop);
                } else if (state.getBlock() instanceof SteamPistonBlock) {
                    emitPistonExhaust(level, random, port, state, loop, gameTime);
                }
            }
        }

        // Room-scale warm drafts / heat mist from synced room snapshots.
        for (ClientVisualSyncHandler.RoomSnapshot room : ClientVisualSyncHandler.rooms(dim)) {
            if (room.frozen() || room.tempC() < 60.0 || random.nextFloat() >= 0.10f) {
                continue;
            }
            double x = room.minX() + random.nextDouble() * (room.maxX() - room.minX() + 1);
            double z = room.minZ() + random.nextDouble() * (room.maxZ() - room.minZ() + 1);
            double y = room.maxY() - 1.0 + random.nextDouble();
            level.addParticle(room.tempC() >= 120.0 ? ParticleTypes.LARGE_SMOKE : ParticleTypes.CLOUD,
                    x, y, z,
                    (random.nextDouble() - 0.5) * 0.02, 0.03, (random.nextDouble() - 0.5) * 0.02);
        }

        if ((gameTime & 3L) == 0L) {
            emitNearbyBlockParticles(level, player, random);
        }
    }

    /**
     * Towering, unmistakable Victorian safety-whistle steam column shooting
     * 4-6+ blocks straight upward while relief venting is active.
     */
    private static void emitReliefJet(ClientLevel level, RandomSource random,
                                      ClientVisualSyncHandler.LoopSnapshot loop) {
        for (BlockPos port : loop.portCells()) {
            if (!level.isLoaded(port)) {
                continue;
            }
            if (!(level.getBlockState(port).getBlock() instanceof PressureReliefValveBlock)) {
                continue;
            }
            double x = port.getX() + 0.5;
            double y = port.getY() + 0.98;
            double z = port.getZ() + 0.5;
            // Core high-velocity vertical jet column
            for (int i = 0; i < 4; i++) {
                level.addParticle(ParticleTypes.CLOUD,
                        x + (random.nextDouble() - 0.5) * 0.14,
                        y + i * 0.12 + random.nextDouble() * 0.08,
                        z + (random.nextDouble() - 0.5) * 0.14,
                        (random.nextDouble() - 0.5) * 0.025,
                        0.42 + random.nextDouble() * 0.24,
                        (random.nextDouble() - 0.5) * 0.025);
            }
            // Crisp white steam core & billowing upper plume crown
            level.addParticle(ParticleTypes.WHITE_SMOKE,
                    x + (random.nextDouble() - 0.5) * 0.10,
                    y + 0.18,
                    z + (random.nextDouble() - 0.5) * 0.10,
                    (random.nextDouble() - 0.5) * 0.02,
                    0.50 + random.nextDouble() * 0.16,
                    (random.nextDouble() - 0.5) * 0.02);
            if (random.nextFloat() < 0.45f) {
                level.addParticle(ParticleTypes.CAMPFIRE_COSY_SMOKE,
                        x + (random.nextDouble() - 0.5) * 0.18,
                        y + 0.45,
                        z + (random.nextDouble() - 0.5) * 0.18,
                        (random.nextDouble() - 0.5) * 0.015,
                        0.16 + random.nextDouble() * 0.08,
                        (random.nextDouble() - 0.5) * 0.015);
            }
            // Subtle whistle-ring radial mist right at the brass valve cap
            if (random.nextFloat() < 0.55f) {
                double angle = random.nextDouble() * Math.PI * 2.0;
                level.addParticle(ParticleTypes.WHITE_SMOKE,
                        x + Math.cos(angle) * 0.16,
                        y - 0.04,
                        z + Math.sin(angle) * 0.16,
                        Math.cos(angle) * 0.06,
                        0.08,
                        Math.sin(angle) * 0.06);
            }
        }
    }

    private static void emitCondenser(ClientLevel level, RandomSource random, BlockPos pos,
                                      ClientVisualSyncHandler.LoopSnapshot loop) {
        if (loop.condKg() > 0.01 && random.nextFloat() < 0.18f) {
            double x = pos.getX() + 0.2 + random.nextDouble() * 0.6;
            double z = pos.getZ() + 0.2 + random.nextDouble() * 0.6;
            level.addParticle(ParticleTypes.DRIPPING_WATER, x, pos.getY() + 0.02, z, 0.0, 0.0, 0.0);
        }
        if (loop.pLowKpa() > 80.0 && random.nextFloat() < 0.12f) {
            level.addParticle(ParticleTypes.CLOUD,
                    pos.getX() + 0.5 + (random.nextDouble() - 0.5) * 0.5,
                    pos.getY() + 1.0,
                    pos.getZ() + 0.5 + (random.nextDouble() - 0.5) * 0.5,
                    0.0, 0.05, 0.0);
        }
    }

    private static void emitEvaporator(ClientLevel level, RandomSource random, BlockPos pos,
                                       ClientVisualSyncHandler.LoopSnapshot loop) {
        if (loop.dryBurn() && random.nextFloat() < 0.35f) {
            double x = pos.getX() + 0.5 + (random.nextDouble() - 0.5) * 0.6;
            double z = pos.getZ() + 0.5 + (random.nextDouble() - 0.5) * 0.6;
            double y = pos.getY() + 0.85 + random.nextDouble() * 0.4;
            level.addParticle(ParticleTypes.SMOKE, x, y, z, 0.0, 0.08, 0.0);
            if (random.nextFloat() < 0.3f) {
                level.addParticle(ParticleTypes.FLAME, x, pos.getY() + 0.8, z, 0.0, 0.03, 0.0);
            }
            return;
        }
        if (loop.hotRoomTempC() > 45.0 && random.nextFloat() < 0.08f) {
            level.addParticle(ParticleTypes.WHITE_SMOKE,
                    pos.getX() + 0.5 + (random.nextDouble() - 0.5) * 0.6,
                    pos.getY() + 0.6 + random.nextDouble() * 0.5,
                    pos.getZ() + 0.5 + (random.nextDouble() - 0.5) * 0.6,
                    (random.nextDouble() - 0.5) * 0.02, 0.04,
                    (random.nextDouble() - 0.5) * 0.02);
        }
    }

    /**
     * Alternating dual-side steam jets emitted from the two flared copper
     * cylinder nozzles on exact TDC (Nozzle A, -Z local) and BDC (Nozzle B,
     * +Z local) crossings of the piston's continuous crank phase.
     */
    private static void emitPistonExhaust(ClientLevel level, RandomSource random, BlockPos pos,
                                          BlockState state, ClientVisualSyncHandler.LoopSnapshot loop,
                                          long gameTime) {
        PistonKey key = new PistonKey(level.dimension(), pos.asLong());
        TrackedPiston tracked = PISTON_TRACKERS.computeIfAbsent(key, k -> {
            double seed = ((pos.getX() * 31 + pos.getY() * 17 + pos.getZ() * 13) & 15) * (Math.PI / 8.0);
            return new TrackedPiston(seed, gameTime);
        });
        tracked.lastSeenTick = gameTime;

        double targetRpm = Double.isFinite(loop.rpm()) ? Math.abs(loop.rpm()) : 0.0;
        Pose pose = tracked.animator.update(gameTime, targetRpm, loop.surging(), loop.reliefActive(), loop.frozen());
        if (pose.regime() == VisualRegime.STOPPED) {
            return;
        }
        Direction.Axis axis = state.hasProperty(SteamPistonBlock.AXIS)
                ? state.getValue(SteamPistonBlock.AXIS) : Direction.Axis.Y;

        if (pose.tdcExhaustA()) {
            spawnSideNozzleBurst(level, random, pos, axis, -1.0, pose.regime());
        }
        if (pose.bdcExhaustB()) {
            spawnSideNozzleBurst(level, random, pos, axis, 1.0, pose.regime());
        }
        // Extra ragged condensation/backpressure puff while surging
        if (pose.regime() == VisualRegime.SURGING && random.nextFloat() < 0.22f) {
            spawnSideNozzleBurst(level, random, pos, axis, random.nextBoolean() ? -1.0 : 1.0, pose.regime());
        }
    }

    private static void spawnSideNozzleBurst(ClientLevel level, RandomSource random, BlockPos pos,
                                             Direction.Axis axis, double sideSign, VisualRegime regime) {
        // Canonical axis=y nozzle mouth relative to block center (8, 8, 8):
        // Cylinder sits at x=1.9 px, y=3.2 px, nozzle mouths at z=4.1 px (-Z) and z=11.9 px (+Z).
        double lx = -6.1 / 16.0;
        double ly = -4.8 / 16.0;
        double lz = sideSign * (4.1 / 16.0);
        // Primary jet vector: strongly outward along +/-Z, gently forward along -Y (shaft face).
        double vxL = -0.02;
        double vyL = -0.055;
        double vzL = sideSign * 0.165;

        double[] wOffset = localToWorld(axis, lx, ly, lz);
        double[] wVel = localToWorld(axis, vxL, vyL, vzL);

        // If the adjacent block in the primary nozzle direction is a full solid wall/ceiling,
        // deflect the plume forward out of the open gantry face so it remains clearly visible.
        BlockPos jetCell = pos.offset(
                (int) Math.signum(wVel[0]),
                (int) Math.signum(wVel[1]),
                (int) Math.signum(wVel[2]));
        if (level.isLoaded(jetCell) && level.getBlockState(jetCell).isCollisionShapeFullBlock(level, jetCell)) {
            double[] forward = localToWorld(axis, -0.02, -0.17, sideSign * 0.045);
            wVel = forward;
            wOffset = localToWorld(axis, -4.5 / 16.0, -7.2 / 16.0, sideSign * (2.6 / 16.0));
        }

        double px = pos.getX() + 0.5 + wOffset[0];
        double py = pos.getY() + 0.5 + wOffset[1];
        double pz = pos.getZ() + 0.5 + wOffset[2];

        int cloudCount = switch (regime) {
            case STARTUP -> 3; // heavier cylinder condensation puffs on cold startup
            case SURGING -> 2;
            case RELIEF -> 3;
            default -> 2;
        };
        for (int i = 0; i < cloudCount; i++) {
            double spread = regime == VisualRegime.STARTUP ? 0.035 : 0.022;
            double speedScale = 0.85 + random.nextDouble() * 0.40;
            level.addParticle(ParticleTypes.CLOUD,
                    px + (random.nextDouble() - 0.5) * 0.08,
                    py + (random.nextDouble() - 0.5) * 0.08,
                    pz + (random.nextDouble() - 0.5) * 0.08,
                    wVel[0] * speedScale + (random.nextDouble() - 0.5) * spread,
                    wVel[1] * speedScale + 0.018 + (random.nextDouble() - 0.5) * spread,
                    wVel[2] * speedScale + (random.nextDouble() - 0.5) * spread);
        }
        level.addParticle(ParticleTypes.WHITE_SMOKE,
                px, py, pz,
                wVel[0] * 1.15, wVel[1] * 1.15 + 0.015, wVel[2] * 1.15);
        if (regime == VisualRegime.SURGING) {
            level.addParticle(ParticleTypes.SMOKE,
                    px, py, pz,
                    wVel[0] * 0.7, wVel[1] * 0.7 + 0.03, wVel[2] * 0.7);
        }
    }

    /**
     * Exact same axis transform as {@code SteamPistonVisual.beginCanonicalPart}
     * and {@code blockstates/steam_piston.json}:
     * Y -> (lx, ly, lz); Z (Rx(-90)) -> (lx, lz, -ly); X (Ry(-90)*Rx(-90)) -> (ly, lz, lx).
     */
    private static double[] localToWorld(Direction.Axis axis, double lx, double ly, double lz) {
        return switch (axis) {
            case Y -> new double[]{lx, ly, lz};
            case Z -> new double[]{lx, lz, -ly};
            case X -> new double[]{ly, lz, lx};
        };
    }

    private static void pruneStaleTrackers(ResourceKey<Level> dimension, long gameTime) {
        PISTON_TRACKERS.entrySet().removeIf(entry -> {
            PistonKey key = entry.getKey();
            long last = entry.getValue().lastSeenTick;
            return !key.dimension().equals(dimension)
                    || gameTime < last
                    || gameTime - last > STALE_TICKS;
        });
    }

    private static void emitNearbyBlockParticles(ClientLevel level, LocalPlayer player, RandomSource random) {
        int pcx = player.blockPosition().getX() >> 4;
        int pcz = player.blockPosition().getZ() >> 4;
        for (int cx = pcx - 2; cx <= pcx + 2; cx++) {
            for (int cz = pcz - 2; cz <= pcz + 2; cz++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) {
                    continue;
                }
                for (var entry : chunk.getBlockEntities().entrySet()) {
                    BlockPos pos = entry.getKey();
                    BlockEntity be = entry.getValue();
                    if (be instanceof FireboxGrateBlockEntity firebox) {
                        emitFireboxParticles(level, random, pos, firebox);
                    } else if (be instanceof ConductivePlateBlockEntity) {
                        BlockState state = level.getBlockState(pos);
                        int glow = state.hasProperty(BlackbodyGlow.BLACKBODY_LEVEL)
                                ? state.getValue(BlackbodyGlow.BLACKBODY_LEVEL) : 0;
                        if (glow >= 9 && random.nextFloat() < 0.15f) {
                            level.addParticle(ParticleTypes.CLOUD,
                                    pos.getX() + random.nextDouble(),
                                    pos.getY() + 1.0,
                                    pos.getZ() + random.nextDouble(),
                                    0.0, 0.03, 0.0);
                        }
                    } else if (be instanceof ThermalLouverBlockEntity) {
                        emitLouverDraft(level, random, pos);
                    } else if (be instanceof ThermalHearthBedBlockEntity hearth) {
                        emitHearthBedParticles(level, random, pos, hearth);
                    }
                }
            }
        }
    }

    private static void emitFireboxParticles(ClientLevel level, RandomSource random, BlockPos pos,
                                             FireboxGrateBlockEntity firebox) {
        if (firebox.fireboxState().activeFuel() == FuelType.NONE) {
            return;
        }
        if (random.nextFloat() < 0.30f) {
            level.addParticle(ParticleTypes.FLAME,
                    pos.getX() + 0.5 + (random.nextDouble() - 0.5) * 0.4,
                    pos.getY() + 0.85,
                    pos.getZ() + 0.5 + (random.nextDouble() - 0.5) * 0.4,
                    0.0, 0.02, 0.0);
        }
        if (random.nextFloat() < 0.25f) {
            level.addParticle(ParticleTypes.CAMPFIRE_COSY_SMOKE,
                    pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 0.5,
                    0.0, 0.03, 0.0);
        }
        if (firebox.fireboxState().isSmothered() && random.nextFloat() < 0.20f) {
            level.addParticle(ParticleTypes.LARGE_SMOKE,
                    pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 0.5,
                    0.0, 0.02, 0.0);
        }
    }

    private static void emitLouverDraft(ClientLevel level, RandomSource random, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        int opening = state.hasProperty(ThermalLouverBlock.OPENING)
                ? state.getValue(ThermalLouverBlock.OPENING) : 0;
        if (opening <= 5) {
            return;
        }
        double tempC = ClientVisualSyncHandler.roomTempC(level.dimension(), pos, 20.0);
        if (tempC < 45.0 || random.nextFloat() >= 0.12f) {
            return;
        }
        Direction facing = state.hasProperty(ThermalLouverBlock.FACING)
                ? state.getValue(ThermalLouverBlock.FACING) : Direction.EAST;
        double dx = facing.getStepX() * 0.5;
        double dz = facing.getStepZ() * 0.5;
        level.addParticle(ParticleTypes.CLOUD,
                pos.getX() + 0.5 + dx, pos.getY() + 0.5, pos.getZ() + 0.5 + dz,
                dx * 0.04, 0.02, dz * 0.04);
    }

    private static void emitHearthBedParticles(ClientLevel level, RandomSource random, BlockPos pos,
                                               ThermalHearthBedBlockEntity bed) {
        double x = pos.getX() + 0.5 + (random.nextDouble() - 0.5) * 0.55;
        double y = pos.getY() + 0.38;
        double z = pos.getZ() + 0.5 + (random.nextDouble() - 0.5) * 0.55;
        if (bed.isScorched()) {
            if (random.nextFloat() < 0.35f) {
                level.addParticle(ParticleTypes.LARGE_SMOKE, x, y + 0.08, z, 0.0, 0.06, 0.0);
            }
            if (random.nextFloat() < 0.25f) {
                level.addParticle(ParticleTypes.SMOKE, x, y, z, 0.0, 0.04, 0.0);
            }
            return;
        }
        if (!bed.isActivelyProcessing() || random.nextFloat() >= 0.22f) {
            return;
        }
        level.addParticle(ParticleTypes.WHITE_SMOKE, x, y, z,
                (random.nextDouble() - 0.5) * 0.02, 0.035, (random.nextDouble() - 0.5) * 0.02);
    }
}
