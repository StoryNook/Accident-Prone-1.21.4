package com.storynook.nanny.tasks;

import com.storynook.Plugin;
import com.storynook.nanny.NannyCareEngine;
import com.storynook.nanny.NannyChatEngine;
import com.storynook.nanny.NannyData;
import com.storynook.nanny.NannyEntity;
import com.storynook.nanny.house.TrapService;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;

/**
 * Lets a little out of the trap she closed: when the time is up, when the
 * owner said so, or when the little has left the server. Walks to the lever
 * and flips it back. Priority 65: above the carry to a crib, below the carry
 * that is already under way.
 */
public final class TrapReleaseTask implements NannyTask {

    private final Plugin plugin;
    private final NannyCareEngine engine;

    public TrapReleaseTask(Plugin plugin, NannyCareEngine engine) {
        this.plugin = plugin;
        this.engine = engine;
    }

    @Override public String id() { return "trap_release"; }

    @Override public double actionRangeBlocks() { return 3.0; }

    private TrapService service() {
        return engine == null || engine.getManager() == null ? null : engine.getManager().getTrapService();
    }

    @Override
    public Candidate evaluate(NannyEntity nanny, NannyData data, Player little) {
        TrapService s = service();
        if (s == null || data == null || little == null) return null;
        s.ensureLoaded(data);
        TrapService.Hold hold = s.dueHold(data.getNannyUUID(), System.currentTimeMillis());
        if (hold == null) return null;
        World world = Bukkit.getWorld(hold.world);
        if (world == null) return null;
        Location target = world.getBlockAt(hold.x, hold.y, hold.z).getLocation().add(0.5, 0.5, 0.5);
        return new Candidate(65, little, target, this.id());
    }

    @Override
    public Result act(NannyEntity nanny, NannyData data, Player little) {
        TrapService s = service();
        if (s == null || data == null) return Result.DONE;
        TrapService.Hold hold = s.dueHold(data.getNannyUUID(), System.currentTimeMillis());
        if (hold == null) return Result.DONE;
        s.open(hold);
        Player held = Bukkit.getPlayer(hold.little);
        NannyChatEngine chat = engine.getManager().getChatEngine();
        if (held != null && chat != null) {
            chat.sayPlain(data, held, "Time's up, " + held.getName() + ". Out you come.");
        }
        return Result.DONE;
    }
}
