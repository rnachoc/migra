/**
 * Records the video of the README: a walk through the recorded run. It runs only for `make console-video`.
 *
 * @author Ignacio Rodriguez Caro
 */
import { expect, test } from '@playwright/test';

const FOLDER = process.env['MIGRA_VIDEO'];
/** How long a person needs to read a moment, in milliseconds. */
const READING = 1800;
const SIZE = { width: 1280, height: 900 };
test.use({ viewport: SIZE, video: { mode: FOLDER ? 'on' : 'off', size: SIZE } });
test.skip(({ isMobile }) => !FOLDER || isMobile, 'only make console-video needs it');

test('a walk through the run', async ({ page }) => {
  test.setTimeout(120_000);
  /** Gives the person who watches time to read. */
  const pause = (): Promise<void> => page.waitForTimeout(READING);
  await page.goto('http://127.0.0.1:4301/migra/');
  await expect(page.getByRole('group', { name: 'Plan' })).toBeVisible();
  await pause();

  // The first attempt of the first step: green tests, and another behavior.
  await page.getByRole('button', { name: 'Next' }).click();
  await pause();
  await page.getByRole('link', { name: 'Open the step' }).click();
  await expect(page.locator('.finding').first()).toBeVisible();
  await pause();
  await pause();
  await page.getByRole('link', { name: /^Run / }).click();

  while (await page.getByRole('button', { name: 'Next' }).isEnabled()) {
    await page.getByRole('button', { name: 'Next' }).click();
    await pause();
  }
  await page.getByRole('link', { name: 'Waits for you' }).click();
  await pause();
  await pause();

  const video = page.video();
  await page.close();
  await video?.saveAs(`${FOLDER}/replay.webm`);
});
