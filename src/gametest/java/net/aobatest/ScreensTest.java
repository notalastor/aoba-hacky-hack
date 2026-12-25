package net.aobatest;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;

import com.mojang.blaze3d.platform.InputConstants;

import net.aoba.Aoba;
import net.aoba.gui.screens.AobaClickScreen;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;

public class ScreensTest implements FabricClientGameTest {
	private static Object get(Object target, Class<?> type, String name) {
		try {
			Field f = type.getDeclaredField(name);
			f.setAccessible(true);
			return f.get(target);
		} catch (Exception e) {
			throw new RuntimeException(e);
		}
	}

	/** Moves the real cursor onto a hit box and presses the real mouse button. */
	private void click(ClientGameTestContext context, String id) {
		double[] at = context.computeOnClient(client -> {
			if (!(client.gui.screen() instanceof AobaClickScreen screen))
				return null;
			float zoom = (float) get(screen, AobaClickScreen.class, "zoom");
			float ox = (float) get(screen, AobaClickScreen.class, "originX");
			float oy = (float) get(screen, AobaClickScreen.class, "originY");
			for (Object hit : (List<?>) get(screen, AobaClickScreen.class, "hits")) {
				if (!get(hit, hit.getClass(), "id").equals(id))
					continue;
				float x = (float) get(hit, hit.getClass(), "x") + (float) get(hit, hit.getClass(), "w") / 2;
				float y = (float) get(hit, hit.getClass(), "y") + (float) get(hit, hit.getClass(), "h") / 2;
				double s = client.getWindow().getGuiScale();
				return new double[] { (ox + x * zoom) * s, (oy + y * zoom) * s };
			}
			return null;
		});
		if (at == null) {
			log("no hit box " + id);
			return;
		}
		context.getInput().setCursorPos(at[0], at[1]);
		context.waitTicks(5);
		context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
		context.waitTicks(10);
	}

	private static void log(String s) {
		System.out.println("PROBE " + s);
	}

	private void state(ClientGameTestContext context, String after) {
		log(after + " -> " + context.computeOnClient(client -> "screen="
				+ (client.gui.screen() == null ? "none" : client.gui.screen().getClass().getSimpleName()) + " page="
				+ get(null, AobaClickScreen.class, "page") + " classicOpen="
				+ Aoba.getInstance().guiManager.isClickGuiOpen() + " classicTab="
				+ Aoba.getInstance().guiManager.clickGuiTabControl.getSelectedIndex() + " guiScale="
				+ client.getWindow().getGuiScale()));
	}

	private void trading(ClientGameTestContext context, TestSingleplayerContext world) {
		context.getInput().resizeWindow(1920, 1080);
		context.runOnClient(client -> Aoba.getInstance().moduleManager.worldmap.state.setValue(false));
		world.getServer().runCommand("kill @e[type=!player]");
		world.getServer().runCommand("gamemode survival @a");
		world.getServer().runCommand("tp @a 0.5 -60 0.5 -90 20");
		context.waitTicks(20);
		for (String c : new String[] { "fill 2 -60 -1 3 -59 1 glass", "setblock 2 -60 0 air", "setblock 2 -59 0 air",
				"setblock 1 -59 0 glass", "setblock 1 -60 0 lectern",
				"summon villager 2.5 -60 0.5" })
			world.getServer().runCommand(c);
		for (String c : new String[] { "item replace entity @a hotbar.0 with lectern 1",
				"item replace entity @a hotbar.1 with diamond_axe", "item replace entity @a hotbar.2 with book 3",
				"item replace entity @a hotbar.3 with emerald 64" })
			world.getServer().runCommand(c);
		context.runOnClient(client -> Aoba.getInstance().moduleManager.lecternroller.state.setValue(true));
		context.waitTicks(200);
		context.takeScreenshot("villager-setup");
		context.runOnClient(client -> {
			Object config = get(Aoba.getInstance().moduleManager.lecternroller,
					net.aoba.module.modules.world.LecternRoller.class, "config");
			try {
				config.getClass().getField("enchantment").set(config, "minecraft:unbreaking");
				config.getClass().getField("maxPrice").set(config, 64);
			} catch (Exception e) {
				throw new RuntimeException(e);
			}
		});
		context.getInput().pressKey(InputConstants.KEY_R);
		int approvals = 0, seen = 0;
		for (int i = 0; i < 1500; i++) {
			context.waitTicks(10);
			String screen = context.computeOnClient(client -> client.gui.screen() == null ? ""
					: client.gui.screen().getClass().getSimpleName());
			if (screen.equals("ConfirmScreen")) {
				context.takeScreenshot("confirm" + approvals++);
				context.waitTicks(25);
				context.clickScreenButton("gui.yes");
				log("approved");
			}
			String phase = context.computeOnClient(client -> {
				Object macro = get(Aoba.getInstance().moduleManager.lecternroller,
						net.aoba.module.modules.world.LecternRoller.class, "macro");
				return macro == null ? "none" : get(macro, macro.getClass(), "phase") + " rolls="
						+ get(macro, macro.getClass(), "rolls");
			});
			if (i % 50 == 0)
				log("t" + i + " " + screen + " " + phase);
			if (i > 5 && phase.startsWith("IDLE")) {
				log("end " + phase);
				break;
			}
		}
		context.takeScreenshot("villager-done");
		log("inventory " + context.computeOnClient(client -> {
			StringBuilder out = new StringBuilder();
			for (int i = 0; i < 36; i++)
				if (!client.player.getInventory().getItem(i).isEmpty())
				out.append(client.player.getInventory().getItem(i)).append("; ");
			return out.toString();
		}));
	}

	private String screen(ClientGameTestContext context) {
		return context.computeOnClient(client -> client.gui.screen() == null ? "none"
				: client.gui.screen().getClass().getSimpleName());
	}

	/** Puts a hit box into view with the real scroll wheel, then clicks it. */
	private void reach(ClientGameTestContext context, String id) {
		context.computeOnClient(client -> {
			((AobaClickScreen) client.gui.screen()).mouseScrolled(0, 0, 0, 100);
			return null;
		});
		context.waitTicks(10);
		for (int i = 0; i < 30; i++) {
			boolean there = context.computeOnClient(client -> {
				for (Object hit : (List<?>) get(client.gui.screen(), AobaClickScreen.class, "hits"))
					if (get(hit, hit.getClass(), "id").equals(id) && (float) get(hit, hit.getClass(), "h") > 10)
						return true;
				return false;
			});
			if (there)
				break;
			context.getInput().scroll(-1.5);
			context.waitTicks(6);
		}
		click(context, id);
	}

	private void open(ClientGameTestContext context) {
		if (screen(context).equals("none")) {
			context.getInput().pressKey(InputConstants.KEY_RSHIFT);
			context.waitTicks(30);
		}
	}

	private void type(ClientGameTestContext context, String text) {
		context.getInput().typeChars(text);
		context.waitTicks(10);
	}

	private void clearSearch(ClientGameTestContext context, int letters) {
		for (int i = 0; i < letters; i++)
			context.getInput().pressKey(InputConstants.KEY_BACKSPACE);
		context.waitTicks(10);
	}

	@Override
	public void runTest(ClientGameTestContext context) {
		context.getInput().resizeWindow(1920, 1080);
		try (TestSingleplayerContext world = context.worldBuilder().setUseConsistentSettings(false).create()) {
			context.waitTicks(100);
			world.getServer().runCommand("difficulty peaceful");
			world.getServer().runCommand("time set day");
			world.getServer().runCommand("gamemode creative @a");
			context.waitTicks(100);

			open(context);
			log("focused " + context.computeOnClient(client -> String.valueOf(client.gui.screen().getFocused())));
			type(context, "sim");
			log("search=" + context.computeOnClient(client -> (String) get(client.gui.screen(), AobaClickScreen.class, "search")));
			context.takeScreenshot("menu-search");
			click(context, "card.OreSim");
			context.waitTicks(20);
			context.takeScreenshot("menu-oresim");
			clearSearch(context, 3);

			click(context, "tab.Combat");
			context.takeScreenshot("menu-combat");
			click(context, "card.KillAura");
			context.waitTicks(20);
			context.takeScreenshot("menu-combat-open");

			click(context, "tab.Render");
			click(context, "card.EntityESP");
			click(context, "card.BlockESP");
			context.waitTicks(20);
			context.takeScreenshot("menu-render-open");

			click(context, "tab.Tools");
			click(context, "card.tool.PathFinding");
			click(context, "card.tool.Macros");
			context.waitTicks(20);
			context.takeScreenshot("menu-tools");
			reach(context, "tool.PathFinding/x");
			type(context, "12");
			log("field x=" + context.computeOnClient(client -> (String) get(client.gui.screen(), AobaClickScreen.class, "focusText")));
			reach(context, "tool.Macros/record");
			log("after record screen=" + screen(context));
			context.getInput().pressKey(InputConstants.KEY_W);
			context.waitTicks(20);
			open(context);
			reach(context, "tool.Macros/record");
			context.waitTicks(10);
			context.takeScreenshot("menu-macro-recorded");
			reach(context, "tool.Macros/name");
			type(context, "walk");
			reach(context, "tool.Macros/save");
			log("macros=" + context.computeOnClient(client -> Aoba.getInstance().macroManager.getMacros().size()));
			context.takeScreenshot("menu-macro-saved");

			click(context, "tab.HUD");
			context.takeScreenshot("menu-hud");
			click(context, "card.hud.CoordsHud");
			context.waitTicks(10);
			reach(context, "move");
			context.waitTicks(20);
			log("move screen=" + screen(context));
			context.takeScreenshot("hud-move");
			context.getInput().pressKey(InputConstants.KEY_ESCAPE);
			context.waitTicks(20);
			log("after esc screen=" + screen(context));

			click(context, "tab.Settings");
			for (String card : new String[] { "menu", "look", "profiles" })
				click(context, "card." + card);
			context.waitTicks(20);
			context.takeScreenshot("menu-settings");

			click(context, "tab.Misc");
			click(context, "card.Baritone");
			context.waitTicks(20);
			context.takeScreenshot("menu-baritone");
			context.getInput().pressKey(InputConstants.KEY_ESCAPE);
			context.waitTicks(20);
			log("closed screen=" + screen(context));

			context.runOnClient(client -> {
				Aoba.getInstance().moduleManager.lecternroller.state.setValue(true);
				Aoba.getInstance().moduleManager.oresim.state.setValue(true);
			});
			context.getInput().pressKey(InputConstants.KEY_K);
			context.waitTicks(30);
			log("K screen=" + screen(context));
			context.takeScreenshot("menu-lectern");
			reach(context, "LecternRoller/search");
			type(context, "unbr");
			context.takeScreenshot("menu-lectern-search");
			reach(context, "LecternRoller/minecraft:unbreaking");
			log("book=" + context.computeOnClient(client -> {
				Object config = get(Aoba.getInstance().moduleManager.lecternroller,
						net.aoba.module.modules.world.LecternRoller.class, "config");
				try {
					return (String) config.getClass().getField("enchantment").get(config);
				} catch (Exception e) {
					throw new RuntimeException(e);
				}
			}));
			context.getInput().pressKey(InputConstants.KEY_ESCAPE);
			context.waitTicks(20);
			trading(context, world);
		}
	}
}
