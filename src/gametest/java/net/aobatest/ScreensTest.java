package net.aobatest;

import com.mojang.blaze3d.platform.InputConstants;

import net.aoba.Aoba;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;

public class ScreensTest implements FabricClientGameTest {
	@Override
	public void runTest(ClientGameTestContext context) {
		try (TestSingleplayerContext world = context.worldBuilder().create()) {
			context.waitTicks(100);
			context.runOnClient(client -> Aoba.getInstance().moduleManager.worldmap.state.setValue(true));
			world.getServer().runCommand("time set day");
			world.getServer().runCommand("gamemode creative @a");
			String[] mobs = { "zombie", "cow", "pig", "sheep", "creeper", "skeleton", "enderman", "spider", "villager",
					"wolf" };
			for (int i = 0; i < mobs.length; i++) {
				double angle = Math.PI * 2 * i / mobs.length;
				world.getServer().runCommand("execute at @p run summon " + mobs[i] + " ~" + Math.round(Math.cos(angle) * 11)
						+ " ~ ~" + Math.round(Math.sin(angle) * 11) + " {NoAI:1b,Rotation:[" + (i * 36) + "f,0f]}");
			}
			context.runOnClient(client -> Aoba.getInstance().moduleManager.worldmap.zoom.setValue(3f));
			context.waitTicks(100);
			context.takeScreenshot("1-minimap");
			context.getInput().pressKey(InputConstants.KEY_U);
			context.waitTicks(40);
			context.takeScreenshot("2-waypoints");
			context.runOnClient(client -> client.gui.setScreen(null));
			context.waitTicks(10);

			context.getInput().pressKey(InputConstants.KEY_RSHIFT);
			context.waitTicks(40);
			context.getInput().typeChars("minimap");
			context.waitTicks(20);
			context.getInput().setCursorPos(215, 145);
			context.waitTicks(5);
			context.getInput().pressMouse(0);
			context.waitTicks(40);
			context.takeScreenshot("3-settings");
			context.runOnClient(client -> client.gui.setScreen(null));

			world.getServer().runCommand("execute in minecraft:the_nether run tp @p 0 60 0");
			context.waitTicks(100);
			world.getServer().runCommand("execute at @p run fill ~-12 ~ ~-12 ~12 ~5 ~12 air");
			world.getServer().runCommand("execute at @p run fill ~-12 ~-1 ~-12 ~12 ~-1 ~12 netherrack");
			world.getServer().runCommand("execute at @p run fill ~4 ~-1 ~-12 ~7 ~-1 ~12 lava");
			context.waitTicks(200);
			context.takeScreenshot("4-nether");
		}
	}
}
