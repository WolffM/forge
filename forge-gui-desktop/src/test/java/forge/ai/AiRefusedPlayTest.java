package forge.ai;

import static org.testng.AssertJUnit.assertEquals;
import static org.testng.AssertJUnit.assertFalse;
import static org.testng.AssertJUnit.assertNotNull;
import static org.testng.AssertJUnit.assertTrue;

import java.util.List;

import org.testng.annotations.Test;

import forge.game.Game;
import forge.game.card.Card;
import forge.game.phase.PhaseType;
import forge.game.player.Player;
import forge.game.spellability.SpellAbility;
import forge.game.zone.ZoneType;

/**
 * A play the AI could not make this turn is not chosen again this turn, however the AI came to choose it.
 *
 * cardtable#356 (forge-monkey run 49082416191, m-4bf452e03c8e): the Living End AI went silent for 60 to 107 s at every
 * priority of its opponent's turn. Its deck rules ({@code ComboPlan.massReanimationRuling}) said PLAY to Colossal
 * Skyturtle's Channel as fuel, and a PLAY skipped {@code canPlayAndPayFor}, so neither the legality check nor the memory of
 * a failed cast ({@code hasFailedToCast}) was asked. With nothing in its graveyard to target the Channel was refused
 * ("no legal targets") and remembered, then chosen again and refused again, 999 times a priority until
 * {@code PhaseHandler.mainLoopStep} gave up: each time a priority event, a game state stash and a last-state copy. And
 * because {@code playChosenSpellAbility} said it had played, the game took it for an action (CR 117.3c) and gave the
 * opponent priority again for nothing. The same happened with Shardless Agent and Violent Outburst under Blood Moon.
 */
public class AiRefusedPlayTest extends AITest {

    private static final String CHANNEL = "Channel — {2}{G}";

    private static final Object[] LIVING_END_LIBRARY = { "Living End", 3, "Violent Outburst", 3, "Shardless Agent", 3,
            "Street Wraith", 3, "Architects of Will", 3, "Curator of Mysteries", 3, "Forest", 4 };

    private static final class Fixture {
        final Player ai;
        final PlayerControllerAi pc;
        final SpellAbility channel;

        Fixture(final Player ai, final SpellAbility channel) {
            this.ai = ai;
            this.pc = (PlayerControllerAi) ai.getController();
            this.channel = channel;
        }
    }

    /**
     * A Living End deck in the AI's library, three Forests, Colossal Skyturtle in hand and an empty graveyard, in the
     * opponent's turn: its Channel ({2}{G}, discard it: return target card from your graveyard) is fuel the deck wants
     * and can pay for, with nothing to target.
     */
    private Fixture fixture() {
        final Game game = initAndCreateGame();
        final Player opp = game.getPlayers().get(0);
        final Player ai = game.getPlayers().get(1);
        for (int i = 0; i < LIVING_END_LIBRARY.length; i += 2) {
            for (int n = 0; n < (Integer) LIVING_END_LIBRARY[i + 1]; n++) {
                addCardToZone((String) LIVING_END_LIBRARY[i], ai, ZoneType.Library);
            }
        }
        fillLibrary(opp, 20);
        addCards("Forest", 3, ai);
        final Card turtle = addCardToZone("Colossal Skyturtle", ai, ZoneType.Hand);
        game.getPhaseHandler().devModeSet(PhaseType.MAIN1, opp);
        game.getAction().checkStateEffects(true);

        assertTrue("the test needs an AI controller", ai.getController() instanceof PlayerControllerAi);
        assertTrue("harness: the AI must read its deck as mass reanimation",
                ((PlayerControllerAi) ai.getController()).getAi().deckPlan(ai).combos.isMassReanimationDeck(ai));
        assertEquals("harness: nothing in the graveyard to target", 0, ai.getCardsIn(ZoneType.Graveyard).size());
        final SpellAbility channel = findSAWithPrefix(turtle.getAllPossibleAbilities(ai, true), CHANNEL);
        assertNotNull("harness: the Channel that returns a card from the graveyard", channel);
        return new Fixture(ai, channel);
    }

    private static boolean names(final List<SpellAbility> chosen, final SpellAbility sa) {
        if (chosen == null) {
            return false;
        }
        for (final SpellAbility c : chosen) {
            if (AiController.castKey(c).equals(AiController.castKey(sa))) {
                return true;
            }
        }
        return false;
    }

    @Test
    public void aPlayRefusedThisTurnIsNotChosenAgain() {
        final Fixture f = fixture();

        final List<SpellAbility> first = f.pc.chooseSpellAbilityToPlay();
        assertTrue("harness: the deck rules choose the Channel as fuel, got " + first, names(first, f.channel));

        final boolean played = f.pc.playChosenSpellAbility(first.get(0));
        assertFalse("a play that went nowhere is not reported as played (CR 117.3c: no priority again for it)", played);
        assertTrue("remembered as failed", f.pc.getAi().hasFailedToCast(f.channel));
        assertEquals("the Skyturtle is still in hand", 1, f.ai.getCardsIn(ZoneType.Hand).size());

        final List<SpellAbility> again = f.pc.chooseSpellAbilityToPlay();
        assertFalse("chosen again after it was refused: " + again, names(again, f.channel));
    }

    @Test
    public void oneRefusedPlayCostsOnePriorityNotNineHundredNinetyNine() {
        final Fixture f = fixture();

        // PhaseHandler.mainLoopStep's loop for one priority: choose, play, until the AI passes (999 at the most)
        int choices = 0;
        for (; choices < 999; choices++) {
            final List<SpellAbility> chosen = f.pc.chooseSpellAbilityToPlay();
            if (chosen == null || chosen.isEmpty()) {
                break;
            }
            for (final SpellAbility sa : chosen) {
                f.pc.playChosenSpellAbility(sa);
            }
        }
        assertTrue("the AI chose " + choices + " times in one priority", choices <= 1);
    }
}
