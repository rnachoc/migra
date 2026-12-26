/**
 * One step: what the gate saw and decided in each attempt, and what is behind it.
 *
 * @author Ignacio Rodriguez Caro
 */
import { ChangeDetectionStrategy, Component, computed, inject, input, linkedSignal } from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';

import { Api } from '../core/api';
import { Finding } from '../core/model';
import { describeFacts, outcomeLabel, statusLabel } from '../core/words';
import { LoadState } from '../shared/load-state';
import { StatusTag } from '../shared/status-tag';
import { EvidenceView } from './evidence-view';

/** Shows the last attempt first. A person can choose another one. */
@Component({
  selector: 'app-step-page',
  imports: [EvidenceView, LoadState, RouterLink, StatusTag],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <nav aria-label="Path">
      <a routerLink="/runs">Runs</a> / <a [routerLink]="['/runs', id()]">Run {{ id().slice(0, 8) }}</a>
    </nav>
    <h1>{{ step() }}</h1>
    @if (details.hasValue()) {
      @if (found(); as it) {
        <p>
          <app-status-tag [label]="status(it.status)" />
          @if (it.plan.dependsOn.length) {
            It waits for {{ it.plan.dependsOn.join(', ') }}.
          }
        </p>
        @if (it.decisions.length) {
          <fieldset class="attempts">
            <legend>Attempt</legend>
            @for (decision of it.decisions; track decision.attempt) {
              <button
                type="button"
                [attr.aria-pressed]="decision.attempt === chosen()"
                (click)="chosen.set(decision.attempt)"
              >
                {{ decision.attempt }}
              </button>
            }
          </fieldset>
        } @else {
          <p>No attempt of this step has a decision.</p>
        }
        @if (attempt(); as decision) {
          <h2>What the gate said</h2>
          <p><app-status-tag [label]="outcome(decision.outcome)" /></p>
          @for (finding of decision.findings; track finding.rule) {
            <article class="finding">
              <h3>
                <code>{{ finding.rule }}</code>
              </h3>
              <p>{{ finding.hint }}</p>
              <p>{{ numbers(finding) }}</p>
            </article>
          } @empty {
            <p>Every rule held.</p>
          }

          <h2>What it saw</h2>
          <div class="wide">
            <table class="facts">
              <tbody>
                @for (fact of facts(); track fact.name) {
                  <tr>
                    <th scope="row">{{ fact.text }}</th>
                    <td>{{ fact.value }}</td>
                  </tr>
                }
              </tbody>
            </table>
          </div>
          <p class="note">
            Rules <code>{{ decision.rulesSha256.slice(0, 12) }}</code>
          </p>

          @if (evidence.hasValue()) {
            <app-evidence-view [evidence]="evidence.value()" />
          } @else {
            <h2>Behind the numbers</h2>
            <app-load-state [error]="evidence.error()" />
          }
        }
      } @else {
        <p>This run has no such step.</p>
      }
    } @else {
      <app-load-state [error]="details.error()" />
    }
  `,
})
export class StepPage {
  private readonly api = inject(Api);
  readonly id = input.required<string>();
  readonly step = input.required<string>();
  protected readonly details = rxResource({ params: () => this.id(), stream: ({ params }) => this.api.run(params) });
  protected readonly found = computed(() =>
    this.details.hasValue() ? this.details.value().steps.find((it) => it.plan.id === this.step()) : undefined,
  );
  protected readonly chosen = linkedSignal(() => this.found()?.decisions.at(-1)?.attempt);
  protected readonly attempt = computed(() => this.found()?.decisions.find((it) => it.attempt === this.chosen()));
  protected readonly facts = computed(() => describeFacts(this.attempt()?.facts ?? {}));
  protected readonly evidence = rxResource({
    params: () => {
      const attempt = this.attempt()?.attempt;
      return attempt === undefined ? undefined : { id: this.id(), step: this.step(), attempt };
    },
    stream: ({ params }) => this.api.evidence(params.id, params.step, params.attempt),
  });
  protected readonly status = statusLabel;
  protected readonly outcome = outcomeLabel;

  /** Says what a rule compared. */
  protected numbers(finding: Finding): string {
    return finding.measured
      ? `Measured ${finding.actual}, the limit is ${finding.limit}.`
      : 'Nobody could measure this.';
  }
}
