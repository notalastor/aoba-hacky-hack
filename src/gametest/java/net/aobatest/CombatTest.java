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
				srv.runOnServer(server -> {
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
				srv.runOnServer(server -> {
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
				r("ShieldBreaker on=" + with + " wasBlocking=" + blocking + " " + srv.computeOnServer(server -> "shieldOnCooldown=" + dummy.getCooldowns().isOnCooldown(dummy.getOffhandItem()) + " hp=" + dummy.getHealth()) + " " + hands());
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
				r("AntiHunger on=" + with + " sprintJumpExhaustion=" + srv.computeOnServer(server -> {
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
			r("AutoShear sheared=" + srv.computeOnServer(server -> {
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
			r("XCarry craftSlot=" + srv.computeOnServer(server -> String.valueOf(player(server).inventoryMenu.getSlot(1).getItem())));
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
				java.util.function.Supplier<Integer> left = () -> srv.computeOnServer(server -> {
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

	private void untested() {
		var mm = m();
		for (String cls : new String[] { "net.minecraft.client.renderer.GameRenderer", "net.minecraft.client.gui.Gui",
				"net.minecraft.client.gui.Hud", "net.minecraft.client.Minecraft", "net.minecraft.client.multiplayer.ClientPacketListener",
				"com.mojang.blaze3d.platform.FramerateLimitTracker", "net.minecraft.client.InactivityFpsLimit", "net.minecraft.client.renderer.LevelRenderer",
				"net.minecraft.client.renderer.ScreenEffectRenderer" })
			dump(cls, "activation", "floatingitem", "totem", "frameratelimit", "framelimit");
		test("timer", () -> {
			java.util.function.Supplier<String> ticks = () -> context.computeOnClient(c -> {
				try {
					var make = Class.forName("net.minecraft.client.DeltaTracker$Timer").getDeclaredConstructors()[0];
					make.setAccessible(true);
					Object timer = make.newInstance(20f, 0L, (it.unimi.dsi.fastutil.floats.FloatUnaryOperator) v -> v);
					for (var method : timer.getClass().getDeclaredMethods())
						if (method.getReturnType() == int.class && method.getParameterCount() == 1 && method.getParameterTypes()[0] == long.class) {
							method.setAccessible(true);
							return method.getName() + " ticksPerSecond=" + method.invoke(timer, 1000L);
						}
					return "no method";
				} catch (ReflectiveOperationException e) {
					return e.toString();
				}
			});
			r("Timer off " + ticks.get());
			context.runOnClient(c -> mm.timer.setMultipler(2f));
			on(mm.timer);
			r("Timer x2 " + ticks.get());
			off(mm.timer);
		});
		for (boolean with : new boolean[] { false, true })
			test("nomissdelay " + with, () -> {
				tpLook(-90);
				context.runOnClient(c -> c.player.setXRot(-60));
				context.waitTicks(10);
				if (with)
					on(mm.nomissdelay);
				context.getInput().pressKey(o -> o.keyAttack);
				context.waitTicks(2);
				r("NoMissDelay on=" + with + " cooldownResetBySwing=" + clientBool(c -> c.player.getAttackStrengthScale(0) < 1));
			});
		test("entitycontrol", () -> {
			cmd("summon horse 2.5 101 0.5 {Tame:1b}");
			context.waitTicks(10);
			cmd("ride @a[name=!Dummy,limit=1] mount @e[type=horse,limit=1]");
			context.waitTicks(20);
			tpLook(-90);
			double a0 = walk(20);
			on(mm.entityControl);
			context.waitTicks(5);
			tpLook(-90);
			double a1 = walk(20);
			r("EntityControl unsaddled horse moved off=" + a0 + " on=" + a1 + " " + at());
		});
		test("pov", () -> {
			placeDummy(8.5, 0.5);
			int before = players();
			context.runOnClient(c -> mm.pov.setEntityPOV("Dummy"));
			on(mm.pov);
			context.waitTicks(40);
			int during = players();
			boolean other = clientBool(c -> c.getCameraEntity() != c.player);
			off(mm.pov);
			context.waitTicks(5);
			r("POV players before=" + before + " during=" + during + " after=" + players() + " cameraMoved=" + other);
		});
		test("tooltips", () -> {
			give(0, "shulker_box[container=[{slot:0,item:{id:\"minecraft:diamond\",count:64}},{slot:13,item:{id:\"minecraft:netherite_sword\"}}]]");
			give(1, "map");
			sel(1);
			context.getInput().pressKey(o -> o.keyUse);
			context.waitTicks(30);
			on(mm.tooltips);
			context.runOnClient(c -> c.gui.setScreen(new net.minecraft.client.gui.screens.inventory.InventoryScreen(c.player)));
			context.waitTicks(5);
			for (int hot : new int[] { 0, 1 }) {
				double[] p = context.computeOnClient(c -> {
					var screen = (net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<?>) c.gui.screen();
					try {
						var base = net.minecraft.client.gui.screens.inventory.AbstractContainerScreen.class;
						var left = base.getDeclaredField("leftPos");
						var top = base.getDeclaredField("topPos");
						left.setAccessible(true);
						top.setAccessible(true);
						var slot = screen.getMenu().getSlot(36 + hot);
						double g = c.getWindow().getGuiScale();
						return new double[] { (left.getInt(screen) + slot.x + 8) * g, (top.getInt(screen) + slot.y + 8) * g };
					} catch (ReflectiveOperationException e) {
						throw new RuntimeException(e);
					}
				});
				context.getInput().setCursorPos(p[0], p[1]);
				context.waitTicks(5);
				shot("audit_tooltip" + hot);
			}
			r("Tooltips drew");
		});
		test("breadcrumbs", () -> {
			tp(-8.5, 101, -6.5, -90, 30);
			on(mm.breadcrumbs);
			walk(40);
			tpLook(0);
			context.runOnClient(c -> c.player.setXRot(30));
			walk(30);
			tp(-10.5, 108, -10.5, -45, 35);
			on(mm.freecam);
			context.waitTicks(5);
			shot("audit_breadcrumbs");
			r("Breadcrumbs points=" + context.computeOnClient(c -> ((java.util.Collection<?>) field(mm.breadcrumbs, "positions")).size()));
		});
		test("hud-defaults", () -> {
			context.runOnClient(c -> {
				for (var h : Aoba.getInstance().guiManager.huds)
					h.activated.setValue(true);
			});
			on(mm.sprint, mm.fly);
			context.waitTicks(20);
			shot("audit_hud");
			context.runOnClient(c -> {
				for (var h : Aoba.getInstance().guiManager.huds)
					h.activated.setValue(false);
			});
		});
		test("trails", () -> {
			context.runOnClient(c -> mm.worldmap.trails.setValue(true));
			on(mm.worldmap);
			cmd("gamemode spectator @a[name=!Dummy]");
			for (int x = 0; x <= 640; x += 32) {
				cmd("tp @a[name=!Dummy] " + x + " 120 0");
				context.waitTicks(5);
			}
			context.waitTicks(60);
			context.getInput().pressKey(com.mojang.blaze3d.platform.InputConstants.KEY_M);
			context.waitTicks(40);
			shot("audit_trails");
			context.runOnClient(c -> c.gui.setScreen(null));
			r("Trails drew");
		});
		test("oresim-multiplayer", () -> {
			long seed = srv.computeOnServer(server -> server.overworld().getSeed());
			cmd("gamemode survival @a[name=!Dummy]");
			cmd("tp @a[name=!Dummy] 200.5 -54 200.5");
			cmd("gamemode spectator @a[name=!Dummy]");
			context.waitTicks(100);
			cmd("fill 199 -54 199 201 -53 201 air");
			cmd("fill 199 -55 199 201 -55 201 deepslate");
			cmd("tp @a[name=!Dummy] 200.5 -54 200.5");
			cmd("gamemode survival @a[name=!Dummy]");
			give(0, "netherite_pickaxe[enchantments={efficiency:5,unbreaking:3}]");
			give(1, "cobblestone 64");
			sel(0);
			cmd("effect give @a[name=!Dummy] fire_resistance 600 0");
			cmd("effect give @a[name=!Dummy] resistance 600 2");
			r("OreSim server ip=" + context.computeOnClient(c -> c.getCurrentServer() == null ? "null" : c.getCurrentServer().ip));
			context.runOnClient(c -> {
				try {
					var get = mm.oresim.getClass().getDeclaredMethod("seeds");
					get.setAccessible(true);
					Object seeds = get.invoke(mm.oresim);
					var type = seeds.getClass().getDeclaredMethod("type", String.class);
					type.setAccessible(true);
					type.invoke(seeds, String.valueOf(seed));
				} catch (ReflectiveOperationException e) {
					throw new RuntimeException(e);
				}
				for (var setting : mm.oresim.getSettings())
					if (setting.ID.startsWith("oresim_") && setting instanceof net.aoba.settings.types.BooleanSetting b)
						b.setValue(setting.ID.equals("oresim_diamond"));
			});
			on(mm.oresim);
			context.waitTicks(60);
			context.runOnClient(c -> mm.oresim.toggleMining());
			for (int i = 0; i < 5; i++) {
				context.waitTicks(400);
				r("OreSim server diamonds=" + have(Items.DIAMOND) + " mining=" + field(mm.oresim, "mining") + " mined=" + field(mm.oresim, "mined") + " hp=" + hp() + " " + at());
			}
			context.runOnClient(c -> {
				if ((Boolean) field(mm.oresim, "mining"))
					mm.oresim.toggleMining();
			});
		});
	}

	private void again() {
		var mm = m();
		java.util.function.Supplier<String> aim = () -> context.computeOnClient(c -> "grabbed=" + c.mouseHandler.isMouseGrabbed() + " look=" + c.player.getYRot() + "/" + c.player.getXRot() + " hit=" + (c.hitResult == null ? "none" : c.hitResult.getType() + " " + net.minecraft.core.BlockPos.containing(c.hitResult.getLocation())));
		test("jetpack2", () -> {
			on(mm.jetpack);
			keys(true, "jump");
			context.waitTicks(20);
			double y = pos()[1];
			keys(false, "jump");
			context.waitTicks(40);
			r("Jetpack rose=" + (y - 101) + " " + at() + " hp=" + hp());
		});
		test("noclip2", () -> {
			cmd("fill 3 101 -2 3 103 2 stone");
			tp(0.5, 101, 0.5, -90, 0);
			on(mm.noclip);
			keys(true, "w");
			context.waitTicks(30);
			keys(false, "w");
			context.waitTicks(20);
			r("Noclip wallAtX3 " + at() + " hp=" + hp());
		});
		test("reversestep2", () -> {
			cmd("fill 3 100 -12 12 100 12 air");
			cmd("fill 3 96 -12 12 96 12 stone");
			for (boolean with : new boolean[] { false, true }) {
				tp(0.5, 101, 0.5, -90, 0);
				if (with)
					on(mm.reverseStep);
				keys(true, "w");
				int t = 0;
				while (t < 60 && pos()[1] > 100.9) {
					context.waitTicks(1);
					t++;
				}
				context.waitTicks(3);
				keys(false, "w");
				r("ReverseStep on=" + with + " yThreeTicksAfterLedge=" + pos()[1]);
			}
		});
		test("elytratarget2", () -> {
			placeDummy(8.5, 8.5);
			cmd("item replace entity @a[name=!Dummy] armor.chest with elytra");
			give(1, "firework_rocket 16");
			tp(-10.5, 140, -10.5, -45, 0);
			on(mm.elytraTarget);
			context.waitTicks(3);
			context.getInput().holdKey(o -> o.keyJump);
			context.waitTicks(2);
			context.getInput().releaseKey(o -> o.keyJump);
			context.waitTicks(25);
			r("ElytraTarget gliding=" + clientBool(c -> c.player.isFallFlying()) + " " + at() + " " + look() + " rocketsUsed=" + (16 - have(Items.FIREWORK_ROCKET)));
		});
		for (boolean with : new boolean[] { false, true })
			test("antihunger2 " + with, () -> {
				cmd("fill -12 100 -12 40 100 12 stone");
				cmd("effect clear @a[name=!Dummy]");
				if (with)
					on(mm.antihunger);
				on(mm.sprint);
				for (int lap = 0; lap < 6; lap++) {
					tp(-11.5, 101, 0.5, -90, 0);
					keys(true, "w", "jump");
					context.waitTicks(60);
					keys(false, "w", "jump");
				}
				r("AntiHunger on=" + with + " foodPlusSaturation=" + food());
			});
		for (boolean with : new boolean[] { false, true })
			test("fastplace2 " + with, () -> {
				give(0, "stone 64");
				sel(0);
				tp(0.5, 101, 0.5, -90, 45);
				if (with)
					on(mm.fastplace);
				keys(true, "use");
				context.waitTicks(20);
				keys(false, "use");
				r("FastPlace on=" + with + " placed=" + (64 - have(Items.STONE)) + " " + aim.get());
			});
		for (boolean with : new boolean[] { false, true })
			test("fastbreak2 " + with, () -> {
				cmd("setblock 2 102 0 stone");
				give(0, "iron_pickaxe");
				sel(0);
				tp(0.5, 101, 0.5, -90, 3);
				if (with)
					on(mm.fastbreak);
				keys(true, "attack");
				int t = 0;
				while (t < 60 && !block(2, 102, 0).equals("air")) {
					context.waitTicks(1);
					t++;
				}
				r("FastBreak on=" + with + " ticks=" + t + " " + aim.get());
			});
		test("autotool2", () -> {
			cmd("setblock 2 102 0 stone");
			give(0, "iron_shovel");
			give(3, "iron_pickaxe");
			sel(0);
			tp(0.5, 101, 0.5, -90, 3);
			on(mm.autotool);
			keys(true, "attack");
			context.waitTicks(3);
			int a = context.computeOnClient(c -> c.player.getInventory().getSelectedSlot());
			context.waitTicks(20);
			keys(false, "attack");
			context.waitTicks(5);
			r("AutoTool slotWhileMining=" + a + " slotAfter=" + context.computeOnClient(c -> c.player.getInventory().getSelectedSlot()) + " block=" + block(2, 102, 0));
		});
		test("nuker2", () -> {
			cmd("fill -2 101 2 2 102 4 stone");
			give(0, "netherite_pickaxe[enchantments={efficiency:5}]");
			sel(0);
			context.runOnClient(c -> set(mm.nuker, "nuker_creative", false));
			on(mm.nuker);
			for (int i = 0; i < 4; i++) {
				context.waitTicks(30);
				r("Nuker t=" + (i + 1) * 30 + " left=" + srv.computeOnServer(server -> {
					int n = 0;
					for (var p : net.minecraft.core.BlockPos.betweenClosed(-2, 101, 2, 2, 102, 4))
						if (!server.overworld().getBlockState(p).isAir())
							n++;
					return n;
				}));
			}
		});
		test("pov2", () -> {
			placeDummy(8.5, 0.5);
			int before = players();
			context.runOnClient(c -> mm.pov.setEntityPOV("Dummy"));
			on(mm.pov);
			context.waitTicks(40);
			int during = players();
			off(mm.pov);
			context.waitTicks(5);
			r("POV players before=" + before + " during=" + during + " after=" + players());
		});
		test("totem-anim", () -> {
			for (boolean with : new boolean[] { false, true }) {
				context.runOnClient(c -> set(mm.norender, "norender_totem_anim", with));
				on(mm.norender);
				cmd("item replace entity @a[name=!Dummy] weapon.offhand with totem_of_undying");
				context.waitTicks(5);
				cmd("damage @a[name=!Dummy,limit=1] 100 generic");
				context.waitTicks(8);
				shot("audit_totem_" + with);
				context.waitTicks(40);
				cmd("effect clear @a[name=!Dummy]");
				cmd("effect give @a[name=!Dummy] instant_health 1 10");
			}
			r("Totem anim shots taken");
		});
		test("focusfps", () -> {
			java.util.function.Supplier<String> limit = () -> context.computeOnClient(c -> c.getFramerateLimitTracker().getFramerateLimit() + " active=" + c.isWindowActive());
			r("FocusFPS off limit=" + limit.get());
			on(mm.focusfps);
			r("FocusFPS on limit=" + limit.get());
		});
		test("tooltips2", () -> {
			give(0, "shulker_box[container=[{slot:0,item:{id:\"minecraft:diamond\",count:64}},{slot:13,item:{id:\"minecraft:netherite_sword\"}}]]");
			on(mm.tooltips);
			context.runOnClient(c -> c.gui.setScreen(new net.minecraft.client.gui.screens.inventory.InventoryScreen(c.player)));
			context.waitTicks(5);
			double[] p = context.computeOnClient(c -> {
				var screen = (net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<?>) c.gui.screen();
				try {
					var base = net.minecraft.client.gui.screens.inventory.AbstractContainerScreen.class;
					var left = base.getDeclaredField("leftPos");
					var top = base.getDeclaredField("topPos");
					left.setAccessible(true);
					top.setAccessible(true);
					var slot = screen.getMenu().getSlot(36);
					double g = c.getWindow().getGuiScale();
					return new double[] { (left.getInt(screen) + slot.x + 8) * g, (top.getInt(screen) + slot.y + 8) * g, g, c.getWindow().getWidth(), c.getWindow().getScreenWidth() };
				} catch (ReflectiveOperationException e) {
					throw new RuntimeException(e);
				}
			});
			context.getInput().setCursorPos(p[0], p[1]);
			context.waitTicks(2);
			context.getInput().setCursorPos(p[0] + 1, p[1]);
			context.waitTicks(5);
			shot("audit_tooltip2");
			r("Tooltips cursor=" + java.util.Arrays.toString(p) + " hovered=" + context.computeOnClient(c -> String.valueOf(field2(net.minecraft.client.gui.screens.inventory.AbstractContainerScreen.class, c.gui.screen(), "hoveredSlot"))));
		});
		test("oresim-server", () -> {
			long seed = srv.computeOnServer(server -> server.overworld().getSeed());
			cmd("gamemode spectator @a[name=!Dummy]");
			cmd("tp @a[name=!Dummy] 200.5 -54 200.5");
			context.waitTicks(200);
			cmd("fill 199 -54 199 201 -53 201 air");
			cmd("fill 199 -55 199 201 -55 201 deepslate");
			cmd("tp @a[name=!Dummy] 200.5 -54 200.5");
			cmd("gamemode survival @a[name=!Dummy]");
			give(0, "netherite_pickaxe[enchantments={efficiency:5,unbreaking:3}]");
			give(1, "cobblestone 64");
			sel(0);
			cmd("effect give @a[name=!Dummy] fire_resistance 600 0");
			cmd("effect give @a[name=!Dummy] resistance 600 2");
			context.runOnClient(c -> {
				try {
					var get = mm.oresim.getClass().getDeclaredMethod("seeds");
					get.setAccessible(true);
					Object seeds = get.invoke(mm.oresim);
					var type = seeds.getClass().getDeclaredMethod("type", String.class);
					type.setAccessible(true);
					type.invoke(seeds, String.valueOf(seed));
				} catch (ReflectiveOperationException e) {
					throw new RuntimeException(e);
				}
				for (var setting : mm.oresim.getSettings())
					if (setting.ID.startsWith("oresim_") && setting instanceof net.aoba.settings.types.BooleanSetting b)
						b.setValue(setting.ID.equals("oresim_diamond"));
			});
			on(mm.oresim);
			context.waitTicks(100);
			context.runOnClient(c -> mm.oresim.toggleMining());
			r("OreSim started=" + field(mm.oresim, "mining") + " baritone=" + net.aoba.module.modules.world.oresim.OreSim.class.getSimpleName() + " stone=" + block(200, -55, 205));
			for (int i = 0; i < 5; i++) {
				context.waitTicks(400);
				r("OreSim diamonds=" + have(Items.DIAMOND) + " mining=" + field(mm.oresim, "mining") + " mined=" + field(mm.oresim, "mined") + " " + at());
			}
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

	private void third() {
		var mm = m();
		test("elytratarget3", () -> {
			placeDummy(8.5, 8.5);
			cmd("item replace entity @a[name=!Dummy] armor.chest with elytra");
			give(1, "firework_rocket 16");
			tp(-10.5, 150, -10.5, -45, 0);
			on(mm.elytraTarget);
			context.waitTicks(3);
			context.getInput().holdKey(o -> o.keyJump);
			context.waitTicks(2);
			context.getInput().releaseKey(o -> o.keyJump);
			for (int i = 0; i < 24; i++) {
				context.waitTicks(1);
				r("ET " + i + " glide=" + clientBool(c -> c.player.isFallFlying()) + " target=" + context.computeOnClient(c -> String.valueOf(field(mm.elytraTarget, "target") != null))
						+ " fw=" + field(mm.elytraTarget, "currentFireworkTick") + " prev=" + field(mm.elytraTarget, "previousSlot") + " use=" + field(mm.elytraTarget, "useDelayTick")
						+ " slot=" + context.computeOnClient(c -> c.player.getInventory().getSelectedSlot()) + " rockets=" + have(Items.FIREWORK_ROCKET) + " y=" + Math.round(pos()[1]));
			}
		});
		for (boolean with : new boolean[] { false, true })
			test("fastplace3 " + with, () -> {
				give(0, "snowball 16");
				give(1, "snowball 16");
				sel(0);
				tp(0.5, 101, 0.5, -90, -30);
				if (with)
					on(mm.fastplace);
				keys(true, "use");
				context.waitTicks(12);
				keys(false, "use");
				context.waitTicks(3);
				r("FastPlace on=" + with + " snowballsThrownIn12t=" + (32 - have(Items.SNOWBALL)));
			});
		test("reversestep3", () -> {
			cmd("fill 3 96 -12 12 100 12 air");
			cmd("fill 3 90 -12 12 90 12 stone");
			for (boolean with : new boolean[] { false, true }) {
				tp(0.5, 101, 0.5, -90, 0);
				if (with)
					on(mm.reverseStep);
				keys(true, "w");
				int t = 0;
				while (t < 60 && pos()[1] > 100.9) {
					context.waitTicks(1);
					t++;
				}
				context.waitTicks(3);
				keys(false, "w");
				r("ReverseStep on=" + with + " yThreeTicksAfterLedge=" + pos()[1]);
				context.waitTicks(20);
			}
		});
		for (boolean with : new boolean[] { false, true })
			test("antihunger3 " + with, () -> {
				cmd("fill -12 100 -12 60 100 12 stone");
				cmd("effect clear @a[name=!Dummy]");
				if (with)
					on(mm.antihunger);
				on(mm.sprint);
				for (int lap = 0; lap < 15; lap++) {
					tp(-11.5, 101, 0.5, -90, 0);
					keys(true, "w", "jump");
					context.waitTicks(60);
					keys(false, "w", "jump");
				}
				r("AntiHunger on=" + with + " foodPlusSaturation=" + food());
			});
		test("focusfps3", () -> {
			java.util.function.Supplier<String> limit = () -> context.computeOnClient(c -> String.valueOf(c.getFramerateLimitTracker().getFramerateLimit()));
			java.util.function.Consumer<Boolean> focus = v -> context.runOnClient(c -> {
				for (Object o : new Object[] { c, c.getWindow() })
					for (var fld : o.getClass().getDeclaredFields()) {
						String n = fld.getName().toLowerCase();
						if (fld.getType() == boolean.class && (n.contains("active") || n.contains("focus"))) {
							try {
								fld.setAccessible(true);
								fld.setBoolean(o, v);
								log("focus field " + n);
							} catch (ReflectiveOperationException e) {
								log("focus " + e);
							}
						}
					}
			});
			focus.accept(false);
			String off = limit.get();
			on(mm.focusfps);
			focus.accept(false);
			r("FocusFPS active=" + clientBool(c -> c.isWindowActive()) + " off=" + off + " on=" + limit.get());
			focus.accept(true);
		});
		test("tooltips3", () -> {
			give(0, "shulker_box[container=[{slot:0,item:{id:\"minecraft:diamond\",count:64}},{slot:13,item:{id:\"minecraft:netherite_sword\"}}]]");
			give(1, "diamond");
			on(mm.tooltips);
			context.runOnClient(c -> c.gui.setScreen(new net.minecraft.client.gui.screens.inventory.InventoryScreen(c.player)));
			context.waitTicks(5);
			for (int hot : new int[] { 0, 1 }) {
				double[] p = context.computeOnClient(c -> {
					var screen = c.gui.screen();
					var base = net.minecraft.client.gui.screens.inventory.AbstractContainerScreen.class;
					var slot = ((net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<?>) screen).getMenu().getSlot(36 + hot);
					double g = c.getWindow().getGuiScale();
					return new double[] { ((Integer) field2(base, screen, "leftPos") + slot.x + 8) * g, ((Integer) field2(base, screen, "topPos") + slot.y + 8) * g };
				});
				context.getInput().setCursorPos(p[0], p[1]);
				context.waitTicks(5);
				shot("audit_tip" + hot);
			}
			r("Tooltips shots");
		});
	}

	private void autolog() {
		var mm = m();
		test("autolog", () -> {
			on(mm.autolog);
			cmd("damage @a[name=!Dummy,limit=1] 16 generic");
			context.waitTicks(40);
			r("AutoLog disconnected=" + clientBool(c -> c.level == null) + " screen=" + context.computeOnClient(c -> String.valueOf(c.gui.screen())) + " stillOn=" + mm.autolog.state.getValue()
					+ " serverPlayers=" + srv.computeOnServer(server -> server.getPlayerList().getPlayers().size()));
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
			third();
		}
		context.waitTicks(60);
		shot("audit_title");
		log("done");
	}
}
