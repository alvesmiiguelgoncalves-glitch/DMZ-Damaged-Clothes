package com.dmzdamagedclothes;

import net.minecraftforge.common.ForgeConfigSpec;

/** Config de cliente: config/dmz_damaged_clothes-client.toml. */
public final class DamagedConfig {

    public static final ForgeConfigSpec SPEC;
    public static final ForgeConfigSpec.BooleanValue PARTICLES;
    public static final ForgeConfigSpec.IntValue MAX_PARTICLES;

    static {
        ForgeConfigSpec.Builder b = new ForgeConfigSpec.Builder();
        PARTICLES = b.comment("Particulas de pixel que caem da roupa quando ela rasga.").define("particles", true);
        MAX_PARTICLES = b.comment("Maximo de particulas por mudanca de fase de uma peca.").defineInRange("maxParticlesPerChange", 40, 1, 400);
        SPEC = b.build();
    }

    private DamagedConfig() {
    }
}
