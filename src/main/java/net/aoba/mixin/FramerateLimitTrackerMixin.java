package net.aoba.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.mojang.blaze3d.platform.FramerateLimitTracker;

import net.aoba.Aoba;
import net.aoba.module.modules.render.FocusFps;
import net.minecraft.client.Minecraft;

@Mixin(FramerateLimitTracker.class)
public class FramerateLimitTrackerMixin {
	@Inject(at = @At("RETURN"), method = "getFramerateLimit", cancellable = true)
	private void onGetFramerateLimit(CallbackInfoReturnable<Integer> cir) {
		if (Aoba.getInstance() == null || Aoba.getInstance().moduleManager == null)
			return;
		FocusFps focusFps = Aoba.getInstance().moduleManager.focusfps;
		if (focusFps.state.getValue() && !Minecraft.getInstance().isWindowActive())
			cir.setReturnValue(Math.min(focusFps.getFps().intValue(), cir.getReturnValue()));
	}
}
