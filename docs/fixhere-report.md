<a id="project"></a>

# 1. Project and team information

<div class="cover-title">FixHere</div>
<div class="cover-subtitle">Campus facility reporting and coordinated maintenance</div>

FixHere connects the person who notices a campus facility fault with the people responsible for repairing and checking it. A report identifies the service area, exact location and fault. The same ticket then carries the assignment, repair evidence, acceptance decision and conversation.

The project addresses a common gap in informal reporting: a message may describe a broken light without establishing who will handle it or whether the repair worked. FixHere gives each report a visible lifecycle and keeps earlier repair attempts available when a fault needs another visit. Users can follow an existing report, and an optional AI assistant helps prepare descriptions and find potentially related tickets.

Project repository: https://github.com/l-library/fixhere

<!-- page -->

# Contents

| Section | Page |
| --- | ---: |
| [1. Project and team information](#project) | 1 |
| [2. Implemented functionalities and features](#features) | 3 |
| [3. User manual, deployment and configuration](#manual) | 5 |
| 3.1 Prepare accounts, areas and the map | 5 |
| 3.2 Submit a report, with optional AI assistance | 6 |
| 3.3 Browse, follow and communicate | 7 |
| 3.4 Assign, repair and accept | 8 |
| 3.5 Handle exceptions and reminders | 9 |
| 3.6 Deploy and configure the application | 10 |
| [4. Architecture, components and data storage](#architecture) | 11 |
| 4.1 Deployment and component boundaries | 11 |
| 4.2 Relational data model | 12 |
| 4.3 Lifecycle and historical records | 13 |
| 4.4 Repair submission transaction | 14 |
| 4.5 Concurrency and authorization | 15 |
| [5. Selected engineering highlights](#highlights) | 16 |
| 5.1 Containerization | 16 |
| 5.2 Comprehensive software testing | 17 |
| 5.3 API documentation | 18 |
| [6. Project-wide AI4SE record](#ai4se) | 19 |
| 6.1 Requirements | 19 |
| 6.2 Design and planning | 20 |
| 6.3 Implementation | 21 |
| 6.4 Testing and review | 22 |
| 6.5 Delivery | 23 |
| [7. Collaboration and other technical information](#other) | 24 |

### Reading the report

Section 2 lists the implemented features. Section 3 follows a light fault outside Room 215 in Building A, then covers alternative paths and installation. Sections 4 and 5 explain the mechanisms and their checks. Section 6 traces how the team directed AI work through five development stages.

Repository paths in the report identify source files or supporting records. The report's own figures, screenshot provenance, check results and saved commit changes are under [`docs/report/`](report/README.md). The original development exchanges remain under `docs/ai4se/`.

<!-- page -->

<a id="features"></a>

# 2. Implemented functionalities and features

## 2.1 Identity and campus configuration

Every enabled account can report a fault. Additional duties grant specific operations within configured scopes; users can hold several duties at once.

| Feature group | Implemented behavior |
| --- | --- |
| Sign-in and sessions | Username/password login, explicit logout, Session ID rotation on login, authenticated navigation and rejection of disabled accounts. Business writes use a Session-bound CSRF token. |
| Password management | Users change their own password after supplying the current one. System administrators reset another account's password. New passwords contain 8 to 64 characters and differ from the old password. Both operations invalidate the account's existing sessions. |
| Account administration | Create accounts with display names and initial passwords, enable/disable accounts, and replace duties and service scopes. Ordinary reporting accounts need no additional duty. |
| Duties and scopes | Technician eligibility uses exact area/category pairs. Area administrators manage explicitly assigned areas. System administrators maintain configuration and accounts. The account editor shows scope fields for the selected duties. |
| Service directory | Add and edit areas, optional area background information and repair categories; enable or disable references. Disabled entries disappear from new-report options. |
| Campus map | Upload a current campus image, place an area marker by click or keyboard, and store normalized coordinates. Map replacement increments its version and requires marker confirmation against the new image. |
| Map interaction | Reporters select an area through confirmed markers or the area list. Zoom, reset, scrolling and keyboard access support large maps. Missing or failed map images leave the list usable. |
| Workload policy | Configure a positive active-ticket limit, initially 5 per technician. In-progress and pending-acceptance tickets both count. |

## 2.2 Reporting and AI assistance

| Feature group | Implemented behavior |
| --- | --- |
| Manual submission | Select area and category; enter exact location, title and one fault description; optionally choose LOW, NORMAL or HIGH priority and attach images. NORMAL is the default. Creation also records a submission event. |
| Personal reports | Paginated lists and full details of the user's own reports, with names, current status, priority, repair progress and links to acceptance. |
| Optional AI draft | An independent assistant input accepts the area and the user's description. A configured model can suggest a title, category, location, edited fault description and location questions. The user explicitly applies a draft and may edit it before submission. |
| Related-ticket suggestions | Compare up to 20 same-area, non-closed candidates, including other categories. Exact-location candidates come first, followed by creation time descending and ID ascending. Suggestions lead to public ticket details and following. |
| Independent operation | Manual reporting works without AI configuration. Drafting and matching can fail independently. Editing, stopping the wait or submitting causes late suggestions to be ignored. No suggestion automatically merges tickets or blocks submission. |

<!-- page -->

## 2.3 Communication, maintenance and supporting services

| Feature group | Implemented behavior |
| --- | --- |
| Browse and follow | Enabled users browse public fault summaries and details, filter and page lists, follow/unfollow a ticket and view their followed tickets. Public text includes title, formal description, location, area, category and progress. |
| Ticket conversation | Authorized participants append comments and optional images. Comments and attachment links appear with the ticket; following alone does not grant access to the conversation. |
| Maintenance lists | Eligible technicians see the unclaimed pool and their assigned work. Area administrators see work in their managed areas and retrieve eligible assignee options. Lists support validated pagination, filters and sorting. |
| Claim and assignment | An eligible technician claims an unclaimed ticket. An area administrator assigns an unclaimed ticket or reassigns in-progress work, supplying a reason. The backend rechecks target eligibility and remaining capacity. |
| Repair results | The current eligible assignee submits notes and optional images. Each submission creates a separate result and moves the ticket to pending acceptance. |
| Acceptance and return | The reporter or area administrator accepts the current result or returns it with a reason. Administrators give a basis when accepting. The result submitter cannot accept or reject their own result, even with another duty. |
| Priority and history | Area administrators adjust priority on non-closed tickets. Each workflow change records an event. Result and event histories have independent pagination; later repair rounds retain earlier evidence. |
| Due reminders | A dedicated page and header indicator show currently due work. Ticket lists and details show first-reminder times. Rules depend on stage, elapsed time, current duties and enabled references; the intervals are listed in Section 3.5. |
| Controlled images | JPEG, PNG and WebP content is verified before storage, with a 40-megapixel ceiling. A submission accepts up to 5 images, at most 50 MiB each and 100 MiB in total. Downloads check ticket access. |
| File lifecycle | Unbound uploads are limited to 20 files and 200 MiB per account, with 7-day retention. Uploads clean up that account's expired files; system administrators can also invoke the cleanup API. Bound files are retained. Map images have a separate 10 MiB limit. |
| Technical interfaces | Generated OpenAPI and Swagger UI, a public system-status endpoint, internal readiness checks, structured HTTP errors, Flyway migrations and automated CI checks. |

## 2.4 Who can do what

| Identity or duty | Reporting and public browsing | Full ticket access | Workflow authority |
| --- | --- | --- | --- |
| Enabled ordinary account | Yes | Own reports | Accept/return own report's result, except self-submitted results |
| Technician | Yes | Exact repair-scope matches; assigned or historical work | Claim eligible work; repair as current eligible assignee |
| Area administrator | Yes | Managed areas | Assign/reassign, adjust priority and accept/return |
| System administrator alone | Yes | Own reports | Account and campus configuration; no inherited maintenance authority |

An enabled former assignee can read handled work after losing repair eligibility. That relationship does not grant further writes. Disabling an area or category freezes workflow on affected tickets while preserving state and history.

<!-- page -->

<a id="manual"></a>

# 3. User manual, deployment and configuration

## 3.1 Prepare accounts, areas and the map

The walkthrough uses a reporter, an area administrator for Building A, and a technician whose repair scope includes Building A and public lighting.

1. Sign in at `/login` using the administrator created during deployment. Open **Accounts and duties**.
2. Create the reporting account with no additional duty. Create a technician, select **Technician**, and add the Building A/public-lighting pair. Create the area administrator, select **Area administrator**, and assign Building A.
3. Use **Edit duties and scopes** to change an existing account. **Disable** disables an account; **Reset password** resets another user's password. Set the active-ticket limit in the policy panel below the account list.

<figure>
<img src="report/screenshots/accounts.png" alt="Account table showing independent duties, repair scopes, managed areas and account actions">
<figcaption>Figure 1. Accounts carry separate repair and management scopes. The system administrator has no automatic area assignment.</figcaption>
</figure>

4. Open **Areas and map**. Add Building A, enter background information useful for locating faults, and add the public-lighting category.
5. Upload a campus image with **Upload and set as current map**. Select Building A in the marker editor, click its location or use the arrow keys, then choose **Save marker**.
6. Repeat for the other areas. After replacing the image, reconfirm each marker so that reporters do not select a location inherited from the previous map.

<figure>
<img src="report/screenshots/markers.png" alt="Area marker editor with area selection, keyboard guidance and save control">
<figcaption>Figure 2. The marker editor selects an area and saves its position on the current map.</figcaption>
</figure>

Other users can now sign in and report. If no map is configured, the area list remains available. System administrators can revise the directory without deleting ticket history.

<!-- page -->

## 3.2 Submit a report, with optional AI assistance

Sign in as the reporter and open **New report**, `/reports`. The example fault is a continuously flickering light outside Room 215 in Building A.

1. Select Building A on the map or in **Area**. The marker supplies the area; enter the room and doorway in **Exact location**.
2. Select **Public lighting**, describe the flickering in **Fault description**, and provide a short **Ticket title**. Choose priority if needed.
3. Use **Add images** for a site photo. Review the fields and select **Submit report**. A successful submission creates an unclaimed ticket, accessible from **My tickets**.

<div class="report-ai">
<figure>
<img src="report/screenshots/report-form.png" alt="Completed manual report with location, category, description, title, priority and an image">
<figcaption>Figure 3. Review the report before submitting.</figcaption>
</figure>
<figure>
<img src="report/screenshots/ai-panel.png" alt="Independent AI input and a suggested draft with an explicit apply button">
<figcaption>Figure 4. Apply a suggested draft only after reading it.</figcaption>
</figure>
</div>

### Using the assistant

Choose **Start describing**, select the fault's area and describe the problem in the assistant panel. This input is independent of the main form. **Apply draft** fills the report with the suggested fields; the description remains editable. Check any location question and related-ticket suggestions before deciding whether to follow existing work or submit a new report.

**Ignore suggestions** leaves the form unchanged. If the assistant is unavailable, continue manually. After 8 seconds the page offers **Stop waiting**. Changing the input or stopping the wait prevents a late response from replacing current work. The form presents one description box; the backend retains the original assistant input separately when a draft is adopted.

<!-- page -->

## 3.3 Browse, follow and communicate

Open **Browse tickets**. Use the filters and pagination to find an existing fault, then open its public details. **Follow this ticket** adds it to **Following**; the same control lets the user cancel following.

Public details do not expose the reporter, internal original description, conversation, events or photos. A follower sees the public projection. To add repair-relevant information, a participant with full access opens the ticket from their own reports or maintenance list and uses **Additional information**. Add an image if useful, then choose **Send comment**. Authorized participants can open the image or use its download link.

<div class="two-columns browse-images">
<figure>
<img src="report/screenshots/public-follow.png" alt="Public fault detail with status, location, description and follow control">
<figcaption>Figure 5. Public detail and follow control for the light outside Room 216.</figcaption>
</figure>
<figure>
<img src="report/screenshots/conversation.png" alt="Ticket conversation containing a comment and an image link">
<figcaption>Figure 6. The reporter clarifies which light is affected in the Room 215 conversation.</figcaption>
</figure>
</div>

### Password and session actions

Select **Change password** in the header, enter the current password, then enter and confirm a new one. After success, sign in again. If the current password is lost, ask a system administrator to use **Reset password** on the account page. Both operations invalidate existing sessions on other browsers as well.

<!-- page -->

## 3.4 Assign, repair and accept

### Give the ticket to a technician

An eligible technician opens **Unclaimed tickets**, `/maintenance/pool`, selects the ticket and chooses **Claim ticket**. Alternatively, the area administrator opens **Area management**, `/maintenance/managed`, selects a **Target technician**, supplies a reason and confirms assignment. The ticket becomes **In progress**.

If another request has already claimed the ticket, or the technician has reached the active limit, the operation returns a conflict. Refresh the ticket and choose an available path; the application does not replay the write automatically.

### Submit the repair

The assignee opens **My assigned tickets**, `/maintenance/assigned`, and enters **Repair notes**. Select repair photos if needed and choose **Submit repair result**. The ticket becomes **Pending acceptance**.

<figure>
<img src="report/screenshots/repair.png" alt="Repair action panel with notes, an optional image and submit control">
<figcaption>Figure 7. The technician records the work and attaches a repair photo.</figcaption>
</figure>

### Inspect and close

The reporter opens the ticket under **My tickets** and follows **Repair progress and acceptance**. Review the result and images, select **Accept repair**, and confirm. An area administrator can accept from the management detail and must provide a basis. Successful acceptance changes the state to **Closed** and releases the technician's active slot.

<figure>
<img src="report/screenshots/acceptance.png" alt="Acceptance panel with decision, basis field and confirmation button">
<figcaption>Figure 8. Acceptance applies to the current repair result. A result's submitter cannot perform this step.</figcaption>
</figure>

If an image upload fails, the notes stay available. Retry the upload, or remove the selected images and submit the text.

<!-- page -->

## 3.5 Handle exceptions and reminders

If the light still flickers, the reporter or area administrator chooses **Return for repair**, enters a reason and confirms. The ticket returns to in progress with the same assignee. The earlier result and photos stay in the history.

For an in-progress ticket, the area administrator can select another eligible technician and enter an **Assignment/reassignment reason**. The new technician receives the work after the backend checks their capacity. The administrator can also use **Adjust priority** without changing the workflow state.

<div class="two-columns">
<figure><img src="report/screenshots/return.png" alt="Return-for-repair decision and reason"><figcaption>Figure 9a. Return the Room 218 lighting fault with a reason.</figcaption></figure>
<figure><img src="report/screenshots/reassign.png" alt="Reassignment target and required handover reason"><figcaption>Figure 9b. Record a handover when changing technicians.</figcaption></figure>
</div>

<figure>
<img src="report/screenshots/rounds.png" alt="Repair result history retaining two separate rounds">
<figcaption>Figure 9c. Each repair attempt remains a separate result.</figcaption>
</figure>

Select **Reminders** in the header to open `/reminders`. The page lists tickets that are due for the signed-in user and provides a link to handle them.

| Stage | First reminder / repeat | Recipients |
| --- | --- | --- |
| Unclaimed | 1 hour after submission / hourly | Area administrators |
| In progress | 4 hours after entry to the current processing stage / every 2 hours | Current eligible assignee and area administrators |
| Pending acceptance | 24 hours after result submission / daily | Reporter and area administrators |

<figure>
<img src="report/screenshots/reminders.png" alt="Reminder rules and a due pending-acceptance ticket">
<figcaption>Figure 10. Reminders are computed from the current stage and access rights.</figcaption>
</figure>

Changing stage resets the applicable timer. Closed tickets and tickets with disabled areas/categories do not appear as actionable reminders. Reminders stay inside the application and do not change ticket status.

<!-- page -->

## 3.6 Deploy and configure the application

### Start a fresh installation

Install Docker Engine or Docker Desktop with Linux containers and Compose v2 or later. Clone the repository, enter its root directory and copy `.env.example` to `.env`. Before starting, set a database password and the initial administrator credentials. The application creates no default account when these fields are blank.

```dotenv
POSTGRES_DB=fixhere
POSTGRES_USER=fixhere
POSTGRES_PASSWORD=<random-database-password>
DB_PORT=55432
WEB_PORT=8080
FIXHERE_BOOTSTRAP_ADMIN_USERNAME=<administrator-username>
FIXHERE_BOOTSTRAP_ADMIN_PASSWORD=<administrator-password>
```

Replace the angle-bracket values, then run:

```sh
docker compose --profile app up -d --build --wait
docker compose --profile app ps
```

Open `http://127.0.0.1:8080`, sign in and follow Section 3.1. Swagger UI is at `/api/docs`. If ports are occupied, change `WEB_PORT` or `DB_PORT` before starting. The backend has no host port.

| Configuration | Purpose |
| --- | --- |
| `FIXHERE_AI_BASE_URL` | Chat Completions service base URL; the example uses `https://agi.tongji.edu.cn/v1`. Remote services require HTTPS. |
| `FIXHERE_AI_MODEL` | Model identifier; the example uses `DeepSeek-V4.1-Flash`. |
| `FIXHERE_AI_API_KEY` | Backend-only provider credential. Leave blank for manual reporting. |
| `FIXHERE_AI_TIMEOUT` | Shared assistance deadline, default `25s`; drafting and matching run in parallel. |
| `database-data`, `upload-data` | Persistent PostgreSQL data and image bytes. Back up both when preserving an installation. |

Do not put the AI key in `VITE_*` variables. The committed Compose file explicitly passes the AI settings to the backend.

### Operate and expose the service

Use `docker compose --profile app logs --tail=100 backend` to inspect startup, `restart backend frontend` to restart the application services, and `down` to stop and remove containers while retaining volumes. **Do not add `-v` when preserving data.** Changing `.env` does not change an existing PostgreSQL user's password. Back up the database and upload volume before upgrades; Flyway applies versioned migrations and JPA validates the resulting schema.

The public demonstration uses an external Nginx TLS proxy in front of the loopback frontend. This proxy is separate from Compose. For HTTPS, pass `SESSION_COOKIE_SECURE: "true"` into the backend using a Compose override; setting it in `.env` alone does not pass it through the current file. Proxy the site to `127.0.0.1:8080` and keep database and application host bindings on loopback.

For development, use Java 21 and Node 24. Start the database, explicitly export the database environment to the backend, run `./mvnw spring-boot:run` under `backend/`, and run `npm ci && npm run dev` under `frontend/`. Vite serves port 5173 and proxies `/api` to port 8081. See [`README.md`](../README.md) for platform-specific commands.

<!-- page -->

<a id="architecture"></a>

# 4. Architecture, components and data storage

## 4.1 Deployment and component boundaries

FixHere has a browser client, one application backend and a relational storage tier. The backend is a modular monolith: reporting and maintenance share the Ticket model and database transactions, while identity, location and file capabilities have separate packages. This suits a three-person team working on a single repair workflow and avoids remote coordination between these operations.

<figure>
<img class="architecture-image" src="report/diagrams/architecture.svg" alt="Browser, optional external TLS proxy, Compose services, backend modules, PostgreSQL, persistent volumes and optional LLM">
<figcaption>Figure 11. Runtime structure. The external proxy supplies public HTTPS; local Compose access goes directly to the frontend.</figcaption>
</figure>

| Component | Responsibility |
| --- | --- |
| React client | Routing, forms, maps, lists and action feedback; sends same-origin requests. |
| `identity`, `locations`, `files` | Current account access, service directory, policy/locking support, controlled image storage. |
| `tickets` | Reporting, public/full projections, conversation, maintenance transitions and history. |
| `ai` | Provider requests, response validation and assistance deadlines. |

Java 21 runs Spring Boot with Spring MVC, Spring Security and JPA. Jakarta Persistence annotations define entities; Jakarta Validation checks request constraints. Controllers delegate business operations to services, which use repositories, `EntityManager` and `JdbcClient`. React/TypeScript uses Vite and Ant Design. Flyway owns schema changes; PostgreSQL 17 stores business records.

<!-- page -->

## 4.2 Relational data model

<figure>
<img class="data-image" src="report/diagrams/data-model.svg" alt="Core physical tables and selected foreign-key relationships for tickets, accounts, results, events, comments, follows and attachments">
<figcaption>Figure 12. Core tables and selected physical foreign keys from migrations V2 to V6.</figcaption>
</figure>

| Additional tables | Stored relationship or constraint |
| --- | --- |
| `account_role`, `repair_scope`, `managed_area` | Composite keys prevent duplicate duties, exact area/category scope pairs and managed areas. References point to accounts and directory entries. |
| `campus_map`, `map_marker` | A singleton current map; one marker per area, map version, confirmation and coordinates bounded to [0, 1]. |
| `repair_policy` | A singleton row with a strictly positive active limit. |

UUIDs identify records; timestamps use PostgreSQL `timestamptz`. Ticket `CHECK` constraints couple state to assignee and pending-result presence. A deferred composite foreign key keeps the pending result on the same ticket. Indexes support reporter lists, technician workload, area lookup, non-closed candidate selection and ordered histories.

`ticket_attachment.file_id` is its primary key, allowing one ticket binding per stored file. Its polymorphic owner is validated by the service. Comment authors and followers carry account UUIDs without account foreign keys in the current migrations. Image metadata lives in PostgreSQL; `storage_key` addresses bytes in the upload volume.

<!-- page -->

## 4.3 Lifecycle and historical records

<figure>
<img src="report/diagrams/ticket-lifecycle.svg" alt="Four-state ticket lifecycle with claim, assignment, repair submission, rejection and acceptance">
<figcaption>Figure 13. The ticket state machine, including return to the same processing assignment.</figcaption>
</figure>

`Ticket` holds the current state, assignee, priority, optimistic version and pending-result pointer. Each submitted repair creates a new `RepairResult`. A `TicketEvent` records the actor, transition, affected result or assignment and reason. The application appends these records rather than replacing earlier repair rounds.

Returning a result clears the pending pointer and moves the ticket back to in progress. The assignee remains responsible until a manager reassigns the work. A subsequent result has its own ID and images. Acceptance verifies the current result ID before closing, so a browser displaying an earlier round cannot accept the newer one by mistake.

### State rules enforced by the backend

| Rule | Effect |
| --- | --- |
| Version on workflow writes | Requests carry `expectedVersion`. A stale browser receives a conflict and must refresh. |
| Self-acceptance prohibition | A result submitter cannot accept or reject that result, including when also a reporter or manager. |
| Reason and basis | Assignment/reassignment and rejection require a reason. Manager acceptance requires a basis. |
| Disabled references | A disabled area or category blocks workflow transitions. Current state, result pointer and workload count remain intact. |
| Account changes | A disabled account cannot act. Losing a duty does not delete its previous results; other eligible participants can continue the workflow. |
| Related activity | Comments and following do not advance the core version. Priority changes record events and advance the version without moving state. |

Events provide a business audit trail. The application reads the current Ticket directly; it does not rebuild state by replaying events. Reminder queries derive timing from the current stage and relevant records, without a notification table or automatic closure.

<!-- page -->

## 4.4 Repair submission transaction

Submitting a repair touches the new result, its attachments, the ticket's current state and an event. `MaintenanceService.repair` encloses those database changes in one Spring transaction.

<figure>
<img class="transaction-image" src="report/diagrams/repair-transaction.svg" alt="Image upload followed by one database transaction locking, validating and saving result, binding, ticket state and event">
<figcaption>Figure 14. Repair result submission and its database boundary.</figcaption>
</figure>

Uploaded image bytes exist before the repair transaction starts. A failed submission leaves them unbound for later cleanup. The transaction binds only valid images uploaded by the current account, checks the combined size and prevents reuse of a bound file. It then flushes the result, ticket and event before returning the updated version.

The rollback test in `MaintenanceIT` introduces a database failure during persistence and checks that ticket state, result and event remain unchanged. `FileBindingIT` checks rollback and competing bindings. These tests exercise a real PostgreSQL database, including locks and constraints.

<!-- page -->

## 4.5 Concurrency and authorization

Two requests can claim different tickets for one technician while both see one free slot. Each ticket can have a valid version; the contested resource is the technician's total workload.

<figure>
<img src="report/diagrams/capacity-locking.svg" alt="Two claims serialize on one technician account row; the second rechecks capacity and receives a conflict">
<figcaption>Figure 15. A stable account row protects capacity even when the technician initially has no active tickets.</figcaption>
</figure>

The common lock order is policy, account rows in UUID order, area, category and ticket. Account changes and workload operations follow the same protocol. After acquiring locks, the service reloads current authorization, refreshes the ticket and rechecks version, assignment, enabled references and capacity. Lock waits have a five-second transaction-local timeout; conflicts roll back the write.

Authentication gives the backend a trusted account ID. Current access comes from database duties and scopes, not client fields or an old login snapshot. Each business entry point checks relationships as well as duties. File downloads first establish ticket access and then verify that the file belongs to that ticket. Public summary DTOs exclude internal fields, and following never widens full-detail access.

Login rotates the Session ID. Business mutations require CSRF. Password changes increment a credential version checked on later requests, invalidating older sessions. Password hashes use Spring Security's configured PBKDF2 encoder; existing unprefixed BCrypt hashes remain readable during transition.

<!-- page -->

<a id="highlights"></a>

# 5. Selected engineering highlights

## 5.1 Containerization

The three selected highlights are containerization, comprehensive software testing and API documentation.

### Build and startup

The backend Dockerfile builds the application with Maven and runs its Java artifact. The frontend Dockerfile builds static assets and serves them with Nginx. Compose supplies PostgreSQL and connects the services through its project network. A developer can start the full application without installing Java or Node on the host.

| Mechanism | Implementation | Why it matters here |
| --- | --- | --- |
| Service dependency | Backend waits for PostgreSQL health; frontend waits for backend readiness. | First startup includes database migration and validation before the UI becomes ready. |
| Application profile | `--profile app` starts the backend and frontend; the database can run alone. | The same file supports full deployment and host-based development. |
| Loopback bindings | Frontend and database host ports bind to `127.0.0.1`; backend has no host port. | Public access enters through the external TLS proxy. |
| Persistent storage | `database-data` and `upload-data` are separate named volumes. | Recreating application containers does not discard records or images. |
| Explicit configuration | Database password is required; initial administrator creation is opt-in; AI configuration goes to the backend. | The repository contains no shared default login or provider key. |
| Frontend routing | Nginx falls back to `index.html` and proxies `/api/` to the backend. | Direct links to report and maintenance pages work with same-origin API requests. |

### Verification on the report baseline

An independent Compose project, `fixhere-report-6344160`, was built from the current source. All three services reached healthy status. The seven browser checks then ran against its loopback frontend with separate credentials and volumes.

A restart check recorded the area directory, current map metadata and uploaded map image, restarted the backend and frontend, signed in again and compared the responses. Directory data and map metadata were unchanged, and the image's SHA-256 matched. The results are saved in `docs/report/evidence/persistence.json`.

### Operational use

The backend readiness probe includes database connectivity. Browser checks exercise the user paths against the healthy stack. The Compose file keeps runtime configuration and persistent storage separate from the application images.

Source: `compose.yaml`, `backend/Dockerfile`, `frontend/Dockerfile`, `frontend/nginx.conf`. Checks: `docs/report/evidence/checks.md`.

<!-- page -->

## 5.2 Comprehensive software testing

The tests separate business-rule feedback from behavior that depends on a database or browser. CI runs backend verification and frontend checks, then starts Compose for the browser suite.

| Layer | Baseline result | Representative checks |
| --- | --- | --- |
| Backend unit/MVC | **164 passed** | Ticket transitions, forbidden self-acceptance, controller security, password policy, AI response structure and deadlines. |
| PostgreSQL integration | **121 passed** | Flyway history, physical constraints, permission changes during lock waits, competing claims and assignments, attachment binding, rollback and reminders. |
| Frontend components | **128 passed in 14 files** | Forms and input preservation, conditional duties/scopes, map controls, assistance adoption, maintenance actions and error feedback. |
| Browser | **7 passed** | Home/mobile layout; administration; real identity/reporting; multi-round repair and acceptance; assistant and photo interactions with controlled responses. |
| Production build | **Passed** | Type checking and Vite bundle generation. The build reports an existing chunk-size warning above 500 kB. |

All backend checks reported zero failures, errors and skips. The browser run supplied explicit isolated administrator credentials, so its real integration cases executed rather than skipping. Assistance UI tests use controlled API responses; the real identity and maintenance workflows exercise the running backend without business interception.

### Checks chosen for the failure mechanisms

- `MaintenanceIT` runs transactions against PostgreSQL for same-ticket claims, different-ticket claims for one technician, mixed assignment races, stale results, frozen references and rollback. Its assertions test the capacity invariant as well as each response.
- `IdentityConcurrencyIT` changes scopes, account availability and workload policy while another operation waits. The service must use the values observed after locking.
- `FileBindingIT` verifies that two transactions cannot bind the same image and that a waiter sees the committed bound state.
- `ReportFlowIT` checks the public projection, candidate selection and attachment access. `ReportAssistantTest` and `MatchAnswerTest` reject malformed provider output without preventing manual submission.
- `maintenance.spec.ts` follows submission, claim, first result, return, priority change, reassignment, second result and closure. It checks two independent repair results, eight events, image bytes and the old assignee's read-only access after duty removal.

### Reproduction and environment

Run `./mvnw clean verify` under `backend/`, then `npm test` and `npm run build` under `frontend/`. For E2E, start an isolated Compose installation, export its bootstrap credentials and set `PLAYWRIGHT_BASE_URL` before `npm run test:e2e`.

The local report checks used Java 21, Node 26.15.0 and PostgreSQL 17.12. The workflow specifies Java 21 and Node 24. Current counts, suite names and browser outcomes are saved in `docs/report/evidence/checks.json`; commands and run context are in `checks.md` in the same directory.

<!-- page -->

## 5.3 API documentation

Springdoc generates the OpenAPI document at `/api/v1/openapi`; `/api/docs` opens Swagger UI. On the report baseline, the generated specification contains 43 paths. The generated request and success schemas follow the implemented controllers and DTOs. `API.md` records error codes, authorization boundaries, list parameters and business conventions.

<figure>
<img class="openapi-image" src="report/screenshots/openapi-repair.png" alt="Generated Swagger operation for submitting a repair result">
<figcaption>Figure 16. The current repair-result operation captured from Swagger UI.</figcaption>
</figure>

### Example contract: submit a repair result

`POST /api/v1/tickets/{id}/repair-results` accepts `description`, `expectedVersion` and optional `attachmentIds`. The actor comes from the Session. A successful response is HTTP 201 with the updated ticket state and the new result ID. The client uses the returned version for its next workflow action.

| HTTP status | Contract examples from `API.md` |
| --- | --- |
| 400 | `VALIDATION_FAILED`: invalid text, reference or attachment binding. |
| 401 / 403 | `AUTHENTICATION_REQUIRED` / `ACCESS_DENIED`. |
| 404 | `RESOURCE_NOT_FOUND`, including protected resources hidden from an unrelated account. |
| 409 | `STALE_TICKET_VERSION`, `INVALID_TICKET_STATE`, `ACTIVE_TICKET_LIMIT_REACHED` or `TICKET_LOCK_CONFLICT`. |
| 413 / 415 | `UPLOAD_TOO_LARGE` / `UNSUPPORTED_FILE_TYPE`. |

Errors use `application/problem+json`, with HTTP status and a stable `code`; validation errors can identify individual fields. List responses use `items`, `page`, `size`, `totalElements` and `totalPages`. Page numbering starts at zero; size defaults to 20 and is bounded to 100.

The captured OpenAPI is saved as `docs/report/evidence/openapi.json`. Integration tests verify conflict and authorization responses; the table above complements the success response displayed by Swagger.

<!-- page -->

<a id="ai4se"></a>

# 6. Project-wide AI4SE record

## 6.1 Requirements

### Goal and AI work

The team asked AI to turn a campus repair idea into actors, permissions, state rules and acceptance criteria. The initial role proposal made each higher role inherit all lower-role powers. AI examined what this would mean for scope-limited technicians and administrators.

The ordered excerpts below translate the recorded exchange in `C-REQ-001-role-model.md`:

| Order | Speaker | Recorded exchange, translated |
| --- | --- | --- |
| 1 | User | “Should all accounts be able to report by default? Reporter → technician → area administrator → system administrator, with higher roles having all lower-role permissions.” |
| 2 | AI | “I agree that all accounts should be able to report by default; I do not recommend four levels inheriting all permissions.” |
| 3 | User | “Indeed, four levels of inheritance would cause problems.” |

### Team decision

The team accepted reporting as a capability of every enabled account and rejected the inheritance hierarchy. It adopted separate, additive duties. Technician scopes are area/category pairs, area administrators manage selected areas, and system administrators maintain the platform. Ticket relationships and current state add further conditions.

This decision shaped both the interface and backend checks. A system administrator does not gain all campus ticket details simply by administering accounts. A result submitter does not gain self-acceptance rights by also holding a management duty.

### Outputs and verification

The stage produced the authorization model in SRS Section 2 and the use-case diagram. The team first checked the written rules and diagrams. Later tests checked the implemented distinctions: scope pairing, unrelated system-administrator access, historical-assignee access and self-acceptance.

| Evidence | Location |
| --- | --- |
| Key exchange and decision | `docs/ai4se/C-REQ-001-role-model.md` |
| Requirement and model outputs | `docs/SRS.md`; `docs/diagrams/use-cases.puml` |
| Implementation checks | `IdentityReportingIT`, `MaintenanceIT` under `backend/src/test/java/com/fixhere/tickets/` |
| Relevant commit | [`9d25995`](https://github.com/l-library/fixhere/commit/9d25995), initial reviewed requirements and AI records |
| Saved changes | `docs/report/evidence/commits/9d25995.txt` |

The initial commit used the earlier record name `REQ-001-role-model.md`; the current path includes its member prefix. The stage establishes a requirement decision. Its later implementation evidence is identified separately above.

<!-- page -->

## 6.2 Design and planning

### Goal and AI work

A, B and C needed a common contract before connecting identity, reporting and maintenance. AI was asked to identify the minimum shared model, internal identity calls, transaction ownership and lock protocol. It also raised unresolved questions about revoked duties, disabled accounts and disabled directory entries.

`C-DES-003-identity-ticket-contract.md` preserves the following sequence as summaries:

| Step | AI work or follow-up | Team decision and reason |
| --- | --- | --- |
| Draft the integration contract | Propose same-process services, a trusted Session identity and current database authorization. Keep technician scopes as exact pairs. | Accept the shared contract and field/path names so A/B/C can implement against one model. |
| Protect shared capacity | Explain why ticket versions and locks on existing active tickets cannot protect a technician's total, especially with zero active tickets. Propose stable account rows and a common lock order. | Accept row coordination and require configuration and duty changes to follow the same order. |
| Resolve account changes | Ask whether revocation or disablement should delete history or transfer work. | Preserve assignments and results; other authorized users may continue. A disabled account itself remains blocked. |
| Resolve directory changes | Ask whether disabling an area/category should stop existing transitions. | Freeze workflow without adding a new state or changing the existing workload count. Preserve historical viewing. |

### Outputs and verification

The result was the A/C integration contract, the SRS 0.3 revision, API changes and six synchronized PUML/SVG diagrams. The contract exposed identity and locking operations for C to call within the outer business transaction. B and C continued sharing Ticket, RepairResult and TicketEvent rather than creating parallel ticket stores.

The recorded design check rendered all six diagrams, parsed their SVG XML and checked document links and anchors. At that point the team had validated the specification, not executed the new business operations. The current `IdentityConcurrencyIT` and `MaintenanceIT` supply implementation checks for the agreed lock and disablement rules; Section 4 explains the resulting mechanism.

| Evidence | Location |
| --- | --- |
| Ordered design decisions | `docs/ai4se/C-DES-003-identity-ticket-contract.md` |
| Shared model and contracts | `docs/ai4se/C-DES-002-ticket-contract.md`; `docs/ac-contract.md` |
| Outputs | `docs/SRS.md`; `API.md`; `docs/diagrams/` |
| Relevant commit | [`644e6ab`](https://github.com/l-library/fixhere/commit/644e6ab), confirmed A/C contract and SRS 0.3 |
| Saved changes | `docs/report/evidence/commits/644e6ab.txt` |

<!-- page -->

## 6.3 Implementation

### Goal and AI work

The team used AI to implement the agreed services and user tasks, then revised the result through human walkthroughs. The frontend revision is a useful example because passing checks initially missed several ordinary reporting interactions.

| Order | Recorded direction and response, summarized from B-IMP-003 |
| --- | --- |
| 1. Initial direction | The user asked for a task-oriented reporting interface, clearer navigation and fewer explanations of internal engineering. AI inspected the pages and revised the home, navigation, login return path and administration feedback. |
| 2. Human review | The user found that the reporting map was missing, AI required the main form to be filled first, scope fields always appeared, and public summaries lacked useful fault information. Initial priority selection was also needed. |
| 3. AI follow-up | AI separated implementation omissions from changes to the earlier SRS. The team confirmed the public-field scope and initial-priority rule; the revisions updated SRS, API and diagrams together. |
| 4. Further refinement | The user requested less duplicate assistant text, map zoom and one description field. AI reused the existing map interfaces, native scrolling and stored original/formal description fields. |
| 5. Review outcome | After the revisions and checks, the user approved this frontend work. A separate issue tracked the remaining AI description-generation gap. |

### What the team changed

The first automated checks concentrated on administration and existing paths. The team revised the acceptance path to include selecting an area as a reporter, invoking assistance independently, explicitly adopting a draft and using duty-specific navigation. It also made scope fields conditional so hidden values would not retain unintended authorization.

A later implementation decision removed content rules that changed fault meaning. `B-IMP-005` records how extracting keywords made “灯坏了” and “灯没坏” indistinguishable and lost fixture identifiers. The user confirmed removing AI-chain regex processing and then added: “公开摘要的脱敏也一起取消” (“Remove public-summary redaction as well”). The revision retained structural validation, access checks and candidate-state rechecks. Regression tests exercise full-text preservation and the unchanged public field boundary.

### Outputs and checks

| Evidence | Location |
| --- | --- |
| Frontend decisions and scoped approval | `docs/ai4se/B-IMP-003-user-first-frontend.md` |
| UI and workflow output | `frontend/src/features/`; `frontend/e2e/identity-reporting.spec.ts` |
| Relevant implementation commit | [`b3d8252`](https://github.com/l-library/fixhere/commit/b3d8252), user-first reporting and role navigation |
| Full-text follow-up | `docs/ai4se/B-IMP-005-remove-regex-filtering.md`; baseline [`6344160`](https://github.com/l-library/fixhere/commit/6344160) |
| Saved changes | `docs/report/evidence/commits/b3d8252.txt`; `6344160.txt` in the same directory |

<!-- page -->

## 6.4 Testing and review

### Goal and AI work

The team asked AI to test transaction and authorization behavior on real PostgreSQL, investigate review findings and add regression checks. Attachment binding exposed why mocked results and a row lock alone were insufficient evidence.

### Ordered failure and correction

1. The initial `FileBindingIT` fixture inserted a file with a randomly generated uploader ID but no corresponding account. Running the integration tests failed on the uploader foreign key. AI identified the fixture error and changed setup to insert the account first.
2. A reviewer then reproduced a separate concurrency defect. The binding service read a file to total its size before acquiring the row lock. JPA cached the unbound entity. After another transaction bound the file and committed, the waiting operation acquired the lock but still used the old cached value.
3. The reviewer required both issues to be fixed before merge. AI revised the batch operation to lock all file rows in ascending ID order before reading size and bound state. It added a test where the second transaction waits for the first commit and must reject rebinding.
4. The fixes and regression checks were merged in PR #13. `A-TST-001` records the review, reproduction, correction and CI results.

### Team decision and verification

The team rejected the assumption that a lock automatically refreshes a previously loaded entity. The fix changed read ordering in the common binding path. It also retained a PostgreSQL regression because the defect depended on transaction timing and the persistence context.

Maintenance tests also exercised competing requests. The baseline run executes 121 database integration checks, including capacity coordination, lock-wait authorization changes and rollback. The seven browser checks cover cross-module use and image downloads. Their results are summarized in Section 5.2 rather than counted again here.

| Evidence | Location |
| --- | --- |
| Review and failure sequence | `docs/ai4se/A-TST-001-attachment-verification.md` |
| Related implementation decision | `docs/ai4se/A-IMP-001-attachment-binding.md` |
| Reproduction and regression output | `backend/src/test/java/com/fixhere/files/FileBindingIT.java`; `FileStorageServiceTest.java` in the same package |
| Broader workflow checks | `docs/ai4se/C-IMP-004-text-repair-workflow.md`; `MaintenanceIT.java` |
| Relevant commit | [`e03d69e`](https://github.com/l-library/fixhere/commit/e03d69e), PR #13 including fixture and concurrency fixes |
| Saved changes | `docs/report/evidence/commits/e03d69e.txt` |

<!-- page -->

## 6.5 Delivery

### Goal and AI work

The delivery work organized startup instructions, integration evidence and commit references so another person could run and assess the project. AI helped summarize module delivery, identify dependencies between A/B/C and prepare evidence for review.

`B-DEL-001-reporting.md` records a delivered reporting increment: attachment integration, candidate matching, sample review, test results and the Issue/PR trail. `A-DEL-001` and `C-DEL-001` identify the corresponding identity and maintenance outputs. These records preserve the state at their respective delivery points.

### Team decisions and follow-up

The team separated local checks, remote CI and human review. B's delivery linked the reporting work to the shared file and maintenance changes instead of presenting an isolated module demo as a complete integration. The delivery record then added a PR #21 review follow-up when matching behavior changed.

Current checks against baseline `6344160` cover clean backend verification, frontend tests/build, an independent Compose browser run, restart persistence and a current OpenAPI capture. Earlier delivery figures remain in their original records.

### Stage outputs and traceability

| Evidence | Location |
| --- | --- |
| Historical delivery logs | `docs/ai4se/B-DEL-001-reporting.md`; `A-DEL-001-identity-delivery.md`; `C-DEL-001-delivery.md` |
| Relevant delivery commit | [`f5f9bc7`](https://github.com/l-library/fixhere/commit/f5f9bc7), PR #14 with reporting delivery documentation and evidence |
| Saved changes | `docs/report/evidence/commits/f5f9bc7.txt` |
| Current verification | `docs/report/evidence/checks.md` |
| Report outputs | `docs/fixhere-report.md`; `docs/fixhere-report.pdf`; `docs/report/diagrams/` |
| Current evidence | `docs/report/evidence/checks.json`, `persistence.json`, `openapi.json`, `screenshots.json` |

Saved `git show --format=fuller --stat --patch` files cover every commit cited in Section 6. They accompany the source-code evidence, along with the original Markdown exchanges and the current report checks.

<!-- page -->

<a id="other"></a>

# 7. Collaboration and other technical information

## 7.1 Team responsibilities and GitHub evidence

Each member owns a vertical part of the application, including its interface, backend, tests and supporting documentation. B and C share the ticket model. A supplies identity, location and file contracts used by both workflows.

| Member | Main responsibility | Selected GitHub evidence |
| --- | --- | --- |
| A | Accounts and scoped duties; campus configuration; controlled files and password lifecycle | [PR #13](https://github.com/l-library/fixhere/pull/13): file binding and review fixes. [PR #22](https://github.com/l-library/fixhere/pull/22): password and file lifecycle. |
| B | Reporting, conversation, following, public browsing and AI assistance | [PR #14](https://github.com/l-library/fixhere/pull/14): reporting photos and matching. [PR #24](https://github.com/l-library/fixhere/pull/24): full-text AI input and public projection revision. |
| C | Shared ticket lifecycle, assignment, repair, acceptance, history and reminders | [PR #7](https://github.com/l-library/fixhere/pull/7): integrated maintenance workflow. [PR #12](https://github.com/l-library/fixhere/pull/12): repair images and reminders. |

The team uses Issues for scoped tasks, short branches and reviewed PRs. Shared-model or contract changes are coordinated before implementation. GitHub Actions runs backend, frontend and Compose browser checks; deployment remains a separate action. The attachment review in Section 6.4 is one example of review changing the implementation before merge.

## 7.2 Additional technical choices

The LLM is an optional component in the product, distinct from the use of AI during development. Drafting and duplicate matching run as separate requests with one deadline. The backend validates schema, lengths, category IDs and candidate indices, maps valid suggestions back to tickets and rechecks current state. Matching suggestions remain a user decision. Candidate descriptions go only to the matching request, not the free-text draft request.

The current design deliberately keeps reminders as a query over existing state and history. A future notification service would need delivery records and scheduling. Likewise, field testing could assess matching quality on an agreed campus dataset; this report uses behavioral tests and concrete text-preservation cases rather than older accuracy measurements.

## 7.3 Source and evidence index

- Requirements and collaboration: [`docs/SRS.md`](SRS.md), [`CONVENTIONS.md`](../CONVENTIONS.md), [`docs/ac-contract.md`](ac-contract.md).
- Installation and API: [`README.md`](../README.md), [`API.md`](../API.md), `.env.example`, `compose.yaml` and the captured OpenAPI in `docs/report/evidence/`.
- Development decisions: `docs/ai4se/`; the five stage sections above identify the relevant records and commits.
- Report assets and reproducible checks: [`docs/report/README.md`](report/README.md), [`docs/report/evidence/checks.md`](report/evidence/checks.md), diagram sources/SVGs, screenshot provenance and six saved commit-change files.
