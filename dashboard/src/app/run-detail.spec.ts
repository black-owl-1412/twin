import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { RunDetail } from './run-detail';
import { Group, RunView } from './runs-api';

function group(
  id: string,
  cluster: string,
  pathPattern: string,
  before: string,
  after: string | null,
): Group {
  return {
    id,
    cluster,
    pathPattern,
    kind: after === null ? 'REMOVED' : 'CHANGED',
    valuePattern: `${before} → ${after ?? '(none)'}`,
    count: 13,
    files: 13,
    samples: [
      {
        file: '0042.xml',
        path: pathPattern.replaceAll('*', '1'),
        before,
        after,
        context: { amount: '750000.00', currency: 'EUR' },
      },
    ],
    label: 'probable_regression',
    reason: 'The ticket asks for no behaviour change, but the status reports changed.',
    confidence: 0.8,
  };
}

// Two groups of one change (same cluster) and a second change.
const RUN: RunView = {
  id: 'mr-7~report',
  approved: [],
  report: {
    runId: 'run-1',
    baseline: 'payment-service:release',
    candidate: 'payment-service:mr-7',
    model: 'llama3.2:3b',
    files: 1000,
    differences: 39,
    verdict: 'probable_regression',
    replaySeconds: 35.2,
    explainSeconds: 12.4,
    groups: [
      group('aaa', 'aaa', 'OrgnlPmtInfAndSts[*]/TxInfAndSts[*]/TxSts', 'ACCP', 'RJCT'),
      group('bbb', 'aaa', 'OrgnlPmtInfAndSts[*]/TxInfAndSts[*]/ChrgsInf/Amt', '0.00', null),
      {
        ...group('ccc', 'ccc', 'OrgnlGrpInfAndSts/GrpSts', 'ACCP', 'PART'),
        label: 'intended_change',
      },
    ],
  },
};

describe('RunDetail', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [RunDetail],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  async function open() {
    const fixture = TestBed.createComponent(RunDetail);
    fixture.componentRef.setInput('id', 'mr-7~report');
    await fixture.whenStable();
    http.expectOne('/api/runs/mr-7~report').flush(RUN);
    await fixture.whenStable();
    return { fixture, page: fixture.nativeElement as HTMLElement };
  }

  it('shows each change with its label, confidence, reason and the samples side by side', async () => {
    const { page } = await open();

    const changes = page.querySelectorAll('section.change');
    expect(changes.length).toBe(2);
    expect(changes[0].querySelectorAll('.field').length).toBe(2); // one change, two fields
    expect(changes[0].querySelector('header')?.textContent).toContain('probable regression');
    expect(changes[0].querySelector('header')?.textContent).toContain('model confidence 0.8');
    expect(changes[0].querySelector('.reason')?.textContent).toContain('no behaviour change');

    const cells = changes[0].querySelectorAll('.samples tbody tr')[0].querySelectorAll('td');
    expect([...cells].map((c) => c.textContent?.trim())).toEqual([
      '0042.xml',
      'ACCP',
      'RJCT',
      'amount=750000.00, currency=EUR',
    ]);
    for (const field of changes[0].querySelectorAll('.field')) {
      expect(field.querySelectorAll('.samples tbody tr').length).toBe(1); // one sample per field here
    }
    expect(changes[1].querySelector('header')?.textContent).toContain('intended change');
  });

  it('approves every field of a change through the approve endpoint, with the note', async () => {
    const { fixture, page } = await open();
    const first = page.querySelectorAll('section.change')[0];
    const note = first.querySelector('input') as HTMLInputElement;
    note.value = 'Limit change agreed with compliance';

    (first.querySelector('button') as HTMLButtonElement).click();
    await fixture.whenStable();

    const posts = http.match((r) => r.method === 'POST');
    expect(posts.map((r) => r.request.url)).toEqual([
      '/api/runs/mr-7~report/groups/aaa/approve',
      '/api/runs/mr-7~report/groups/bbb/approve',
    ]);
    expect(posts[0].request.body).toEqual({ note: 'Limit change agreed with compliance' });
    posts[0].flush({ approved: ['aaa'] });
    posts[1].flush({ approved: ['aaa', 'bbb'] });
    await fixture.whenStable();

    expect(first.querySelector('header')?.textContent).toContain('approved');
    expect(first.querySelector('button')).toBeNull();
  });

  it('escapes what the model wrote: its reason is text, never HTML', async () => {
    const fixture = TestBed.createComponent(RunDetail);
    fixture.componentRef.setInput('id', 'mr-7~report');
    await fixture.whenStable();
    const run = structuredClone(RUN);
    run.report.groups[0].reason = '<img src=x onerror="alert(1)">';
    http.expectOne('/api/runs/mr-7~report').flush(run);
    await fixture.whenStable();

    const reason = (fixture.nativeElement as HTMLElement).querySelector('.reason')!;
    expect(reason.querySelector('img')).toBeNull();
    expect(reason.textContent).toContain('<img src=x');
  });
});
