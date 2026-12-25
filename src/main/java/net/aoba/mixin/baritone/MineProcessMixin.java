package net.aoba.mixin.baritone;

import java.util.List;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;

import net.aoba.module.modules.world.oresim.OreRadar;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Makes Baritone's "mine" go to OreSim's predicted ores, as Meteor Rejects does.
 * In the standalone 1.20.0 jar: kf = MineProcess, dz = BlockOptionalMetaLookup,
 * ht = CalculationContext.
 */
@Pseudo
@Mixin(targets = "baritone.kf", remap = false)
public class MineProcessMixin {
	/** knownOreLocations */
	@Shadow(remap = false)
	private List<BlockPos> a;

	/** rescan: hand over the predicted positions instead of searching the world. */
	@Inject(method = "a(Ljava/util/List;Lbaritone/ht;)V", at = @At("HEAD"), cancellable = true, remap = false)
	private void aoba$rescan(CallbackInfo ci) {
		List<BlockPos> predicted = OreRadar.locations(this);
		if (predicted != null) {
			a = predicted;
			ci.cancel();
		}
	}

	/*
	 * onTick's own guesses: legitMine (real blocks it can see, read twice) and exploreForBlocks
	 * (branch mining when the list is empty). The ordinals are the Boolean reads in 1.20.0.
	 */
	@ModifyExpressionValue(method = "a(ZZ)Lbaritone/cx;", at = {
			@At(value = "INVOKE", target = "Ljava/lang/Boolean;booleanValue()Z", ordinal = 3, remap = false),
			@At(value = "INVOKE", target = "Ljava/lang/Boolean;booleanValue()Z", ordinal = 5, remap = false) },
			remap = false)
	private boolean aoba$noLegitMine(boolean original) {
		return original && !OreRadar.steers(this);
	}

	@ModifyExpressionValue(method = "a(ZZ)Lbaritone/cx;", at = @At(value = "INVOKE",
			target = "Ljava/lang/Boolean;booleanValue()Z", ordinal = 6, remap = false), remap = false)
	private boolean aoba$noExploring(boolean original) {
		if (!OreRadar.steers(this))
			return original;
		// Returning false here makes Baritone stop mining.
		if (Minecraft.getInstance().player != null)
			Minecraft.getInstance().player.sendSystemMessage(
					Component.literal("[OreSim] No simulated ores left in range, so Baritone stopped."));
		return false;
	}

	/** Which neighbours may join a goal: only predicted ores, not real blocks that match. */
	@WrapOperation(method = "a(Lnet/minecraft/core/BlockPos;Lbaritone/ht;Ljava/util/List;)Z", at = @At(value = "INVOKE",
			target = "Lbaritone/dz;a(Lnet/minecraft/world/level/block/state/BlockState;)Z"), remap = false)
	private boolean aoba$onlyPredicted(@Coerce Object filter, BlockState state, Operation<Boolean> original) {
		return !OreRadar.covers(filter) && original.call(filter, state);
	}

	/** prune: keep a predicted ore even when the server shows something else there. */
	@WrapOperation(method = "a(Lbaritone/ht;Lbaritone/dz;Ljava/util/List;Lnet/minecraft/core/BlockPos;)Z", at = @At(value = "INVOKE", target = "Lbaritone/dz;a(Lnet/minecraft/world/level/block/state/BlockState;)Z"), remap = false)
	private static boolean aoba$stillWanted(@Coerce Object filter, BlockState state, Operation<Boolean> original) {
		return original.call(filter, state) || (OreRadar.covers(filter) && OreRadar.canHideOre(state));
	}
}
