import { useCallback, useEffect, useState } from 'react'

/** What the API answers. The Java records in ie.teodor.fplscout.api are the original. */
export type Position = 'GKP' | 'DEF' | 'MID' | 'FWD'
export type Difficulty = 'EASIER' | 'AVERAGE' | 'HARDER'

export interface Club { name: string; shortName: string }
export interface PlayerInfo { code: number; name: string; team: Club; position: Position }
export interface Match { gameweek: number; opponent: Club; home: boolean; difficulty: Difficulty }

export interface Pick {
  rank: number
  player: PlayerInfo
  price: number
  ownershipPct: number
  score: number
  projectedPoints: number
  components: Record<string, { value: number; percentile: number }>
  reason: { summary: string; drivers: string[]; warnings: string[] }
  upcoming: Match[]
}

export interface RunInfo {
  season: string
  asOfGameweek: number
  type: 'EARLY' | 'FINAL'
  late: boolean
  modelVersion: string
  horizonFixtures: number
  deadline: string
  generatedAt: string
  dataAsOf: string
  stale: boolean
}

export interface Meta extends RunInfo { nextGameweek: number | null; nextDeadline: string | null; contactEmail: string | null }
export interface ScoutAnswer extends RunInfo { total: number; picks: Pick[] }
export interface PlayerAnswer extends RunInfo { pick: Pick }

export interface PastRun {
  gameweek: number
  modelVersion: string
  deadline: string
  complete: boolean
  averageProjectedPoints: number
  averagePoints: number | null
}
export interface RunsAnswer { season: string; runs: PastRun[] }

export interface Outcome { rank: number; player: PlayerInfo; projectedPoints: number; matchesPlayed: number; points: number | null }
export interface RunAnswer extends RunInfo {
  complete: boolean
  averageProjectedPoints: number
  averagePoints: number | null
  picks: Outcome[]
}

export interface Interval { mean: number; low: number; high: number }
export interface MethodResult { position: Position | 'ALL'; method: string; pointsPerPick: number; modelAdvantage: Interval | null }
export interface Backtest {
  modelVersion: string
  tunedOn: string[]
  testSeason: string
  firstGameweek: number
  lastGameweek: number
  picks: number
  horizon: number
  methods: MethodResult[]
}
export interface BacktestAnswer { results: Backtest[] }

/** `data` can still be the answer to the address before, so that a list doesn't vanish while the next one loads. */
export interface Loaded<T> { status: 'loading' | 'ready' | 'missing' | 'failed'; data?: T; retry: () => void }

const PATIENCE_MS = 10_000

/** The last answer to each address, so that Back finds the list at its old height. Every
 *  answer is asked for again at once, and all are gone when the page is reloaded or closed. */
const answers = new Map<string, unknown>()

/** Fetches an address of the API, again whenever it changes. An answer that is no longer wanted is dropped. */
export function useApi<T>(path: string): Loaded<T> {
  const [state, setState] = useState<Omit<Loaded<T>, 'retry'>>(() => ({ status: 'loading', data: answers.get(path) as T | undefined }))
  const [attempt, setAttempt] = useState(0)

  useEffect(() => {
    const leaving = new AbortController()
    setState((before) => ({ ...before, status: 'loading' }))
    fetch(`/api/v1${path}`, { signal: AbortSignal.any([leaving.signal, AbortSignal.timeout(PATIENCE_MS)]) })
      .then(async (response) => {
        if (response.status === 404) {
          answers.delete(path)
          return setState({ status: 'missing' })
        }
        if (!response.ok) throw new Error(`The API answered ${response.status}`)
        const data = (await response.json()) as T
        answers.set(path, data)
        setState({ status: 'ready', data })
      })
      .catch(() => {
        if (!leaving.signal.aborted) setState({ status: 'failed' })
      })
    return () => leaving.abort()
  }, [path, attempt])

  const retry = useCallback(() => setAttempt((number) => number + 1), [])
  return { ...state, retry }
}
