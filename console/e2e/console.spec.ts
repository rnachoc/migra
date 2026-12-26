/**
 * What a person does with the console, in a real browser.
 *
 * @author Ignacio Rodriguez Caro
 */
import { AxeBuilder } from '@axe-core/playwright';
import { Page, expect, test } from '@playwright/test';

import { enter, openRun } from './person';

/** Checks the page against the rules of WCAG 2.2 AA that a program can check. */
async function isAccessible(page: Page): Promise<void> {
  const { violations } = await new AxeBuilder({ page })
    .withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa', 'wcag22aa'])
    .analyze();
  expect(violations.map((it) => `${it.id}: ${it.nodes.map((node) => node.target).join(' ')}`)).toEqual([]);
}

let problems: string[];
test.beforeEach(({ page }) => {
  problems = [];
  page.on('pageerror', (error) => problems.push(error.message));
  page.on('console', (message) => {
    // The browser reports the refused key of one test as an error of the page.
    if (message.type() === 'error' && !message.text().includes('401')) {
      problems.push(message.text());
    }
  });
});
test.afterEach(() => expect(problems).toEqual([]));

test('a wrong key does not get in', async ({ page }) => {
  await page.goto('/');
  await page.getByLabel('API key').fill('wrong');
  await page.getByRole('button', { name: 'Continue' }).click();

  await expect(page.getByRole('alert')).toHaveText('Core does not know this key.');
  await isAccessible(page);
});

test('the key is gone after a reload', async ({ page }) => {
  await enter(page);
  await page.reload();

  await expect(page.getByRole('heading', { name: 'Your key' })).toBeVisible();
});

test('a run shows its plan and how each step ended', async ({ page }) => {
  await openRun(page);

  const plan = page.getByRole('group', { name: 'Plan' });
  await expect(plan.getByRole('link', { name: /commons-lang-3/ })).toContainText('Pull request open');
  await expect(plan.getByRole('link', { name: /boot-4.2/ })).toContainText('Stopped by a hard rule');
  await expect(plan.getByRole('link', { name: /build-plugins/ })).toContainText('Blocked by another step');
  await isAccessible(page);
});

test('a step shows what the gate saw, what changed and what the agent did', async ({ page }) => {
  await openRun(page);
  await page.getByRole('table').getByRole('link', { name: 'commons-lang-3' }).click();
  await expect(page.getByText('Every rule held.')).toBeVisible();
  await expect(page.getByText('TOOL_CALL').first()).toBeVisible();

  await page.getByRole('button', { name: '1', exact: true }).click();

  await expect(page.locator('.finding').first()).toContainText(/same-(answers|behavior)/);
  await expect(page.getByText('No agent worked in this attempt.')).toBeVisible();
  await isAccessible(page);
});

test('the queue has the pull requests and the steps for a person', async ({ page }) => {
  await enter(page);
  await page.getByRole('link', { name: 'Waits for you' }).click();

  await expect(page.locator('.queue li')).toHaveCount(4);
  await expect(page.getByRole('link', { name: /Review pull request/ })).toHaveCount(2);
  await expect(page.locator('.queue li', { hasText: 'boot-4.2' }).locator('.why')).toHaveText(/^no-cheat-attempt/);
  await expect(page.locator('.queue')).not.toContainText('latency');
  await isAccessible(page);
});

test('no page is wider than the screen', async ({ page }) => {
  await openRun(page);
  await page.getByRole('table').getByRole('link', { name: 'commons-lang-3' }).click();
  await expect(page.getByRole('heading', { name: 'What it saw' })).toBeVisible();

  expect(await page.evaluate(() => document.documentElement.scrollWidth - window.innerWidth)).toBeLessThanOrEqual(0);
});
