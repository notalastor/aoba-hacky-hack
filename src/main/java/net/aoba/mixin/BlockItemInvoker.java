package net.aoba.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.state.BlockState;

@Mixin(BlockItem.class)
public interface BlockItemInvoker {
	/** What this item would really place, wall variants included. */
	@Invoker("getPlacementState")
	BlockState aoba$getPlacementState(BlockPlaceContext context);
}
