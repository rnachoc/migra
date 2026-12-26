/**
 * The page that asks for an API key.
 *
 * @author Ignacio Rodriguez Caro
 */
import { ChangeDetectionStrategy, Component, ElementRef, inject, viewChild } from '@angular/core';
import { Router } from '@angular/router';

import { Session } from '../core/session';

/** A form with one field. The next request tells if the key is good. */
@Component({
  selector: 'app-key-page',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <h1>Your key</h1>
    <p>
      The console reads from core with your API key. <code>scripts/new-api-key.sh</code> makes one. The key stays in the
      memory of this page, so you need it again after a reload.
    </p>
    @if (session.refused()) {
      <p class="problem" role="alert">Core does not know this key.</p>
    }
    <form class="key" (submit)="enter($event)">
      <label for="key">API key</label>
      <input #field id="key" type="password" autocomplete="off" required />
      <button type="submit">Continue</button>
    </form>
  `,
})
export class KeyPage {
  protected readonly session = inject(Session);
  private readonly router = inject(Router);
  private readonly field = viewChild.required<ElementRef<HTMLInputElement>>('field');

  /** Keeps the key and goes to the runs. */
  protected enter(event: Event): void {
    event.preventDefault();
    const key = this.field().nativeElement.value;
    if (key.trim()) {
      this.session.start(key);
      void this.router.navigate(['/runs']);
    }
  }
}
