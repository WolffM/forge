package forge.ai;

import forge.game.card.Card;
import forge.game.card.CardCollection;
import forge.game.cost.CostPart;
import forge.game.cost.CostTap;
import forge.game.mana.ManaCostBeingPaid;
import forge.game.player.Player;
import forge.game.spellability.SpellAbility;
import forge.game.zone.ZoneType;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The payment a human's Auto makes ({@code InputPayMana}): the sources Forge's own payer picks, unless
 * changing them one at a time leaves more of the cards in hand castable, judged by mana alone. Forge's
 * payer weighs each shard by itself and never what else the hand holds: paying Valley Rotcaller's
 * {1}{B} with three Plains, two Swamps and Mudflat Village untapped, it taps a Swamp and a Plains and
 * keeps the Village, whose {B} is spendable only on a creature spell, so the Consumed by Greed
 * ({1}{B}{B}) in hand has one black source left it can spend. The Village's {B} and a Plains leave
 * both Swamps. Where nothing differs, Forge's own choice stands.
 */
public final class HandSparingPayment {

    private HandSparingPayment() {}

    /** Rounds of single swaps, each starting from the best payment the last one found. */
    private static final int ROUNDS = 3;

    /**
     * The sources to pay {@code cost} with when they leave more cards in hand castable than Forge's
     * own choice does, or null to keep Forge's. Runs under an AI controller, as Auto does.
     */
    public static CardCollection better(final ManaCostBeingPaid cost, final SpellAbility sa, final Player player, final boolean effect) {
        if (cost.isPaid() || !player.getManaPool().isEmpty() || cost.containsPhyrexianMana() || sa.getHostCard().hasConverge()) {
            return null;
        }
        final List<SpellAbility> held = heldSpells(sa, player);
        if (held.isEmpty()) {
            return null;
        }
        final CardCollection forge = ComputerUtilMana.getManaSourcesToPayCost(new ManaCostBeingPaid(cost), sa, player, effect);
        if (forge == null || forge.isEmpty()) {
            return null;
        }
        final CardCollection all = ComputerUtilMana.getAvailableManaSources(player, true);
        // No payment can leave more castable than the sources before it does.
        final int most = castable(held, player, List.of());
        int bestScore = castable(held, player, forge);
        if (bestScore >= most) {
            return null;
        }
        final List<Card> plain = new ArrayList<>();
        for (Card c : all) {
            if (c.isInZone(ZoneType.Battlefield) && tapsForMana(c)) {
                plain.add(c);
            }
        }
        CardCollection best = forge;
        for (int round = 0; round < ROUNDS && bestScore < most; round++) {
            CardCollection improved = null;
            for (Card out : best) {
                for (Card in : plain) {
                    if (best.contains(in)) {
                        continue;
                    }
                    final CardCollection candidate = new CardCollection(best);
                    candidate.remove(out);
                    candidate.add(in);
                    final List<Card> others = outside(all, candidate);
                    if (!ComputerUtilMana.canPayManaCost(cost, sa, player, effect, others)) {
                        continue;
                    }
                    final int score = castable(held, player, candidate);
                    if (score > bestScore) {
                        bestScore = score;
                        improved = candidate;
                    }
                }
            }
            if (improved == null) {
                break;
            }
            best = improved;
        }
        return best == forge ? null : best;
    }

    /**
     * Auto's payment: {@link #better}'s sources when there are any, paid by Forge's payer with every
     * other source out of its reach; otherwise Forge's own.
     */
    public static boolean pay(final ManaCostBeingPaid cost, final SpellAbility sa, final Player player, final boolean effect) {
        final CardCollection sparing = better(cost, sa, player, effect);
        if (sparing != null) {
            return ComputerUtilMana.payManaCost(cost, sa, player, effect, outside(ComputerUtilMana.getAvailableManaSources(player, true), sparing));
        }
        return ComputerUtilMana.payManaCost(cost, sa, player, effect);
    }

    /** Every spell of every other card in hand that costs mana. */
    private static List<SpellAbility> heldSpells(final SpellAbility sa, final Player player) {
        final List<SpellAbility> out = new ArrayList<>();
        for (Card c : player.getCardsIn(ZoneType.Hand)) {
            if (c == sa.getHostCard()) {
                continue;
            }
            for (SpellAbility spell : c.getSpells()) {
                if (spell.getPayCosts() != null && spell.getPayCosts().hasManaCost()) {
                    spell.setActivatingPlayer(player);
                    out.add(spell);
                }
            }
        }
        return out;
    }

    /** How many cards in hand have a spell the sources outside {@code spent} could pay for. */
    private static int castable(final List<SpellAbility> held, final Player player, final Collection<Card> spent) {
        final Set<Card> cards = new HashSet<>();
        for (SpellAbility spell : held) {
            if (cards.contains(spell.getHostCard())) {
                continue;
            }
            final ManaCostBeingPaid cost = ComputerUtilMana.calculateManaCost(spell.getPayCosts(), spell, player, true, 0, false);
            if (cost.isPaid() || ComputerUtilMana.canPayManaCost(cost, spell, player, false, spent)) {
                cards.add(spell.getHostCard());
            }
        }
        return cards.size();
    }

    /** A permanent with a mana ability that costs nothing but tapping it: a land, a Llanowar Elves. */
    private static boolean tapsForMana(final Card c) {
        for (SpellAbility ma : c.getManaAbilities()) {
            if (ma.getPayCosts() == null || !ma.getPayCosts().hasTapCost()) {
                continue;
            }
            boolean tapOnly = true;
            for (CostPart part : ma.getPayCosts().getCostParts()) {
                if (!(part instanceof CostTap)) {
                    tapOnly = false;
                    break;
                }
            }
            if (tapOnly) {
                return true;
            }
        }
        return false;
    }

    private static List<Card> outside(final Collection<Card> all, final Collection<Card> kept) {
        final List<Card> out = new ArrayList<>();
        for (Card c : all) {
            if (!kept.contains(c)) {
                out.add(c);
            }
        }
        return out;
    }
}
