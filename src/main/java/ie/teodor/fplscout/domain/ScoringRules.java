package ie.teodor.fplscout.domain;

import java.util.Map;

/**
 * How many FPL points things are worth in one season. FPL changes this between seasons.
 *
 * @param longPlay               for playing 60 minutes or more
 * @param shortPlay              for playing less than that
 * @param goalsConceded          for every two goals conceded, so a negative number
 * @param save                   for every three saves
 * @param defensiveContribution  for reaching {@code defensiveThreshold}
 * @param defensiveThreshold     defensive actions needed in one match; a position without one can't earn it
 */
public record ScoringRules(
        int longPlay,
        int shortPlay,
        Map<Position, Integer> goal,
        int assist,
        Map<Position, Integer> cleanSheet,
        Map<Position, Integer> goalsConceded,
        int save,
        int yellowCard,
        Map<Position, Integer> defensiveContribution,
        Map<Position, Integer> defensiveThreshold
) {
}
