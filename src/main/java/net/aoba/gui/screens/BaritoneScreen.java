package net.aoba.gui.screens;

import java.util.ArrayList;
import java.util.List;

import com.mojang.blaze3d.platform.InputConstants;

import net.aoba.utils.types.MouseButton;
import net.aoba.Aoba;
import net.aoba.gui.GuiManager;
import net.aoba.gui.colors.Color;
import net.aoba.rendering.Renderer2D;
import net.aoba.rendering.shaders.Shader;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;

/**
 * Sidebar control panel for Baritone. It does not link against Baritone at all:
 * every button just sends the matching Baritone chat command (default prefix #),
 * so the client builds without Baritone and the panel works whenever the
 * Baritone mod is installed.
 */
public class BaritoneScreen extends Screen {
	private static final String[] TABS = { "Travel", "Mine", "Actions", "Options" };
	private static final Shader ACCENT = Shader.solid(new Color(255, 45, 117));
	private static final Shader CARD = Shader.solid(new Color(36, 10, 15, 235));
	private static final Shader OFF = Shader.solid(new Color(122, 74, 80));
	private static final Shader KNOB = Shader.solid(new Color(244, 233, 220));
	private static final Shader STOP = Shader.solid(new Color(193, 18, 31));
	private static final float W = 340, H = 214, SIDE = 84;
	private static final int ENTER = InputConstants.KEY_RETURN, NUMPAD_ENTER = InputConstants.KEY_NUMPADENTER,
			BACKSPACE = InputConstants.KEY_BACKSPACE, TAB = InputConstants.KEY_TAB;

	private record Hit(float x, float y, float w, float h, Runnable action) {
	}

	/** Baritone setting names with Baritone's own defaults (its state cannot be read from here). */
	private static final String[] OPTION_IDS = { "allowBreak", "allowPlace", "allowSprint", "allowParkour",
			"allowInventory", "renderPath" };
	private static final String[] OPTION_NAMES = { "Break blocks", "Place blocks", "Sprint", "Parkour",
			"Use inventory", "Show path" };
	private static final boolean[] optionState = { true, true, true, false, false, true };

	// Remembered between openings.
	private static int tab = 0;
	private static final String[] input = { "", "", "", "" }; // x, z, blocks, amount
	private int focus = -1;

	private final List<Hit> hits = new ArrayList<>();
	private final float[] knobs = new float[6];
	private float pill = tab, open = 0, frameEase = 0;
	private long lastFrame = System.nanoTime();
	private String message = "";
	private Renderer2D renderer;
	private Font text;

	public BaritoneScreen() {
		super(Component.nullToEmpty("Baritone"));
		for (int i = 0; i < knobs.length; i++)
			knobs[i] = optionState[i] ? 1 : 0;
	}

	/** No vanilla blur or darkening behind this screen. */
	@Override
	public void extractBackground(final GuiGraphicsExtractor graphics, final int mouseX, final int mouseY,
			final float a) {
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	private void command(String command) {
		if (!net.aoba.map.Pathing.command(command))
			net.aoba.module.Module.sendChatMessage("Baritone isn't installed. Nothing was sent.");
	}

	@Override
	public void extractRenderState(final GuiGraphicsExtractor graphics, final int mouseX, final int mouseY,
			final float a) {
		super.extractRenderState(graphics, mouseX, mouseY, a);
		long now = System.nanoTime();
		float ease = 1f - (float) Math.exp(-16f * (now - lastFrame) / 1_000_000_000f);
		lastFrame = now;
		frameEase = ease;
		pill += (tab - pill) * ease;
		open += (1 - open) * ease;

		renderer = Aoba.getInstance().render2D;
		renderer.beginFrame(graphics, minecraft.getDeltaTracker());
		text = GuiManager.fontSetting.getValue().getRenderer();
		hits.clear();

		float x = (width - W) / 2, y = (height - H) / 2 + (1 - open) * 24;
		float radius = GuiManager.roundingRadius.getValue();
		renderer.drawOutlinedRoundedBox(x, y, W, H, radius, GuiManager.windowBorderColor.getValue(),
				GuiManager.windowBackgroundColor.getValue());

		renderer.drawRoundedBox(x + 6, y + 8 + pill * 26, SIDE - 12, 22, radius, ACCENT);
		for (int i = 0; i < TABS.length; i++) {
			final int index = i;
			label(TABS[i], x + 14, y + 15 + i * 26);
			hits.add(new Hit(x + 6, y + 8 + i * 26, SIDE - 12, 22, () -> {
				tab = index;
				focus = -1;
				message = "";
			}));
		}

		float cx = x + SIDE + 6, cw = W - SIDE - 14, cy = y + 10;
		switch (tab) {
		case 0 -> {
			field(0, "X coordinate", cx, cy, cw / 2 - 3);
			field(1, "Z coordinate", cx + cw / 2 + 3, cy, cw / 2 - 3);
			button("Go there", cx, cy + 34, cw, ACCENT, this::travel);
			button("Explore from here", cx, cy + 62, cw, CARD, () -> {
				command("explore " + minecraft.player.getBlockX() + " " + minecraft.player.getBlockZ());
				message = "Exploring";
			});
		}
		case 1 -> {
			field(2, "Blocks, e.g. diamond_ore iron_ore", cx, cy, cw);
			field(3, "Amount (empty = no limit)", cx, cy + 34, cw);
			button("Start mining", cx, cy + 68, cw, ACCENT, this::mine);
			String[] presets = { "diamond_ore deepslate_diamond_ore", "iron_ore deepslate_iron_ore",
					"ancient_debris" };
			String[] names = { "Diamonds", "Iron", "Debris" };
			for (int i = 0; i < presets.length; i++) {
				final String blocks = presets[i];
				button(names[i], cx + i * (cw + 4) / 3, cy + 96, (cw - 8) / 3, CARD, () -> input[2] = blocks);
			}
		}
		case 2 -> {
			button("Farm nearby crops", cx, cy, cw, CARD, () -> {
				command("farm");
				message = "Farming";
			});
			button("Follow nearest player", cx, cy + 28, cw, CARD, this::follow);
		}
		default -> {
			for (int i = 0; i < OPTION_IDS.length; i++)
				toggle(i, cx, cy + i * 24, cw);
		}
		}

		label(message.isEmpty() ? "Needs the Baritone mod" : message, cx, y + H - 42);
		button("Stop everything", cx, y + H - 30, cw, STOP, () -> {
			command("stop");
			message = "Stopped";
		});
	}

	private void label(String value, float x, float y) {
		renderer.drawString(value, x, y, GuiManager.foregroundColor.getValue(), text);
	}

	private void button(String name, float x, float y, float w, Shader color, Runnable action) {
		renderer.drawRoundedBox(x, y, w, 22, GuiManager.roundingRadius.getValue(), color);
		label(name, x + (w - text.width(name)) / 2, y + 7);
		hits.add(new Hit(x, y, w, 22, action));
	}

	private void field(int id, String hint, float x, float y, float w) {
		renderer.drawOutlinedRoundedBox(x, y, w, 26, GuiManager.roundingRadius.getValue(),
				focus == id ? ACCENT : CARD, CARD);
		String shown = input[id].isEmpty() && focus != id ? hint : input[id] + (focus == id ? "_" : "");
		// Keep the end of long input visible.
		while (text.width(shown) > w - 12 && shown.length() > 1)
			shown = shown.substring(1);
		label(shown, x + 6, y + 9);
		hits.add(new Hit(x, y, w, 26, () -> focus = id));
	}

	private void toggle(int id, float x, float y, float w) {
		knobs[id] += ((optionState[id] ? 1 : 0) - knobs[id]) * frameEase;
		renderer.drawRoundedBox(x, y, w, 21, GuiManager.roundingRadius.getValue(), CARD);
		label(OPTION_NAMES[id], x + 6, y + 7);
		renderer.drawRoundedBox(x + w - 30, y + 4, 24, 13, 6, optionState[id] ? ACCENT : OFF);
		renderer.drawEllipse(x + w - 24 + knobs[id] * 12, y + 10.5f, 5, KNOB);
		hits.add(new Hit(x, y, w, 21, () -> {
			optionState[id] = !optionState[id];
			command("set " + OPTION_IDS[id] + " " + optionState[id]);
		}));
	}

	private void travel() {
		try {
			int x = Integer.parseInt(input[0].trim()), z = Integer.parseInt(input[1].trim());
			command("goto " + x + " " + z);
			message = "Heading to " + x + ", " + z;
		} catch (NumberFormatException e) {
			message = "Enter whole numbers for X and Z";
		}
	}

	private void mine() {
		if (input[2].isBlank()) {
			message = "Enter a block name";
			return;
		}
		// Only letters, digits, underscores and colons, so nothing else reaches chat.
		String blocks = input[2].trim().replaceAll("[^A-Za-z0-9_: ,]", "").replace(',', ' ').replaceAll(" +", " ");
		String amount = input[3].isBlank() ? "" : input[3].trim().replaceAll("[^0-9]", "") + " ";
		command("mine " + amount + blocks);
		message = "Mining";
	}

	private void follow() {
		Player nearest = null;
		for (Player player : minecraft.level.players())
			if (player != minecraft.player && (nearest == null
					|| player.distanceToSqr(minecraft.player) < nearest.distanceToSqr(minecraft.player)))
				nearest = player;
		if (nearest == null) {
			message = "No other players nearby";
			return;
		}
		command("follow player " + nearest.getName().getString());
		message = "Following " + nearest.getName().getString();
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (event.button() == MouseButton.LEFT) {
			for (Hit hit : hits) {
				if (event.x() >= hit.x && event.x() <= hit.x + hit.w && event.y() >= hit.y
						&& event.y() <= hit.y + hit.h) {
					focus = -1;
					hit.action.run();
					return true;
				}
			}
			focus = -1;
		}
		return super.mouseClicked(event, doubleClick);
	}

	@Override
	public boolean charTyped(CharacterEvent event) {
		if (focus < 0 || input[focus].length() >= 120)
			return false;
		input[focus] += event.codepointAsString();
		return true;
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (focus >= 0) {
			if (event.key() == BACKSPACE) {
				if (!input[focus].isEmpty())
					input[focus] = input[focus].substring(0, input[focus].length() - 1);
				return true;
			}
			if (event.key() == TAB) {
				focus ^= 1;
				return true;
			}
			if (event.key() == ENTER || event.key() == NUMPAD_ENTER) {
				if (tab == 0)
					travel();
				else
					mine();
				return true;
			}
		}
		return super.keyPressed(event);
	}
}
