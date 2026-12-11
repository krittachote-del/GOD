package com.example.yinyang.client;

import com.example.yinyang.YinYangMod;
import com.example.yinyang.entity.GodEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * While GOD is near, the fog and horizon turn a deep red. This only tints the fog colour,
 * so the sky dome itself stays as it is.
 */
@Mod.EventBusSubscriber(modid = YinYangMod.MODID, value = Dist.CLIENT)
public class GodSkyEvents {

    @SubscribeEvent
    public static void onFogColor(ViewportEvent.ComputeFogColor event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            return;
        }
        Vec3 p = mc.player.position();
        AABB box = new AABB(p.x - 160, p.y - 160, p.z - 160, p.x + 160, p.y + 160, p.z + 160);
        if (!mc.level.getEntitiesOfClass(GodEntity.class, box).isEmpty()) {
            event.setRed(0.50F);
            event.setGreen(0.02F);
            event.setBlue(0.04F);
        }
    }
}
