package com.spaceindustry.neoforge.compat.temperature;

import com.mojang.logging.LogUtils;
import com.spaceindustry.core.spatial.RoomStatus;
import com.spaceindustry.neoforge.state.RoomWorldManager;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.neoforged.fml.ModList;

public final class TemperatureCompatBootstrap {
    private TemperatureCompatBootstrap() {}

    public static void init() {
        register("cold_sweat", ColdSweatBridge::register);
        register("toughasnails", ToughAsNailsBridge::register);
    }

    static double roomDeltaC(Level level, BlockPos pos) {
        if (!(level instanceof ServerLevel server) || !server.isLoaded(pos)) {
            return 0.0;
        }
        var manager = RoomWorldManager.get(server);
        var room = manager.roomAt(pos);
        return room != null && !room.frozen && room.status == RoomStatus.CLOSED
                ? room.lastTempC - manager.params().ambientTempC() : 0.0;
    }

    private static void register(String mod, Registration registration) {
        if (ModList.get().isLoaded(mod)) {
            try {
                registration.run();
            } catch (ReflectiveOperationException | LinkageError | RuntimeException error) {
                LogUtils.getLogger().warn("Space Industry temperature bridge unavailable for {}: {}", mod, error.toString());
            }
        }
    }

    @FunctionalInterface
    private interface Registration {
        void run() throws ReflectiveOperationException;
    }
}
