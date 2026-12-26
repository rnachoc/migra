/**
 * The list of runs.
 *
 * @author Ignacio Rodriguez Caro
 */
import { DatePipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, inject } from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';

import { Api } from '../core/api';
import { Run } from '../core/model';
import { Label } from '../core/words';
import { LoadState } from '../shared/load-state';
import { StatusTag } from '../shared/status-tag';

const LABELS: Readonly<Record<Run['status'], Label>> = {
  RUNNING: { text: 'Running', tone: 'warn' },
  // It says nothing about how good the steps are.
  FINISHED: { text: 'Finished', tone: 'idle' },
  FAILED: { text: 'Did not start', tone: 'bad' },
};

/** The newest runs, the last one first. */
@Component({
  selector: 'app-runs-page',
  imports: [DatePipe, LoadState, RouterLink, StatusTag],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <h1>Runs</h1>
    @if (runs.hasValue()) {
      <div class="wide">
        <table>
          <thead>
            <tr>
              <th scope="col">Application</th>
              <th scope="col">Status</th>
              <th scope="col">Started</th>
              <th scope="col">Ended</th>
              <th scope="col">Started by</th>
            </tr>
          </thead>
          <tbody>
            @for (run of runs.value(); track run.id) {
              <tr>
                <th scope="row">
                  <a [routerLink]="['/runs', run.id]">{{ run.target }}</a> <code>{{ run.id.slice(0, 8) }}</code>
                </th>
                <td><app-status-tag [label]="labels[run.status]" /></td>
                <td>{{ run.createdAt | date: 'yyyy-MM-dd HH:mm' }}</td>
                <td>{{ run.finishedAt ? (run.finishedAt | date: 'yyyy-MM-dd HH:mm') : 'not yet' }}</td>
                <td>{{ run.startedBy }}</td>
              </tr>
            } @empty {
              <tr>
                <td colspan="5">Nobody has started a run yet.</td>
              </tr>
            }
          </tbody>
        </table>
      </div>
    } @else {
      <app-load-state [error]="runs.error()" />
    }
  `,
})
export class RunsPage {
  private readonly api = inject(Api);
  protected readonly labels = LABELS;
  protected readonly runs = rxResource({ stream: () => this.api.runs() });
}
