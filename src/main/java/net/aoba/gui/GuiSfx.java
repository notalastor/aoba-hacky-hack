package net.aoba.gui;

import static net.aoba.AobaClient.MC;

import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;

/** Sounds of the client menu. Silent when Menu Sounds is off. */
public enum GuiSfx {
	OPEN, CLOSE, TAB, ON, OFF, CLICK, HOVER, SLIDE;

	public void play() {
		if (!GuiManager.guiSounds.getValue())
			return;
		switch (this) {
		case OPEN -> play(SoundEvents.AMETHYST_BLOCK_CHIME, 0.8f, 0.8f);
		case CLOSE -> play(SoundEvents.BOOK_PAGE_TURN, 0.8f, 0.4f);
		case TAB -> play(SoundEvents.BOOK_PAGE_TURN, 1.6f, 0.5f);
		case ON -> {
			play(SoundEvents.UI_BUTTON_CLICK.value(), 1.3f, 0.2f);
			play(SoundEvents.AMETHYST_BLOCK_CHIME, 1.7f, 0.7f);
		}
		case OFF -> play(SoundEvents.UI_BUTTON_CLICK.value(), 0.7f, 0.25f);
		case CLICK -> play(SoundEvents.UI_BUTTON_CLICK.value(), 1.5f, 0.15f);
		case HOVER -> play(SoundEvents.UI_BUTTON_CLICK.value(), 2f, 0.03f);
		case SLIDE -> play(SoundEvents.UI_BUTTON_CLICK.value(), 1.9f, 0.07f);
		}
	}

	private static void play(SoundEvent sound, float pitch, float volume) {
		MC.getSoundManager().play(SimpleSoundInstance.forUI(sound, pitch, volume));
	}
}
