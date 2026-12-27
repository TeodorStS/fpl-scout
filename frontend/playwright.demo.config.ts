import { defineConfig } from '@playwright/test'

/** Looks at the demo that is already running: docker compose up --build --wait */
export default defineConfig({
  testDir: 'demo',
  use: { baseURL: 'http://localhost:8080' },
})
