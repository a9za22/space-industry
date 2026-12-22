package com.spaceindustry.core.world;

public enum Direction6 {
    NORTH(0, 0, -1, true),
    SOUTH(0, 0, 1, true),
    WEST(-1, 0, 0, true),
    EAST(1, 0, 0, true),
    DOWN(0, -1, 0, false),
    UP(0, 1, 0, false);

    public static final Direction6[] HORIZONTALS = {NORTH, SOUTH, WEST, EAST};

    private final int dx;
    private final int dy;
    private final int dz;
    private final boolean horizontal;

    Direction6(int dx, int dy, int dz, boolean horizontal) {
        this.dx = dx;
        this.dy = dy;
        this.dz = dz;
        this.horizontal = horizontal;
    }

    public int dx() {
        return dx;
    }

    public int dy() {
        return dy;
    }

    public int dz() {
        return dz;
    }

    public boolean isHorizontal() {
        return horizontal;
    }

    public Direction6 opposite() {
        return switch (this) {
            case NORTH -> SOUTH;
            case SOUTH -> NORTH;
            case WEST -> EAST;
            case EAST -> WEST;
            case DOWN -> UP;
            case UP -> DOWN;
        };
    }

    public Direction6[] perpendiculars() {
        return switch (this) {
            case NORTH, SOUTH -> new Direction6[]{WEST, EAST, DOWN, UP};
            case WEST, EAST -> new Direction6[]{NORTH, SOUTH, DOWN, UP};
            case DOWN, UP -> new Direction6[]{NORTH, SOUTH, WEST, EAST};
        };
    }
}
