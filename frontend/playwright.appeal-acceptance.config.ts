import { defineConfig } from '@playwright/test'
export default defineConfig({
  testDir: './tests/e2e',
  testMatch: [
    'review-appeal-pages.spec.ts',
    'review-appeal-access-pages.spec.ts',
    'review-appeal-decision-pages.spec.ts',
    'review-appeal-notification-pages.spec.ts',
    'review-appeal-acceptance.spec.ts',
  ],
  fullyParallel: false,
  workers: 1,
  retries: 0,
  reporter: [['list'], ['json']],
  use: {
    baseURL: 'http://127.0.0.1:5176',
    channel: 'msedge',
    viewport: { width: 1440, height: 1000 },
    trace: 'off',
    screenshot: 'only-on-failure',
  },
  webServer: {
    command: 'npm run dev -- --config vite.appeal-test.config.ts',
    url: 'http://127.0.0.1:5176',
    reuseExistingServer: false,
    timeout: 30000,
  },
})
