/**
 * The requests to core.
 *
 * @author Ignacio Rodriguez Caro
 */
import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

import { AuditEntry, Evidence, Run, RunDetails, Settings } from './model';

const RUNS = '/api/v1/runs';

/** Reads from core. The console has no way to change a run. */
@Injectable({ providedIn: 'root' })
export class Api {
  private readonly http = inject(HttpClient);

  /** Returns the newest runs. */
  runs(): Observable<Run[]> {
    return this.http.get<Run[]>(RUNS);
  }

  /** Returns a run with its steps. */
  run(id: string): Observable<RunDetails> {
    return this.http.get<RunDetails>(`${RUNS}/${encodeURIComponent(id)}`);
  }

  /** Returns what is behind the numbers of an attempt. */
  evidence(id: string, step: string, attempt: number): Observable<Evidence> {
    const path = [id, 'steps', step, 'attempts', String(attempt), 'evidence'].map(encodeURIComponent).join('/');
    return this.http.get<Evidence>(`${RUNS}/${path}`);
  }

  /** Returns the audit log of a run. */
  audit(id: string): Observable<AuditEntry[]> {
    return this.http.get<AuditEntry[]>(`${RUNS}/${encodeURIComponent(id)}/audit`);
  }

  /** Returns the settings of this installation. */
  settings(): Observable<Settings> {
    return this.http.get<Settings>('/api/v1/settings');
  }
}
