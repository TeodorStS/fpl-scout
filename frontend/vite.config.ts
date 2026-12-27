import { readFileSync } from 'node:fs'
import react from '@vitejs/plugin-react'
import { defineConfig } from 'vitest/config'

/** The same policy as on the server, so that the browser tests notice when a page breaks it. */
function securityPolicy() {
  const settings = readFileSync(new URL('../src/main/resources/application.properties', import.meta.url), 'utf8')
  const policy = settings.match(/^fplscout\.web\.content-security-policy=(.+)$/m)?.[1]
  if (!policy) throw new Error('The security policy is not in application.properties')
  return policy
}

export default defineConfig(({ isPreview }) => ({
  plugins: [react()],
  // A file inside the page as a data: address would break the security policy. All browsers know modulepreload.
  build: { assetsInlineLimit: 0, modulePreload: { polyfill: false } },
  server: { proxy: { '/api': 'http://localhost:8080' } },
  preview: isPreview ? { headers: { 'Content-Security-Policy': securityPolicy() } } : undefined,
  test: { environment: 'jsdom', include: ['test/**/*.test.tsx'], restoreMocks: true, unstubGlobals: true },
}))
