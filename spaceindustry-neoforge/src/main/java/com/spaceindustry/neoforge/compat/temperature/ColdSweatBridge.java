package com.spaceindustry.neoforge.compat.temperature;

import com.mojang.logging.LogUtils;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.bus.api.Event;
import net.neoforged.neoforge.common.NeoForge;

import java.util.function.Function;

final class ColdSweatBridge {
    private ColdSweatBridge() {}

    static void register() throws ReflectiveOperationException {
        String api = "com.momosoftworks.coldsweat.api.";
        Class<?> biomeModifier = Class.forName(api + "temperature.modifier.BiomeTempModifier");
        Class<?> temperature = Class.forName(api + "util.Temperature");
        Class<?> units = Class.forName(temperature.getName() + "$Units");
        var convert = temperature.getMethod("convert", double.class, units, units, boolean.class);
        double mcUnitsPerDegree = (double) convert.invoke(null, 1.0, units.getField("C").get(null),
                units.getField("MC").get(null), false);
        var post = Class.forName(api + "event.common.temperautre.TempModifierEvent$Calculate$Post").asSubclass(Event.class);
        var modifier = post.getMethod("getModifier");
        var entity = post.getMethod("getEntity");
        var getFunction = post.getMethod("getFunction");
        var setFunction = post.getMethod("setFunction", Function.class);
        NeoForge.EVENT_BUS.addListener(post, event -> {
            try {
                if (!biomeModifier.isInstance(modifier.invoke(event))) {
                    return;
                }
                LivingEntity subject = (LivingEntity) entity.invoke(event);
                double delta = TemperatureCompatBootstrap.roomDeltaC(subject.level(), subject.blockPosition());
                if (delta != 0.0) {
                    @SuppressWarnings("unchecked")
                    Function<Double, Double> original = (Function<Double, Double>) getFunction.invoke(event);
                    Function<Double, Double> adjusted = ambient -> original.apply(ambient) + delta * mcUnitsPerDegree;
                    setFunction.invoke(event, adjusted);
                }
            } catch (ReflectiveOperationException error) {
                LogUtils.getLogger().debug("Cold Sweat room modifier rejected an update", error);
            }
        });
    }
}
