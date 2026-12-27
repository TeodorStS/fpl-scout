import AxeBuilder from '@axe-core/playwright'
import { expect, test, type Page } from '@playwright/test'
import { answer, picks, scout } from '../test/madeUp'

/** Everything the browser asked for, and everything it complained about, such as a broken security policy. */
let requests: string[]
let complaints: string[]

test.beforeEach(async ({ page }) => {
  requests = []
  complaints = []
  page.on('request', (request) => requests.push(request.url()))
  page.on('console', (message) => { if (['error', 'warning'].includes(message.type())) complaints.push(message.text()) })
  page.on('pageerror', (error) => complaints.push(error.message))
  await page.route('**/api/**', (route) => {
    const result = answer(route.request().url())
    return typeof result === 'number' ? route.fulfill({ status: result, json: {} }) : route.fulfill({ json: result })
  })
})

test.afterEach(async ({ page, context }) => {
  expect(requests.filter((address) => new URL(address).host !== 'localhost:4173')).toEqual([])
  expect(await context.cookies()).toEqual([])
  expect(await page.evaluate(() => localStorage.length + sessionStorage.length)).toBe(0)
  expect(complaints).toEqual([])
})

async function isUsable(page: Page) {
  const { violations } = await new AxeBuilder({ page }).analyze()
  expect(violations.map(({ id, nodes }) => `${id}: ${nodes.map((node) => node.html).join(' ')}`)).toEqual([])
  await fitsTheScreen(page)
}

async function fitsTheScreen(page: Page) {
  expect(await page.evaluate(() => document.documentElement.scrollWidth - innerWidth)).toBeLessThanOrEqual(0)
}

test('a visitor filters the picks, reads about a player and checks the track record', async ({ page }) => {
  await page.goto('/')
  await expect(page.getByRole('heading', { name: 'Picks for gameweek 18' })).toBeVisible()
  await expect(page.getByText('Tuesday 29 December, 18:00')).toBeVisible()
  const name = await page.getByRole('rowheader').first().boundingBox()
  expect(name!.width).toBeGreaterThan(130)
  await isUsable(page)

  await page.getByRole('checkbox', { name: 'Include injured and doubtful' }).check()
  await page.getByRole('radio', { name: 'Forwards' }).check({ force: true })
  await page.getByRole('slider', { name: 'Highest price' }).fill('12')
  await expect(page).toHaveURL('/?position=FWD&maxPrice=12&includeDoubtful=true')
  await expect(page.getByRole('table').getByRole('row').filter({ hasText: 'Injured' })).toBeVisible()
  await isUsable(page)

  await page.getByRole('link', { name: 'Harkovy' }).click()
  await expect(page.getByRole('heading', { level: 1, name: 'Harkovy' })).toBeFocused()
  await isUsable(page)
  await page.goBack()
  await expect(page.getByRole('radio', { name: 'Forwards' })).toBeChecked()

  await page.getByRole('link', { name: 'Track record' }).click()
  await expect(page.getByRole('heading', { name: 'By position' })).toBeVisible()
  await isUsable(page)

  await page.getByRole('link', { name: 'Privacy notice' }).click()
  await expect(page.getByRole('heading', { name: 'Privacy notice' })).toBeInViewport()
  await isUsable(page)
})

test('a missing player and an empty list have a page', async ({ page }) => {
  await page.goto('/?maxPrice=4')
  await expect(page.getByRole('heading', { name: 'No player matches these filters' })).toBeVisible()
  await isUsable(page)
  await page.goto('/players/999')
  await expect(page.getByRole('heading', { name: 'This player is not available' })).toBeVisible()
  await isUsable(page)
  // The browser itself reports the 404.
  complaints = complaints.filter((text) => !text.includes('404'))
})

test('everything works with the keyboard', async ({ page }) => {
  await page.goto('/')
  await expect(page.getByRole('link', { name: 'Varnholt' })).toBeVisible()
  await page.keyboard.press('Tab')
  await expect(page.getByRole('link', { name: 'Skip to main content' })).toBeFocused()
  await page.keyboard.press('Enter')
  await page.keyboard.press('Tab')
  await expect(page.getByRole('radio', { name: 'All' })).toBeFocused()
  await page.keyboard.press('ArrowRight')
  await expect(page).toHaveURL('/?position=GKP')
  await page.keyboard.press('Tab')
  await page.keyboard.press('ArrowLeft')
  await expect(page).toHaveURL('/?position=GKP&maxPrice=14.5')
})

test('going back finds the same place in the list', async ({ page }) => {
  const long = Array.from({ length: 20 }, (_, index) => ({
    ...picks[0]!, rank: index + 1, player: { ...picks[0]!.player, code: index === 14 ? 105 : 200 + index, name: `Player ${index + 1}` },
  }))
  await page.route('**/api/v1/scout?*', async (route) => {
    await new Promise((resolve) => setTimeout(resolve, 100)) // An answer from memory would hide the problem.
    await route.fulfill({ json: { ...scout, picks: long } })
  })
  await page.goto('/')
  await page.getByRole('link', { name: 'Player 15' }).click()
  await expect(page.getByRole('heading', { level: 1, name: 'Harkovy' })).toBeFocused()
  await page.goBack()
  await expect(page.getByRole('link', { name: 'Player 15' })).toBeInViewport()
})

test('links to a part of a page work, also when the part does not exist', async ({ page }) => {
  await page.goto('/#123')
  await expect(page.getByRole('heading', { name: 'Picks for gameweek 18' })).toBeVisible()
  await page.goto('/about')
  for (let time = 0; time < 2; time++) {
    await page.getByRole('link', { name: 'Privacy notice' }).click()
    await expect(page.getByRole('heading', { name: 'Privacy notice' })).toBeFocused()
    await expect(page.getByRole('heading', { name: 'Privacy notice' })).toBeInViewport()
  }
})

test('nothing is cut off on the smallest phone or with text twice as large', async ({ page }) => {
  for (const address of ['/', '/players/105', '/track-record', '/about']) {
    await page.setViewportSize({ width: 320, height: 640 })
    await page.goto(address)
    await expect(page.getByRole('heading', { level: 1 })).toBeVisible()
    await fitsTheScreen(page)
    await page.setViewportSize({ width: 390, height: 844 })
    await page.evaluate(() => { document.documentElement.style.fontSize = '200%' })
    await fitsTheScreen(page)
  }
})
