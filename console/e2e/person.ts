/**
 * The first steps of a person in the console, for the tests and the screenshots.
 *
 * @author Ignacio Rodriguez Caro
 */
import { Page, expect } from '@playwright/test';

const KEY = 'the-key-of-the-tests';

/** Enters a key and waits for the runs. */
export async function enter(page: Page): Promise<void> {
  await page.goto('/');
  await page.getByLabel('API key').fill(KEY);
  await page.getByRole('button', { name: 'Continue' }).click();
  await expect(page.getByRole('heading', { name: 'Runs' })).toBeVisible();
}

/** Opens the newest run. */
export async function openRun(page: Page): Promise<void> {
  await enter(page);
  await page.getByRole('table').getByRole('link').first().click();
  await expect(page.getByRole('heading', { name: 'Plan' })).toBeVisible();
}
