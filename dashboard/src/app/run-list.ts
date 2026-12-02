import { Component, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { RunSummary, RunsApi, labelText } from './runs-api';

@Component({
  selector: 'app-run-list',
  imports: [RouterLink],
  template: `
    <h1>Runs</h1>
    @if (error()) {
      <p class="error">{{ error() }}</p>
    } @else if (runs() === null) {
      <p>Loading…</p>
    } @else if (runs()!.length === 0) {
      <p>No runs yet. Run <code>twin run</code> or <code>benchmark/run.sh</code> first.</p>
    } @else {
      <table class="runs">
        <thead>
          <tr>
            <th>Run</th>
            <th>Model</th>
            <th class="num">Files</th>
            <th class="num">Differences</th>
            <th>Labels</th>
            <th>Verdict</th>
          </tr>
        </thead>
        <tbody>
          @for (run of runs(); track run.id) {
            <tr>
              <td>
                <a [routerLink]="['/runs', run.id]">{{ run.id }}</a>
                <div class="muted">{{ run.runId }}</div>
              </td>
              <td>{{ run.model }}</td>
              <td class="num">{{ run.files }}</td>
              <td class="num">{{ run.differences }}</td>
              <td>
                @for (entry of labelCounts(run); track entry[0]) {
                  <span [class]="'label label-' + entry[0]"
                    >{{ entry[1] }} × {{ labelText(entry[0]) }}</span
                  >
                }
              </td>
              <td>
                <span [class]="'label label-' + run.verdict">{{ labelText(run.verdict) }}</span>
              </td>
            </tr>
          }
        </tbody>
      </table>
    }
  `,
})
export class RunList {
  private readonly api = inject(RunsApi);
  protected readonly runs = signal<RunSummary[] | null>(null);
  protected readonly error = signal<string | null>(null);
  protected readonly labelText = labelText;

  constructor() {
    this.api.list().subscribe({
      next: (runs) => this.runs.set(runs),
      error: () => this.error.set('Could not load the runs. Is twin serve running?'),
    });
  }

  protected labelCounts(run: RunSummary): [string, number][] {
    return Object.entries(run.labels);
  }
}
