# Report-baseline checks

Baseline: `6344160f8336db56978442a62757fda6e1559fb9`

Run date: 2026-12-22

Environment: Java 21, Node 26.15.0, Docker 29.10.2, PostgreSQL 17.12. The project and CI prescribe Node 24; the host used Node 26 for these local checks.

## Results

| Command or operation | Observed result |
| --- | --- |
| `cd backend && ./mvnw clean verify` | BUILD SUCCESS; 164 unit/MVC and 121 PostgreSQL integration tests, no failures/errors/skips. |
| `cd frontend && npm test` | 14 files and 128 tests passed. |
| `cd frontend && npm run build` | TypeScript and Vite completed. Existing warning: one minified chunk exceeds 500 kB. |
| Isolated Compose build/start with `--profile app up -d --build --wait` | Database, backend and frontend reached healthy status. |
| Existing seven Playwright tests against that stack | 7 passed, 0 skipped, 16.1 seconds. |
| Backend/frontend restart and persistent data comparison | Area responses, current map metadata and uploaded map image SHA-256 unchanged. |
| Current `/api/v1/openapi` | HTTP 200; 43 paths. Saved as `openapi.json`. |
| `plantuml -tsvg -charset UTF-8 'docs/report/diagrams/*.puml'` | Five diagrams generated and their SVG XML parsed. |

`checks.json` records suite names, totals, frontend outcomes and browser outcomes. Backend totals were collected only after `clean verify`; old Surefire XML files from removed test classes were not counted.

## Isolation and browser execution

The report run used its own Compose project, `fixhere-report-6344160`, database/upload volumes, frontend port 28080 and database port 25432. Random credentials were kept in a temporary mode-0600 environment file, not in the repository. AI credentials were blank. No external model requests were made. Existing installations were not changed. The report's Compose project was stopped after verification; its volumes were retained.

The maintenance browser test normally writes screenshots into `docs/ai4se/evidence/`. To preserve the existing files, the five E2E source files were copied to a temporary test directory and only their screenshot output prefix was redirected there. The temporary Playwright configuration used one worker, the isolated base URL and the same installed Playwright dependency. No request, assertion, test selection or business logic was changed. Explicit bootstrap credentials enabled all real-integration cases.

Tests executed:

1. `admin.spec.ts`: real administrative controls.
2. `home.spec.ts`: home and mobile navigation.
3. `identity-reporting.spec.ts`: real identity and reporting access.
4. `maintenance.spec.ts`: real multi-round A/B/C workflow with images.
5. `reporting.spec.ts`: assistant/reporting and photo interaction using controlled responses.

The temporary HTML/API requests used the installed frontend Playwright package and its local Chromium. Swagger was captured from the current service; no API operation was executed from its interactive panel.

## Persistence check

Before restart, the check signed in, read `/api/v1/areas` and `/api/v1/map`, then downloaded the current map image. After restarting backend/frontend and waiting for readiness, it signed in again and compared the two JSON responses and image SHA-256. All three comparisons passed. `persistence.json` stores the result without account or directory data.

## Repeating the application checks

Use a separate Compose project and unused loopback ports. Set fresh database and bootstrap credentials in a non-committed environment file, and leave AI settings blank unless separately authorized. Then:

```sh
(cd backend && ./mvnw clean verify)
(cd frontend && npm test && npm run build)
docker compose --env-file <isolated-env-file> -p <isolated-project> \
  --profile app up -d --build --wait
```

Export the isolated bootstrap username/password before running `PLAYWRIGHT_BASE_URL=http://127.0.0.1:<port> npm run test:e2e` under `frontend/`. Redirect the maintenance test's screenshot destination if the existing evidence images must remain unchanged. Do not point these tests at an existing application database.

The checks establish automated behavior on the named baseline. Human acceptance of the complete project is not recorded by this run.

## Document checks

The final PDF has 24 pages. All 24 page headings match the source; all 18 image references load, and content stays within its assigned page bounds. Five SVGs parse successfully and six saved commit exports match `git show` byte for byte. Markdown link targets exist, and the PDF contains no machine-specific file URLs. `document-checks.json` stores the checks and Markdown/PDF hashes. Page previews were inspected for screenshot readability, diagram labels and pagination.
