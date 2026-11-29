package forge.trackable;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.atomic.AtomicReference;

import org.testng.Assert;
import org.testng.annotations.Test;

/**
 * The tracker's delayed-change ledger under a second thread.
 *
 * <p>A production game died twice on 2026-11-29 with
 * {@code NullPointerException: Cannot read field "object" because "change" is null} at
 * {@code Tracker.unfreeze}, from {@code GameAction.checkStateEffects} on the game thread, and
 * each death cost the match everything since the turn began (the restore is lossy: until-end-of-turn
 * effects, the stack and triggers are gone). A plain {@code ArrayList} cannot hand a replay a null
 * element on one thread: the engine's own look-ahead ({@code GameActionUtil.getAlternativeCosts},
 * {@code AvailableActions.scan}) freezes the same tracker, queues into the same list and
 * {@code clearDelayed()}s it, and a GUI thread running that look-ahead while the game thread
 * replays is what nulls a slot out from under the replay's iterator — without a
 * ConcurrentModificationException, because {@code modCount} is not volatile and the element store
 * can be seen before it.
 *
 * <p>These tests drive that collision directly, the way the two threads do.
 */
public class TrackerFreezeRaceTest {

    /** A TrackableObject with nothing but a tracker and an id: the ledger's payload. */
    private static final class Probe extends TrackableObject {
        private static final long serialVersionUID = 1L;
        private Probe(final int id, final Tracker tracker) {
            super(id, tracker);
        }
    }

    private static final int ROUNDS = 400;
    private static final int QUEUED = 64;

    /**
     * The game thread's replay, beside a GUI thread's look-ahead clearing the same ledger: the
     * replay either applies a change or does not, and never reads a null out of the list.
     */
    @Test(timeOut = 120_000)
    public void aReplayBesideAForeignClearNeverReadsANullChange() throws Exception {
        final AtomicReference<Throwable> died = new AtomicReference<>();
        final CyclicBarrier both = new CyclicBarrier(2);
        final CountDownLatch done = new CountDownLatch(1);
        final Tracker tracker = new Tracker();
        final Probe probe = new Probe(1, tracker);

        // The look-ahead: freeze, queue, clearDelayed, unfreeze — GameActionUtil.getAlternativeCosts'
        // own sequence (CR 601.3e), run off the game thread.
        final Thread lookAhead = new Thread(() -> {
            try {
                for (int round = 0; round < ROUNDS; round++) {
                    both.await();
                    tracker.freeze();
                    for (int i = 0; i < QUEUED; i++) {
                        tracker.addDelayedPropChange(probe, TrackableProperty.Name, "look-" + i);
                    }
                    tracker.clearDelayed();
                    tracker.unfreeze();
                }
            } catch (final Throwable t) {
                died.compareAndSet(null, t);
            } finally {
                done.countDown();
            }
        }, "look-ahead");
        lookAhead.setDaemon(true);
        lookAhead.start();

        try {
            for (int round = 0; round < ROUNDS; round++) {
                tracker.freeze();
                for (int i = 0; i < QUEUED; i++) {
                    tracker.addDelayedPropChange(probe, TrackableProperty.Name, "game-" + i);
                }
                both.await();
                tracker.unfreeze();
                tracker.clearDelayed();
            }
        } catch (final Throwable t) {
            died.compareAndSet(null, t);
        }

        done.await();
        if (died.get() != null) {
            Assert.fail("the tracker's ledger broke under a second thread: " + died.get(), died.get());
        }
    }

    /** Two threads queuing into one frozen ledger: every change they queued replays, none is null. */
    @Test(timeOut = 120_000)
    public void everyChangeTwoThreadsQueueSurvivesTheReplay() throws Exception {
        final AtomicReference<Throwable> died = new AtomicReference<>();
        for (int round = 0; round < ROUNDS; round++) {
            final Tracker tracker = new Tracker();
            final Probe probe = new Probe(1, tracker);
            tracker.freeze();
            final CyclicBarrier go = new CyclicBarrier(2);
            final Thread other = new Thread(() -> {
                try {
                    go.await();
                    for (int i = 0; i < QUEUED; i++) {
                        tracker.addDelayedPropChange(probe, TrackableProperty.Name, "other-" + i);
                    }
                } catch (final Throwable t) {
                    died.compareAndSet(null, t);
                }
            }, "other-queuer");
            other.setDaemon(true);
            other.start();
            go.await();
            for (int i = 0; i < QUEUED; i++) {
                tracker.addDelayedPropChange(probe, TrackableProperty.Name, "mine-" + i);
            }
            other.join();
            final int queued = tracker.getDelayedPropsFor(probe).isEmpty() ? 0 : 1;
            Assert.assertEquals(queued, 1, "a frozen ledger holds what was queued");
            try {
                tracker.unfreeze();
            } catch (final Throwable t) {
                died.compareAndSet(null, t);
            }
        }
        if (died.get() != null) {
            Assert.fail("two threads queuing into one ledger broke it: " + died.get(), died.get());
        }
    }
}
