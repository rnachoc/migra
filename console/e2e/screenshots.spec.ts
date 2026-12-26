/**
 * Takes the pictures of the README from the recorded run. It runs only for `make console-screenshots`.
 *
 * @author Ignacio Rodriguez Caro
 */
import { expect, test } from '@playwright/test';

import { enter, openRun } from './person';

const FOLDER = process.env['MIGRA_SCREENSHOTS'];
test.skip(({ isMobile }) => !FOLDER || isMobile, 'only make console-screenshots needs them');

test('the plan of a run', async ({ page }) => {
  await openRun(page);
  await page.screenshot({ path: `${FOLDER}/console-run.png`, fullPage: true });
});

test('the evidence of an attempt that changed behavior', async ({ page }) => {
  await openRun(page);
  await page.getByRole('table').getByRole('link', { name: 'commons-lang-3' }).click();
  await page.getByRole('button', { name: '1', exact: true }).click();
  await expect(page.locator('.finding').first()).toBeVisible();
  await page.screenshot({ path: `${FOLDER}/console-step.png` });
});

test('what waits for a person', async ({ page }) => {
  await enter(page);
  await page.getByRole('link', { name: 'Waits for you' }).click();
  await expect(page.locator('.queue li').first()).toBeVisible();
  await page.screenshot({ path: `${FOLDER}/console-queue.png` });
});
