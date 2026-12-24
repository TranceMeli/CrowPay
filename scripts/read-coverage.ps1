param([Parameter(Mandatory)][string]$Path)
$ErrorActionPreference = 'Stop'
if (!(Test-Path -LiteralPath $Path)) { return }

function Read-JacocoCounters([System.Xml.XmlElement]$Element) {
    $values = @{}
    foreach ($counter in $Element.SelectNodes('./counter')) {
        $type = $counter.GetAttribute('type')
        if ($type -notin 'LINE','BRANCH','METHOD','CLASS') { continue }
        $covered = [int]$counter.GetAttribute('covered')
        $missed = [int]$counter.GetAttribute('missed')
        $values[$type] = @{ covered = $covered; total = $covered + $missed }
    }
    return $values
}

# JaCoCo declares a report DTD. Read counters without resolving external resources.
$settings = [System.Xml.XmlReaderSettings]::new()
$settings.DtdProcessing = [System.Xml.DtdProcessing]::Ignore
$settings.XmlResolver = $null
$reader = [System.Xml.XmlReader]::Create($Path, $settings)
$doc = [System.Xml.XmlDocument]::new()
$doc.XmlResolver = $null
try { $doc.Load($reader) } finally { $reader.Dispose() }
$packages = foreach ($package in $doc.SelectNodes('/report/package')) {
    $name = $package.GetAttribute('name')
    $classes = foreach ($class in $package.SelectNodes('./class')) {
        $line = (Read-JacocoCounters $class)['LINE']
        if ($line.total -gt $line.covered) {
            @{ name = $class.GetAttribute('name').Split('/')[-1]; missed = $line.total - $line.covered; total = $line.total }
        }
    }
    @{ name = $name; counters = Read-JacocoCounters $package; gaps = @($classes) }
}
@{ counters = Read-JacocoCounters $doc.DocumentElement; packages = @($packages) }
