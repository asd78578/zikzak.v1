$ErrorActionPreference = "Stop"

Set-Location $PSScriptRoot

$composeArgs = @(
    "-p", "zikzak",
    "-f", "docker-compose.yml",
    "-f", "docker-compose.full.yml"
)

$services = @(
    "auth-service",
    "user-service",
    "chat-service",
    "message-service"
)

Write-Host "`n===== ZIKZAK FULL START =====" -ForegroundColor Cyan

Write-Host "`n[1/6] Checking Docker" -ForegroundColor Cyan

docker info | Out-Null

if ($LASTEXITCODE -ne 0) {
    throw "Docker is not running"
}

Write-Host "`n[2/6] Checking Compose" -ForegroundColor Cyan

docker compose @composeArgs config --quiet

if ($LASTEXITCODE -ne 0) {
    throw "Invalid Compose configuration"
}

Write-Host "`n[3/6] Building Maven modules" -ForegroundColor Cyan

$modules = $services -join ","

mvn -B -pl $modules -am -DskipTests clean package

if ($LASTEXITCODE -ne 0) {
    throw "Maven build failed"
}

Write-Host "`n[4/6] Checking JAR files" -ForegroundColor Cyan

foreach ($service in $services) {

    $jars = @(Get-ChildItem ".\$service\target" -Filter "*.jar")

    if ($jars.Count -ne 1) {
        throw "Expected one JAR for $service"
    }

    $entries = jar tf $jars[0].FullName

    if ($LASTEXITCODE -ne 0 -or
        -not ($entries -match '^BOOT-INF/lib/.+\.jar$')) {
        throw "Invalid Spring Boot JAR: $service"
    }

    Write-Host "$service JAR OK" -ForegroundColor Green
}

Write-Host "`n[5/6] Building Docker images" -ForegroundColor Cyan

docker compose @composeArgs build

if ($LASTEXITCODE -ne 0) {
    throw "Docker build failed"
}

Write-Host "`n[6/6] Starting containers" -ForegroundColor Cyan

docker compose @composeArgs up -d --no-build --wait --wait-timeout 180

if ($LASTEXITCODE -ne 0) {
    throw "Container startup failed"
}

docker compose @composeArgs ps -a

if ($LASTEXITCODE -ne 0) {
    throw "Container status check failed"
}

Write-Host "`n===== ZIKZAK STARTED SUCCESSFULLY =====" -ForegroundColor Green
