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
		for (String name : new String[] { "Movement", "Render", "World", "Misc", "HUD", "Friends", "Settings", "Combat" }) {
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

	@Override
	public void runTest(ClientGameTestContext context) {
		context.getInput().resizeWindow(1920, 1080);
		try (TestSingleplayerContext world = context.worldBuilder().create()) {
			context.waitTicks(100);
			log("constants left=" + InputConstants.MOUSE_BUTTON_LEFT + " right=" + InputConstants.MOUSE_BUTTON_RIGHT + " middle=" + InputConstants.MOUSE_BUTTON_MIDDLE);
			run(context, 1920, 1080, "big");
			run(context, 1280, 720, "mid");
		}
	}
}
