package com.example.yinyang.network;

import net.minecraft.world.phys.Vec3;

/** The client's copy of GOD's state. Set by GodStatePacket, read by the fog tint. */
public final class ClientGodState {
    public static volatile boolean active = false;
    public static volatile boolean voidMode = false;
    public static volatile Vec3 pos = Vec3.ZERO;

    private ClientGodState() {
    }

    public static void set(boolean on, boolean voidOn, double x, double y, double z) {
        pos = new Vec3(x, y, z);
        active = on;
        voidMode = voidOn;
    }
}
