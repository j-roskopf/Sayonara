import { test, expect } from "@playwright/test";

test.describe.configure({ mode: "serial" });

test("visual screens", async ({ page }) => {
  await page.goto("/");
  await expect(page.getByText("Sayonara").first()).toBeVisible();
  await expect(page).toHaveScreenshot("connect-light.png", { fullPage: true });

  await page.getByRole("textbox").nth(1).click({ force: true });
  await page.keyboard.type("e2e-token");
  await page.keyboard.press("Enter");
  await expect(page.getByText("Connected").first()).toBeVisible({ timeout: 60_000 });
  await page.getByRole("button", { name: "Continue" }).click({ force: true });
  await expect(page.getByText("New Job").first()).toBeVisible();
  await expect(page).toHaveScreenshot("new-job-empty.png", { fullPage: true });

  await page.getByRole("textbox", { name: "Source URL" }).click({ force: true });
  await page.keyboard.type("https://open.spotify.com/album/album1");
  await page.keyboard.press("Enter");
  await expect(page.getByText("Test Album").first()).toBeVisible({ timeout: 60_000 });
  await expect(page).toHaveScreenshot("new-job-preview.png", { fullPage: true });

  await page.getByRole("button", { name: "Jobs", exact: true }).click({ force: true });
  await page.waitForTimeout(500);
  await expect(page).toHaveScreenshot("jobs-list.png", { fullPage: true });

  await page.getByRole("button", { name: "Downloaded", exact: true }).click({ force: true });
  await page.waitForTimeout(500);
  await expect(page).toHaveScreenshot("downloaded.png", { fullPage: true });

  await page.getByRole("button", { name: "Settings", exact: true }).click({ force: true });
  await page.waitForTimeout(800);
  await expect(page).toHaveScreenshot("settings-server.png", { fullPage: true });
});
