package com.storynook.nanny.tasks;

import com.storynook.Plugin;
import com.storynook.debug.TestEvents;
import com.storynook.nanny.NannyCareEngine;
import com.storynook.nanny.NannyChatEngine;
import com.storynook.nanny.NannyData;
import com.storynook.nanny.NannyEntity;
import com.storynook.nanny.NannyNavigator;
import com.storynook.nanny.house.HouseWork;
import com.storynook.nanny.mining.MineHelp;
import com.storynook.nanny.mining.MiningPolicy;
import org.bukkit.Bukkit;
import org.bukkit.Effect;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.Collection;
import java.util.UUID;

/**
 * Background task: dig out the rest of an ore vein the player she is helping
 * has started. Priority 50 — above restocking and furnace work, below every
 * care task. One block per {@link #act}; the next {@link #evaluate} offers the
 * next block. The queue itself lives in {@link MineHelp}.
 *
 * <p>She asks other plugins' permission first: a break event is fired in the
 * name of the player she helps, and a cancelled one means she leaves the block.
 */
public final class MineHelpTask implements NannyTask {

    private static final double MAX_DISTANCE = 32.0;

    private final NannyCareEngine engine;
    @SuppressWarnings("unused")
    private final Plugin plugin;

    public MineHelpTask(Plugin plugin, NannyCareEngine engine) {
        this.plugin = plugin;
        this.engine = engine;
    }

    @Override
    public String id() {
        return "mine_help";
    }

    @Override
    public double actionRangeBlocks() {
        return 4.0;
    }

    private MineHelp mineHelp() {
        return engine == null || engine.getManager() == null ? null : engine.getManager().getMineHelp();
    }

    @Override
    public Candidate evaluate(NannyEntity nanny, NannyData data, Player little) {
        if (!com.storynook.nanny.mining.MineHelp.VEIN_DIGGING) return null; // held back for a later release
        if (nanny == null || data == null || little == null || !data.isMiningHelp()) return null;
        MineHelp mh = mineHelp();
        if (mh == null) return null;
        UUID id = data.getNannyUUID();
        if (mh.next(id) == null) return null;
        Location here = nanny.getLocation();
        if (here == null || here.getWorld() == null) return null;
        World world = here.getWorld();

        MineHelp.Queued q;
        Block block = null;
        while ((q = mh.next(id)) != null) {
            if (!q.player().equals(little.getUniqueId())) return null;
            if (!q.world().equals(world.getName())) { mh.clear(id); return null; }
            String type = MineHelp.typeAt(world, q.x(), q.y(), q.z());
            if (type == null || !MiningPolicy.sameVein(type, q.ore())) { mh.done(id, q); continue; }
            Block b = world.getBlockAt(q.x(), q.y(), q.z());
            if (b.getLocation().add(0.5, 0.5, 0.5).distance(here) > MAX_DISTANCE) { mh.done(id, q); continue; }
            block = b;
            break;
        }
        if (block == null) return null;

        long now = System.currentTimeMillis();
        NannyChatEngine chat = engine.getManager().getChatEngine();
        if (mh.pickFor(data, q.ore()) == null) {
            if (chat != null && mh.mayRemarkNoPick(id, now)) {
                chat.sayPlain(data, little, mh.hasAnyPickaxe(data)
                        ? "I'd dig that out for you if I had a pickaxe that could."
                        : "I'd help dig if I had a pickaxe. You can put one in my supplies.");
            }
            mh.clear(id);
            return null;
        }
        HouseWork hw = engine.getManager().getHouseWork();
        if (hw != null && hw.bagFreeItems(data) <= 0) {
            if (chat != null && mh.mayRemarkBagFull(id, now)) {
                chat.sayPlain(data, little, "My bag is full. Take some of it off me and I'll keep digging.");
            }
            mh.clear(id);
            return null;
        }
        return new Candidate(50, little, block.getLocation().add(0.5, 0.5, 0.5), id());
    }

    @Override
    public Result act(NannyEntity nanny, NannyData data, Player little) {
        MineHelp mh = mineHelp();
        if (mh == null || data == null) return Result.DONE;
        UUID id = data.getNannyUUID();
        try {
            return dig(mh, nanny, data, little, id);
        } catch (RuntimeException e) {
            mh.setFiring(false);
            mh.clear(id);
            return Result.DONE;
        }
    }

    private Result dig(MineHelp mh, NannyEntity nanny, NannyData data, Player little, UUID id) {
        MineHelp.Queued q = mh.next(id);
        if (q == null) return Result.DONE;
        World world = Bukkit.getWorld(q.world());
        String type = MineHelp.typeAt(world, q.x(), q.y(), q.z());
        if (type == null || !MiningPolicy.sameVein(type, q.ore())) {
            mh.done(id, q);
            return Result.DONE;
        }
        Block block = world.getBlockAt(q.x(), q.y(), q.z());
        Player helped = Bukkit.getPlayer(q.player());
        if (helped == null) helped = little;
        ItemStack pick = mh.pickFor(data, q.ore());
        if (pick == null) {
            mh.clear(id);
            return Result.DONE;
        }

        // Ask other plugins (claims, protection) first, in the name of the player she helps.
        BlockBreakEvent breakEvent = new BlockBreakEvent(block, helped);
        mh.setFiring(true);
        try {
            Bukkit.getPluginManager().callEvent(breakEvent);
        } finally {
            mh.setFiring(false);
        }
        if (breakEvent.isCancelled()) {
            mh.done(id, q);
            return Result.DONE;
        }

        Collection<ItemStack> drops = block.getDrops(pick);
        world.playEffect(block.getLocation(), Effect.STEP_SOUND, block.getType());
        block.setType(Material.AIR);
        HouseWork hw = engine.getManager().getHouseWork();
        Location feet = nanny.getLocation();
        int total = 0;
        for (ItemStack drop : drops) {
            if (drop == null || drop.getAmount() <= 0) continue;
            total += drop.getAmount();
            int put = hw == null ? 0 : hw.addToBag(data, drop);
            int rest = drop.getAmount() - put;
            if (rest > 0 && feet != null) {
                ItemStack left = drop.clone();
                left.setAmount(rest);
                world.dropItemNaturally(feet, left);
            }
        }
        wear(mh, data, pick, little);
        nanny.faceLocation(block.getLocation().add(0.5, 0.5, 0.5));
        if (TestEvents.isEnabled()) {
            TestEvents.event("nanny_mine", little.getName(),
                    "ore", q.ore(),
                    "at", q.x() + "," + q.y() + "," + q.z(),
                    "drops", String.valueOf(total));
        }
        mh.done(id, q);

        if (mh.next(id) == null) {
            NannyChatEngine chat = engine.getManager().getChatEngine();
            if (chat != null) {
                chat.speakIfNearby(little, "mining_vein_done", "mining_vein", 20_000L,
                        NannyChatEngine.PRI_CARE);
            }
            if (data.isAwayFollowing()) {
                NannyNavigator nav = engine.getManager().getNavigator(id);
                if (nav != null) nav.setFollowTarget(little);
            }
        }
        return Result.DONE;
    }

    /** One point of wear; the pickaxe is removed and she says so when it breaks. */
    private void wear(MineHelp mh, NannyData data, ItemStack pick, Player little) {
        ItemMeta meta = pick.getItemMeta();
        if (!(meta instanceof Damageable dmg)) return;
        int damage = dmg.getDamage() + 1;
        int max = pick.getType().getMaxDurability();
        if (max > 0 && damage >= max) {
            mh.removeStack(data, pick);
            NannyChatEngine chat = engine.getManager().getChatEngine();
            if (chat != null) chat.sayPlain(data, little, "My pickaxe just broke.");
            return;
        }
        dmg.setDamage(damage);
        pick.setItemMeta(meta);
        data.markDirty();
    }
}
