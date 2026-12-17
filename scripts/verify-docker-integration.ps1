[CmdletBinding()]
param(
    [switch]$ValidateOnly,
    [switch]$KeepServices
)

$ErrorActionPreference = 'Stop'
$OutputEncoding = [System.Text.UTF8Encoding]::new($false)
$repository = (Resolve-Path -LiteralPath (Join-Path $PSScriptRoot '..')).Path
$project = 'doujiao-it-' + [Guid]::NewGuid().ToString('N').Substring(0, 12)
$composeArgs = @(
    'compose', '--project-name', $project, '--profile', 'jobs',
    '-f', (Join-Path $repository 'compose.dev.yml'),
    '-f', (Join-Path $PSScriptRoot 'compose.integration.yml')
)
$environment = @{
    DEV_POSTGRES_PASSWORD = 'pdf_jobs'
    DEV_RABBITMQ_PASSWORD = 'pdf_jobs'
    RUN_PDF_JOB_INTEGRATION = 'true'
    RUN_REDIS_TEST = 'true'
}
$previous = @{}
$composeAttempted = $false

function Invoke-IntegrationDocker {
    param([string[]]$DockerArguments)
    & docker @DockerArguments
    if ($LASTEXITCODE -ne 0) {
        throw "Docker command failed with exit code $LASTEXITCODE."
    }
}

function Assert-IntegrationPortAvailable {
    param([int]$Port)
    $probe = [System.Net.Sockets.TcpListener]::new([System.Net.IPAddress]::Loopback, $Port)
    try {
        $probe.Start()
    } catch {
        throw "Local port $Port is occupied or unavailable. The integration tests use ports 5432, 5672 and 6379."
    } finally {
        $probe.Stop()
    }
}

Push-Location -LiteralPath $repository
try {
    foreach ($name in $environment.Keys) {
        $previous[$name] = [Environment]::GetEnvironmentVariable($name, 'Process')
        [Environment]::SetEnvironmentVariable($name, $environment[$name], 'Process')
    }

    Invoke-IntegrationDocker ($composeArgs + @('config', '--quiet'))
    if ($ValidateOnly) {
        Write-Host 'Compose configuration validated. No containers started.'
        return
    }

    Invoke-IntegrationDocker @('version', '--format', '{{.Server.Version}}')
    foreach ($port in 5432, 5672, 6379) { Assert-IntegrationPortAvailable $port }

    Write-Host "Integration Compose project $project"
    $composeAttempted = $true
    Invoke-IntegrationDocker ($composeArgs + @('up', '-d', '--wait', '--wait-timeout', '180'))
    Invoke-IntegrationDocker ($composeArgs + @('ps'))

    # The PDF delivery test owns the original database and creates its V7/V8 tables.
    # Use a second database for the full migration chain and pgvector smoke check.
    Invoke-IntegrationDocker ($composeArgs + @('exec', '-T', 'postgres',
        'createdb', '-U', 'pdf_jobs', 'integration_migrations'))
    $migrationFiles = Get-ChildItem -LiteralPath (Join-Path $repository 'src/main/resources/db/migration') -Filter 'V*__*.sql' |
        Sort-Object { [int]($_.Name -replace '^V([0-9]+)__.*$', '$1') }
    $psqlArgs = $composeArgs + @('exec', '-T', 'postgres', 'psql',
        '-v', 'ON_ERROR_STOP=1', '-U', 'pdf_jobs', '-d', 'integration_migrations')
    foreach ($file in $migrationFiles) {
        Get-Content -LiteralPath $file.FullName -Raw -Encoding UTF8 | & docker @psqlArgs
        if ($LASTEXITCODE -ne 0) { throw "Migration failed: $($file.Name)" }
    }
    Get-Content -LiteralPath (Join-Path $PSScriptRoot 'verify-academic-fts.sql') -Raw -Encoding UTF8 |
        & docker @psqlArgs
    if ($LASTEXITCODE -ne 0) { throw 'Academic full-text search smoke check failed.' }

    & mvn -B -ntp '-Dtest=PdfJobIntegrationTest,RedisRateQuotaIntegrationTest' test
    if ($LASTEXITCODE -ne 0) { throw "Integration tests failed with exit code $LASTEXITCODE." }
    foreach ($testName in @(
        'com.ry.ryaiagent.task.pdf.PdfJobIntegrationTest',
        'com.ry.ryaiagent.security.RedisRateQuotaIntegrationTest'
    )) {
        $report = Join-Path $repository "target/surefire-reports/TEST-$testName.xml"
        $suite = ([xml](Get-Content -LiteralPath $report -Raw)).testsuite
        if ([int]$suite.tests -lt 1 -or [int]$suite.skipped -ne 0 -or
            [int]$suite.errors -ne 0 -or [int]$suite.failures -ne 0) {
            throw "$testName did not pass with all cases executed."
        }
    }
    Write-Host 'PostgreSQL migration and FTS checks passed. PDF delivery and Redis quota tests ran without skips.'
} catch {
    if ($composeAttempted) { & docker @composeArgs ps --all }
    throw
} finally {
    try {
        if ($composeAttempted) {
            if ($KeepServices) {
                Write-Host "Services retained under isolated project $project."
                Write-Host "Cleanup requires both Compose files and the same project name: $project"
            } else {
                & docker @composeArgs down --volumes
                if ($LASTEXITCODE -ne 0) {
                    Write-Warning "Could not clean integration project $project. Use both Compose files and that project name to retry cleanup."
                }
            }
        }
    } finally {
        foreach ($name in $previous.Keys) {
            [Environment]::SetEnvironmentVariable($name, $previous[$name], 'Process')
        }
        Pop-Location
    }
}
