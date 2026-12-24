package net.aoba.gui.font;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;

/** Minecraft's font, offered alongside the client's own TrueType fonts. */
public class GameFont extends UIFont {
	public GameFont() {
		super(FontManager.DEFAULT_FONT, null);
	}

	@Override
	public Font getRenderer() {
		return Minecraft.getInstance().font;
	}

	@Override
	public Font getRenderer(float fontSize, int weight) {
		return Minecraft.getInstance().font;
	}
}
