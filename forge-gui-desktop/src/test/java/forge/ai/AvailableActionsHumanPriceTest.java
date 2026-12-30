package forge.ai;

import forge.game.Game;
import forge.game.card.Card;
import forge.game.phase.PhaseType;
import forge.game.player.Player;
import forge.game.spellability.SpellAbility;
import forge.game.zone.ZoneType;
import forge.gamesimulationtests.util.PlayerControllerForTests;
import org.testng.AssertJUnit;
import org.testng.annotations.Test;

/**
 * A player's spell is priced with the sources that player may tap in the payment input, not with the ones the AI would
 * tap for itself; the AI's own payments are unchanged.
 */
public class AvailableActionsHumanPriceTest extends AITest {

    /** A seat played by a person (a controller that is not the AI's), in its own main phase. */
    private static Player playerSeat(Game game) {
        final Player p = game.getPlayers().get(0);
        p.dangerouslySetController(new PlayerControllerForTests(game, p, p.getLobbyPlayer()));
        game.getPhaseHandler().devModeSet(PhaseType.MAIN1, p);
        return p;
    }

    private static SpellAbility cast(Card card, Player player) {
        final SpellAbility sa = card.getFirstSpellAbility();
        sa.setActivatingPlayer(player);
        return sa;
    }

    @Test
    public void aPlayerAtThreeLifeTapsTheAncientTombTheAiDeclines() {
        Game game = initAndCreateGame();
        Player ai = game.getPlayers().get(1);
        ai.setLife(3, null);
        addCard("Ancient Tomb", ai);
        SpellAbility aiStone = cast(addCardToZone("Mind Stone", ai, ZoneType.Hand), ai);
        Player player = playerSeat(game);
        player.setLife(3, null);
        addCard("Ancient Tomb", player);
        Card stone = addCardToZone("Mind Stone", player, ZoneType.Hand);

        AssertJUnit.assertFalse("the AI at 3 life does not tap its Ancient Tomb for its own spell",
                ComputerUtilMana.canPayManaCost(aiStone, ai, 0, false));
        AssertJUnit.assertFalse("a player at 3 life is offered the spell the Tomb pays for",
                AvailableActions.offered(player, stone.getAllPossibleAbilities(player, true)).isEmpty());
        AssertJUnit.assertTrue("and it is affordable", AvailableActions.affordable(cast(stone, player), player));
        AssertJUnit.assertFalse("pricing a player's spell leaves the AI's own payment as it was",
                ComputerUtilMana.canPayManaCost(aiStone, ai, 0, false));
    }

    @Test
    public void aLandWhoseSecondManaAbilityCostsFivePaysWithItsFirst() {
        Game game = initAndCreateGame();
        Player player = playerSeat(game);
        addCard("Cascading Cataracts", player); // {T}: Add {C}. / {5}, {T}: Add five mana in any combination of colors.
        addCard("Wastes", player);
        Card stone = addCardToZone("Mind Stone", player, ZoneType.Hand);

        AssertJUnit.assertTrue("Cataracts' {C} and a Wastes pay {2}", AvailableActions.affordable(cast(stone, player), player));
    }
}
