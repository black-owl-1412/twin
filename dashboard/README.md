# Twin dashboard

Angular 22 (standalone components, signals, zoneless). Two pages: the runs list and a run's detail, where a
reviewer approves a change as the new baseline. Design notes: `docs/architecture.md` §8.

```bash
npm ci
npx ng serve            # http://localhost:4200, /api proxied to twin serve on :8090 (proxy.conf.json)
npx ng test --watch=false
npx ng build            # dist/dashboard/browser, served by: twin serve --dashboard dist/dashboard/browser
```

Start the API first, from the repository root: `java -jar twin/target/twin.jar serve` (reads `results/runs/`,
writes `twin-approvals.json`). It listens on 127.0.0.1 by default; on WSL, add `--host 0.0.0.0` so the Windows
browser can reach it. `docker compose up --build` runs everything instead.
