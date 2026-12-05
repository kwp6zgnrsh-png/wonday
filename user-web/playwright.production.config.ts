import { defineConfig } from '@playwright/test';
import base from './playwright.config';

export default defineConfig({
  ...base,
  testDir: './tests/production',
  use: { ...base.use, baseURL: 'http://127.0.0.1:5182' },
  webServer: {
    command: 'npm run preview -- --host 127.0.0.1 --port 5182',
    url: 'http://127.0.0.1:5182',
    reuseExistingServer: false,
  },
});
