package forge.ai.simulation;

import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

import com.google.common.eventbus.Subscribe;

import forge.ai.AITest;
import forge.game.Game;
import forge.game.GameState;
import forge.game.event.GameEventPlayerLivesChanged;
import forge.game.player.Player;

/**
 * A game's text is the whole truth about each player's life total, on a restore and on a scenario's start alike:
 * the total is put on as written, never gained or lost to, so a static or replacement on the board it makes cannot
 * refuse or change it, no life trigger runs, no event fires and no "this turn" count moves.
 */
public class GameStateTotalsTest extends AITest {

    /** A text applied on the calling thread, as {@link GameState#applyToGame} does on the game's. */
    private static final class Text extends GameState {
        Text(final boolean restore, final String... lines) {
            setRestore(restore);
            parse(List.of(lines));
        }

        void apply(final Game game) {
            applyGameOnThread(game);
        }
    }

    /** Every life change the game announces while a text applies. */
    public static final class LifeEvents {
        final List<GameEventPlayerLivesChanged> seen = new ArrayList<>();

        @Subscribe
        public void on(final GameEventPlayerLivesChanged e) {
            seen.add(e);
        }
    }

    @DataProvider(name = "restoreOrStart")
    public Object[][] restoreOrStart() {
        return new Object[][] { { true }, { false } };
    }

    private LifeEvents apply(final Game game, final Text text) {
        final LifeEvents events = new LifeEvents();
        game.subscribeToEvents(events);
        text.apply(game);
        return events;
    }

    @Test(dataProvider = "restoreOrStart")
    public void aCantGainStaticOnAnEarlierSeatDoesNotRefuseTheTotal(final boolean restore) {
        final Game game = initAndCreateGame();
        final Player p1 = game.getPlayers().get(1);
        assertEquals(p1.getLife(), 20);

        // Seat 0's board is made before seat 1's total is put on: Sunspine Lynx's "Players can't gain life" is already out.
        apply(game, new Text(restore, "turn=2", "activeplayer=p1", "activephase=MAIN1",
                "p0life=20", "p0battlefield=Sunspine Lynx", "p1life=30"));

        assertEquals(p1.getLife(), 30, "seat 1's total as the text says it, Lynx or not");
        assertEquals(p1.getView().getLife(), 30, "and as the view shows it");
        assertEquals(p1.getLifeGainedThisTurn(), 0, "a total put on is not life gained");
    }

    @Test(dataProvider = "restoreOrStart")
    public void aTotalPutOnIsNotGainedOrLostAndAnnouncesNothing(final boolean restore) {
        final Game game = initAndCreateGame();
        final Player p0 = game.getPlayers().get(0);
        final Player p1 = game.getPlayers().get(1);

        final LifeEvents events = apply(game, new Text(restore, "turn=2", "activeplayer=p1", "activephase=MAIN1",
                "p0life=13", "p1life=30"));

        assertEquals(p0.getLife(), 13);
        assertEquals(p1.getLife(), 30);
        assertEquals(p0.getLifeLostThisTurn(), 0, "a total put on is not life lost");
        assertEquals(p1.getLifeGainedThisTurn(), 0, "a total put on is not life gained");
        assertEquals(p1.getLifeGainedTimesThisTurn(), 0);
        assertEquals(events.seen.size(), 0, "no life change is announced: " + events.seen);
    }

    @Test(dataProvider = "restoreOrStart")
    public void aTotalBelowOneIsPutOnAfterTheStateCheckWithNoLifeLostTrigger(final boolean restore) {
        final Game game = initAndCreateGame();
        final Player p0 = game.getPlayers().get(0);
        final Player p1 = game.getPlayers().get(1);

        // A negative total is put on after the state-based check (a puzzle may start there); Exquisite Blood
        // ("Whenever an opponent loses life, you gain that much life") must not see it as 22 life lost.
        final LifeEvents events = apply(game, new Text(restore, "turn=2", "activeplayer=p1", "activephase=MAIN1",
                "p0life=20", "p0battlefield=Exquisite Blood", "p1life=-2"));

        assertEquals(p1.getLife(), -2);
        assertEquals(p1.getLifeLostThisTurn(), 0, "a total put on is not life lost");
        assertEquals(events.seen.size(), 0, "no life change is announced: " + events.seen);
        assertEquals(game.getTriggerHandler().getWaitingTriggerCount(), 0, "no LifeLost trigger waits");
        assertTrue(game.getStack().isEmpty(), "no LifeLost trigger is on the stack");
        assertEquals(p0.getLife(), 20);
    }
}
