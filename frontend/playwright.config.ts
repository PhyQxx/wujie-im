import { defineConfig } from '@playwright/test'
export default defineConfig({ testDir: './e2e', testMatch: '**/*.e2e.ts', workers: 1, timeout: 45000, use: { baseURL: 'http://localhost:3001', channel: 'chrome', headless: true, viewport: { width: 1280, height: 900 }, screenshot: 'only-on-failure' } })
