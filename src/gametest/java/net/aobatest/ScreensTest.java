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
			for (String mob : new String[] { "zombie", "cow", "pig", "sheep", "creeper", "skeleton" })
				world.getServer().runCommand("execute at @p run summon " + mob + " ~" + (mob.length() * 2 - 9)
						+ " ~ ~" + (mob.charAt(0) % 9 - 4) + " {NoAI:1b}");
			context.waitTicks(200);
			context.takeScreenshot("1-minimap");

			context.getInput().pressKey(InputConstants.KEY_RSHIFT);
			context.waitTicks(60);
			context.takeScreenshot("2-menu");
			context.runOnClient(client -> client.gui.setScreen(null));
			context.waitTicks(10);

			context.getInput().pressKey(InputConstants.KEY_M);
			context.waitTicks(60);
			context.takeScreenshot("3-worldmap");
			context.runOnClient(client -> client.gui.setScreen(null));
			context.waitTicks(10);

			context.getInput().pressKey(InputConstants.KEY_U);
			context.waitTicks(40);
			context.takeScreenshot("4-waypoints");
			context.runOnClient(client -> client.gui.setScreen(null));
		}
	}
}
