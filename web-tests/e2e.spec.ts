import { test, expect } from "@playwright/test";
import fs from "node:fs";
import path from "node:path";

const runDir = process.env.SAYONARA_E2E_DIR ?? path.join(process.cwd(), ".e2e-run");
const token = "e2e-token";
const auth = { Authorization: `Bearer ${token}` };

async function connect(page: import("@playwright/test").Page) {
  await page.goto("/");
  await expect(page.getByText("Sayonara").first()).toBeVisible();

  // Compose Web renders text fields as canvas nodes; click the semantics node and type.
  await page.getByRole("textbox").nth(1).click({ force: true });
  await page.keyboard.type(token);
  await page.keyboard.press("Enter");
  await expect(page.getByText("Connected").first()).toBeVisible({ timeout: 60_000 });

  // Configure the numbered layout before the New Job screen loads it.
  const settingsResponse = await page.request.get("/api/settings", { headers: auth });
  const etag = settingsResponse.headers()["etag"];
  const settings = await settingsResponse.json();
  settings.layout.defaultTemplate = "{artist}/{album}/{track:02} - {title}";
  settings.plex.scanWaitSeconds = 0;
  settings.plex.matchWaitSeconds = 0;
  settings.plex.matchTimeoutSeconds = 10;
  await page.request.put("/api/settings", {
    headers: { ...auth, "If-Match": etag, "Content-Type": "application/json" },
    data: settings,
  });

  await page.getByRole("button", { name: "Continue" }).click({ force: true });
  await expect(page.getByText("New Job").first()).toBeVisible();
}

async function typeSource(page: import("@playwright/test").Page, value: string) {
  await page.getByRole("textbox", { name: "Source URL" }).click({ force: true });
  await page.keyboard.type(value);
  await page.keyboard.press("Enter");
}

test("album resolve, download, library delete and review playlist", async ({ page }) => {
  await connect(page);

  await typeSource(page, "https://open.spotify.com/album/album1");
  await expect(page.getByText("Test Album").first()).toBeVisible({ timeout: 60_000 });
  await expect(page.getByText("Spotify album · 5 tracks")).toBeVisible();
  await expect(page.getByText("In library").first()).toBeVisible();

  await page.mouse.move(900, 500);
  await page.mouse.wheel(0, 800);
  await page.waitForTimeout(300);
  await page.getByRole("button", { name: /05 Track Five/ }).click({ force: true });
  await page.getByText("Download 4 tracks", { exact: true }).click({ force: true });

  await expect(page.getByText("Completed").first()).toBeVisible({ timeout: 120_000 });
  await expect(page.getByText("3/5 published").first()).toBeVisible();
  await page.waitForTimeout(2000);

  await page.getByRole("button", { name: "Downloaded", exact: true }).click({ force: true });
  await expect(page.getByText("Track Two").first()).toBeVisible({ timeout: 30_000 });
  await expect(page.getByText("Track Four").first()).toBeVisible();

  const albumDir = path.join(runDir, "library/Test Artist/Test Album");
  const files = fs.readdirSync(albumDir);
  expect(files.filter((name) => name.endsWith(".mp3"))).toHaveLength(4);
  expect(files.some((name) => name.includes(".sayonara-part"))).toBeFalsy();

  // Delete one track from the library, with confirmation.
  // Compose's web accessibility overlay lags the canvas after navigation, so wait for the
  // full row action tree before clicking; otherwise the click lands on a stale node.
  const deleteButtons = page.getByRole("button", { name: "Delete" });
  await expect(deleteButtons).toHaveCount(3);
  await deleteButtons.first().click({ force: true });
  await expect(page.getByText("Delete from library?")).toBeVisible();
  await deleteButtons.last().click({ force: true });
  await expect.poll(() => fs.readdirSync(albumDir).filter((name) => name.endsWith(".mp3")).length)
    .toBe(3);

  // ListenBrainz weekly: one below-threshold track, choose candidate 1.
  await page.goto("/new");
  await expect(page.getByText("New Job").first()).toBeVisible({ timeout: 30_000 });
  await typeSource(page, "listenbrainz:testuser");
  await expect(page.getByText("Weekly Jams").first()).toBeVisible({ timeout: 60_000 });
  await page.mouse.move(900, 500);
  await page.mouse.wheel(0, 800);
  await page.waitForTimeout(300);
  await page.getByText("Download 1 tracks", { exact: true }).click({ force: true });

  await expect(page.getByText("Needs review").first()).toBeVisible({ timeout: 120_000 });
  await page.getByRole("button", { name: "Use candidate 1" }).click({ force: true });
  await expect(page.getByText("Completed", { exact: true }).first()).toBeVisible({ timeout: 120_000 });
  await page.waitForTimeout(3000);

  const calls = JSON.parse(fs.readFileSync(path.join(runDir, "plex-calls.json"), "utf8"));
  expect(calls.refreshes).toContain("/data/Music/Test Artist/Test Album");
  expect(calls.locks.length).toBeGreaterThanOrEqual(3);
  expect(calls.playlists.map((p: { title: string }) => p.title)).toContain("Weekly Playlist 2026-05-05");
  const playlist = calls.playlists.find((p: { title: string }) => p.title === "Weekly Playlist 2026-05-05");
  expect(playlist.uri).toContain("metadata/");

  const stagingEntries = fs.existsSync(path.join(runDir, "staging"))
    ? fs.readdirSync(path.join(runDir, "staging"))
    : [];
  expect(stagingEntries).toHaveLength(0);
});
