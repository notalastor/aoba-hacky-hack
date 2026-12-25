package net.aoba.module.modules.misc;

import com.mojang.blaze3d.platform.InputConstants;

import net.aoba.Aoba;
import net.aoba.event.events.KeyDownEvent;
import net.aoba.event.listeners.KeyDownListener;
import net.aoba.gui.screens.AobaClickScreen;
import net.aoba.gui.screens.ModulePanel;
import net.aoba.map.Pathing;
import net.aoba.module.Category;
import net.aoba.module.Module;
import net.aoba.settings.types.KeybindSetting;
import net.aoba.utils.input.Keybind;
import net.minecraft.world.entity.player.Player;

public class BaritoneMenu extends Module implements KeyDownListener, ModulePanel {
	/** Baritone's own defaults; its state can't be read from here. */
	private static final String[] OPTION_IDS = { "allowBreak", "allowPlace", "allowSprint", "allowParkour",
			"allowInventory", "renderPath" };
	private static final String[] OPTION_NAMES = { "Break blocks", "Place blocks", "Sprint", "Parkour",
			"Use inventory", "Show path" };
	private final boolean[] options = { true, true, true, false, false, true };
	private String x = "", z = "", blocks = "", amount = "", message = "";

	private final KeybindSetting openKey = KeybindSetting.builder().id("baritone_open").displayName("Open Menu Key")
			.defaultValue(Keybind.from(InputConstants.KEY_N)).build();

	public BaritoneMenu() {
		super("Baritone");
		setCategory(Category.of("Misc"));
		setDescription("Controls for the Baritone mod (sends its chat commands).");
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
		MC.gui.setScreen(AobaClickScreen.openAt(this));
	}

	private void command(String command, String done) {
		message = Pathing.command(command) ? done : "Baritone isn't installed. Nothing was sent.";
	}

	@Override
	public void buildPanel(Ui ui) {
		ui.field("x", "Go to X", x, value -> x = value);
		ui.field("z", "Go to Z", z, value -> z = value);
		ui.button("go", "Go there", () -> {
			try {
				command("goto " + Integer.parseInt(x.trim()) + " " + Integer.parseInt(z.trim()), "On the way");
			} catch (NumberFormatException e) {
				message = "Enter whole numbers for X and Z";
			}
		});
		ui.field("blocks", "Blocks, e.g. diamond_ore iron_ore", blocks, value -> blocks = value);
		ui.field("amount", "Amount (empty = no limit)", amount, value -> amount = value);
		ui.button("mine", "Start mining", () -> {
			// Only letters, digits, underscores and colons, so nothing else reaches chat.
			String names = blocks.replaceAll("[^A-Za-z0-9_: ,]", "").replace(',', ' ').replaceAll(" +", " ").trim();
			String count = amount.replaceAll("[^0-9]", "");
			if (names.isEmpty())
				message = "Enter a block name";
			else
				command("mine " + (count.isEmpty() ? "" : count + " ") + names, "Mining");
		});
		ui.button("explore", "Explore from here",
				() -> command("explore " + MC.player.getBlockX() + " " + MC.player.getBlockZ(), "Exploring"));
		ui.button("farm", "Farm nearby crops", () -> command("farm", "Farming"));
		ui.button("follow", "Follow nearest player", () -> {
			Player nearest = null;
			for (Player player : MC.level.players())
				if (player != MC.player && (nearest == null
						|| player.distanceToSqr(MC.player) < nearest.distanceToSqr(MC.player)))
					nearest = player;
			if (nearest == null)
				message = "No other players nearby";
			else
				command("follow player " + nearest.getName().getString(), "Following");
		});
		for (int i = 0; i < OPTION_IDS.length; i++) {
			int index = i;
			ui.toggle(OPTION_IDS[i], OPTION_NAMES[i], options[i], () -> {
				options[index] = !options[index];
				command("set " + OPTION_IDS[index] + " " + options[index], OPTION_NAMES[index] + " updated");
			});
		}
		ui.button("stop", "Stop everything", () -> command("stop", "Stopped"));
		if (!message.isEmpty())
			ui.note(message);
	}
}
