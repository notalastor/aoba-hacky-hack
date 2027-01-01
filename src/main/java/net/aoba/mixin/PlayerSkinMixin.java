package net.aoba.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import net.aoba.module.modules.render.Privacy;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.world.entity.player.PlayerSkin;

@Mixin(AbstractClientPlayer.class)
public class PlayerSkinMixin {
	@Inject(method = "getSkin", at = @At("HEAD"), cancellable = true)
	private void aoba$plainSkin(CallbackInfoReturnable<PlayerSkin> cir) {
		if (Privacy.hidesSkins())
			cir.setReturnValue(DefaultPlayerSkin.getDefaultSkin());
	}
}
