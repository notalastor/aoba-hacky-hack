package net.aoba.module.modules.misc;

import com.mojang.blaze3d.platform.InputConstants;

import net.aoba.Aoba;
import net.aoba.event.events.KeyDownEvent;
import net.aoba.event.listeners.KeyDownListener;
import net.aoba.gui.screens.BaritoneScreen;
import net.aoba.module.Category;
import net.aoba.module.Module;
import net.aoba.settings.types.KeybindSetting;
import net.aoba.utils.input.Keybind;

public class BaritoneMenu extends Module implements KeyDownListener {
	private final KeybindSetting openKey = KeybindSetting.builder().id("baritone_open").displayName("Open Menu Key")
			.defaultValue(Keybind.from(InputConstants.KEY_N)).build();

	public BaritoneMenu() {
		super("Baritone");
		setCategory(Category.of("Misc"));
		setDescription("Visual control panel for the Baritone mod (sends its chat commands).");
		addSetting(openKey);
	}

	@Override
	public void onEnable() {
		Aoba.getInstance().eventManager.AddListener(KeyDownListener.class, this);
	}

	@Override
	public void onDisable() {
		Aoba.getInstance().eventManager.RemoveListener(KeyDownListener.class, this);
	}

	@Override
	public void onToggle() {
	}

	@Override
	public void onKeyDown(KeyDownEvent event) {
		if (MC.player == null || MC.gui.screen() != null || event.GetKey() != openKey.getValue().getKeyCode())
			return;
		MC.gui.setScreen(new BaritoneScreen());
	}
}
