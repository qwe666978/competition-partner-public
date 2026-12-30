import { defineConfig } from '@playwright/test'

export default defineConfig({
  testDir: './tests/e2e',
  // This suite needs its own backend/database and is run by its dedicated script.
  testIgnore: [
    'review-appeal-pages.spec.ts',
    'review-appeal-access-pages.spec.ts',
    'review-appeal-decision-pages.spec.ts',
    'review-appeal-notification-pages.spec.ts',
    'review-appeal-acceptance.spec.ts',
  ],
  fullyParallel: false,
  workers: 1,
  retries: 0,
  reporter: [['list'], ['html', { open: 'never' }]],
  use: {
    baseURL: 'http://127.0.0.1:5173',
    channel: process.env.PLAYWRIGHT_CHANNEL ?? (process.env.CI ? undefined : 'msedge'),
    viewport: { width: 1440, height: 1000 },
    trace: 'retain-on-failure',
    screenshot: 'only-on-failure',
  },
  webServer: {
    command: 'npm run dev -- --config vite.e2e.config.ts',
    url: 'http://127.0.0.1:5173',
    reuseExistingServer: false,
    timeout: 30000,
  },
})
