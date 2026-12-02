import { Component, computed, effect, inject, input, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { forkJoin } from 'rxjs';
import { Group, RunView, RunsApi, labelText } from './runs-api';

/** One change: the groups of one cluster, labelled together by one model call. */
interface Change {
  cluster: string;
  label: string;
  reason: string;
  confidence: number | null;
  groups: Group[];
}

@Component({
  selector: 'app-run-detail',
  imports: [RouterLink],
  template: `
    <p><a routerLink="/">← All runs</a></p>
    @if (error()) {
      <p class="error">{{ error() }}</p>
    }
    @if (run(); as view) {
      <h1>{{ view.id }}</h1>
      <p class="meta">
        <span [class]="'label label-' + view.report.verdict">{{
          labelText(view.report.verdict)
        }}</span>
        {{ view.report.files }} files · {{ view.report.differences }} differences · labels by
        <code>{{ view.report.model }}</code> · replay {{ view.report.replaySeconds }} s · labels
        {{ view.report.explainSeconds }} s
      </p>
      <p class="meta">
        last release <code>{{ view.report.baseline }}</code> · merge request
        <code>{{ view.report.candidate }}</code>
      </p>
      <p class="intro">
        Each change below is one behaviour that differs between the two versions, shown as the
        fields of the payment status report that changed. The label and the reason come from the
        model, which read the ticket and the code change; the tables show real examples, with the
        payment that produced them.
      </p>

      @for (change of changes(); track change.cluster; let i = $index) {
        <section class="change">
          <header>
            <h2>Change {{ i + 1 }}</h2>
            <span [class]="'label label-' + shownLabel(change)">{{
              labelText(shownLabel(change))
            }}</span>
            @if (change.confidence !== null) {
              <span class="muted">model confidence {{ change.confidence }}</span>
            }
          </header>
          <p class="reason"><span class="muted">Why:</span> {{ change.reason }}</p>

          @for (group of change.groups; track group.id) {
            <div class="field">
              <h3>
                <code>{{ group.pathPattern }}</code>
              </h3>
              <p class="muted">
                {{ group.kind.toLowerCase() }}: {{ group.valuePattern }} · {{ group.count }} times
                in {{ group.files }} files
              </p>
              <table class="samples">
                <thead>
                  <tr>
                    <th>File</th>
                    <th>Last release</th>
                    <th>Merge request</th>
                    <th>Payment that produced it</th>
                  </tr>
                </thead>
                <tbody>
                  @for (sample of group.samples; track $index) {
                    <tr>
                      <td>{{ sample.file }}</td>
                      <td class="before">{{ sample.before ?? '(none)' }}</td>
                      <td class="after">{{ sample.after ?? '(none)' }}</td>
                      <td class="input">{{ contextText(sample.context) }}</td>
                    </tr>
                  }
                </tbody>
              </table>
            </div>
          }

          <footer>
            @if (shownLabel(change) === 'approved') {
              <span class="muted">Approved: the next runs skip the model for this change.</span>
            } @else {
              <input
                #note
                placeholder="Why is this the new expected behaviour? (optional)"
                maxlength="200"
              />
              <button type="button" (click)="approve(change, note.value)" [disabled]="busy()">
                Approve as the new baseline
              </button>
            }
          </footer>
        </section>
      } @empty {
        <p>No differences: both versions produced the same status reports.</p>
      }
    }
  `,
})
export class RunDetail {
  /** From the route, runs/:id (component input binding). */
  readonly id = input.required<string>();

  private readonly api = inject(RunsApi);
  protected readonly run = signal<RunView | null>(null);
  protected readonly approved = signal<ReadonlySet<string>>(new Set());
  protected readonly busy = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly labelText = labelText;

  protected readonly changes = computed<Change[]>(() => {
    const byCluster = new Map<string, Group[]>();
    for (const group of this.run()?.report.groups ?? []) {
      byCluster.set(group.cluster, [...(byCluster.get(group.cluster) ?? []), group]);
    }
    return [...byCluster.entries()].map(([cluster, groups]) => ({
      cluster,
      label: groups[0].label,
      reason: groups[0].reason,
      confidence: groups[0].confidence,
      groups,
    }));
  });

  constructor() {
    effect(() => {
      const id = this.id();
      this.api.get(id).subscribe({
        next: (run) => {
          this.run.set(run);
          this.approved.set(new Set(run.approved));
        },
        error: () => this.error.set(`Could not load run ${id}.`),
      });
    });
  }

  /** "approved" once every group of the change is in twin-approvals.json, otherwise the model's label. */
  protected shownLabel(change: Change): string {
    return change.groups.every((g) => this.approved().has(g.id) || g.label === 'approved')
      ? 'approved'
      : change.label;
  }

  protected approve(change: Change, note: string): void {
    this.busy.set(true);
    forkJoin(change.groups.map((g) => this.api.approve(this.id(), g.id, note))).subscribe({
      next: (answers) => {
        this.approved.set(new Set(answers[answers.length - 1].approved));
        this.busy.set(false);
      },
      error: () => {
        this.error.set('Could not save the approval.');
        this.busy.set(false);
      },
    });
  }

  protected contextText(context: Record<string, string>): string {
    return Object.entries(context)
      .map(([key, value]) => `${key}=${value}`)
      .join(', ');
  }
}
