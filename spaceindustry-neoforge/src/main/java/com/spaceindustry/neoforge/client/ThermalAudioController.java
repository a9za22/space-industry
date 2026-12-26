package com.spaceindustry.neoforge.client;

import com.spaceindustry.core.sim.FuelType;
import com.spaceindustry.neoforge.block.components.EvaporatorCasingBlock;
import com.spaceindustry.neoforge.block.components.FireboxGrateBlockEntity;
import com.spaceindustry.neoforge.block.components.PressureReliefValveBlock;
import com.spaceindustry.neoforge.block.components.SteamPistonBlock;
import com.spaceindustry.neoforge.network.ClientVisualSyncHandler;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;

import java.util.HashMap;
import java.util.Map;

/**
 * Client-only procedural/spatial audio controller driven from synced snapshots
 * and client-local state (design §6): firebox hum, RPM-synced piston chug,
 * relief whistle, dry-burn crackle and surge stutter.
 *
 * <p>Vanilla sound events are the clean baseline. The registry keys below are
 * the stable configuration points for swapping in CC0 / custom sound assets in
 * a later content pass without changing trigger logic.</p>
 */
public final class ThermalAudioController {
    public static final String KEY_FIREBOX_HUM = "spaceindustry:thermal/firebox_hum";
    public static final String KEY_PISTON_CHUG = "spaceindustry:thermal/piston_chug";
    public static final String KEY_RELIEF_WHISTLE = "spaceindustry:thermal/relief_whistle";
    public static final String KEY_DRY_BURN_CRACKLE = "spaceindustry:thermal/dry_burn_crackle";
    public static final String KEY_SURGE_STUTTER = "spaceindustry:thermal/surge_stutter";

    private static final Map<String, SoundEvent> SOUND_REGISTRY = Map.of(
            KEY_FIREBOX_HUM, SoundEvents.FIRE_AMBIENT,
            KEY_PISTON_CHUG, SoundEvents.PISTON_CONTRACT,
            KEY_RELIEF_WHISTLE, SoundEvents.NOTE_BLOCK_FLUTE.value(),
            KEY_DRY_BURN_CRACKLE, SoundEvents.FURNACE_FIRE_CRACKLE,
            KEY_SURGE_STUTTER, SoundEvents.PISTON_EXTEND
    );
    private static final Map<AudioKey, Long> LAST_PLAYED = new HashMap<>();
    private static final double MAX_AUDIO_DISTANCE_SQ = 32.0 * 32.0;
    private static final int MAX_TRACKED_AUDIO_KEYS = 256;
    private static final long AUDIO_PRUNE_INTERVAL_TICKS = 200L;
    private static final long AUDIO_STALE_TICKS = 600L;

    private record AudioKey(ResourceKey<Level> dimension, String key, long pos) {
    }

    private ThermalAudioController() {
    }

    /** Resolves the configured sound key to its baseline vanilla sound event. */
    public static SoundEvent soundFor(String key) {
        return SOUND_REGISTRY.getOrDefault(key, SoundEvents.FIRE_AMBIENT);
    }

    public static Map<String, SoundEvent> soundRegistry() {
        return SOUND_REGISTRY;
    }

    public static void clearAll() {
        LAST_PLAYED.clear();
    }

    public static void clearDimension(ResourceKey<Level> dimension) {
        if (dimension == null) {
            return;
        }
        LAST_PLAYED.keySet().removeIf(key -> dimension.equals(key.dimension()));
    }

    public static void tick(ClientLevel level, LocalPlayer player) {
        if (level == null || player == null) {
            return;
        }
        ResourceKey<Level> dim = level.dimension();
        long gameTime = level.getGameTime();
        if ((gameTime % AUDIO_PRUNE_INTERVAL_TICKS) == 0L || LAST_PLAYED.size() > MAX_TRACKED_AUDIO_KEYS) {
            pruneStaleEntries(dim, gameTime);
        }
        for (ClientVisualSyncHandler.LoopSnapshot loop : ClientVisualSyncHandler.loops(dim)) {
            if (loop.frozen()) {
                continue;
            }
            for (BlockPos port : loop.portCells()) {
                if (!level.isLoaded(port)) {
                    continue;
                }
                var state = level.getBlockState(port);
                if (state.getBlock() instanceof SteamPistonBlock) {
                    if (loop.rpm() > 1.0) {
                        // Two exhaust strokes (TDC + BDC) per revolution = 600 / RPM ticks per chug.
                        long interval = Math.max(3L, Math.min(24L,
                                Math.round(600.0 / Math.max(1.0, loop.rpm()))));
                        float pitch = 0.55f + (float) Math.min(1.0, loop.rpm() / 256.0) * 0.5f;
                        playAt(level, player, port, KEY_PISTON_CHUG, 0.55f, pitch, interval, gameTime);
                    }
                    if (loop.surging()) {
                        playAt(level, player, port, KEY_SURGE_STUTTER, 0.5f, 0.45f, 9L, gameTime);
                    }
                } else if (state.getBlock() instanceof PressureReliefValveBlock) {
                    if (loop.reliefActive()) {
                        float pitch = 1.55f + 0.12f * (float) Math.sin(gameTime * 0.5);
                        playAt(level, player, port, KEY_RELIEF_WHISTLE, 0.75f, pitch, 10L, gameTime);
                    }
                } else if (loop.dryBurn() && state.getBlock() instanceof EvaporatorCasingBlock) {
                    playAt(level, player, port, KEY_DRY_BURN_CRACKLE, 0.55f, 1.35f, 7L, gameTime);
                }
            }
        }
        if ((gameTime & 9L) == 0L) {
            tickFireboxAudio(level, player, gameTime);
        }
    }

    private static void tickFireboxAudio(ClientLevel level, LocalPlayer player, long gameTime) {
        int pcx = player.blockPosition().getX() >> 4;
        int pcz = player.blockPosition().getZ() >> 4;
        for (int cx = pcx - 2; cx <= pcx + 2; cx++) {
            for (int cz = pcz - 2; cz <= pcz + 2; cz++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) {
                    continue;
                }
                for (var entry : chunk.getBlockEntities().entrySet()) {
                    BlockEntity be = entry.getValue();
                    if (!(be instanceof FireboxGrateBlockEntity firebox)) {
                        continue;
                    }
                    if (firebox.fireboxState().activeFuel() == FuelType.NONE) {
                        continue;
                    }
                    BlockPos pos = entry.getKey();
                    playAt(level, player, pos, KEY_FIREBOX_HUM, 0.35f, 0.7f, 35L, gameTime);
                    if (firebox.fireboxState().isSmothered()) {
                        playAt(level, player, pos, KEY_DRY_BURN_CRACKLE, 0.35f, 1.1f, 14L, gameTime);
                    }
                }
            }
        }
    }

    private static void playAt(ClientLevel level, LocalPlayer player, BlockPos pos, String key,
                               float volume, float pitch, long minIntervalTicks, long gameTime) {
        double x = pos.getX() + 0.5;
        double y = pos.getY() + 0.5;
        double z = pos.getZ() + 0.5;
        if (player.distanceToSqr(x, y, z) > MAX_AUDIO_DISTANCE_SQ) {
            return;
        }
        AudioKey audioKey = new AudioKey(level.dimension(), key, pos.asLong());
        Long last = LAST_PLAYED.get(audioKey);
        if (last != null && gameTime >= last && gameTime - last < minIntervalTicks) {
            return;
        }
        LAST_PLAYED.put(audioKey, gameTime);
        level.playLocalSound(x, y, z, soundFor(key), SoundSource.BLOCKS, volume, pitch, false);
    }

    private static void pruneStaleEntries(ResourceKey<Level> dimension, long gameTime) {
        LAST_PLAYED.entrySet().removeIf(entry -> {
            AudioKey key = entry.getKey();
            long last = entry.getValue();
            return !key.dimension().equals(dimension)
                    || gameTime < last
                    || gameTime - last > AUDIO_STALE_TICKS;
        });
    }
}
