/**
 * What a page shows while it has no data.
 *
 * @author Ignacio Rodriguez Caro
 */
import { HttpErrorResponse } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

/** Says that something is loading, or why it could not be loaded. */
@Component({
  selector: 'app-load-state',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (error()) {
      <p class="problem" role="alert">{{ message() }}</p>
    } @else {
      <p role="status">Loading</p>
    }
  `,
})
export class LoadState {
  readonly error = input<unknown>();
  /** What a person can do with the error. The text of the server is not shown. */
  protected readonly message = computed(() => {
    // A resource wraps what the request threw.
    const error = this.error();
    const cause = error instanceof Error && error.cause ? error.cause : error;
    const status = cause instanceof HttpErrorResponse ? cause.status : 0;
    if (status === 403) {
      return 'Your key has no right to see this.';
    }
    return status === 404 ? 'There is nothing here.' : 'Core did not answer. Try again in a moment.';
  });
}
