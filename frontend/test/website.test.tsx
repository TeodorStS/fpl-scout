import { cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter, useLocation } from 'react-router'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { App } from '../src/App'
import { answer, meta, runs } from './madeUp'

let asked: string[]
let special: Record<string, object | number>

beforeEach(() => {
  asked = []
  special = {}
  window.scrollTo = () => {}
  vi.stubGlobal('fetch', async (address: string, { signal }: RequestInit) => {
    asked.push(address)
    const path = address.replace('/api/v1', '').replace(/\?.*/, '')
    const result = special[path] ?? answer(address)
    if (result === 0) return new Promise((_, reject) => signal!.addEventListener('abort', () => reject(signal!.reason)))
    return typeof result === 'number' ? new Response('{}', { status: result }) : Response.json(result)
  })
})
afterEach(cleanup)

function Address() {
  const { pathname, search } = useLocation()
  return <output data-testid="address">{pathname + search}</output>
}

const open = (address: string) => render(<MemoryRouter initialEntries={[address]}><App /><Address /></MemoryRouter>)
const address = () => screen.getByTestId('address').textContent
const askedForPicks = () => asked.filter((path) => path.startsWith('/api/v1/scout?'))

test('the price filter asks for the right list and shows reasons and warnings', async () => {
  open('/')
  await screen.findByRole('link', { name: 'Lindqvåle-Šarić' })
  expect(askedForPicks()).toEqual(['/api/v1/scout?limit=20'])

  const slider = screen.getByRole('slider', { name: 'Highest price' })
  fireEvent.change(slider, { target: { value: '9' } })
  fireEvent.change(slider, { target: { value: '8.5' } })
  expect(slider.getAttribute('aria-valuetext')).toBe('£8.5m')

  await waitFor(() => expect(screen.queryByRole('link', { name: 'Lindqvåle-Šarić' })).toBeNull())
  // Only the price at which the slider came to rest.
  expect(askedForPicks()).toEqual(['/api/v1/scout?limit=20', '/api/v1/scout?maxPrice=8.5&limit=20'])
  expect(address()).toBe('/?maxPrice=8.5')

  const row = screen.getByRole('link', { name: 'Okembry' }).closest('tr')!
  within(row).getByText(/Is projected 5.1 points more/)
  within(row).getByText('Price went up')
  within(row).getByText(/Gameweek 18: Calder Vale away, harder/)
  expect(screen.getByText('4 players')).toBeTruthy()
})

test('the other filters are in the address too', async () => {
  const user = userEvent.setup()
  open('/')
  await user.click(await screen.findByRole('radio', { name: 'Forwards' }))
  await user.click(screen.getByRole('checkbox', { name: 'Owned by 10% or less' }))
  await user.click(screen.getByRole('checkbox', { name: 'Include injured and doubtful' }))

  expect(address()).toBe('/?position=FWD&differential=true&includeDoubtful=true')
  await waitFor(() => expect(askedForPicks().at(-1))
    .toBe('/api/v1/scout?position=FWD&differential=true&includeDoubtful=true&limit=20'))
  await screen.findByText('Injured')
})

test('an address that someone edited by hand falls back to the defaults', async () => {
  open('/?position=XYZ&maxPrice=cheap&differential=perhaps')
  await screen.findByRole('link', { name: 'Varnholt' })
  expect(askedForPicks()).toEqual(['/api/v1/scout?limit=20'])
})

test('a code that the website does not know is not shown', async () => {
  open('/')
  await screen.findByText('No match this gameweek')
  expect(screen.queryByText('A_NEW_CODE')).toBeNull()
})

test('while the picks load, the page says so and the filters can be used', async () => {
  special['/scout'] = 0
  open('/')
  await screen.findByText('Loading picks')
  expect(screen.getByRole('radio', { name: 'Defenders' }).hasAttribute('disabled')).toBe(false)
})

test('without a match the page offers to clear the filters', async () => {
  const user = userEvent.setup()
  open('/?maxPrice=4')
  await screen.findByText('No player matches these filters')
  await user.click(screen.getByRole('button', { name: 'Clear filters' }))
  await screen.findByRole('link', { name: 'Varnholt' })
  expect(address()).toBe('/')
})

test('when the server fails, trying again keeps the filters', async () => {
  const user = userEvent.setup()
  special['/scout'] = 503
  open('/?position=MID')
  await screen.findByRole('alert')
  special = {}
  await user.click(screen.getByRole('button', { name: 'Try again' }))
  await screen.findByRole('link', { name: 'Varnholt' })
  expect(askedForPicks().at(-1)).toBe('/api/v1/scout?position=MID&limit=20')
  expect(screen.queryByRole('alert')).toBeNull()
})

test('old data gets a banner above picks that still work', async () => {
  special['/meta'] = { ...meta, stale: true }
  open('/')
  await screen.findByText('These picks may be out of date.')
  await screen.findByRole('link', { name: 'Varnholt' })
})

test('a player page shows the reason, the warning and the comparison', async () => {
  const user = userEvent.setup()
  open('/?includeDoubtful=true')
  await user.click(await screen.findByRole('link', { name: 'Harkovy' }))
  const heading = await screen.findByRole('heading', { level: 1, name: 'Harkovy' })
  expect(document.activeElement).toBe(heading)
  expect(document.title).toBe('Harkovy | FPL Scout')
  screen.getByText('Injured.')
  screen.getByText('−0.4 points against the usual')
  expect(screen.getAllByText('Ahead of 88% of likely starters')).toHaveLength(1)
})

test('a player who is unknown or asked to be left out gets the same page', async () => {
  open('/players/999')
  await screen.findByRole('heading', { name: 'This player is not available' })
})

test('the track record shows the chosen gameweek and the honest range of the test', async () => {
  const user = userEvent.setup()
  open('/track-record')
  await screen.findByText('Not finished')
  await screen.findByRole('heading', { name: 'The best of gameweek 18' })
  await user.click(screen.getByRole('link', { name: 'Gameweek 17' }))
  await screen.findByRole('heading', { name: 'The best of gameweek 17' })
  screen.getByText('All matches of this list are played.')
  screen.getByText('−0.1 to +1.0')
  screen.getByText(/The lead over the crowd and points per game could be luck/)
})

test('without a list that counts, the track record says so and still shows the test', async () => {
  special['/scout/runs'] = { ...runs, runs: [] }
  open('/track-record')
  await screen.findByText('No list to check yet')
  await screen.findByRole('heading', { name: 'By position' })
})

test('the privacy notice names the contact address', async () => {
  open('/about')
  await waitFor(() => expect(screen.getAllByRole('link', { name: 'hello@example.com' })).toHaveLength(2))
})
