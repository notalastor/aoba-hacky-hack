package net.aobatest;

import java.lang.reflect.Method;
import java.util.Set;
import java.util.UUID;

import com.mojang.authlib.GameProfile;

import io.netty.channel.embedded.EmbeddedChannel;
import net.aoba.Aoba;
import net.aoba.managers.rotation.RotationMode;
import net.aoba.module.Module;
import net.aoba.settings.Setting;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.screenshot.TestScreenshotOptions;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

public class CombatTest implements FabricClientGameTest {
	private ClientGameTestContext context;
	private net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext srv;
	private ServerPlayer dummy;

	private static void log(String s) {
		System.out.println("PROBE " + s);
		System.out.flush();
	}

	private static void vulnerable(net.minecraft.world.entity.Entity e) {
		try {
			var field = net.minecraft.world.entity.Entity.class.getDeclaredField("invulnerableTime");
			field.setAccessible(true);
			field.setInt(e, 0);
		} catch (ReflectiveOperationException x) {
			throw new RuntimeException(x);
		}
	}

	private void cmd(String c) {
		srv.runCommand(c);
	}

	@SuppressWarnings("unchecked")
	private static <T> void set(Module module, String id, T value) {
		for (Setting<?> s : module.getSettings())
			if (s.ID.equals(id) || s.ID.equals(id + "_v2")) {
				((Setting<T>) s).setValue(value);
				return;
			}
		log("NO SETTING " + id);
	}

	private static void enable(Module module, boolean on) {
		if (module.state.getValue() != on)
		module.state.setValue(on);
	}

	private static int count(Minecraft client, net.minecraft.world.item.Item item) {
		int n = 0;
		for (int i = 0; i < 36; i++) {
			ItemStack stack = client.player.getInventory().getItem(i);
			if (stack.is(item))
				n += stack.getCount();
		}
		return n;
	}

	private void spawnDummy() {
		dummy = srv.computeOnServer(server -> {
			CommonListenerCookie cookie = CommonListenerCookie
					.createInitial(new GameProfile(UUID.nameUUIDFromBytes("Dummy".getBytes()), "Dummy"), false);
			ServerPlayer p = new ServerPlayer(server, server.overworld(), cookie.gameProfile(),
					cookie.clientInformation());
			Connection connection = new Connection(PacketFlow.SERVERBOUND);
			new EmbeddedChannel(connection);
			server.getPlayerList().placeNewPlayer(connection, p, cookie);
			for (Method method : p.connection.getClass().getMethods()) {
				Class<?>[] types = method.getParameterTypes();
				if (types.length == 1 && types[0].getSimpleName().contains("PlayerLoaded")) {
					try {
						var make = types[0].getDeclaredConstructors()[0];
						make.setAccessible(true);
						method.invoke(p.connection, make.newInstance(new Object[make.getParameterCount()]));
						log("dummy marked loaded via " + method.getName());
					} catch (ReflectiveOperationException e) {
						log("loaded failed " + e);
					}
				}
			}
			return p;
		});
		context.waitTicks(100);
	}

	private void placeDummy(double x, double z) {
		cmd("tp Dummy " + x + " 101 " + z);
		srv.runOnServer(server -> {
			dummy.setHealth(1000);
			vulnerable(dummy);
		});
		context.waitTicks(20);
	}

	private void zombie(double x) {
		cmd("summon zombie " + x + " 101 0.5 {NoAI:1b,PersistenceRequired:1b,attributes:[{id:\"minecraft:max_health\",base:1000}],Health:1000f}");
		context.waitTicks(20);
	}

	private float zombieHealth() {
		return srv.computeOnServer(server -> {
			for (var e : server.overworld().getAllEntities())
				if (e.getType() == EntityTypes.ZOMBIE && e instanceof LivingEntity living)
					return living.getHealth();
			return -1f;
		});
	}

	private String hands() {
		return context.computeOnClient(client -> "slot=" + client.player.getInventory().getSelectedSlot() + " held="
				+ client.player.getMainHandItem() + " using=" + client.player.isUsingItem());
	}


	private static net.aoba.managers.ModuleManager m() {
		return Aoba.getInstance().moduleManager;
	}

	private void on(Module... modules) {
		context.runOnClient(c -> {
			for (Module x : modules)
				enable(x, true);
		});
		context.waitTicks(2);
	}

	private void off(Module... modules) {
		context.runOnClient(c -> {
			for (Module x : modules)
				enable(x, false);
		});
		context.waitTicks(2);
	}

	private void keys(boolean down, String... names) {
		for (String n : names) {
			java.util.function.Function<net.minecraft.client.Options, net.minecraft.client.KeyMapping> k = o -> switch (n) {
				case "w" -> o.keyUp;
				case "jump" -> o.keyJump;
				case "use" -> o.keyUse;
				case "attack" -> o.keyAttack;
				default -> o.keyShift;
			};
			if (down)
				context.getInput().holdKey(k);
			else
				context.getInput().releaseKey(k);
		}
	}

	private double[] pos() {
		return context.computeOnClient(c -> new double[] { c.player.getX(), c.player.getY(), c.player.getZ() });
	}

	private String at() {
		double[] p = pos();
		double[] q = srv.computeOnServer(server -> {
			var pl = player(server);
			return new double[] { pl.getX(), pl.getY(), pl.getZ() };
		});
		return String.format("client=%.2f,%.2f,%.2f server=%.2f,%.2f,%.2f", p[0], p[1], p[2], q[0], q[1], q[2]);
	}

	private ServerPlayer player(net.minecraft.server.MinecraftServer server) {
		for (ServerPlayer p : server.getPlayerList().getPlayers())
			if (!p.getGameProfile().name().equals("Dummy"))
				return p;
		throw new IllegalStateException("no player");
	}

	private float hp() {
		context.waitTicks(2);
		return srv.computeOnServer(server -> player(server).getHealth());
	}

	private int entities(net.minecraft.world.entity.EntityType<?> type) {
		return srv.computeOnServer(server -> {
			int n = 0;
			for (var e : server.overworld().getAllEntities())
				if (e.getType() == type && e.isAlive())
					n++;
			return n;
		});
	}

	private void specials() {
		var mm = m();
		java.util.Map<net.minecraft.core.BlockPos, String> parts = new java.util.LinkedHashMap<>();
		String[] row = { "candle[candles=3,lit=false]", "sea_pickle[pickles=2,waterlogged=false]", "snow[layers=3]",
				"potted_poppy", "farmland", "dirt_path", "oak_trapdoor[facing=east,half=bottom,open=true]",
				"lever[face=floor,facing=east,powered=true]", "note_block[note=2]", "observer[facing=up]",
				"campfire[facing=east,lit=false]", "candle[candles=1,lit=true]" };
		for (int i = 0; i < row.length; i++)
			parts.put(new net.minecraft.core.BlockPos((i % 4) * 2, 0, (i / 4) * 2), "minecraft:" + row[i]);
		// Two double chests and a single one right beside the first.
		parts.put(new net.minecraft.core.BlockPos(0, 0, 6), "minecraft:chest[facing=west,type=left]");
		parts.put(new net.minecraft.core.BlockPos(0, 0, 5), "minecraft:chest[facing=west,type=right]");
		parts.put(new net.minecraft.core.BlockPos(0, 0, 7), "minecraft:chest[facing=west,type=single]");
		parts.put(new net.minecraft.core.BlockPos(4, 0, 6), "minecraft:chest[facing=south,type=left]");
		parts.put(new net.minecraft.core.BlockPos(3, 0, 6), "minecraft:chest[facing=south,type=right]");
		test("specials", () -> {
			context.runOnClient(c -> writeHouse(net.aoba.module.modules.world.AutoBuild.folder().resolve("parts.litematic"), parts, 7, 1, 8));
			cmd("fill -10 101 -10 14 110 14 air");
			cmd("fill -10 100 -10 14 100 14 stone");
			String[] items = { "candle 8", "sea_pickle 4", "snow 8", "flower_pot 1", "poppy 1", "dirt 4", "iron_hoe 1",
					"iron_shovel 1", "flint_and_steel 1" };
			for (int i = 0; i < items.length; i++)
				give(i, items[i]);
			String[] more = { "oak_trapdoor 1", "lever 1", "note_block 1", "observer 1", "campfire 1", "chest 5" };
			for (int i = 0; i < more.length; i++)
				cmd("item replace entity @a[name=!Dummy] inventory." + i + " with " + more[i]);
			tp(-1.5, 101, 2.5, -90, 30);
			context.runOnClient(c -> {
				set(mm.autobuild, "autobuild_file", "parts.litematic");
				set(mm.autobuild, "autobuild_placement", "parts.litematic|0,101,0,0");
			});
			on(mm.autobuild);
			double[][] stops = { { -1.5, 1.5 }, { 2.5, 1.5 }, { 5.5, 1.5 }, { 2.5, 3.5 }, { 1.5, 5.5 }, { -1.5, 6.5 },
					{ 3.5, 8.5 }, { 3.5, 4.5 }, { 7.5, 4.5 }, { 2.5, -1.5 }, { -1.5, 1.5 }, { 1.5, 5.5 }, { 3.5, 8.5 } };
			for (double[] stop : stops) {
				cmd("tp @a[name=!Dummy] " + stop[0] + " 101 " + stop[1]);
				context.waitTicks(100);
				r("Specials at " + stop[0] + "," + stop[1] + " left=" + context.computeOnClient(c -> ((java.util.List<?>) field(mm.autobuild, "todo")).size())
						+ " on=" + mm.autobuild.state.getValue() + " status=" + field(mm.autobuild, "status"));
			}
			r("Specials report " + srv.computeOnServer(server -> {
				StringBuilder bad = new StringBuilder();
				int right = 0;
				for (var e : parts.entrySet()) {
					var at = e.getKey().offset(0, 101, 0);
					String got = server.overworld().getBlockState(at).toString();
					String want = e.getValue();
					boolean ok = got.contains("{" + (want.contains("[") ? want.substring(0, want.indexOf('[')) : want) + "}");
					if (ok && want.contains("["))
						for (String kv : want.substring(want.indexOf('[') + 1, want.length() - 1).split(","))
							ok &= got.matches(".*[\\[,]" + kv + "[,\\]].*");
					if (ok)
						right++;
					else
						bad.append(e.getKey().toShortString()).append(" want ").append(want).append(" got ").append(got).append(" ; ");
				}
				return "right=" + right + "/" + parts.size() + " " + bad;
			}));
			cmd("tp @a[name=!Dummy] -3.5 105 -2.5 -50 35");
			context.waitTicks(20);
			shot("audit_specials");
		});
	}

	/** How many loaded chunks around the player have 0, 1, 2, 3+ sections with leftover palette entries. */
	private String leftovers() {
		return context.computeOnClient(c -> {
			int[] n = new int[4];
			int cx = c.player.getBlockX() >> 4, cz = c.player.getBlockZ() >> 4, isNew = 0, isOld = 0;
			var data = m().worldmap.getData();
			for (int x = cx - 4; x <= cx + 4; x++)
				for (int z = cz - 4; z <= cz + 4; z++) {
					if (!c.level.hasChunk(x, z))
						continue;
					n[Math.min(3, net.aoba.module.modules.render.WorldMap.leftoverSections(c.level.getChunk(x, z)))]++;
					var tile = data.tiles.get(net.aoba.map.MapData.key(x, z));
					if (tile != null && tile.trail == net.aoba.map.MapData.NEW)
						isNew++;
					if (tile != null && tile.trail == net.aoba.map.MapData.OLD)
						isOld++;
				}
			return "leftovers0/1/2/3+=" + n[0] + "/" + n[1] + "/" + n[2] + "/" + n[3] + " marked new=" + isNew + " old=" + isOld;
		});
	}

	private void trails() {
		var mm = m();
		test("trails", () -> {
			cmd("gamemode spectator @a[name=!Dummy]");
			String[] dims = { "overworld", "the_nether" };
			for (String dim : dims) {
				int y = dim.equals("overworld") ? 150 : 100;
				// Generate an area with nothing recording, leave until it is saved and dropped, then come back.
				context.runOnClient(c -> { enable(mm.chunktrails, false); enable(mm.worldmap, false); });
				cmd("execute in minecraft:" + dim + " run tp @a[name=!Dummy] 3000 " + y + " 3000 0 30");
				context.waitTicks(300);
				cmd("execute in minecraft:" + dim + " run tp @a[name=!Dummy] 8000 " + y + " 8000 0 30");
				context.waitTicks(500);
				cmd("save-all flush");
				context.waitTicks(100);
				on(mm.chunktrails);
				context.waitTicks(40);
				cmd("execute in minecraft:" + dim + " run tp @a[name=!Dummy] 3000 " + y + " 3000 0 30");
				context.waitTicks(300);
				r("Trails " + dim + " revisited (want old) " + leftovers());
				// Half a chunk grid further south is partly never generated.
				cmd("execute in minecraft:" + dim + " run tp @a[name=!Dummy] 3000 " + y + " 3400 0 30");
				context.waitTicks(300);
				r("Trails " + dim + " beyond (want new) " + leftovers());
			}
			// Follow: stand north of the old area facing roughly south.
			cmd("execute in minecraft:overworld run tp @a[name=!Dummy] 3000 150 2930 30 25");
			context.waitTicks(200);
			shot("audit_trails_edge");
			context.runOnClient(c -> set(mm.chunktrails, "chunktrails_follow", true));
			context.waitTicks(60);
			r("Trails follow yaw=" + context.computeOnClient(c -> c.player.getYRot()) + " following=" + ((net.aoba.settings.Setting<?>) field(mm.chunktrails, "follow")).getValue());
			shot("audit_trails_follow");
			off(mm.chunktrails);
		});
	}

	private Runnable relog;

	private void flight(String label, boolean kick) {
		var mm = m();
		// The flight before may still be steering, or have ended in a death.
		context.runOnClient(c -> {
			net.aoba.map.Pathing.command("stop");
			if (c.player.isDeadOrDying()) {
				c.player.respawn();
				c.gui.setScreen(null);
			}
		});
		context.waitTicks(40);
		on(mm.worldmap);
		// Spectator while the platform is built, so nobody falls into the lava meanwhile.
		cmd("gamemode spectator @a[name=!Dummy]");
		cmd("execute in minecraft:the_nether run tp @a[name=!Dummy] 0.5 80 0.5 -90 0");
		context.waitTicks(200);
		cmd("execute in minecraft:the_nether run fill -3 79 -3 3 79 3 netherrack");
		cmd("execute in minecraft:the_nether run fill -3 80 -3 3 87 3 air");
		cmd("execute in minecraft:the_nether run tp @a[name=!Dummy] 0.5 80 0.5 -90 0");
		cmd("clear @a[name=!Dummy]");
		cmd("gamemode survival @a[name=!Dummy]");
		cmd("effect give @a[name=!Dummy] instant_health 1 10");
		cmd("item replace entity @a[name=!Dummy] inventory.0 with elytra");
		// A few weak rockets ready, the good ones buried in the inventory.
		cmd("item replace entity @a[name=!Dummy] hotbar.0 with firework_rocket 3");
		cmd("item replace entity @a[name=!Dummy] inventory.5 with firework_rocket[fireworks={flight_duration:3}] 64");
		context.waitTicks(20);
		on(mm.nethertravel);
		for (int i = 1; i <= 36; i++) {
			context.waitTicks(100);
			r("Travel " + label + " t=" + i * 5 + "s " + context.computeOnClient(c -> "pos=" + c.player.blockPosition().toShortString()
					+ " flying=" + c.player.isFallFlying() + " hp=" + c.player.getHealth() + " on=" + mm.nethertravel.state.getValue()
					+ " rockets=" + net.aobatest.CombatTest.rockets(c) + " status=" + field(mm.nethertravel, "status")));
			if (kick && i == 2) {
				relog.run();
				context.waitTicks(20);
				r("Travel " + label + " rejoined " + context.computeOnClient(c -> "pos=" + c.player.blockPosition().toShortString()
						+ " flying=" + c.player.isFallFlying() + " on=" + mm.nethertravel.state.getValue() + " status=" + field(mm.nethertravel, "status")));
			}
			if (!mm.nethertravel.state.getValue())
				break;
		}
		r("Travel " + label + " map regions in memory=" + context.computeOnClient(c -> mm.worldmap.getData().loadedRegions()));
		off(mm.nethertravel);
		context.waitTicks(100);
	}

	public static String rockets(Minecraft client) {
		int hotbar = 0, all = 0;
		for (int i = 0; i < 36; i++) {
			var stack = client.player.getInventory().getItem(i);
			if (stack.is(net.minecraft.world.item.Items.FIREWORK_ROCKET)) {
				all += stack.getCount();
				if (i < 9)
					hotbar += stack.getCount();
			}
		}
		return hotbar + "/" + all;
	}

	private void travel() {
		var mm = m();
		test("travel", () -> {
			cmd("gamemode creative @a[name=!Dummy]");
			context.runOnClient(c -> {
				net.aoba.module.modules.world.oresim.OreSeeds.shared().type("1234567");
				set(mm.nethertravel, "nethertravel_x", "4800");
				set(mm.nethertravel, "nethertravel_z", "800");
				set(mm.nethertravel, "nethertravel_overworld", true);
			});
			// Control: does this harness manage a plain rejoin at all?
			relog.run();
			r("Travel control rejoin ok=" + context.computeOnClient(c -> c.player != null));
			context.runOnClient(c -> set(mm.nethertravel, "nethertravel_saving", net.aoba.module.modules.movement.NetherTravel.Saving.BALANCED));
			flight("KICK", true);
		});
	}

	private String mapCount(int cx, int cz) {
		return context.computeOnClient(c -> {
			var data = m().worldmap.getData();
			int painted = 0, all = 0;
			for (int x = cx - 8; x <= cx + 8; x++)
				for (int z = cz - 8; z <= cz + 8; z++) {
					all++;
					var tile = data.tiles.get(net.aoba.map.MapData.key(x, z));
					if (tile != null && java.util.Arrays.stream(tile.colors).anyMatch(v -> v != 0))
						painted++;
				}
			return painted + "/" + all;
		});
	}

	private void mapping() {
		var mm = m();
		test("mapping", () -> {
			on(mm.worldmap);
			on(mm.autoreconnect);
			cmd("gamemode spectator @a[name=!Dummy]");
			for (String dim : new String[] { "the_nether", "overworld" }) {
				for (int x = 0; x <= 2000; x += 250) {
					cmd("execute in minecraft:" + dim + " run tp @a[name=!Dummy] " + x + " 100 0 -90 30");
					context.waitTicks(100);
				}
				r("Map " + dim + " painted at start=" + mapCount(0, 0) + " middle=" + mapCount(62, 0) + " end=" + mapCount(125, 0));
			}
			cmd("kick @a[name=!Dummy]");
			context.waitTicks(40);
			r("Map after kick screen=" + context.computeOnClient(c -> c.gui.screen() == null ? "none" : c.gui.screen().getClass().getSimpleName()));
			context.waitTicks(400);
			r("Map rejoined=" + context.computeOnClient(c -> c.player != null) + " players on server="
					+ srv.computeOnServer(server -> server.getPlayerList().getPlayers().size()));
			r("Map overworld after rejoin start=" + mapCount(0, 0) + " middle=" + mapCount(62, 0) + " end=" + mapCount(125, 0));
			context.runOnClient(c -> c.gui.setScreen(new net.aoba.gui.screens.WorldMapScreen(mm.worldmap)));
			context.waitTicks(40);
			shot("audit_map_near");
			context.runOnClient(c -> {
				var screen = c.gui.screen();
				screen.mouseScrolled(screen.width / 2.0, screen.height / 2.0, 0, -10);
			});
			context.waitTicks(100);
			shot("audit_map_far");
			context.runOnClient(c -> c.gui.setScreen(null));
		});
	}

	private void leave() {
		srv.runOnServer(server -> server.getPlayerList().remove(dummy));
		context.waitTicks(30);
	}

	private String spotCount() {
		return String.valueOf((int) context.computeOnClient(c -> m().logoutspots.count()));
	}

	private void screen(java.util.function.Function<Minecraft, net.minecraft.client.gui.screens.Screen> make) {
		context.runOnClient(c -> c.gui.setScreen(make.apply(c)));
		context.waitTicks(20);
	}

	private static Object field(Object target, Class<?> owner, String name) {
		try {
			var f = owner.getDeclaredField(name);
			f.setAccessible(true);
			return f.get(target);
		} catch (ReflectiveOperationException e) {
			throw new AssertionError(e);
		}
	}

	/** Drags a slider of the open client menu to a fraction of its width, with the real mouse. */
	private void slide(String id, double fraction) {
		double[] p = context.computeOnClient(c -> {
			var screen = c.gui.screen();
			var k = net.aoba.gui.screens.AobaClickScreen.class;
			float zoom = (Float) field(screen, k, "zoom");
			float ox = ((Number) field(screen, k, "originX")).floatValue(), oy = ((Number) field(screen, k, "originY")).floatValue();
			for (Object hit : (java.util.List<?>) field(screen, k, "hits")) {
				Class<?> h = hit.getClass();
				if (!((String) field(hit, h, "id")).contains(id))
					continue;
				float x = (Float) field(hit, h, "x"), y = (Float) field(hit, h, "y"), w = (Float) field(hit, h, "w"), tall = (Float) field(hit, h, "h");
				double scale = c.getWindow().getGuiScale();
				return new double[] { (ox + zoom * (x + 4 + (w - 8) * fraction)) * scale, (oy + zoom * (y + tall / 2)) * scale };
			}
			return null;
		});
		if (p == null) {
			r("NOHIT " + id);
			return;
		}
		context.getInput().setCursorPos(p[0], p[1]);
		context.waitTicks(3);
		context.getInput().pressMouse(com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT);
		context.waitTicks(10);
		if (id.contains("hue"))
			context.getInput().releaseMouse(com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT);
		context.waitTicks(5);
	}

	private void values(String when) {
		context.runOnClient(c -> {
			var b = new StringBuilder("PROBE R " + when);
			for (var st : net.aoba.gui.theme.Theme.SETTINGS)
				b.append(" ").append(st.ID).append("=").append(st.getValue());
			System.out.println(b);
		});
	}

	private void everywhere(String tag) {
		screen(c -> null);
		context.waitTicks(10);
		shot("audit_" + tag + "1_hud");
		screen(c -> new net.minecraft.client.gui.screens.inventory.InventoryScreen(c.player));
		shot("audit_" + tag + "2_inventory");
		screen(c -> new net.minecraft.client.gui.screens.PauseScreen(true));
		shot("audit_" + tag + "3_pause");
		context.clickScreenButton("menu.options");
		context.waitTicks(10);
		context.clickScreenButton("options.video");
		context.waitTicks(20);
		shot("audit_" + tag + "4_video");
		screen(c -> new net.aoba.gui.screens.AobaClickScreen());
		shot("audit_" + tag + "5_clickgui");
	}

	private void themeShots() {
		test("theme", () -> {
			cmd("time set noon");
			cmd("tp @a[name=!Dummy] 0.5 101 0.5 -90 10");
			cmd("item replace entity @a[name=!Dummy] armor.head with diamond_helmet");
			context.runOnClient(c -> {
				var gui = Aoba.getInstance().guiManager;
				for (var hud : java.util.List.of(gui.armorHud, gui.watermarkHud, gui.coordsHud, gui.fpsHud, gui.inputHud))
					hud.activated.setValue(true);
				enable(m().worldmap, true);
				var k = net.aoba.gui.screens.AobaClickScreen.class;
				try {
					var page = k.getDeclaredField("page");
					page.setAccessible(true);
					page.set(null, "Settings");
				} catch (ReflectiveOperationException e) {
					throw new AssertionError(e);
				}
				((java.util.Set<String>) field(null, k, "expanded")).add("theme");
			});
			context.waitTicks(40);
			values("before");
			everywhere("a");
			screen(c -> new net.aoba.gui.screens.AobaClickScreen());
			slide("ui_theme_hud_hue_a", 0.69);
			shot("audit_b0_dragged");
			slide("ui_theme_hud_hue_b", 0.89);
			values("after");
			everywhere("b");
			// Colour changing on, by clicking its switch: containers and menu should both move on.
			screen(c -> new net.aoba.gui.screens.AobaClickScreen());
			slide("ui_theme_hud_cycle", 0.95);
			context.getInput().releaseMouse(com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT);
			context.waitTicks(10);
			values("cycling");
			everywhere("c");
			// Unlinked: the client menu gets its own pair again.
			context.runOnClient(c -> {
				net.aoba.gui.theme.Theme.hudCycle.setValue(false);
				net.aoba.gui.theme.Theme.linked.setValue(false);
			});
			screen(c -> new net.aoba.gui.screens.AobaClickScreen());
			slide("ui_theme_client_hue_a", 0.40);
			values("unlinked");
			shot("audit_d0_unlinked");
		});
	}

	private String at(int x, int y, int z) {
		return srv.computeOnServer(server -> server.overworld().getBlockState(new net.minecraft.core.BlockPos(x, y, z))
				.getBlock().getDescriptionId().replace("block.minecraft.", ""));
	}

	private String where() {
		return srv.computeOnServer(server -> server.getPlayerList().getPlayers().stream().filter(x -> x != dummy)
				.map(x -> String.format("x=%.1f z=%.1f", x.getX(), x.getZ())).findFirst().orElse("?"));
	}

	private void throwPearl(String label, boolean wind, String aimMode) {
		var mm = m();
		String me = "@a[name=!Dummy]";
		cmd("clear " + me);
		cmd("effect give " + me + " resistance 60 4 true");
		cmd("tp " + me + " 0.5 101 0.5 -90 -5");
		cmd("give " + me + " ender_pearl 4");
		cmd("give " + me + " wind_charge 4");
		context.runOnClient(c -> {
			c.player.getInventory().setSelectedSlot(8);
			for (Setting<?> st : mm.keyPearl.getSettings()) {
				if (st.ID.equals("keypearl_aim"))
					((Setting<net.aoba.module.modules.combat.KeyPearl.Aim>) st)
							.setValue(net.aoba.module.modules.combat.KeyPearl.Aim.valueOf(aimMode));
			}
		});
		context.waitTicks(30);
		on(mm.keyPearl);
		context.waitTicks(100);
		r("Pearl " + label + " at " + where() + " pearls=" + context.computeOnClient(c -> count(c, net.minecraft.world.item.Items.ENDER_PEARL))
				+ " charges=" + context.computeOnClient(c -> count(c, net.minecraft.world.item.Items.WIND_CHARGE))
				+ " yaw=" + context.computeOnClient(c -> c.player.getYRot()) + " pitch=" + context.computeOnClient(c -> c.player.getXRot())
				+ " slot=" + context.computeOnClient(c -> c.player.getInventory().getSelectedSlot()));
	}

	private float myHp() {
		return srv.computeOnServer(server -> server.getPlayerList().getPlayers().stream().filter(x -> x != dummy)
				.map(net.minecraft.server.level.ServerPlayer::getHealth).findFirst().orElse(-1f));
	}

	private float victimLife() {
		return srv.computeOnServer(server -> dummy.getHealth());
	}

	private String slotAndPitch() {
		return context.computeOnClient(c -> "slot=" + c.player.getInventory().getSelectedSlot() + " pitch=" + c.player.getXRot());
	}

	private void arena() {
		cmd("fill -12 101 -12 12 112 12 air");
		cmd("fill -12 100 -12 12 100 12 stone");
		cmd("kill @e[type=!player]");
		context.waitTicks(2);
		cmd("tp @a[name=!Dummy] 0.5 101 0.5 -90 0");
		srv.runOnServer(server -> {
			for (ServerPlayer p : server.getPlayerList().getPlayers())
				p.setHealth(p == dummy ? 1000 : 20);
		});
		context.waitTicks(5);
	}

	private void kit(String... items) {
		cmd("clear @a[name=!Dummy]");
		for (String i : items)
			cmd("give @a[name=!Dummy] " + i);
		context.runOnClient(c -> c.player.getInventory().setSelectedSlot(0));
		context.waitTicks(5);
	}

	private double top(int ticks) {
		double best = pos()[1];
		for (int i = 0; i < ticks; i++) {
			context.waitTicks(1);
			best = Math.max(best, pos()[1]);
		}
		return best;
	}

	private void batch() {
		var mm = m();
		test("stress", () -> {
			arena();
			placeDummy(4.5, 0.5);
			cmd("setblock 5 101 3 chest");
			cmd("setblock 5 101 -3 spawner");
			java.util.List<Module> list = context.computeOnClient(c -> mm.modules.stream()
					.filter(x -> x.getCategory().getName().equals("Render")
							|| x.getName().matches("LandingSpot|AreaMiner|AnchorHunter|ElytraFinder|HitEffects"))
					.toList());
			for (Module module : list) {
				r("stress on " + module.getName());
				on(module);
				context.waitTicks(8);
				context.setScreen(() -> net.aoba.gui.screens.AobaClickScreen.openAt(module));
				context.waitTicks(8);
				context.setScreen(() -> null);
				for (var setting : module.getSettings()) {
					if (setting.ID.startsWith("state.") || setting.ID.startsWith("key."))
						continue;
					r("stress set " + setting.ID);
					context.runOnClient(c -> {
						if (setting instanceof net.aoba.settings.types.BooleanSetting flag) {
							flag.setValue(!flag.getValue());
						} else if (setting instanceof net.aoba.settings.types.FloatSetting number) {
							number.setValue(number.max_value);
						}
					});
					context.waitTicks(4);
					context.runOnClient(c -> {
						if (setting instanceof net.aoba.settings.types.BooleanSetting flag)
							flag.setValue(!flag.getValue());
						else if (setting instanceof net.aoba.settings.types.FloatSetting number)
							number.setValue(number.min_value);
					});
					context.waitTicks(4);
				}
			}
			r("stress all-on");
			context.getInput().pressKey(com.mojang.blaze3d.platform.InputConstants.KEY_F3);
			context.waitTicks(20);
			context.getInput().pressKey(com.mojang.blaze3d.platform.InputConstants.KEY_F3);
			r("stress hud");
			context.runOnClient(c -> {
				var gui = net.aoba.Aoba.getInstance().guiManager;
				for (var hud : new net.aoba.gui.navigation.HudWindow[] { gui.armorHud, gui.timeHud, gui.dayHud, gui.moduleArrayListHud,
						gui.watermarkHud, gui.coordsHud, gui.netherCoordsHud, gui.fpsHud, gui.pingHud, gui.speedHud, gui.inputHud, gui.minimapHud })
					hud.activated.setValue(true);
			});
			context.waitTicks(20);
			context.setScreen(() -> new net.aoba.gui.screens.HudMoveScreen(null));
			context.waitTicks(20);
			context.setScreen(() -> null);
			r("stress map");
			context.runOnClient(c -> mm.worldmap.state.setValue(true));
			context.waitTicks(20);
			context.runOnClient(c -> c.gui.setScreen(new net.aoba.gui.screens.WorldMapScreen(mm.worldmap)));
			context.waitTicks(40);
			shot("audit_oldmap");
			context.setScreen(() -> null);
			context.waitTicks(10);
			shot("audit_allon");
			r("stress save-load");
			context.runOnClient(c -> {
				try {
					net.aoba.managers.SettingManager.saveSettings();
				} catch (Exception e) {
					throw new RuntimeException(e);
				}
				net.aoba.managers.SettingManager.loadSettings();
			});
			context.waitTicks(20);
			r("stress relog");
			relog.run();
			context.waitTicks(100);
			r("stress done");
			list.forEach(this::off);
		});
	}

	private float food() {
		context.waitTicks(3);
		return srv.computeOnServer(server -> {
			var f = player(server).getFoodData();
			return f.getFoodLevel() + f.getSaturationLevel();
		});
	}

	private void tpLook(float yaw) {
		context.runOnClient(c -> {
			c.player.setYRot(yaw);
			c.player.setXRot(0);
		});
		context.waitTicks(3);
	}

	@Override
	public void runTest(ClientGameTestContext context) {
		this.context = context;
		context.getInput().resizeWindow(1280, 720);
		java.util.Properties props = new java.util.Properties();
		props.setProperty("level-type", "minecraft:normal");
		props.setProperty("level-seed", "1234567");
		props.setProperty("allow-flight", "true");
		props.setProperty("max-players", "10");
		try (var dedicated = context.worldBuilder().setUseConsistentSettings(false).createServer(props); var link = dedicated.connect()) {
			this.srv = dedicated;
			this.relog = () -> {
				link.close();
				context.waitTicks(200);
				try {
					dedicated.connect();
				} catch (AssertionError e) {
					log("Travel rejoin failed: " + context.computeOnClient(c -> String.valueOf(c.gui.screen() == null ? null
							: c.gui.screen().getNarrationMessage().getString())));
					throw e;
				}
				context.waitTicks(40);
			};
			context.waitTicks(100);
			cmd("gamerule send_command_feedback false");
			cmd("gamerule log_admin_commands false");
			cmd("gamerule show_advancement_messages false");
			cmd("difficulty normal");
			cmd("time set noon");
			cmd("weather clear");
			cmd("gamerule advance_time false");
			cmd("gamerule spawn_mobs false");
			cmd("gamemode creative @a");
			cmd("tp @a 0.5 101 0.5");
			cmd("fill -12 100 -12 12 100 12 stone");
			context.waitTicks(60);
			cmd("gamemode survival @a");
			spawnDummy();
			cmd("gamemode survival Dummy");
			cmd("attribute Dummy minecraft:max_health base set 1000");
			srv.runOnServer(server -> dummy.setHealth(1000));
			context.waitTicks(60);
			cmd("time set midnight");
			
			batch();
		}
		context.waitTicks(60);
		shot("audit_title");
		context.runOnClient(c -> net.aoba.gui.theme.Theme.neon.setValue(false));
		context.waitTicks(10);
		shot("audit_title_plain");
		screen(c -> new net.minecraft.client.gui.screens.worldselection.SelectWorldScreen(new net.minecraft.client.gui.screens.TitleScreen()));
		shot("audit_b1_singleplayer");
		screen(c -> new net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen(new net.minecraft.client.gui.screens.TitleScreen()));
		context.waitTicks(40);
		shot("audit_b2_multiplayer");
		log("done");
	}
}
