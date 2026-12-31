package net.aoba.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.aoba.gui.theme.VanillaSkin;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractSelectionList;
import net.minecraft.client.gui.layouts.LayoutElement;

/** The selected world, server or entry gets the client's frame. */
@Mixin(AbstractSelectionList.class)
public class SelectionListMixin {

	@Inject(method = "extractSelection", at = @At("HEAD"), cancellable = true)
	private void themeSelection(GuiGraphicsExtractor graphics, @Coerce LayoutElement entry, int color,
			CallbackInfo ci) {
		VanillaSkin.panel(graphics, entry.getX(), entry.getY(), entry.getWidth(), entry.getHeight(), true, false, true,
				1);
		ci.cancel();
	}
}
