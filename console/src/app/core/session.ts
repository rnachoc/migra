/**
 * The API key of the person who uses the console.
 *
 * @author Ignacio Rodriguez Caro
 */
import { HttpErrorResponse, HttpInterceptorFn } from '@angular/common/http';
import { Injectable, computed, inject, signal } from '@angular/core';
import { CanActivateChildFn, Router } from '@angular/router';
import { catchError, throwError } from 'rxjs';

/** Keeps the key in the memory of the page and nowhere else, so it is gone after a reload. */
@Injectable({ providedIn: 'root' })
export class Session {
  private readonly secret = signal('');
  /** Tells that the page plays a recording, which needs no key. */
  readonly recorded = signal(false);
  /** Tells if somebody entered a key. */
  readonly active = computed(() => this.recorded() || this.secret() !== '');
  /** Tells that core refused the last key. */
  readonly refused = signal(false);

  /** Returns the key, or an empty text. */
  key(): string {
    return this.secret();
  }

  /** Uses a key from now on. */
  start(key: string): void {
    this.refused.set(false);
    this.secret.set(key.trim());
  }

  /** Lets everybody in, because there is no core behind the page. */
  startWithoutKey(): void {
    this.recorded.set(true);
  }

  /** Forgets the key. */
  end(refused = false): void {
    this.secret.set('');
    this.refused.set(refused);
  }
}

/** Adds the key to the requests to core, and only to those. If core does not know the key, asks for another one. */
export const sendKey: HttpInterceptorFn = (request, next) => {
  const session = inject(Session);
  const router = inject(Router);
  if (!request.url.startsWith('/api/')) {
    return next(request);
  }
  return next(request.clone({ setHeaders: { 'X-Api-Key': session.key() } })).pipe(
    catchError((error: HttpErrorResponse) => {
      if (error.status === 401) {
        session.end(true);
        void router.navigate(['/key']);
      }
      return throwError(() => error);
    }),
  );
};

/** Sends somebody without a key to the page that asks for one. */
export const needsKey: CanActivateChildFn = () => inject(Session).active() || inject(Router).createUrlTree(['/key']);
