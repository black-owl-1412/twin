import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';

/** The shapes twin serve returns (see twin/src/main/java/dev/twin/serve/RunServer.java). */

export interface Sample {
  file: string;
  path: string;
  before: string | null;
  after: string | null;
  context: Record<string, string>;
}

export interface Group {
  id: string;
  /** Groups with the same cluster are one change, labelled by one model call. */
  cluster: string;
  pathPattern: string;
  kind: 'ADDED' | 'REMOVED' | 'CHANGED';
  valuePattern: string;
  count: number;
  files: number;
  samples: Sample[];
  label: string;
  reason: string;
  confidence: number | null;
}

export interface Report {
  runId: string;
  baseline: string;
  candidate: string;
  model: string;
  files: number;
  differences: number;
  verdict: string;
  replaySeconds: number;
  explainSeconds: number;
  groups: Group[];
}

export interface RunSummary {
  id: string;
  runId: string;
  baseline: string;
  candidate: string;
  model: string;
  files: number;
  differences: number;
  groups: number;
  verdict: string;
  labels: Record<string, number>;
}

export interface RunView {
  id: string;
  report: Report;
  approved: string[];
}

@Injectable({ providedIn: 'root' })
export class RunsApi {
  private readonly http = inject(HttpClient);

  list() {
    return this.http.get<RunSummary[]>('/api/runs');
  }

  get(id: string) {
    return this.http.get<RunView>(`/api/runs/${encodeURIComponent(id)}`);
  }

  approve(id: string, groupId: string, note: string) {
    return this.http.post<{ approved: string[] }>(
      `/api/runs/${encodeURIComponent(id)}/groups/${encodeURIComponent(groupId)}/approve`,
      { note },
    );
  }
}

/** How a label is shown; the CSS class is "label label-<label>". */
export function labelText(label: string): string {
  switch (label) {
    case 'intended_change':
      return 'intended change';
    case 'probable_regression':
      return 'probable regression';
    case 'unexplained':
      return 'unexplained (counts as regression)';
    case 'approved':
      return 'approved';
    case 'pass':
      return 'pass';
    default:
      return label;
  }
}
