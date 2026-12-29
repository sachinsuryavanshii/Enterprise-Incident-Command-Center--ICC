param(
    [switch]$OnlyInfra
)

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
Set-Location $root

# Load local .env safely without hardcoding credentials in YAML
. "$PSScriptRoot\load-env.ps1"

Write-Host "1. Applying Namespace & creating/updating icc-secrets from .env..."
kubectl apply -f "$root\k8s\00-namespace.yaml"
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

$snWebhook = if ($env:SERVICENOW_WEBHOOK_SECRET) { $env:SERVICENOW_WEBHOOK_SECRET } else { "" }
$dbUser = if ($env:DB_USER) { $env:DB_USER } else { "root" }
if (!$env:SERVICENOW_INSTANCE_URL -or !$env:SERVICENOW_USERNAME -or !$env:SERVICENOW_PASSWORD) {
    throw "Set SERVICENOW_INSTANCE_URL, SERVICENOW_USERNAME, and SERVICENOW_PASSWORD in .env first."
}

kubectl create secret generic icc-secrets `
    --namespace=icc `
    --from-literal="DB_USER=$dbUser" `
    --from-literal="DB_PASSWORD=$($env:DB_PASSWORD)" `
    --from-literal="JWT_SECRET=$($env:JWT_SECRET)" `
    --from-literal="SERVICENOW_INSTANCE_URL=$($env:SERVICENOW_INSTANCE_URL)" `
    --from-literal="SERVICENOW_USERNAME=$($env:SERVICENOW_USERNAME)" `
    --from-literal="SERVICENOW_PASSWORD=$($env:SERVICENOW_PASSWORD)" `
    --from-literal="SERVICENOW_WEBHOOK_SECRET=$snWebhook" `
    --dry-run=client -o yaml | kubectl apply -f -
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

Write-Host "2. Applying ConfigMaps and MySQL PVC/Deployment..."
kubectl apply -f "$root\k8s\01-configmap.yaml"
kubectl apply -f "$root\k8s\03-mysql-init-configmap.yaml"
kubectl apply -f "$root\k8s\04-mysql.yaml"
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

if ($OnlyInfra) {
    Write-Host "Infra manifests applied (--OnlyInfra). Wait for mysql pod before deploying services."
    exit 0
}

# Applies a batch of Kubernetes YAML manifests in order and waits for each deployment rollout to become ready.
function Apply-And-Wait([string[]]$files) {
    foreach ($f in $files) {
        kubectl apply -f "$root\k8s\$f"
        if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
    }
    foreach ($f in $files) {
        $depName = ($f -replace '^\d+-', '' -replace '\.yaml$', '')
        kubectl rollout status -n icc "deployment/$depName" --timeout=300s
        if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
    }
}

Write-Host "3. Waiting for MySQL Ready..."
kubectl rollout status -n icc deployment/mysql --timeout=180s
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

Write-Host "4. Deploying Eureka Server (Stage 1)..."
Apply-And-Wait @('05-eureka-server.yaml')

Write-Host "5. Deploying Core DB Microservices (Stage 2)..."
Apply-And-Wait @('06-assignment-service.yaml', '07-incident-service.yaml')
Apply-And-Wait @('08-major-incident-service.yaml', '09-rca-service.yaml')

Write-Host "6. Deploying Aggregator, API Gateway & Frontend (Stage 3)..."
Apply-And-Wait @('10-dashboard-service.yaml', '11-api-gateway.yaml', '12-frontend.yaml')

Write-Host "All Kubernetes workloads deployed and Ready in namespace 'icc'."
