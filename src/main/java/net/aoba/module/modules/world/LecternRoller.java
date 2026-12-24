package net.aoba.module.modules.world;

import com.mojang.blaze3d.platform.InputConstants;

import net.aoba.Aoba;
import net.aoba.event.events.KeyDownEvent;
import net.aoba.event.events.TickEvent;
import net.aoba.event.listeners.KeyDownListener;
import net.aoba.event.listeners.TickListener;
import net.aoba.gui.screens.ModuleScreen;
import net.aoba.module.Category;
import net.aoba.module.Module;
import net.aoba.module.modules.world.lectern.Config;
import net.aoba.module.modules.world.lectern.RerollMacro;
import net.aoba.module.modules.world.lectern.SettingsScreen;
import net.aoba.settings.types.KeybindSetting;
import net.aoba.utils.input.Keybind;
import net.minecraft.client.gui.screens.Screen;

/**
 * Rerolls a librarian's trades until the wanted enchanted book appears, then buys it.
 * The macro itself is the Lectern Roller mod (MIT, see THIRD_PARTY_LecternRoller_LICENSE).
 */
public class LecternRoller extends Module implements KeyDownListener, TickListener, ModuleScreen {
	private final KeybindSetting startKey = KeybindSetting.builder().id("lectern_start").displayName("Start / Stop Key")
			.defaultValue(Keybind.from(InputConstants.KEY_R)).build();
	private final KeybindSetting bookKey = KeybindSetting.builder().id("lectern_book").displayName("Choose Book Key")
			.defaultValue(Keybind.from(InputConstants.KEY_K)).build();

	private Config config;
	private RerollMacro macro;

	public LecternRoller() {
		super("LecternRoller");
		setCategory(Category.of("World"));
		setDescription("Rerolls a librarian until your enchanted book shows up, then buys it.");
		addSetting(startKey);
		addSetting(bookKey);
	}

	private RerollMacro macro() {
		if (macro == null)
			macro = new RerollMacro(config(), () -> name(startKey), () -> name(bookKey));
		return macro;
	}

	private Config config() {
		if (config == null)
			config = Config.load();
		return config;
	}

	private static String name(KeybindSetting key) {
		return key.getValue().getKey().getDisplayName().getString();
	}

	@Override
	public String screenButtonLabel() {
		return "Choose book and price";
	}

	@Override
	public Screen createScreen(Screen parent) {
		return new SettingsScreen(config(), parent);
	}

	@Override
	public void onEnable() {
		Aoba.getInstance().eventManager.AddListener(KeyDownListener.class, this);
		Aoba.getInstance().eventManager.AddListener(TickListener.class, this);
	}

	@Override
	public void onDisable() {
		Aoba.getInstance().eventManager.RemoveListener(KeyDownListener.class, this);
		Aoba.getInstance().eventManager.RemoveListener(TickListener.class, this);
		if (macro != null)
			macro.cancel(MC);
	}

	@Override
	public void onToggle() {
	}

	@Override
	public void onKeyDown(KeyDownEvent event) {
		if (MC.player == null || MC.gui.screen() != null)
			return;
		if (event.GetKey() == startKey.getValue().getKeyCode())
			macro().toggle(MC);
		else if (event.GetKey() == bookKey.getValue().getKeyCode())
			MC.gui.setScreen(createScreen(null));
	}

	@Override
	public void onTick(TickEvent.Pre event) {
	}

	@Override
	public void onTick(TickEvent.Post event) {
		if (macro != null)
			macro.tick(MC);
	}
}
