/**
 * The frame around every page.
 *
 * @author Ignacio Rodriguez Caro
 */
import { ChangeDetectionStrategy, Component, inject } from '@angular/core';
import { Router, RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';

import { Session } from './core/session';

/** Header with the menu, and the page below it. */
@Component({
  selector: 'app-root',
  imports: [RouterLink, RouterLinkActive, RouterOutlet],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <header class="top">
      <a class="brand" routerLink="/runs">Migra</a>
      @if (session.active()) {
        <nav aria-label="Main">
          <a routerLink="/runs" routerLinkActive="here" ariaCurrentWhenActive="page">Runs</a>
          <a routerLink="/queue" routerLinkActive="here" ariaCurrentWhenActive="page">Waits for you</a>
        </nav>
        @if (!session.recorded()) {
          <button type="button" class="quiet" (click)="leave()">Forget the key</button>
        }
      }
    </header>
    <main><router-outlet /></main>
  `,
})
export class App {
  protected readonly session = inject(Session);
  private readonly router = inject(Router);

  /** Forgets the key and goes to the first page. */
  protected leave(): void {
    this.session.end();
    void this.router.navigate(['/key']);
  }
}
