/**
 * One run: its plan, its steps and its audit log.
 *
 * @author Ignacio Rodriguez Caro
 */
import { DatePipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, DestroyRef, computed, inject, input } from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';

import { Api } from '../core/api';
import { RunStep } from '../core/model';
import { pullRequestUrl, statusLabel } from '../core/words';
import { LoadState } from '../shared/load-state';
import { PlanGraph } from '../shared/plan-graph';
import { StatusTag } from '../shared/status-tag';

const REFRESH_MILLIS = 5000;

/** Shows a run, and asks core again every few seconds until it ends. */
@Component({
  selector: 'app-run-page',
  imports: [DatePipe, LoadState, PlanGraph, RouterLink, StatusTag],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <nav aria-label="Path"><a routerLink="/runs">Runs</a></nav>
    @if (details.hasValue()) {
      @let run = details.value().run;
      <h1>{{ run.target }}</h1>
      <p>
        Run <code>{{ run.id }}</code
        >, started by {{ run.startedBy }}. {{ ready() }} of {{ details.value().steps.length }} steps have a pull
        request.
      </p>

      <h2>Plan</h2>
      <app-plan-graph [runId]="run.id" [steps]="details.value().steps" />

      <h2>Steps</h2>
      <div class="wide">
        <table>
          <thead>
            <tr>
              <th scope="col">Step</th>
              <th scope="col">Status</th>
              <th scope="col">Attempts</th>
              <th scope="col">Java</th>
              <th scope="col">Pull request</th>
            </tr>
          </thead>
          <tbody>
            @for (step of details.value().steps; track step.plan.id) {
              <tr>
                <th scope="row">
                  <a [routerLink]="['/runs', run.id, 'steps', step.plan.id]">{{ step.plan.id }}</a>
                </th>
                <td><app-status-tag [label]="label(step)" /></td>
                <td>{{ step.decisions.length }}</td>
                <td>
                  {{ step.plan.javaBefore === step.plan.javaAfter ? '' : step.plan.javaBefore + ' to '
                  }}{{ step.plan.javaAfter }}
                </td>
                <td>
                  @if (url(step); as address) {
                    <a [href]="address" target="_blank" rel="noopener noreferrer">Number {{ step.pullRequest }}</a>
                  } @else {
                    {{ step.pullRequest ?? 'none' }}
                  }
                </td>
              </tr>
            }
          </tbody>
        </table>
      </div>

      <h2>Audit log</h2>
      @if (audit.hasValue()) {
        <details>
          <summary>{{ audit.value().length }} entries</summary>
          <ol class="audit">
            @for (entry of audit.value(); track entry.seq) {
              <li [value]="entry.seq">
                <time [attr.datetime]="entry.recordedAt">{{ entry.recordedAt | date: 'yyyy-MM-dd HH:mm:ss' }}</time>
                {{ entry.type }} by {{ entry.actor }} <code [title]="entry.hash">{{ entry.hash.slice(0, 12) }}</code>
              </li>
            }
          </ol>
        </details>
      } @else {
        <app-load-state [error]="audit.error()" />
      }
    } @else {
      <app-load-state [error]="details.error()" />
    }
  `,
})
export class RunPage {
  private readonly api = inject(Api);
  readonly id = input.required<string>();
  protected readonly details = rxResource({ params: () => this.id(), stream: ({ params }) => this.api.run(params) });
  protected readonly audit = rxResource({ params: () => this.id(), stream: ({ params }) => this.api.audit(params) });
  private readonly settings = rxResource({ stream: () => this.api.settings() });
  protected readonly ready = computed(() =>
    this.details.hasValue() ? this.details.value().steps.filter((step) => step.pullRequest !== null).length : 0,
  );

  /** Starts to ask again. A run that ended does not change. */
  constructor() {
    const timer = setInterval(() => {
      if (this.details.hasValue() && this.details.value().run.status === 'RUNNING') {
        this.details.reload();
        this.audit.reload();
      }
    }, REFRESH_MILLIS);
    inject(DestroyRef).onDestroy(() => clearInterval(timer));
  }

  /** Returns the words for the status of a step. */
  protected label(step: RunStep) {
    return statusLabel(step.status);
  }

  /** Returns the address of the pull request of a step. */
  protected url(step: RunStep): string | null {
    const forge = this.settings.hasValue() ? this.settings.value().forgeUrl : null;
    return this.details.hasValue() ? pullRequestUrl(forge, this.details.value().run.target, step.pullRequest) : null;
  }
}
