/**
 * What a visitor does with the recorded run, in a real browser and without core.
 *
 * @author Ignacio Rodriguez Caro
 */
import { AxeBuilder } from '@axe-core/playwright';
import { expect, test } from '@playwright/test';

test('a visitor walks through the run and sees why a step stopped', async ({ page }) => {
  const problems: string[] = [];
  const asked: string[] = [];
  page.on('pageerror', (error) => problems.push(error.message));
  page.on('console', (message) => message.type() === 'error' && problems.push(message.text()));
  page.on('request', (request) => asked.push(new URL(request.url()).pathname));

  await page.goto('http://127.0.0.1:4301/migra/');
  const plan = page.getByRole('group', { name: 'Plan' });
  await expect(page.getByText(/\b1 of \d+: The run starts/)).toBeVisible();
  await expect(plan.getByText('Waiting').first()).toBeVisible();
  await expect(plan.getByText('Pull request open')).toHaveCount(0);

  await page.getByRole('button', { name: 'Next' }).click();
  await expect(page.getByText(/\b2 of \d+: .*attempt 1/)).toBeVisible();
  await page.getByRole('slider', { name: 'Moment of the run' }).press('End');
  await expect(plan.getByRole('link', { name: /boot-4.2/ })).toContainText('Stopped by a hard rule');
  await expect(page.getByRole('button', { name: 'Next' })).toBeDisabled();

  const { violations } = await new AxeBuilder({ page }).withTags(['wcag2a', 'wcag2aa', 'wcag22aa']).analyze();
  expect(violations.map((it) => it.id)).toEqual([]);
  expect(problems).toEqual([]);
  expect(asked.filter((path) => !path.startsWith('/migra/'))).toEqual([]);
});
