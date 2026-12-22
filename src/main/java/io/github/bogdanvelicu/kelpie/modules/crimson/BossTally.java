package io.github.bogdanvelicu.kelpie.modules.crimson;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The minibosses killed on a run, against what the quests ask for. The tab list may show a quest as open until its reward
 * is claimed, so after the kills a quest asks for it is off to the Town Board, not to the boss again. When the board does
 * not give the reward, one more kill is tried (someone else may have got the credit), then the quest is given up.
 */
final class BossTally {
    private final Map<String, Integer> kills = new HashMap<>();
    /** Kills at which it is off to the board, where that is not the quest's own number. */
    private final Map<String, Integer> goal = new HashMap<>();
    private final Set<String> claimed = new HashSet<>();

    void clear() {
        kills.clear();
        goal.clear();
        claimed.clear();
    }

    void killed(String boss) {
        kills.merge(boss, 1, Integer::sum);
    }

    /** Whether an open quest needs (another) kill now. */
    boolean needsKill(FactionQuest q) {
        return !finished(q) && kills.getOrDefault(q.name(), 0) < goal.getOrDefault(q.name(), q.amount());
    }

    /** Whether the kills for a quest are there though the tab list shows it as open. */
    boolean toClaim(FactionQuest q) {
        return !finished(q) && q.kind() == FactionQuest.Kind.MINIBOSS && !needsKill(q);
    }

    /** Whether a quest is over: the tab list says so, or its reward was claimed and the tab list is behind. */
    boolean finished(FactionQuest q) {
        return q.done() || claimed.contains(q.name());
    }

    /** Every reward there was to claim has been claimed. */
    void allClaimed(List<FactionQuest> quests) {
        quests.stream().filter(this::toClaim).map(FactionQuest::name).toList().forEach(claimed::add);
    }

    /** The board was visited and did not give every reward: quests still open get their one more kill. Returns those that had it already. */
    List<String> boardVisited(List<FactionQuest> quests) {
        List<String> givenUp = new ArrayList<>();
        for (FactionQuest q : quests) {
            if (!toClaim(q)) {
                continue;
            }
            if (goal.containsKey(q.name())) {
                givenUp.add(q.name());
            } else {
                goal.put(q.name(), kills.get(q.name()) + 1);
            }
        }
        return givenUp;
    }
}
