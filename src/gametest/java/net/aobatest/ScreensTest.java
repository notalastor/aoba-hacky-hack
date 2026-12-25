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

	private void run(ClientGameTestContext context, int w, int h, String tag) {
		context.getInput().resizeWindow(w, h);
		context.waitTicks(20);
		context.getInput().pressKey(InputConstants.KEY_RSHIFT);
		context.waitTicks(30);
		state(context, tag + " open");
		for (String name : new String[] { "Movement", "Render", "World", "Misc", "HUD", "Settings", "Combat" }) {
			click(context, "tab." + name);
			state(context, tag + " tab " + name);
		}
		for (String name : new String[] { "Render", "Misc", "Combat" }) {
			click(context, "side." + name);
			state(context, tag + " side " + name);
		}
		context.takeScreenshot(tag + "-menu");
		click(context, "classic");
		context.waitTicks(30);
		state(context, tag + " classic");
		context.takeScreenshot(tag + "-classic");
		double s = context.computeOnClient(client -> 1.0);
		int[][] tabs = context.computeOnClient(client -> {
			Object control = Aoba.getInstance().guiManager.clickGuiTabControl;
			Object strip = get(control, control.getClass(), "tabStrip");
			try {
				Method children = strip.getClass().getMethod("getChildren");
				List<?> cells = (List<?>) children.invoke(strip);
				int[][] out = new int[cells.size()][];
				for (int i = 0; i < cells.size(); i++) {
					Object r = cells.get(i).getClass().getMethod("getActualSize").invoke(cells.get(i));
					float x = (float) r.getClass().getMethod("x").invoke(r);
					float y = (float) r.getClass().getMethod("y").invoke(r);
					float cw = (float) r.getClass().getMethod("width").invoke(r);
					float ch = (float) r.getClass().getMethod("height").invoke(r);
					out[i] = new int[] { (int) (x + cw / 2), (int) (y + ch / 2) };
					log("classic cell " + i + " " + x + "," + y + " " + cw + "x" + ch);
				}
				return out;
			} catch (Exception e) {
				throw new RuntimeException(e);
			}
		});
		for (int i : new int[] { 0, 1, 2, 0 }) {
			if (i >= tabs.length)
				continue;
			context.getInput().setCursorPos(tabs[i][0] * s, tabs[i][1] * s);
			context.waitTicks(5);
			context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
			context.waitTicks(20);
			state(context, tag + " classic tab " + i);
			context.takeScreenshot(tag + "-classic-tab" + i);
		}
		context.getInput().pressKey(InputConstants.KEY_RSHIFT);
		context.waitTicks(20);
		state(context, tag + " closed classic");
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
		context.getInput().pressKey(InputConstants.KEY_K);
		context.waitTicks(20);
		context.takeScreenshot("book-screen");
		context.runOnClient(client -> client.gui.setScreen(null));
		context.waitTicks(10);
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

	private static boolean shown(Object module, net.minecraft.core.BlockPos pos) {
		try {
			var method = module.getClass().getDeclaredMethod("stillThere", net.minecraft.core.BlockPos.class);
			method.setAccessible(true);
			return (boolean) method.invoke(module, pos);
		} catch (ReflectiveOperationException e) {
			throw new AssertionError(e);
		}
	}

	private static String names(net.aoba.module.modules.world.oresim.OreSim module) {
		return String.valueOf(get(module, module.getClass(), "mined"));
	}

	@Override
	public void runTest(ClientGameTestContext context) {
		context.getInput().resizeWindow(1920, 1080);
		try (TestSingleplayerContext world = context.worldBuilder().setUseConsistentSettings(false).create()) {
			context.waitTicks(100);
			world.getServer().runCommand("gamemode spectator @a");
			world.getServer().runCommand("difficulty peaceful");
			world.getServer().runCommand("time set day");
			context.waitTicks(200);
			context.runOnClient(client -> {
				var module = Aoba.getInstance().moduleManager.oresim;
				for (String name : new String[] { "iron", "redstone", "lapis", "gold", "coal", "copper", "emerald" })
					for (var setting : module.getSettings())
						if (setting.ID.equals("oresim_" + name))
							((net.aoba.settings.types.BooleanSetting) setting).setValue(true);
				module.state.setValue(true);
			});
			context.waitTicks(400);
			log("accuracy " + context.computeOnClient(client -> {
				var module = Aoba.getInstance().moduleManager.oresim;
				java.util.Map<?, ?> chunks = (java.util.Map<?, ?>) get(module, module.getClass(), "chunks");
				java.util.Map<String, int[]> count = new java.util.TreeMap<>();
				for (Object chunk : chunks.values())
					for (var e : ((java.util.Map<?, ?>) chunk).entrySet())
						for (Object pos : (java.util.Set<?>) e.getValue()) {
							if (!shown(module, (net.minecraft.core.BlockPos) pos))
								continue;
							String type = e.getKey().toString();
							String want = type.equals("DEBRIS") ? "ancient_debris" : type.toLowerCase() + "_ore";
							String is = client.level.getBlockState((net.minecraft.core.BlockPos) pos).getBlock()
									.getDescriptionId();
							int[] c = count.computeIfAbsent(type, k -> new int[2]);
							c[0]++;
							if (is.contains(want))
								c[1]++;
						}
				StringBuilder out = new StringBuilder("chunks=" + chunks.size());
				count.forEach((k, v) -> out.append(" ").append(k).append(" ").append(v[1]).append("/").append(v[0]));
				return out.toString();
			}));

			context.runOnClient(client -> client.gui.setScreen(Aoba.getInstance().moduleManager.oresim.createScreen(null)));
			context.waitTicks(20);
			context.takeScreenshot("oresim-screen");
			context.runOnClient(client -> client.gui.setScreen(null));

			// Stand the player in a small room deep down, next to the diamonds.
			world.getServer().runCommand("execute at @a run tp @a ~ -54 ~");
			context.waitTicks(100);
			world.getServer().runCommand("execute at @a run fill ~-1 ~-1 ~-1 ~1 ~-1 ~1 stone");
			world.getServer().runCommand("execute at @a run fill ~-1 ~ ~-1 ~1 ~2 ~1 air");
			world.getServer().runCommand("gamemode survival @a");
			world.getServer().runCommand("effect give @a resistance infinite 4 true");
			world.getServer().runCommand("effect give @a fire_resistance infinite 0 true");
			world.getServer().runCommand("effect give @a saturation infinite 0 true");
			world.getServer().runCommand("item replace entity @a hotbar.0 with netherite_pickaxe[enchantments={efficiency:5}]");
			world.getServer().runCommand("item replace entity @a hotbar.1 with cobblestone 64");
			world.getServer().runCommand("item replace entity @a hotbar.2 with netherite_shovel[enchantments={efficiency:5}]");
			context.waitTicks(100);
			context.takeScreenshot("oresim-boxes");
			context.getInput().pressKey(InputConstants.KEY_J);
			for (int i = 0; i < 40; i++) {
				context.waitTicks(100);
				log("mine " + i + " " + context.computeOnClient(client -> {
					var module = Aoba.getInstance().moduleManager.oresim;
					return "mining=" + get(module, module.getClass(), "mining") + " mined=" + names(module) + " target="
							+ get(module, module.getClass(), "target") + " at=" + client.player.blockPosition();
				}));
				if (i == 2)
					context.takeScreenshot("oresim-mining");
			}
			log("inventory " + context.computeOnClient(client -> {
				StringBuilder out = new StringBuilder();
				for (int i = 0; i < 36; i++)
					if (!client.player.getInventory().getItem(i).isEmpty())
						out.append(client.player.getInventory().getItem(i)).append("; ");
				return out.toString();
			}));
			context.getInput().pressKey(InputConstants.KEY_J);
			context.waitTicks(20);
			context.takeScreenshot("oresim-stopped");
		}
	}
}
