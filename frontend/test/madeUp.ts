import { readFileSync } from 'node:fs'
import type { Meta, Pick, PlayerAnswer, Position, RunAnswer, RunInfo, RunsAnswer, ScoutAnswer } from '../src/api'

/** Answers of the API with players and clubs that don't exist. */
const clubs = [['Ashmere', 'ASH'], ['Brackford', 'BRK'], ['Calder Vale', 'CAL'], ['Dunholme', 'DUN'], ['Eastwick', 'EAS']]
  .map(([name, shortName]) => ({ name: name!, shortName: shortName! }))

export const run: RunInfo = {
  season: '2026-27', asOfGameweek: 18, type: 'EARLY', late: false, modelVersion: 'v2.1', horizonFixtures: 4,
  deadline: '2026-12-29T18:00:00Z', generatedAt: '2026-12-28T09:10:00Z', dataAsOf: '2026-12-28T09:00:00Z', stale: false,
}
export const meta: Meta = { ...run, nextGameweek: 18, nextDeadline: run.deadline, contactEmail: 'hello@example.com' }

const NAMES: [string, Position, number, string[]][] = [
  ['Varnholt', 'MID', 7.4, []], ['Okembry', 'FWD', 8.1, ['PRICE_ROSE']], ['Tarrowden', 'DEF', 4.6, []],
  ['Lindqvåle-Šarić', 'MID', 9.8, []], ['Dunmarrow', 'GKP', 4.4, ['NO_MATCH_THIS_GAMEWEEK', 'A_NEW_CODE']],
  ['Harkovy', 'FWD', 11.6, ['INJURED']],
]

export const picks: Pick[] = NAMES.map(([name, position, price, warnings], index) => ({
  rank: index + 1,
  player: { code: 100 + index, name, team: clubs[index % 5]!, position },
  price,
  ownershipPct: 3.1 + 7 * index,
  score: 2 - index / 5,
  projectedPoints: 23.8 - index,
  components: {
    projectedPoints: { value: 23.8 - index, percentile: 98 }, value: { value: index ? -0.4 : 5.1, percentile: 91 },
    momentum: { value: 0.4, percentile: 55 }, minutesSecurity: { value: 0.93, percentile: 88 },
    attackPer90: { value: 2.1, percentile: 90 }, fixtureMultiplier: { value: 1.12, percentile: 71 },
  },
  reason: {
    summary: 'Is projected 5.1 points more than is usual for the price over the next 4 matches and is expected to play 93% of the minutes.',
    drivers: ['GOOD_VALUE', 'MINUTES_SECURE'], warnings,
  },
  upcoming: [1, 2, 3, 4].map((step) => ({
    gameweek: 17 + step, opponent: clubs[(index + step) % 5]!, home: step % 2 === 0,
    difficulty: (['EASIER', 'AVERAGE', 'HARDER'] as const)[(index + step) % 3]!,
  })),
}))

export const scout: ScoutAnswer = { ...run, total: 137, picks }
export const player: PlayerAnswer = { ...run, pick: picks[5]! }

export const runs: RunsAnswer = {
  season: run.season,
  runs: [
    { gameweek: 18, modelVersion: 'v2.1', deadline: run.deadline, complete: false, averageProjectedPoints: 17.2, averagePoints: null },
    { gameweek: 17, modelVersion: 'v2.1', deadline: '2026-12-26T13:30:00Z', complete: true, averageProjectedPoints: 16.9, averagePoints: 15.3 },
  ],
}

export const pastRun = (gameweek: number): RunAnswer => ({
  ...run, asOfGameweek: gameweek, type: 'FINAL', complete: gameweek === 17, averageProjectedPoints: 17,
  averagePoints: gameweek === 17 ? 15.3 : null,
  picks: picks.map((pick) => ({
    rank: 1, player: pick.player, projectedPoints: pick.projectedPoints, matchesPlayed: gameweek === 17 ? 4 : 0,
    points: gameweek === 17 ? 10 + pick.rank : null,
  })),
})

/** The real result, which is a file of the app. */
export const backtest = {
  results: [JSON.parse(readFileSync('../src/main/resources/backtest/2025-26.json', 'utf8'))],
}

/** What the API answers to an address, or a status when it is an error. */
export function answer(address: string): object | number {
  const { pathname, searchParams } = new URL(address, 'http://localhost')
  const path = pathname.replace('/api/v1', '')
  if (path === '/meta') return meta
  if (path === '/scout') {
    const position = searchParams.get('position')
    const maxPrice = Number(searchParams.get('maxPrice') ?? 99)
    const found = picks.filter((pick) => (!position || pick.player.position === position) && pick.price <= maxPrice
      && (searchParams.get('includeDoubtful') === 'true' || !pick.reason.warnings.includes('INJURED')))
    return { ...scout, total: found.length, picks: found }
  }
  if (path === '/players/105') return player
  if (path === '/scout/runs') return runs
  if (path.startsWith('/scout/runs/')) return pastRun(Number(path.split('/').at(-1)))
  if (path === '/backtest/summary') return backtest
  return 404
}
