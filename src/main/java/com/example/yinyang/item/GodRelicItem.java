package com.example.yinyang.item;

import com.example.yinyang.god.GodCore;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/**
 * First use awakens GOD where you stand. Second use, while GOD is awake, starts THE END.
 * After THE END, GOD cannot be awakened again until the server restarts.
 */
public class GodRelicItem extends Item {

    public GodRelicItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        if (level instanceof ServerLevel server) {
            if (GodCore.isActive()) {
                GodCore.beginTheEnd();
            } else {
                GodCore.activate(server, player.position());
            }
        }
        return InteractionResultHolder.sidedSuccess(player.getItemInHand(hand), level.isClientSide);
    }
}
