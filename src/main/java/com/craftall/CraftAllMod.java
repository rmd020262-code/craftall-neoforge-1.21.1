package com.craftall;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;

@Mod(value = CraftAllMod.MODID, dist = Dist.CLIENT)
public class CraftAllMod {
    public static final String MODID = "craftall";

    public CraftAllMod() {
        NeoForge.EVENT_BUS.register(CraftAllClient.class);
    }
}
