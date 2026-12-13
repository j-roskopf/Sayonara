import { defineConfig, devices } from "@playwright/test";

const port = process.env.SAYONARA_E2E_PORT ?? "8080";

export default defineConfig({
  testDir: "./web-tests",
  timeout: 180_000,
  expect: {
    timeout: 15_000,
    toHaveScreenshot: { maxDiffPixelRatio: 0.05 },
  },
  snapshotPathTemplate: "web-tests/screenshots/{arg}{ext}",
  fullyParallel: false,
  workers: 1,
  reporter: [["list"], ["html", { open: "never" }]],
  use: {
    baseURL: `http://127.0.0.1:${port}`,
    trace: "retain-on-failure",
    screenshot: "only-on-failure",
  },
  webServer: process.env.SAYONARA_E2E_EXTERNAL === "1"
    ? undefined
    : {
        command: "bash scripts/e2e/run-e2e-server.sh",
        url: `http://127.0.0.1:${port}/api/health`,
        reuseExistingServer: false,
        timeout: 240_000,
      },
  projects: [{ name: "chromium", use: { ...devices["Desktop Chrome"] } }],
});
