/**
 * The pages. Everything but the first one needs a key.
 *
 * @author Ignacio Rodriguez Caro
 */
import { Routes } from '@angular/router';

import { needsKey } from './core/session';

export const routes: Routes = [
  { path: 'key', title: 'Migra: key', loadComponent: () => import('./pages/key-page').then((m) => m.KeyPage) },
  {
    path: '',
    canActivateChild: [needsKey],
    children: [
      { path: '', pathMatch: 'full', redirectTo: 'runs' },
      { path: 'runs', title: 'Migra: runs', loadComponent: () => import('./pages/runs-page').then((m) => m.RunsPage) },
      { path: 'runs/:id', title: 'Migra: run', loadComponent: () => import('./pages/run-page').then((m) => m.RunPage) },
      {
        path: 'runs/:id/steps/:step',
        title: 'Migra: step',
        loadComponent: () => import('./pages/step-page').then((m) => m.StepPage),
      },
      {
        path: 'queue',
        title: 'Migra: waits for you',
        loadComponent: () => import('./pages/queue-page').then((m) => m.QueuePage),
      },
    ],
  },
  { path: '**', redirectTo: 'runs' },
];
