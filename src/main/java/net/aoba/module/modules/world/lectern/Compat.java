package net.aoba.module.modules.world.lectern;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.component.SwingAnimation;

/** Version-specific calls, all in one place. Written for Minecraft 26.3 only. */
public final class Compat {
    private Compat() {}
    public static Screen screen(Minecraft mc) { return mc.gui.screen(); }
    public static void setScreen(Minecraft mc, Screen s) { mc.gui.setScreen(s); }
    public static void swing(Minecraft mc, InteractionHand hand) { mc.player.swing(hand, SwingAnimation.DEFAULT, true); }
    public static void tell(Minecraft mc, String text) {
        System.out.println("PROBE chat: " + text);
        if (mc.player != null) mc.player.sendSystemMessage(Component.literal("[Lectern Roller] " + text));
    }
    /** Short text above the hotbar. */
    public static void setOverlay(Minecraft mc, String text) { mc.gui.hud.setOverlayMessage(Component.literal(text), false); }
}
