package com.example.yinyang.network;

import com.example.yinyang.YinYangMod;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.simple.SimpleChannel;

public final class GodNetwork {
    private static final String PROTOCOL = "1";

    public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            new ResourceLocation(YinYangMod.MODID, "main"),
            () -> PROTOCOL,
            PROTOCOL::equals,
            PROTOCOL::equals);

    private GodNetwork() {
    }

    public static void register() {
        CHANNEL.registerMessage(0, GodStatePacket.class,
                GodStatePacket::encode, GodStatePacket::decode, GodStatePacket::handle);
    }
}
