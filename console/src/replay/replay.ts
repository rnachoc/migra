/**
 * The console with a recorded run and the buttons that walk through it.
 *
 * @author Ignacio Rodriguez Caro
 */
import { ChangeDetectionStrategy, Component, inject } from '@angular/core';
import { RouterLink } from '@angular/router';

import { App } from '../app/app';
import { Player } from './player';

/** A bar with the moments of the run, and the console below it as it was at that moment. */
@Component({
  selector: 'app-replay',
  imports: [App, RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <section class="replay" aria-label="Recorded run">
      <p>
        This is a recording of a real run on a generated application, without a model (keyless mode). Nothing runs here.
      </p>
      <div class="moments">
        <button type="button" [disabled]="player.position() === 0" (click)="player.go(player.position() - 1)">
          Back
        </button>
        <button type="button" [disabled]="atTheEnd()" (click)="player.go(player.position() + 1)">Next</button>
        <input
          type="range"
          aria-label="Moment of the run"
          min="0"
          [max]="player.moments.length - 1"
          [value]="player.position()"
          [attr.aria-valuetext]="player.moment().title"
          (input)="slide($event)"
        />
        <p role="status">
          {{ player.position() + 1 }} of {{ player.moments.length }}: {{ player.moment().title }}
          @if (player.moment().step; as step) {
            <a [routerLink]="['/runs', player.moment().details.run.id, 'steps', step]">Open the step</a>
          }
        </p>
      </div>
    </section>
    <!-- Another moment is another console, so every page asks again. -->
    @for (position of [player.position()]; track position) {
      <app-root />
    }
  `,
})
export class Replay {
  protected readonly player = inject(Player);

  /** Says if there is no later moment. */
  protected atTheEnd(): boolean {
    return this.player.position() === this.player.moments.length - 1;
  }

  /** Goes to the moment of the slider. */
  protected slide(event: Event): void {
    this.player.go(Number((event.target as HTMLInputElement).value));
  }
}
