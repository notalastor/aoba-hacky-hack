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
					.createInitial(new GameProfile(UUID.randomUUID(), "Dummy"), false);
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

	private String dummyHp() {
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

	private void fourth() {
		var mm = m();
		fields("net.minecraft.client.renderer.Lightmap");
		fields("net.minecraft.client.renderer.state.LightmapRenderState");
		fields("net.minecraft.client.renderer.state.gui.LightmapRenderState");
		fields("net.minecraft.client.renderer.LightmapRenderStateExtractor");
		test("fullbright", () -> {
			cmd("fill -6 100 -6 6 106 6 stone");
			cmd("fill -5 101 -5 5 105 5 air");
			tp(0.5, 101, 0.5, -90, 10);
			context.waitTicks(60);
			shot("audit_fb_off");
			on(mm.fullbright);
			context.waitTicks(20);
			shot("audit_fb_on");
			r("Fullbright shots, gamma=" + context.computeOnClient(c -> String.valueOf(c.options.gamma().get())));
		});
		test("automine-area", () -> {
			cmd("fill -2 101 2 2 102 3 stone");
			give(0, "netherite_pickaxe[enchantments={efficiency:5}]");
			sel(0);
			tp(0.5, 101, 0.5, 0, 0);
			on(mm.automine);
			for (int i = 1; i <= 3; i++) {
				context.waitTicks(10);
				r("AutoMine area t=" + i * 10 + " left=" + solid(-2, 101, 2, 2, 102, 3) + " floor=" + solid(-2, 100, 2, 2, 100, 3));
			}
		});
		test("automine-tunnel", () -> {
			cmd("fill 3 100 -3 24 106 3 stone");
			cmd("fill -3 101 -3 2 104 3 air");
			give(0, "netherite_shovel");
			give(1, "netherite_pickaxe[enchantments={efficiency:5}]");
			sel(0);
			tp(2.5, 101, 0.2, -90, 0);
			context.runOnClient(c -> set(mm.automine, "automine_mode", net.aoba.module.modules.world.AutoMine.Mode.TUNNEL));
			on(mm.automine);
			context.waitTicks(100);
			r("AutoMine tunnel " + at() + " slot=" + context.computeOnClient(c -> c.player.getInventory().getSelectedSlot()));
			context.waitTicks(100);
			r("AutoMine tunnel later " + at() + " on=" + mm.automine.state.getValue());
			cmd("fill -3 100 -3 30 106 3 stone");
			cmd("fill -3 101 -3 2 104 3 air");
			cmd("setblock 12 101 0 lava");
			tp(2.5, 101, 0.5, -90, 0);
			on(mm.automine);
			context.waitTicks(200);
			r("AutoMine tunnel end " + at() + " on=" + mm.automine.state.getValue() + " hp=" + hp());
			off(mm.automine);
			context.runOnClient(c -> set(mm.automine, "automine_mode", net.aoba.module.modules.world.AutoMine.Mode.AREA));
		});
		test("xray-off-restores", () -> {
			cmd("fill -6 100 -6 6 106 6 stone");
			cmd("fill -5 101 -5 5 105 5 air");
			tp(0.5, 101, 0.5, -90, 10);
			on(mm.fullbright);
			context.waitTicks(30);
			shot("audit_fb2_on");
			off(mm.fullbright);
			context.waitTicks(30);
			shot("audit_fb2_after");
		});
		for (var shape : net.aoba.module.modules.world.AutoBuild.Shape.values())
			test("autobuild " + shape, () -> {
				cmd("fill -10 101 -10 14 112 10 air");
				cmd("fill -10 100 -10 14 100 10 stone");
				if (shape == net.aoba.module.modules.world.AutoBuild.Shape.PLATFORM)
					cmd("fill -4 100 -4 4 100 4 air");
				if (shape == net.aoba.module.modules.world.AutoBuild.Shape.PLATFORM)
					cmd("setblock 0 100 0 stone");
				if (shape == net.aoba.module.modules.world.AutoBuild.Shape.BRIDGE)
					cmd("fill 1 100 -2 8 100 2 air");
				give(3, "cobblestone 64");
				sel(0);
				tp(0.5, 101, 0.5, -90, 0);
				context.runOnClient(c -> set(mm.autobuild, "autobuild_shape", shape));
				on(mm.autobuild);
				context.waitTicks(60);
				r("AutoBuild " + shape + " used=" + (64 - have(Items.COBBLESTONE)) + " on=" + mm.autobuild.state.getValue() + " slot=" + context.computeOnClient(c -> c.player.getInventory().getSelectedSlot()));
				if (shape == net.aoba.module.modules.world.AutoBuild.Shape.STAIRS) {
					tp(-6.5, 105, 6.5, -130, 25);
					on(mm.freecam);
					context.waitTicks(5);
					shot("audit_stairs");
				}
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
		try (var dedicated = context.worldBuilder().setUseConsistentSettings(false).createServer(props); var link = dedicated.connect()) {
			this.srv = dedicated;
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
			fourth();
		}
		context.waitTicks(60);
		shot("audit_title");
		log("done");
	}
}
