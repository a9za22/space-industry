package com.spaceindustry.neoforge.state;

import com.spaceindustry.core.spatial.RoomStatus;
import com.spaceindustry.core.world.VoxelPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Persistent room thermal & topology state backed by Minecraft 1.21.1 {@link SavedData}.
 */
public final class SpaceIndustrySavedData extends SavedData {
    public static final String DATA_NAME = "spaceindustry_rooms";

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

    private final List<PersistedRoom> rooms = new ArrayList<>();
    private double totalConstructionHeat;
    private double totalBreachHeat;
    private double totalEnvLoss;
    private double totalDuctLoss;
    private double totalInjectedHeat;
    private double fuelHeat;
    private double productionHeat;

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
        tag.putDouble("constructionHeat", totalConstructionHeat);
        tag.putDouble("breachHeat", totalBreachHeat);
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
        return tag;
    }

    public static SpaceIndustrySavedData load(CompoundTag tag, HolderLookup.Provider registries) {
        SpaceIndustrySavedData data = new SpaceIndustrySavedData();
        data.totalConstructionHeat = tag.getDouble("constructionHeat");
        data.totalBreachHeat = tag.getDouble("breachHeat");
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
        return data;
    }
}
