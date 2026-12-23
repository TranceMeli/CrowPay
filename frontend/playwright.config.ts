import { defineConfig } from '@playwright/test'

const port = process.env.CROWPAY_E2E_FRONTEND_PORT ?? '5188'
if (!/^\d{1,5}$/.test(port) || Number(port) < 1 || Number(port) > 65535) {
  throw new Error('CROWPAY_E2E_FRONTEND_PORT must be a valid port.')
}
const url = `http://localhost:${port}`

export default defineConfig({
  testDir: './e2e',
  reporter: process.env.CROWPAY_JUNIT_FILE
    ? [['list'], ['junit', { outputFile: process.env.CROWPAY_JUNIT_FILE }],
      ['html', { open: 'never', outputFolder: process.env.CROWPAY_JUNIT_FILE + '-html' }]]
    : 'list',
  workers: 1,
  timeout: 90000,
  expect: { timeout: 10000 },
  use: {
    baseURL: url, channel: process.env.GITHUB_ACTIONS ? undefined : 'msedge',
    trace: 'retain-on-failure', screenshot: 'only-on-failure',
  },
  webServer: {
    command: process.env.GITHUB_ACTIONS
      ? `npm run preview -- --port ${port} --strictPort`
      : `npm run dev -- --port ${port} --strictPort --bypass-lock`,
    url,
    reuseExistingServer: false,
  },
})
