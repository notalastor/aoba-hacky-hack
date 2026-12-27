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

import net.minecraft.world.entity.ai.attributes.Attributes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import net.aoba.Aoba;
import net.aoba.AobaClient;
import net.aoba.module.modules.combat.AntiKnockback;
import net.aoba.module.modules.combat.Reach;
import net.aoba.module.modules.misc.FastBreak;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.state.BlockState;

@Mixin(Player.class)
public abstract class PlayerMixin extends LivingEntityMixin {

	@Shadow
	private Inventory inventory;

	@Inject(method = "isSpectator()Z", at = @At("HEAD"), cancellable = true)
	public void onIsSpectator(CallbackInfoReturnable<Boolean> cir) {

	}

	@Inject(method = "getDestroySpeed", at = @At("RETURN"), cancellable = true)
	public void onGetBlockBreakingSpeed(BlockState blockState, CallbackInfoReturnable<Float> ci) {
		FastBreak fastBreak = Aoba.getInstance().moduleManager.fastbreak;
		if (!fastBreak.state.getValue())
			return;
		// Scale the vanilla speed so the held tool and enchantments still count.
		float speed = ci.getReturnValueF() * fastBreak.getMultiplier();
		if (fastBreak.shouldIgnoreWater() && isEyeInFluid(FluidTags.WATER)) {
			double submerged = ((Player) (Object) this).getAttributeValue(Attributes.SUBMERGED_MINING_SPEED);
			if (submerged > 0)
				speed /= (float) submerged;
		}
		ci.setReturnValue(speed);
	}

	// Player.tick() resets noPhysics every tick, so set it again right before movement.
	@Inject(method = "aiStep", at = @At("HEAD"))
	private void onAiStepNoclip(org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
		Player self = (Player) (Object) this;
		if (Aoba.getInstance().moduleManager.noclip.appliesTo(self)) {
			self.noPhysics = true;
		}
	}

	@Inject(method = "isStayingOnGroundSurface", at = @At("HEAD"), cancellable = true)
	private void onStayOnGround(CallbackInfoReturnable<Boolean> cir) {
		if ((Object) this instanceof net.minecraft.client.player.LocalPlayer
				&& Aoba.getInstance().moduleManager.safewalk.state.getValue()) {
			cir.setReturnValue(true);
		}
	}

	@Inject(at = { @At("HEAD") }, method = "getFlyingSpeed()F", cancellable = true)
	protected void onGetOffGroundSpeed(CallbackInfoReturnable<Float> cir) {
	}

	@Inject(at = { @At("HEAD") }, method = "blockInteractionRange()D", cancellable = true)
	private void onBlockInteractionRange(CallbackInfoReturnable<Double> cir) {
		if (Aoba.getInstance().moduleManager.reach.state.getValue()) {
			Reach reach = Aoba.getInstance().moduleManager.reach;
			cir.setReturnValue((double) reach.getReach());
		}
	}

	@Inject(at = { @At("HEAD") }, method = "entityInteractionRange()D", cancellable = true)
	private void onEntityInteractionRange(CallbackInfoReturnable<Double> cir) {
		if (Aoba.getInstance().moduleManager.reach.state.getValue()) {
			Reach reach = Aoba.getInstance().moduleManager.reach;
			cir.setReturnValue((double) reach.getReach());
		}
	}

	@Inject(method = "isPushedByFluid", at = @At("HEAD"), cancellable = true)
	private void onIsPushedByFluids(CallbackInfoReturnable<Boolean> cir) {
		AntiKnockback antiKnockback = Aoba.getInstance().moduleManager.antiknockback;

		if (antiKnockback.state.getValue() && antiKnockback.getNoPushLiquids()) {
			cir.setReturnValue(false);
		}
	}
}
