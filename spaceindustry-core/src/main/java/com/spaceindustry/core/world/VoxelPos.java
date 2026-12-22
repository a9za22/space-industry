package com.spaceindustry.core.world;

public record VoxelPos(int x, int y, int z) implements Comparable<VoxelPos> {
    public VoxelPos offset(Direction6 dir) {
        return new VoxelPos(x + dir.dx(), y + dir.dy(), z + dir.dz());
    }

    public VoxelPos offset(int dx, int dy, int dz) {
        return new VoxelPos(x + dx, y + dy, z + dz);
    }

    public int chunkX() {
        return Math.floorDiv(x, 16);
    }

    public int chunkZ() {
        return Math.floorDiv(z, 16);
    }

    /**
     * Minecraft-compatible 26/12/26 bit packing for fast NBT storage.
     */
    public long asLong() {
        long lx = ((long) x) & 0x3FFFFFFL;
        long lz = ((long) z) & 0x3FFFFFFL;
        long ly = ((long) y) & 0xFFFL;
        return (lx << 38) | (lz << 12) | ly;
    }

    public static VoxelPos fromLong(long packed) {
        int x = (int) (packed >> 38);
        int z = (int) ((packed << 26) >> 38);
        int y = (int) ((packed << 52) >> 52);
        return new VoxelPos(x, y, z);
    }

    @Override
    public int compareTo(VoxelPos other) {
        int cx = Integer.compare(this.x, other.x);
        if (cx != 0) {
            return cx;
        }
        int cy = Integer.compare(this.y, other.y);
        if (cy != 0) {
            return cy;
        }
        return Integer.compare(this.z, other.z);
    }
}
