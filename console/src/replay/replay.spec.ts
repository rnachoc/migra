/** Tests of the page that plays a recorded run. Author: Ignacio Rodriguez Caro */
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter, withComponentInputBinding } from '@angular/router';

import { routes } from '../app/app.routes';
import { Session } from '../app/core/session';
import { aRun, aStep, anAttempt } from '../app/core/testing';
import { RECORDING, play } from './player';
import { Replay } from './replay';

describe('Replay', () => {
  it('shows the run as it was at each moment', async () => {
    const run = aRun({ status: 'FINISHED' });
    const steps = [{ ...aStep('a', [], 'ABORTED'), decisions: [anAttempt({ outcome: 'ABORT_STEP' })] }];
    const audit = ['RUN_STARTED', 'GATE_DECISION'].map((type, seq) => ({ seq, type, actor: '', hash: '' }));
    const path = `/api/v1/runs/${run.id}`;
    const answers = { '/api/v1/runs': [run], [path]: { run, steps }, [`${path}/audit`]: audit };
    TestBed.configureTestingModule({
      providers: [
        provideRouter(routes, withComponentInputBinding()),
        provideHttpClient(withInterceptors([play])),
        { provide: RECORDING, useValue: { answers } },
      ],
    });
    TestBed.inject(Session).startWithoutKey();
    const fixture = TestBed.createComponent(Replay);
    const page = fixture.nativeElement as HTMLElement;
    await TestBed.inject(Router).navigate(['/runs', run.id]);
    await fixture.whenStable();
    expect(page.querySelector('tbody')?.textContent).toContain('Waiting');
    expect(page.textContent).not.toContain('Forget the key');

    [...page.querySelectorAll('button')].find((button) => button.textContent?.includes('Next'))?.click();
    await fixture.whenStable();

    expect(page.querySelector('[role=status]')?.textContent).toContain('2 of 2: a, attempt 1: stop the step');
    expect(page.querySelector('tbody')?.textContent).toContain('Stopped by a hard rule');
  });
});
