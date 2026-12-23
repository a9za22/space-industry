package com.spaceindustry.neoforge.config;

import net.neoforged.neoforge.common.ModConfigSpec;

public final class SpaceIndustryConfig {
    public static final ModConfigSpec SPEC;
    public static final ModConfigSpec.BooleanValue DISABLE_VANILLA_BLAZE_BOILERS;

    static {
        ModConfigSpec.Builder builder = new ModConfigSpec.Builder();
        DISABLE_VANILLA_BLAZE_BOILERS = builder
                .comment("Exclude Create Blaze Burners from steam boiler heating.")
                .define("disableVanillaBlazeBoilers", false);
        SPEC = builder.build();
    }

    private SpaceIndustryConfig() {}
}
