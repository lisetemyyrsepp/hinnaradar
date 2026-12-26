import { defineConfig } from '@playwright/test';
import baseConfig from './playwright.config';

// Explicit opt-in; the Spring Boot backend must already be running locally.
// This mode never seeds, writes to or resets the user's database.
export default defineConfig({
  ...baseConfig,
  testMatch: '**/local-api.spec.ts',
  outputDir: 'test-results/local-api',
});
