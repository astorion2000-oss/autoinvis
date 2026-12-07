package com.autoinvis;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import org.lwjgl.glfw.GLFW;

/**
 * Client-side only. Watches the invisibility effect and, when it is about to
 * run out, drinks a regular (drinkable) invisibility potion from the hotbar,
 * then returns to the previously selected slot.
 * It does NOT move the player, rotate the camera or run any commands.
 */
public class AutoInvisClient implements ClientModInitializer {

	/** Drink when this many ticks (20 ticks = 1 second) or fewer remain. */
	private static final int REFILL_THRESHOLD_TICKS = 200; // 10 seconds
	/** Give up on a single drinking attempt after this many ticks. */
	private static final int DRINK_TIMEOUT_TICKS = 80;
	/** Pause after a drink before checking again. */
	private static final int COOLDOWN_TICKS = 40;
	/** How often to warn that there is no potion in the hotbar. */
	private static final int NO_POTION_WARN_TICKS = 200;

	private static KeyMapping toggleKey;

	private boolean enabled = true;
	private boolean drinking = false;
	private int drinkTicks = 0;
	private int cooldown = 0;
	private int warnCooldown = 0;
	private int previousSlot = -1;

	@Override
	public void onInitializeClient() {
		toggleKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
				"key.autoinvis.toggle",
				InputConstants.Type.KEYSYM,
				GLFW.GLFW_KEY_K,
				KeyMapping.Category.MISC
		));
		ClientTickEvents.END_CLIENT_TICK.register(this::onTick);
	}

	private void onTick(Minecraft mc) {
		LocalPlayer player = mc.player;
		if (player == null || mc.gameMode == null) {
			resetState();
			return;
		}

		while (toggleKey.consumeClick()) {
			enabled = !enabled;
			player.displayClientMessage(
					Component.literal("AutoInvis: " + (enabled ? "ВКЛ" : "ВЫКЛ")), true);
			if (!enabled) {
				finishDrinking(mc, player);
			}
		}

		if (!enabled) {
			return;
		}

		// Any open screen (inventory, chat, menu): do not interfere.
		if (mc.screen != null) {
			if (drinking) {
				finishDrinking(mc, player);
			}
			return;
		}

		if (drinking) {
			drinkTicks++;
			if (player.isUsingItem() && drinkTicks < DRINK_TIMEOUT_TICKS) {
				mc.options.keyUse.setDown(true); // keep "right click" held until the drink finishes
				return;
			}
			if (!player.isUsingItem() && drinkTicks <= 2) {
				return; // the use may not have registered yet
			}
			finishDrinking(mc, player);
			return;
		}

		if (cooldown > 0) {
			cooldown--;
			return;
		}
		if (warnCooldown > 0) {
			warnCooldown--;
		}

		// The player is busy with something else (eating, blocking, etc.)
		if (player.isUsingItem()) {
			return;
		}

		MobEffectInstance effect = player.getEffect(MobEffects.INVISIBILITY);
		if (effect != null && (effect.isInfiniteDuration() || effect.getDuration() > REFILL_THRESHOLD_TICKS)) {
			return;
		}

		Inventory inventory = player.getInventory();
		int slot = findInvisibilityPotionSlot(inventory);
		if (slot < 0) {
			if (warnCooldown == 0) {
				player.displayClientMessage(
						Component.literal("AutoInvis: нет зелья невидимости в хотбаре"), true);
				warnCooldown = NO_POTION_WARN_TICKS;
			}
			return;
		}

		previousSlot = inventory.getSelectedSlot();
		inventory.setSelectedSlot(slot);
		mc.gameMode.useItem(player, InteractionHand.MAIN_HAND);
		mc.options.keyUse.setDown(true);
		drinking = true;
		drinkTicks = 0;
	}

	private void finishDrinking(Minecraft mc, LocalPlayer player) {
		mc.options.keyUse.setDown(false);
		if (previousSlot >= 0 && previousSlot <= 8) {
			player.getInventory().setSelectedSlot(previousSlot);
		}
		previousSlot = -1;
		drinking = false;
		drinkTicks = 0;
		cooldown = COOLDOWN_TICKS;
	}

	private void resetState() {
		drinking = false;
		drinkTicks = 0;
		previousSlot = -1;
		cooldown = 0;
	}

	private static int findInvisibilityPotionSlot(Inventory inventory) {
		for (int i = 0; i < 9; i++) {
			if (isInvisibilityPotion(inventory.getItem(i))) {
				return i;
			}
		}
		return -1;
	}

	/** Only regular drinkable potions (not splash or lingering). */
	private static boolean isInvisibilityPotion(ItemStack stack) {
		if (stack.isEmpty() || !stack.is(Items.POTION)) {
			return false;
		}
		PotionContents contents = stack.get(DataComponents.POTION_CONTENTS);
		if (contents == null) {
			return false;
		}
		for (MobEffectInstance e : contents.getAllEffects()) {
			if (e.getEffect().value() == MobEffects.INVISIBILITY.value()) {
				return true;
			}
		}
		return false;
	}
}
