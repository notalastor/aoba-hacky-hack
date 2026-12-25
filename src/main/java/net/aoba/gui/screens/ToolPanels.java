package net.aoba.gui.screens;

import java.util.ArrayList;

import com.mojang.blaze3d.platform.InputConstants;

import net.aoba.Aoba;
import net.aoba.managers.macros.Macro;
import net.aoba.managers.macros.MacroManager;

/** The macro recorder, as controls inside the menu. */
final class ToolPanels {
	private static Macro current;
	private static String name = "";

	private ToolPanels() {
	}

	static void macros(ModulePanel.Ui ui) {
		MacroManager manager = Aoba.getInstance().macroManager;
		boolean recording = manager.getRecorder().isRecording();
		ui.button("record", recording ? "Stop recording" : "Record", () -> {
			if (recording) {
				manager.getRecorder().stopRecording();
				current = manager.getRecorder().constructMacro();
			} else {
				ui.closeMenu();
				manager.getRecorder().reset();
				manager.getRecorder().startRecording();
			}
		});
		if (recording) {
			ui.note("Recording your inputs. Open the menu and press Stop recording when you're done.");
			return;
		}
		if (current == null) {
			ui.note("Record something, or pick a saved macro.");
		} else {
			boolean playing = manager.getPlayer().isPlaying();
			Macro macro = current;
			ui.button("play", playing ? "Stop playing" : "Play", () -> {
				if (playing) {
					manager.getPlayer().stop();
				} else {
					ui.closeMenu();
					manager.getPlayer().play(macro);
				}
			});
			ui.toggle("loop", "Loop", macro.isLooping(), () -> macro.setLooping(!macro.isLooping()));
			ui.keybind("key", "Macro Keybind", macro.getKeybind(), macro::setKeybind);
			ui.field("name", "Name", name, value -> name = value);
			ui.button("save", "Save", () -> {
				if (name.isBlank())
					return;
				Macro copy = new Macro(macro);
				copy.setName(name.trim());
				manager.addMacro(copy);
				current = copy;
				name = "";
				manager.save();
			});
		}
		ui.note("Saved macros");
		int i = 0;
		for (Macro macro : new ArrayList<>(manager.getMacros())) {
			String label = macro.getName() + (macro.isLooping() ? " (loop)" : "");
			if (macro.getKeybind().getKey() != InputConstants.UNKNOWN)
				label += " [" + macro.getKeybind().getKey().getDisplayName().getString() + "]";
			// The copy in use shares its name with the saved one.
			boolean selected = current != null && macro.getName().equals(current.getName());
			ui.choice("pick" + i, label, selected, () -> {
				current = macro;
				name = macro.getName();
			});
			if (selected)
				ui.button("delete" + i, "Delete " + macro.getName(), () -> {
					manager.removeMacro(macro);
					current = null;
				});
			i++;
		}
		if (i == 0)
			ui.note("None yet.");
	}
}
