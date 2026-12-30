package net.aoba.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.aoba.gui.theme.VanillaSkin;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.Hud;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/** Neon on the durability bars in the hotbar. */
@Mixin(Hud.class)
public class SlotDurabilityMixin {

	@Inject(method = "extractSlot", at = @At("TAIL"))
	private void glowBar(GuiGraphicsExtractor graphics, int x, int y, DeltaTracker delta, Player player,
			ItemStack stack, int seed, CallbackInfo ci) {
		VanillaSkin.durability(graphics, stack, x, y);
	}
}
