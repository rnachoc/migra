/**
 * The plan of a run as a drawing.
 *
 * @author Ignacio Rodriguez Caro
 */
import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { RouterLink } from '@angular/router';

import { RunStep } from '../core/model';
import { NODE_HEIGHT, NODE_WIDTH, layoutPlan } from '../core/plan-layout';
import { statusLabel } from '../core/words';

/** Draws the steps as links and their dependencies as lines. The table of the page has the same facts as text. */
@Component({
  selector: 'app-plan-graph',
  imports: [RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="graph" tabindex="0" role="group" aria-label="Plan">
      <div class="canvas" [style.width.px]="layout().width" [style.height.px]="layout().height">
        <svg [attr.width]="layout().width" [attr.height]="layout().height" aria-hidden="true">
          @for (edge of layout().edges; track edge.id) {
            <path [attr.d]="edge.path" />
          }
        </svg>
        @for (node of layout().nodes; track node.step.plan.id) {
          <a
            class="node"
            [routerLink]="['/runs', runId(), 'steps', node.step.plan.id]"
            [attr.data-tone]="label(node.step).tone"
            [style.left.px]="node.x"
            [style.top.px]="node.y"
            [style.width.px]="width"
            [style.height.px]="height"
          >
            <strong>{{ node.step.plan.id }}</strong>
            <span>{{ label(node.step).text }}</span>
          </a>
        }
      </div>
    </div>
  `,
})
export class PlanGraph {
  readonly runId = input.required<string>();
  readonly steps = input.required<readonly RunStep[]>();
  protected readonly layout = computed(() => layoutPlan(this.steps()));
  protected readonly width = NODE_WIDTH;
  protected readonly height = NODE_HEIGHT;

  /** Returns the words for the status of a step. */
  protected label(step: RunStep) {
    return statusLabel(step.status);
  }
}
