import type { Difficulty, Pick, Position } from './api'

/** Every code of the API in plain words. A code that is not here is shown as nothing. */
export const POSITIONS: Record<Position, { one: string; many: string }> = {
  GKP: { one: 'Goalkeeper', many: 'Goalkeepers' },
  DEF: { one: 'Defender', many: 'Defenders' },
  MID: { one: 'Midfielder', many: 'Midfielders' },
  FWD: { one: 'Forward', many: 'Forwards' },
}

export const DIFFICULTIES: Record<Difficulty, { word: string; className: string }> = {
  EASIER: { word: 'Easier', className: 'easy' },
  AVERAGE: { word: 'Average', className: 'mid' },
  HARDER: { word: 'Harder', className: 'hard' },
}

export const DRIVERS: Record<string, string> = {
  MINUTES_SECURE: 'Plays most minutes',
  UNDERLYING_ATTACK: 'Gets good chances',
  GOOD_FIXTURES: 'Easier matches',
  CLEAN_SHEETS: 'Clean sheets likely',
  GOOD_VALUE: 'Good value',
  PENALTY_TAKER: 'Takes penalties',
}

export const WARNINGS: Record<string, { word: string; meaning: string }> = {
  INJURED: { word: 'Injured', meaning: 'Not expected to play in the next match.' },
  SUSPENDED: { word: 'Suspended', meaning: 'Can’t play in the next match.' },
  DOUBTFUL: { word: 'Doubtful', meaning: 'May miss the next match.' },
  UNAVAILABLE: { word: 'Unavailable', meaning: 'Has left the club or can’t be used.' },
  NO_MATCH_THIS_GAMEWEEK: { word: 'No match this gameweek', meaning: 'The club doesn’t play in the coming gameweek.' },
  PRICE_ROSE: { word: 'Price went up', meaning: 'The price rose since the last deadline.' },
  PRICE_FELL: { word: 'Price went down', meaning: 'The price fell since the last deadline.' },
}

const signed = (value: number, digits: number) =>
  `${value < 0 ? '−' : '+'}${Math.abs(value).toFixed(digits)}`

/** The parts behind a score, in the order in which they are shown. */
export const COMPONENTS: { key: string; name: string; value: (value: number, pick: Pick) => string }[] = [
  { key: 'projectedPoints', name: 'Projected points', value: (value) => `${value.toFixed(1)} points` },
  { key: 'value', name: 'Value for the price', value: (value) => `${signed(value, 1)} points against the usual` },
  { key: 'minutesSecurity', name: 'Minutes', value: (value) => `${Math.round(value * 100)}% expected` },
  { key: 'attackPer90', name: 'Goal and assist chances', value: (value) => `worth ${value.toFixed(1)} points per 90 minutes` },
  { key: 'cleanSheetProbability', name: 'Clean sheet chance', value: (value) => `${Math.round(value * 100)}% per match` },
  { key: 'fixtureMultiplier', name: 'Next matches', value: (value) => (value >= 1.05 ? 'easier than usual' : value <= 0.95 ? 'harder than usual' : 'about average') },
]

export const METHODS: Record<string, string> = {
  MODEL: 'FPL Scout',
  CROWD: 'The crowd',
  POINTS_PER_GAME: 'Points per game',
  FORM: 'Form',
  RANDOM_STARTER: 'Random starter',
}

export const price = (millions: number) => `£${millions.toFixed(1)}m`
export const season = (id: string) => id.replace('-', '/')
export const gap = (value: number) => signed(value, 1)

/** In the visitor's own time zone. */
export const moment = (iso: string) => {
  const date = new Date(iso)
  const day = date.toLocaleDateString('en-GB', { weekday: 'long', day: 'numeric', month: 'long' })
  return `${day}, ${date.toLocaleTimeString('en-GB', { hour: '2-digit', minute: '2-digit' })}`
}
