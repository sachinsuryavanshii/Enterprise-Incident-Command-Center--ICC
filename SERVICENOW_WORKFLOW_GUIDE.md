# ServiceNow Workflow Studio Guide — Enterprise Incident Command Center (ICC)

This guide documents the complete architecture, conflict/overlap analysis, **5 published & live-verified ServiceNow Workflow Studio (Flow Designer) flows** on `https://dev488052.service-now.com`, Service Catalog integration analysis, step-by-step testing instructions (Cases 1–20), MySQL/ServiceNow verification queries, and a simple English walkthrough for faculty demonstration.

> **Current Status on `dev488052`**: All 5 Workflow Studio flows are **Published & Active (`status = published`, `active = true`)** and verified via both Draft Tests (`is_test_run = true`) and live Gateway-to-ServiceNow E2E runs (`is_test_run = false`, `COMPLETE`). Overlapping legacy configurations — 4 `ICC Auto-Route:*` rules (`sysrule_assignment`), `ICC P1 Critical Escalation Alert`, and OOTB `Incident resolved` / `Incident closed` email notifications — have been deactivated (`active = false`) to eliminate duplicate actions and emails.

---

## 1. Existing Project Scan & Responsibility Split

### Microservices & Infrastructure Architecture
| Component | Port | Responsibility | Database Schema |
|---|---|---|---|
| **Eureka Server** (`infra/eureka-server`) | `8761` | Service registry (`ASSIGNMENT-SERVICE`, `API-GATEWAY`, `INCIDENT-SERVICE`, `MAJOR-INCIDENT-SERVICE`, `RCA-SERVICE`, `DASHBOARD-SERVICE`) | None |
| **API Gateway** (`infra/api-gateway`) | `8080` | Single entrypoint for React (`http://localhost:5173`), routes `/api/**`, exposes webhook endpoints | None |
| **Common Library** (`libs/common-lib`) | N/A | `JwtAuthenticationFilter` (`ROLE_*`, `GROUP_*`), `JwtVerifier`, `AuditService`, `CorrelationIdFilter`, `FeignForwardingConfig`, `GlobalExceptionHandler` | Shared library |
| **Assignment Service** (`services/assignment-service`) | `8082` | Authenticates users directly against ServiceNow REST (`sys_user`, `sys_user_grmember`, `sys_group_has_role`), enforces Guideline 7, issues ICC JWTs | `icc_assignment` (`app_setting`, `audit_event`, `user_preference`, `flyway_schema_history`) |
| **Major Incident Service** (`services/major-incident-service`) | `8083` | Manages `DECLARED -> MITIGATING -> RESOLVED -> CLOSED` and War Room timeline entries (`[MI-TIMELINE]`) on ServiceNow `incident.u_major_*` | `icc_major_incident` (`major_incident_sync_mapping`, `audit_event`, `flyway_schema_history`) |
| **RCA Service** (`services/rca-service`) | `8084` | Manages `problem` (`101..107`), RCA findings (`cause_notes`, `workaround`, `u_root_cause_category`), `problem_task` (`151..157`), and 15s polling | `icc_rca` (`problem_sync_mapping`, `audit_event`, `flyway_schema_history`) |
| **Dashboard Service** (`services/dashboard-service`) | `8085` | Aggregates `/api/dashboard/summary` and `/trends` via Feign + Resilience4j circuit breakers | None |
| **Incident Service** (`services/incident-service`) | `8086` | Proxies live incidents, dependent subcategories, SLAs, comments/work notes, Reopen, MI Proposals, Catalog requests, two-way polling (`15s`), and retry queue | `icc_incident` (`incident_sync_mapping`, `sync_cursor`, `sync_error_log`, `audit_event`, `flyway_schema_history`) |
| **React Frontend** (`frontend`) | `5173` | Role-based UI (`LoginPage`, `DashboardRouter`, `CatalogPage`, `IncidentsPage`, `IncidentDetailPage`, `MajorIncidentsPage`, `ProblemsPage`, `ProblemDetailPage`, `ServiceNowPage`, `UsersGroupsPage`, `AuditTrailsPage`) | Browser memory / session |

### Authentication & Sync Notes (Observed As-Built)
- **User Authentication (Browser -> Gateway)**: Simple Email + Password form (`LoginPage.tsx`), validated live against ServiceNow `sys_user` by `assignment-service`, returning an **ICC JWT Bearer token**.
- **ServiceNow Integration Auth (Spring Boot -> ServiceNow)**: Configured via environment variables in `.env` (`SERVICENOW_ENABLED`, `SERVICENOW_INSTANCE_URL`, `SERVICENOW_USERNAME`, `SERVICENOW_PASSWORD`, `SERVICENOW_AUTH_MODE=Basic`). *Note: `ServiceNowClient` currently uses `Basic` HTTP authentication (`basicAuthHeader()`); OAuth 2.0 client token exchange is not implemented in code today.*
- **Two-Way Sync & Loop Prevention**:
  - `IncidentSyncMapping` (`icc_incident.incident_sync_mapping`) stores `incident_number <-> sn_sys_id`, `sync_source` (`icc` or `servicenow`), `sn_updated_on`, `last_synced_at`, `sync_status`, `sync_retry_count`, and `correlation_id`.
  - `ServiceNowSyncService.isOutboundEcho()` skips re-importing ServiceNow updates whose `sys_updated_on` equals the timestamp already recorded by an outbound `icc` write.
  - `SyncCursor` (`POLL_CURSOR_KEY = incident_sys_updated_on`) advances watermark timestamps for the 15s scheduler, while `SyncErrorLog` retries transient outbound failures up to `maxRetries = 5`.
  - Webhooks (`/api/incidents/servicenow/webhook`, `/api/problems/servicenow/webhook`) are supported in Spring Boot; on `dev488052`, `sys_properties` `icc.webhook.url` / `icc.problem.webhook.url` are unset so polling fallback handles updates cleanly without local webhook URL assumptions.

### Business Logic vs ServiceNow Automation Boundary
- **Spring Boot Backend Owns**: JWT issuance & RBAC (`@PreAuthorize`), API aggregation (`dashboard-service`), Feign cross-service calls, correlation IDs, sync mapping/cursors/retry queue (`sync_error_log`), audit event persistence, and live UI-to-ServiceNow translation.
- **ServiceNow `before` Business Rules Must Stay Active**: Synchronous state-transition validation (`ICC Incident Lifecycle Guard`, `ICC Major Incident Workflow`, `ICC Problem and RCA Workflow Guard`) and `dl_u_priority` Priority Matrix stay synchronous in ServiceNow so invalid API calls immediately fail with HTTP `409 Conflict` / `400 Bad Request`.
- **ServiceNow Workflow Studio Flows Own Asynchronous Orchestration**: Category auto-routing (`Flow 1`), P1 escalation evaluation/notification (`Flow 2`), lifecycle audit/work-note milestones (`Flow 3`), Problem creation & bidirectional linking (`Flow 4`), and Caller resolution/closure emails (`Flow 5`).

---

## 2. Existing ServiceNow Rules & Conflict Impact Analysis

| Existing ServiceNow Config | Table / Order / Event | Conflict Analysis & Resolution Applied |
|---|---|---|
| `ICC Auto-Route: Network` (`a975a07793d95f50c1433b277bba1045`), `Database` (`3975a07793d95f50c1433b277bba10b9`), `Application` (`ca75a07793d95f50c1433b277bba10d3`), `Service Desk` (`9e75a07793d95f50c1433b277bba10ed`) (`sysrule_assignment`) | `incident` (orders `100`–`130`, now `active = false`) | **Resolved (`active = false`)**: Legacy rules covered the same 13 categories synchronously via `assignment_groupISEMPTY`. All 4 were set to `active = false` so **Flow 1** operates as the sole automatic router across all 13 categories. |
| `ICC Major Incident Workflow` (`9885247793d95f50c1433b277bba1063`, `sys_script` before order `60`, `active = true`) | `incident` (`PROPOSED` requires `state = 2` In Progress) | **Complementary (`active = true`)**: If a P1 incident is created in `New (1)`, the business rule blocks `PROPOSED`. **Flow 2 avoids conflict** using `Run Trigger: For each unique change` + `Major Rejection Reason is empty` + `(Priority is changed OR State is changed)`: if `State = In Progress`, it sets `PROPOSED` + proposal reason; if `State = New`, it writes a work note and emails `mohit@icc.com`. |
| `ICC P1 Critical Escalation Alert` (`e085247793d95f50c1433b277bba1076`, `after` order `90`, now `active = false`) + `ICC Major Incident Proposal Alert` (`4c85e07793d95f50c1433b277bba10fb`) | `icc.major_incident.proposed` (`priority=1^u_major_incident_stateISEMPTY^EQ`) | **Resolved (`active = false`)**: `ICC P1 Critical Escalation Alert` was deactivated (`active = false`) so **Flow 2** alone alerts `mohit@icc.com` on New P1 incidents and auto-proposes `In Progress` P1 tickets without duplicate MIM emails. |
| `ICC Incident Lifecycle Guard` (`0485247793d95f50c1433b277bba1028`, `before` order `50`, `active = true`) & `ICC Outbound Sync Event and Webhook` (`4585647793d95f50c1433b277bba1055`, `async_always` order `200`, `active = true`) | `incident` | **Safe / Complementary (`active = true`)**: **Flow 3** triggers only when `State changes`, preventing recursion loops when writing `Work notes` on `In Progress`, and never auto-resolves or auto-closes incidents. |
| `ICC Problem and RCA Workflow Guard` (`7085647793d95f50c1433b277bba1043`, `before` order `50`, `active = true`) & `ICC Problem Workflow` Scripted REST API (`/api/2320356/icc_problem`) | `problem` (`101..107`) & `problem_task` (`151..157`) | **Safe / Complementary (`active = true`)**: **Flow 4** uses `Run Trigger: Once` + `Look Up Records` (`first_reported_by_task = Incident`, `Limit 1`) + `u_problem IS EMPTY` before creating `problem` at `101 New` and linking `incident.u_problem` (`ICC Problem`) bidirectionally. |
| OOTB Notifications: `Incident resolved` (`4d505448e5aeb410f8777565f90b2f13`, now `active = false`), `Incident closed` (`5b82abc767a630105f74e8a331b73092`, now `active = false`), `Incident assigned to my group` (`56ae47dfc611227501b04310882ac2ab`, `active = true`) | `incident` | **Resolved (`active = false` for resolved/closed)**: Deactivating OOTB `Incident resolved` and `Incident closed` eliminated the duplicate email observed during Draft Tests. Live E2E confirmed strictly `1` `[ICC]` email on Resolve and strictly `1` `[ICC]` email on Close (`0` OOTB duplicates). `Incident assigned to my group` stays `active = true` for Flow 1. |

---

## 3. Complete Workflow Architecture Diagram

```mermaid
flowchart TD
    EmpLogin["Manual Employee: Sign In (Email + Password) -> JWT via Gateway (8080)"] --> ReportInc["Manual Employee: Create Incident or Catalog Producer (POST /api/incidents)"]
    ReportInc --> IncSvc["Automated Spring Boot: Incident Service validates payload & calls ServiceNow REST"]
    IncSvc --> SNInsert["Automated ServiceNow: Priority Lookup (dl_u_priority) & Before Guards"]
    SNInsert --> Flow1["Automated Flow 1: Category Assignment (Network/DB/App/Service Desk) + Log"]
    Flow1 --> TeamAlert["Automated ServiceNow: Notify Assigned Support Group"]
    TeamAlert --> P1Check{"Automated Flow 2: Priority = 1 - Critical?"}
    P1Check -- "No (P2-P4)" --> EngQueue["Queue Ready for Engineer"]
    P1Check -- "Yes (P1) & State = In Progress" --> AutoProp["Automated Flow 2: Set u_major_incident_state = PROPOSED -> Notify MIM"]
    P1Check -- "Yes (P1) & State = New" --> NotifyMIM["Automated Flow 2: Work Note + Email mohit@icc.com (MIM)"]

    EngQueue --> Accept["Manual Engineer: Accept Incident (New -> In Progress) -> Flow 3 Logs & Notes"]
    NotifyMIM --> Accept
    Accept --> WorkNotes["Manual Engineer: Investigate & Post Comments / Work Notes"]
    AutoProp --> MIMReview["Manual Manager (MIM): Review Proposal (Approve -> DECLARED MI-XXXX / Reject)"]
    WorkNotes --> MIMReview

    MIMReview -- "Approved (DECLARED)" --> Flow4["Automated Flow 4: Look Up Duplicate Problem -> Create PRB (101 New) & Link u_problem"]
    Flow4 --> RCAWork["Manual Problem Manager & ITIL: RCA (cause_notes), Workaround, PTASKs (157) -> PRB Closed (107)"]
    RCAWork --> Resolve["Manual Engineer: Resolve Incident with Resolution Code & Notes (State 6)"]
    WorkNotes --> Resolve

    Resolve --> Flow5Res["Automated Flow 5: Verify close_notes & Email Caller (Resolved + Reopen Option)"]
    Flow5Res --> ReopenOrClose{"Manual Engineer/User Decision"}
    ReopenOrClose -- "Reopen with Reason (State 2)" --> Accept
    ReopenOrClose -- "Close Incident (State 7)" --> Flow5Cls["Automated Flow 5: Send Final Closure Email"]

    Flow1 --> Sync["Automated Two-Way Sync: Webhook / 15s Polling on sys_updated_on -> icc_* MySQL Mappings & Audit"]
    Flow4 --> Sync
    Flow5Cls --> Sync
    Sync --> Dash["Automated Dashboard Service (8085): Live React Charts & Summary Updates"]
```

---

## 4. Exact ServiceNow Instance Reference Values (`dev488052`)

- **Incident States (`incident.state`)**: `1` (`New`), `2` (`In Progress`), `3` (`On Hold`), `6` (`Resolved`), `7` (`Closed`), `8` (`Canceled`)
- **Incident Categories (`incident.category`, 13 active choices)**: `network`, `database`, `software`, `internal_applications`, `cloud_services`, `collaboration_tools`, `performance`, `hardware`, `access`, `inquiry`, `security`, `service_requests`, `vendor_outage`
- **Major Incident States (`incident.u_major_incident_state`)**: `PROPOSED` (`Major Incident Proposed`), `DECLARED`, `MITIGATING`, `RESOLVED`, `CLOSED`
- **Problem States (`problem.state`)**: `101` (`New`), `102` (`Assess`), `103` (`Root Cause Analysis`), `104` (`Fix in Progress`), `106` (`Resolved`), `107` (`Closed`)
- **Problem Task States (`problem_task.state`)**: `151` (`New`), `152` (`Assess`), `154` (`Work in Progress`), `157` (`Closed`)
- **Root Cause Categories (`problem.u_root_cause_category`)**: `Configuration`, `Hardware Failure`, `Software Bug`, `Capacity`, `Network`, `Human Error`, `Third-Party`
- **Assignment Groups (`sys_user_group`)**:
  - `Network`: `287ebd7da9fe198100f92cc8d1d2154e`
  - `Database`: `287ee6fea9fe198100ada7950d0b1b73`
  - `Application`: `3c8008a6937cdb10c1433b277bba1001`
  - `Service Desk`: `d625dccec0a8016700a222a0f7900d06`
  - `Administration_ICC`: `d625e4f393d95f50c1433b277bba10e7` (Mohit Bali: `ee2f7f16937cdb10c1433b277bba1010`)
  - `Employee_ICC`: `c225e4f393d95f50c1433b277bba109b`
- **Workflow Studio Field Labels on `dev488052`**:
  - `incident.u_problem` appears as **`ICC Problem`**
  - `incident.u_major_rejection_reason` appears as **`Major Rejection Reason`**
  - `problem.first_reported_by_task` appears as **`Origin task`**
  - `problem.short_description` appears as **`Problem statement`**
  - `incident.close_notes` appears as **`Resolution notes`**

---

## 5. Workflow Studio Specifications (All 5 Published & Live-Verified in `dev488052`)

| # | Flow Name | `sys_hub_flow` `sys_id` | Current Status | Live Verification (`sys_flow_context`, `is_test_run = false`) |
|---|---|---|---|---|
| 1 | **ICC Automatic Incident Assignment** | `e3c7cdf393dd5f50c1433b277bba10c3` | `published` (`active = true`) | Context `6d1ae5043ea193106ad2ecd01038d12c` (`548 ms`, `COMPLETE`, `3` live runs) — assigned `INC0010034` (`Network`), `INC0010035` (`Application`), `INC0010036` (`Service Desk`) |
| 2 | **ICC Major Incident Escalation** | `c88f4d7f93dd5f50c1433b277bba109e` | `published` (`active = true`) | Context `262ae90411a193104f767a1db5483e04` (`228 ms`, `COMPLETE`, `2` live runs) — alerted `mohit@icc.com` & auto-set `INC0010035` to `PROPOSED` |
| 3 | **ICC Incident Status Management** | `d4555df793519f50c1433b277bba1022` | `published` (`active = true`) | Context `621a2904eba1931031b9dfa5e681d55c` (`203 ms`, `COMPLETE`, `6` live runs) — logged `[ICC Flow 3]` milestone on `INC0010034` |
| 4 | **ICC Problem and RCA Management** | `87d899bf93519f50c1433b277bba108e` | `published` (`active = true`) | Context `483a6d0437a193107d8adccd1ea8751e` (`469 ms`, `COMPLETE`, `1` live run) — auto-created `PRB0040006` & linked `INC0010035.u_problem` (`0` duplicates) |
| 5 | **ICC Resolution and Closure Notification** | `5e4d19f793919f50c1433b277bba1033` | `published` (`active = true`) | Context `e31a6904f0a19310c21f11bfe482640a` (`152 ms`, `COMPLETE`, `4` live runs) — queued `1` Resolved (`1549e180...`) & `1` Closed (`112ae580...`) email (`0` OOTB duplicates) |

### Workflow 1: `ICC Automatic Incident Assignment` (`e3c7cdf393dd5f50c1433b277bba10c3`)
- **Description**: Automatically assigns new ICC incidents to the appropriate support group based on category while preserving valid existing assignments and logging priority verification.
- **Application / Run As**: `Global` / `System user`
- **Trigger**: `Record -> Created` on `Incident [incident]`, Condition: `Assignment group is empty`
- **Flow Logic & Actions**:
  1. `If` (`Network Category`): `Trigger -> Incident Record -> Category` `is` `Network`
     - `2. Update Record` (`Trigger -> Incident Record`): `Assignment group` = `Network`, `Work notes` = `[ICC Flow 1] Auto-assigned to Network based on category.`
  2. `Else If` (`Database Category`): `Trigger -> Incident Record -> Category` `is` `Database`
     - `4. Update Record` (`Trigger -> Incident Record`): `Assignment group` = `Database`, `Work notes` = `[ICC Flow 1] Auto-assigned to Database based on category.`
  3. `Else If` (`Application & Performance Categories`): `Category is Software` OR `Internal Applications` OR `Cloud Services` OR `Collaboration Tools` OR `Performance`
     - `6. Update Record` (`Trigger -> Incident Record`): `Assignment group` = `Application`, `Work notes` = `[ICC Flow 1] Auto-assigned to Application based on category.`
  4. `Else` (Default fallback covering `Hardware`, `Access & Password`, `Inquiry`, `Security`, `Service Requests`, `Vendor/System Outage`):
     - `8. Update Record` (`Trigger -> Incident Record`): `Assignment group` = `Service Desk`, `Work notes` = `[ICC Flow 1] Routed to Service Desk fallback.`
  5. `9. Log` (`Info`): `[ICC Flow 1] Assignment verified for incident [Trigger -> Incident Record -> Number] priority [Trigger -> Incident Record -> Priority]`
- **Duplicate & Error Safety**: `Assignment group is empty` preserves pre-assigned tickets; priority lookup (`dl_u_priority`) runs synchronously before Flow 1 executes. Group assignment email is handled natively by ServiceNow's `Incident assigned to my group` notification (`incident.assigned.to.group`).

### Workflow 2: `ICC Major Incident Escalation` (`c88f4d7f93dd5f50c1433b277bba109e`)
- **Description**: Evaluates P1 Critical incidents for Major Incident qualification, notifies the Major Incident Manager when New, proposes once In Progress, and prevents duplicate escalations.
- **Application / Run As**: `Global` / `System user`
- **Trigger**: `Record -> Created or Updated` on `Incident [incident]`, `Run Trigger: For each unique change`, Condition: `Priority is 1 - Critical` AND `Major Incident State is empty` AND `Major Incident Number is empty` AND `Major Rejection Reason is empty` AND `Active is true` AND (`Priority is changed` OR `State is changed`)
- **Flow Logic & Actions**:
  1. `If` (`In Progress P1 Auto-Propose`): `Trigger -> Incident Record -> State` `is` `In Progress`
     - `2. Update Record` (`Trigger -> Incident Record`): `u_major_incident_state` = `PROPOSED`, `u_major_proposal_reason` = `Auto-proposed by ICC Major Incident Escalation Flow: Priority is 1 - Critical.`, `work_notes` = `[MI-PROPOSAL][FLOW] Automatically proposed for Major Incident review (P1 Critical).`
  2. `Else` (`New P1 Notify MIM`):
     - `4. Update Record` (`Trigger -> Incident Record`): `work_notes` = `[MI-ESCALATION][FLOW] P1 Critical incident detected; Major Incident Manager notified. Accept to In Progress to propose Major Incident.`
     - `5. Send Email`: Target Record = `Trigger -> Incident Record`, To = `mohit@icc.com`, Subject = `P1 Critical Incident Requires Major Incident Review`, Body = `A P1 Critical Incident requires Major Incident Manager review in ICC Command.`
  3. `6. Log` (`Info`): `[ICC Flow 2] Major Incident escalation check completed for [Trigger -> Incident Record -> Number]`
- **Duplicate & Error Safety**: `For each unique change` allows Flow 2 to fire on `New` (sending 1 email to `mohit@icc.com`) and again when accepted to `In Progress` (setting `PROPOSED`), while `Priority is changed OR State is changed` + `Major Incident State is empty` + `Major Rejection Reason is empty` prevent re-firing on work-note or assignment updates and prevent re-proposing rejected candidates. Does not bypass `ICC Major Incident Workflow` approval (`PROPOSED -> DECLARED`).

### Workflow 3: `ICC Incident Status Management` (`d4555df793519f50c1433b277bba1022`)
- **Description**: Tracks incident lifecycle transitions (New, In Progress, Resolved, Closed), records acceptance work notes, and prevents sync loops without auto-resolving or auto-closing.
- **Application / Run As**: `Global` / `System user`
- **Trigger**: `Record -> Updated` on `Incident [incident]`, `Run Trigger: For every update`, Condition: `State changes`
- **Flow Logic & Actions**:
  1. `If` (`Accepted / In Progress`): `Trigger -> Incident Record -> State` `is` `In Progress`
     - `2. Update Record` (`Trigger -> Incident Record`): `work_notes` = `[ICC Flow 3] Lifecycle milestone: In Progress / Accepted.`
  2. `Else If` (`Resolved`): `Trigger -> Incident Record -> State` `is` `Resolved`
     - `4. Log` (`Info`): `[ICC Flow 3] Lifecycle milestone: Resolved verified for [Trigger -> Incident Record -> Number]`
  3. `Else If` (`Closed`): `Trigger -> Incident Record -> State` `is` `Closed`
     - `6. Log` (`Info`): `[ICC Flow 3] Lifecycle milestone: Closed finalized for [Trigger -> Incident Record -> Number]`
  4. `Else`:
     - `8. Log` (`Info`): `[ICC Flow 3] Lifecycle state change tracked for [Trigger -> Incident Record -> Number]`
- **Loop Prevention**: Because the trigger requires `State changes`, writing `work_notes` inside step 2 cannot re-trigger Flow 3. Outbound sync relies on `ICC Outbound Sync Event and Webhook` + Spring Boot's `isOutboundEcho` check. Never auto-resolves or auto-closes records.

### Workflow 4: `ICC Problem and RCA Management` (`87d899bf93519f50c1433b277bba108e`)
- **Description**: Creates a Problem record when a Major Incident is declared (if none exists), maintains bidirectional Incident <-> Problem links, and prevents duplicate Problems.
- **Application / Run As**: `Global` / `System user`
- **Trigger**: `Record -> Updated` on `Incident [incident]`, `Run Trigger: Once`, Condition: `Major Incident State is DECLARED` AND `ICC Problem` (`u_problem`) `is empty`
- **Flow Logic & Actions**:
  1. `1. Look Up Records` (`Problem [problem]`): `Origin task` (`first_reported_by_task`) `is` `Trigger -> Incident Record`, `Max Results: 1`
  2. `2. If` (`No Duplicate Problem Exists`): `1 - Look Up Records -> Count` `is` `0` AND `Trigger -> Incident Record -> ICC Problem` (`u_problem`) `is empty`
     - `3. Create Record` (`Problem [problem]`): `Problem statement` (`short_description`) = `RCA for [Number]: [Short description]`, `Description` = `Auto-created by ICC Problem and RCA Flow for Major Incident [Number]`, `Origin task` (`first_reported_by_task`) = `Trigger -> Incident Record`, `Major problem` = `true` (defaults to `101 New`; `ICC Problem and RCA Workflow Guard` enforces RCA -> Fix in Progress -> PTASKs closed `157` -> Resolved `106` -> Closed `107`)
     - `4. Update Record` (`Trigger -> Incident Record`): `ICC Problem` (`u_problem`) = `3 - Create Record -> Problem Record`, `work_notes` = `[ICC Flow 4] Linked Problem [3 - Create Record -> Problem Record -> Number] for Major Incident RCA.`
- **Duplicate & Sync Safety**: Double guard (`Run Trigger: Once` + `Look Up Records Count == 0` + `u_problem is empty`). `ProblemSyncPollingScheduler` in `rca-service` automatically imports the new `PRB...` into `icc_rca.problem_sync_mapping`.

### Workflow 5: `ICC Resolution and Closure Notification` (`5e4d19f793919f50c1433b277bba1033`)
- **Description**: Verifies resolution notes/closure information and sends caller notifications when incidents are Resolved or Closed while preventing duplicate emails and respecting closure policy.
- **Application / Run As**: `Global` / `System user`
- **Trigger**: `Record -> Updated` on `Incident [incident]`, `Run Trigger: For every update`, Condition: `State changes to Resolved` OR `State changes to Closed`
- **Flow Logic & Actions**:
  1. `If` (`Incident Resolved`): `Trigger -> Incident Record -> State` `is` `Resolved` AND `Resolution notes` (`close_notes`) `is not empty`
     - `2. Send Email`: Target Record = `Trigger -> Incident Record`, To = `Trigger -> Incident Record -> Caller -> Email`, Subject = `[ICC] Incident Resolved: [Number] - [Short description]`, Body = `Your incident [Number] has been resolved. Resolution Notes: [Resolution notes]`
  2. `Else If` (`Incident Closed`): `Trigger -> Incident Record -> State` `is` `Closed` AND `Resolution notes` (`close_notes`) `is not empty`
     - `4. Send Email`: Target Record = `Trigger -> Incident Record`, To = `Trigger -> Incident Record -> Caller -> Email`, Subject = `[ICC] Incident Closed: [Number] - [Short description]`, Body = `Your incident [Number] has been closed. Resolution Notes: [Resolution notes]`
  3. `Else`:
     - `6. Log` (`Info`): `[ICC Flow 5] Notification skipped or missing resolution notes for [Number]`
- **Activation & Duplicate Prevention**: Only fires when `State` actually changes to `Resolved` or `Closed`, and checks `close_notes` is non-empty. **Important**: Disable OOTB `Incident resolved` and `Incident closed` notifications in `sysevent_email_action` before activating Flow 5 so callers receive one email instead of two.

---

## 6. Service Catalog Analysis (`sc_cat_item_producer`)

Live inspection of `dev488052` verified that all 4 Service Catalog items requested are **Record Producers (`sc_cat_item_producer`) targeting `table_name = incident`** (not `sc_cat_item` -> `sc_req_item`), whereas other producers (e.g. `Reboot Windows Server`, `Change VLAN`) target `change_request`:

| Catalog Item | `sys_id` | Record Class / Target Table | Producer Behavior |
|---|---|---|---|
| `Create Incident` | `3f1dd0320a0a0b99000a53f7604a2ef9` | Record Producer -> `incident` | Sets `contact_type = self-service`, `caller_id`, `short_description`, `description` |
| `Password Reset` | `29a39e830a0a0b27007d1e200ad52253` | Record Producer -> `incident` | Uses `sys_template` `Reset Password` (`short_description=Reset my password`, `contact_type=self-service`), maps `cmdb_ci`, `caller_id`, `contact_me` |
| `Report Outage` | `38c1fc840a0a0b2700285921c2bf5fc8` | Record Producer -> `incident` | Builds `"Outage on application <cmdb_ci>"`, appends `outage_start` & `error_message` to `comments` |
| `Report Performance Problem` | `382676790a0a0b27003223f15c84b1d2` | Record Producer -> `incident` | Builds `"Performance problems with <cmdb_ci/transaction>"` |

- **How ICC Triggers Them**: In [CatalogController.java](file:///d:/My%20Workspace/Assigment-CSB/Capston-Projects/Enterprise-Incident-Command-Center-3/services/incident-service/src/main/java/com/icc/incident/controller/CatalogController.java), `/api/catalog/items/{itemId}/request` maps each item (`access` for Password Reset, `software` for Report Outage / Report Performance Problem, `inquiry` for Create Incident) and delegates to `incidentService.create(...)` (`POST /api/now/table/incident`).
- **Is an Extra Catalog Workflow Required?**: **No separate `sc_req_item` Catalog Flow is required** for these 4 items because all 4 create `incident` records directly and immediately enter **Flows 1–5** (`access` -> `Service Desk`, `software`/`performance` -> `Application`, etc.). Only if you add standard `sc_cat_item` Requested Items (`sc_req_item`) later would you attach a `Service Catalog`-triggered flow to `flow_designer_flow`.

---

## 7. Safe Draft Testing & Activation Procedure

### How to Inspect or Manually Test Any Flow in Workflow Studio
1. Open **Workflow Studio** (`https://dev488052.service-now.com/now/workflow-studio`) -> **Flows**.
2. Click any of the 5 `ICC ...` flows (`Published` / `Active`).
3. Click **Test** in the top toolbar -> select an Incident (`INC...`) matching that flow's trigger condition -> click **Run Test**.
4. Click **"Your test has finished running. View the flow execution details"** to inspect runtime pills, action statuses (`Success`), and logs (`sys_flow_context`).

### Post-Activation Conflict Checklist (Completed)
1. **Flow 1 (`ICC Automatic Incident Assignment`, `active = true`, `status = published`)**: Legacy `ICC Auto-Route:*` rules in `sysrule_assignment` (`a975a07793d95f50c1433b277bba1045`, `3975a07793d95f50c1433b277bba10b9`, `ca75a07793d95f50c1433b277bba10d3`, `9e75a07793d95f50c1433b277bba10ed`) were set to `active = false` so Flow 1 is the single router across all 13 categories.
2. **Flow 2 (`ICC Major Incident Escalation`, `active = true`, `status = published`)**: `ICC P1 Critical Escalation Alert` (`e085247793d95f50c1433b277bba1076`) was set to `active = false` so Flow 2 handles both MIM P1 alerting on `New` and automatic `PROPOSED` promotion on `In Progress`.
3. **Flow 3 & Flow 4 (`active = true`, `status = published`)**: Published alongside synchronous `before` Business Rules (`ICC Incident Lifecycle Guard`, `ICC Major Incident Workflow`, `ICC Problem and RCA Workflow Guard`, which remain `active = true`).
4. **Flow 5 (`ICC Resolution and Closure Notification`, `active = true`, `status = published`)**: OOTB `Incident resolved` (`4d505448e5aeb410f8777565f90b2f13`) and `Incident closed` (`5b82abc767a630105f74e8a331b73092`) in `sysevent_email_action` were set to `active = false`, guaranteeing a single `[ICC]` email per resolution/closure event.

---

## 8. Verification Testing Matrix (20 Cases — Input, Steps, Expected & Observed Actual Results)

All 20 scenarios below were executed and verified end-to-end on `dev488052`, MySQL `localhost:3306`, Spring Boot microservices (`8761`, `8080`, `8082`–`8086`), and React (`5173`) **with all 5 Workflow Studio flows published (`active = true`, `status = published`, `is_test_run = false`)**:

| # | Test Scenario | Input | Testing Steps | Expected Result | Observed Actual Result (Live-Verified on `dev488052`) |
|---|---|---|---|---|---|
| 1 | Normal incident creation | `category=network`, `subcategory=vpn`, `impact=2`, `urgency=2` | `POST /api/incidents` as `ananya@icc.com` via Gateway (`8080`) | HTTP `201`, State `NEW` (`1`), ServiceNow `INC...` created | **PASS**: Created `INC0010034` (`9d1aa50493a19310c1433b277bba108e`, `priority=3`), synced to `icc_incident.incident_sync_mapping` |
| 2 | Automatic support team assignment | `INC0010034` (`network`), `INC0010035` (`cloud_services`), `INC0010036` (Catalog) | Poll ServiceNow after Gateway creation with legacy `sysrule_assignment` rules disabled | Flow 1 assigns `Network`, `Application`, and `Service Desk` | **PASS**: Live Flow 1 (`6d1ae5043ea193106ad2ecd01038d12c`, `COMPLETE`) assigned `INC0010034 -> Network`, `INC0010035 -> Application`, `INC0010036 -> Service Desk` |
| 3 | Priority calculation | `2/2` (`INC0010034`); `1/1` (`INC0010035`); SN `urgency=3` (`INC0010036`) | Verify priority from `dl_u_priority` and two-way polling | `2/2 -> P3`; `1/1 -> P1`; `urgency=3` polled back | **PASS**: `INC0010034` `priority=3`; `INC0010035` `priority=1`; `INC0010036` polled back from SN with `sync_source=servicenow` |
| 4 | P1 critical incident escalation | `INC0010035` (`cloud_services/cloud_auth`, P1) | Create P1 -> accept (`vinod@icc.com`) -> approve (`mohit@icc.com`) | Flow 2 emails MIM, sets `PROPOSED`, approval declares `MI-XXXX` | **PASS**: Live Flow 2 (`262ae90411a193104f767a1db5483e04`, `COMPLETE`) emailed `mohit@icc.com` (`e22ae90493a19310c1433b277bba1055`), set `PROPOSED`; Mohit approved `MI-0003` (`DECLARED`) -> completed through `CLOSED` |
| 5 | Engineer accepting an incident | `INC0010034` (`NEW`) | `POST /api/incidents/INC0010034/accept` as `sai@icc.com` | `IN_PROGRESS` (`2`); Flow 3 logs milestone | **PASS**: Live Flow 3 (`621a2904eba1931031b9dfa5e681d55c`, `COMPLETE`) appended `[ICC Flow 3] Lifecycle milestone: In Progress / Accepted.` |
| 6 | Work notes & status updates | `WORK_NOTE` & `COMMENT` payloads | `POST /api/incidents/{id}/comments` + check sync | HTTP `201`, stored in `sys_journal_field` | **PASS**: Verified `WORK_NOTE` and `COMMENT` synced cleanly (`ananya@icc.com` blocked HTTP `403`) |
| 7 | Problem & RCA creation | `PRB0040006` (auto-created by Flow 4 for `INC0010035`) | `PATCH /status` (`102 -> 103`) -> `PUT /rca` (`mohit@icc.com`) -> `104` -> `POST /actions` (`vinod@icc.com`) -> `157 -> 106 -> 107` | Problem reaches `107 Closed` after RCA & closing `PTASK` | **PASS**: `PRB0040006` (`803a2d0493a19310c1433b277bba1063`) completed `101 -> 102 -> 103 + RCA -> 104 -> PTASK -> 157 -> 106 -> 107 Closed` |
| 8 | Incident & Problem linking | `INC0010035` (`MI-0003` `DECLARED`) | Inspect `incident.u_problem` & `problem.first_reported_by_task` | Bidirectional `Incident <-> Problem` link populated | **PASS**: Live Flow 4 (`483a6d0437a193107d8adccd1ea8751e`, `COMPLETE`) created `PRB0040006` (`count=1`) & linked `INC0010035.u_problem = PRB0040006` |
| 9 | Incident resolution | `resolutionCode="Solved (Permanently)"`, `INC0010034` | `POST /api/incidents/INC0010034/resolve` as `sai@icc.com` | State `RESOLVED` (`6`), `resolved_at` stamped | **PASS**: `INC0010034` resolved cleanly; blank reopen rejected HTTP `400` |
| 10 | Incident closure | `INC0010034` (`RESOLVED`) | `POST /api/incidents/INC0010034/close` as `sai@icc.com` | State `CLOSED` (`7`), immutable (`409` on reopen) | **PASS**: `INC0010034` closed cleanly; reopen on `CLOSED` rejected HTTP `409` |
| 11 | Notification verification | `INC0010034` Resolved & Closed | Query ServiceNow `sys_email` for `9d1aa50493a19310c1433b277bba108e` | Strictly `1` Resolved email, `1` Closed email, `0` OOTB duplicates | **PASS**: Live Flow 5 (`e31a6904f0a19310c21f11bfe482640a`, `COMPLETE`) queued `1549e18093a19310c1433b277bba10b0` (Resolved) and `112ae58093a19310c1433b277bba10c9` (Closed) to `ananya@icc.com`; OOTB duplicates `0` |
| 12 | ServiceNow -> ICC sync | Patch `urgency=3` & `work_notes` directly on `INC0010036` | Wait for 15s ICC poll -> check MySQL `incident_sync_mapping` & `GET /api/incidents/INC0010036` | MySQL shows `sync_source=servicenow`, `sync_status=SYNCED` | **PASS**: Verified `DB=(servicenow, SYNCED)` on `INC0010036`; webhook endpoints also verified on `INC0010016` & `PRB0000109` |
| 13 | ICC -> ServiceNow sync | Create/accept/resolve/close/propose/RCA via ICC Gateway | Compare ServiceNow `incident`/`problem` vs Gateway APIs | Matching `INC`/`MI`/`PRB` states and `SYNCED` status | **PASS**: Verified across `INC0010034`, `INC0010035`, `INC0010036`, `MI-0003`, and `PRB0040006` |
| 14 | Duplicate prevention | P1 pre-approval check & Flow 4 count check | Verify `problem` count linked to `INC0010035` + negative guard tests | Strictly `1` Problem on `DECLARED`; `409`/`403`/`400` on invalid transitions | **PASS**: Flow 4 linked count `= 1` (`0` duplicates); negative RBAC/state guards enforced (`vinod@icc.com` blocked HTTP `403` on Problem manager transition as designed) |
| 15 | MySQL sync mapping verification | Query `icc_incident`, `icc_major_incident`, `icc_rca` | Inspect `incident_sync_mapping`, `major_incident_sync_mapping`, `problem_sync_mapping`, `sync_error_log` | Only sync/cursor/error/audit tables; `0` unresolved errors | **PASS**: Checked `sync_error_log_open = 0` (`incident_sync_mapping=23`, `major_incident_sync_mapping=1`, `problem_sync_mapping=25` during live run prior to test-record cleanup) |
| 16 | Audit log verification | Query `audit_event` across all 4 schemas & check `/admin/audit` | Query MySQL `audit_event` counts + verify React UI `/admin/audit` | Audit rows persisted across all 4 schemas | **PASS (with 1 Gateway route gap)**: MySQL counts verified (`incident=642`, `assignment=230`, `major_incident=45`, `rca=98`); UI tabs loaded Incident/MI/RCA (`200 OK`), while the UI `Assignment` tab (`GET /api/assignment/audit`) returned `404` because `/api/assignment/**` is omitted from Gateway routes (`AssignmentAuditController` exists in `assignment-service`) |
| 17 | Dashboard statistics | `GET /api/dashboard/summary` & React `/dashboard` (`mohit@icc.com`) | Call Gateway summary + inspect React Executive Command Dashboard | Live aggregated KPIs with `unavailable=[]` | **PASS**: `incidents.total=82` (`open=52`, `criticalOpen=21`), `majorIncidents.total=0`, `problems.total=24` (`open=17`, `openActions=1`), `unavailable=[]`; React Dashboard rendered cleanly (`0` console errors) |
| 18 | Service Catalog request | `Create Incident` (`3f1dd0320a0a0b99000a53f7604a2ef9`) | `GET /api/catalog/items` -> `POST /api/catalog/items/{id}/request` as `ananya@icc.com`; inspect React `/catalog` | Returns 5 producers; creates incident routed by Flow 1 | **PASS**: React `/catalog` rendered 5 producers (`200 OK`); API created `INC0010036` (`374a254493a19310c1433b277bba101f`), Flow 1 assigned `Service Desk` |
| 19 | Workflow Studio execution history | Flows 1–5 (`sys_hub_flow`) | Query `sys_hub_flow` (`published`, `active=true`) & `sys_flow_context` (`is_test_run=false`) | All 5 published; all 5 have `COMPLETE` live runs | **PASS**: All 5 live `sys_flow_context` records (`6d1ae504...`, `262ae904...`, `621a2904...`, `483a6d04...`, `e31a6904...`) `COMPLETE` (`is_test_run=false`) |
| 20 | Regression testing | Offline Maven suite (`mvn clean verify -B`) & `npm run build` | Execute across all 9 Maven modules & React frontend | All existing tests & Vite production build pass (`0` failures) | **PASS**: `144` tests run (`common-lib` 48, `eureka` 1, `api-gateway` 7, `assignment` 21, `incident` 32, `major-incident` 13, `rca` 12, `dashboard` 10), `0` failures, `0` skipped; `vite build` succeeded |

---

## 9. MySQL & ServiceNow Verification Queries

### MySQL Verification Queries
```sql
-- 1. Confirm only allowed metadata/audit schemas and tables exist
SELECT TABLE_SCHEMA, TABLE_NAME, TABLE_ROWS
FROM information_schema.TABLES
WHERE TABLE_SCHEMA IN ('icc_assignment','icc_incident','icc_major_incident','icc_rca')
ORDER BY TABLE_SCHEMA, TABLE_NAME;

-- 2. Verify Incident sync mappings, loop-prevention markers, and cursor
SELECT incident_number, sn_sys_id, sync_status, sync_source, sn_updated_on, last_synced_at
FROM icc_incident.incident_sync_mapping
ORDER BY id DESC LIMIT 10;

SELECT cursor_key, cursor_value, updated_at FROM icc_incident.sync_cursor;
SELECT id, incident_number, operation, retry_count, resolved, error_message
FROM icc_incident.sync_error_log ORDER BY id DESC LIMIT 10;

-- 3. Verify Major Incident & Problem/RCA mappings
SELECT incident_number, sn_sys_id, sync_status, last_synced_at
FROM icc_major_incident.major_incident_sync_mapping ORDER BY id DESC LIMIT 10;

SELECT problem_number, sn_sys_id, sync_status, last_synced_at
FROM icc_rca.problem_sync_mapping ORDER BY id DESC LIMIT 10;

-- 4. Verify Audit Trails across services
SELECT action, entity_ref, details, created_at FROM icc_incident.audit_event ORDER BY id DESC LIMIT 15;
SELECT action, entity_ref, details, created_at FROM icc_rca.audit_event ORDER BY id DESC LIMIT 15;
```

### ServiceNow Workflow Studio Execution Verification
1. Open **Workflow Studio -> Operations -> Executions (`sys_flow_context`)** or navigate to:
   `https://dev488052.service-now.com/sys_flow_context_list.do?sysparm_query=nameSTARTSWITHICC^ORDERBYDESCsys_created_on`
2. Filter `Name starts with ICC` to inspect runtime inputs, step durations, pill values, and `State = Complete`.
3. Open **Emails (`sys_email_list.do`)** to confirm Flow 5 / Major Incident email output.

---

## 10. Simple English Explanation for Faculty Demonstration

1. **Architecture ("Who Does What")**:
   - **React (`5173`)** is strictly the user interface.
   - **API Gateway (`8080`) & Eureka (`8761`)** handle routing and JWT security.
   - **Spring Boot Microservices (`8082`–`8086`)** enforce RBAC and synchronize data with **ServiceNow**.
   - **MySQL** only stores sync tracking (`*_sync_mapping`), polling cursors (`sync_cursor`), retry logs (`sync_error_log`), preferences, and audit events (`audit_event`) — ServiceNow owns 100% of tickets, users, groups, roles, and workflow rules.
2. **Five Automated Workflows in ServiceNow Workflow Studio**:
   - **Flow 1** routes new unassigned tickets to Network, Database, Application, or Service Desk based on category.
   - **Flow 2** detects P1 Critical tickets, proposes In Progress incidents for Major Incident Manager approval (`Mohit Bali`), or alerts the manager on New P1 tickets without creating duplicates.
   - **Flow 3** tracks status transitions (`New -> In Progress -> Resolved -> Closed`) and records acceptance milestones without causing infinite sync loops.
   - **Flow 4** checks for duplicate Problems and automatically creates + bidirectionally links a `PRB` record when a Major Incident is `DECLARED`.
   - **Flow 5** validates resolution notes and emails the caller when an incident is resolved or closed.
3. **Service Catalog**: All 4 catalog items (`Create Incident`, `Password Reset`, `Report Outage`, `Report Performance Problem`) are **Record Producers targeting `incident`**, so submitting them flows straight through Flows 1–5 automatically.

---

## 11. Activity Status Summary (Completed & Live-Verified)

- **Completed**:
  - Full codebase, Flyway MySQL, REST/sync, Service Catalog, and live ServiceNow (`dev488052`) audit completed (`mvn clean verify -B` `144/144` passed; `vite build` passed).
  - Provisioned roles, 6 canonical groups, 7 `@icc.com` users, 14 custom `u_*` fields/choices, synchronous Business Rules, Scripted REST API `/api/2320356/icc_problem`, and created + activated (**Published**, `active = true`, `status = published`) all 5 Workflow Studio flows (`e3c7cdf393dd5f50c1433b277bba10c3`, `c88f4d7f93dd5f50c1433b277bba109e`, `d4555df793519f50c1433b277bba1022`, `87d899bf93519f50c1433b277bba108e`, `5e4d19f793919f50c1433b277bba1033`).
  - Deactivated (`active = false`) all 7 overlapping legacy configurations: 4 `ICC Auto-Route:*` `sysrule_assignment` rules (`a975a07793d95f50c1433b277bba1045`, `3975a07793d95f50c1433b277bba10b9`, `ca75a07793d95f50c1433b277bba10d3`, `9e75a07793d95f50c1433b277bba10ed`), `ICC P1 Critical Escalation Alert` (`e085247793d95f50c1433b277bba1076`), and OOTB `Incident resolved` (`4d505448e5aeb410f8777565f90b2f13`) / `Incident closed` (`5b82abc767a630105f74e8a331b73092`).
  - Executed and verified all 5 Draft Tests (`is_test_run = true`, `COMPLETE`), the full live Gateway <-> `dev488052` <-> MySQL E2E suite (`is_test_run = false`, `COMPLETE` across all 5 flows with zero duplicate notifications/problems), and React UI (`http://localhost:5173`) checks; temporary synthetic `LIVE_E2E_*` records were cleaned up.
  - Updated [SERVICENOW_WORKFLOW_GUIDE.md](file:///d:/My%20Workspace/Assigment-CSB/Capston-Projects/Enterprise-Incident-Command-Center-3/SERVICENOW_WORKFLOW_GUIDE.md) with live `dev488052` specifications, conflict resolution, and verified test results.
- **Pending / Known Pre-Existing Note**:
  - **Pre-existing UI Audit Tab Gap**: On `/admin/audit` in the React UI, the `Assignment` tab (`GET /api/assignment/audit`) returns `HTTP 404` through API Gateway because `/api/assignment/**` is omitted from `spring.cloud.gateway.server.webmvc.routes` (`infra/api-gateway/src/main/resources/application.yml` line 15), even though `AssignmentAuditController` exists in `assignment-service` and `icc_assignment.audit_event` contains `230` rows. Left untouched to avoid unnecessary backend changes.
- **Important Technical Note**:
  - ServiceNow REST API calls use Basic Auth (`SERVICENOW_AUTH_MODE=Basic` from environment variables; OAuth 2.0 client token exchange is not implemented in Java today), while React <-> API Gateway <-> microservices use ICC JWT authentication. External SMTP inbox delivery beyond ServiceNow's `sys_email` outbox depends on `dev488052` PDI outbound mail configuration.
