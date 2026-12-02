import { Routes } from '@angular/router';
import { RunDetail } from './run-detail';
import { RunList } from './run-list';

export const routes: Routes = [
  { path: '', component: RunList, title: 'Twin runs' },
  { path: 'runs/:id', component: RunDetail, title: 'Twin run' },
  { path: '**', redirectTo: '' },
];
