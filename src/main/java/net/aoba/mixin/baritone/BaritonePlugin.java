package net.aoba.mixin.baritone;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;

import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

/**
 * Baritone's standalone jar renames its classes, so the mixin below only fits
 * the build it was written for (1.20.0). Skip it for anything else.
 */
public class BaritonePlugin implements IMixinConfigPlugin {
	private static Boolean matches;

	public static boolean matches() {
		if (matches == null)
			matches = isMineProcess();
		return matches;
	}

	private static boolean isMineProcess() {
		try (InputStream in = BaritonePlugin.class.getClassLoader().getResourceAsStream("baritone/kf.class")) {
			if (in == null)
				return false;
			String code = new String(in.readAllBytes(), StandardCharsets.ISO_8859_1);
			return code.contains("No locations for ") && code.contains("baritone/dz") && code.contains("baritone/ht");
		} catch (IOException e) {
			return false;
		}
	}

	@Override
	public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
		return matches();
	}

	@Override
	public void onLoad(String mixinPackage) {
	}

	@Override
	public String getRefMapperConfig() {
		return null;
	}

	@Override
	public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
	}

	@Override
	public List<String> getMixins() {
		return null;
	}

	@Override
	public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
	}

	@Override
	public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
	}
}
