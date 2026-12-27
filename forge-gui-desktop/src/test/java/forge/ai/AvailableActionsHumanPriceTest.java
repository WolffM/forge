package forge.ai;

import forge.game.Game;
import forge.game.ability.ApiType;
import forge.card.mana.ManaAtom;
import forge.game.card.Card;
import forge.game.mana.Mana;
import forge.game.phase.PhaseType;
import forge.game.player.Player;
import forge.game.spellability.SpellAbility;
import forge.game.zone.ZoneType;
import forge.gamesimulationtests.util.PlayerControllerForTests;
import org.testng.AssertJUnit;
import org.testng.annotations.DataProvider;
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
    /** forge-monkey 48737542923: Graven Cairns' {C} and a Mountain's {R} pay Incinerate's {1}{R}, a Shock in hand beside it. */
    @Test
    public void aFilterLandsPlainManaAndAMountainPayOneAndRed() {
        Game game = initAndCreateGame();
        Player player = playerSeat(game);
        addCard("Graven Cairns", player); // {T}: Add {C}. / {B/R}, {T}: Add {B}{B}, {B}{R}, or {R}{R}.
        addCard("Mountain", player);
        addCardToZone("Shock", player, ZoneType.Hand);
        Card incinerate = addCardToZone("Incinerate", player, ZoneType.Hand);

        AssertJUnit.assertTrue("Cairns' {C} and a Mountain pay {1}{R}", AvailableActions.affordable(cast(incinerate, player), player));
        AssertJUnit.assertFalse("a click on Incinerate is offered its spell",
                AvailableActions.offered(player, incinerate.getAllPossibleAbilities(player, true)).isEmpty());
    }

    /** undo-then-cast.jvm (run 48907729807): the Mountain's {R} floating, Graven Cairns' {C} pays the {1} of Incinerate. */
    @Test
    public void floatingRedAndAFilterLandsPlainManaPayOneAndRed() {
        Game game = initAndCreateGame();
        Player player = playerSeat(game);
        addCard("Graven Cairns", player);
        Card mountain = addCard("Mountain", player);
        mountain.setTapped(true);
        player.getManaPool().addMana(new Mana((byte) ManaAtom.RED, mountain, null, player));
        Card incinerate = addCardToZone("Incinerate", player, ZoneType.Hand);

        AssertJUnit.assertTrue("{R} floating and Cairns' {C} pay {1}{R}", AvailableActions.affordable(cast(incinerate, player), player));
        AssertJUnit.assertFalse("a click on Incinerate is offered its spell",
                AvailableActions.offered(player, incinerate.getAllPossibleAbilities(player, true)).isEmpty());
    }
    /** Genju of the Spires' "{2}: Enchanted Mountain becomes a 6/1", for {@code who}. */
    private static SpellAbility animation(Card genju, Player who) {
        for (SpellAbility sa : genju.getSpellAbilities()) {
            if (sa.getApi() == ApiType.Animate) {
                sa.setActivatingPlayer(who);
                return sa;
            }
        }
        throw new AssertionError("Genju of the Spires has no Animate ability");
    }

    /**
     * forge-monkey 51747943940 (m-2d6f3684d37e): two Mountains pay Genju of the Spires' {2}, the one it enchants among
     * them. The AI keeps that one out of its own payment (it would tap the creature it is making); a player may tap it.
     */
    @Test
    public void aPlayerTapsTheMountainGenjuEnchantsForItsOwnAnimation() {
        Game game = initAndCreateGame();
        Player ai = game.getPlayers().get(1);
        Card aiEnchanted = addCard("Mountain", ai);
        addCard("Mountain", ai);
        Card aiGenju = addCard("Genju of the Spires", ai);
        aiGenju.attachToEntity(aiEnchanted, null);
        Player player = playerSeat(game);
        Card enchanted = addCard("Mountain", player);
        addCard("Mountain", player);
        Card genju = addCard("Genju of the Spires", player);
        genju.attachToEntity(enchanted, null);

        AssertJUnit.assertFalse("the AI does not tap the Mountain its Genju enchants for the Genju's own {2}",
                ComputerUtilMana.canPayManaCost(animation(aiGenju, ai), ai, 0, false));
        AssertJUnit.assertTrue("two Mountains pay a player's Genju, the enchanted one among them",
                AvailableActions.affordable(animation(genju, player), player));
        AssertJUnit.assertFalse("a click on Genju is offered its animation",
                AvailableActions.offered(player, genju.getAllPossibleAbilities(player, true)).isEmpty());
        AssertJUnit.assertFalse("pricing a player's Genju leaves the AI's own payment as it was",
                ComputerUtilMana.canPayManaCost(animation(aiGenju, ai), ai, 0, false));
    }

    /** The forge-monkey's deck (Red Death): each spell it could hold beside Shock, untapped Cairns and Mountain paying Incinerate. */
    @DataProvider
    public Object[][] redDeathHands() {
        return new Object[][] {
            {"Magus of the Scroll"}, {"Mogg Fanatic"}, {"Rift Bolt"}, {"Tarfire"}, {"Shadow Guildmage"},
            {"Oona's Prowler"}, {"Dauthi Slayer"}, {"Fiery Temper"}, {"Sulfur Elemental"}, {"Incinerate"}, {"Shock"},
        };
    }

    @Test(dataProvider = "redDeathHands")
    public void graveCairnsAndAMountainPayIncinerateWhateverElseIsInHand(String other) {
        Game game = initAndCreateGame();
        Player player = playerSeat(game);
        addCard("Graven Cairns", player);
        addCard("Mountain", player);
        addCardToZone("Shock", player, ZoneType.Hand);
        addCardToZone(other, player, ZoneType.Hand);
        Card incinerate = addCardToZone("Incinerate", player, ZoneType.Hand);

        AssertJUnit.assertTrue("Cairns' {C} and a Mountain pay {1}{R} beside " + other,
                AvailableActions.affordable(cast(incinerate, player), player));
    }
}
