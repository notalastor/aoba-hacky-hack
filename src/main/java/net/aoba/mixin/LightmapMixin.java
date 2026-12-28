/*
 * Aoba Hacked Client
 * Copyright (C) 2019-2024 coltonk9043
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */

package net.aoba.mixin;

import org.joml.Vector4f;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.GpuTexture;

import net.aoba.Aoba;
import net.minecraft.client.renderer.Lightmap;
import net.minecraft.client.renderer.state.LightmapRenderState;

@Mixin(Lightmap.class)
public class LightmapMixin {
	@Shadow
	@Final
	private GpuTexture texture;

	// Fullbright and XRay paint the whole light map white. That ignores the gamma
	// option, the dimension's own lighting and darkness effects a server may apply.
	@Inject(at = @At("HEAD"), method = "render", cancellable = true)
	private void onRender(LightmapRenderState renderState, CallbackInfo ci) {
		var aoba = Aoba.getInstance();
		if (aoba == null || aoba.moduleManager == null)
			return;
		if (aoba.moduleManager.fullbright.state.getValue() || aoba.moduleManager.xray.state.getValue()) {
			RenderSystem.getDevice().createCommandEncoder().clearColorTexture(texture, new Vector4f(1f, 1f, 1f, 1f));
			ci.cancel();
		}
	}
}
