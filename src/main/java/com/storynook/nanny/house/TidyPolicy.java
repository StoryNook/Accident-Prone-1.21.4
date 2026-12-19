package com.storynook.nanny.house;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;

/**
 * Where a thing in her work bag belongs: with the same thing if a chest already
 * holds it, otherwise with the same KIND of thing, otherwise in the nearest chest
 * with room.
 *
 * <p>Pure Java (no Bukkit) so it is unit-testable; the task that uses it lives in
 * {@code com.storynook.nanny.tasks.HouseWorkTask}.
 */
public final class TidyPolicy {

    /** The kinds of thing she puts away, in the order she thinks about them. */
    public enum Kind { FOOD, DIAPER_SUPPLIES, FARM, BUILDING, TOOLS, OTHER }

    private TidyPolicy() {
    }

    /**
     * The kind of thing an item key names. Item keys may carry a suffix
     * ({@code WHEAT|x}, {@code SLIME_BALL#626009}); everything from the first
     * {@code |}, {@code #} or {@code @} is dropped before the name is looked at.
     * Null or blank is {@link Kind#OTHER}.
     */
    public static Kind kindOf(String itemKey) {
        String name = bare(itemKey);
        if (name == null) return Kind.OTHER;

        // Diaper supplies first: WHITE_WOOL is a diaper, not a building block.
        if (name.equals("WHITE_WOOL") || name.equals("PAPER") || name.equals("SUGAR_CANE")
                || name.equals("SLIME_BALL") || name.equals("HONEY_BOTTLE")
                || name.equals("GLASS_BOTTLE") || name.equals("SHEARS")
                || name.contains("DIAPER") || name.contains("STUFFER") || name.contains("TAPE")) {
            return Kind.DIAPER_SUPPLIES;
        }
        if (name.equals("BREAD") || name.equals("WHEAT") || name.equals("SWEET_BERRIES") || name.equals("CARROT")
                || name.equals("POTATO") || name.equals("BAKED_POTATO") || name.equals("BEETROOT")
                || name.equals("APPLE") || name.equals("MELON_SLICE") || name.equals("POTION")
                || name.equals("MILK_BUCKET") || name.equals("COOKIE") || name.equals("PUMPKIN_PIE")
                || name.equals("CAKE") || name.equals("EGG") || name.equals("SUGAR")
                || name.equals("HONEYCOMB") || name.equals("BEEF") || name.equals("PORKCHOP")
                || name.equals("CHICKEN") || name.equals("MUTTON") || name.equals("RABBIT")
                || name.equals("COD") || name.equals("SALMON")
                || name.startsWith("COOKED_") || name.endsWith("_STEW") || name.endsWith("_SOUP")) {
            return Kind.FOOD;
        }
        if (name.endsWith("_SEEDS") || name.endsWith("_SAPLING")
                || name.equals("BONE_MEAL") || name.equals("PUMPKIN") || name.equals("MELON")
                || name.equals("COCOA_BEANS") || name.equals("NETHER_WART") || name.equals("BAMBOO")
                || name.equals("CACTUS") || name.equals("KELP")
                || (name.endsWith("_WOOL") && !name.equals("WHITE_WOOL"))) {
            return Kind.FARM;
        }
        if (name.endsWith("_PICKAXE") || name.endsWith("_AXE") || name.endsWith("_SHOVEL")
                || name.endsWith("_HOE") || name.endsWith("_SWORD")
                || name.equals("TORCH") || name.equals("BUCKET") || name.equals("WATER_BUCKET")
                || name.equals("FLINT_AND_STEEL") || name.equals("FISHING_ROD")
                || name.equals("LEAD") || name.equals("CLOCK") || name.equals("COMPASS")) {
            return Kind.TOOLS;
        }
        if (name.endsWith("_PLANKS") || name.endsWith("_LOG") || name.endsWith("_WOOD")
                || name.endsWith("_SLAB") || name.endsWith("_STAIRS") || name.endsWith("_FENCE")
                || name.endsWith("_FENCE_GATE") || name.endsWith("_DOOR") || name.endsWith("_TRAPDOOR")
                || name.endsWith("_GLASS") || name.endsWith("_BRICKS")
                || name.equals("COBBLESTONE") || name.equals("STONE") || name.equals("DIRT")
                || name.equals("SAND") || name.equals("GRAVEL") || name.equals("GLASS")
                || name.equals("DEEPSLATE") || name.equals("COBBLED_DEEPSLATE")
                || name.equals("CLAY") || name.equals("BRICKS")) {
            return Kind.BUILDING;
        }
        return Kind.OTHER;
    }

    /** The upper-cased name of a key, with any {@code |}, {@code #} or {@code @} suffix gone. */
    private static String bare(String itemKey) {
        if (itemKey == null) return null;
        String name = itemKey;
        int cut = name.length();
        for (char c : new char[] {'|', '#', '@'}) {
            int at = name.indexOf(c);
            if (at >= 0 && at < cut) cut = at;
        }
        name = name.substring(0, cut).trim();
        if (name.isEmpty()) return null;
        return name.toUpperCase(Locale.ROOT);
    }

    /**
     * One chest she may put things in. {@code contents} is what she remembers in
     * it (item key -&gt; count, plus {@code @free} for the empty slots); it may be
     * null when she has not looked inside yet, which is treated as empty.
     */
    public record Chest(int x, int y, int z, double distanceSquared, int freeSlots,
                        Map<String, Integer> contents) {

        /** How many of {@code itemKey} this chest holds; 0 when unknown. */
        public int countOf(String itemKey) {
            if (contents == null || itemKey == null) return 0;
            Integer n = contents.get(itemKey);
            return n == null ? 0 : n;
        }

        /** How many items of the same kind as {@code itemKey} this chest holds. */
        public int countOfKind(Kind kind) {
            if (contents == null) return 0;
            int total = 0;
            for (Map.Entry<String, Integer> e : contents.entrySet()) {
                String key = e.getKey();
                if (key == null || key.startsWith("@")) continue;
                if (e.getValue() == null) continue;
                if (kindOf(key) == kind) total += e.getValue();
            }
            return total;
        }
    }

    /**
     * The index in {@code chests} of the chest this item belongs in, or -1 when
     * there is none: a chest qualifies when it has free slots or already holds
     * this exact item. Same item beats same kind beats nearest.
     */
    public static int choose(String itemKey, List<Chest> chests) {
        if (chests == null || chests.isEmpty()) return -1;
        Kind kind = kindOf(itemKey);

        int sameItem = -1;
        int sameItemCount = 0;
        double sameItemDist = Double.MAX_VALUE;
        int sameKind = -1;
        int sameKindCount = 0;
        double sameKindDist = Double.MAX_VALUE;
        int nearestRoom = -1;
        double nearestRoomDist = Double.MAX_VALUE;

        for (int i = 0; i < chests.size(); i++) {
            Chest chest = chests.get(i);
            if (chest == null) continue;
            int held = chest.countOf(itemKey);
            int free = chest.freeSlots;
            if (held <= 0 && free <= 0) continue; // no room and nothing of this kind here

            // a. a chest that already holds this exact item: the one with the most.
            if (held > 0 && better(held, chest.distanceSquared(), sameItemCount, sameItemDist)) {
                sameItem = i;
                sameItemCount = held;
                sameItemDist = chest.distanceSquared();
                continue;
            }
            // b. a chest with room that holds things of the same kind.
            if (free > 0) {
                int ofKind = chest.countOfKind(kind);
                if (ofKind > 0 && better(ofKind, chest.distanceSquared(), sameKindCount, sameKindDist)) {
                    sameKind = i;
                    sameKindCount = ofKind;
                    sameKindDist = chest.distanceSquared();
                }
                // c. otherwise the nearest chest with room.
                if (chest.distanceSquared() < nearestRoomDist) {
                    nearestRoomDist = chest.distanceSquared();
                    nearestRoom = i;
                }
            }
        }
        if (sameItem >= 0) return sameItem;
        if (sameKind >= 0) return sameKind;
        return nearestRoom;
    }

    /** True when {@code count} beats what is held so far, ties going to the nearer chest. */
    private static boolean better(int count, double dist, int bestCount, double bestDist) {
        if (bestCount < 0) return true;
        if (count != bestCount) return count > bestCount;
        return dist < bestDist;
    }

    /**
     * One tidy move: take the item {@code itemKey} out of the chest at index
     * {@code from} and put it in the chest at index {@code to} of the same list.
     */
    public record Move(int from, int to, String itemKey) {}

    /**
     * The kind with the most items in this chest, ignoring keys that start with
     * {@code @} and items of kind {@link Kind#OTHER}; null when the chest is
     * null, holds nothing, or holds nothing but {@code @} keys and OTHER items.
     * Ties go to the kind that comes first in {@link Kind} order.
     */
    public static Kind mainKind(Chest chest) {
        if (chest == null || chest.contents() == null || chest.contents().isEmpty()) return null;
        Map<Kind, Integer> totals = new EnumMap<>(Kind.class);
        for (Map.Entry<String, Integer> e : chest.contents().entrySet()) {
            String key = e.getKey();
            if (key == null || key.startsWith("@")) continue;
            if (e.getValue() == null) continue;
            Kind kind = kindOf(key);
            if (kind == Kind.OTHER) continue;
            totals.merge(kind, e.getValue(), Integer::sum);
        }
        Kind best = null;
        int bestCount = 0;
        for (Kind kind : Kind.values()) {
            Integer n = totals.get(kind);
            if (n != null && n > bestCount) {
                best = kind;
                bestCount = n;
            }
        }
        return best;
    }

    /**
     * Why she is, or is not, tidying the chests right now. Only a change of this is ever
     * written to the log (never every tick), so the owner can see in one line what holds her back.
     */
    public enum Why {
        TIDYING("tidying the chests", false),
        LOOKING_FIRST("looking into the chests she has not seen yet", false),
        SWITCHED_OFF("Tidy Chests is switched off", true),
        FOLLOWING("she is following her little away from home", true),
        NOT_AT_HOME("she is not in her home world", true),
        NOT_SCANNED("she has not looked over her home yet", true),
        NO_CHEST_USE("her chest setting does not let her use chests", true),
        BUILDING("she is busy with a building plan", true),
        BAG_FULL("her work bag is full", true),
        FEW_CHESTS("she knows fewer than two chests she may use", true),
        NOT_LOOKED_IN("she has not looked into two chests yet", true),
        ALL_TIDY("everything is already where it belongs", true);

        private final String text;
        private final boolean blocked;

        Why(String text, boolean blocked) {
            this.text = text;
            this.blocked = blocked;
        }

        /** Plain words for the log line. */
        public String text() {
            return text;
        }

        /** True when this is a reason for NOT tidying (false for "is tidying" and "looking first"). */
        public boolean isBlocked() {
            return blocked;
        }
    }

    /**
     * The first thing that stops her tidying, in the order she checks it; null when none does.
     * (Following, home and the home scan are checked earlier, where they are known.)
     */
    public static Why blocker(boolean switchedOff, boolean noChestUse, boolean building, boolean bagFull) {
        if (switchedOff) return Why.SWITCHED_OFF;
        if (noChestUse) return Why.NO_CHEST_USE;
        if (building) return Why.BUILDING;
        if (bagFull) return Why.BAG_FULL;
        return null;
    }

    /** Why {@link #nextMove} found nothing to do for this list of chests. */
    public static Why whyNoMove(List<Chest> chests) {
        if (chests == null || chests.size() < 2) return Why.FEW_CHESTS;
        int looked = 0;
        for (Chest c : chests) {
            if (c != null && c.contents() != null && !c.contents().isEmpty()) looked++;
        }
        return looked < 2 ? Why.NOT_LOOKED_IN : Why.ALL_TIDY;
    }

    /**
     * Both halves of a double chest are found as separate chests, and each half opens the whole
     * double chest, so she remembers the same contents for both. Left as two, every item in it looks
     * "split over two chests" and she would shuffle it from one half to the other for ever, never
     * reaching a real tidy move. This keeps one of two touching chests (same height, side by side)
     * that she remembers with exactly the same contents, so a double chest counts once.
     */
    public static List<Chest> mergeDoubleChests(List<Chest> chests) {
        List<Chest> out = new ArrayList<>();
        if (chests == null) return out;
        for (Chest c : chests) {
            if (c == null) continue;
            boolean twin = false;
            if (c.contents() != null && !c.contents().isEmpty()) {
                for (Chest k : out) {
                    if (k.y() == c.y() && Math.abs(k.x() - c.x()) + Math.abs(k.z() - c.z()) == 1
                            && c.contents().equals(k.contents())) {
                        twin = true;
                        break;
                    }
                }
            }
            if (!twin) out.add(c);
        }
        return out;
    }

    /**
     * The one move to make now, or null when everything is tidy (also for a null
     * list or fewer than two chests). Keys are looked at in sorted order, so the
     * same input always gives the same answer.
     *
     * <p>Rule 1: an item split over two or more chests goes to the chest that
     * holds the most of it (ties: the lowest index), taken from the first other
     * chest that holds it, when that chest has room. Rule 2 (only when Rule 1
     * found nothing): an item held by exactly one chest whose main kind is not
     * its own kind moves to the chest of its own kind with the most of that kind.
     */
    public static Move nextMove(List<Chest> chests) {
        if (chests == null || chests.size() < 2) return null;
        List<Chest> live = new ArrayList<>();
        for (Chest c : chests) {
            if (c != null && c.contents() != null && !c.contents().isEmpty()) live.add(c);
        }
        if (live.size() < 2) return null;

        TreeSet<String> keys = new TreeSet<>();
        for (Chest c : live) {
            for (String key : c.contents().keySet()) {
                if (key != null && !key.startsWith("@")) keys.add(key);
            }
        }

        // Rule 1: an item split over chests.
        for (String key : keys) {
            int home = -1;
            int most = 0;
            int holders = 0;
            for (int i = 0; i < live.size(); i++) {
                int held = live.get(i).countOf(key);
                if (held <= 0) continue;
                holders++;
                if (held > most) {
                    most = held;
                    home = i;
                }
            }
            if (holders < 2) continue;
            for (int i = 0; i < live.size(); i++) {
                if (i == home) continue;
                if (live.get(i).countOf(key) <= 0) continue;
                if (live.get(home).freeSlots > 0) return new Move(i, home, key);
                break; // the first other chest holding it; its home is full
            }
        }

        // Rule 2: an item among the wrong kind.
        for (String key : keys) {
            Kind k = kindOf(key);
            if (k == Kind.OTHER) continue;
            int holder = -1;
            int holders = 0;
            for (int i = 0; i < live.size(); i++) {
                if (live.get(i).countOf(key) > 0) {
                    holders++;
                    holder = i;
                }
            }
            if (holders != 1) continue;
            Chest c = live.get(holder);
            Kind main = mainKind(c);
            if (main == null || main == k) continue;
            int dest = -1;
            int most = 0;
            for (int i = 0; i < live.size(); i++) {
                if (i == holder) continue;
                Chest d = live.get(i);
                if (d.freeSlots <= 0) continue;
                if (mainKind(d) != k) continue;
                int ofKind = d.countOfKind(k);
                if (ofKind > most) {
                    most = ofKind;
                    dest = i;
                }
            }
            if (dest >= 0) return new Move(holder, dest, key);
        }
        return null;
    }
}
