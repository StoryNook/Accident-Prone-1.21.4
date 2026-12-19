package com.storynook.nanny.house;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Where a thing belongs, the way a tidy player sorts a storage room: similar things together
 * (all the wood things, all the stone, farm produce with seeds, mob drops, tools and armour,
 * redstone, diaper supplies, the plugin's own items), the same item in as few chests as possible,
 * and a stable arrangement that she reaches and then leaves alone.
 *
 * <p>Pure Java (no Bukkit) so it is unit-testable; the task that uses it lives in
 * {@code com.storynook.nanny.tasks.HouseWorkTask}.
 *
 * <h2>The rules</h2>
 * <ul>
 *   <li>Every item key has one {@link Group}, worked out from the material name
 *       ({@link #groupOf}); a key with a custom model data tag ({@code NAME#id}) is one of the
 *       plugin's own items and is a {@link Group#CUSTOM} item, unless it is a diaper supply.</li>
 *   <li>Every chest she has looked into has a <em>home group</em>: the group that takes the most
 *       slots in it right now ({@link #homeGroup}). The owner's arrangement is therefore respected:
 *       a chest that is mostly food is the food chest.</li>
 *   <li>An item of another group than the home group of the chest it sits in is "misplaced". It is
 *       moved to the chest of its own group when one has room, otherwise to an empty chest;
 *       with neither it stays where it is.</li>
 *   <li>An item split over several chests is gathered into the chest holding most of it, and
 *       a small chest of a group is drained into a fuller chest of the same group (so a group
 *       ends in as few chests as it needs), but never the last of a chest the owner clearly
 *       dedicated to it ({@link #DEDICATED_SLOTS}).</li>
 *   <li><b>Convergence.</b> A move is made only when it makes a four-part score strictly smaller
 *       (compared in order: slots in the wrong group chest, extra chests an item is split over,
 *       extra partial stacks across chests, and less free room spread over many chests). The score
 *       is a function of the layout alone and each part is a whole number that cannot drop below
 *       zero (the last one is bounded too), so no sequence of moves can repeat a layout.</li>
 * </ul>
 * What she remembers of a chest is a count per item (no stack boundaries), so stacks are
 * counted as {@code ceil(count / 64)}; merging the partial stacks <em>inside</em> a chest is done
 * for real by {@code HouseWorkTask.tidyInside} whenever she opens one.
 */
public final class TidyPolicy {

    /** The groups she sorts into, in the order she lays them out. */
    public enum Group {
        DIAPER_SUPPLIES("diaper supplies"), CUSTOM("plugin items"), FOOD("food"), FARM("farm things"),
        MOB_DROPS("mob drops"), WOOD("wood"), STONE("stone and earth"), ORES("ores and metals"),
        REDSTONE("redstone"), TOOLS_GEAR("tools and gear"), DECOR("decoration"), OTHER("odds and ends");

        private final String label;

        Group(String label) {
            this.label = label;
        }

        /** Plain words. */
        public String label() {
            return label;
        }
    }

    /** A chest that holds at least this many slots of its home group counts as one the owner dedicated. */
    public static final int DEDICATED_SLOTS = 10;
    /** What a full stack is, for counting stacks from a count of items. */
    static final int STACK = 64;

    private TidyPolicy() {
    }

    // ------------------------------------------------------------------
    // groups
    // ------------------------------------------------------------------

    private static final Set<String> DIAPER_BASES = Set.of("WHITE_WOOL", "PAPER", "SUGAR_CANE", "SLIME_BALL",
            "HONEY_BOTTLE", "GLASS_BOTTLE", "SHEARS");
    private static final String[] TREES = {"OAK_", "SPRUCE_", "BIRCH_", "JUNGLE_", "ACACIA_", "DARK_OAK_",
            "MANGROVE_", "CHERRY_", "PALE_OAK_", "BAMBOO_", "CRIMSON_", "WARPED_"};
    private static final String[] WOOD_PARTS = {"LOG", "WOOD", "PLANKS", "SLAB", "STAIRS", "FENCE", "FENCE_GATE",
            "DOOR", "TRAPDOOR", "BUTTON", "PRESSURE_PLATE", "SIGN", "HANGING_SIGN", "BOAT", "CHEST_BOAT",
            "STEM", "HYPHAE", "MOSAIC"};
    private static final Set<String> FOOD_NAMES = Set.of("BREAD", "APPLE", "GOLDEN_APPLE", "ENCHANTED_GOLDEN_APPLE",
            "GOLDEN_CARROT", "BEEF", "PORKCHOP", "CHICKEN", "MUTTON", "RABBIT", "COD", "SALMON", "TROPICAL_FISH",
            "PUFFERFISH", "COOKIE", "PUMPKIN_PIE", "CAKE", "DRIED_KELP", "GLOW_BERRIES", "CHORUS_FRUIT", "POTION",
            "MILK_BUCKET", "EGG", "SUGAR", "HONEYCOMB", "BEETROOT_SOUP", "SUSPICIOUS_STEW");
    private static final Set<String> FARM_NAMES = Set.of("WHEAT", "CARROT", "POTATO", "POISONOUS_POTATO",
            "BEETROOT", "SWEET_BERRIES", "MELON_SLICE", "PUMPKIN", "MELON", "HAY_BLOCK", "BONE_MEAL", "COCOA_BEANS",
            "NETHER_WART", "BAMBOO", "CACTUS", "KELP", "SEA_PICKLE", "VINE", "LILY_PAD", "FERN", "TALL_GRASS",
            "SHORT_GRASS", "DANDELION", "POPPY", "AZALEA", "MOSS_BLOCK", "MOSS_CARPET", "BROWN_MUSHROOM",
            "RED_MUSHROOM");
    private static final Set<String> MOB_NAMES = Set.of("ROTTEN_FLESH", "BONE", "STRING", "SPIDER_EYE",
            "FERMENTED_SPIDER_EYE", "GUNPOWDER", "ENDER_PEARL", "ENDER_EYE", "BLAZE_ROD", "BLAZE_POWDER",
            "GHAST_TEAR", "FEATHER", "LEATHER", "RABBIT_HIDE", "RABBIT_FOOT", "INK_SAC", "GLOW_INK_SAC",
            "PHANTOM_MEMBRANE", "SCUTE", "ARMADILLO_SCUTE", "TURTLE_SCUTE", "PRISMARINE_SHARD",
            "PRISMARINE_CRYSTALS", "NAUTILUS_SHELL", "MAGMA_CREAM", "SHULKER_SHELL", "BREEZE_ROD",
            "WIND_CHARGE", "FIRE_CHARGE", "HEART_OF_THE_SEA", "TOTEM_OF_UNDYING");
    private static final Set<String> STONE_NAMES = Set.of("DIRT", "GRASS_BLOCK", "COARSE_DIRT", "PODZOL", "MUD",
            "SAND", "RED_SAND", "GRAVEL", "CLAY", "CLAY_BALL", "BRICK", "OBSIDIAN", "NETHERRACK", "END_STONE",
            "BASALT", "TUFF", "CALCITE", "ANDESITE", "DIORITE", "GRANITE", "SNOW_BLOCK", "SNOWBALL", "ICE",
            "PACKED_ICE", "MAGMA_BLOCK", "SOUL_SAND", "SOUL_SOIL", "GLOWSTONE", "AMETHYST_BLOCK");
    private static final Set<String> ORE_NAMES = Set.of("COAL", "CHARCOAL", "DIAMOND", "EMERALD", "LAPIS_LAZULI",
            "QUARTZ", "NETHERITE_SCRAP", "AMETHYST_SHARD", "ANCIENT_DEBRIS", "COAL_BLOCK", "IRON_BLOCK",
            "GOLD_BLOCK", "DIAMOND_BLOCK", "EMERALD_BLOCK", "LAPIS_BLOCK", "COPPER_BLOCK", "NETHERITE_BLOCK",
            "QUARTZ_BLOCK", "RESIN_CLUMP");
    private static final Set<String> REDSTONE_NAMES = Set.of("REDSTONE", "REDSTONE_BLOCK", "REDSTONE_TORCH",
            "REDSTONE_LAMP", "REPEATER", "COMPARATOR", "PISTON", "STICKY_PISTON", "OBSERVER", "HOPPER", "DROPPER",
            "DISPENSER", "LEVER", "TARGET", "DAYLIGHT_DETECTOR", "TNT", "TRIPWIRE_HOOK", "NOTE_BLOCK", "RAIL",
            "POWERED_RAIL", "DETECTOR_RAIL", "ACTIVATOR_RAIL", "GLOWSTONE_DUST", "SCULK_SENSOR", "LIGHTNING_ROD",
            "CRAFTER", "MINECART", "CHEST_MINECART", "HOPPER_MINECART", "TNT_MINECART", "FURNACE_MINECART");
    private static final Set<String> TOOL_NAMES = Set.of("BOW", "CROSSBOW", "ARROW", "SPECTRAL_ARROW", "TIPPED_ARROW",
            "TRIDENT", "SHIELD", "MACE", "FISHING_ROD", "FLINT_AND_STEEL", "CARROT_ON_A_STICK", "WARPED_FUNGUS_ON_A_STICK",
            "COMPASS", "CLOCK", "SPYGLASS", "ELYTRA", "BUCKET", "WATER_BUCKET", "LAVA_BUCKET", "POWDER_SNOW_BUCKET",
            "TORCH", "SOUL_TORCH", "LANTERN", "SOUL_LANTERN", "LEAD", "NAME_TAG", "SADDLE", "BRUSH", "RECOVERY_COMPASS");
    private static final Set<String> DECOR_NAMES = Set.of("PAINTING", "ITEM_FRAME", "GLOW_ITEM_FRAME", "FLOWER_POT",
            "ARMOR_STAND", "BOOKSHELF", "LECTERN", "JUKEBOX", "BEACON", "END_ROD", "LADDER", "SCAFFOLDING");

    /**
     * The group of an item key. Keys may carry a suffix ({@code WHEAT|x}, {@code SLIME_BALL#626009});
     * everything from the first {@code |}, {@code #} or {@code @} is dropped before the name is looked at.
     * A key with a {@code #} (custom model data) is one of the plugin's own items: a diaper supply
     * when its name says so, otherwise {@link Group#CUSTOM}. Null or blank is {@link Group#OTHER}.
     */
    public static Group groupOf(String itemKey) {
        String name = bare(itemKey);
        if (name == null) return Group.OTHER;
        boolean custom = itemKey.indexOf('#') >= 0;

        // Diaper supplies first: WHITE_WOOL is a diaper, not a decoration.
        if (DIAPER_BASES.contains(name) || name.contains("DIAPER") || name.contains("STUFFER")
                || name.contains("TAPE")) {
            return Group.DIAPER_SUPPLIES;
        }
        if (custom) return Group.CUSTOM;

        if (isWood(name)) return Group.WOOD;
        if (name.endsWith("_ORE") || name.startsWith("RAW_") || name.endsWith("_INGOT") || name.endsWith("_NUGGET")
                || ORE_NAMES.contains(name)) {
            return Group.ORES;
        }
        if (REDSTONE_NAMES.contains(name) || name.startsWith("REDSTONE") || name.endsWith("_BUTTON")
                || name.endsWith("_PRESSURE_PLATE")) {
            return Group.REDSTONE;
        }
        if (name.endsWith("_PICKAXE") || name.endsWith("_AXE") || name.endsWith("_SHOVEL") || name.endsWith("_HOE")
                || name.endsWith("_SWORD") || name.endsWith("_HELMET") || name.endsWith("_CHESTPLATE")
                || name.endsWith("_LEGGINGS") || name.endsWith("_BOOTS") || name.endsWith("_HORSE_ARMOR")
                || (name.endsWith("_BUCKET") && !name.equals("MILK_BUCKET")) || TOOL_NAMES.contains(name)) {
            return Group.TOOLS_GEAR;
        }
        if (MOB_NAMES.contains(name) || name.endsWith("_SKULL") || name.endsWith("_HEAD")) return Group.MOB_DROPS;
        if (FOOD_NAMES.contains(name) || name.startsWith("COOKED_") || name.endsWith("_STEW")
                || name.endsWith("_SOUP")) {
            return Group.FOOD;
        }
        if (name.endsWith("_SEEDS") || name.endsWith("_SAPLING") || name.endsWith("_LEAVES")
                || name.endsWith("_TULIP") || name.endsWith("_ORCHID") || name.endsWith("_BUSH")
                || name.endsWith("_MUSHROOM") || name.endsWith("_FUNGUS") || name.endsWith("_ROOTS")
                || name.endsWith("_PROPAGULE") || FARM_NAMES.contains(name)) {
            return Group.FARM;
        }
        if (name.endsWith("_WOOL") || name.endsWith("_CARPET") || name.endsWith("_BED") || name.endsWith("_BANNER")
                || name.endsWith("_DYE") || name.endsWith("_CANDLE") || name.equals("CANDLE")
                || name.endsWith("_BANNER_PATTERN") || name.endsWith("_SHERD") || name.endsWith("_TEMPLATE")
                || name.startsWith("MUSIC_DISC") || DECOR_NAMES.contains(name)) {
            return Group.DECOR;
        }
        if (name.contains("STONE") || name.contains("COBBLE") || name.contains("DEEPSLATE")
                || name.contains("BRICK") || name.contains("TERRACOTTA") || name.contains("CONCRETE")
                || name.contains("GLASS") || name.contains("SANDSTONE") || name.contains("BLACKSTONE")
                || STONE_NAMES.contains(name)) {
            return Group.STONE;
        }
        return Group.OTHER;
    }

    private static boolean isWood(String name) {
        if (name.equals("STICK") || name.equals("BAMBOO_BLOCK") || name.equals("STRIPPED_BAMBOO_BLOCK")) return true;
        String base = name.startsWith("STRIPPED_") ? name.substring("STRIPPED_".length()) : name;
        for (String tree : TREES) {
            if (!base.startsWith(tree)) continue;
            String rest = base.substring(tree.length());
            for (String part : WOOD_PARTS) {
                if (rest.equals(part)) return true;
            }
        }
        return false;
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

    // ------------------------------------------------------------------
    // chests
    // ------------------------------------------------------------------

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

        /** How many items of the given group this chest holds. */
        public int countOfGroup(Group group) {
            if (contents == null) return 0;
            int total = 0;
            for (Map.Entry<String, Integer> e : contents.entrySet()) {
                String key = e.getKey();
                if (key == null || key.startsWith("@")) continue;
                if (e.getValue() == null) continue;
                if (groupOf(key) == group) total += e.getValue();
            }
            return total;
        }

        /** True when she has looked inside (even an empty chest has an {@code @free} entry). */
        public boolean looked() {
            return contents != null && !contents.isEmpty();
        }

        /** True when she has looked inside and found no item. */
        public boolean isEmpty() {
            if (!looked()) return false;
            for (Map.Entry<String, Integer> e : contents.entrySet()) {
                if (e.getKey() != null && !e.getKey().startsWith("@") && e.getValue() != null && e.getValue() > 0) {
                    return false;
                }
            }
            return true;
        }
    }

    private static int slots(int count) {
        return count <= 0 ? 0 : (count + STACK - 1) / STACK;
    }

    /**
     * The group that takes the most slots in this chest (ties go to the group listed first in
     * {@link Group}); null when the chest is null or holds no item.
     */
    public static Group homeGroup(Chest chest) {
        if (chest == null || chest.contents() == null) return null;
        int[] slots = new int[Group.values().length];
        boolean any = false;
        for (Map.Entry<String, Integer> e : chest.contents().entrySet()) {
            String key = e.getKey();
            if (key == null || key.startsWith("@") || e.getValue() == null || e.getValue() <= 0) continue;
            slots[groupOf(key).ordinal()] += slots(e.getValue());
            any = true;
        }
        return any ? best(slots) : null;
    }

    private static Group best(int[] slots) {
        int bi = -1;
        for (int i = 0; i < slots.length; i++) {
            if (slots[i] > 0 && (bi < 0 || slots[i] > slots[bi])) bi = i;
        }
        return bi < 0 ? null : Group.values()[bi];
    }

    /**
     * The index in {@code chests} of the chest a thing in her bag goes to, or -1 when there is
     * none. A chest qualifies when it has free slots or already holds this exact item.
     * In order: the chest holding most of the same item; a chest with room whose home group is
     * the item's group; a chest with room holding anything of that group; an empty chest;
     * the nearest chest with room.
     */
    public static int choose(String itemKey, List<Chest> chests) {
        if (chests == null || chests.isEmpty()) return -1;
        Group group = groupOf(itemKey);

        int sameItem = -1;
        int sameItemCount = 0;
        double sameItemDist = Double.MAX_VALUE;
        int homeChest = -1;
        int homeCount = 0;
        double homeDist = Double.MAX_VALUE;
        int sameGroup = -1;
        int sameGroupCount = 0;
        double sameGroupDist = Double.MAX_VALUE;
        int emptyChest = -1;
        double emptyDist = Double.MAX_VALUE;
        int nearestRoom = -1;
        double nearestRoomDist = Double.MAX_VALUE;

        for (int i = 0; i < chests.size(); i++) {
            Chest chest = chests.get(i);
            if (chest == null) continue;
            int held = chest.countOf(itemKey);
            int free = chest.freeSlots;
            if (held <= 0 && free <= 0) continue; // no room and nothing of this kind here
            double dist = chest.distanceSquared();

            if (held > 0) {
                if (better(held, dist, sameItemCount, sameItemDist)) {
                    sameItem = i;
                    sameItemCount = held;
                    sameItemDist = dist;
                }
                continue;
            }
            // free > 0 from here on
            int ofGroup = chest.countOfGroup(group);
            if (ofGroup > 0) {
                if (homeGroup(chest) == group && better(ofGroup, dist, homeCount, homeDist)) {
                    homeChest = i;
                    homeCount = ofGroup;
                    homeDist = dist;
                }
                if (better(ofGroup, dist, sameGroupCount, sameGroupDist)) {
                    sameGroup = i;
                    sameGroupCount = ofGroup;
                    sameGroupDist = dist;
                }
            }
            if ((chest.contents() == null || chest.isEmpty()) && dist < emptyDist) {
                emptyDist = dist;
                emptyChest = i;
            }
            if (dist < nearestRoomDist) {
                nearestRoomDist = dist;
                nearestRoom = i;
            }
        }
        if (sameItem >= 0) return sameItem;
        if (homeChest >= 0) return homeChest;
        if (sameGroup >= 0) return sameGroup;
        if (emptyChest >= 0) return emptyChest;
        return nearestRoom;
    }

    /** True when {@code count} beats what is held so far, ties going to the nearer chest. */
    private static boolean better(int count, double dist, int bestCount, double bestDist) {
        if (bestCount <= 0) return true;
        if (count != bestCount) return count > bestCount;
        return dist < bestDist;
    }

    /**
     * One tidy move: take the item {@code itemKey} out of the chest at index
     * {@code from} and put it in the chest at index {@code to} of the same list.
     */
    public record Move(int from, int to, String itemKey) {}

    // ------------------------------------------------------------------
    // the plan
    // ------------------------------------------------------------------

    /** The layout the plan works on: a copy of what she remembers, only the chests she has looked into. */
    private static final class Layout {
        final int n;
        final boolean[] seen;
        final double[] dist;
        final List<TreeMap<String, Integer>> items = new ArrayList<>();
        final int[] free;
        final Map<String, Group> groups = new HashMap<>();

        Layout(List<Chest> chests) {
            n = chests.size();
            seen = new boolean[n];
            dist = new double[n];
            free = new int[n];
            for (int i = 0; i < n; i++) {
                Chest c = chests.get(i);
                TreeMap<String, Integer> m = new TreeMap<>();
                if (c != null && c.looked()) {
                    seen[i] = true;
                    dist[i] = c.distanceSquared();
                    free[i] = Math.max(0, c.freeSlots());
                    for (Map.Entry<String, Integer> e : c.contents().entrySet()) {
                        String key = e.getKey();
                        if (key == null || key.startsWith("@") || e.getValue() == null || e.getValue() <= 0) continue;
                        m.merge(key, e.getValue(), Integer::sum);
                    }
                }
                items.add(m);
            }
        }

        Group group(String key) {
            return groups.computeIfAbsent(key, TidyPolicy::groupOf);
        }

        int[] groupSlots(int i) {
            int[] s = new int[Group.values().length];
            for (Map.Entry<String, Integer> e : items.get(i).entrySet()) {
                s[group(e.getKey()).ordinal()] += slots(e.getValue());
            }
            return s;
        }

        Group home(int i) {
            return best(groupSlots(i));
        }

        /** The score: smaller is tidier; compared part by part in order. */
        long[] score() {
            long misplaced = 0;
            long extraHolders = 0;
            long partial = 0;
            long spread = 0;
            Map<String, int[]> holders = new HashMap<>(); // key -> {holders, sum of slots, total count}
            for (int i = 0; i < n; i++) {
                if (!seen[i]) continue;
                Group home = home(i);
                for (Map.Entry<String, Integer> e : items.get(i).entrySet()) {
                    int s = slots(e.getValue());
                    if (group(e.getKey()) != home) misplaced += s;
                    int[] h = holders.computeIfAbsent(e.getKey(), k -> new int[3]);
                    h[0]++;
                    h[1] += s;
                    h[2] += e.getValue();
                }
                spread -= (long) free[i] * free[i];
            }
            for (int[] h : holders.values()) {
                extraHolders += h[0] - 1;
                partial += h[1] - slots(h[2]);
            }
            return new long[] {misplaced, extraHolders, partial, spread};
        }

        /** Does the item (all of its count in chest {@code from}) fit in chest {@code to}? */
        boolean fits(int from, int to, String key) {
            return need(from, to, key) <= free[to];
        }

        int need(int from, int to, String key) {
            int add = items.get(from).get(key);
            int have = items.get(to).getOrDefault(key, 0);
            return slots(have + add) - slots(have);
        }

        /** Moves the whole item; returns what is needed to undo it. */
        int[] apply(int from, int to, String key) {
            int add = items.get(from).remove(key);
            int have = items.get(to).getOrDefault(key, 0);
            int fromSlots = slots(add);
            int toNeed = slots(have + add) - slots(have);
            items.get(to).put(key, have + add);
            free[from] += fromSlots;
            free[to] -= toNeed;
            return new int[] {add, fromSlots, toNeed, have};
        }

        void undo(int from, int to, String key, int[] u) {
            if (u[3] == 0) items.get(to).remove(key);
            else items.get(to).put(key, u[3]);
            items.get(from).put(key, u[0]);
            free[from] -= u[1];
            free[to] += u[2];
        }
    }

    private static boolean smaller(long[] a, long[] b) {
        for (int i = 0; i < a.length; i++) {
            if (a[i] != b[i]) return a[i] < b[i];
        }
        return false;
    }

    /** Best move for this layout, or null. */
    private static Move best(Layout l) {
        long[] base = l.score();
        long[] bestScore = base;
        Move bestMove = null;
        for (int a = 0; a < l.n; a++) {
            if (!l.seen[a] || l.items.get(a).isEmpty()) continue;
            int[] aSlots = l.groupSlots(a);
            Group aHome = best(aSlots);
            for (String key : new ArrayList<>(l.items.get(a).keySet())) {
                Group g = l.group(key);
                int count = l.items.get(a).get(key);
                // Never take the last of a chest the owner dedicated to this group.
                if (g == aHome && aSlots[g.ordinal()] >= DEDICATED_SLOTS
                        && aSlots[g.ordinal()] - slots(count) <= 0) {
                    continue;
                }
                for (int b : destinations(l, a, key, g)) {
                    int[] undo = l.apply(a, b, key);
                    long[] s = l.score();
                    l.undo(a, b, key, undo);
                    if (smaller(s, bestScore)) {
                        bestScore = s;
                        bestMove = new Move(a, b, key);
                    }
                }
            }
        }
        return bestMove;
    }

    /** The few chests worth trying for this item, deduplicated, in a fixed order. */
    private static List<Integer> destinations(Layout l, int from, String key, Group g) {
        int home = -1;
        int homeHeld = -1;
        int homeGroupSlots = -1;
        int holder = -1;
        int holderHeld = 0;
        int empty = -1;
        double emptyDist = Double.MAX_VALUE;
        int fullest = -1;
        for (int b = 0; b < l.n; b++) {
            if (b == from || !l.seen[b] || !l.fits(from, b, key)) continue;
            int held = l.items.get(b).getOrDefault(key, 0);
            if (held > holderHeld) {
                holder = b;
                holderHeld = held;
            }
            if (l.items.get(b).isEmpty()) {
                if (l.dist[b] < emptyDist) {
                    empty = b;
                    emptyDist = l.dist[b];
                }
                continue;
            }
            int[] s = l.groupSlots(b);
            if (best(s) != g) continue;
            if (held > homeHeld || (held == homeHeld && s[g.ordinal()] > homeGroupSlots)) {
                home = b;
                homeHeld = held;
                homeGroupSlots = s[g.ordinal()];
            }
            if (fullest < 0 || l.free[b] < l.free[fullest]) fullest = b;
        }
        List<Integer> out = new ArrayList<>(4);
        for (int b : new int[] {home, holder, fullest, empty}) {
            if (b >= 0 && !out.contains(b)) out.add(b);
        }
        return out;
    }

    /**
     * The moves she would make to get everything tidy, in order, at most {@code max} of them.
     * Each one is a whole item taken out of one chest and put into another that has room; each
     * strictly lowers the score, so this always ends. Chests she has not looked into are left
     * out of it (their indexes stay as in {@code chests}).
     */
    public static List<Move> plan(List<Chest> chests, int max) {
        List<Move> out = new ArrayList<>();
        if (chests == null || chests.size() < 2 || max <= 0) return out;
        Layout l = new Layout(chests);
        int looked = 0;
        for (boolean s : l.seen) if (s) looked++;
        if (looked < 2) return out;
        while (out.size() < max) {
            Move m = best(l);
            if (m == null) break;
            l.apply(m.from(), m.to(), m.itemKey());
            out.add(m);
        }
        return out;
    }

    /** The one move to make now, or null when everything is tidy (also for a null list or fewer than two chests she knows inside). */
    public static Move nextMove(List<Chest> chests) {
        List<Move> p = plan(chests, 1);
        return p.isEmpty() ? null : p.get(0);
    }

    /** How many moves she thinks are left, counted up to {@code cap}. */
    public static int remainingMoves(List<Chest> chests, int cap) {
        return plan(chests, cap).size();
    }

    // ------------------------------------------------------------------
    // why she is not tidying
    // ------------------------------------------------------------------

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
        ALL_TIDY("finished tidying: everything is where it belongs", true);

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
        return lookedInto(chests) < 2 ? Why.NOT_LOOKED_IN : Why.ALL_TIDY;
    }

    /** How many of these chests she has looked inside. */
    public static int lookedInto(List<Chest> chests) {
        int looked = 0;
        if (chests != null) {
            for (Chest c : chests) {
                if (c != null && c.looked()) looked++;
            }
        }
        return looked;
    }

    /**
     * Both halves of a double chest are found as separate chests, and each half opens the whole
     * double chest, so she remembers the same contents for both. Left as two, every item in it looks
     * "split over two chests" and she would shuffle it from one half to the other for ever, never
     * reaching a real tidy move. This keeps one of two touching chests (same height, side by side)
     * that she remembers with exactly the same contents, so a double chest counts once. (Two
     * double chests stacked on top of each other are not touching sideways and stay two.)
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
}
