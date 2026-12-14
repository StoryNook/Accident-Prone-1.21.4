package com.storynook.nanny.tasks;

import com.storynook.Event_Listeners.Changing;
import com.storynook.nanny.CareRequest;
import com.storynook.nanny.NannyData;
import com.storynook.nanny.NannyEntity;
import java.util.UUID;
import org.bukkit.entity.Player;

/**
 * One-off task injected when a little asks for a drink, food or a change. It wraps the
 * normal care task (which does the real work) at priority 95 so the request is carried out
 * even when the little's need is not high enough for the task to fire by itself.
 *
 * <p>The arbiter keeps a transient task until its TTL runs out, so this task remembers
 * that it has finished and stops offering itself; otherwise one request would repeat.
 */
public final class RequestedCareTask implements NannyTask {

    private static final int MAX_RETRIES = 3;

    private final UUID boundNannyUUID;
    private final UUID boundLittleUUID;
    private final CareRequest.Kind kind;
    private final NannyTask delegate;
    private volatile boolean finished;
    private boolean started;
    private int retries;

    public RequestedCareTask(UUID boundNannyUUID, UUID boundLittleUUID, CareRequest.Kind kind, NannyTask delegate) {
        this.boundNannyUUID = boundNannyUUID;
        this.boundLittleUUID = boundLittleUUID;
        this.kind = kind;
        this.delegate = delegate;
    }

    @Override
    public String id() { return "requested_" + kind.name().toLowerCase(java.util.Locale.ROOT); }

    @Override
    public Candidate evaluate(NannyEntity nanny, NannyData data, Player little) {
        if (finished || !little.getUniqueId().equals(boundLittleUUID)) return null;
        // Only the Nanny who was asked acts on it, not every Nanny near this little.
        if (boundNannyUUID != null && (data == null || !boundNannyUUID.equals(data.getNannyUUID()))) return null;
        return new Candidate(95, little, little.getLocation(), id());
    }

    @Override
    public Result act(NannyEntity nanny, NannyData data, Player little) {
        if (finished) return Result.DONE;
        if (started && kind == CareRequest.Kind.CHANGE
                && !Changing.isNannyChangeInProgress(little.getUniqueId())) {
            finished = true; // the timed change has run its course
            return Result.DONE;
        }
        Result r = delegate.act(nanny, data, little);
        started = true;
        if (r == Result.DONE || r == Result.FAIL_GIVEUP) {
            finished = true;
        } else if (r == Result.FAIL_RETRY && ++retries >= MAX_RETRIES) {
            finished = true;
            return Result.DONE;
        }
        return r;
    }

    @Override
    public double actionRangeBlocks() { return delegate.actionRangeBlocks(); }

    @Override
    public long failureCooldownMs() { return delegate.failureCooldownMs(); }
}
