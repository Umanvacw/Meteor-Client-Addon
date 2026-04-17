package com.example.addon.modules;

import com.example.addon.AddonTemplate;
import meteordevelopment.meteorclient.systems.modules.Module; 
import meteordevelopment.meteorclient.settings.*; 
import meteordevelopment.meteorclient.events.world.TickEvent; 
import meteordevelopment.orbit.EventHandler; 
import net.minecraft.network.packet.c2s.play.RenameItemC2SPacket; 
import net.minecraft.screen.AnvilScreenHandler; 
import net.minecraft.screen.slot.SlotActionType;
public class AnvilNamer extends Module {
    private final Setting<String> name = settings.getDefaultGroup().add(new StringSetting.Builder().name("custom-name").build());
    private boolean space;
    public AnvilNamer() { super(AddonTemplate.CATEGORY, "anvil-namer", "铁砧极速命名循环"); }
    @Override public void onActivate() { space = false; }
    @EventHandler private void onTick(TickEvent.Pre e) {
        if (mc.player == null || !(mc.player.currentScreenHandler instanceof AnvilScreenHandler h)) return;
        if (h.getSlot(0).getStack().isEmpty()) { if (!h.getCursorStack().isEmpty()) mc.interactionManager.clickSlot(h.syncId, 0, 0, SlotActionType.PICKUP, mc.player); return; }
        if (h.getSlot(2).getStack().isEmpty()) { mc.player.networkHandler.sendPacket(new RenameItemC2SPacket(name.get() + (space ? " " : ""))); space = !space; }
        mc.interactionManager.clickSlot(h.syncId, 2, 0, SlotActionType.PICKUP, mc.player);
    }
}
