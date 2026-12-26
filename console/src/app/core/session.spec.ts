/** Tests of the key. Author: Ignacio Rodriguez Caro */
import { HttpClient, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';

import { Session, sendKey } from './session';

describe('sendKey', () => {
  let http: HttpClient;
  let server: HttpTestingController;
  let session: Session;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([{ path: 'key', children: [] }]),
        provideHttpClient(withInterceptors([sendKey])),
        provideHttpClientTesting(),
      ],
    });
    http = TestBed.inject(HttpClient);
    server = TestBed.inject(HttpTestingController);
    session = TestBed.inject(Session);
    session.start('  the-key ');
  });

  it('sends the key to core', () => {
    http.get('/api/v1/runs').subscribe();

    expect(server.expectOne('/api/v1/runs').request.headers.get('X-Api-Key')).toBe('the-key');
  });

  it('sends it to nobody else', () => {
    http.get('https://example.org/api/v1/runs').subscribe();

    expect(server.expectOne('https://example.org/api/v1/runs').request.headers.has('X-Api-Key')).toBe(false);
  });

  it('forgets a key that core does not know', async () => {
    http.get('/api/v1/runs').subscribe({ error: () => undefined });
    server.expectOne('/api/v1/runs').flush('', { status: 401, statusText: 'Unauthorized' });
    await TestBed.tick();

    expect(session.active()).toBe(false);
    expect(session.refused()).toBe(true);
    await vi.waitFor(() => expect(TestBed.inject(Router).url).toBe('/key'));
  });

  it('keeps the key when core has another problem', () => {
    http.get('/api/v1/runs').subscribe({ error: () => undefined });
    server.expectOne('/api/v1/runs').flush('', { status: 503, statusText: 'Unavailable' });

    expect(session.active()).toBe(true);
  });
});
