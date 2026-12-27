// Fills the demo's database when it starts. All players, clubs and numbers are invented.
const demo = db.getSiblingDB('fplscout_demo')

const HOUR = 3_600_000
const DAY = 24 * HOUR
const now = Date.now()
const today = new Date(now)
const firstYear = today.getUTCFullYear() - (today.getUTCMonth() < 6 ? 1 : 0)
const season = `${firstYear}-${String(firstYear + 1).slice(2)}`

const NEXT = 18
const PICKS_AHEAD = 4
const nextDeadline = new Date(now + 3 * DAY).setUTCHours(18, 0, 0, 0)
const deadline = (gameweek) => new Date(nextDeadline + (gameweek - NEXT) * 7 * DAY)

// The same numbers on every start.
let seed = 7
const random = () => (seed = (seed * 48271) % 2147483647) / 2147483647
const between = (low, high) => low + random() * (high - low)
const round = (number, digits) => Number(number.toFixed(digits))

const teams = [
  'Ashmere', 'Brackford', 'Calder Vale', 'Dunholme', 'Eastwick', 'Farrowgate', 'Glenmoor', 'Harrowby', 'Inverley', 'Kestrel Bay',
  'Larkfield', 'Marlowe', 'Northcross', 'Oakhaven', 'Pendry', 'Quarrington', 'Redmarsh', 'Stonebridge', 'Thornby', 'Westering',
].map((name, index) => ({ season, code: index + 1, fplId: index + 1, name, shortName: name.replace(' ', '').slice(0, 3).toUpperCase() }))

const STARTS = ['Var', 'Oke', 'Tar', 'Lind', 'Dun', 'Hark', 'Bel', 'Cas', 'Fen', 'Gral', 'Ister', 'Jor', 'Kel', 'Mor', 'Nax', 'Pell']
const ENDS = ['holt', 'mbry', 'rowden', 'qvist', 'marrow', 'ovy', 'andro', 'wick', 'eira', 'stad']
const names = STARTS.flatMap((start) => ENDS.map((end) => start + end))
const POSITIONS = ['GKP', 'DEF', 'DEF', 'DEF', 'MID', 'MID', 'MID', 'FWD']
const BASE = { GKP: 12, DEF: 12, MID: 14, FWD: 14 }

const players = names.map((webName, index) => ({
  season, code: 1000 + index, fplId: index + 1, webName, teamCode: index % 20 + 1,
  // Eight players per club, one of each entry above.
  position: POSITIONS[Math.floor(index / 20)],
}))
const quality = new Map(players.map(({ code }) => [code, random()]))

/** Every club plays once a week: a simple round, turned by one each time. */
function opponentOf(teamCode, gameweek) {
  const round = (gameweek - 1) % 19
  const index = teamCode - 1
  if (index === 19) return { opponentCode: round + 1, home: round % 2 === 0 }
  if (index === round) return { opponentCode: 20, home: round % 2 !== 0 }
  const opponent = (2 * round - index + 19 * 2) % 19
  return { opponentCode: opponent + 1, home: (index + opponent) % 2 === 0 === index < opponent }
}

/** The dearest player of each position, in tenths of a million. */
const DEAREST = { GKP: 58, DEF: 68, MID: 128, FWD: 138 }

function picksOf(gameweek) {
  const picks = players.map(({ code, teamCode, position }) => {
    const skill = quality.get(code)
    const projectedPoints = round(BASE[position] * (0.55 + skill * 0.75) * between(0.93, 1.07), 2)
    const better = round((skill - 0.5) * 9, 2)
    const share = Math.round(68 + skill * 28)
    const percentile = (extra) => round(Math.min(99, Math.max(2, skill * 100 + between(-extra, extra))), 1)
    const warnings = code % 23 === 0 ? ['INJURED'] : code % 19 === 0 ? ['DOUBTFUL'] : code % 11 === 0 ? ['PRICE_ROSE'] : []
    return {
      playerCode: code, teamCode, position, priceTenths: Math.round(40 + skill ** 2 * (DEAREST[position] - 40)), ownershipPct: round(skill ** 3 * 45 + 0.3, 1),
      score: round((skill - 0.5) * 3 + between(-0.2, 0.2), 4), projectedPoints,
      components: {
        projectedPoints: { value: projectedPoints, percentile: percentile(3) },
        value: { value: better, percentile: percentile(12) },
        momentum: { value: round(between(-1, 1), 2), percentile: percentile(30) },
        minutesSecurity: { value: share / 100, percentile: percentile(15) },
        attackPer90: { value: round(skill * 3, 2), percentile: percentile(10) },
        fixtureMultiplier: { value: round(between(0.85, 1.15), 2), percentile: percentile(40) },
      },
      reason: {
        summary: `Is projected ${Math.abs(better).toFixed(1)} points ${better < 0 ? 'less' : 'more'} than is usual for the price over the next `
          + `${PICKS_AHEAD} matches and is expected to play ${share}% of the minutes.`,
        drivers: [...(better > 1 ? ['GOOD_VALUE'] : []), ...(share > 85 ? ['MINUTES_SECURE'] : [])],
        warnings,
      },
      upcoming: Array.from({ length: PICKS_AHEAD }, (_, step) => ({
        gameweek: gameweek + step, ...opponentOf(teamCode, gameweek + step),
        difficulty: ['EASIER', 'AVERAGE', 'HARDER'][Math.floor(random() * 3)],
      })),
    }
  })
  return picks.sort((one, other) => other.score - one.score)
}

const runOf = (gameweek, type, generatedAt) => ({
  season, gameweek, type, modelVersion: 'v2.1', horizonMatches: PICKS_AHEAD, deadline: deadline(gameweek),
  generatedAt, dataAsOf: generatedAt, picks: picksOf(gameweek),
})

function rowsOf(gameweek) {
  const kickoff = new Date(deadline(gameweek).getTime() + 90 * 60_000)
  const match = (teamCode) => {
    const { opponentCode, home } = opponentOf(teamCode, gameweek)
    return { season, fixtureId: gameweek * 100 + (home ? teamCode : opponentCode), gameweek, kickoff, teamCode, opponentCode, wasHome: home }
  }
  demo.team_match_stats.insertMany(teams.map(({ code }) => ({
    ...match(code), goalsFor: 1, goalsAgainst: 1, xGFor: 1.2, xGAgainst: 1.2, complete: true,
  })))
  demo.player_match_stats.insertMany(players.map(({ code, teamCode }) => ({
    ...match(teamCode), playerCode: code, minutes: 90, started: true, goals: 0, assists: 0, xG: 0.1, xA: 0.1, xGC: 1.2,
    cleanSheet: false, goalsConceded: 1, ownGoals: 0, penaltiesSaved: 0, penaltiesMissed: 0, yellowCards: 0, redCards: 0,
    saves: 0, bonus: 0, bps: 10, influence: 10, creativity: 10, threat: 10, clearancesBlocksInterceptions: 3, recoveries: 3,
    tackles: 1, defensiveContribution: 4, totalPoints: Math.max(1, Math.round(quality.get(code) * 4 + between(-2, 2))),
  })))
}

demo.teams.insertMany(teams)
demo.players.insertMany(players)
demo.gameweeks.insertMany(Array.from({ length: 38 }, (_, index) => ({
  season, number: index + 1, deadline: deadline(index + 1), finished: index + 1 < NEXT, dataChecked: index + 1 < NEXT,
})))
for (let gameweek = 1; gameweek < NEXT; gameweek++) rowsOf(gameweek)
for (let gameweek = NEXT - 6; gameweek < NEXT; gameweek++) {
  demo.scout_runs.insertOne(runOf(gameweek, 'FINAL', new Date(deadline(gameweek).getTime() - HOUR)))
}
demo.scout_runs.insertOne(runOf(NEXT, 'EARLY', new Date(now - HOUR)))
print(`Demo: ${players.length} invented players, ${demo.scout_runs.countDocuments()} lists`)
