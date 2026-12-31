package net.aoba.mixin.sodium;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.aoba.gui.theme.VanillaSkin;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

/** Gives Sodium's video settings the client's design and colours. */
@Mixin(targets = "net.caffeinemc.mods.sodium.client.gui.widgets.AbstractWidget")
public class SodiumGuiWidgetMixin {
	@Inject(method = "drawRect", at = @At("HEAD"), cancellable = true)
	private void aoba$rect(GuiGraphicsExtractor graphics, int x1, int y1, int x2, int y2, int color, CallbackInfo ci) {
		VanillaSkin.sodiumRect(graphics, x1, y1, x2, y2, color);
		ci.cancel();
	}

	@ModifyVariable(method = "drawBorder", at = @At("HEAD"), argsOnly = true, ordinal = 4)
	private int aoba$border(int color, GuiGraphicsExtractor graphics, int x1, int y1, int x2, int y2) {
		return VanillaSkin.sodiumAccent(color, x1, y1);
	}

	@ModifyVariable(method = "drawString(Lnet/minecraft/client/gui/GuiGraphicsExtractor;Ljava/lang/String;III)V", at = @At("HEAD"), argsOnly = true, ordinal = 2)
	private int aoba$text(int color, GuiGraphicsExtractor graphics, String text, int x, int y) {
		return VanillaSkin.sodiumAccent(color, x, y);
	}

	@ModifyVariable(method = "drawString(Lnet/minecraft/client/gui/GuiGraphicsExtractor;Lnet/minecraft/network/chat/Component;III)V", at = @At("HEAD"), argsOnly = true, ordinal = 2)
	private int aoba$component(int color, GuiGraphicsExtractor graphics, Component text, int x, int y) {
		return VanillaSkin.sodiumAccent(color, x, y);
	}
}
