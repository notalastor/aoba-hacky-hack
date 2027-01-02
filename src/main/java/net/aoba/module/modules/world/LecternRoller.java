package net.aoba.module.modules.world;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import com.mojang.blaze3d.platform.InputConstants;

import net.aoba.Aoba;
import net.aoba.event.events.KeyDownEvent;
import net.aoba.event.events.TickEvent;
import net.aoba.event.listeners.KeyDownListener;
import net.aoba.event.listeners.TickListener;
import net.aoba.gui.screens.AobaClickScreen;
import net.aoba.gui.screens.ModulePanel;
import net.aoba.module.Category;
import net.aoba.module.Module;
import net.aoba.module.modules.world.lectern.Config;
import net.aoba.module.modules.world.lectern.RerollMacro;
import net.aoba.module.modules.world.lectern.ModelLoader;
import net.aoba.module.modules.world.lectern.core.TradeModel;
import net.aoba.settings.types.KeybindSetting;
import net.aoba.utils.input.Keybind;
import net.minecraft.core.registries.Registries;

/**
 * Rerolls a librarian's trades until the wanted enchanted book appears, then buys it.
 * The macro itself is the Lectern Roller mod (MIT, see THIRD_PARTY_LecternRoller_LICENSE).
 */
public class LecternRoller extends Module implements KeyDownListener, TickListener, ModulePanel {
	private record Book(String id, String name, int maxLevel) {
	}

	private static final int BOOK_ROWS = 6;
	private final List<Book> books = new ArrayList<>();
	private Object booksLevel;
	private String bookSearch = "";

	private final KeybindSetting startKey = KeybindSetting.builder().id("lectern_start").displayName("Start / Stop Key")
			.defaultValue(Keybind.from(InputConstants.KEY_R)).build();
	private final KeybindSetting bookKey = KeybindSetting.builder().id("lectern_book").displayName("Choose Book Key")
			.defaultValue(Keybind.from(InputConstants.KEY_K)).build();

	private Config config;
	private RerollMacro macro;

	public LecternRoller() {
		super("LecternRoller");
		setCategory(Category.of("World"));
		setDescription("Rerolls a librarian until one of your books shows up, buys it and crosses it off.");
		addSetting(startKey);
		addSetting(bookKey);
	}

	private RerollMacro macro() {
		if (macro == null)
			macro = new RerollMacro(config(), () -> name(startKey), () -> name(bookKey));
		return macro;
	}

	private Config config() {
		if (config == null)
			config = Config.load();
		return config;
	}

	private static String name(KeybindSetting key) {
		return key.getValue().getKey().getDisplayName().getString();
	}

	/** The books a librarian can offer in this world (from its trade data), or all if that's unknown. */
	private void loadBooks() {
		if (MC.level == null || booksLevel == MC.level)
			return;
		booksLevel = MC.level;
		books.clear();
		Set<String> allowed = new HashSet<>();
		var loaded = ModelLoader.librarianNovice();
		if (loaded.model() != null)
			for (TradeModel.Trade trade : loaded.model().pool())
				if (trade.enchant() != null)
					for (TradeModel.Option option : trade.enchant().options())
						allowed.add(option.id());
		MC.level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).listElements().forEach(ref -> {
			String id = ref.key().identifier().toString();
			if (allowed.isEmpty() || allowed.contains(id))
				books.add(new Book(id, ref.value().description().getString(), ref.value().getMaxLevel()));
		});
		books.sort(Comparator.comparing(Book::name));
	}

	@Override
	public void buildPanel(Ui ui) {
		loadBooks();
		Config cfg = config();
		List<String> picked = cfg.wanted();
		List<Book> chosen = books.stream().filter(book -> picked.contains(book.id())).toList();
		ui.note(chosen.isEmpty() ? "Pick the books you want."
				: "Wanted (" + chosen.size() + "): " + String.join(", ", chosen.stream().map(Book::name).toList()));
		ui.field("search", "Search books", bookSearch, value -> bookSearch = value);
		String query = bookSearch.trim().toLowerCase(Locale.ROOT);
		// Picked books first, so they are always in view to be taken off.
		List<Book> found = books.stream().filter(book -> book.name().toLowerCase(Locale.ROOT).contains(query))
				.sorted(Comparator.comparing((Book book) -> !picked.contains(book.id()))).toList();
		int rows = query.isEmpty() ? Math.max(BOOK_ROWS, chosen.size()) : BOOK_ROWS;
		for (Book book : found.subList(0, Math.min(rows, found.size())))
			ui.choice(book.id(), book.name(), picked.contains(book.id()), () -> {
				if (!picked.remove(book.id()))
					picked.add(book.id());
				cfg.save();
			});
		if (found.size() > rows)
			ui.note((found.size() - rows) + " more. Type to narrow the list.");
		if (!picked.isEmpty())
			ui.button("clear", "Clear the list", () -> {
				picked.clear();
				cfg.save();
			});
		int maxLevel = chosen.stream().mapToInt(Book::maxLevel).max().orElse(5);
		if (maxLevel > 1)
			ui.slider("level", "Minimum level", 1, maxLevel, 1, Math.min(cfg.minLevel, maxLevel), value -> {
				cfg.minLevel = value.intValue();
				cfg.save();
			});
		ui.slider("minprice", "Minimum price", 1, TradeModel.MAX_PRICE, 1, cfg.minPrice, value -> {
			cfg.minPrice = value.intValue();
			cfg.maxPrice = Math.max(cfg.maxPrice, cfg.minPrice);
			cfg.save();
		});
		ui.slider("maxprice", "Maximum price", 1, TradeModel.MAX_PRICE, 1, cfg.maxPrice, value -> {
			cfg.maxPrice = value.intValue();
			cfg.minPrice = Math.min(cfg.minPrice, cfg.maxPrice);
			cfg.save();
		});
		if (MC.getSingleplayerServer() == null)
			ui.field("seed", "World seed of this server", cfg.worldSeed == null ? "" : cfg.worldSeed, value -> {
				cfg.worldSeed = value.trim();
				cfg.save();
			});
		ui.button("start", "Start / stop rolling", () -> {
			if (!state.getValue())
				state.setValue(true);
			ui.closeMenu();
			macro().toggle(MC);
		});
		ui.note("Look at the librarian, then start.");
	}

	@Override
	public void onEnable() {
		Aoba.getInstance().eventManager.AddListener(KeyDownListener.class, this);
		Aoba.getInstance().eventManager.AddListener(TickListener.class, this);
	}

	@Override
	public void onDisable() {
		Aoba.getInstance().eventManager.RemoveListener(KeyDownListener.class, this);
		Aoba.getInstance().eventManager.RemoveListener(TickListener.class, this);
		if (macro != null)
			macro.cancel(MC);
	}

	@Override
	public void onToggle() {
	}

	@Override
	public void onKeyDown(KeyDownEvent event) {
		if (MC.player == null || MC.gui.screen() != null)
			return;
		if (event.GetKey() == startKey.getValue().getKeyCode())
			macro().toggle(MC);
		else if (event.GetKey() == bookKey.getValue().getKeyCode())
			MC.gui.setScreen(AobaClickScreen.openAt(this));
	}

	@Override
	public void onTick(TickEvent.Pre event) {
	}

	@Override
	public void onTick(TickEvent.Post event) {
		if (macro != null)
			macro.tick(MC);
	}
}
