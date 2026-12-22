package com.spaceindustry.neoforge.client;

import com.spaceindustry.core.sim.FuelType;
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

/**
 * Client-only particle field driven entirely from synced snapshots and local
 * client block entities (design §6: warm draft, condenser drips, relief steam
 * jet, heat mist, dry-burn smoke/sparks). Uses only vanilla particles — no
 * custom post-processing shaders (Iris/SolisShader safe).
 */
public final class ThermalParticleEmitter {
    private ThermalParticleEmitter() {
    }

    public static void tick(ClientLevel level, LocalPlayer player) {
        if (level == null || player == null) {
            return;
        }
        ResourceKey<Level> dim = level.dimension();
        RandomSource random = level.random;
        long gameTime = level.getGameTime();

        for (ClientVisualSyncHandler.LoopSnapshot loop : ClientVisualSyncHandler.loops(dim)) {
            if (loop.frozen()) {
                continue;
            }
            if (loop.reliefActive() && random.nextFloat() < 0.75f) {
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
                    emitPistonExhaust(level, random, port, loop);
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
            double y = port.getY() + 1.02;
            double z = port.getZ() + 0.5;
            for (int i = 0; i < 3; i++) {
                level.addParticle(ParticleTypes.CLOUD,
                        x + (random.nextDouble() - 0.5) * 0.25,
                        y + random.nextDouble() * 0.2,
                        z + (random.nextDouble() - 0.5) * 0.25,
                        (random.nextDouble() - 0.5) * 0.05,
                        0.28 + random.nextDouble() * 0.22,
                        (random.nextDouble() - 0.5) * 0.05);
            }
            if (random.nextFloat() < 0.25f) {
                level.addParticle(ParticleTypes.WHITE_SMOKE, x, y, z, 0.0, 0.35, 0.0);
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

    private static void emitPistonExhaust(ClientLevel level, RandomSource random, BlockPos pos,
                                          ClientVisualSyncHandler.LoopSnapshot loop) {
        if (loop.rpm() <= 1.0 || random.nextFloat() >= 0.06f) {
            return;
        }
        level.addParticle(ParticleTypes.CLOUD,
                pos.getX() + 0.5 + (random.nextDouble() - 0.5) * 0.4,
                pos.getY() + 0.7,
                pos.getZ() + 0.5 + (random.nextDouble() - 0.5) * 0.4,
                0.0, 0.06, 0.0);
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
