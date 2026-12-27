import { defineConfig } from '@playwright/test'

export default defineConfig({
  testDir: 'e2e',
  fullyParallel: true,
  forbidOnly: !!process.env.CI,
  use: { baseURL: 'http://localhost:4173', timezoneId: 'Europe/Dublin' },
  projects: [
    { name: 'phone', use: { viewport: { width: 390, height: 844 }, hasTouch: true } },
    { name: 'laptop', use: { viewport: { width: 1280, height: 800 }, colorScheme: 'dark' } },
  ],
  webServer: { command: 'npm run preview -- --strictPort', port: 4173, reuseExistingServer: false },
})
