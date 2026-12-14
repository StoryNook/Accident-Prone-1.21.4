package com.storynook.menus;

import org.bukkit.Material;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

/**
 * Slot layout helpers for the "Nanny Supplies" menu.
 *
 * <p>The menu is a 36 slot inventory: slots 0-4 are the tab header, slots 9, 11, 13, 15 and 17
 * are the mode/threshold buttons, slots 5-8, 10, 12, 14 and 16 are empty decoration slots and
 * slots 18-35 mirror the Nanny's 18 personal supply slots.</p>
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

    private SupplySlots() {
    }

    /** True when the raw slot is one of the Nanny's personal supply slots (18-35). */
    public static boolean isSupplySlot(int rawSlot) {
        return rawSlot >= FIRST && rawSlot <= LAST;
    }

    /** True when the raw slot is part of the menu chrome (tabs, buttons, decoration) — 0-17. */
    public static boolean isMenuSlot(int rawSlot) {
        return rawSlot >= 0 && rawSlot < FIRST;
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