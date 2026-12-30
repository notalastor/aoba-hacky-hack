package net.aoba.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.mojang.renderpearl.api.pipeline.RenderPipeline;

import net.aoba.gui.theme.VanillaSkin;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;

/** Swaps the hotbar and container art for the HUD-coloured versions. */
@Mixin(GuiGraphicsExtractor.class)
public class GuiGraphicsExtractorMixin {

	@Inject(method = "blitSprite(Lcom/mojang/renderpearl/api/pipeline/RenderPipeline;Lnet/minecraft/resources/Identifier;IIII)V", at = @At("HEAD"), cancellable = true)
	private void themeSprite(RenderPipeline pipeline, Identifier sprite, int x, int y, int width, int height,
			CallbackInfo ci) {
		if (VanillaSkin.sprite((GuiGraphicsExtractor) (Object) this, pipeline, sprite, x, y, width, height))
			ci.cancel();
	}

	@Inject(method = "blitSprite(Lcom/mojang/renderpearl/api/pipeline/RenderPipeline;Lnet/minecraft/resources/Identifier;IIIII)V", at = @At("HEAD"), cancellable = true)
	private void themeTintedSprite(RenderPipeline pipeline, Identifier sprite, int x, int y, int width, int height,
			int color, CallbackInfo ci) {
		if (VanillaSkin.sprite((GuiGraphicsExtractor) (Object) this, pipeline, sprite, x, y, width, height))
			ci.cancel();
	}

	@Inject(method = "blit(Lcom/mojang/renderpearl/api/pipeline/RenderPipeline;Lnet/minecraft/resources/Identifier;IIFFIIII)V", at = @At("HEAD"), cancellable = true)
	private void themeContainer(RenderPipeline pipeline, Identifier texture, int x, int y, float u, float v, int width,
			int height, int textureWidth, int textureHeight, CallbackInfo ci) {
		if (VanillaSkin.container((GuiGraphicsExtractor) (Object) this, pipeline, texture, x, y, u, v, width, height,
				textureWidth, textureHeight))
			ci.cancel();
	}

	/** Container titles are dark grey, which cannot be read on the dark panel. */
	@ModifyVariable(method = "text(Lnet/minecraft/client/gui/Font;Lnet/minecraft/util/FormattedCharSequence;IIIZ)V", at = @At("HEAD"), argsOnly = true, ordinal = 2)
	private int lightLabels(int color) {
		return color == 0xFF404040 && Minecraft.getInstance().gui.screen() instanceof AbstractContainerScreen<?>
				? 0xFFF4E9DC
				: color;
	}
}
