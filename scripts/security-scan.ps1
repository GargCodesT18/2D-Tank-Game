param([string]$ScanRoot='.',[string]$Output='verification/security-scan.json')
$ErrorActionPreference='Stop'
Add-Type -AssemblyName System.IO.Compression.FileSystem
$scanBase=(Resolve-Path -LiteralPath $ScanRoot).Path
$findings=New-Object System.Collections.Generic.List[object]
$stats=@{files=0;archiveEntries=0;unreadable=0;pdfStreams=0}
$rules=@{
    'private-key'='-----BEGIN (?:RSA |EC |OPENSSH |DSA )?PRIVATE KEY-----'
    'credential-token'='\b(?:AKIA[A-Z0-9]{16}|gh[pousr]_[A-Za-z0-9]{30,}|github_pat_[A-Za-z0-9_]{40,}|sk-[A-Za-z0-9]{32,})\b'
    'credential-assignment'='(?i)(?:password|api[_-]?key|access[_-]?token|client[_-]?secret)\s*[=:]\s*["''][^"''\s]{12,}["'']'
    'developer-path'='(?i)(?:\b[A-Z]:[\\/][^\r\n"''<>]*|/(?:Users|home)/[^/\s"''<>]+/)'
    'email'='\b[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}\b'
}
$privateName=[Environment]::UserName
if($privateName.Length -ge 4){$rules['local-account-name']=[regex]::Escape($privateName)}
function Inspect-Text([string]$location,[string]$contents) {
    foreach($rule in $rules.Keys){
        $matches=[regex]::Matches($contents,$rules[$rule])
        foreach($match in $matches){
            $line=1+[regex]::Matches($contents.Substring(0,$match.Index),"`n").Count
            $findings.Add([pscustomobject]@{file=$location;line=$line;rule=$rule})
        }
    }
    foreach($match in [regex]::Matches($contents,'(?<![\d.])(?:\d{1,3}\.){3}\d{1,3}(?![\d.])')){
        $address=$null
        if([System.Net.IPAddress]::TryParse($match.Value,[ref]$address)){
            $bytes=$address.GetAddressBytes()
            if($bytes.Length -ne 4 -or $bytes[0] -eq 127 -or $match.Value -eq '0.0.0.0'){continue}
            # Documentation-only ranges (RFC 5737), version strings and masks are classified manually.
            $rule='ipv4-review'
            if(($bytes[0] -eq 192 -and $bytes[1] -eq 0 -and $bytes[2] -eq 2) -or ($bytes[0] -eq 198 -and $bytes[1] -eq 51 -and $bytes[2] -eq 100) -or ($bytes[0] -eq 203 -and $bytes[1] -eq 0 -and $bytes[2] -eq 113)){$rule='documentation-ipv4'}
            $findings.Add([pscustomobject]@{file=$location;line=(1+[regex]::Matches($contents.Substring(0,$match.Index),"`n").Count);rule=$rule})
        }
    }
}
function Inspect-Bytes([string]$location,[byte[]]$bytes){
    Inspect-Text $location ([Text.Encoding]::UTF8.GetString($bytes))
    # Windows PE metadata and resource strings are commonly UTF-16LE.
    if($location -match '\.(exe|dll|class)$'){Inspect-Text ($location+' [UTF16]') ([Text.Encoding]::Unicode.GetString($bytes))}
    if($location -match '\.pdf$'){
        $latin=[Text.Encoding]::GetEncoding(28591).GetString($bytes)
        foreach($stream in [regex]::Matches($latin,'(?s)/Filter\s*/FlateDecode.*?stream\r?\n(.*?)\r?\nendstream')){
            try{
                $packed=[Text.Encoding]::GetEncoding(28591).GetBytes($stream.Groups[1].Value)
                $memory=New-Object IO.MemoryStream(,$packed)
                $memory.Position=2
                $inflate=New-Object IO.Compression.DeflateStream($memory,[IO.Compression.CompressionMode]::Decompress)
                $reader=New-Object IO.StreamReader($inflate,[Text.Encoding]::UTF8)
                try{Inspect-Text ($location+' [decoded PDF stream]') $reader.ReadToEnd();$stats.pdfStreams++}finally{$reader.Dispose()}
            }catch{$stats.unreadable++}
        }
    }
}
foreach($file in Get-ChildItem -LiteralPath $scanBase -Force -Recurse -File){
    $relative=$file.FullName.Substring($scanBase.Length).TrimStart('\','/')
    if($relative -match '^\.git[\\/]'){continue}
    $stats.files++
    try{
        if($file.Extension -in '.jar','.zip','.jmod'){
            if($file.Extension -eq '.jmod'){Inspect-Bytes $relative ([IO.File]::ReadAllBytes($file.FullName));continue}
            $archive=[IO.Compression.ZipFile]::OpenRead($file.FullName)
            try{foreach($entry in $archive.Entries){
                if($entry.Length -gt 67108864){$stats.unreadable++;continue}
                $inputStream=$entry.Open();$memory=New-Object IO.MemoryStream
                try{$inputStream.CopyTo($memory);Inspect-Bytes ($relative+'!'+$entry.FullName) $memory.ToArray();$stats.archiveEntries++}
                finally{$inputStream.Dispose();$memory.Dispose()}
            }}finally{$archive.Dispose()}
        }elseif($file.Length -le 134217728){Inspect-Bytes $relative ([IO.File]::ReadAllBytes($file.FullName))}
        else{$stats.unreadable++}
    }catch{$stats.unreadable++} # No exceptions or matched values are emitted.
}
$result=[pscustomobject]@{statistics=$stats;findings=$findings;note='Redacted heuristic findings. Values are never emitted. Not a CVE scanner or proof of absence; compressed native images and obfuscated secrets need additional review.'}
$directory=Split-Path -Parent $Output
if($directory){New-Item -ItemType Directory -Force -Path $directory | Out-Null}
$result | ConvertTo-Json -Depth 6 | Set-Content -LiteralPath $Output -Encoding UTF8
Write-Output ('Security scan complete: files={0}; archive entries={1}; findings={2}; unreadable={3}. Redacted report saved.' -f $stats.files,$stats.archiveEntries,$findings.Count,$stats.unreadable)
