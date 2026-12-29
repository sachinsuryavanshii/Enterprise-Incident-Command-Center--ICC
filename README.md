# ICC — Enterprise Incident Command Center

This is the Enterprise Incident Command Center (Java 17 Spring Boot Microservices + React/MUI frontend + MySQL 8.4 + Eureka Server + API Gateway + Live ServiceNow REST API & Workflow Studio integration).

---

## Option A: Run Completely in Docker (Recommended — Windows & VS Code)

### Prerequisites
- **Docker Desktop for Windows** running with **Linux containers** enabled (`docker --version`, `docker compose version`).
- **VS Code** opened at the project root (containing `pom.xml` and `compose.yaml`). Recommended VS Code extension: **Docker (`ms-azuretools.vscode-docker`)**.

### 1. Configure Environment Variables (No Hardcoded Secrets)
1. Copy `.env.example` to `.env` if you do not already have a `.env` file:
   ```powershell
   Copy-Item .env.example .env
   ```
2. Edit `.env` and set your real values:
   - `DB_USER=root` and `DB_PASSWORD=<your-mysql-root-password>`
   - `MYSQL_HOST_PORT=3307` (default; avoids conflicting if local Windows MySQL is already running on port `3306` — change to `3306` if host port `3306` is free)
   - `JWT_SECRET=<random-secret-at-least-32-chars>`
   - `CORS_ALLOWED_ORIGIN=http://localhost:5173`
   - `VITE_API_BASE_URL=http://localhost:8080`
   - `SERVICENOW_ENABLED=true`, `SERVICENOW_MOCK_MODE=false`, `SERVICENOW_INSTANCE_URL`, `SERVICENOW_USERNAME`, `SERVICENOW_PASSWORD`, `SERVICENOW_AUTH_MODE=Basic`
3. Do **not** commit `.env` (it is ignored by `.gitignore` and `.dockerignore`).

> **Note**: Inside Docker containers, `compose.yaml` automatically overrides `DB_HOST=mysql`, `DB_PORT=3306`, and `EUREKA_URI=http://eureka-server:8761/eureka`, so `.env` works seamlessly for both Docker and local Maven runs.

### 2. Free ICC Ports Before Starting Docker
Ensure no local Maven/Java/Vite dev processes are already bound to `8761`, `8080`, `8082`–`8086`, or `5173`:
```powershell
netstat -ano | Select-String -Pattern ':(8761|8080|8082|8083|8084|8085|8086|5173)\s+.*LISTENING'
```

### 3. Build Individual Docker Images (Optional / Explicit Verification)
From the project root in the VS Code PowerShell terminal:
```powershell
docker build -t icc-eureka-server:latest -f infra/eureka-server/Dockerfile .
docker build -t icc-api-gateway:latest -f infra/api-gateway/Dockerfile .
docker build -t icc-assignment-service:latest -f services/assignment-service/Dockerfile .
docker build -t icc-incident-service:latest -f services/incident-service/Dockerfile .
docker build -t icc-major-incident-service:latest -f services/major-incident-service/Dockerfile .
docker build -t icc-rca-service:latest -f services/rca-service/Dockerfile .
docker build -t icc-dashboard-service:latest -f services/dashboard-service/Dockerfile .
docker build -t icc-frontend:latest -f frontend/Dockerfile frontend
```
Or build all Compose service images together:
```powershell
docker compose build
```

### 4. Start, Monitor & Stop Containers with Docker Compose
- **Build & start all 9 containers in dependency/health order**:
  ```powershell
  docker compose up -d --build --wait
  ```
- **Verify container health & ports**:
  ```powershell
  docker compose ps
  powershell -ExecutionPolicy Bypass -File .\scripts\health.ps1
  ```
- **Check live memory/CPU usage**:
  ```powershell
  docker stats --no-stream
  ```
- **Stream logs (all services or a single service)**:
  ```powershell
  docker compose logs -f
  docker compose logs -f incident-service
  ```
- **Stop containers (preserves `icc_mysql` database volume)**:
  ```powershell
  docker compose down
  ```
- **Stop containers and remove database volume (clean reset)**:
  ```powershell
  docker compose down -v
  ```
- **VS Code Shortcut**: Right-click `compose.yaml` in VS Code Explorer -> **Compose Up** / **Compose Down**, or inspect container logs/shells from the **Docker** sidebar panel.

### 5. Containerized Ports & Persistent Storage
| Container | Service | Host Port | Container Port | Notes |
|---|---|---|---|---|
| `icc-frontend` | React + Nginx UI | `5173` | `5173` | `http://localhost:5173` (non-root Nginx + SPA routing) |
| `icc-api-gateway` | API Gateway | `8080` | `8080` | `http://localhost:8080` (sole browser API entrypoint) |
| `icc-eureka-server` | Eureka Registry | `8761` | `8761` | `http://localhost:8761` |
| `icc-assignment-service` | Auth & Identity | `8082` | `8082` | Live ServiceNow auth + `icc_assignment` schema |
| `icc-major-incident-service` | Major Incident | `8083` | `8083` | `icc_major_incident` schema |
| `icc-rca-service` | Problem & RCA | `8084` | `8084` | `icc_rca` schema |
| `icc-dashboard-service` | Dashboard Aggregator | `8085` | `8085` | Feign + Resilience4j over `icc-network` |
| `icc-incident-service` | Incidents & Sync | `8086` | `8086` | `icc_incident` schema + ServiceNow REST sync |
| `icc-mysql` | MySQL 8.4 | `3307` (`MYSQL_HOST_PORT`) | `3306` | Volume `icc_mysql:/var/lib/mysql` + `scripts/setup-db.sql` |

---

## Option B: Kubernetes Deployment (Docker Desktop Kubernetes — Windows & VS Code)

### Prerequisites
- **Docker Desktop for Windows** (`v4.101+`) running with **Kubernetes** enabled (**Docker Desktop -> Settings / Kubernetes -> Create cluster**, Single-node `kind`, `kubectl` context `docker-desktop`).
- **Existing Docker Images**: Uses the 9 Docker images already built/pulled in Docker Desktop (`icc-*:latest`, `mysql:8.4`) automatically via `imagePullPolicy: IfNotPresent`.
- **VS Code** extensions (optional): **Kubernetes (`ms-kubernetes-tools.vscode-kubernetes-tools`)** and **Docker (`ms-azuretools.vscode-docker`)**.

### 1. Stop Docker Compose Without Deleting Database Volumes
If Docker Compose is running, stop containers cleanly (preserving `icc_mysql` persistent volume) so ports `8080`, `5173`, and `8761` are free for Kubernetes `LoadBalancer` Services:
```powershell
# Optional backup of Docker Compose MySQL data before switching to Kubernetes
Set-ExecutionPolicy -Scope Process Bypass
. .\scripts\load-env.ps1
docker exec -e MYSQL_PWD="$($env:DB_PASSWORD)" icc-mysql mysqldump -u root --databases icc_assignment icc_incident icc_major_incident icc_rca --single-transaction --routines --triggers | Out-File -Encoding utf8 .\icc-mysql-backup.sql

docker compose down
```

### 2. Verify Active Kubernetes Context (`docker-desktop`)
```powershell
kubectl config use-context docker-desktop
docker desktop kubernetes status
kubectl get nodes -o wide
kubectl get storageclass
```

### 3. Deploy Kubernetes Manifests (`k8s/`) & Migrate Database Data
All credentials are injected at deploy time from `.env` into Kubernetes `Secret icc-secrets` inside namespace `icc` (no credentials are hardcoded in [k8s/](k8s/); see [k8s/secrets.yaml.example](k8s/secrets.yaml.example)):
- **First deploy MySQL PVC (`icc-mysql-pvc`) + Pod and optionally restore an existing database backup**:
  ```powershell
  powershell -ExecutionPolicy Bypass -File .\scripts\k8s-apply.ps1 -OnlyInfra
  kubectl wait -n icc --for=condition=Ready pod -l app=mysql --timeout=180s

  # Optional: restore MySQL backup into Kubernetes PVC (strip UTF-8 BOM if generated via PowerShell Out-File)
  $mysqlPod = kubectl get pod -n icc -l app=mysql -o jsonpath='{.items[0].metadata.name}'
  $raw = [System.IO.File]::ReadAllText("$PWD\icc-mysql-backup.sql")
  if ($raw.Length -gt 0 -and [int]$raw[0] -eq 0xFEFF) { $raw = $raw.Substring(1) }
  [System.IO.File]::WriteAllText("$PWD\icc-mysql-backup-nobom.sql", $raw, (New-Object System.Text.UTF8Encoding($false)))
  Get-Content -Raw -Encoding UTF8 .\icc-mysql-backup-nobom.sql | kubectl exec -i -n icc $mysqlPod -- sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql -u root'
  ```
- **Deploy Eureka Server, all 5 Spring Boot Microservices, API Gateway, and React Frontend** (staged so single-node Docker Desktop clusters do not hit concurrent JVM startup throttling):
  ```powershell
  powershell -ExecutionPolicy Bypass -File .\scripts\k8s-apply.ps1
  ```

### 4. Verify Cluster, Pods, Services, Storage & Health
External Services (`frontend`, `api-gateway`, `eureka-server`) use `type: LoadBalancer` (with `nodePort` `30517`, `30080`, `30761`), which Docker Desktop binds directly to `localhost`:
```powershell
kubectl get nodes -o wide
kubectl get deployments,pods,svc,pvc,cm,secret -n icc -o wide
Invoke-RestMethod http://localhost:8761/actuator/health
Invoke-RestMethod http://localhost:8080/actuator/health
Invoke-WebRequest http://localhost:5173/ -UseBasicParsing | Select-Object StatusCode
```
Open:
- **React Frontend**: `http://localhost:5173`
- **API Gateway**: `http://localhost:8080`
- **Eureka Dashboard**: `http://localhost:8761`

*(Internal services `mysql`, `assignment-service`, `incident-service`, `major-incident-service`, `rca-service`, and `dashboard-service` use Kubernetes `ClusterIP` inside namespace `icc`. Use `kubectl port-forward -n icc svc/<service> <port>:<port>` if you need direct host debug access.)*

### 5. Replica Scaling, Load Balancing & Pod Recovery
```powershell
# Scale Frontend & Dashboard Service to 2 replicas
kubectl scale -n icc deployment/frontend --replicas=2
kubectl scale -n icc deployment/dashboard-service --replicas=2
kubectl rollout status -n icc deployment/frontend --timeout=90s
kubectl rollout status -n icc deployment/dashboard-service --timeout=180s

# Inspect Kubernetes EndpointSlices and verify load balancing across both replicas
kubectl get endpointslices -n icc
1..20 | ForEach-Object { curl.exe -4 -fsS -H "Connection: close" "http://localhost:5173/?lbtest=$_" -o NUL }
kubectl get pods -n icc -l app=frontend -o jsonpath='{.items[*].metadata.name}' | ForEach-Object {
  $_.Split(' ') | ForEach-Object { "$_ hits=" + (kubectl logs -n icc $_ | Select-String 'lbtest=').Count }
}

# Demonstrate automatic ReplicaSet pod recovery
$victim = kubectl get pod -n icc -l app=dashboard-service -o jsonpath='{.items[0].metadata.name}'
kubectl delete pod -n icc $victim
kubectl rollout status -n icc deployment/dashboard-service --timeout=180s
kubectl get pods -n icc -l app=dashboard-service

# Scale back down to 1 replica
kubectl scale -n icc deployment/frontend --replicas=1
kubectl scale -n icc deployment/dashboard-service --replicas=1
```

### 6. Shutdown & Cleanup (Kubernetes)
```powershell
# Remove ICC deployments/services while preserving icc-mysql-pvc data:
kubectl delete -n icc deployment,service,configmap,secret --all

# Or remove the entire icc namespace (also deletes icc-mysql-pvc):
kubectl delete namespace icc

# Pause or reset Kubernetes in Docker Desktop:
# Use Docker Desktop -> Kubernetes -> Stop / Reset cluster (`docker desktop kubernetes reset-cluster`)
```

*(Alternative Minikube path: if using Minikube instead of Docker Desktop Kubernetes, stop Docker Desktop Kubernetes, run `minikube start --driver=docker --cpus=no-limit --memory=no-limit --ports=127.0.0.1:8080:30080 --ports=127.0.0.1:5173:30517 --ports=127.0.0.1:8761:30761`, load images with `minikube image load <image>`, and run `.\scripts\k8s-apply.ps1`; stop with `minikube stop`.)*

---

## Option C: Local Setup in VS Code Without Docker

### 1. Install Prerequisites
Java 17+, Maven 3.9+, MySQL 8.4, Node 22.12+ (prefer Node 24), VS Code and Postman.
Open this folder (the one containing `pom.xml`) in VS Code and open a PowerShell terminal. Check `java -version`, `mvn -version`, `node -v`, `npm -v`.

### 2. Database & Environment
Run `scripts/setup-db.sql` in MySQL Workbench as root. Copy `.env.example` to `.env`. Set `DB_HOST=localhost`, `DB_PORT=3306`, `DB_USER=root` for local testing, `DB_PASSWORD` to your actual MySQL password, and `JWT_SECRET` to a unique random string of at least 32 characters.
For Live ServiceNow integration, configure `SERVICENOW_ENABLED=true`, `SERVICENOW_MOCK_MODE=false`, `SERVICENOW_INSTANCE_URL`, `SERVICENOW_USERNAME`, and `SERVICENOW_PASSWORD` in `.env`. Do not commit `.env`.

### 3. Build & Automated Tests
In PowerShell from root:
```powershell
Set-ExecutionPolicy -Scope Process Bypass
. .\scripts\load-env.ps1
mvn clean install -DskipTests
```
To run all automated backend tests without Docker or Kubernetes, proceed to [Automated Backend Testing & JaCoCo Reports](#automated-backend-testing--jacoco-reports) below:

```powershell
mvn clean verify
```

---

## Automated Backend Testing & JaCoCo Reports

All Java microservices and shared libraries include automated **JUnit 5**, **Mockito**, **MockMvc**, **`MockRestServiceServer`**, **`@DataJpaTest`** (H2 in-memory MySQL mode), and **`@SpringBootTest`** integration suites. Automated tests activate `@ActiveProfiles("test")` (`src/test/resources/application-test.yml`) so the entire suite runs **100% offline**, independent of `.env`, live ServiceNow credentials, or an external MySQL database.

### 1. Run All Backend Tests & Generate Coverage Reports (Windows PowerShell / VS Code Terminal)

```powershell
mvn clean verify
```

Run tests and JaCoCo coverage for a single service (example: `incident-service`):

```powershell
mvn clean verify -pl services/incident-service -am
```

Run tests directly from **VS Code**:
1. Open the **Testing** sidebar (`Ctrl+Shift+T` / beaker icon) or **Maven** view in VS Code (`Extension Pack for Java`).
2. Expand any module (`libs/common-lib`, `infra/api-gateway`, `infra/eureka-server`, or `services/*`) and click **Run Test** (`verify` or `test`) — each Spring/JPA test class uses `@ActiveProfiles("test")` automatically.

### 2. Inspect Test & JaCoCo Coverage Reports

- **JaCoCo HTML Coverage Reports** (open in your browser from PowerShell or VS Code):
  - `libs\common-lib\target\site\jacoco\index.html`
  - `infra\api-gateway\target\site\jacoco\index.html`
  - `infra\eureka-server\target\site\jacoco\index.html`
  - `services\assignment-service\target\site\jacoco\index.html`
  - `services\incident-service\target\site\jacoco\index.html`
  - `services\major-incident-service\target\site\jacoco\index.html`
  - `services\rca-service\target\site\jacoco\index.html`
  - `services\dashboard-service\target\site\jacoco\index.html`
- **JaCoCo CSV / XML Machine Reports**: `<module>\target\site\jacoco\jacoco.csv` and `<module>\target\site\jacoco\jacoco.xml`
- **Surefire Test Result Reports**: `<module>\target\surefire-reports\*.txt` and `TEST-*.xml`

Open any HTML coverage report directly from Windows PowerShell or VS Code:

```powershell
Start-Process .\services\incident-service\target\site\jacoco\index.html
```

Print a summary of line coverage across all modules in PowerShell after `mvn clean verify`:

```powershell
Get-ChildItem -Recurse -Filter jacoco.csv | Sort-Object FullName | ForEach-Object {
  $rows = Import-Csv $_.FullName
  $c = ($rows | Measure-Object LINE_COVERED -Sum).Sum
  $m = ($rows | Measure-Object LINE_MISSED -Sum).Sum
  $t = $c + $m
  $pct = if ($t -gt 0) { [math]::Round(($c * 100.0) / $t, 2) } else { 0 }
  "{0,-55} {1,5}/{2,-5} ({3}%)" -f $_.Directory.Parent.Parent.Parent.Name, $c, $t, $pct
}
```

### 4. Start Services One by One
Use a separate terminal for each command and leave it running:
```powershell
.\scripts\run-service.ps1 eureka-server
.\scripts\run-service.ps1 api-gateway
.\scripts\run-service.ps1 assignment-service
.\scripts\run-service.ps1 incident-service
.\scripts\run-service.ps1 major-incident-service
.\scripts\run-service.ps1 rca-service
.\scripts\run-service.ps1 dashboard-service
```
Ports respectively: `8761`, `8080`, `8082`, `8086`, `8083`, `8084`, `8085`. Open `http://localhost:8761` and wait for six registered applications. Run `powershell -ExecutionPolicy Bypass -File .\scripts\health.ps1` in another terminal.

### 5. Frontend UI (Local Dev Server)
```powershell
cd frontend
npm ci
npm run build
npm run dev
```

---

## Using the Application & Live ServiceNow Endpoints

Open `http://localhost:5173`. Sign in with your provisioned ServiceNow ICC user email and password (see [servicenow/setup-servicenow.ps1](servicenow/setup-servicenow.ps1), e.g., `ananya@icc.com`, `sai@icc.com`, `mohit@icc.com`):
- **Admin / Major Incident & Problem Manager (`Administration_ICC`)**: Executive dashboard with trend/priority/state charts, Incidents, Major Incident Proposals & War Room, Problems & RCA, ServiceNow Sync console, Users/Groups, and Audit Trails.
- **Support Engineer (`Network`, `Database`, `Application`, `Service Desk`)**: Team Workbench dashboard, incident acceptance, work notes, resolve/close/reassign, Major Incidents, Problem tasks, and ServiceNow sync.
- **Employee (`Employee_ICC`)**: Self-service dashboard, report incident modal, Service Catalog requests, live ServiceNow ticket tracking, and comments.

### Live ServiceNow Integration Endpoints (via API Gateway 8080)
- `GET /api/incidents/servicenow/status` — active ServiceNow configuration status
- `POST /api/incidents/servicenow/test` — live connection test to ServiceNow Table API
- `GET /api/incidents/servicenow/recent` — recent incidents fetched from ServiceNow
- `POST /api/incidents/{id}/sync` — push/retry local incident to ServiceNow
- `POST /api/incidents/{id}/pull` — pull latest state from ServiceNow back into ICC
