import { defineConfig } from '@playwright/test'

const url = 'http://localhost:4198'
export default defineConfig({
  testDir: './quality',
  workers: 1,
  reporter: [['list'], ['junit', { outputFile: 'playwright-report/quality.xml' }]],
  use: { baseURL: url },
  projects: [
    { name: 'Chromium', use: { browserName: 'chromium', channel: process.env.GITHUB_ACTIONS ? undefined : 'msedge' } },
    ...(process.env.GITHUB_ACTIONS ? [
      { name: 'Firefox', use: { browserName: 'firefox' as const } },
      { name: 'WebKit', use: { browserName: 'webkit' as const } },
    ] : []),
  ],
  webServer: { command: 'npm run preview -- --port 4198 --strictPort', url },
})
