package com.spaceindustry.neoforge.compat.temperature;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;

import java.lang.reflect.Proxy;

final class ToughAsNailsBridge {
    private ToughAsNailsBridge() {}

    static void register() throws ReflectiveOperationException {
        Class<?> modifier = Class.forName("toughasnails.api.temperature.IPositionalTemperatureModifier");
        Class<?> helper = Class.forName("toughasnails.api.temperature.TemperatureHelper");
        Class<?> temperatureLevel = Class.forName("toughasnails.api.temperature.TemperatureLevel");
        var increment = temperatureLevel.getMethod("increment", int.class);
        Object bridge = Proxy.newProxyInstance(modifier.getClassLoader(), new Class<?>[]{modifier},
                (proxy, method, args) -> switch (method.getName()) {
                    case "modify" -> {
                        double delta = TemperatureCompatBootstrap.roomDeltaC((Level) args[0], (BlockPos) args[1]);
                        int shift = (int) Math.max(-2, Math.min(2, delta / 15.0));
                        yield shift == 0 ? args[2] : increment.invoke(args[2], shift);
                    }
                    case "equals" -> proxy == args[0];
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "toString" -> "Space Industry room temperature modifier";
                    default -> throw new UnsupportedOperationException(method.toString());
                });
        helper.getMethod("registerPositionalTemperatureModifier", modifier).invoke(null, bridge);
    }
}
