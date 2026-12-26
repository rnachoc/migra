/** Tests of the evidence of an attempt. Author: Ignacio Rodriguez Caro */
import { TestBed } from '@angular/core/testing';

import { Evidence } from '../core/model';
import { someEvidence } from '../core/testing';
import { EvidenceView } from './evidence-view';

/** Draws some evidence. */
async function draw(evidence: Evidence): Promise<HTMLElement> {
  const fixture = TestBed.createComponent(EvidenceView);
  fixture.componentRef.setInput('evidence', evidence);
  await fixture.whenStable();
  return fixture.nativeElement as HTMLElement;
}

describe('EvidenceView', () => {
  it('shows both sides of an answer that changed', async () => {
    const page = await draw(
      someEvidence({
        answers: [{ request: 'GET /products', differences: [{ where: '/name', before: '""', after: null }] }],
      }),
    );

    expect(page.querySelector('.before')?.textContent).toContain('""');
    expect(page.querySelector('.after')?.textContent).toContain('(nothing)');
  });

  it('writes text of the application as text', async () => {
    const page = await draw(
      someEvidence({ diagnosis: ['<img src=x onerror=alert(1)>'], agent: [{ time: 1, event: 'RULE' }] }),
    );

    expect(page.querySelector('img')).toBeNull();
    expect(page.querySelector('.diagnosis')?.textContent).toContain('<img src=x');
  });

  it('says so when there is nothing', async () => {
    const page = await draw(someEvidence());

    expect(page.textContent).toContain('None that Migra knows of.');
    expect(page.textContent).toContain('No agent worked in this attempt.');
  });
});
