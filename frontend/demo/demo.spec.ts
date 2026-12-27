import { expect, test } from '@playwright/test'

/** The real app with its real database and invented players, as a stranger starts it: docker compose up. */
test('the demo shows the picks, a player and the track record', async ({ page }) => {
  const problems: string[] = []
  page.on('console', (message) => { if (['error', 'warning'].includes(message.type())) problems.push(message.text()) })
  page.on('pageerror', (error) => problems.push(error.message))

  await page.goto('/')
  await expect(page.getByRole('heading', { level: 1, name: 'Picks for gameweek 18' })).toBeVisible()
  await expect(page.getByText('These picks may be out of date.')).toBeHidden()
  await page.getByRole('radio', { name: 'Midfielders' }).check({ force: true })
  await expect(page.getByRole('rowheader').first()).toContainText('Midfielder')
  const link = page.getByRole('rowheader').first().getByRole('link')
  const name = (await link.textContent())!
  await link.click()
  await expect(page.getByRole('heading', { level: 1, name })).toBeVisible()
  await expect(page.getByRole('heading', { name: 'Next 4 matches' })).toBeVisible()

  await page.getByRole('link', { name: 'Track record' }).click()
  await expect(page.getByRole('row', { name: /^Gameweek 17 .*Not finished$/ })).toBeVisible()
  await expect(page.getByRole('row', { name: /^Gameweek 12 [\d.]+ [\d.]+$/ })).toBeVisible()
  await expect(page.getByRole('heading', { name: 'By position' })).toBeVisible()
  expect(problems).toEqual([])
})
