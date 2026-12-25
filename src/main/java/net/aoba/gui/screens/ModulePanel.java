package net.aoba.gui.screens;

import java.util.function.Consumer;

import net.aoba.utils.input.Keybind;

/** Extra controls a module or tool shows under its card, after its settings. */
public interface ModulePanel {
	void buildPanel(Ui ui);

	/** The controls the menu can draw. Ids only need to be unique within one card. */
	interface Ui {
		void note(String text);

		void toggle(String id, String name, boolean value, Runnable flip);

		void slider(String id, String name, float min, float max, float step, float value, Consumer<Float> set);

		void field(String id, String name, String value, Consumer<String> set);

		void keybind(String id, String name, Keybind value, Consumer<Keybind> set);

		void button(String id, String label, Runnable action);

		/** One row of a list; lit when selected. */
		void choice(String id, String label, boolean selected, Runnable pick);

		/** Closes the menu, for actions that need the player back in the world. */
		void closeMenu();
	}
}
