/** Tests of the pages with a core that the test plays. Author: Ignacio Rodriguez Caro */
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter, withComponentInputBinding } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';

import { routes } from '../app.routes';
import { Session } from '../core/session';
import { aRun, aStep, anAttempt, someEvidence } from '../core/testing';

const run = aRun({ status: 'FINISHED' });
const base = `/api/v1/runs/${run.id}`;
const steps = [
  {
    ...aStep('log4j-2', [], 'READY'),
    pullRequest: 4,
    decisions: [
      anAttempt({
        outcome: 'RETRY',
        findings: [{ rule: 'builds', severity: 'RETRY', measured: false, actual: null, limit: 0, hint: 'The build.' }],
      }),
      anAttempt({ attempt: 2 }),
    ],
  },
  aStep('boot-2.7', ['log4j-2'], 'BLOCKED'),
];

describe('pages', () => {
  let server: HttpTestingController;
  let harness: RouterTestingHarness;

  /** Answers the next request to an address once the page has sent it. */
  async function answer(url: string, body: object): Promise<void> {
    await vi.waitFor(() => {
      TestBed.tick();
      server.expectOne(url).flush(body);
    });
  }

  /** Waits until the page has drawn a text. */
  async function shows(expected: string): Promise<void> {
    await vi.waitFor(() => {
      TestBed.tick();
      expect(text()).toContain(expected);
    });
  }

  /** Returns the text of the page. */
  function text(): string {
    return harness.routeNativeElement?.textContent ?? '';
  }

  beforeEach(async () => {
    TestBed.configureTestingModule({
      providers: [provideRouter(routes, withComponentInputBinding()), provideHttpClient(), provideHttpClientTesting()],
    });
    server = TestBed.inject(HttpTestingController);
    TestBed.inject(Session).start('key');
    harness = await RouterTestingHarness.create();
  });

  it('asks for a key first', async () => {
    TestBed.inject(Session).end();
    await harness.navigateByUrl('/runs');

    expect(text()).toContain('Your key');
  });

  it('lists the runs', async () => {
    void harness.navigateByUrl('/runs');
    await answer('/api/v1/runs', [run]);

    await shows('dev-0');
    await shows('Finished');
  });

  it('shows a run with a link to its pull request', async () => {
    void harness.navigateByUrl(`/runs/${run.id}`);
    await answer(base, { run, steps });
    await answer('/api/v1/settings', { forgeUrl: 'http://127.0.0.1:3002/maintainer' });
    await answer(`${base}/audit`, []);

    await shows('1 of 2 steps have a pull request');
    expect(harness.routeNativeElement?.querySelector('a[href$="/dev-0/pulls/4"]')).not.toBeNull();
  });

  it('starts with the last attempt of a step and shows another one', async () => {
    void harness.navigateByUrl(`/runs/${run.id}/steps/log4j-2`);
    await answer(base, { run, steps });
    await answer(`${base}/steps/log4j-2/attempts/2/evidence`, someEvidence());
    await shows('Every rule held.');

    harness.routeNativeElement?.querySelector<HTMLButtonElement>('.attempts button')?.click();
    await answer(`${base}/steps/log4j-2/attempts/1/evidence`, someEvidence());

    await shows('Nobody could measure this.');
  });

  it('only queues what a person can do something about', async () => {
    void harness.navigateByUrl('/queue');
    await answer('/api/v1/runs', [run]);
    await answer(base, { run, steps });
    await answer('/api/v1/settings', { forgeUrl: null });

    await shows('log4j-2');
    expect(harness.routeNativeElement?.querySelectorAll('.queue li').length).toBe(1);
  });
});
