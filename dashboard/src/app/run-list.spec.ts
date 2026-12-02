import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { RunList } from './run-list';
import { RunSummary } from './runs-api';

const RUNS: RunSummary[] = [
  {
    id: 'mr-7~report',
    runId: 'run-20261202-100000',
    baseline: 'payment-service:release',
    candidate: 'payment-service:mr-7',
    model: 'llama3.2:3b',
    files: 1000,
    differences: 65,
    groups: 4,
    verdict: 'probable_regression',
    labels: { probable_regression: 4 },
  },
  {
    id: 'mr-8~report',
    runId: 'run-20261202-090000',
    baseline: 'payment-service:release',
    candidate: 'payment-service:mr-8',
    model: 'none',
    files: 1000,
    differences: 0,
    groups: 0,
    verdict: 'pass',
    labels: {},
  },
];

describe('RunList', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [RunList],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('lists the runs from GET /api/runs, each linking to its detail page', async () => {
    const fixture = TestBed.createComponent(RunList);
    http.expectOne('/api/runs').flush(RUNS);
    await fixture.whenStable();

    const rows = (fixture.nativeElement as HTMLElement).querySelectorAll('tbody tr');
    expect(rows.length).toBe(2);
    expect(rows[0].textContent).toContain('4 × probable regression');
    expect(rows[0].querySelector('a')?.getAttribute('href')).toBe('/runs/mr-7~report');
    expect(rows[1].textContent).toContain('pass');
  });

  it('says what to do when twin serve is not reachable', async () => {
    const fixture = TestBed.createComponent(RunList);
    http.expectOne('/api/runs').error(new ProgressEvent('error'));
    await fixture.whenStable();

    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Is twin serve running?');
  });
});
