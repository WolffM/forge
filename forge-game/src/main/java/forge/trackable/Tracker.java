package forge.trackable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import com.google.common.collect.HashBasedTable;
import com.google.common.collect.Lists;
import com.google.common.collect.Table;

import forge.trackable.TrackableTypes.TrackableType;
import forge.util.ThreadUtil;

/**
 * Per-game lookup + change-coalescing ledger for {@link TrackableObject}s. Owned by the
 * game thread; every TrackableObject in an active game's view holds a reference to one
 * instance.
 *
 * <p><b>Object lookup.</b> Stores ({@link TrackableTypes.TrackableType}, id) → instance.
 * Used by deserialization to resolve {@code IdRef} stand-ins back to canonical objects.
 *
 * <p><b>Freeze model.</b> {@link #freeze()}/{@link #unfreeze()} bracket a region during
 * which {@link TrackableObject#set} queues changes rather than applying them. When the
 * freeze counter reaches zero, queued changes replay through {@code set} and may cascade
 * into consumer dirty-bit updates. Used to bundle the state changes of a multi-step
 * engine effect into a single coherent post-effect snapshot. {@link #flush()} drains the
 * queue without leaving the frozen state.
 *
 * <p><b>Thread safety.</b> The ledger belongs to the game thread, and nothing but the game
 * thread should freeze it, queue into it or drain it — the {@code unfreeze} replay walks
 * TrackableObjects and triggers consumer notifications, which from another thread corrupts
 * consumer dirty-bit state. The engine's own look-ahead breaks that rule today: the
 * {@code freeze(); checkStaticAbilities(…); clearDelayed(); unfreeze();} sequence of CR 601.3e
 * ({@code GameActionUtil.getAlternativeCosts}, {@code GameActionUtil.getOptionalCostValues},
 * {@code SpellAbilityRestriction.checkOtherRestrictions}, {@code TokenEffectBase},
 * {@code CountersPutEffect}) runs wherever its caller runs, and a GUI thread building a prompt
 * reaches it. Beside the game thread's own frozen region that cleared the game thread's queue
 * mid-replay and killed the game with
 * {@code NullPointerException: Cannot read field "object" because "change" is null}
 * (cardtable prod, 2026-11-29, twice). So:
 *
 * <ul>
 * <li>every mutation of the ledger is {@code synchronized} on this tracker, and the replay runs
 *     over a snapshot taken under that lock: a stray queue or clear from another thread can no
 *     longer hand the replay a null element or a stale {@code modCount};</li>
 * <li>a mutation from a thread that is not the game's is reported once per tracker with the
 *     offending stack ({@link #offGameThread}), and fails loudly when
 *     {@code -Dforge.tracker.strict=true} is set, which is how a test build names the writer.</li>
 * </ul>
 */
public class Tracker {
    /** Whether a ledger mutation off the game thread throws instead of being reported once. */
    private static final boolean STRICT = Boolean.getBoolean("forge.tracker.strict");

    /** Read without the lock by {@link TrackableObject#set} on every write; written under it. */
    private volatile int freezeCounter = 0;
    private final List<DelayedPropChange> delayedPropChanges = Lists.newArrayList();

    private final Table<TrackableType<?>, Integer, Object> objLookups = HashBasedTable.create();

    /** Whether this tracker has already reported a mutation from off the game thread. */
    private boolean reportedOffThread;

    public final boolean isFrozen() {
        return freezeCounter > 0;
    }

    public synchronized void freeze() {
        offGameThread("freeze");
        freezeCounter++;
    }

    // Note: objLookups exist on the tracker and not on the TrackableType because
    // TrackableType is global and Tracker is per game.
    @SuppressWarnings("unchecked")
    public <T> T getObj(TrackableType<T> type, Integer id) {
        return (T)objLookups.get(type, id);
    }

    public boolean hasObj(TrackableType<?> type, Integer id) {
        return objLookups.contains(type, id);
    }

    public <T> void putObj(TrackableType<T> type, Integer id, T val) {
        objLookups.put(type, id, val);
    }

    public void unfreeze() {
        final List<DelayedPropChange> replay;
        synchronized (this) {
            offGameThread("unfreeze");
            if (!isFrozen() || --freezeCounter > 0 || delayedPropChanges.isEmpty()) {
                return;
            }
            // The replay is its own list: a change queued or cleared from another thread while it
            // runs cannot null a slot out from under it, nor make its iterator read a torn list.
            replay = new ArrayList<>(delayedPropChanges);
            delayedPropChanges.clear();
        }
        //after being unfrozen, ensure all changes delayed during freeze are now applied
        for (final DelayedPropChange change : replay) {
            change.object.set(change.prop, change.value);
        }
    }

    public void flush() {
        // unfreeze and refreeze the tracker in order to flush current pending properties
        if (!isFrozen()) {
            return;
        }
        unfreeze();
        freeze();
    }

    public synchronized void addDelayedPropChange(final TrackableObject object, final TrackableProperty prop, final Object value) {
        offGameThread("addDelayedPropChange");
        delayedPropChanges.add(new DelayedPropChange(object, prop, value));
    }

    public synchronized void clearDelayed() {
        offGameThread("clearDelayed");
        delayedPropChanges.clear();
    }

    /**
     * Read-only peek at delayed property changes queued for a specific object.
     */
    public synchronized Map<TrackableProperty, Object> getDelayedPropsFor(TrackableObject obj) {
        if (delayedPropChanges.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<TrackableProperty, Object> result = new EnumMap<>(TrackableProperty.class);
        for (DelayedPropChange change : delayedPropChanges) {
            if (change.object == obj) {
                result.put(change.prop, change.value);
            }
        }
        return result;
    }

    /**
     * Reports a ledger mutation from a thread that is not the game's — the writer this ledger is
     * not built for. Once per tracker, with the writer's own stack, so a log says which call it
     * was; {@code -Dforge.tracker.strict=true} throws instead, which is how a test build turns
     * the next such write into a named failure rather than a game lost two turns later.
     */
    private void offGameThread(final String what) {
        if (ThreadUtil.isGameThread()) {
            return;
        }
        final String message = "Tracker." + what + " ran on " + Thread.currentThread().getName()
                + ", which is not the game thread: the engine's look-ahead (CR 601.3e) freezes and"
                + " clears the game thread's own ledger";
        if (STRICT) {
            throw new IllegalStateException(message);
        }
        if (reportedOffThread) {
            return;
        }
        reportedOffThread = true;
        new IllegalStateException(message).printStackTrace();
    }

    private class DelayedPropChange {
        private final TrackableObject object;
        private final TrackableProperty prop;
        private final Object value;
        private DelayedPropChange(final TrackableObject object0, final TrackableProperty prop0, final Object value0) {
            object = object0;
            prop = prop0;
            value = value0;
        }
        @Override public String toString() {
            return "Set " + prop + " of " + object + " to " + value;
        }
    }
}
