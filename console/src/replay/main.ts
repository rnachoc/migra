/**
 * Starts the console on a recorded run, for a page without a server (make replay).
 *
 * @author Ignacio Rodriguez Caro
 */
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { inject, provideAppInitializer, provideBrowserGlobalErrorListeners } from '@angular/core';
import { bootstrapApplication } from '@angular/platform-browser';
import { Router, provideRouter, withComponentInputBinding, withHashLocation } from '@angular/router';

import { routes } from '../app/app.routes';
import { Session } from '../app/core/session';
import { Player, RECORDING, play } from './player';
import { Replay } from './replay';
import { Recording } from './story';

/** Reads the recording, and shows its run at the start. */
async function start(): Promise<void> {
  const answer = await fetch('recorded.json');
  if (!answer.ok) {
    throw new Error(`the recording is not there: ${answer.status}`);
  }
  const recording = (await answer.json()) as Recording;
  const application = await bootstrapApplication(Replay, {
    providers: [
      provideBrowserGlobalErrorListeners(),
      provideRouter(routes, withHashLocation(), withComponentInputBinding()),
      provideHttpClient(withInterceptors([play])),
      { provide: RECORDING, useValue: recording },
      provideAppInitializer(() => inject(Session).startWithoutKey()),
    ],
  });
  if (location.hash.length < 3) {
    const { run } = application.injector.get(Player).moment().details;
    await application.injector.get(Router).navigate(['/runs', run.id]);
  }
}

start().catch((error: unknown) => {
  console.error(error);
  document.body.textContent = 'The recording could not be loaded.';
});
