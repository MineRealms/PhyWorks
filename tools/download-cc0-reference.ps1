param([string[]]$Assets=@('street_lamp_01','wooden_crate_01','metal_trash_can'))
$ErrorActionPreference='Stop'
$root=Join-Path $PSScriptRoot '../examples/cc0-reference'
New-Item -ItemType Directory -Path $root -Force | Out-Null
foreach($id in $Assets){
    if($id -notmatch '^[a-z0-9_]+$'){throw 'Invalid asset ID'}
    $files=Invoke-RestMethod -Uri "https://api.polyhaven.com/files/$id"
    $variant=$files.gltf.'1k'.gltf
    if(!$variant){throw "No 1k glTF for $id"}
    $destination=Join-Path $root $id
    New-Item -ItemType Directory -Path $destination -Force | Out-Null
    $entries=@([pscustomobject]@{Name="$($id)_1k.gltf";Value=$variant})+$variant.include.PSObject.Properties
    foreach($entry in $entries){
        $name=$entry.Name
        if($name -match '(^/|\.\.|:|\\)'){throw 'Invalid download path'}
        $target=Join-Path $destination $name
        New-Item -ItemType Directory -Path (Split-Path $target) -Force | Out-Null
        if((Test-Path -LiteralPath $target) -and (Get-FileHash -LiteralPath $target -Algorithm MD5).Hash.ToLowerInvariant() -eq $entry.Value.md5){continue}
        Invoke-WebRequest -Uri $entry.Value.url -OutFile $target
        if((Get-FileHash -LiteralPath $target -Algorithm MD5).Hash.ToLowerInvariant() -ne $entry.Value.md5){throw "Hash mismatch: $target"}
        Write-Output "$id/$name verified"
    }
}
