package com.storynook.nanny;

import java.io.File;
import java.io.IOException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;

import com.storynook.Plugin;

public class NannyData {

    // -------------------------------------------------------------------------
    // Inner enums
    // -------------------------------------------------------------------------

    public enum MoodTier { SWEET, CARING, STRICT, WARDEN, CUSTOM }
    public enum ChestMode { ALL, SELECTED, INVENTORY_ONLY }
    public enum CraftingMode { ALL, BASIC, NONE, EVIL }
    public enum ChatRespondTo { OWNER, LISTED, ANYONE }
    public enum ChatTier { BASIC, AI }

    // -------------------------------------------------------------------------
    // Fields
    // -------------------------------------------------------------------------

    private static final DateTimeFormatter DATE_FMT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private UUID nannyUUID;
    private UUID ownerUUID;
    private String name;
    private String skinUrl;
    private int citizensNpcId;
    private String homeWorld;
    private double homeX;
    private double homeY;
    private double homeZ;
    private int homeRadius;
    /**
     * True if a home was explicitly set by the owner via /nanny sethome (or
     * equivalent menu action). Distinct from the auto-default home set at
     * spawn time. (The leash no longer needs it: it ties the little to the Nanny.)
     */
    private boolean homeSet;
    /** Per-little epoch-millis when the active leash auto-releases. Absent / 0 = not leashed. */
    private Map<UUID, Long> leashedUntil = new HashMap<>();
    private String lastWorld;
    private double lastX;
    private double lastY;
    private double lastZ;
    private LocalDateTime lastOwnerSeen;
    private boolean dormant;
    private MoodTier moodTier;
    private MoodTier customTone = MoodTier.CARING;
    private List<UUID> littles;
    private ChestMode chestMode;
    private List<String> selectedChests;
    /** Furnace work orders, each one an encoded HouseJob line. */
    private List<String> houseJobs = new ArrayList<>();
    /** What each switch in her home does, each one an encoded SwitchBook line. */
    private List<String> switches = new ArrayList<>();
    /** Farms she has learned, each one an encoded FarmBook.Farm line. */
    private List<String> farms = new ArrayList<>();
    /** Switch positions ("x,y,z") of the farms she keeps going. */
    private List<String> farmJobs = new ArrayList<>();
    /** The build in progress, encoded; "" when she is not building. */
    private String buildPlan = "";
    /** Traps she has closed on someone and must open again, each one an encoded TrapHold line. */
    private List<String> trapHolds = new ArrayList<>();
    /** The cells of her home area that grew or were added by hand, one encoded HomeArea line each. */
    private List<String> homeAreaLines = new ArrayList<>();
    /** What she carries for furnace work (9 slots), apart from her personal inventory. */
    private ItemStack[] workBag = new ItemStack[9];
    private CraftingMode craftingMode;
    private boolean blockOtherCaregivers;
    private boolean pottyEscort = false;
    private boolean chatEnabled;
    private boolean accidentEncouragement;
    private boolean pottyEncouragement;
    private ChatRespondTo chatRespondTo;
    private List<UUID> chatListedPlayers;
    private ChatTier chatTier;
    private boolean followMode;
    private boolean seekEnabled;
    /** How many diapers she still owes the last person who asked her to make some. */
    private int diaperOrder;
    private int thickDiaperOrder;
    /** Ore kinds she does not point out (see mining/OrePreference). Empty = all of them. */
    private final java.util.Set<String> oreMuted = new java.util.LinkedHashSet<>();
    private boolean miningHelp;
    /** Whether she slowly tidies what is already in the chests when she has nothing else to do. */
    private boolean tidyChests;
    private boolean diaperChecks;
    /** Whether she talks in nearby chat (Local / plain chat). Off: she stays out of it and uses the private room if she can. */
    private boolean talksInLocal = true;
    /** Whether she may answer in channels without a distance (Global and the like). */
    private boolean talksInGlobal = false;
    /** Whether her home area grows where the household is active. */
    private boolean homeAuto = true;
    private transient int homeReach;
    private transient int homeReachCells = -1;
    /** False only for a Nanny saved before the growing home area: her old radius is looked over once. */
    private boolean homeAreaSeeded = true;
    /** Whether she works the farm by hand at home (picks ripe crops, takes honey). */
    private boolean handWork;
    /** She takes the little to bed at night (a crib in her home). */
    private boolean bedtimeEnabled;
    /** She puts the little down for a nap when they say they are tired. */
    private boolean napsEnabled;
    private int changeThreshold;
    private int feedThreshold;
    private int hydrationThreshold;
    private ItemStack[] personalInventory;
    private Map<String, Boolean> customSettings;
    private Map<UUID, Boolean> lockedArmor;
    /** little UUID -> what this Nanny calls them (cleaned list, see PetNames). */
    private Map<UUID, String> petNames = new HashMap<>();
    /** little UUID -> the protection type (0 underwear, 1 pull-up, 2 diaper, 3 thick) she last put them in. Absent = none. */
    private Map<UUID, Integer> putInType = new HashMap<>();
    /** The laxative she gave each little in the current run (small, capped; see LaxRecord). */
    private Map<UUID, LaxRecord> laxRecords = new HashMap<>();
    /** little UUID -> until when she wants to put them back in what she chose (not saved). */
    private final transient Map<UUID, Long> restoreUntil = new HashMap<>();
    private List<String> lockedRoomBlocks;
    private Map<UUID, Integer> consecutiveInterruptedChanges;
    private Map<UUID, Boolean> inChangeRefusal;
    private Map<UUID, ArmedThreat> armedThreats;

    /**
     * BASIC-tier threat armed by a punch-line pick. Discharges on the next
     * punch from the same little within the arm window. AI-tier Nannies never
     * populate this map — they emit {@code <PUNISH:...>} tags directly.
     */
    public static class ArmedThreat {
        public final String capName;     // FORCE_FEED_LAXATIVE / LEASH_WARD
        public final long expiresAtMs;

        public ArmedThreat(String capName, long expiresAtMs) {
            this.capName = capName;
            this.expiresAtMs = expiresAtMs;
        }
    }
    /** Per-little bidirectional behavior score, range -100..+100. */
    private Map<UUID, Integer> behaviorScore = new HashMap<>();
    /** Per-little fast-decaying streak (recent intent), range -50..+50. */
    private Map<UUID, Integer> behaviorStreak = new HashMap<>();
    /** What she has allowed / forbidden each little (code-decided; the AI only proposes). */
    private final PermissionLedger permissionLedger = new PermissionLedger();
    /** Why the score fell lately, per little (memory only). */
    private final ScoreReasons scoreReasons = new ScoreReasons();
    /** Per-little epoch-millis of last decay tick — lazy-decay marker. */
    private Map<UUID, Long> behaviorLastDecay = new HashMap<>();
    /** Per-little epoch-millis after which "came when called" reward expires. */
    private Map<UUID, Long> pendingSummonExpiresAt = new HashMap<>();
    /** Per-little per-action cooldown timestamps (action name → cooldown-until millis). */
    private Map<UUID, Map<String, Long>> disciplineCooldowns = new HashMap<>();
    /** Per-little epoch-millis until which the next queued Java punishment is suppressed by recent AI <REWARD:praise>. */
    private Map<UUID, Long> praiseGraceUntil = new HashMap<>();
    /** Per-little list of currently-active persistent punishment action names. */
    private Map<UUID, List<String>> activePersistentPunishments = new HashMap<>();

    // -------------------------------------------------------------------------
    // Constructor
    // -------------------------------------------------------------------------

    /**
     * No-arg constructor for lightweight, test-friendly construction. All fields
     * are left at their Java defaults (null / 0 / false). Callers are responsible
     * for populating required fields via setters before use.
     */
    public NannyData() {}

    public NannyData(UUID nannyUUID, UUID ownerUUID, String name, Plugin plugin) {
        this.nannyUUID = nannyUUID;
        this.ownerUUID = ownerUUID;
        this.name = name;

        Map<String, Object> globalConfig =
                (plugin != null) ? plugin.getGlobalConfig() : new HashMap<>();

        this.citizensNpcId = -1;
        this.homeWorld = "";
        this.homeX = 0;
        this.homeY = 0;
        this.homeZ = 0;
        this.homeSet = false;
        this.lastWorld = "";
        this.lastX = 0;
        this.lastY = 0;
        this.lastZ = 0;

        Object radiusObj = globalConfig.getOrDefault("Nanny_Default_Home_Radius", 50);
        this.homeRadius = (radiusObj instanceof Number) ? ((Number) radiusObj).intValue() : 50;

        this.lastOwnerSeen = LocalDateTime.now();
        this.dormant = false;

        MoodTier parsedMood = MoodTier.CARING;
        try {
            Object moodObj = globalConfig.getOrDefault("Nanny_Default_Mood", "CARING");
            parsedMood = MoodTier.valueOf(moodObj.toString());
        } catch (IllegalArgumentException e) {
            parsedMood = MoodTier.CARING;
        }
        this.moodTier = parsedMood;

        this.littles = new ArrayList<>();

        ChestMode parsedChestMode = ChestMode.INVENTORY_ONLY;
        try {
            Object chestObj = globalConfig.getOrDefault("Nanny_Default_Chest_Mode", "INVENTORY_ONLY");
            parsedChestMode = ChestMode.valueOf(chestObj.toString());
        } catch (IllegalArgumentException e) {
            parsedChestMode = ChestMode.INVENTORY_ONLY;
        }
        this.chestMode = parsedChestMode;

        this.selectedChests = new ArrayList<>();
        this.houseJobs = new ArrayList<>();
        this.switches = new ArrayList<>();
        this.farms = new ArrayList<>();
        this.farmJobs = new ArrayList<>();
        this.buildPlan = "";
        this.trapHolds = new ArrayList<>();
        this.workBag = new ItemStack[9];

        CraftingMode parsedCraftingMode = CraftingMode.BASIC;
        try {
            Object craftObj = globalConfig.getOrDefault("Nanny_Default_Crafting_Mode", "BASIC");
            parsedCraftingMode = CraftingMode.valueOf(craftObj.toString());
        } catch (IllegalArgumentException e) {
            parsedCraftingMode = CraftingMode.BASIC;
        }
        this.craftingMode = parsedCraftingMode;

        this.blockOtherCaregivers = false;

        Object chatEnabledObj = globalConfig.getOrDefault("Nanny_Chat_enabled", true);
        this.chatEnabled = (chatEnabledObj instanceof Boolean) ? (Boolean) chatEnabledObj : true;

        Object accidentEncObj = globalConfig.getOrDefault("Nanny_Default_Accident_Encouragement", false);
        this.accidentEncouragement = (accidentEncObj instanceof Boolean) ? (Boolean) accidentEncObj : false;
        Object pottyEncObj = globalConfig.getOrDefault("Nanny_Default_Potty_Encouragement", true);
        this.pottyEncouragement = (pottyEncObj instanceof Boolean) ? (Boolean) pottyEncObj : true;

        this.chatRespondTo = ChatRespondTo.OWNER;
        this.chatListedPlayers = new ArrayList<>();
        this.chatTier = ChatTier.BASIC;
        this.followMode = false;
        this.seekEnabled = true;
        this.miningHelp = true;
        this.tidyChests = true;
        this.diaperChecks = true;
        this.handWork = true;
        Object bedtimeObj = globalConfig.getOrDefault("Nanny_Default_Bedtime", true);
        this.bedtimeEnabled = !Boolean.FALSE.equals(bedtimeObj);
        Object napsObj = globalConfig.getOrDefault("Nanny_Default_Naps", true);
        this.napsEnabled = !Boolean.FALSE.equals(napsObj);
        this.skinUrl = "";

        Object changeObj = globalConfig.getOrDefault("Nanny_Default_Change_Threshold", 70);
        this.changeThreshold = (changeObj instanceof Number) ? ((Number) changeObj).intValue() : 70;

        Object feedObj = globalConfig.getOrDefault("Nanny_Default_Feed_Threshold", 14);
        this.feedThreshold = (feedObj instanceof Number) ? ((Number) feedObj).intValue() : 14;

        Object hydObj = globalConfig.getOrDefault("Nanny_Default_Hydration_Threshold", 30);
        this.hydrationThreshold = (hydObj instanceof Number) ? ((Number) hydObj).intValue() : 30;

        this.personalInventory = new ItemStack[18];
        this.customSettings = new HashMap<>();
        this.lockedArmor = new HashMap<>();
        this.lockedRoomBlocks = new ArrayList<>();
        this.consecutiveInterruptedChanges = new HashMap<>();
        this.inChangeRefusal = new HashMap<>();
        this.armedThreats = new HashMap<>();
    }

    // -------------------------------------------------------------------------
    // save
    // -------------------------------------------------------------------------

    // Debounced saving: markDirty() from anywhere, the manager's 5 s task takes prepareSave()
    // on the main thread and writes the job off-thread. Direct save() stays synchronous.
    private volatile boolean dirty;
    private volatile boolean deleted;
    private final java.util.concurrent.atomic.AtomicLong snapshotSeq = new java.util.concurrent.atomic.AtomicLong();
    private volatile long lastWrittenSeq;
    private static final java.util.concurrent.ConcurrentHashMap<UUID, Object> FILE_LOCKS =
            new java.util.concurrent.ConcurrentHashMap<>();

    /** Lock shared by every writer of nannies/&lt;uuid&gt;.yml (this class and NannyEventLog). */
    public static Object fileLock(UUID id) {
        return FILE_LOCKS.computeIfAbsent(id, k -> new Object());
    }

    public void markDirty() { dirty = true; }
    public boolean isDirty() { return dirty; }
    /** True if something is changed but not yet on disk (dirty, or snapshotted but write not finished). */
    public boolean needsFlush() { return !deleted && (dirty || lastWrittenSeq < snapshotSeq.get()); }
    /** After this no further write of this Nanny's data file happens (the file is being deleted). */
    public void markDeleted() { deleted = true; }
    public boolean isDeleted() { return deleted; }

    /** Writes text to a temp file next to the target, then moves it over the target. */
    public static void writeFileAtomic(File target, String text) throws IOException {
        java.nio.file.Path tgt = target.toPath();
        java.nio.file.Path tmp = tgt.resolveSibling(target.getName() + ".tmp");
        java.nio.file.Files.write(tmp, text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        try {
            java.nio.file.Files.move(tmp, tgt, java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                    java.nio.file.StandardCopyOption.ATOMIC_MOVE);
        } catch (java.nio.file.AtomicMoveNotSupportedException e) {
            java.nio.file.Files.move(tmp, tgt, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        }
    }

    /** A consistent copy of everything save() writes; safe to write from any thread. */
    public static final class SaveJob {
        private final NannyData owner;
        private final UUID id;
        private final long seq;
        private final Map<String, Object> values;
        SaveJob(NannyData owner, UUID id, long seq, Map<String, Object> values) {
            this.owner = owner; this.id = id; this.seq = seq; this.values = values;
        }
        public void write(File dataFolder) {
            synchronized (fileLock(id)) {
                // Deleted Nanny, or a newer snapshot (e.g. a synchronous save) already reached disk.
                if (owner.deleted || seq < owner.lastWrittenSeq) return;
                File nanniesDir = new File(dataFolder, "nannies");
                if (!nanniesDir.exists()) nanniesDir.mkdirs();
                File nannyFile = new File(nanniesDir, id.toString() + ".yml");
                // Load the old file so keys this class does not own (eventLog) survive.
                FileConfiguration config = YamlConfiguration.loadConfiguration(nannyFile);
                for (Map.Entry<String, Object> e : values.entrySet()) config.set(e.getKey(), e.getValue());
                try {
                    writeFileAtomic(nannyFile, config.saveToString());
                    owner.lastWrittenSeq = seq;
                } catch (IOException e) {
                    e.printStackTrace();
                    owner.dirty = true; // try again on the next tick of the save task
                }
            }
        }
    }

    /** Main thread only: takes the snapshot and clears the dirty flag. */
    public SaveJob prepareSave() {
        dirty = false;
        long seq = snapshotSeq.incrementAndGet();
        return new SaveJob(this, nannyUUID, seq, buildSnapshot());
    }

    public void save(File dataFolder) {
        prepareSave().write(dataFolder);
    }

    @SuppressWarnings("unchecked")
    private static Object deepCopy(Object o) {
        if (o instanceof Map) {
            Map<Object, Object> r = new java.util.LinkedHashMap<>();
            for (Map.Entry<Object, Object> e : ((Map<Object, Object>) o).entrySet()) r.put(e.getKey(), deepCopy(e.getValue()));
            return r;
        }
        if (o instanceof List) {
            List<Object> r = new ArrayList<>();
            for (Object x : (List<Object>) o) r.add(deepCopy(x));
            return r;
        }
        if (o instanceof ItemStack) return ((ItemStack) o).clone();
        return o;
    }

    private Map<String, Object> buildSnapshot() {
        final Map<String, Object> rec = new java.util.LinkedHashMap<>();
        // Records every set() (including null = remove key) instead of touching a file.
        FileConfiguration config = new YamlConfiguration() {
            @Override public void set(String path, Object value) { rec.put(path, value); }
        };

        config.set("nannyUUID", nannyUUID.toString());
        config.set("ownerUUID", ownerUUID.toString());
        config.set("name", name);
        config.set("skinUrl", skinUrl);
        config.set("citizensNpcId", citizensNpcId);
        config.set("homeWorld", homeWorld);
        config.set("homeX", homeX);
        config.set("homeY", homeY);
        config.set("homeZ", homeZ);
        config.set("homeRadius", homeRadius);
        config.set("homeSet", homeSet);

        Map<String, Long> luOut = new HashMap<>();
        for (Map.Entry<UUID, Long> e : leashedUntil.entrySet()) luOut.put(e.getKey().toString(), e.getValue());
        config.set("leashedUntil", luOut);
        config.set("lastWorld", lastWorld);
        config.set("lastX", lastX);
        config.set("lastY", lastY);
        config.set("lastZ", lastZ);
        config.set("lastOwnerSeen", lastOwnerSeen != null ? lastOwnerSeen.format(DATE_FMT) : "");
        config.set("dormant", dormant);
        config.set("moodTier", moodTier != null ? moodTier.name() : MoodTier.CARING.name());
        config.set("customTone", customTone != null ? customTone.name() : MoodTier.CARING.name());

        List<String> littleStrings = (littles != null) ?
                littles.stream().map(UUID::toString).collect(Collectors.toList()) :
                new ArrayList<String>();
        config.set("littles", littleStrings);
        config.set("wards", null);   // drop legacy key after migrating (pre-rename data)

        config.set("chestMode", chestMode != null ? chestMode.name() : ChestMode.INVENTORY_ONLY.name());
        config.set("selectedChests", selectedChests != null ? selectedChests : new ArrayList<String>());
        config.set("houseJobs", houseJobs != null ? houseJobs : new ArrayList<String>());
        config.set("switches", switches != null ? switches : new ArrayList<String>());
        config.set("homeArea", homeAreaLines != null ? homeAreaLines : new ArrayList<String>());
        config.set("homeAuto", homeAuto);
        config.set("homeAreaSeeded", homeAreaSeeded);
        config.set("farms", farms != null ? farms : new ArrayList<String>());
        config.set("farmJobs", farmJobs != null ? farmJobs : new ArrayList<String>());
        config.set("trapHolds", trapHolds != null ? trapHolds : new ArrayList<String>());
        config.set("craftingMode", craftingMode != null ? craftingMode.name() : CraftingMode.BASIC.name());
        config.set("blockOtherCaregivers", blockOtherCaregivers);
        config.set("pottyEscort", pottyEscort);
        config.set("chatEnabled", chatEnabled);
        config.set("accidentEncouragement", accidentEncouragement);
        config.set("pottyEncouragement", pottyEncouragement);
        config.set("chatRespondTo", chatRespondTo != null ? chatRespondTo.name() : ChatRespondTo.OWNER.name());

        List<String> chatListedStrings = (chatListedPlayers != null) ?
                chatListedPlayers.stream().map(UUID::toString).collect(Collectors.toList()) :
                new ArrayList<String>();
        config.set("chatListedPlayers", chatListedStrings);

        config.set("chatTier", chatTier != null ? chatTier.name() : ChatTier.BASIC.name());
        config.set("followMode", followMode);
        config.set("seekEnabled", seekEnabled);
        config.set("diaperOrder", diaperOrder);
        config.set("thickDiaperOrder", thickDiaperOrder);
        config.set("oreMuted", new java.util.ArrayList<>(oreMuted));
        config.set("buildPlan", buildPlan);
        config.set("miningHelp", miningHelp);
        config.set("tidyChests", tidyChests);
        config.set("diaperChecks", diaperChecks);
        config.set("talksInLocal", talksInLocal);
        config.set("talksInGlobal", talksInGlobal);
        config.set("handWork", handWork);
        config.set("bedtimeEnabled", bedtimeEnabled);
        config.set("napsEnabled", napsEnabled);
        config.set("changeThreshold", changeThreshold);
        config.set("feedThreshold", feedThreshold);
        config.set("hydrationThreshold", hydrationThreshold);

        List<ItemStack> invList = new ArrayList<>();
        for (ItemStack stack : getPersonalInventory()) {
            invList.add(stack);
        }
        config.set("personalInventory", invList);

        List<ItemStack> bagList = new ArrayList<>();
        for (ItemStack stack : getWorkBag()) {
            bagList.add(stack);
        }
        config.set("workBag", bagList);

        Map<String, Object> cs = new HashMap<>();
        for (Map.Entry<String, Boolean> e : getCustomSettings().entrySet()) {
            cs.put(e.getKey(), e.getValue());
        }
        config.set("customSettings", cs);

        // behavior maps — UUID keys serialized as strings
        Map<String, Integer> bsOut = new HashMap<>();
        for (Map.Entry<UUID, Integer> e : behaviorScore.entrySet()) bsOut.put(e.getKey().toString(), e.getValue());
        config.set("behaviorScore", bsOut);

        Map<String, Integer> bstrOut = new HashMap<>();
        for (Map.Entry<UUID, Integer> e : behaviorStreak.entrySet()) bstrOut.put(e.getKey().toString(), e.getValue());
        config.set("behaviorStreak", bstrOut);
        config.set("permissionLedger", permissionLedger.toMap());

        Map<String, Long> bldOut = new HashMap<>();
        for (Map.Entry<UUID, Long> e : behaviorLastDecay.entrySet()) bldOut.put(e.getKey().toString(), e.getValue());
        config.set("behaviorLastDecay", bldOut);

        Map<String, Long> pseOut = new HashMap<>();
        for (Map.Entry<UUID, Long> e : pendingSummonExpiresAt.entrySet()) pseOut.put(e.getKey().toString(), e.getValue());
        config.set("pendingSummonExpiresAt", pseOut);

        Map<String, Map<String, Long>> dcOut = new HashMap<>();
        for (Map.Entry<UUID, Map<String, Long>> e : disciplineCooldowns.entrySet()) dcOut.put(e.getKey().toString(), e.getValue());
        config.set("disciplineCooldowns", dcOut);

        Map<String, Long> pgOut = new HashMap<>();
        for (Map.Entry<UUID, Long> e : praiseGraceUntil.entrySet()) pgOut.put(e.getKey().toString(), e.getValue());
        config.set("praiseGraceUntil", pgOut);

        Map<String, List<String>> appOut = new HashMap<>();
        for (Map.Entry<UUID, List<String>> e : activePersistentPunishments.entrySet()) appOut.put(e.getKey().toString(), e.getValue());
        config.set("activePersistentPunishments", appOut);

        Map<String, Object> la = new HashMap<>();
        for (Map.Entry<UUID, Boolean> e : getLockedArmor().entrySet()) {
            la.put(e.getKey().toString(), e.getValue());
        }
        config.set("lockedArmor", la);
        Map<String, Object> pn = new HashMap<>();
        for (Map.Entry<UUID, String> e : getPetNamesMap().entrySet()) {
            if (e.getValue() != null && !e.getValue().isEmpty()) pn.put(e.getKey().toString(), e.getValue());
        }
        config.set("petNames", pn);
        Map<String, Object> pit = new HashMap<>();
        for (Map.Entry<UUID, Integer> e : getPutInTypeMap().entrySet()) pit.put(e.getKey().toString(), e.getValue());
        config.set("putInType", pit);
        Map<String, Object> lxOut = new HashMap<>();
        long lxNow = System.currentTimeMillis();
        for (Map.Entry<UUID, LaxRecord> e : getLaxRecordMap().entrySet()) {
            if (!e.getValue().stale(lxNow)) lxOut.put(e.getKey().toString(), e.getValue().toMap());
        }
        config.set("laxDoses", lxOut);
        config.set("lockedRoomBlocks", lockedRoomBlocks != null ? lockedRoomBlocks : new ArrayList<String>());

        Map<String, Object> cic = new HashMap<>();
        for (Map.Entry<UUID, Integer> e : getConsecutiveInterruptedChanges().entrySet()) {
            cic.put(e.getKey().toString(), e.getValue());
        }
        config.set("consecutiveInterruptedChanges", cic);

        Map<String, Object> icr = new HashMap<>();
        for (Map.Entry<UUID, Boolean> e : getInChangeRefusal().entrySet()) {
            icr.put(e.getKey().toString(), e.getValue());
        }
        config.set("inChangeRefusal", icr);

        Map<String, Object> at = new HashMap<>();
        for (Map.Entry<UUID, ArmedThreat> e : getArmedThreats().entrySet()) {
            Map<String, Object> entry = new HashMap<>();
            entry.put("capName", e.getValue().capName);
            entry.put("expiresAtMs", e.getValue().expiresAtMs);
            at.put(e.getKey().toString(), entry);
        }
        config.set("armedThreats", at);

        Map<String, Object> out = new java.util.LinkedHashMap<>();
        for (Map.Entry<String, Object> e : rec.entrySet()) out.put(e.getKey(), deepCopy(e.getValue()));
        return out;
    }

    // -------------------------------------------------------------------------
    // static load
    // -------------------------------------------------------------------------

    public static NannyData load(UUID nannyUUID, File dataFolder, Plugin plugin) {
        File nannyFile = new File(dataFolder, "nannies/" + nannyUUID.toString() + ".yml");
        if (!nannyFile.exists()) {
            return null;
        }

        FileConfiguration config = YamlConfiguration.loadConfiguration(nannyFile);

        UUID ownerUUID;
        try {
            ownerUUID = UUID.fromString(config.getString("ownerUUID", ""));
        } catch (IllegalArgumentException e) {
            ownerUUID = nannyUUID; // fallback — should not happen on a valid file
        }

        String name = config.getString("name", "Nanny");
        NannyData data = new NannyData(nannyUUID, ownerUUID, name, plugin);

        data.skinUrl = config.getString("skinUrl", "");
        data.citizensNpcId = config.getInt("citizensNpcId", -1);
        data.homeWorld = config.getString("homeWorld", "");
        data.homeX = config.getDouble("homeX", 0);
        data.homeY = config.getDouble("homeY", 0);
        data.homeZ = config.getDouble("homeZ", 0);
        data.homeRadius = config.getInt("homeRadius", 50);
        data.homeSet = config.getBoolean("homeSet", false);
        org.bukkit.configuration.ConfigurationSection luSec = config.getConfigurationSection("leashedUntil");
        if (luSec != null) {
            for (String k : luSec.getKeys(false)) {
                try { data.leashedUntil.put(UUID.fromString(k), luSec.getLong(k)); }
                catch (IllegalArgumentException ignored) {}
            }
        }
        data.lastWorld = config.getString("lastWorld", "");
        data.lastX = config.getDouble("lastX", 0);
        data.lastY = config.getDouble("lastY", 0);
        data.lastZ = config.getDouble("lastZ", 0);

        String lastSeenStr = config.getString("lastOwnerSeen", "");
        if (lastSeenStr != null && !lastSeenStr.isEmpty()) {
            try {
                data.lastOwnerSeen = LocalDateTime.parse(lastSeenStr, DATE_FMT);
            } catch (Exception e) {
                data.lastOwnerSeen = LocalDateTime.now();
            }
        } else {
            data.lastOwnerSeen = LocalDateTime.now();
        }

        data.dormant = config.getBoolean("dormant", false);

        try {
            data.moodTier = MoodTier.valueOf(config.getString("moodTier", "CARING"));
        } catch (IllegalArgumentException e) {
            data.moodTier = MoodTier.CARING;
        }

        try {
            data.customTone = MoodTier.valueOf(config.getString("customTone", "CARING"));
        } catch (IllegalArgumentException e) {
            data.customTone = MoodTier.CARING;
        }

        List<String> littleStrings = config.getStringList("littles");
        if (littleStrings.isEmpty()) {
            littleStrings = config.getStringList("wards");   // legacy fallback (pre-rename data)
        }
        List<UUID> littles = new ArrayList<>();
        for (String s : littleStrings) {
            try {
                littles.add(UUID.fromString(s));
            } catch (IllegalArgumentException e) {
                // skip malformed entries
            }
        }
        data.littles = littles;

        try {
            data.chestMode = ChestMode.valueOf(config.getString("chestMode", "INVENTORY_ONLY"));
        } catch (IllegalArgumentException e) {
            data.chestMode = ChestMode.INVENTORY_ONLY;
        }

        data.selectedChests = config.getStringList("selectedChests");
        data.houseJobs = new ArrayList<>(config.getStringList("houseJobs"));
        data.switches = new ArrayList<>(config.getStringList("switches"));
        data.homeAreaLines = new ArrayList<>(config.getStringList("homeArea"));
        data.homeAuto = config.getBoolean("homeAuto", true);
        data.homeAreaSeeded = config.getBoolean("homeAreaSeeded", false);
        data.farms = new ArrayList<>(config.getStringList("farms"));
        data.farmJobs = new ArrayList<>(config.getStringList("farmJobs"));
        data.trapHolds = new ArrayList<>(config.getStringList("trapHolds"));

        try {
            data.craftingMode = CraftingMode.valueOf(config.getString("craftingMode", "BASIC"));
        } catch (IllegalArgumentException e) {
            data.craftingMode = CraftingMode.BASIC;
        }

        data.blockOtherCaregivers = config.getBoolean("blockOtherCaregivers", false);
        data.pottyEscort = config.getBoolean("pottyEscort", false);
        data.chatEnabled = config.getBoolean("chatEnabled", true);
        data.accidentEncouragement = config.getBoolean("accidentEncouragement", false);
        data.pottyEncouragement = config.getBoolean("pottyEncouragement", true);

        try {
            data.chatRespondTo = ChatRespondTo.valueOf(config.getString("chatRespondTo", "OWNER"));
        } catch (IllegalArgumentException e) {
            data.chatRespondTo = ChatRespondTo.OWNER;
        }

        List<String> chatListedStrings = config.getStringList("chatListedPlayers");
        List<UUID> chatListedPlayers = new ArrayList<>();
        for (String s : chatListedStrings) {
            try {
                chatListedPlayers.add(UUID.fromString(s));
            } catch (IllegalArgumentException e) {
                // skip malformed entries
            }
        }
        data.chatListedPlayers = chatListedPlayers;

        try {
            data.chatTier = ChatTier.valueOf(config.getString("chatTier", "BASIC"));
        } catch (IllegalArgumentException e) {
            data.chatTier = ChatTier.BASIC;
        }

        data.followMode = config.getBoolean("followMode", false);
        data.seekEnabled = config.getBoolean("seekEnabled", true);
        data.diaperOrder = config.getInt("diaperOrder", 0);
        data.thickDiaperOrder = config.getInt("thickDiaperOrder", 0);
        data.oreMuted.addAll(config.getStringList("oreMuted"));
        data.buildPlan = config.getString("buildPlan", "");
        data.miningHelp = config.getBoolean("miningHelp", true);
        data.tidyChests = config.getBoolean("tidyChests", true);
        data.diaperChecks = config.getBoolean("diaperChecks", true);
        data.talksInLocal = config.getBoolean("talksInLocal", true);
        data.talksInGlobal = config.getBoolean("talksInGlobal", false);
        data.handWork = config.getBoolean("handWork", true);
        data.bedtimeEnabled = config.getBoolean("bedtimeEnabled", true);
        data.napsEnabled = config.getBoolean("napsEnabled", true);

        data.changeThreshold = config.getInt("changeThreshold", 70);
        data.feedThreshold = config.getInt("feedThreshold", 14);
        data.hydrationThreshold = config.getInt("hydrationThreshold", 30);

        @SuppressWarnings("unchecked")
        List<ItemStack> savedInv = (List<ItemStack>) config.getList("personalInventory");
        ItemStack[] inv = new ItemStack[18];
        if (savedInv != null) {
            for (int i = 0; i < Math.min(18, savedInv.size()); i++) {
                inv[i] = savedInv.get(i);
            }
        }
        data.personalInventory = inv;

        @SuppressWarnings("unchecked")
        List<ItemStack> savedBag = (List<ItemStack>) config.getList("workBag");
        ItemStack[] bag = new ItemStack[9];
        if (savedBag != null) {
            for (int i = 0; i < Math.min(9, savedBag.size()); i++) {
                bag[i] = savedBag.get(i);
            }
        }
        data.workBag = bag;

        Map<String, Boolean> cs = new HashMap<>();
        org.bukkit.configuration.ConfigurationSection csSec = config.getConfigurationSection("customSettings");
        if (csSec != null) {
            for (String key : csSec.getKeys(false)) {
                cs.put(key, csSec.getBoolean(key, false));
            }
        }
        data.customSettings = cs;

        // behavior maps — string keys deserialized back to UUID
        org.bukkit.configuration.ConfigurationSection bsSec = config.getConfigurationSection("behaviorScore");
        if (bsSec != null) {
            for (String k : bsSec.getKeys(false)) {
                try { data.behaviorScore.put(UUID.fromString(k), bsSec.getInt(k)); }
                catch (IllegalArgumentException ignored) {}
            }
        }
        org.bukkit.configuration.ConfigurationSection bstrSec = config.getConfigurationSection("behaviorStreak");
        if (bstrSec != null) {
            for (String k : bstrSec.getKeys(false)) {
                try { data.behaviorStreak.put(UUID.fromString(k), bstrSec.getInt(k)); }
                catch (IllegalArgumentException ignored) {}
            }
        }
        org.bukkit.configuration.ConfigurationSection plSec = config.getConfigurationSection("permissionLedger");
        if (plSec != null) data.permissionLedger.fromMap(plSec.getValues(false));
        org.bukkit.configuration.ConfigurationSection bldSec = config.getConfigurationSection("behaviorLastDecay");
        if (bldSec != null) {
            for (String k : bldSec.getKeys(false)) {
                try { data.behaviorLastDecay.put(UUID.fromString(k), bldSec.getLong(k)); }
                catch (IllegalArgumentException ignored) {}
            }
        }
        org.bukkit.configuration.ConfigurationSection pseSec = config.getConfigurationSection("pendingSummonExpiresAt");
        if (pseSec != null) {
            for (String k : pseSec.getKeys(false)) {
                try { data.pendingSummonExpiresAt.put(UUID.fromString(k), pseSec.getLong(k)); }
                catch (IllegalArgumentException ignored) {}
            }
        }
        org.bukkit.configuration.ConfigurationSection dcSec = config.getConfigurationSection("disciplineCooldowns");
        if (dcSec != null) {
            for (String littleKey : dcSec.getKeys(false)) {
                try {
                    UUID littleUuid = UUID.fromString(littleKey);
                    org.bukkit.configuration.ConfigurationSection inner = dcSec.getConfigurationSection(littleKey);
                    if (inner == null) continue;
                    Map<String, Long> littleMap = new HashMap<>();
                    for (String act : inner.getKeys(false)) littleMap.put(act, inner.getLong(act));
                    data.disciplineCooldowns.put(littleUuid, littleMap);
                } catch (IllegalArgumentException ignored) {}
            }
        }
        org.bukkit.configuration.ConfigurationSection pgSec = config.getConfigurationSection("praiseGraceUntil");
        if (pgSec != null) {
            for (String k : pgSec.getKeys(false)) {
                try { data.praiseGraceUntil.put(UUID.fromString(k), pgSec.getLong(k)); }
                catch (IllegalArgumentException ignored) {}
            }
        }
        org.bukkit.configuration.ConfigurationSection appSec = config.getConfigurationSection("activePersistentPunishments");
        if (appSec != null) {
            for (String littleKey : appSec.getKeys(false)) {
                try {
                    UUID littleUuid = UUID.fromString(littleKey);
                    List<String> list = appSec.getStringList(littleKey);
                    if (list != null) data.activePersistentPunishments.put(littleUuid, new ArrayList<>(list));
                } catch (IllegalArgumentException ignored) {}
            }
        }

        Map<UUID, Boolean> la = new HashMap<>();
        org.bukkit.configuration.ConfigurationSection laSec = config.getConfigurationSection("lockedArmor");
        if (laSec != null) {
            for (String key : laSec.getKeys(false)) {
                try {
                    la.put(UUID.fromString(key), laSec.getBoolean(key, false));
                } catch (IllegalArgumentException e) { /* skip malformed */ }
            }
        }
        data.lockedArmor = la;
        Map<UUID, String> pn = new HashMap<>();
        org.bukkit.configuration.ConfigurationSection pnSec = config.getConfigurationSection("petNames");
        if (pnSec != null) {
            for (String key : pnSec.getKeys(false)) {
                try {
                    String v = PetNames.store(PetNames.parse(pnSec.getString(key, "")));
                    if (!v.isEmpty()) pn.put(UUID.fromString(key), v);
                } catch (IllegalArgumentException e) { /* skip malformed */ }
            }
        }
        data.petNames = pn;
        Map<UUID, Integer> pit = new HashMap<>();
        org.bukkit.configuration.ConfigurationSection pitSec = config.getConfigurationSection("putInType");
        if (pitSec != null) {
            for (String key : pitSec.getKeys(false)) {
                try {
                    int t = pitSec.getInt(key, -1);
                    if (t >= 0 && t <= 3) pit.put(UUID.fromString(key), t);
                } catch (IllegalArgumentException e) { /* skip malformed */ }
            }
        }
        data.putInType = pit;
        Map<UUID, LaxRecord> lx = new HashMap<>();
        org.bukkit.configuration.ConfigurationSection lxSec = config.getConfigurationSection("laxDoses");
        if (lxSec != null) {
            for (String key : lxSec.getKeys(false)) {
                try {
                    org.bukkit.configuration.ConfigurationSection one = lxSec.getConfigurationSection(key);
                    if (one == null) continue;
                    LaxRecord rec = LaxRecord.fromValues(one.getList("doses"), one.getString("why", "PUNISHMENT"),
                            one.getLong("end", 0L), one.getLong("ended", 0L));
                    if (rec.doseCount() > 0) lx.put(UUID.fromString(key), rec);
                } catch (IllegalArgumentException e) { /* skip malformed */ }
            }
        }
        data.laxRecords = lx;

        data.lockedRoomBlocks = config.getStringList("lockedRoomBlocks");
        if (data.lockedRoomBlocks == null) data.lockedRoomBlocks = new ArrayList<>();

        org.bukkit.configuration.ConfigurationSection cicSec =
                config.getConfigurationSection("consecutiveInterruptedChanges");
        Map<UUID, Integer> cic = new HashMap<>();
        if (cicSec != null) {
            for (String k : cicSec.getKeys(false)) {
                try { cic.put(UUID.fromString(k), cicSec.getInt(k, 0)); }
                catch (IllegalArgumentException ignored) {}
            }
        }
        data.consecutiveInterruptedChanges = cic;

        org.bukkit.configuration.ConfigurationSection icrSec =
                config.getConfigurationSection("inChangeRefusal");
        Map<UUID, Boolean> icr = new HashMap<>();
        if (icrSec != null) {
            for (String k : icrSec.getKeys(false)) {
                try { icr.put(UUID.fromString(k), icrSec.getBoolean(k, false)); }
                catch (IllegalArgumentException ignored) {}
            }
        }
        data.inChangeRefusal = icr;

        org.bukkit.configuration.ConfigurationSection atSec =
                config.getConfigurationSection("armedThreats");
        Map<UUID, ArmedThreat> at = new HashMap<>();
        if (atSec != null) {
            for (String k : atSec.getKeys(false)) {
                org.bukkit.configuration.ConfigurationSection entry = atSec.getConfigurationSection(k);
                if (entry == null) continue;
                String capName = entry.getString("capName");
                long expiresAtMs = entry.getLong("expiresAtMs", 0L);
                if (capName == null || expiresAtMs <= System.currentTimeMillis()) continue; // skip expired
                try { at.put(UUID.fromString(k), new ArmedThreat(capName, expiresAtMs)); }
                catch (IllegalArgumentException ignored) {}
            }
        }
        data.armedThreats = at;

        return data;
    }

    // -------------------------------------------------------------------------
    // Getters and setters
    // -------------------------------------------------------------------------

    public UUID getNannyUUID() { return nannyUUID; }
    public void setNannyUUID(UUID nannyUUID) { this.nannyUUID = nannyUUID; }

    public UUID getOwnerUUID() { return ownerUUID; }
    public void setOwnerUUID(UUID ownerUUID) { this.ownerUUID = ownerUUID; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public String getSkinUrl() { return skinUrl; }
    public void setSkinUrl(String skinUrl) { this.skinUrl = skinUrl; }

    public int getCitizensNpcId() { return citizensNpcId; }
    public void setCitizensNpcId(int citizensNpcId) { this.citizensNpcId = citizensNpcId; }

    public String getHomeWorld() { return homeWorld; }
    public void setHomeWorld(String homeWorld) { this.homeWorld = homeWorld; }

    public double getHomeX() { return homeX; }
    public void setHomeX(double homeX) { this.homeX = homeX; }

    public double getHomeY() { return homeY; }
    public void setHomeY(double homeY) { this.homeY = homeY; }

    public double getHomeZ() { return homeZ; }
    public void setHomeZ(double homeZ) { this.homeZ = homeZ; }

    public int getHomeRadius() { return homeRadius; }
    /**
     * How far from her home point her home goes, for everything that asks "is this still home?"
     * or "how far may I look?". With a growing home area that is the reach of the area (never
     * less than the radius); with a fixed home it is the radius.
     */
    public int getHomeReach() { return homeAuto ? Math.max(homeRadius, homeReach) : homeRadius; }
    /** Kept up to date by the home scanner; not saved (it follows from the saved area). */
    public void setHomeReach(int reach, int cells) { this.homeReach = reach; this.homeReachCells = cells; }
    public int getHomeReachCells() { return homeReachCells; }
    public void setHomeRadius(int homeRadius) { this.homeRadius = homeRadius; }

    public boolean isHomeSet() { return homeSet; }
    public void setHomeSet(boolean homeSet) { this.homeSet = homeSet; }

    public Map<UUID, Long> getLeashedUntil() { return leashedUntil; }
    public void setLeashedUntil(Map<UUID, Long> leashedUntil) {
        this.leashedUntil = (leashedUntil != null) ? leashedUntil : new HashMap<>();
    }
    public boolean isLeashed(UUID littleUUID) {
        Long until = leashedUntil.get(littleUUID);
        return until != null && until > System.currentTimeMillis();
    }

    public String getLastWorld() { return lastWorld; }
    public void setLastWorld(String lastWorld) { this.lastWorld = lastWorld; }

    public double getLastX() { return lastX; }
    public void setLastX(double lastX) { this.lastX = lastX; }

    public double getLastY() { return lastY; }
    public void setLastY(double lastY) { this.lastY = lastY; }

    public double getLastZ() { return lastZ; }
    public void setLastZ(double lastZ) { this.lastZ = lastZ; }

    public LocalDateTime getLastOwnerSeen() { return lastOwnerSeen; }
    public void setLastOwnerSeen(LocalDateTime lastOwnerSeen) { this.lastOwnerSeen = lastOwnerSeen; }

    public boolean isDormant() { return dormant; }
    public void setDormant(boolean dormant) { this.dormant = dormant; }

    public MoodTier getMoodTier() { return moodTier; }
    public void setMoodTier(MoodTier moodTier) { this.moodTier = moodTier; }

    public MoodTier getCustomTone() {
        if (customTone == null || customTone == MoodTier.CUSTOM) return MoodTier.CARING;
        return customTone;
    }

    public void setCustomTone(MoodTier t) {
        this.customTone = (t == null || t == MoodTier.CUSTOM) ? MoodTier.CARING : t;
    }

    // Littles this Nanny looks after. (Renamed from the legacy getWards()/setWards() API.)
    public List<UUID> getLittles() { return littles; }
    public void setLittles(List<UUID> littles) { this.littles = littles; }

    /**
     * Returns this Nanny's relationship to the given speaker UUID. {@code null}
     * speaker is treated as VISITOR. Used by chat / AI / scoring code that
     * needs to branch on "who is talking to me".
     */
    public SpeakerRelationship relationshipOf(java.util.UUID speaker) {
        if (speaker == null) return SpeakerRelationship.VISITOR;
        boolean isOwner = ownerUUID != null && ownerUUID.equals(speaker);
        boolean isLittle = littles != null && littles.contains(speaker);
        // Owner who has also added themselves as a little is playing the LITTLE
        // role — treat as LITTLE so chat sentiment scoring and AI discipline
        // tags apply to them. Owner who is NOT in the littles list still reads
        // as OWNER (commands the Nanny, not the one being judged).
        if (isLittle) return SpeakerRelationship.LITTLE;
        if (isOwner) return SpeakerRelationship.OWNER;
        return SpeakerRelationship.VISITOR;
    }

    public ChestMode getChestMode() { return chestMode; }
    public void setChestMode(ChestMode chestMode) { this.chestMode = chestMode; }

    public List<String> getSelectedChests() { return selectedChests; }
    public void setSelectedChests(List<String> selectedChests) { this.selectedChests = selectedChests; }

    /** Encoded furnace work orders; never null. */
    public List<String> getHouseJobs() {
        if (houseJobs == null) houseJobs = new ArrayList<>();
        return houseJobs;
    }
    public void setHouseJobs(List<String> jobs) {
        this.houseJobs = jobs == null ? new ArrayList<>() : new ArrayList<>(jobs);
    }

    /** Encoded switch knowledge; never null. */
    public List<String> getSwitches() {
        if (switches == null) switches = new ArrayList<>();
        return switches;
    }
    public void setSwitches(List<String> switches) {
        this.switches = switches == null ? new ArrayList<>() : new ArrayList<>(switches);
    }

    /** Encoded farms she knows (one line each); never null. */
    public List<String> getFarms() {
        if (farms == null) farms = new ArrayList<>();
        return farms;
    }
    public void setFarms(List<String> farms) {
        this.farms = farms == null ? new ArrayList<>() : new ArrayList<>(farms);
    }

    /** Switch positions ("x,y,z") of the farms she keeps going; never null. */
    public List<String> getFarmJobs() {
        if (farmJobs == null) farmJobs = new ArrayList<>();
        return farmJobs;
    }
    public void setFarmJobs(List<String> jobs) {
        this.farmJobs = jobs == null ? new ArrayList<>() : new ArrayList<>(jobs);
    }

    /** Encoded trap holds (one line each); never null. */
    public List<String> getTrapHolds() {
        if (trapHolds == null) trapHolds = new ArrayList<>();
        return trapHolds;
    }
    public void setTrapHolds(List<String> lines) {
        this.trapHolds = lines == null ? new ArrayList<>() : new ArrayList<>(lines);
    }

    /** The furnace-work bag; never null, always 9 slots. */
    public ItemStack[] getWorkBag() {
        if (workBag == null || workBag.length != 9) {
            ItemStack[] fixed = new ItemStack[9];
            if (workBag != null) System.arraycopy(workBag, 0, fixed, 0, Math.min(9, workBag.length));
            workBag = fixed;
        }
        return workBag;
    }

    public CraftingMode getCraftingMode() { return craftingMode; }
    public void setCraftingMode(CraftingMode craftingMode) { this.craftingMode = craftingMode; }

    public boolean isBlockOtherCaregivers() { return blockOtherCaregivers; }
    public void setBlockOtherCaregivers(boolean blockOtherCaregivers) { this.blockOtherCaregivers = blockOtherCaregivers; }

    public boolean isPottyEscort() { return pottyEscort; }
    public void setPottyEscort(boolean value) { this.pottyEscort = value; }

    public boolean isChatEnabled() { return chatEnabled; }
    public void setChatEnabled(boolean chatEnabled) { this.chatEnabled = chatEnabled; }

    public boolean isAccidentEncouragement() { return accidentEncouragement; }
    public void setAccidentEncouragement(boolean v) { this.accidentEncouragement = v; }

    public boolean isPottyEncouragement() { return pottyEncouragement; }
    public void setPottyEncouragement(boolean v) { this.pottyEncouragement = v; }

    public ChatRespondTo getChatRespondTo() { return chatRespondTo; }
    public void setChatRespondTo(ChatRespondTo chatRespondTo) { this.chatRespondTo = chatRespondTo; }

    public List<UUID> getChatListedPlayers() { return chatListedPlayers; }
    public void setChatListedPlayers(List<UUID> chatListedPlayers) { this.chatListedPlayers = chatListedPlayers; }

    public ChatTier getChatTier() { return chatTier; }
    public void setChatTier(ChatTier chatTier) { this.chatTier = chatTier; }

    public boolean isFollowMode() { return followMode; }
    public void setFollowMode(boolean followMode) { this.followMode = followMode; }

    // -------------------------------------------------------------------------
    // Follow-mode tailing state (runtime only — deliberately NOT saved to disk)
    // -------------------------------------------------------------------------

    /** True while she is tailing the owner in follow mode. Defaults to true. */
    private volatile boolean tailing = true;
    /** False until the first follow-boundary check has established {@link #tailing}. */
    private volatile boolean tailingKnown = false;

    public boolean isTailing() { return tailing; }
    public boolean isTailingKnown() { return tailingKnown; }
    public void setTailing(boolean tailing) { this.tailing = tailing; this.tailingKnown = true; }
    /** Forgets the tailing state (follow mode turned off, or a fresh start). */
    public void clearTailing() { this.tailing = true; this.tailingKnown = false; }
    /** True when follow mode is on and she is actually tailing the owner. */
    public boolean isAwayFollowing() { return isFollowMode() && tailing; }

    // Runtime only (not saved): a supply she was just found to be out of. While it is
    // marked, the routine task that needs it stands down so it cannot block her other
    // work (a change she has no diaper for used to stop feeding and drinks entirely).
    private final java.util.Map<String, Long> outOfUntil = new java.util.concurrent.ConcurrentHashMap<>();
    public void markOutOf(String supply, long untilMs) { if (supply != null) outOfUntil.put(supply, untilMs); }
    public boolean isOutOf(String supply) {
        Long until = supply == null ? null : outOfUntil.get(supply);
        if (until == null) return false;
        if (System.currentTimeMillis() >= until) { outOfUntil.remove(supply); return false; }
        return true;
    }
    public void clearOutOf() { outOfUntil.clear(); }

    public int getChangeThreshold() { return changeThreshold; }
    public void setChangeThreshold(int v) { this.changeThreshold = v; }

    public int getFeedThreshold() { return feedThreshold; }
    public void setFeedThreshold(int v) { this.feedThreshold = v; }

    public int getHydrationThreshold() { return hydrationThreshold; }
    public void setHydrationThreshold(int v) { this.hydrationThreshold = v; }

    public ItemStack[] getPersonalInventory() {
        if (personalInventory == null) personalInventory = new ItemStack[18];
        return personalInventory;
    }
    public void setPersonalInventory(ItemStack[] inv) { this.personalInventory = inv; }

    public boolean isSeekEnabled() { return seekEnabled; }
    public void setSeekEnabled(boolean v) { this.seekEnabled = v; }
    /** Diapers still to make for the current order; never below 0. */
    public java.util.Set<String> getOreMuted() { return oreMuted; }
    public int getDiaperOrder() { return Math.max(0, diaperOrder); }
    public void setDiaperOrder(int v) { this.diaperOrder = Math.max(0, v); }
    /** Thick diapers still to make (asked for by name; made after the ordinary ones). */
    public int getThickDiaperOrder() { return Math.max(0, thickDiaperOrder); }
    public void setThickDiaperOrder(int v) { this.thickDiaperOrder = Math.max(0, v); }
    /** The build in progress, encoded (see BuildPlan); never null. */
    public String getBuildPlan() {
        if (buildPlan == null) buildPlan = "";
        return buildPlan;
    }
    public void setBuildPlan(String buildPlan) { this.buildPlan = buildPlan == null ? "" : buildPlan; }
    /** Whether she helps while the owner or a little is mining (vein, torches, warnings). */
    public boolean isMiningHelp() { return miningHelp; }
    public boolean isHomeAuto() { return homeAuto; }
    public boolean isHomeAreaSeeded() { return homeAreaSeeded; }
    public void setHomeAreaSeeded(boolean v) { this.homeAreaSeeded = v; }
    public void setHomeAuto(boolean v) { this.homeAuto = v; }
    public List<String> getHomeAreaLines() {
        if (homeAreaLines == null) homeAreaLines = new ArrayList<>();
        return homeAreaLines;
    }
    public void setHomeAreaLines(List<String> lines) {
        this.homeAreaLines = lines == null ? new ArrayList<>() : new ArrayList<>(lines);
    }
    public void setMiningHelp(boolean v) { this.miningHelp = v; }
    /** Whether she slowly tidies what is already in the chests when she has nothing else to do. */
    public boolean isTidyChests() { return tidyChests; }
    public void setTidyChests(boolean v) { this.tidyChests = v; }
    /** Whether she checks her littles' diapers now and then and finds out they need changing by checking. */
    public boolean isDiaperChecks() { return diaperChecks; }
    public void setDiaperChecks(boolean v) { this.diaperChecks = v; }
    public boolean isTalksInLocal() { return talksInLocal; }
    public void setTalksInLocal(boolean v) { this.talksInLocal = v; }
    public boolean isTalksInGlobal() { return talksInGlobal; }
    public void setTalksInGlobal(boolean v) { this.talksInGlobal = v; }
    /** Whether she works the farm by hand at home (picks ripe crops, takes honey). */
    public boolean isHandWork() { return handWork; }
    public void setHandWork(boolean v) { this.handWork = v; }
    public boolean isBedtimeEnabled() { return bedtimeEnabled; }
    public void setBedtimeEnabled(boolean v) { this.bedtimeEnabled = v; }
    public boolean isNapsEnabled() { return napsEnabled; }
    public void setNapsEnabled(boolean v) { this.napsEnabled = v; }

    public Map<String, Boolean> getCustomSettings() {
        if (customSettings == null) customSettings = new HashMap<>();
        return customSettings;
    }
    public void setCustomSettings(Map<String, Boolean> v) { this.customSettings = v; }

    public Map<UUID, Integer> getBehaviorScore() { return behaviorScore; }
    public Map<UUID, Integer> getBehaviorStreak() { return behaviorStreak; }
    public PermissionLedger getPermissionLedger() { return permissionLedger; }
    public ScoreReasons getScoreReasons() { return scoreReasons; }
    public Map<UUID, Long> getBehaviorLastDecay() { return behaviorLastDecay; }
    public Map<UUID, Long> getPendingSummonExpiresAt() { return pendingSummonExpiresAt; }
    public Map<UUID, Map<String, Long>> getDisciplineCooldowns() { return disciplineCooldowns; }

    /** Key prefix in the (saved) discipline stamps for "this punishment ended at"; never an action name. */
    private static final String ENDED_PREFIX = "ended:";
    /** When this punishment last ended for this little (ms), or null. Saved with the cooldown stamps. */
    public Long getPunishmentEndedAt(UUID little, String action) {
        Map<String, Long> m = little == null ? null : disciplineCooldowns.get(little);
        return m == null ? null : m.get(ENDED_PREFIX + action);
    }
    public void markPunishmentEnded(UUID little, String action, long atMs) {
        if (little == null || action == null) return;
        disciplineCooldowns.computeIfAbsent(little, k -> new HashMap<>()).put(ENDED_PREFIX + action, atMs);
        markDirty();
    }
    public Map<UUID, Long> getPraiseGraceUntil() { return praiseGraceUntil; }
    public Map<UUID, List<String>> getActivePersistentPunishments() { return activePersistentPunishments; }

    public Map<UUID, Boolean> getLockedArmor() {
        if (lockedArmor == null) lockedArmor = new HashMap<>();
        return lockedArmor;
    }
    public void setLockedArmor(Map<UUID, Boolean> v) { this.lockedArmor = v; }

    private Map<UUID, LaxRecord> getLaxRecordMap() {
        if (laxRecords == null) laxRecords = new HashMap<>();
        return laxRecords;
    }
    /** The laxative she gave this little in the current run, or null. */
    public LaxRecord getLaxRecord(UUID little) {
        return little == null ? null : getLaxRecordMap().get(little);
    }
    /** The record to write a new dose into (made when she has none). */
    public LaxRecord laxRecordFor(UUID little) {
        return getLaxRecordMap().computeIfAbsent(little, k -> new LaxRecord());
    }
    public void clearLaxRecord(UUID little) {
        if (little != null && getLaxRecordMap().remove(little) != null) markDirty();
    }

    private Map<UUID, Integer> getPutInTypeMap() {
        if (putInType == null) putInType = new HashMap<>();
        return putInType;
    }
    /** What she last put this little in (0 underwear .. 3 thick), or -1 when she has not put them in anything. */
    public int getPutInType(UUID little) {
        Integer t = little == null ? null : getPutInTypeMap().get(little);
        return t == null ? -1 : t;
    }
    /** She just put the little in this type (equip or change). Ends any "put them back" wish. */
    public void setPutInType(UUID little, int type) {
        if (little == null || type < 0 || type > 3) return;
        Integer old = getPutInTypeMap().put(little, type);
        restoreUntil.remove(little);
        if (old == null || old != type) markDirty();
    }
    /** She no longer holds the little to a type (underwear allowed, or CHANGE_SELF granted). */
    public void clearPutInType(UUID little) {
        if (little == null) return;
        restoreUntil.remove(little);
        if (getPutInTypeMap().remove(little) != null) markDirty();
    }
    /** After a broken rule: she wants the little back in what she chose until this time. */
    public void markRestore(UUID little, long untilMs) {
        if (little != null) restoreUntil.put(little, untilMs);
    }
    /** The type she wants to put the little back in right now, or -1 when she wants nothing. */
    public int restoreWanted(UUID little, long nowMs) {
        Long until = little == null ? null : restoreUntil.get(little);
        if (until == null) return -1;
        if (until <= nowMs) { restoreUntil.remove(little); return -1; }
        return getPutInType(little);
    }
    /** Stop wanting to put the little back (done, or nothing to put back). */
    // Runtime only: the lock a repeated self change sets on the protection she puts on.
    /** The delayed-change punishment per little: until when it runs. Kept in memory only (a restart ends it). */
    private final transient Map<UUID, Long> changeDelayUntil = new HashMap<>();
    public void startChangeDelay(UUID little, long untilMs) { if (little != null) changeDelayUntil.put(little, untilMs); }
    public boolean changeDelayActive(UUID little, long nowMs) {
        Long until = little == null ? null : changeDelayUntil.get(little);
        if (until == null) return false;
        if (until <= nowMs) { changeDelayUntil.remove(little); return false; }
        return true;
    }
    public void clearChangeDelay(UUID little) { if (little != null) changeDelayUntil.remove(little); }

    private final transient Map<UUID, Long> selfChangeLockUntil = new HashMap<>();
    public void lockSelfChange(UUID little, long untilMs) { if (little != null) selfChangeLockUntil.put(little, untilMs); }
    /** Milliseconds left of the timed self-change lock, 0 when none. */
    public long selfChangeLockMsLeft(UUID little, long nowMs) {
        Long until = little == null ? null : selfChangeLockUntil.get(little);
        return until == null ? 0L : Math.max(0L, until - nowMs);
    }
    public boolean selfChangeLocked(UUID little, long nowMs) {
        Long until = little == null ? null : selfChangeLockUntil.get(little);
        if (until == null) return false;
        if (until <= nowMs) { selfChangeLockUntil.remove(little); return false; }
        return true;
    }

    public void clearRestore(UUID little) {
        if (little != null) restoreUntil.remove(little);
    }

    public Map<UUID, String> getPetNamesMap() {
        if (petNames == null) petNames = new HashMap<>();
        return petNames;
    }
    /** What this Nanny calls the given little; "" when nothing was chosen. */
    public String getPetNames(UUID little) {
        if (little == null) return "";
        String v = getPetNamesMap().get(little);
        return v == null ? "" : v;
    }
    public void setPetNames(UUID little, String names) {
        if (little == null) return;
        if (names == null || names.isEmpty()) getPetNamesMap().remove(little);
        else getPetNamesMap().put(little, names);
    }

    public Map<UUID, Integer> getConsecutiveInterruptedChanges() {
        if (consecutiveInterruptedChanges == null) consecutiveInterruptedChanges = new HashMap<>();
        return consecutiveInterruptedChanges;
    }

    public Map<UUID, Boolean> getInChangeRefusal() {
        if (inChangeRefusal == null) inChangeRefusal = new HashMap<>();
        return inChangeRefusal;
    }

    public Map<UUID, ArmedThreat> getArmedThreats() {
        if (armedThreats == null) armedThreats = new HashMap<>();
        return armedThreats;
    }

    public List<String> getLockedRoomBlocks() {
        if (lockedRoomBlocks == null) lockedRoomBlocks = new ArrayList<>();
        return lockedRoomBlocks;
    }
    public void setLockedRoomBlocks(List<String> v) { this.lockedRoomBlocks = v; }
}
