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

    /** {@link #playerSeat} in its own second main phase, after combat. */
    private static Player playerSeatAfterCombat(Game game) {
        final Player p = playerSeat(game);
        game.getPhaseHandler().devModeSet(PhaseType.MAIN2, p);
        return p;
    }

    private static Card untapped(Card c) {
        c.setSickness(false);
        return c;
    }

    private static Card tapped(Card c) {
        c.setTapped(true);
        return c;
    }

    /** Wall of Roots with its once-a-turn "Put a -0/-1 counter on this creature: Add {G}" already used. */
    private Card spentWallOfRoots(Player p) {
        final Card wall = untapped(addCard("Wall of Roots", p));
        for (SpellAbility ma : wall.getManaAbilities()) {
            ma.setActivatingPlayer(p);
            wall.addAbilityActivated(ma);
        }
        return wall;
    }

    /**
     * forge-monkey 52590166386 (m-73f4c6d7c1e6, release v0.97.0): after combat, with {G} floating from Wall of Roots,
     * the untapped Wall and Strangleroot Geist convoke the rest of Chord of Calling's {G}{G}{G} (X = 0). The AI's own
     * convoke keeps a creature with a mana ability out, and in its own turn a likely blocker, so it prices the spell
     * unaffordable; a player may tap either in the payment input.
     */
    @Test
    public void floatingGreenAndTwoUntappedCreaturesConvokeChordOfCalling() {
        Game game = initAndCreateGame();
        Player ai = game.getPlayers().get(1);
        untapped(addCard("Western Paladin", ai));
        Player player = playerSeatAfterCombat(game);
        tapped(addCard("Birds of Paradise", player));
        tapped(addCard("Ignoble Hierarch", player));
        tapped(addCard("Overgrown Tomb", player));
        Card wall = spentWallOfRoots(player);
        untapped(addCard("Strangleroot Geist", player));
        player.getManaPool().addMana(new Mana((byte) ManaAtom.GREEN, wall, null, player));
        Card chord = addCardToZone("Chord of Calling", player, ZoneType.Hand);

        AssertJUnit.assertTrue("{G} floating, Wall of Roots and Strangleroot Geist pay Chord of Calling with X = 0",
                AvailableActions.affordable(cast(chord, player), player));
        AssertJUnit.assertFalse("a click on Chord of Calling is offered its spell",
                AvailableActions.offered(player, chord.getAllPossibleAbilities(player, true)).isEmpty());
        AssertJUnit.assertTrue("the highlight lights it", AvailableActions.collectActionable(player, 5000).contains(chord.getView()));
        AssertJUnit.assertTrue("pricing it convokes nothing for real", cast(chord, player).getTappedForConvoke().isEmpty()
                && !wall.isTapped());
    }

    /** Three untapped creatures, in a player's own turn after combat with the opponent's creatures able to attack back, convoke {G}{G}{G}. */
    @Test
    public void aPlayersLikelyBlockersConvoke() {
        Game game = initAndCreateGame();
        Player ai = game.getPlayers().get(1);
        untapped(addCard("Western Paladin", ai));
        untapped(addCard("Grizzly Bears", ai));
        Player player = playerSeatAfterCombat(game);
        for (int i = 0; i < 3; i++) {
            untapped(addCard("Grizzly Bears", player));
        }
        Card chord = addCardToZone("Chord of Calling", player, ZoneType.Hand);

        for (int i = 0; i < 20; i++) {
            AssertJUnit.assertTrue("three Grizzly Bears convoke Chord of Calling (try " + i + ")",
                    AvailableActions.affordable(cast(chord, player), player));
        }
    }

    /** A creature convoked is tapped by the convoke, so its {T} mana does not pay as well: Birds of Paradise and a Forest are two mana, not three. */
    @Test
    public void aConvokedCreaturesManaIsNotCountedTwice() {
        Game game = initAndCreateGame();
        Player player = playerSeatAfterCombat(game);
        untapped(addCard("Birds of Paradise", player));
        addCard("Forest", player);
        Card chord = addCardToZone("Chord of Calling", player, ZoneType.Hand);
        Card bears = addCardToZone("Grizzly Bears", player, ZoneType.Hand);

        AssertJUnit.assertFalse("Birds of Paradise and a Forest do not pay {G}{G}{G}",
                AvailableActions.affordable(cast(chord, player), player));
        AssertJUnit.assertTrue("but they pay {1}{G}", AvailableActions.affordable(cast(bears, player), player));
    }

    /** Birds of Paradise taps for the {W} only it can make while three green creatures convoke the {3}: Conclave Tribunal's {3}{W}. */
    @Test
    public void aManaCreatureLeftOutOfTheConvokePaysTheColourOnlyItMakes() {
        Game game = initAndCreateGame();
        Player player = playerSeatAfterCombat(game);
        untapped(addCard("Birds of Paradise", player));
        untapped(addCard("Grizzly Bears", player));
        untapped(addCard("Grizzly Bears", player));
        untapped(addCard("Grizzly Bears", player));
        Card tribunal = addCardToZone("Conclave Tribunal", player, ZoneType.Hand); // {3}{W}, convoke

        AssertJUnit.assertTrue("Birds' {W} and three convoking Bears pay Conclave Tribunal",
                AvailableActions.affordable(cast(tribunal, player), player));
    }

    /** The AI's own convoke is unchanged: it keeps Wall of Roots, a creature with a mana ability, out of it. */
    @Test
    public void theAisOwnConvokeKeepsItsManaCreatureOut() {
        Game game = initAndCreateGame();
        Player ai = game.getPlayers().get(1);
        game.getPhaseHandler().devModeSet(PhaseType.MAIN2, ai);
        Card wall = spentWallOfRoots(ai);
        ai.getManaPool().addMana(new Mana((byte) ManaAtom.GREEN, wall, null, ai));
        untapped(addCard("Grizzly Bears", ai));
        Card chord = addCardToZone("Chord of Calling", ai, ZoneType.Hand);

        AssertJUnit.assertFalse("the AI does not convoke its Wall of Roots", ComputerUtilMana.canPayManaCost(cast(chord, ai), ai, 0, false));
        Player player = playerSeatAfterCombat(game);
        AvailableActions.collectActionable(player, 5000);
        AssertJUnit.assertFalse("pricing a player's spells leaves the AI's own convoke as it was",
                ComputerUtilMana.canPayManaCost(cast(chord, ai), ai, 0, false));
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
