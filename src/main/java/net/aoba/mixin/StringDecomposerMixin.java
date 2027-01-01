package net.aoba.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

import net.aoba.module.modules.render.Privacy;
import net.minecraft.util.StringDecomposer;

@Mixin(StringDecomposer.class)
public class StringDecomposerMixin {
	@ModifyVariable(method = "iterateFormatted(Ljava/lang/String;ILnet/minecraft/network/chat/Style;Lnet/minecraft/network/chat/Style;Lnet/minecraft/util/FormattedCharSink;)Z", at = @At("HEAD"), argsOnly = true, ordinal = 0)
	private static String aoba$private(String text) {
		return Privacy.filter(text);
	}
}
