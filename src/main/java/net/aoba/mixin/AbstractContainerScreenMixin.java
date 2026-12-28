package net.aoba.mixin;



import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import net.aoba.Aoba;
import net.aoba.module.modules.render.Tooltips;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.MenuAccess;
import net.minecraft.client.renderer.MapRenderer;
import net.minecraft.client.renderer.state.MapRenderState;
import net.minecraft.core.NonNullList;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.MapItem;
import net.minecraft.world.level.block.ShulkerBoxBlock;
import net.minecraft.world.level.saveddata.maps.MapId;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;

@Mixin(value = { AbstractContainerScreen.class })
public abstract class AbstractContainerScreenMixin<T extends AbstractContainerMenu> extends Screen implements MenuAccess<T> {
	@Unique
	private final MapRenderState mapRenderState = new MapRenderState();

	protected AbstractContainerScreenMixin(Component title) {
		super(title);
	}

	@Shadow
	@Nullable
	protected Slot hoveredSlot;
	@Shadow
	protected int leftPos;
	@Shadow
	protected int topPos;

	@Unique
	private boolean hasItems(ItemStack itemStack) {
		var contents = itemStack.get(DataComponents.CONTAINER);
		return contents != null && contents.itemCopies().findAny().isPresent();
	}

	@Inject(method = "extractRenderState", at = @At("TAIL"))
	private void onRender(GuiGraphicsExtractor context, int mouseX, int mouseY, float delta, CallbackInfo ci) {
		Tooltips tooltips = Aoba.getInstance().moduleManager.tooltips;

		if (tooltips.state.getValue() && hoveredSlot != null && !hoveredSlot.getItem().isEmpty()
				&& minecraft.player.inventoryMenu.getCarried().isEmpty()) {
			if (tooltips.getStorage() && hasItems(hoveredSlot.getItem())) {
				drawContents(context, hoveredSlot.getItem(), mouseX, mouseY);
			} else if (hoveredSlot.getItem().getItem() == Items.FILLED_MAP && tooltips.getMap()) {
				drawMapPreview(context, hoveredSlot.getItem(), mouseX, mouseY);
			}
		}
	}

	/** The 9x3 contents of a shulker box (or any item carrying a container) next to the cursor. */
	@Unique
	private void drawContents(GuiGraphicsExtractor context, ItemStack stack, int mouseX, int mouseY) {
		NonNullList<ItemStack> items = NonNullList.withSize(27, ItemStack.EMPTY);
		stack.get(DataComponents.CONTAINER).copyInto(items);

		int panelWidth = 9 * 18 + 8;
		int panelHeight = 3 * 18 + 20;
		int x = Math.max(2, Math.min(mouseX + 10, width - panelWidth - 2));
		int y = Math.max(2, Math.min(mouseY - 12, height - panelHeight - 2));

		int border = 0xFFC1121F;
		if (stack.getItem() instanceof BlockItem bi && bi.getBlock() instanceof ShulkerBoxBlock box && box.getColor() != null)
			border = 0xFF000000 | box.getColor().getTextureDiffuseColor();

		context.nextStratum(); // above the slots and their items
		context.fill(x - 1, y - 1, x + panelWidth + 1, y + panelHeight + 1, border);
		context.fill(x, y, x + panelWidth, y + panelHeight, 0xF0120508);
		context.text(font, stack.getHoverName(), x + 5, y + 5, 0xFFF4E9DC);
		for (int i = 0; i < items.size(); i++) {
			int slotX = x + 4 + i % 9 * 18;
			int slotY = y + 17 + i / 9 * 18;
			context.fill(slotX, slotY, slotX + 17, slotY + 17, 0x40F4E9DC);
			ItemStack item = items.get(i);
			if (!item.isEmpty()) {
				context.item(item, slotX, slotY);
				context.itemDecorations(font, item, slotX, slotY);
			}
		}
	}

	private void drawMapPreview(GuiGraphicsExtractor context, ItemStack stack, int x, int y) {
		int y1 = y - 12;
		int x1 = x + 8;
		context.nextStratum();

		MapItemSavedData mapState = MapItem.getSavedData(stack, minecraft.level);

		if (mapState != null) {
			mapState.getHoldingPlayer(minecraft.player);

			x1 += 8;
			y1 += 8;
			double scale = (double) (100 - 16) / 128.0D;

			MapId mapId = stack.get(DataComponents.MAP_ID);
			if (mapId != null) {
				context.pose().pushMatrix();
				context.pose().translate(x1, y1);
				context.pose().scale((float) scale, (float) scale);

				MapRenderer mapRenderer = minecraft.getMapRenderer();
				mapRenderer.extractRenderState(mapId, mapState, mapRenderState);
				context.map(mapRenderState);
				context.pose().popMatrix();
			}
		}
	}

	@Inject(method = "extractTooltip", at = @At("HEAD"), cancellable = true)
	private void onDrawMouseoverTooltip(GuiGraphicsExtractor context, int x, int y, CallbackInfo ci) {
		Tooltips tooltips = Aoba.getInstance().moduleManager.tooltips;

		if (hoveredSlot != null && !hoveredSlot.getItem().isEmpty()
				&& minecraft.player.inventoryMenu.getCarried().isEmpty()) {
			if (hoveredSlot.getItem().getItem() == Items.FILLED_MAP && tooltips.state.getValue() && tooltips.getMap())
				ci.cancel();
			else if (tooltips.state.getValue() && tooltips.getStorage() && hasItems(hoveredSlot.getItem()))
				ci.cancel();
		}
	}
}