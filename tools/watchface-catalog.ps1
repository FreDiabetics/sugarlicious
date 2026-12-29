$SUGARLICIOUS_WATCHFACES = @(
    [pscustomobject]@{ Name = 'ApeX Classic'; Module = 'sugarlicious-analog'; Out = 'sugarlicious_analog'; Asset = 'sugarlicious_analog.apk' }
    [pscustomobject]@{ Name = 'Orbit Classic'; Module = 'sugarlicious-orbit'; Out = 'sugarlicious_orbit'; Asset = 'sugarlicious_orbit.apk' }
    [pscustomobject]@{ Name = 'ApeX'; Module = 'sugarlicious-apex2'; Out = 'sugarlicious_apex2'; Asset = 'sugarlicious_apex2.apk' }
    [pscustomobject]@{ Name = 'Orbit'; Module = 'sugarlicious-orbit2'; Out = 'sugarlicious_orbit2'; Asset = 'sugarlicious_orbit2.apk' }
    [pscustomobject]@{ Name = 'Vigil'; Module = 'sugarlicious-vigil'; Out = 'sugarlicious_vigil'; Asset = 'sugarlicious_vigil.apk' }
    [pscustomobject]@{ Name = 'Axis'; Module = 'sugarlicious-axis'; Out = 'sugarlicious_axis'; Asset = 'sugarlicious_axis.apk' }
    [pscustomobject]@{ Name = 'Pulse'; Module = 'sugarlicious-pulse'; Out = 'sugarlicious_pulse'; Asset = 'sugarlicious_pulse.apk' }
    [pscustomobject]@{ Name = 'Atlas'; Module = 'sugarlicious-atlas'; Out = 'sugarlicious_atlas'; Asset = 'sugarlicious_atlas.apk' }
    [pscustomobject]@{ Name = 'Aktiv'; Module = 'sugarlicious-aktiv'; Out = 'sugarlicious_aktiv'; Asset = 'sugarlicious_aktiv.apk' }
    [pscustomobject]@{ Name = 'Tinte'; Module = 'sugarlicious-tinte'; Out = 'sugarlicious_tinte'; Asset = 'sugarlicious_tinte.apk' }
    [pscustomobject]@{ Name = 'Einfach Ultra'; Module = 'sugarlicious-simpleultra'; Out = 'sugarlicious_simpleultra'; Asset = 'sugarlicious_simpleultra.apk' }
    [pscustomobject]@{ Name = 'AAPS V4'; Module = 'sugarlicious-aapsv4'; Out = 'sugarlicious_aapsv4'; Asset = 'sugarlicious_aapsv4.apk' }
)

$ACTIVE_WATCHFACES = @($SUGARLICIOUS_WATCHFACES)

$catalogModules = @($ACTIVE_WATCHFACES.Module)
$uniqueCatalogModules = @($catalogModules | Sort-Object -Unique)
if ($uniqueCatalogModules.Count -ne $catalogModules.Count) {
    throw 'Duplicate module in watchface catalog.'
}

$repositoryRoot = Split-Path $PSScriptRoot -Parent
$watchfacesRoot = Join-Path $repositoryRoot 'watchfaces'
$missingModules = @($catalogModules | Where-Object { -not (Test-Path (Join-Path $watchfacesRoot "$_/build.gradle.kts")) })
if ($missingModules.Count -gt 0) {
    throw "Active watchface module missing: $($missingModules -join ', ')."
}
