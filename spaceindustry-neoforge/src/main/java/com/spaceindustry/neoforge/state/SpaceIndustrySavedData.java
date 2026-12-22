package com.spaceindustry.neoforge.state;

import com.mojang.logging.LogUtils;
import com.spaceindustry.core.spatial.RoomStatus;
import com.spaceindustry.core.world.VoxelPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.saveddata.SavedData;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Persistent room thermal & topology state backed by Minecraft 1.21.1 {@link SavedData}.
 *
 * <p>Schema version 2 adds persistent {@link PersistedSteamLoop} entries and enforces
 * the v0.5 new-world-only policy: any save without {@code schemaVersion == 2} logs a
 * warning and its obsolete v0.4 data is discarded cleanly instead of migrated.</p>
 */
public final class SpaceIndustrySavedData extends SavedData {
    public static final String DATA_NAME = "spaceindustry_rooms";
    public static final int SCHEMA_VERSION = 2;
    private static final Logger LOGGER = LogUtils.getLogger();

    public static final SavedData.Factory<SpaceIndustrySavedData> FACTORY = new SavedData.Factory<>(
            SpaceIndustrySavedData::new,
            SpaceIndustrySavedData::load
    );

    public record PersistedRoom(
            String roomId,
            RoomStatus status,
            double storedHeatU,
            double exposedConductance,
            VoxelPos anchor,
            Set<VoxelPos> voxels,
            boolean needsReloadVerification
    ) {
    }

    /**
     * Exact persistent snapshot of one steam loop. Mirrors the authoritative
     * {@code SteamLoopState} inventory and topology identity so loops can be
     * restored across chunk unloads and world saves without losing M/U.
     */
    public record PersistedSteamLoop(
            String loopId,
            long generation,
            Set<VoxelPos> portCells,
            Set<VoxelPos> chamberCells,
            Set<Long> requiredChunks,
            double waterKg,
            double condKg,
            double highKg,
            double lowKg,
            double highU,
            double lowU,
            double highVol,
            double lowVol,
            double pendingReturnKg,
            long lastCommitNonce
    ) {
        public PersistedSteamLoop {
            Objects.requireNonNull(loopId, "loopId");
            portCells = portCells == null ? Set.of() : Set.copyOf(portCells);
            chamberCells = chamberCells == null ? Set.of() : Set.copyOf(chamberCells);
            requiredChunks = requiredChunks == null ? Set.of() : Set.copyOf(requiredChunks);
        }
    }

    private final List<PersistedRoom> rooms = new ArrayList<>();
    private final List<PersistedSteamLoop> steamLoops = new ArrayList<>();
    private final int schemaVersion = SCHEMA_VERSION;
    private boolean discardedLegacySave;
    private double totalConstructionHeat;
    private double totalBreachHeat;
    private double totalOpenExhaustKg;
    private double totalOrphanLiquidKg;
    private double totalEnvLoss;
    private double totalDuctLoss;
    private double totalInjectedHeat;
    private double fuelHeat;
    private double productionHeat;

    public int schemaVersion() {
        return schemaVersion;
    }

    public boolean discardedLegacySave() {
        return discardedLegacySave;
    }

    public double fuelHeat() { return fuelHeat; }
    public double productionHeat() { return productionHeat; }
    public void addFuelHeat(double heat) { fuelHeat += heat; setDirty(); }
    public void addProductionHeat(double heat) { productionHeat += heat; setDirty(); }

    public List<PersistedRoom> rooms() {
        return rooms;
    }

    public void replaceRooms(List<PersistedRoom> updated) {
        rooms.clear();
        rooms.addAll(updated);
        setDirty();
    }

    public List<PersistedSteamLoop> steamLoops() {
        return steamLoops;
    }

    public void replaceSteamLoops(List<PersistedSteamLoop> updated) {
        steamLoops.clear();
        steamLoops.addAll(updated);
        setDirty();
    }

    public double totalConstructionHeat() {
        return totalConstructionHeat;
    }

    public void addConstructionHeat(double value) {
        this.totalConstructionHeat += value;
        setDirty();
    }

    public double totalBreachHeat() {
        return totalBreachHeat;
    }

    public void addBreachHeat(double value) {
        this.totalBreachHeat += value;
        setDirty();
    }

    public double totalOpenExhaustKg() {
        return totalOpenExhaustKg;
    }

    public void addOpenExhaustKg(double value) {
        this.totalOpenExhaustKg += value;
        setDirty();
    }

    public double totalOrphanLiquidKg() {
        return totalOrphanLiquidKg;
    }

    public void addOrphanLiquidKg(double value) {
        this.totalOrphanLiquidKg += value;
        setDirty();
    }

    public double totalEnvLoss() {
        return totalEnvLoss;
    }

    public void addEnvLoss(double value) {
        this.totalEnvLoss += value;
        setDirty();
    }

    public double totalDuctLoss() {
        return totalDuctLoss;
    }

    public void addDuctLoss(double value) {
        this.totalDuctLoss += value;
        setDirty();
    }

    public double totalInjectedHeat() {
        return totalInjectedHeat;
    }

    public void addInjectedHeat(double value) {
        this.totalInjectedHeat += value;
        setDirty();
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt("schemaVersion", SCHEMA_VERSION);
        tag.putDouble("constructionHeat", totalConstructionHeat);
        tag.putDouble("breachHeat", totalBreachHeat);
        tag.putDouble("openExhaustKg", totalOpenExhaustKg);
        tag.putDouble("orphanLiquidKg", totalOrphanLiquidKg);
        tag.putDouble("envLoss", totalEnvLoss);
        tag.putDouble("ductLoss", totalDuctLoss);
        tag.putDouble("injectedHeat", totalInjectedHeat);
        tag.putDouble("fuelHeat", fuelHeat);
        tag.putDouble("productionHeat", productionHeat);

        ListTag list = new ListTag();
        for (PersistedRoom r : rooms) {
            CompoundTag rt = new CompoundTag();
            rt.putString("id", r.roomId());
            rt.putString("status", r.status().name());
            rt.putDouble("storedHeatU", r.storedHeatU());
            rt.putDouble("exposedG", r.exposedConductance());
            rt.putLong("anchor", r.anchor().asLong());
            long[] packed = new long[r.voxels().size()];
            int idx = 0;
            for (VoxelPos v : r.voxels()) {
                packed[idx++] = v.asLong();
            }
            rt.putLongArray("voxels", packed);
            list.add(rt);
        }
        tag.put("rooms", list);

        ListTag loopList = new ListTag();
        for (PersistedSteamLoop loop : steamLoops) {
            CompoundTag lt = new CompoundTag();
            lt.putString("loopId", loop.loopId());
            lt.putLong("generation", loop.generation());
            lt.putLong("lastCommitNonce", loop.lastCommitNonce());
            lt.putLongArray("portCells", packVoxels(loop.portCells()));
            lt.putLongArray("chamberCells", packVoxels(loop.chamberCells()));
            lt.putLongArray("requiredChunks", packChunks(loop.requiredChunks()));
            lt.putDouble("waterKg", loop.waterKg());
            lt.putDouble("condKg", loop.condKg());
            lt.putDouble("highKg", loop.highKg());
            lt.putDouble("lowKg", loop.lowKg());
            lt.putDouble("highU", loop.highU());
            lt.putDouble("lowU", loop.lowU());
            lt.putDouble("highVol", loop.highVol());
            lt.putDouble("lowVol", loop.lowVol());
            lt.putDouble("pendingReturnKg", loop.pendingReturnKg());
            loopList.add(lt);
        }
        tag.put("steamLoops", loopList);
        return tag;
    }

    public static SpaceIndustrySavedData load(CompoundTag tag, HolderLookup.Provider registries) {
        int foundVersion = tag.getInt("schemaVersion");
        if (foundVersion != SCHEMA_VERSION) {
            SpaceIndustrySavedData discarded = new SpaceIndustrySavedData();
            discarded.discardedLegacySave = true;
            discarded.setDirty();
            LOGGER.warn(
                    "Discarding legacy Space Industry saved data (found schemaVersion={}, required schemaVersion={}). "
                            + "v0.5 requires a new world; obsolete v0.4 rooms and machines are not migrated.",
                    foundVersion, SCHEMA_VERSION);
            return discarded;
        }

        SpaceIndustrySavedData data = new SpaceIndustrySavedData();
        data.totalConstructionHeat = tag.getDouble("constructionHeat");
        data.totalBreachHeat = tag.getDouble("breachHeat");
        data.totalOpenExhaustKg = tag.getDouble("openExhaustKg");
        data.totalOrphanLiquidKg = tag.getDouble("orphanLiquidKg");
        data.totalEnvLoss = tag.getDouble("envLoss");
        data.totalDuctLoss = tag.getDouble("ductLoss");
        data.totalInjectedHeat = tag.getDouble("injectedHeat");
        data.fuelHeat = tag.getDouble("fuelHeat");
        data.productionHeat = tag.getDouble("productionHeat");

        ListTag list = tag.getList("rooms", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag rt = list.getCompound(i);
            String id = rt.getString("id");
            RoomStatus status;
            try {
                status = RoomStatus.valueOf(rt.getString("status"));
            } catch (IllegalArgumentException e) {
                status = RoomStatus.PENDING_UNLOADED;
            }
            double stored = rt.getDouble("storedHeatU");
            double exposedG = rt.getDouble("exposedG");
            VoxelPos anchor = VoxelPos.fromLong(rt.getLong("anchor"));
            long[] packed = rt.getLongArray("voxels");
            Set<VoxelPos> voxels = new HashSet<>(packed.length * 2 + 1);
            for (long p : packed) {
                voxels.add(VoxelPos.fromLong(p));
            }
            data.rooms.add(new PersistedRoom(id, status, stored, exposedG, anchor, Set.copyOf(voxels), true));
        }

        ListTag loopList = tag.getList("steamLoops", Tag.TAG_COMPOUND);
        for (int i = 0; i < loopList.size(); i++) {
            CompoundTag lt = loopList.getCompound(i);
            String loopId = lt.getString("loopId");
            if (loopId.isBlank()) {
                LOGGER.warn("Ignoring persisted steam loop without a loopId at index {}", i);
                continue;
            }
            data.steamLoops.add(new PersistedSteamLoop(
                    loopId,
                    lt.getLong("generation"),
                    unpackVoxels(lt.getLongArray("portCells")),
                    unpackVoxels(lt.getLongArray("chamberCells")),
                    unpackChunks(lt.getLongArray("requiredChunks")),
                    lt.getDouble("waterKg"),
                    lt.getDouble("condKg"),
                    lt.getDouble("highKg"),
                    lt.getDouble("lowKg"),
                    lt.getDouble("highU"),
                    lt.getDouble("lowU"),
                    lt.getDouble("highVol"),
                    lt.getDouble("lowVol"),
                    lt.getDouble("pendingReturnKg"),
                    lt.getLong("lastCommitNonce")
            ));
        }
        return data;
    }

    private static long[] packVoxels(Set<VoxelPos> cells) {
        long[] packed = new long[cells.size()];
        int idx = 0;
        for (VoxelPos pos : cells) {
            packed[idx++] = pos.asLong();
        }
        return packed;
    }

    private static Set<VoxelPos> unpackVoxels(long[] packed) {
        Set<VoxelPos> cells = new HashSet<>(packed.length * 2 + 1);
        for (long value : packed) {
            cells.add(VoxelPos.fromLong(value));
        }
        return Set.copyOf(cells);
    }

    private static long[] packChunks(Set<Long> chunks) {
        long[] packed = new long[chunks.size()];
        int idx = 0;
        for (Long chunk : chunks) {
            packed[idx++] = chunk;
        }
        return packed;
    }

    private static Set<Long> unpackChunks(long[] packed) {
        Set<Long> chunks = new HashSet<>(packed.length * 2 + 1);
        for (long value : packed) {
            chunks.add(value);
        }
        return Set.copyOf(chunks);
    }
}
