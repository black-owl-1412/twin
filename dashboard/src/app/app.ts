import { Component } from '@angular/core';
import { RouterLink, RouterOutlet } from '@angular/router';

@Component({
  selector: 'app-root',
  imports: [RouterOutlet, RouterLink],
  template: `
    <header class="top">
      <a routerLink="/" class="brand">Twin</a>
      <span class="muted">payment-service regression check: last release vs merge request</span>
    </header>
    <main>
      <router-outlet />
    </main>
  `,
})
export class App {}
