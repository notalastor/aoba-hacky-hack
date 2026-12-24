package net.aoba.gui.screens;

import net.minecraft.client.gui.screens.Screen;

/** A module with a screen of its own, opened from a button in the menu's settings panel. */
public interface ModuleScreen {
	String screenButtonLabel();

	Screen createScreen(Screen parent);
}
