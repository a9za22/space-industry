package com.spaceindustry.neoforge.config;

import net.neoforged.neoforge.common.ModConfigSpec;

public final class SpaceIndustryConfig {
    public static final ModConfigSpec SPEC;
    public static final ModConfigSpec.BooleanValue DISABLE_VANILLA_BLAZE_BOILERS;
    public static final ModConfigSpec.BooleanValue REPLACE_BLAZE_BURNER_FOR_BASIN;

    static {
        ModConfigSpec.Builder builder = new ModConfigSpec.Builder();
        DISABLE_VANILLA_BLAZE_BOILERS = builder
                .comment("Exclude Create Blaze Burners from steam boiler heating.")
                .define("disableVanillaBlazeBoilers", false);
        REPLACE_BLAZE_BURNER_FOR_BASIN = builder
                .comment("Replace Create Blaze Burner heat under Basins with conductive plate heat.",
                        "Plates supply heated recipes at 85 C and superheated recipes at 150 C.")
                .define("replaceBlazeBurnerForBasin", false);
        SPEC = builder.build();
    }

    private SpaceIndustryConfig() {}
}
