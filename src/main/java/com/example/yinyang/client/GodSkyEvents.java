package com.example.yinyang.client;

import com.example.yinyang.YinYangMod;
import com.example.yinyang.network.ClientGodState;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * While GOD is near, the fog turns deep red. After THE END OF WORLD the fog turns black.
 * The sky dome itself is unchanged.
 */
@Mod.EventBusSubscriber(modid = YinYangMod.MODID, value = Dist.CLIENT)
public class GodSkyEvents {

    @SubscribeEvent
    public static void onFogColor(ViewportEvent.ComputeFogColor event) {
        if (!ClientGodState.active) {
            return;
        }
        if (ClientGodState.voidMode) {
            event.setRed(0.0F);
            event.setGreen(0.0F);
            event.setBlue(0.0F);
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) {
            return;
        }
        Vec3 god = ClientGodState.pos;
        if (mc.player.position().distanceTo(god) <= 160.0D) {
            event.setRed(0.50F);
            event.setGreen(0.02F);
            event.setBlue(0.04F);
        }
    }
}
