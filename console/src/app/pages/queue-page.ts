/**
 * What waits for a person.
 *
 * @author Ignacio Rodriguez Caro
 */
import { ChangeDetectionStrategy, Component, inject } from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import { forkJoin, map, of, switchMap } from 'rxjs';

import { Api } from '../core/api';
import { Run, RunDetails, RunStep } from '../core/model';
import { pullRequestUrl, statusLabel, waitsForPerson } from '../core/words';
import { LoadState } from '../shared/load-state';
import { StatusTag } from '../shared/status-tag';

/** How many of the newest runs the page looks at. */
const RUNS = 10;

/** A step with its run. */
interface Waiting {
  readonly run: Run;
  readonly step: RunStep;
}

/**
 * The pull requests that a person can approve, and the steps that a person has to solve. The approval itself happens in
 * the git host, because Migra has no right to merge (ADR 0005).
 */
@Component({
  selector: 'app-queue-page',
  imports: [LoadState, RouterLink, StatusTag],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <h1>Waits for you</h1>
    <p>
      You approve a pull request in the git host. Migra cannot merge it. A pull request stays on this list after you
      merged it, because core does not ask the git host.
    </p>
    @if (waiting.hasValue()) {
      <ul class="queue">
        @for (it of waiting.value(); track it.run.id + it.step.plan.id) {
          <li>
            <app-status-tag [label]="label(it.step)" />
            <a [routerLink]="['/runs', it.run.id, 'steps', it.step.plan.id]">{{ it.step.plan.id }}</a>
            <span>of {{ it.run.target }}</span>
            <span class="why">{{ why(it.step) }}</span>
            @if (url(it); as address) {
              <a [href]="address" target="_blank" rel="noopener noreferrer"
                >Review pull request {{ it.step.pullRequest }}</a
              >
            }
          </li>
        } @empty {
          <li>Nothing waits for you.</li>
        }
      </ul>
    } @else {
      <app-load-state [error]="waiting.error()" />
    }
  `,
})
export class QueuePage {
  private readonly api = inject(Api);
  private readonly settings = rxResource({ stream: () => this.api.settings() });
  protected readonly waiting = rxResource({
    stream: () =>
      this.api.runs().pipe(
        switchMap((runs) =>
          runs.length ? forkJoin(runs.slice(0, RUNS).map((run) => this.api.run(run.id))) : of<RunDetails[]>([]),
        ),
        map((all) =>
          all.flatMap(({ run, steps }): Waiting[] => steps.filter(waitsForPerson).map((step) => ({ run, step }))),
        ),
      ),
  });

  /** Returns the words for the status of a step. */
  protected label(step: RunStep) {
    return statusLabel(step.status);
  }

  /** Names the rules behind the last decision. What nobody could measure is only a consequence of them. */
  protected why(step: RunStep): string {
    const findings = step.decisions.at(-1)?.findings ?? [];
    const measured = findings.filter((finding) => finding.measured);
    return (measured.length ? measured : findings).map((finding) => finding.rule).join(', ');
  }

  /** Returns the address of a pull request. */
  protected url(it: Waiting): string | null {
    const forge = this.settings.hasValue() ? this.settings.value().forgeUrl : null;
    return pullRequestUrl(forge, it.run.target, it.step.pullRequest);
  }
}
