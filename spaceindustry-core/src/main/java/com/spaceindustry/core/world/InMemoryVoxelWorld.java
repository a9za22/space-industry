package com.spaceindustry.core.world;

import com.spaceindustry.core.config.MaterialTier;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Pure Java voxel world for Stage 0 tests and offline benchmarks.
 */
public final class InMemoryVoxelWorld implements WorldView {
    private static final class Cell {
        CellKind kind = CellKind.INTERIOR_AIR;
        MaterialTier tier = MaterialTier.T2;
        boolean unclassified;
        boolean doorOpen;
        boolean primaryDoorHalf = true;
        Direction6 facing = Direction6.EAST;
        double grilleOpening;
        DeviceRole role = DeviceRole.NONE;
        boolean skylightGlass;
    }

    private final Map<VoxelPos, Cell> cells = new HashMap<>();
    private final Set<Long> unloadedChunks = new HashSet<>();
    private int minY = -64;
    private int maxY = 64;

    private Cell cell(VoxelPos pos) {
        return cells.computeIfAbsent(pos, ignored -> new Cell());
    }

    public void setChunkLoaded(int chunkX, int chunkZ, boolean loaded) {
        long key = (((long) chunkX) << 32) | (chunkZ & 0xFFFFFFFFL);
        if (loaded) {
            unloadedChunks.remove(key);
        } else {
            unloadedChunks.add(key);
        }
    }

    public void setAir(VoxelPos pos) {
        cells.remove(pos);
    }

    public void setCellKind(VoxelPos pos, CellKind kind) {
        cell(pos).kind = kind;
    }

    public void setSolid(VoxelPos pos, MaterialTier tier, boolean unclassified) {
        Cell c = cell(pos);
        c.kind = CellKind.SOLID_WALL;
        c.tier = tier;
        c.unclassified = unclassified;
        c.skylightGlass = false;
    }

    public void setSkylightGlass(VoxelPos pos, MaterialTier tier) {
        Cell c = cell(pos);
        c.kind = CellKind.SOLID_WALL;
        c.tier = tier;
        c.unclassified = false;
        c.skylightGlass = true;
    }

    public void setDoor(VoxelPos pos, boolean open, boolean primaryHalf) {
        Cell c = cell(pos);
        c.kind = CellKind.DOOR;
        c.tier = MaterialTier.T3;
        c.doorOpen = open;
        c.primaryDoorHalf = primaryHalf;
    }

    public void setDevice(VoxelPos pos, DeviceRole role) {
        Cell c = cell(pos);
        c.kind = CellKind.INTERIOR_DEVICE_OR_STORAGE;
        c.role = role;
    }

    public void setGrille(VoxelPos pos, Direction6 axis, double opening) {
        Cell c = cell(pos);
        c.kind = CellKind.GRILLE;
        c.tier = MaterialTier.T4;
        c.facing = axis;
        c.grilleOpening = opening;
    }

    public void setDuct(VoxelPos pos) {
        Cell c = cell(pos);
        c.kind = CellKind.DUCT;
        c.tier = MaterialTier.T4;
    }

    public void setHopper(VoxelPos pos, Direction6 facing) {
        Cell c = cell(pos);
        c.kind = CellKind.HOPPER;
        c.facing = facing;
        c.role = DeviceRole.HOPPER;
    }

    @Override
    public boolean isChunkLoaded(int chunkX, int chunkZ) {
        long key = (((long) chunkX) << 32) | (chunkZ & 0xFFFFFFFFL);
        return !unloadedChunks.contains(key);
    }

    @Override
    public CellKind getCellKind(VoxelPos pos) {
        Cell c = cells.get(pos);
        return c == null ? CellKind.INTERIOR_AIR : c.kind;
    }

    @Override
    public MaterialTier getWallTier(VoxelPos pos) {
        Cell c = cells.get(pos);
        return c == null ? MaterialTier.T2 : c.tier;
    }

    @Override
    public boolean isUnclassifiedFallback(VoxelPos pos) {
        Cell c = cells.get(pos);
        return c != null && c.unclassified;
    }

    @Override
    public boolean isDoorOpen(VoxelPos pos) {
        Cell c = cells.get(pos);
        return c != null && c.doorOpen;
    }

    @Override
    public boolean isPrimaryDoorHalf(VoxelPos pos) {
        Cell c = cells.get(pos);
        return c != null && c.primaryDoorHalf;
    }

    @Override
    public Direction6 getHopperFacing(VoxelPos pos) {
        Cell c = cells.get(pos);
        return c == null ? Direction6.DOWN : c.facing;
    }

    @Override
    public double getGrilleOpening(VoxelPos pos) {
        Cell c = cells.get(pos);
        return c == null ? 0.0 : c.grilleOpening;
    }

    @Override
    public Direction6 getGrilleAxis(VoxelPos pos) {
        Cell c = cells.get(pos);
        return c == null ? Direction6.EAST : c.facing;
    }

    @Override
    public DeviceRole getDeviceRole(VoxelPos pos) {
        Cell c = cells.get(pos);
        return c == null ? DeviceRole.NONE : c.role;
    }

    @Override
    public boolean isSkylightGlass(VoxelPos pos) {
        Cell c = cells.get(pos);
        return c != null && c.skylightGlass;
    }

    @Override
    public boolean blocksSkyAbove(VoxelPos pos) {
        Cell c = cells.get(pos);
        if (c == null) {
            return false;
        }
        return c.kind != CellKind.INTERIOR_AIR && !c.skylightGlass;
    }

    @Override
    public int getMinBuildY() {
        return minY;
    }

    @Override
    public int getMaxBuildY() {
        return maxY;
    }
}
