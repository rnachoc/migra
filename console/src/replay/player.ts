/**
 * Plays a recorded run in the place of core.
 *
 * @author Ignacio Rodriguez Caro
 */
import { HttpErrorResponse, HttpInterceptorFn, HttpResponse } from '@angular/common/http';
import { Injectable, InjectionToken, computed, inject, signal } from '@angular/core';
import { of, throwError } from 'rxjs';

import { Recording, answerAt, momentsOf } from './story';

/** The recorded run that the page plays. */
export const RECORDING = new InjectionToken<Recording>('RECORDING');

/** Knows at which moment of the run the page is. */
@Injectable({ providedIn: 'root' })
export class Player {
  readonly recording = inject(RECORDING);
  readonly moments = momentsOf(this.recording);
  readonly position = signal(0);
  readonly moment = computed(() => this.moments[this.position()]);

  /** Goes to a moment. Before the first and after the last one there is nothing. */
  go(position: number): void {
    this.position.set(Math.min(Math.max(position, 0), this.moments.length - 1));
  }
}

/** Answers every request from the recording. Nothing leaves the page. */
export const play: HttpInterceptorFn = (request) => {
  const player = inject(Player);
  const body = answerAt(player.recording, player.moment(), decodeURIComponent(request.url));
  return body === undefined
    ? throwError(() => new HttpErrorResponse({ status: 404, url: request.url }))
    : of(new HttpResponse({ status: 200, body }));
};
