package net.aoba.map;

import static net.aoba.AobaClient.MC;

import net.aoba.Aoba;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;

/** Interface sounds for the maps. Silent when Map Sounds is off. */
public enum MapSfx {
	CLICK, OPEN, CLOSE, SAVE, DELETE, GO, ERROR, ZOOM_IN, ZOOM_OUT;

	public void play() {
		if (!Aoba.getInstance().moduleManager.worldmap.sounds.getValue())
			return;
		switch (this) {
		case CLICK -> play(SoundEvents.UI_BUTTON_CLICK.value(), 1.4f, 0.2f);
		case OPEN -> play(SoundEvents.BOOK_PAGE_TURN, 1.1f, 0.6f);
		case CLOSE -> play(SoundEvents.BOOK_PAGE_TURN, 0.8f, 0.4f);
		case SAVE -> play(SoundEvents.AMETHYST_BLOCK_CHIME, 1.3f, 1f);
		case DELETE -> play(SoundEvents.ITEM_PICKUP, 0.6f, 0.5f);
		case GO -> play(SoundEvents.EXPERIENCE_ORB_PICKUP, 0.9f, 0.4f);
		case ERROR -> play(SoundEvents.NOTE_BLOCK_BASS.value(), 0.7f, 0.6f);
		case ZOOM_IN -> play(SoundEvents.UI_BUTTON_CLICK.value(), 1.8f, 0.12f);
		case ZOOM_OUT -> play(SoundEvents.UI_BUTTON_CLICK.value(), 1.2f, 0.12f);
		}
	}

	private static void play(SoundEvent sound, float pitch, float volume) {
		MC.getSoundManager().play(SimpleSoundInstance.forUI(sound, pitch, volume));
	}
}
