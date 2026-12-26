/**
 * The end-to-end tests of the console, against a core that e2e/server.mjs plays.
 *
 * @author Ignacio Rodriguez Caro
 */
import { defineConfig, devices } from '@playwright/test';

export default defineConfig({
  testDir: 'e2e',
  outputDir: '/tmp/test-results',
  reporter: 'list',
  forbidOnly: true,
  use: { baseURL: 'http://127.0.0.1:4300', trace: 'off' },
  webServer: [
    { command: 'node e2e/server.mjs', url: 'http://127.0.0.1:4300/' },
    { command: 'node e2e/pages.mjs', url: 'http://127.0.0.1:4301/migra/' },
  ],
  projects: [
    { name: 'desktop', use: { ...devices['Desktop Chrome'], viewport: { width: 1280, height: 900 } } },
    { name: 'phone', use: { ...devices['Pixel 7'] } },
  ],
});
