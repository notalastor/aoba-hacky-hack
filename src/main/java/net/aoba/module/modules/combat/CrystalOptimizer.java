package net.aoba.module.modules.combat;

import net.aoba.module.Category;
import net.aoba.module.Module;

/**
 * Takes a crystal off your screen the moment you hit it, so the next one can go down without
 * waiting for the server. The work is in MultiPlayerGameModeMixin.
 */
public class CrystalOptimizer extends Module {
	public CrystalOptimizer() {
		super("CrystalOptimizer");
		setCategory(Category.of("Combat"));
		setDescription("Crystals you hit vanish at once, so you can place again sooner.");
	}

	@Override
	public void onEnable() {
	}

	@Override
	public void onDisable() {
	}

	@Override
	public void onToggle() {
	}
}
