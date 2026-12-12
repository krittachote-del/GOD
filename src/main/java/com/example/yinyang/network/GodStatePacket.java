package com.example.yinyang.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

public class GodStatePacket {
    private final boolean active;
    private final boolean voidMode;
    private final double x;
    private final double y;
    private final double z;

    public GodStatePacket(boolean active, boolean voidMode, double x, double y, double z) {
        this.active = active;
        this.voidMode = voidMode;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    public static void encode(GodStatePacket p, FriendlyByteBuf buf) {
        buf.writeBoolean(p.active);
        buf.writeBoolean(p.voidMode);
        buf.writeDouble(p.x);
        buf.writeDouble(p.y);
        buf.writeDouble(p.z);
    }

    public static GodStatePacket decode(FriendlyByteBuf buf) {
        return new GodStatePacket(buf.readBoolean(), buf.readBoolean(),
                buf.readDouble(), buf.readDouble(), buf.readDouble());
    }

    public static void handle(GodStatePacket p, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> ClientGodState.set(p.active, p.voidMode, p.x, p.y, p.z));
        ctx.get().setPacketHandled(true);
    }
}
