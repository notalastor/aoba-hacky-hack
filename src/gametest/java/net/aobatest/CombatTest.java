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
	private TestSingleplayerContext world;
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
		world.getServer().runCommand(c);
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
		dummy = world.getServer().computeOnServer(server -> {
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
		world.getServer().runOnServer(server -> {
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
		return world.getServer().computeOnServer(server -> {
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
		double[] q = world.getServer().computeOnServer(server -> {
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
		return world.getServer().computeOnServer(server -> player(server).getHealth());
	}

	private int entities(net.minecraft.world.entity.EntityType<?> type) {
		return world.getServer().computeOnServer(server -> {
			int n = 0;
			for (var e : server.overworld().getAllEntities())
				if (e.getType() == type && e.isAlive())
					n++;
			return n;
		});
	}

	private String block(int x, int y, int z) {
		return world.getServer().computeOnServer(server -> net.minecraft.core.registries.BuiltInRegistries.BLOCK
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

	private void movement() {
		var mm = m();
		for (Module x : new Module[] { mm.sprint, mm.speed, mm.noslowdown }) {
			test("walk " + x.getName(), () -> {
				if (x == mm.noslowdown)
					cmd("fill -12 101 0 12 101 0 cobweb");
				tp(-9.5, 101, 0.5, -90, 0);
				double plain = walk(20);
				tp(-9.5, 101, 0.5, -90, 0);
				on(x);
				double with = walk(20);
				off(x);
				tp(-9.5, 101, 0.5, -90, 0);
				r(x.getName() + " blocksIn20t off=" + plain + " on=" + with + " afterDisable=" + walk(20));
			});
		}
		test("strafe", () -> {
			tp(-11.5, 101, 0.5, -90, 0);
			keys(true, "w", "jump");
			context.waitTicks(30);
			double a = pos()[0] + 11.5;
			keys(false, "w", "jump");
			tp(-11.5, 101, 0.5, -90, 0);
			on(mm.strafe);
			keys(true, "w", "jump");
			context.waitTicks(30);
			r("Strafe jumpRun30t off=" + a + " on=" + (pos()[0] + 11.5));
		});
		test("step", () -> {
			cmd("fill 3 101 -2 6 101 2 stone");
			on(mm.step);
			walk(25);
			r("Step upFullBlock " + at());
			off(mm.step);
			r("Step attrAfterDisable=" + context.computeOnClient(c -> c.player.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.STEP_HEIGHT)) + " (vanilla 0.6)");
		});
		test("reversestep", () -> {
			double h = jumpHeight();
			on(mm.reverseStep);
			double h2 = jumpHeight();
			double d = walk(20);
			r("ReverseStep jumpHeight off=" + h + " on=" + h2 + " walk20t=" + d);
		});
		test("highjump", () -> {
			double h = jumpHeight();
			on(mm.higherjump);
			double h2 = jumpHeight();
			context.waitTicks(20);
			r("HighJump height off=" + h + " on=" + h2 + " hpAfter=" + hp());
		});
		test("nojumpdelay", () -> {
			for (boolean with : new boolean[] { false, true }) {
				if (with)
					on(mm.nojumpdelay);
				cmd("fill -12 103 -12 12 103 12 stone");
				context.waitTicks(5);
				keys(true, "jump");
				int jumps = 0;
				double prev = pos()[1];
				boolean rising = false;
				for (int i = 0; i < 40; i++) {
					context.waitTicks(1);
					double y = pos()[1];
					if (y > prev + 0.01 && !rising) {
						jumps++;
						rising = true;
					} else if (y <= prev)
						rising = false;
					prev = y;
				}
				keys(false, "jump");
				r("NoJumpDelay on=" + with + " jumpsIn40tUnderLowRoof=" + jumps);
			}
		});
		test("safewalk", () -> {
			cmd("fill 3 90 -12 12 100 12 air");
			on(mm.safewalk);
			walk(30);
			r("Safewalk walkedOffLedge " + at());
		});
		test("sneak", () -> {
			on(mm.sneak);
			context.waitTicks(5);
			boolean a = context.computeOnClient(c -> c.player.isShiftKeyDown());
			off(mm.sneak);
			context.waitTicks(5);
			r("Sneak sneakingOn=" + a + " afterDisable=" + context.computeOnClient(c -> c.player.isShiftKeyDown()));
		});
		test("autowalk", () -> {
			tp(-9.5, 101, 0.5, -90, 0);
			on(mm.autowalk);
			context.waitTicks(20);
			double a = pos()[0] + 9.5;
			off(mm.autowalk);
			context.waitTicks(10);
			double b = pos()[0];
			context.waitTicks(10);
			r("AutoWalk moved=" + a + " movedAfterDisable=" + (pos()[0] - b));
		});
		test("spider", () -> {
			cmd("fill 2 101 -2 2 109 2 stone");
			on(mm.spider);
			keys(true, "w");
			context.waitTicks(40);
			r("Spider climbedTo " + at() + " (wall top 110)");
		});
		test("fastladder", () -> {
			cmd("fill 2 101 0 2 111 0 stone");
			cmd("fill 1 101 0 1 111 0 ladder[facing=west]");
			keys(true, "w");
			context.waitTicks(30);
			double a = pos()[1];
			keys(false, "w");
			tp(0.5, 101, 0.5, -90, 0);
			on(mm.fastladder);
			keys(true, "w");
			context.waitTicks(30);
			r("FastLadder yAfter30t off=" + a + " on=" + pos()[1]);
		});
		test("jesus", () -> {
			cmd("fill 2 99 -3 10 100 3 water");
			on(mm.jesus);
			walk(40);
			r("Jesus overWater " + at() + " (surface 101)");
		});
		test("glide", () -> {
			tp(0.5, 111, 0.5, -90, 0);
			on(mm.glide);
			context.waitTicks(20);
			double v = context.computeOnClient(c -> c.player.getDeltaMovement().y);
			context.waitTicks(120);
			r("Glide vy=" + v + " landed " + at() + " hp=" + hp());
		});
		for (boolean with : new boolean[] { false, true })
			test("nofall " + with, () -> {
				if (with)
					on(mm.nofall);
				tp(0.5, 111, 0.5, -90, 0);
				context.waitTicks(30);
				r("NoFall on=" + with + " hpAfter10blockFall=" + hp());
			});
		test("fly", () -> {
			on(mm.fly);
			keys(true, "jump");
			context.waitTicks(20);
			keys(false, "jump");
			double y = pos()[1];
			context.waitTicks(20);
			double hover = pos()[1];
			double d = walk(15);
			r("Fly upIn20t=" + (y - 101) + " driftIn20t=" + (hover - y) + " forward15t=" + d + " " + at());
			off(mm.fly);
			context.waitTicks(40);
			r("Fly afterDisable " + at() + " hp=" + hp());
		});
		test("jetpack", () -> {
			on(mm.jetpack);
			keys(true, "jump");
			context.waitTicks(20);
			keys(false, "jump");
			double y = pos()[1];
			context.waitTicks(40);
			r("Jetpack upIn20t=" + (y - 101) + " " + at() + " hp=" + hp());
		});
		test("noclip", () -> {
			cmd("fill 3 101 -2 3 103 2 stone");
			on(mm.noclip);
			keys(true, "w");
			context.waitTicks(15);
			keys(false, "w");
			context.waitTicks(10);
			r("Noclip throughWallAtX3 " + at() + " hp=" + hp());
		});
		test("freecam", () -> {
			on(mm.freecam);
			double cx = context.computeOnClient(c -> c.gameRenderer.mainCamera().position().x);
			walk(15);
			double cx2 = context.computeOnClient(c -> c.gameRenderer.mainCamera().position().x);
			r("Freecam cameraMoved=" + (cx2 - cx) + " " + at());
			off(mm.freecam);
			r("Freecam walkAfterDisable=" + walk(10));
		});
		test("clicktp", () -> {
			tp(0.5, 101, 0.5, -90, 12);
			on(mm.clickTP);
			context.getInput().pressKey(o -> o.keyUse);
			context.waitTicks(10);
			r("ClickTP target about x=8 " + at());
		});
		test("guimove", () -> {
			tp(-9.5, 101, 0.5, -90, 0);
			on(mm.guimove);
			context.runOnClient(c -> c.gui.setScreen(new net.minecraft.client.gui.screens.inventory.InventoryScreen(c.player)));
			context.waitTicks(3);
			double d = walk(20);
			r("GuiMove movedWithInventoryOpen=" + d);
		});
		for (String mode : new String[] { "Control", "Bounce" })
			test("elytrafly " + mode, () -> {
				cmd("item replace entity @a[name=!Dummy] armor.chest with elytra");
				context.runOnClient(c -> mode(mm.elytraFly, "elytrafly_mode", mode));
				tp(-11.5, mode.equals("Control") ? 108 : 101, 0.5, -90, 0);
				on(mm.elytraFly);
				keys(true, "w");
				context.waitTicks(30);
				r("ElytraFly " + mode + " after30t " + at() + " gliding=" + context.computeOnClient(c -> c.player.isFallFlying()) + " speed=" + context.computeOnClient(c -> c.player.getDeltaMovement().horizontalDistance()));
			});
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

	private void combat() {
		var mm = m();
		if (false) test("aimbot", () -> {
			zombie(4.5);
			tp(0.5, 101, 0.5, -60, 0);
			context.runOnClient(c -> set(mm.aimbot, "aimbot_target_entities", Set.of(EntityTypes.ZOMBIE)));
			on(mm.aimbot);
			context.waitTicks(20);
			r("Aimbot startedAt -60, zombie at -90: " + look());
		});
		if (false) test("bowaimbot", () -> {
			cmd("summon zombie 11.5 101 4.5 {NoAI:1b,PersistenceRequired:1b,attributes:[{id:\"minecraft:max_health\",base:1000}],Health:1000f}");
			context.waitTicks(10);
			give(0, "bow");
			give(9, "arrow 16");
			context.runOnClient(c -> {
				c.player.getInventory().setSelectedSlot(0);
				set(mm.bowaimbot, "bowaimbot_target_entities", Set.of(EntityTypes.ZOMBIE));
			});
			give(1, "arrow 16");
			on(mm.bowaimbot);
			float before = zombieHealth();
			for (int i = 0; i < 3; i++) {
				keys(true, "use");
				context.waitTicks(25);
				keys(false, "use");
				context.waitTicks(20);
			}
			r("BowAimbot 3 shots at 12 blocks, 20deg off: damage=" + (before - zombieHealth()) + " " + look() + " trajectoryModuleOn=" + mm.trajectory.state.getValue());
		});
		for (boolean with : new boolean[] { false, true })
			test("criticals " + with, () -> {
				zombie(2.5);
				give(0, "netherite_sword");
				context.runOnClient(c -> c.player.getInventory().setSelectedSlot(0));
				context.waitTicks(30);
				if (with)
					on(mm.criticals);
				float before = zombieHealth();
				context.runOnClient(c -> {
					for (var e : c.level.entitiesForRendering())
						if (e.getType() == EntityTypes.ZOMBIE)
							c.gameMode.attack(c.player, e);
				});
				context.waitTicks(5);
				r("Criticals on=" + with + " swordDamage=" + (before - zombieHealth()));
			});
		for (boolean with : new boolean[] { false, true })
			test("reach " + with, () -> {
				zombie(5.5);
				if (with)
					on(mm.reach);
				float before = zombieHealth();
				context.getInput().pressKey(o -> o.keyAttack);
				context.waitTicks(5);
				r("Reach on=" + with + " hitAt5blocks damage=" + (before - zombieHealth()));
			});
		for (boolean with : new boolean[] { false, true })
			test("antiknockback " + with, () -> {
				if (with)
					on(mm.antiknockback);
				world.getServer().runOnServer(server -> {
					var p = player(server);
					p.setDeltaMovement(0.9, 0.4, 0);
					p.connection.send(new net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket(p));
				});
				context.waitTicks(20);
				double a = pos()[0] - 0.5;
				tp(0.5, 101, 0.5, -90, 0);
				cmd("effect give @a[name=!Dummy] resistance 20 4");
				cmd("summon tnt -1.5 101 0.5 {fuse:2}");
				context.waitTicks(30);
				r("AntiKnockback on=" + with + " pushed=" + a + " tntPushed=" + (pos()[0] - 0.5));
			});
		test("autorespawn", () -> {
			on(mm.autorespawn);
			cmd("kill @a[name=!Dummy]");
			context.waitTicks(60);
			r("AutoRespawn hp=" + hp() + " screen=" + context.computeOnClient(c -> String.valueOf(c.gui.screen())));
		});
		test("autocooldown", () -> {
			give(0, "bow");
			give(1, "arrow 32");
			context.runOnClient(c -> c.player.getInventory().setSelectedSlot(0));
			on(mm.autocooldown);
			keys(true, "use");
			context.waitTicks(100);
			keys(false, "use");
			r("AutoCooldown bowHeld100t arrowsUsed=" + (32 - context.computeOnClient(c -> count(c, Items.ARROW))));
		});
		for (boolean with : new boolean[] { false, true })
			test("shieldbreaker " + with, () -> {
				placeDummy(2.5, 0.5);
				cmd("tp Dummy 2.5 101 0.5 90 0");
				cmd("item replace entity Dummy weapon.offhand with shield");
				give(0, "netherite_sword");
				give(1, "netherite_axe");
				context.runOnClient(c -> c.player.getInventory().setSelectedSlot(0));
				world.getServer().runOnServer(server -> {
					dummy.startUsingItem(net.minecraft.world.InteractionHand.OFF_HAND);
					for (int i = 0; i < 8; i++)
						dummy.doTick();
				});
				context.waitTicks(30);
				if (with)
					on(mm.shieldBreaker);
				boolean blocking = context.computeOnClient(c -> c.level.players().stream().anyMatch(p -> p != c.player && p.isBlocking()));
				context.getInput().pressKey(o -> o.keyAttack);
				context.waitTicks(5);
				r("ShieldBreaker on=" + with + " wasBlocking=" + blocking + " " + world.getServer().computeOnServer(server -> "shieldOnCooldown=" + dummy.getCooldowns().isOnCooldown(dummy.getOffhandItem()) + " hp=" + dummy.getHealth()) + " " + hands());
				cmd("item replace entity Dummy weapon.offhand with air");
			});
		test("antiinvis", () -> {
			zombie(3.5);
			cmd("effect give @e[type=zombie] invisibility 60 1");
			context.waitTicks(10);
			java.util.function.Supplier<Boolean> inv = () -> context.computeOnClient(c -> {
				for (var e : c.level.entitiesForRendering())
					if (e.getType() == EntityTypes.ZOMBIE)
						return e.isInvisibleTo(c.player);
				return null;
			});
			boolean a = inv.get();
			on(mm.antiinvis);
			r("AntiInvis hidden off=" + a + " on=" + inv.get());
		});
		test("elytratarget", () -> {
			placeDummy(8.5, 8.5);
			cmd("item replace entity @a[name=!Dummy] armor.chest with elytra");
			give(1, "firework_rocket 16");
			tp(-8.5, 110, -8.5, 90, 0);
			on(mm.elytraTarget);
			context.getInput().pressKey(o -> o.keyJump);
			context.waitTicks(1);
			context.runOnClient(c -> c.player.connection.send(new net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket(c.player, net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket.Action.START_FALL_FLYING)));
			context.waitTicks(25);
			r("ElytraTarget gliding=" + context.computeOnClient(c -> c.player.isFallFlying()) + " " + look() + " (dummy at yaw -45) rocketsUsed=" + (16 - context.computeOnClient(c -> count(c, Items.FIREWORK_ROCKET))) + " " + hands());
		});
	}

	private void misc() {
		var mm = m();
		for (boolean with : new boolean[] { false, true })
			test("anticactus " + with, () -> {
				cmd("setblock 2 100 0 sand");
				cmd("setblock 2 101 0 cactus");
				if (with)
					on(mm.anticactus);
				walk(30);
				r("AntiCactus on=" + with + " hp=" + hp());
			});
		for (boolean with : new boolean[] { false, true })
			test("antihunger " + with, () -> {
				tp(-11.5, 101, 0.5, -90, 0);
				if (with)
					on(mm.antihunger);
				on(mm.sprint);
				keys(true, "w", "jump");
				context.waitTicks(40);
				r("AntiHunger on=" + with + " sprintJumpExhaustion=" + world.getServer().computeOnServer(server -> {
					var f = player(server).getFoodData();
					return f.getFoodLevel() + " sat=" + f.getSaturationLevel();
				}));
			});
		test("autoeat", () -> {
			give(0, "bread 8");
			on(mm.autoeat);
			cmd("effect give @a[name=!Dummy] hunger 6 255");
			context.waitTicks(200);
			r("AutoEat bread left=" + context.computeOnClient(c -> count(c, Items.BREAD)) + "/8 food=" + context.computeOnClient(c -> c.player.getFoodData().getFoodLevel()) + " " + hands());
		});
		test("autoeat-enabled-while-hungry", () -> {
			give(0, "bread 8");
			cmd("effect give @a[name=!Dummy] hunger 6 255");
			context.waitTicks(130);
			int f = context.computeOnClient(c -> c.player.getFoodData().getFoodLevel());
			on(mm.autoeat);
			context.waitTicks(100);
			r("AutoEat enabledWhenHungry food=" + f + " breadLeft=" + context.computeOnClient(c -> count(c, Items.BREAD)) + "/8");
		});
		test("autoshear", () -> {
			cmd("summon sheep 2.5 101 0.5 {NoAI:1b}");
			give(0, "shears");
			context.waitTicks(10);
			on(mm.autoShear);
			context.waitTicks(30);
			r("AutoShear sheared=" + world.getServer().computeOnServer(server -> {
				for (var e : server.overworld().getAllEntities())
					if (e instanceof net.minecraft.world.entity.animal.sheep.Sheep sh)
						return sh.isSheared();
				return null;
			}) + " " + hands());
		});
		test("autobreed", () -> {
			cmd("summon cow 2.5 101 1.5");
			cmd("summon cow 2.5 101 -0.5");
			give(0, "wheat 16");
			context.waitTicks(10);
			on(mm.autobreed);
			context.waitTicks(150);
			r("AutoBreed cows=" + entities(EntityTypes.COW) + " (started 2) wheatLeft=" + context.computeOnClient(c -> count(c, Items.WHEAT)));
		});
		test("expthrower", () -> {
			give(2, "experience_bottle 32");
			on(mm.expthrower);
			context.waitTicks(60);
			r("EXPThrower thrown=" + (32 - context.computeOnClient(c -> count(c, Items.EXPERIENCE_BOTTLE))) + " in60t " + look() + " " + hands());
			cmd("xp set @a[name=!Dummy] 0 levels");
		});
		for (boolean with : new boolean[] { false, true })
			test("fastplace " + with, () -> {
				give(0, "stone 64");
				context.runOnClient(c -> c.player.getInventory().setSelectedSlot(0));
				tp(0.5, 101, 0.5, -90, 45);
				if (with)
					on(mm.fastplace);
				keys(true, "use");
				context.waitTicks(20);
				keys(false, "use");
				r("FastPlace on=" + with + " placedIn20t=" + (64 - context.computeOnClient(c -> count(c, Items.STONE))));
			});
		for (boolean with : new boolean[] { false, true })
			test("fastbreak " + with, () -> {
				cmd("setblock 2 102 0 stone");
				give(0, "iron_pickaxe");
				context.runOnClient(c -> c.player.getInventory().setSelectedSlot(0));
				tp(0.5, 101, 0.5, -90, 3);
				if (with)
					on(mm.fastbreak);
				keys(true, "attack");
				int t = 0;
				while (t < 60 && !block(2, 102, 0).equals("air")) {
					context.waitTicks(1);
					t++;
				}
				r("FastBreak on=" + with + " ticksToBreakStone=" + t);
			});
		test("xcarry", () -> {
			give(0, "stick 4");
			on(mm.xCarry);
			context.runOnClient(c -> c.gui.setScreen(new net.minecraft.client.gui.screens.inventory.InventoryScreen(c.player)));
			context.waitTicks(3);
			context.runOnClient(c -> {
				var menu = c.player.inventoryMenu;
				c.gameMode.handleContainerInput(menu.containerId, 36, 0, net.minecraft.world.inventory.ContainerInput.PICKUP, c.player);
				c.gameMode.handleContainerInput(menu.containerId, 1, 0, net.minecraft.world.inventory.ContainerInput.PICKUP, c.player);
			});
			context.waitTicks(3);
			context.runOnClient(c -> c.player.closeContainer());
			context.waitTicks(10);
			r("XCarry craftSlot=" + world.getServer().computeOnServer(server -> String.valueOf(player(server).inventoryMenu.getSlot(1).getItem())));
		});
		test("fakeplayer", () -> {
			on(mm.fakeplayer);
			int a = context.computeOnClient(c -> c.level.players().size());
			off(mm.fakeplayer);
			r("FakePlayer players on=" + a + " off=" + context.computeOnClient(c -> c.level.players().size()));
		});
		test("autofish", () -> {
			cmd("fill 2 99 -3 8 100 3 water");
			give(0, "fishing_rod");
			tp(0.5, 101, 0.5, -90, 25);
			on(mm.autofish);
			context.waitTicks(10);
			r("AutoFish bobbersAfterEnable=" + entities(EntityTypes.FISHING_BOBBER) + " " + hands());
		});
	}

	private void world_() {
		var mm = m();
		test("airplace", () -> {
			give(0, "stone 8");
			context.runOnClient(c -> c.player.getInventory().setSelectedSlot(0));
			tp(0.5, 101, 0.5, -90, -10);
			on(mm.airplace);
			keys(true, "use");
			context.waitTicks(5);
			keys(false, "use");
			context.waitTicks(5);
			r("AirPlace blocksPlacedInAir=" + (8 - context.computeOnClient(c -> count(c, Items.STONE))));
		});
		for (int far : new int[] { 0, 40 })
			test("autofarm at " + far, () -> {
				cmd("fill " + (far - 3) + " 100 -3 " + (far + 3) + " 100 3 farmland[moisture=7]");
				cmd("fill " + (far - 3) + " 101 -3 " + (far + 3) + " 101 3 air");
				cmd("setblock " + (far + 2) + " 101 0 wheat[age=7]");
				tp(far + 0.5, 101, 0.5, -90, 0);
				give(0, "wheat_seeds 16");
				context.waitTicks(10);
				on(mm.autofarm);
				context.waitTicks(40);
				r("AutoFarm playerAtX=" + far + " ripeWheatNow=" + block(far + 2, 101, 0) + " seeds=" + context.computeOnClient(c -> count(c, Items.WHEAT_SEEDS)) + " otherPlanted=" + block(far - 2, 101, 0));
				cmd("fill " + (far - 3) + " 101 -3 " + (far + 3) + " 101 3 air");
				cmd("fill " + (far - 3) + " 100 -3 " + (far + 3) + " 100 3 stone");
			});
		test("autotool", () -> {
			cmd("setblock 2 102 0 stone");
			give(0, "iron_shovel");
			give(3, "iron_pickaxe");
			context.runOnClient(c -> c.player.getInventory().setSelectedSlot(0));
			tp(0.5, 101, 0.5, -90, 3);
			on(mm.autotool);
			keys(true, "attack");
			context.waitTicks(3);
			int a = context.computeOnClient(c -> c.player.getInventory().getSelectedSlot());
			context.waitTicks(20);
			keys(false, "attack");
			context.waitTicks(5);
			r("AutoTool slotWhileMining=" + a + " (pick in 3) slotAfter=" + context.computeOnClient(c -> c.player.getInventory().getSelectedSlot()) + " block=" + block(2, 102, 0));
		});
		for (String mode : new String[] { "survival", "creative" })
			test("nuker " + mode, () -> {
				cmd("fill -2 101 2 2 102 4 stone");
				cmd("gamemode " + mode + " @a[name=!Dummy]");
				give(0, "netherite_pickaxe[enchantments={efficiency:5}]");
				context.runOnClient(c -> {
					c.player.getInventory().setSelectedSlot(0);
					set(mm.nuker, "nuker_creative", mode.equals("creative"));
				});
				java.util.function.Supplier<Integer> left = () -> world.getServer().computeOnServer(server -> {
					int n = 0;
					for (var p : net.minecraft.core.BlockPos.betweenClosed(-2, 101, 2, 2, 102, 4))
						if (!server.overworld().getBlockState(p).isAir())
							n++;
					return n;
				});
				on(mm.nuker);
				context.waitTicks(60);
				r("Nuker " + mode + " wallBlocksLeft=" + left.get() + "/30 floorBelow=" + block(0, 100, 0) + " " + at());
				off(mm.nuker);
				cmd("fill -12 98 -12 12 100 12 stone");
			});
		test("scaffold", () -> {
			cmd("fill 2 90 -12 12 100 12 air");
			give(0, "stone 64");
			context.runOnClient(c -> c.player.getInventory().setSelectedSlot(0));
			on(mm.scaffold);
			walk(35);
			r("Scaffold walkOut " + at() + " used=" + (64 - context.computeOnClient(c -> count(c, Items.STONE))));
		});
		for (int slot : new int[] { 0, 20 })
			test("surround slot " + slot, () -> {
				cmd("item replace entity @a[name=!Dummy] " + (slot < 9 ? "hotbar." + slot : "inventory." + (slot - 9)) + " with obsidian 64");
				context.waitTicks(5);
				on(mm.surround);
				context.waitTicks(15);
				r("Surround obsidianInSlot=" + slot + " placed=" + block(1, 101, 0) + "," + block(-1, 101, 0) + "," + block(0, 101, 1) + "," + block(0, 101, -1) + " enabled=" + mm.surround.state.getValue());
			});
		test("tilebreaker", () -> {
			on(mm.tilebreaker);
			context.waitTicks(20);
			r("TileBreaker ran");
		});
	}

	private void shot(String name) {
		context.takeScreenshot(TestScreenshotOptions.of(name).withSize(1280, 720));
	}

	private void render() {
		var mm = m();
		java.util.function.Consumer<String> scene = n -> {
			zombie(5.5);
			cmd("setblock 5 101 3 chest");
			cmd("setblock 5 101 -3 spawner");
			cmd("summon item 4.5 101 1.5 {Item:{id:\"minecraft:diamond\"}}");
			placeDummy(6.5, -1.5);
			context.waitTicks(10);
		};
		test("esp", () -> {
			scene.accept("esp");
			on(mm.entityesp, mm.chestesp, mm.itemesp, mm.tracer, mm.nametags, mm.blockesp, mm.tooltips, mm.breadcrumbs);
			walk(5);
			shot("audit_esp");
			r("ESP group drew");
		});
		test("xray", () -> {
			cmd("setblock 4 99 0 diamond_ore");
			cmd("setblock 6 98 2 iron_ore");
			tp(0.5, 101, 0.5, -90, 35);
			on(mm.xray);
			context.waitTicks(40);
			shot("audit_xray");
			off(mm.xray);
			context.waitTicks(20);
			shot("audit_xray_off");
			r("XRay toggled");
		});
		test("fullbright-zoom", () -> {
			cmd("time set midnight");
			zombie(8.5);
			shot("audit_night");
			on(mm.fullbright);
			context.waitTicks(20);
			shot("audit_fullbright");
			off(mm.fullbright);
			on(mm.zoom);
			context.waitTicks(10);
			shot("audit_zoom_enabled");
			off(mm.zoom);
			context.waitTicks(20);
			shot("audit_after");
			r("Fullbright/Zoom gammaAfter=" + context.computeOnClient(c -> c.options.gamma().get() + " fov=" + c.options.fov().get()));
			cmd("time set noon");
		});
		test("others", () -> {
			give(0, "bow");
			context.runOnClient(c -> c.player.getInventory().setSelectedSlot(0));
			on(mm.trajectory, mm.pov, mm.norender, mm.focusfps);
			cmd("effect give @a[name=!Dummy] blindness 10");
			context.waitTicks(20);
			shot("audit_others");
			r("Trajectory/POV/NoRender/FocusFps ran");
		});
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

	private void fixed() {
		var mm = m();
		for (boolean with : new boolean[] { false, true })
			test("fastbreak " + with, () -> {
				cmd("setblock 2 102 0 stone");
				give(0, "iron_pickaxe");
				sel(0);
				tp(0.5, 101, 0.5, -90, 3);
				if (with) {
					context.runOnClient(c -> set(mm.fastbreak, "fastbreak_multiplier", 1.4f));
					on(mm.fastbreak);
				}
				keys(true, "attack");
				int t = 0;
				while (t < 60 && !block(2, 102, 0).equals("air")) {
					context.waitTicks(1);
					t++;
				}
				r("FastBreak on=" + with + " ticksToBreakStone=" + t);
			});
		for (int far : new int[] { 0, 40 })
			test("autofarm " + far, () -> {
				cmd("fill " + (far - 3) + " 100 -3 " + (far + 3) + " 100 3 farmland[moisture=7]");
				cmd("fill " + (far - 3) + " 101 -3 " + (far + 3) + " 101 3 air");
				cmd("setblock " + (far + 2) + " 101 0 wheat[age=7]");
				tp(far + 0.5, 101, 0.5, -90, 0);
				give(0, "wheat_seeds 8");
				give(1, "bone_meal 64");
				sel(5);
				on(mm.autofarm);
				context.waitTicks(100);
				int planted = world.getServer().computeOnServer(server -> {
					int n = 0;
					for (var p : net.minecraft.core.BlockPos.betweenClosed(far - 3, 101, -3, far + 3, 101, 3))
						if (server.overworld().getBlockState(p).getBlock() instanceof net.minecraft.world.level.block.CropBlock)
							n++;
					return n;
				});
				r("AutoFarm x=" + far + " cropsNow=" + planted + " seeds=" + have(Items.WHEAT_SEEDS) + " wheatItems=" + have(Items.WHEAT) + " bonemeal=" + have(Items.BONE_MEAL) + " " + hands());
				off(mm.autofarm);
				cmd("fill " + (far - 3) + " 101 -3 " + (far + 3) + " 101 3 air");
				cmd("fill " + (far - 3) + " 100 -3 " + (far + 3) + " 100 3 stone");
			});
		test("safewalk", () -> {
			cmd("fill 3 90 -12 12 100 12 air");
			on(mm.safewalk);
			walk(30);
			r("Safewalk " + at() + " (ledge at x=3)");
		});
		test("jetpack", () -> {
			on(mm.jetpack);
			keys(true, "jump");
			context.waitTicks(20);
			keys(false, "jump");
			r("Jetpack upIn20t=" + (pos()[1] - 101));
		});
		for (String mode : new String[] { "survival", "creative" })
			test("noclip " + mode, () -> {
				cmd("gamemode " + mode + " @a[name=!Dummy]");
				cmd("fill 3 101 -2 3 103 2 stone");
				on(mm.noclip);
				context.waitTicks(20);
				double y = pos()[1];
				keys(true, "w");
				context.waitTicks(15);
				keys(false, "w");
				context.waitTicks(20);
				r("Noclip " + mode + " hoverY=" + y + " " + at() + " hp=" + hp());
			});
		for (String kind : new String[] { "stone-pick", "iron-slow", "creative-mode" })
			test("nuker " + kind, () -> {
				cmd("fill -2 101 2 2 102 3 stone");
				if (kind.equals("creative-mode"))
					cmd("gamemode creative @a[name=!Dummy]");
				give(0, kind.equals("iron-slow") ? "iron_pickaxe" : "netherite_pickaxe[enchantments={efficiency:5}]");
				sel(0);
				context.runOnClient(c -> set(mm.nuker, "nuker_creative", kind.equals("creative-mode")));
				on(mm.nuker);
				context.waitTicks(kind.equals("iron-slow") ? 260 : 60);
				int left = world.getServer().computeOnServer(server -> {
					int n = 0;
					for (var p : net.minecraft.core.BlockPos.betweenClosed(-2, 101, 2, 2, 102, 3))
						if (!server.overworld().getBlockState(p).isAir())
							n++;
					return n;
				});
				r("Nuker " + kind + " left=" + left + "/20 floor=" + block(0, 100, 0) + " y=" + pos()[1]);
			});
		test("autoeat hungry", () -> {
			give(0, "bread 8");
			sel(3);
			cmd("effect give @a[name=!Dummy] hunger 6 255");
			context.waitTicks(130);
			int food = context.computeOnClient(c -> c.player.getFoodData().getFoodLevel());
			on(mm.autoeat);
			context.waitTicks(250);
			r("AutoEat foodBefore=" + food + " after=" + context.computeOnClient(c -> c.player.getFoodData().getFoodLevel()) + " bread=" + have(Items.BREAD) + "/8 " + hands());
		});
		test("step", () -> {
			on(mm.step);
			off(mm.step);
			r("Step attrAfterDisable=" + context.computeOnClient(c -> c.player.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.STEP_HEIGHT)));
		});
		for (boolean with : new boolean[] { false, true })
			test("reversestep " + with, () -> {
				cmd("fill -3 101 -2 1 103 2 stone");
				tp(0.5, 104, 0.5, -90, 0);
				if (with)
					on(mm.reverseStep);
				keys(true, "w");
				int t = 0;
				while (t < 40 && pos()[1] > 101.01) {
					context.waitTicks(1);
					t++;
				}
				r("ReverseStep on=" + with + " ticksToGround=" + t);
			});
		test("speed", () -> {
			context.runOnClient(c -> c.options.fovEffectScale().set(0.5));
			tp(-11.5, 101, 0.5, -90, 0);
			double a = walk(30);
			tp(-11.5, 101, 0.5, -90, 0);
			on(mm.speed);
			double b = walk(30);
			off(mm.speed);
			r("Speed off=" + a + " on=" + b + " fovScaleAfter=" + context.computeOnClient(c -> c.options.fovEffectScale().get()));
		});
		test("aimbot", () -> {
			zombie(4.5);
			tp(0.5, 101, 0.5, -60, 0);
			context.runOnClient(c -> set(mm.aimbot, "aimbot_target_entities", Set.of(EntityTypes.ZOMBIE)));
			on(mm.aimbot);
			context.waitTicks(30);
			r("Aimbot from -60 to " + look() + " (target -90)");
		});
		test("autofish", () -> {
			cmd("fill 2 99 -3 9 100 3 water");
			give(0, "fishing_rod");
			sel(4);
			tp(0.5, 101, 0.5, -90, 20);
			on(mm.autofish);
			context.waitTicks(30);
			r("AutoFish bobbers=" + entities(EntityTypes.FISHING_BOBBER) + " " + hands());
			sel(8);
		});
		for (boolean with : new boolean[] { false, true })
			test("fastplace " + with, () -> {
				give(0, "snowball 16");
				sel(0);
				tp(0.5, 101, 0.5, -90, -30);
				if (with)
					on(mm.fastplace);
				keys(true, "use");
				context.waitTicks(20);
				keys(false, "use");
				context.waitTicks(3);
				r("FastPlace on=" + with + " snowballsUsedIn20t=" + (16 - have(Items.SNOWBALL)));
			});
		for (String mode : new String[] { "Bounce" })
			test("elytrafly " + mode, () -> {
				cmd("fill -12 100 -3 150 100 3 stone");
				cmd("fill -12 101 -3 150 104 3 air");
				cmd("item replace entity @a[name=!Dummy] armor.chest with elytra");
				context.runOnClient(c -> mode(mm.elytraFly, "elytrafly_mode", mode));
				tp(-11.5, 101, 0.5, -90, 0);
				on(mm.elytraFly);
				keys(true, "w");
				int gliding = 0;
				for (int i = 0; i < 60; i++) {
					context.waitTicks(1);
					if (clientBool(c -> c.player.isFallFlying()))
						gliding++;
				}
				r("ElytraFly " + mode + " distanceIn60t=" + (pos()[0] + 11.5) + " glidingTicks=" + gliding + " " + at());
				keys(false, "w");
				off(mm.elytraFly);
				cmd("tp @a[name=!Dummy] 0.5 101 0.5");
				cmd("fill 13 100 -3 150 100 3 air");
			});
		test("elytratarget", () -> {
			placeDummy(8.5, 8.5);
			cmd("item replace entity @a[name=!Dummy] armor.chest with elytra");
			give(1, "firework_rocket 16");
			sel(0);
			cmd("tp @a[name=!Dummy] -8.5 125 -8.5 90 0");
			context.waitTicks(6);
			context.runOnClient(c -> {
				c.player.startFallFlying();
				c.player.connection.send(new net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket(c.player, net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket.Action.START_FALL_FLYING));
			});
			on(mm.elytraTarget);
			context.waitTicks(20);
			r("ElytraTarget gliding=" + clientBool(c -> c.player.isFallFlying()) + " " + look() + " rocketsUsed=" + (16 - have(Items.FIREWORK_ROCKET)) + " " + at() + " " + hands());
		});
		for (boolean with : new boolean[] { false, true })
			test("antihunger " + with, () -> {
				cmd("fill -12 100 -3 150 100 3 stone");
				tp(-11.5, 101, 0.5, -90, 0);
				if (with)
					on(mm.antihunger);
				on(mm.sprint);
				float before = food();
				keys(true, "w", "jump");
				context.waitTicks(200);
				keys(false, "w", "jump");
				r("AntiHunger on=" + with + " foodPlusSatLost=" + (before - food()) + " distance=" + (pos()[0] + 11.5));
				cmd("tp @a[name=!Dummy] 0.5 101 0.5");
				cmd("fill 13 100 -3 150 100 3 air");
			});
		test("entitycontrol", () -> {
			cmd("summon horse 0.5 101 0.5 {Tame:1b}");
			context.waitTicks(10);
			on(mm.entityControl);
			cmd("ride @a[name=!Dummy] mount @e[type=horse,limit=1]");
			context.waitTicks(10);
			tpLook(-90);
			double a = pos()[0];
			keys(true, "w");
			context.waitTicks(20);
			keys(false, "w");
			context.waitTicks(5);
			r("EntityControl unsaddledHorseMoved=" + (pos()[0] - a) + " " + at());
			cmd("ride @a[name=!Dummy] dismount");
		});
		for (boolean with : new boolean[] { false, true })
			test("nomissdelay " + with, () -> {
				tp(0.5, 101, 0.5, -90, -40);
				if (with)
					on(mm.nomissdelay);
				context.getInput().pressKey(o -> o.keyAttack);
				context.waitTicks(2);
				r("NoMissDelay on=" + with + " attackStrengthAfter=" + context.computeOnClient(c -> c.player.getAttackStrengthScale(0)));
			});
		for (boolean with : new boolean[] { false, true })
			test("kbdisplacer " + with, () -> {
				cmd("summon zombie 2.5 101 0.5 {PersistenceRequired:1b,attributes:[{id:\"minecraft:movement_speed\",base:0},{id:\"minecraft:max_health\",base:1000}],Health:1000f}");
				context.waitTicks(30);
				if (with) {
					context.runOnClient(c -> {
						set(mm.knockbackDisplacer, "displacement_angle", 90f);
						set(mm.knockbackDisplacer, "displacement_angle_random", 0f);
					});
					on(mm.knockbackDisplacer);
				}
				world.getServer().runOnServer(server -> player(server).setSprinting(true));
				context.runOnClient(c -> {
					c.player.setSprinting(true);
					for (var e : c.level.entitiesForRendering())
						if (e.getType() == EntityTypes.ZOMBIE)
							c.gameMode.attack(c.player, e);
				});
				context.waitTicks(15);
				r("KBDisplacer on=" + with + " zombie " + world.getServer().computeOnServer(server -> {
					for (var e : server.overworld().getAllEntities())
						if (e.getType() == EntityTypes.ZOMBIE)
							return "x=" + e.getX() + " z=" + e.getZ();
					return "none";
				}));
			});
		test("randomplace", () -> {
			give(0, "stone 64");
			give(1, "dirt 64");
			give(2, "cobblestone 64");
			sel(0);
			context.runOnClient(c -> set(mm.randomplace, "randomplace_allowed_slots", new java.util.ArrayList<>(java.util.List.of(true, true, true, false, false, false, false, false, false))));
			on(mm.randomplace);
			java.util.Set<Integer> seen = new java.util.HashSet<>();
			for (int i = 0; i < 6; i++) {
				tp(0.5, 101, 0.5, -90 + i * 40, 45);
				context.getInput().pressKey(o -> o.keyUse);
				context.waitTicks(6);
				seen.add(context.computeOnClient(c -> c.player.getInventory().getSelectedSlot()));
			}
			r("RandomPlace slotsSeen=" + seen);
			// Used to hang the game: allowed slots with no block in them.
			give(3, "apple");
			context.runOnClient(c -> {
				set(mm.randomplace, "randomplace_must_hold_block", false);
				set(mm.randomplace, "randomplace_allowed_slots", new java.util.ArrayList<>(java.util.List.of(false, false, false, true, false, false, false, false, false)));
			});
			sel(3);
			tp(0.5, 101, 0.5, -90, 45);
			context.getInput().pressKey(o -> o.keyUse);
			context.waitTicks(10);
			r("RandomPlace noBlockInAllowedSlots survived");
		});
		test("autosign", () -> {
			give(0, "oak_sign 4");
			sel(0);
			on(mm.autosign);
			tp(0.5, 101, 0.5, -90, 45);
			context.getInput().pressKey(o -> o.keyUse);
			context.waitTicks(10);
			context.getInput().typeChars("hello");
			context.waitTicks(3);
			context.runOnClient(c -> {
				if (c.gui.screen() != null)
					c.gui.screen().onClose();
			});
			context.waitTicks(10);
			tp(0.5, 101, 0.5, 0, 45);
			context.getInput().pressKey(o -> o.keyUse);
			context.waitTicks(15);
			r("AutoSign secondSignScreen=" + context.computeOnClient(c -> String.valueOf(c.gui.screen())) + " signsLeft=" + have(Items.OAK_SIGN) + " texts=" + world.getServer().computeOnServer(server -> {
				StringBuilder b = new StringBuilder();
				for (var p : net.minecraft.core.BlockPos.betweenClosed(-4, 101, -4, 4, 102, 4))
					if (server.overworld().getBlockEntity(p) instanceof net.minecraft.world.level.block.entity.SignBlockEntity sign)
						b.append(sign.saveWithoutMetadata(server.registryAccess()));
				return b.toString();
			}));
		});
		test("autoominous", () -> {
			give(2, "ominous_bottle 4");
			sel(0);
			on(mm.autoOminousBottle);
			cmd("bossbar add probe:other \"boss\"");
			cmd("bossbar set probe:other players @a[name=!Dummy]");
			context.waitTicks(5);
			cmd("bossbar remove probe:other");
			context.waitTicks(60);
			int a = have(Items.OMINOUS_BOTTLE);
			cmd("bossbar add probe:raid {translate:\"event.minecraft.raid\"}");
			cmd("bossbar set probe:raid players @a[name=!Dummy]");
			context.waitTicks(5);
			cmd("bossbar remove probe:raid");
			context.waitTicks(80);
			r("AutoOminous afterOtherBar=" + a + "/4 afterRaidBar=" + have(Items.OMINOUS_BOTTLE) + " " + hands());
		});
	}

	private float food() {
		context.waitTicks(3);
		return world.getServer().computeOnServer(server -> {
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
		try (TestSingleplayerContext world = context.worldBuilder().setUseConsistentSettings(false).create()) {
			this.world = world;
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
			world.getServer().runOnServer(server -> dummy.setHealth(1000));
			context.waitTicks(60);
			cmd("time set midnight");
			fixed();
		}
		context.waitTicks(60);
		shot("audit_title");
		log("done");
	}
}
