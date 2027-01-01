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
		String me = "@a[name=!Dummy]";
		test("cart", () -> {
			arena();
			kit("bow[enchantments={flame:1}]", "rail 16", "tnt_minecart", "arrow 16");
			placeDummy(4.5, 0.5);
			float before = victimLife();
			on(mm.autocart);
			for (int i = 0; i < 25; i++) {
				context.waitTicks(1);
				r("cartstep " + i + " " + hands() + " arrows=" + entities(EntityTypes.ARROW));
			}
			context.waitTicks(20);
			r("cart dummyDamage=" + (before - victimLife()) + " carts=" + entities(EntityTypes.TNT_MINECART) + " rail=" + at(4, 101, 0) + " me=" + myHp());
		});
		test("windjump", () -> {
			arena();
			placeDummy(-10, -10);
			kit("wind_charge 8");
			on(mm.windjump);
			r("windjump rose=" + (top(25) - 101) + " hp=" + myHp());
			context.waitTicks(40);
		});
		test("pearlcatch", () -> {
			arena();
			kit("ender_pearl 4", "wind_charge 8");
			context.runOnClient(c -> c.player.setXRot(-35));
			cmd("effect give " + me + " resistance 30 4 true");
			context.waitTicks(3);
			on(mm.pearlcatch);
			String early = "";
			for (int i = 0; i < 12; i++) {
				context.waitTicks(1);
				r("pearl " + i + " " + srv.computeOnServer(server -> {
					StringBuilder b = new StringBuilder();
					for (var e : server.overworld().getAllEntities())
						if (e.getType() == EntityTypes.ENDER_PEARL || e.getType() == EntityTypes.WIND_CHARGE)
							b.append(e.getType() == EntityTypes.ENDER_PEARL ? "P " : "W ").append(e.position()).append(' ');
					return b.toString();
				}));
			}
			early = at();
			context.waitTicks(200);
			r("pearlcatch early " + early + " late " + at() + " pearls=" + context.computeOnClient(c -> count(c, Items.ENDER_PEARL)) + " charges=" + context.computeOnClient(c -> count(c, Items.WIND_CHARGE)));
		});
		test("chase", () -> {
			arena();
			kit("ender_pearl 4");
			cmd("effect give " + me + " resistance 30 4 true");
			cmd("fill -40 100 -12 12 100 12 stone");
			placeDummy(-3.5, 0.5);
			on(mm.autochase);
			context.waitTicks(5);
			srv.runOnServer(server -> {
				var pearl = new net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEnderpearl(server.overworld(), dummy, new ItemStack(Items.ENDER_PEARL));
				pearl.setPos(dummy.getX(), dummy.getEyeY(), dummy.getZ());
				pearl.shoot(-1, 0.4, 0, 0.8f, 0);
				server.overworld().addFreshEntity(pearl);
			});
			context.waitTicks(80);
			r("chase " + at() + " pearls=" + context.computeOnClient(c -> count(c, Items.ENDER_PEARL)));
			off(mm.autochase);
		});
		test("macebomber", () -> {
			arena();
			kit("wind_charge 8", "mace");
			placeDummy(4.5, 0.5);
			float before = victimLife();
			on(mm.macebomber);
			context.waitTicks(70);
			r("macebomber damage=" + (before - victimLife()) + " hp=" + myHp());
		});
		test("dodge", () -> {
			arena();
			placeDummy(-10, -10);
			kit("obsidian 16");
			on(mm.crystaldodge);
			cmd("setblock 3 100 0 obsidian");
			cmd("summon end_crystal 3.5 101 0.5");
			context.waitTicks(20);
			r("dodge cover=" + at(1, 101, 0) + " " + at());
			off(mm.crystaldodge);
		});
		test("miner", () -> {
			arena();
			placeDummy(-10, -10);
			kit("diamond_pickaxe", "cobblestone 64");
			cmd("fill 6 101 -2 8 103 0 stone");
			cmd("setblock 3 108 4 gold_block");
			cmd("fill -6 101 -2 -6 104 2 obsidian");
			cmd("setblock -8 101 0 emerald_block");
			context.waitTicks(5);
			context.runOnClient(c -> {
				set(mm.areaminer, "areaminer_corner1", "-9 101 -3");
				set(mm.areaminer, "areaminer_corner2", "9 109 5");
				set(mm.areaminer, "areaminer_only", "stone,gold_block,emerald_block");
			});
			on(mm.areaminer);
			int ticks = 0;
			while (ticks < 2400 && context.computeOnClient(c -> mm.areaminer.state.getValue())) {
				context.waitTicks(100);
				ticks += 100;
				r("miner t=" + ticks + " " + at() + " gold=" + at(3, 108, 4) + " emerald=" + at(-8, 101, 0) + " stone=" + at(7, 103, -1));
			}
			off(mm.areaminer);
			shot("audit_miner");
		});
		test("anchorhunt", () -> {
			arena();
			placeDummy(-10, -10);
			kit("diamond_pickaxe");
			cmd("setblock 8 101 6 respawn_anchor");
			context.runOnClient(c -> set(mm.anchorhunter, "anchorhunter_mine", true));
			on(mm.anchorhunter);
			context.waitTicks(400);
			r("anchorhunt block=" + at(8, 101, 6) + " " + at());
			off(mm.anchorhunter);
		});
		test("stash", () -> {
			arena();
			kit("ender_chest", "diamond_block 12", "netherite_ingot 3", "bread 5");
			on(mm.enderstash);
			context.waitTicks(60);
			r("stash diamondBlocks=" + context.computeOnClient(c -> count(c, Items.DIAMOND_BLOCK)) + " bread=" + context.computeOnClient(c -> count(c, Items.BREAD))
					+ " inChest=" + srv.computeOnServer(server -> player(server).getEnderChestInventory().countItem(Items.DIAMOND_BLOCK)));
		});
		test("kit", () -> {
			arena();
			kit("cobblestone 64", "golden_apple 10");
			context.runOnClient(c -> set(mm.hotbarkit, "hotbarkit_layout", "golden_apple,cobblestone,-,-,-,-,-,-,-"));
			on(mm.hotbarkit);
			context.waitTicks(30);
			r("kit slot0=" + context.computeOnClient(c -> c.player.getInventory().getItem(0).toString()) + " slot1=" + context.computeOnClient(c -> c.player.getInventory().getItem(1).toString()));
			off(mm.hotbarkit);
		});
		test("cleaner", () -> {
			arena();
			kit("stone 1", "stone 1");
			cmd("item replace entity " + me + " inventory.0 with rotten_flesh 20");
			cmd("item replace entity " + me + " inventory.1 with bread 2");
			on(mm.inventorycleaner);
			context.waitTicks(30);
			r("cleaner flesh=" + context.computeOnClient(c -> count(c, Items.ROTTEN_FLESH)) + " bread=" + context.computeOnClient(c -> count(c, Items.BREAD)));
			off(mm.inventorycleaner);
		});
		test("fluid", () -> {
			arena();
			kit("cobblestone 16", "water_bucket");
			cmd("setblock 2 101 0 stone");
			cmd("setblock 1 101 0 lava");
			on(mm.fluidsafety);
			context.waitTicks(20);
			r("fluid lava->" + at(1, 101, 0) + " hp=" + myHp());
			cmd("damage " + me + " 1 minecraft:in_fire");
			srv.runOnServer(server -> player(server).setRemainingFireTicks(200));
			context.waitTicks(40);
			r("fluid onFire=" + context.computeOnClient(c -> c.player.isOnFire()) + " buckets=" + context.computeOnClient(c -> count(c, Items.WATER_BUCKET)));
			off(mm.fluidsafety);
		});
		test("optimizer", () -> {
			arena();
			kit("diamond_sword");
			on(mm.crystaloptimizer);
			cmd("setblock 2 100 0 obsidian");
			cmd("summon end_crystal 2.5 101 0.5");
			cmd("effect give " + me + " resistance 30 4 true");
			context.waitTicks(10);
			r("optimizer left=" + context.computeOnClient(c -> {
				for (var e : c.level.entitiesForRendering())
					if (e.getType() == EntityTypes.END_CRYSTAL) {
						c.gameMode.attack(c.player, e);
						return "removedAtOnce=" + e.isRemoved();
					}
				return "none";
			}));
			off(mm.crystaloptimizer);
		});
		test("looks", () -> {
			arena();
			kit("diamond_sword", "bread 3");
			placeDummy(3.5, 0.5);
			cmd("setblock 5 101 3 chest");
			cmd("effect give Dummy invisibility 60 0 true");
			context.runOnClient(c -> set(mm.basealert, "basealert_score", 2f));
			cmd("setblock 5 101 -3 ender_chest");
			on(mm.crosshair, mm.hiteffects, mm.privacy, mm.antivanish, mm.basealert);
			context.waitTicks(100);
			context.runOnClient(c -> c.player.setXRot(15));
			context.getInput().pressKey(com.mojang.blaze3d.platform.InputConstants.KEY_F3);
			context.waitTicks(20);
			shot("audit_privacy_f3");
			context.getInput().pressKey(com.mojang.blaze3d.platform.InputConstants.KEY_F3);
			keys(true, "jump");
			context.waitTicks(5);
			keys(false, "jump");
			context.runOnClient(c -> c.player.setXRot(40));
			shot("audit_effects");
			r("looks chat=" + context.computeOnClient(c -> String.valueOf(net.aoba.module.modules.render.Privacy.filter("XYZ: 1.000 / 64.00000 / 2.000"))));
			off(mm.crosshair, mm.hiteffects, mm.privacy, mm.antivanish, mm.basealert);
		});
		test("pilot", () -> {
			arena();
			placeDummy(-10, -10);
			kit("firework_rocket 64");
			cmd("item replace entity " + me + " armor.chest with elytra");
			context.waitTicks(20);
			context.runOnClient(c -> {
				set(mm.elytrapilot, "elytrapilot_x", "250");
				set(mm.elytrapilot, "elytrapilot_z", "60");
				set(mm.elytrapilot, "elytrapilot_height", 150f);
			});
			on(mm.elytrapilot);
			for (int i = 0; i < 12 && context.computeOnClient(c -> mm.elytrapilot.state.getValue()); i++) {
				context.waitTicks(100);
				r("pilot " + at() + " hp=" + myHp() + " rockets=" + context.computeOnClient(c -> count(c, Items.FIREWORK_ROCKET)));
			}
			off(mm.elytrapilot);
		});
	}

	private void newCombat() {
		var mm = m();
		String me = "@a[name=!Dummy]";
		// A dummy that keeps moving, with every placing and hand-using module on at once.
		test("together", () -> {
			cmd("clear " + me);
			cmd("give " + me + " diamond_sword");
			cmd("give " + me + " obsidian 64");
			cmd("give " + me + " cobweb 64");
			cmd("give " + me + " splash_potion[potion_contents={potion:'minecraft:strong_healing'}]");
			cmd("give " + me + " splash_potion[potion_contents={potion:'minecraft:strong_healing'}]");
			cmd("give " + me + " splash_potion[potion_contents={potion:'minecraft:strength'}]");
			cmd("give " + me + " iron_helmet");
			cmd("effect give " + me + " resistance 60 4 true");
			context.runOnClient(c -> c.player.getInventory().setSelectedSlot(0));
			placeDummy(2.5, -3.0);
			context.waitTicks(10);
			srv.runOnServer(server -> server.getPlayerList().getPlayers().stream().filter(x -> x != dummy)
					.forEach(x -> x.setHealth(6)));
			on(mm.autoTrap, mm.autoWeb, mm.autoPot, mm.autoArmor);
			int webbed = 0;
			for (int i = 0; i < 40; i++) {
				double z = -3.0 + i * 0.14;
				cmd("tp Dummy 2.5 101 " + z);
				context.waitTicks(1);
			}
			context.waitTicks(100);
			int webs = 0, obsidian = 0;
			for (int x = 0; x <= 7; x++)
				for (int y = 101; y <= 103; y++)
					for (int z = -6; z <= 8; z++) {
						String b = at(x, y, z);
						webs += b.equals("cobweb") ? 1 : 0;
						obsidian += b.equals("obsidian") ? 1 : 0;
					}
			int end = (int) Math.floor(-3.0 + 39 * 0.14);
			r("Together webs=" + webs + " obsidian=" + obsidian + " around final=" + at(1, 101, end) + "," + at(3, 101, end)
					+ "," + at(2, 101, end + 1) + "," + at(2, 101, end - 1) + " roof=" + at(2, 103, end) + " feet=" + at(2, 101, end));
			r("Together health=" + myHp() + " helmet=" + context.computeOnClient(c -> String.valueOf(c.player.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.HEAD).getItem()))
					+ " " + slotAndPitch());
			off(mm.autoTrap, mm.autoWeb, mm.autoPot, mm.autoArmor);
		});
	}

	@SuppressWarnings({ "unchecked", "rawtypes" })
	private static void setMode(Setting<?> setting, String name) {
		Enum current = (Enum) setting.getValue();
		((Setting) setting).setValue(Enum.valueOf(current.getDeclaringClass(), name));
	}

	private void logouts() {
		var mm = m();
		test("logouts", () -> {
			cmd("gamemode creative @a[name=!Dummy]");
			cmd("tp @a[name=!Dummy] 0.5 101 0.5 -90 10");
			placeDummy(6.5, 0.5);
			on(mm.logoutspots);
			context.waitTicks(40);
			r("Logout before spots=" + spotCount());
			leave();
			r("Logout after leaving spots=" + spotCount());
			shot("audit_logout");
			spawnDummy();
			r("Logout after returning spots=" + spotCount());
			// Walking out of sight and leaving later is not a logout spot.
			placeDummy(6.5, 0.5);
			cmd("tp Dummy 900.5 101 900.5");
			context.waitTicks(100);
			leave();
			r("Logout far away spots=" + spotCount());
			off(mm.logoutspots);
			spawnDummy();
		});
	}

	private String block(int x, int y, int z) {
		return srv.computeOnServer(server -> net.minecraft.core.registries.BuiltInRegistries.BLOCK
				.getKey(server.overworld().getBlockState(new net.minecraft.core.BlockPos(x, y, z)).getBlock()).getPath());
	}

	private void give(int slot, String what) {
		cmd("item replace entity @a[name=!Dummy] hotbar." + slot + " with " + what);
		context.waitTicks(3);
	}

	private void tp(double x, double y, double z, float yaw, float pitch) {
		cmd("tp @a[name=!Dummy] " + x + " " + y + " " + z + " " + yaw + " " + pitch);
		context.waitTicks(8);
	}

	private void reset() {
		keys(false, "w", "jump", "use", "attack", "shift");
		context.runOnClient(c -> {
			c.gui.setScreen(null);
			c.mouseHandler.grabMouse();
		});
		context.runOnClient(c -> {
			for (Module x : m().modules)
				if (x != m().autoTotem)
					enable(x, false);
			Aoba.getInstance().rotationManager.setGoal(null);
			if (c.gui.screen() != null)
				c.player.closeContainer();
			if (c.player.getHealth() <= 0) {
				c.player.respawn();
				c.gui.setScreen(null);
			}
		});
		cmd("gamemode survival @a[name=!Dummy]");
		cmd("kill @e[type=!player]");
		cmd("fill -12 101 -12 12 112 12 air");
		cmd("fill -12 98 -12 12 100 12 stone");
		cmd("tp Dummy 30.5 101 30.5");
		cmd("clear @a[name=!Dummy]");
		cmd("effect clear @a[name=!Dummy]");
		cmd("effect give @a[name=!Dummy] instant_health 1 10");
		cmd("effect give @a[name=!Dummy] saturation 1 10");
		cmd("tp @a[name=!Dummy] 0.5 101 0.5 -90 0");
		context.runOnClient(c -> c.player.getInventory().setSelectedSlot(8));
		context.waitTicks(25);
		cmd("kill @e[type=item]");
	}

	private final java.util.List<String> only = java.util.List.of();

	private void test(String name, Runnable body) {
		log("START " + name);
		reset();
		try {
			body.run();
		} catch (Throwable e) {
			log("ERR " + name + " " + e);
		}
	}

	private void r(String s) {
		log("R " + s);
	}

	private double walk(int ticks) {
		double x = pos()[0];
		keys(true, "w");
		context.waitTicks(ticks);
		keys(false, "w");
		context.waitTicks(3);
		return pos()[0] - x;
	}

	private double jumpHeight() {
		double base = pos()[1], top = base;
		keys(true, "jump");
		for (int i = 0; i < 12; i++) {
			context.waitTicks(1);
			top = Math.max(top, pos()[1]);
			if (i == 1)
				keys(false, "jump");
		}
		context.waitTicks(8);
		return top - base;
	}


	@SuppressWarnings("unchecked")
	private static void mode(Module module, String id, String name) {
		for (Setting<?> s : module.getSettings())
			if (s.ID.equals(id)) {
				for (Object e : ((Enum<?>) s.getValue()).getDeclaringClass().getEnumConstants())
					if (((Enum<?>) e).name().equals(name))
						((Setting<Object>) s).setValue(e);
				return;
			}
		log("NO SETTING " + id);
	}

	private String look() {
		return context.computeOnClient(c -> "look=" + Math.round(net.minecraft.util.Mth.wrapDegrees(c.player.getYRot())) + "/" + Math.round(c.player.getXRot()));
	}




	private void shot(String name) {
		context.takeScreenshot(TestScreenshotOptions.of(name).withSize(1280, 720));
	}


	private void sel(int slot) {
		context.runOnClient(c -> c.player.getInventory().setSelectedSlot(slot));
		context.waitTicks(3);
	}

	private int have(net.minecraft.world.item.Item item) {
		return context.computeOnClient(c -> count(c, item));
	}

	private boolean clientBool(java.util.function.Function<Minecraft, Boolean> f) {
		return context.computeOnClient(c -> f.apply(c));
	}

	private Object field(Object o, String name) {
		try {
			var f = o.getClass().getDeclaredField(name);
			f.setAccessible(true);
			return f.get(o);
		} catch (ReflectiveOperationException e) {
			throw new RuntimeException(e);
		}
	}

	private float num(String name) {
		return context.computeOnClient(c -> (Float) field(c.gui.screen(), name));
	}

	/** Moves the cursor to a point in menu coordinates. */
	private void cursor(float x, float y) {
		double[] p = context.computeOnClient(c -> {
			Object s = c.gui.screen();
			float z = (Float) field(s, "zoom"), ox = (Float) field(s, "originX"), oy = (Float) field(s, "originY");
			double g = c.getWindow().getGuiScale();
			return new double[] { (ox + x * z) * g, (oy + y * z) * g };
		});
		context.getInput().setCursorPos(p[0], p[1]);
		context.waitTicks(2);
	}

	private String dummyLife() {
		return srv.computeOnServer(server -> String.valueOf(dummy.getHealth()));
	}

	private void dump(String cls, String... needles) {
		try {
			Class<?> c = Class.forName(cls);
			java.util.List<String> out = new java.util.ArrayList<>();
			for (var method : c.getDeclaredMethods())
				for (String n : needles)
					if (method.getName().toLowerCase().contains(n)) {
						out.add(method.getName() + java.util.Arrays.toString(method.getParameterTypes()).replace("class ", ""));
						break;
					}
			r("DUMP " + cls + " " + out);
		} catch (ClassNotFoundException e) {
			r("DUMP missing " + cls);
		}
	}

	private int players() {
		return context.computeOnClient(c -> {
			int n = 0;
			for (var e : c.level.entitiesForRendering())
				if (e instanceof net.minecraft.world.entity.player.Player)
					n++;
			return n;
		});
	}



	private static Object field2(Class<?> owner, Object o, String name) {
		try {
			var f = owner.getDeclaredField(name);
			f.setAccessible(true);
			return f.get(o);
		} catch (ReflectiveOperationException e) {
			throw new RuntimeException(e);
		}
	}



	private void fields(String cls) {
		try {
			Class<?> c = Class.forName(cls);
			java.util.List<String> out = new java.util.ArrayList<>();
			for (var fld : c.getDeclaredFields())
				out.add(fld.getType().getSimpleName() + " " + fld.getName());
			for (var method : c.getDeclaredMethods())
				out.add(method.getName() + "/" + method.getParameterCount());
			r("DUMP " + cls + " " + out);
		} catch (ClassNotFoundException e) {
			r("DUMP missing " + cls);
		}
	}

	private int solid(int x1, int y1, int z1, int x2, int y2, int z2) {
		return srv.computeOnServer(server -> {
			int n = 0;
			for (var p : net.minecraft.core.BlockPos.betweenClosed(x1, y1, z1, x2, y2, z2))
				if (!server.overworld().getBlockState(p).isAir())
					n++;
			return n;
		});
	}


	/** Writes a .litematic the way Litematica does, with a negative z size to cover that case. */
	private void writeHouse(java.nio.file.Path path, java.util.Map<net.minecraft.core.BlockPos, String> blocks, int w, int h, int l) {
		java.util.List<String> palette = new java.util.ArrayList<>(java.util.List.of("minecraft:air"));
		for (String b : blocks.values())
			if (!palette.contains(b))
				palette.add(b);
		int bits = Math.max(2, 32 - Integer.numberOfLeadingZeros(palette.size() - 1));
		long[] data = new long[(w * h * l * bits + 63) / 64];
		for (var e : blocks.entrySet()) {
			long start = (long) (e.getKey().getY() * w * l + e.getKey().getZ() * w + e.getKey().getX()) * bits;
			long id = palette.indexOf(e.getValue());
			int word = (int) (start >> 6), shift = (int) (start & 63);
			data[word] |= id << shift;
			if (shift + bits > 64)
				data[word + 1] |= id >>> (64 - shift);
		}
		var list = new net.minecraft.nbt.ListTag();
		for (String b : palette) {
			var tag = new net.minecraft.nbt.CompoundTag();
			int i = b.indexOf('[');
			tag.putString("Name", i < 0 ? b : b.substring(0, i));
			if (i >= 0) {
				var props = new net.minecraft.nbt.CompoundTag();
				for (String kv : b.substring(i + 1, b.length() - 1).split(",")) {
					String[] p = kv.split("=");
					props.putString(p[0], p[1]);
				}
				tag.put("Properties", props);
			}
			list.add(tag);
		}
		java.util.function.BiFunction<int[], Void, net.minecraft.nbt.CompoundTag> vec = (v, n) -> {
			var tag = new net.minecraft.nbt.CompoundTag();
			tag.putInt("x", v[0]);
			tag.putInt("y", v[1]);
			tag.putInt("z", v[2]);
			return tag;
		};
		var region = new net.minecraft.nbt.CompoundTag();
		region.put("Position", vec.apply(new int[] { 0, 0, l - 1 }, null));
		region.put("Size", vec.apply(new int[] { w, h, -l }, null));
		region.put("BlockStatePalette", list);
		region.putLongArray("BlockStates", data);
		var regions = new net.minecraft.nbt.CompoundTag();
		regions.put("main", region);
		var root = new net.minecraft.nbt.CompoundTag();
		root.put("Regions", regions);
		try {
			java.nio.file.Files.createDirectories(path.getParent());
			net.minecraft.nbt.NbtIo.writeCompressed(root, path);
		} catch (java.io.IOException e) {
			throw new RuntimeException(e);
		}
	}

	private void printer() {
		var mm = m();
		java.util.Map<net.minecraft.core.BlockPos, String> house = new java.util.LinkedHashMap<>();
		for (int x = 0; x < 5; x++)
			for (int z = 0; z < 5; z++)
				house.put(new net.minecraft.core.BlockPos(x, 0, z), "minecraft:cobblestone");
		for (int y = 1; y <= 2; y++)
			for (int i = 0; i < 5; i++) {
				house.put(new net.minecraft.core.BlockPos(i, y, 0), "minecraft:oak_planks");
				house.put(new net.minecraft.core.BlockPos(i, y, 4), "minecraft:oak_planks");
				house.put(new net.minecraft.core.BlockPos(4, y, i), "minecraft:oak_planks");
			}
		house.put(new net.minecraft.core.BlockPos(1, 1, 1), "minecraft:oak_log[axis=x]");
		house.put(new net.minecraft.core.BlockPos(1, 1, 2), "minecraft:oak_log[axis=z]");
		house.put(new net.minecraft.core.BlockPos(1, 1, 3), "minecraft:oak_log[axis=y]");
		house.put(new net.minecraft.core.BlockPos(2, 1, 1), "minecraft:stone_slab[type=bottom]");
		house.put(new net.minecraft.core.BlockPos(2, 1, 2), "minecraft:stone_slab[type=top]");
		house.put(new net.minecraft.core.BlockPos(2, 1, 3), "minecraft:stone_slab[type=double]");
		house.put(new net.minecraft.core.BlockPos(3, 1, 1), "minecraft:oak_stairs[facing=east,half=bottom]");
		house.put(new net.minecraft.core.BlockPos(3, 1, 2), "minecraft:furnace[facing=west]");
		house.put(new net.minecraft.core.BlockPos(3, 1, 3), "minecraft:repeater[facing=west,delay=3]");
		house.put(new net.minecraft.core.BlockPos(3, 2, 1), "minecraft:wall_torch[facing=west]");
		house.put(new net.minecraft.core.BlockPos(0, 1, 2), "minecraft:oak_door[facing=east,half=lower,hinge=left]");
		house.put(new net.minecraft.core.BlockPos(0, 2, 2), "minecraft:oak_door[facing=east,half=upper,hinge=left]");
		test("printer", () -> {
			context.runOnClient(c -> writeHouse(net.aoba.module.modules.world.AutoBuild.folder().resolve("house.litematic"), house, 5, 3, 5));
			cmd("fill -10 101 -10 14 110 10 air");
			cmd("fill -10 100 -10 14 100 10 stone");
			give(0, "cobblestone 64");
			give(1, "oak_planks 64");
			give(2, "oak_log 8");
			give(3, "stone_slab 8");
			give(4, "oak_stairs 4");
			give(5, "furnace 1");
			give(6, "repeater 1");
			give(7, "torch 4");
			cmd("item replace entity @a[name=!Dummy] inventory.11 with oak_door 1");
			sel(0);
			tp(-1.5, 101, 2.5, -90, 30);
			context.runOnClient(c -> {
				set(mm.autobuild, "autobuild_file", "house.litematic");
				set(mm.autobuild, "autobuild_placement", "house.litematic|0,101,0,0");
			});
			on(mm.autobuild);
			// A player walking around it: west (door side), south, north, east, then inside.
			double[][] stops = { { -1.5, 101, 2.5 }, { 2.5, 101, 6.5 }, { 2.5, 101, -1.5 }, { 6.5, 101, 2.5 }, { -1.5, 101, 2.5 },
					{ 0.5, 102, 0.5 }, { 2.5, 102, 6.5 }, { 2.5, 102, -1.5 }, { 6.5, 102, 2.5 }, { -1.5, 101, 2.5 },
					{ 0.5, 104, 2.5 }, { 4.5, 104, 2.5 }, { 2.5, 104, 0.5 }, { 2.5, 104, 4.5 }, { 2.5, 102, 2.5 }, { 3.5, 103, 2.5 } };
			for (double[] stop : stops) {
				cmd("tp @a[name=!Dummy] " + stop[0] + " " + stop[1] + " " + stop[2]);
				context.waitTicks(80);
				r("Printer at " + stop[0] + "," + stop[2] + " left=" + context.computeOnClient(c -> ((java.util.List<?>) field(mm.autobuild, "todo")).size())
						+ " on=" + mm.autobuild.state.getValue() + " status=" + field(mm.autobuild, "status"));
			}
			r("Printer report " + srv.computeOnServer(server -> {
				StringBuilder bad = new StringBuilder();
				int right = 0;
				for (var e : house.entrySet()) {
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
				return "right=" + right + "/" + house.size() + " " + bad;
			}));
			cmd("tp @a[name=!Dummy] -4.5 105 -3.5 -50 30");
			context.waitTicks(20);
			shot("audit_house");
		});
	}

	private void eat() {
		var mm = m();
		test("eat", () -> {
			cmd("fill -6 101 -6 6 106 6 air");
			cmd("fill -6 100 -6 6 100 6 stone");
			cmd("difficulty normal");
			on(mm.autoeat);
			String[] cases = { "open", "chest", "inventory-food", "offhand", "screen" };
			for (String name : cases) {
				off(mm.autoeat);
				context.runOnClient(c -> c.gui.setScreen(null));
				cmd("clear @a[name=!Dummy]");
				cmd("setblock 0 101 2 air");
				if (name.equals("chest"))
					cmd("setblock 0 101 2 chest");
				tp(0.5, 101, 0.5, 0, 35);
				String slot = name.equals("inventory-food") ? "inventory.11" : name.equals("offhand") ? "weapon.offhand" : "hotbar.3";
				cmd("item replace entity @a[name=!Dummy] " + slot + " with bread 8");
				sel(0);
				srv.runOnServer(server -> {
					var f = player(server).getFoodData();
					f.setFoodLevel(6);
					f.setSaturation(0);
				});
				context.waitTicks(10);
				if (name.equals("screen"))
					context.runOnClient(c -> c.gui.setScreen(new net.minecraft.client.gui.screens.inventory.InventoryScreen(c.player)));
				on(mm.autoeat);
				context.waitTicks(160);
				r("Eat " + name + " food=" + srv.computeOnServer(server -> player(server).getFoodData().getFoodLevel())
						+ " breadLeft=" + have(net.minecraft.world.item.Items.BREAD)
						+ " screen=" + context.computeOnClient(c -> String.valueOf(c.gui.screen()))
						+ " slot=" + context.computeOnClient(c -> c.player.getInventory().getSelectedSlot()));
			}
			off(mm.autoeat);
		});
	}

	private void afk() {
		var mm = m();
		test("afk", () -> {
			cmd("kill @e[type=zombie]");
			cmd("time set midnight");
			cmd("difficulty normal");
			cmd("fill -8 100 -8 8 106 8 air");
			cmd("fill -8 100 -8 8 100 8 stone");
			// Stone on three sides, all to be mined.
			cmd("fill -3 101 -3 3 103 -2 stone");
			cmd("fill -3 101 2 3 103 3 stone");
			cmd("fill -3 101 -1 -2 103 1 stone");
			cmd("clear @a[name=!Dummy]");
			give(0, "netherite_sword");
			give(1, "netherite_pickaxe");
			give(2, "bread 16");
			for (String piece : new String[] { "head diamond_helmet", "chest diamond_chestplate", "legs diamond_leggings", "feet diamond_boots" })
				cmd("item replace entity @a[name=!Dummy] armor." + piece.replace(" ", " with "));
			sel(1);
			tp(0.5, 101, 0.5, -90, 20);
			context.runOnClient(c -> set(mm.killaura, "killaura_target_entities",
					java.util.Set.of(net.minecraft.world.entity.EntityTypes.ZOMBIE)));
			srv.runOnServer(server -> {
				var f = player(server).getFoodData();
				f.setFoodLevel(4);
				f.setSaturation(0);
				player(server).setHealth(20);
			});
			context.waitTicks(10);
			// The whole run happens behind the pause menu, as when a player tabs out on a server.
			context.runOnClient(c -> c.gui.setScreen(new net.minecraft.client.gui.screens.PauseScreen(true)));
			on(mm.killaura);
			on(mm.automine);
			on(mm.autoeat);
			for (int round = 1; round <= 10; round++) {
				if (round == 2 || round == 4 || round == 6)
					cmd("summon zombie 2.0 101 0.5");
				if (round == 5)
					srv.runOnServer(server -> {
						player(server).getFoodData().setFoodLevel(10);
						player(server).getFoodData().setSaturation(0);
					});
				context.waitTicks(50);
				r("Afk " + round + " " + srv.computeOnServer(server -> {
					int stone = 0;
					for (int x = -3; x <= 3; x++)
						for (int y = 101; y <= 103; y++)
							for (int z = -3; z <= 3; z++)
								if (!server.overworld().getBlockState(new net.minecraft.core.BlockPos(x, y, z)).isAir())
									stone++;
					int zombies = server.overworld().getEntities(net.minecraft.world.entity.EntityTypes.ZOMBIE, z -> z.isAlive()).size();
					return "stone=" + stone + " zombies=" + zombies + " food=" + player(server).getFoodData().getFoodLevel()
							+ " hp=" + player(server).getHealth();
				}) + " automine=" + mm.automine.state.getValue()
						+ " slot=" + context.computeOnClient(c -> c.player.getInventory().getSelectedSlot())
						+ " screen=" + context.computeOnClient(c -> c.gui.screen() == null ? "none" : c.gui.screen().getClass().getSimpleName()));
			}
			off(mm.automine);
			cmd("kill @e[type=zombie]");
			cmd("kill @e[type=item]");
			cmd("fill -20 100 -20 20 106 20 air");
			cmd("fill -20 100 -20 20 100 20 stone");
			// Tunnel mode has to walk with the pause menu open.
			cmd("fill 2 101 -1 14 102 1 stone");
			tp(0.5, 101, 0.5, -90, 20);
			context.runOnClient(c -> {
				c.gui.setScreen(null);
				c.player.setYRot(-90);
				set(mm.automine, "automine_mode", net.aoba.module.modules.world.AutoMine.Mode.TUNNEL);
				c.gui.setScreen(new net.minecraft.client.gui.screens.PauseScreen(true));
			});
			on(mm.automine);
			context.waitTicks(120);
			r("Tunnel x=" + context.computeOnClient(c -> c.player.getX()) + " on=" + mm.automine.state.getValue());
			off(mm.automine);
			// Baritone mining: scattered blocks, with a zombie dropped in on the way.
			cmd("fill -20 101 -20 20 104 20 air");
			for (int i = 0; i < 10; i++)
				cmd("setblock " + (4 + i) + " 101 " + (i % 2 == 0 ? 6 : -6) + " diamond_block");
			tp(0.5, 101, 0.5, -90, 20);
			context.runOnClient(c -> net.aoba.map.Pathing.command("mine diamond_block"));
			for (int round = 1; round <= 12; round++) {
				if (round == 3)
					srv.runOnServer(server -> server.getCommands().performPrefixedCommand(server.createCommandSourceStack(),
							"execute at @a[name=!Dummy] run summon zombie ~1.5 ~ ~"));
				context.waitTicks(round == 3 ? 5 : 40);
				r("Baritone " + round + " " + srv.computeOnServer(server -> {
					int left = 0;
					for (int i = 0; i < 10; i++)
						if (!server.overworld().getBlockState(new net.minecraft.core.BlockPos(4 + i, 101, i % 2 == 0 ? 6 : -6)).isAir())
							left++;
					return "left=" + left + " zombies=" + server.overworld().getEntities(net.minecraft.world.entity.EntityTypes.ZOMBIE, z -> z.isAlive()).size();
				}) + " paused=" + context.computeOnClient(c -> {
					try {
						var f = net.aoba.map.BaritonePause.class.getDeclaredField("paused");
						f.setAccessible(true);
						return String.valueOf(f.get(null));
					} catch (ReflectiveOperationException e) {
						return e.toString();
					}
				}) + " at=" + at());
			}
			context.runOnClient(c -> net.aoba.map.Pathing.command("stop"));
			context.runOnClient(c -> c.gui.setScreen(null));
			off(mm.killaura);
			off(mm.autoeat);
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
