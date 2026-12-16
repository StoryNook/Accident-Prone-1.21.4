package com.storynook.menus;

import org.bukkit.Material;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

/**
 * Slot layout helpers for the "Nanny Supplies" menu.
 *
 * <p>The menu is a 54 slot inventory: slots 0-4 are the tab header, slots 9, 11, 13, 15 and 17
 * are the mode/threshold buttons, slots 5-8, 10, 12, 14 and 16 are empty decoration slots,
 * slots 18-35 mirror the Nanny's 18 personal supply slots, slots 36-44 are a divider and
 * slots 45-53 show her work bag (every click there acts on her real bag at once).
 * The player's own inventory starts at raw slot 54.</p>
 *
 * <p>Anything that ends up in the decoration slots is silently thrown away when the menu closes,
 * so vanilla item movement (shift-click, drag, double-click collect) has to be redirected into
 * the supply slots instead. {@link #moveInto(Inventory, ItemStack)} does that redirect.</p>
 */
public final class SupplySlots {

    /** First raw slot that belongs to the Nanny's personal supplies. */
    public static final int FIRST = 18;
    /** Last raw slot that belongs to the Nanny's personal supplies. */
    public static final int LAST = 35;
    /** First raw slot of the divider row above the work bag. */
    public static final int DIVIDER_FIRST = 36;
    /** First raw slot of the work bag row. */
    public static final int BAG_FIRST = 45;
    /** Last raw slot of the work bag row. */
    public static final int BAG_LAST = 53;
    /** Number of slots in the whole menu (the player's inventory starts at this raw slot). */
    public static final int SIZE = 54;

    private SupplySlots() {
    }

    /** True when the raw slot is one of the Nanny's personal supply slots (18-35). */
    public static boolean isSupplySlot(int rawSlot) {
        return rawSlot >= FIRST && rawSlot <= LAST;
    }

    /**
     * True when the raw slot is menu chrome that no item may be placed in: tabs, buttons,
     * decoration (0-17), the divider and the work bag row (36-53).
     */
    public static boolean isMenuSlot(int rawSlot) {
        return (rawSlot >= 0 && rawSlot < FIRST) || (rawSlot >= DIVIDER_FIRST && rawSlot <= BAG_LAST);
    }

    /** True when the raw slot is one of the nine work bag slots (45-53). */
    public static boolean isBagSlot(int rawSlot) {
        return rawSlot >= BAG_FIRST && rawSlot <= BAG_LAST;
    }

    /** True when the raw slot is in the divider row (36-44). */
    public static boolean isDividerSlot(int rawSlot) {
        return rawSlot >= DIVIDER_FIRST && rawSlot < BAG_FIRST;
    }

    /** True when the raw slot belongs to the player's own inventory (54 and up). */
    public static boolean isPlayerSlot(int rawSlot) {
        return rawSlot >= SIZE;
    }

    private static boolean isEmpty(ItemStack item) {
        return item == null || item.getType() == Material.AIR;
    }

    /**
     * Moves as much of {@code stack} as fits into the supply slots (FIRST..LAST) of {@code top}.
     * Existing similar stacks are topped up first, then empty slots are used.
     *
     * @param top   the top (menu) inventory
     * @param stack the stack to move; it is never modified
     * @return the amount that did not fit (0 when everything moved)
     */
    public static int moveInto(Inventory top, ItemStack stack) {
        if (top == null || stack == null || isEmpty(stack)) {
            return stack == null ? 0 : stack.getAmount();
        }

        int max = stack.getType().getMaxStackSize();
        int remaining = stack.getAmount();

        // 1) merge into existing similar stacks
        for (int slot = FIRST; slot <= LAST && remaining > 0; slot++) {
            ItemStack existing = top.getItem(slot);
            if (isEmpty(existing) || !existing.isSimilar(stack)) continue;
            int room = max - existing.getAmount();
            if (room <= 0) continue;
            int moved = Math.min(room, remaining);
            existing.setAmount(existing.getAmount() + moved);
            top.setItem(slot, existing);
            remaining -= moved;
        }

        // 2) spill into empty slots
        for (int slot = FIRST; slot <= LAST && remaining > 0; slot++) {
            if (!isEmpty(top.getItem(slot))) continue;
            int moved = Math.min(max, remaining);
            ItemStack placed = stack.clone();
            placed.setAmount(moved);
            top.setItem(slot, placed);
            remaining -= moved;
        }

        return remaining;
    }
}