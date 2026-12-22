package com.spaceindustry.neoforge.demo;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

/**
 * Minimal stub retained until Task 13 replaces the retired v0.4 First Fire
 * layout with the v0.5 《初燃·蒸汽双房》 construct.
 */
record FirstFireLayout(ServerLevel level, BlockPos origin) {
    String obstruction() {
        return "《初燃·蒸汽双房》示范布局将在 v0.5 后续任务中重建";
    }

    void build() {
        // Intentionally empty until Task 13 supplies the v0.5 scenario.
    }
}