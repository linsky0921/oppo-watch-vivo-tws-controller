# 用 vivo TWS 4 官方设备图（model-120：case/left/right.png，取自 FLuoXue/VivoPodsManager 仓库）
# 合成手表 UI 用的 4 张状态图：都在盒里 / 两只都拿出 / 只拿出左耳 / 只拿出右耳
# 用法：pwsh tools/make_art.ps1 <model-120目录> <输出 drawable-nodpi 目录>
param(
    [string]$Src = "$env:TEMP\vivo_refs\VivoPodsManager\src\VivoPods.App\Assets\Devices\model-120",
    [string]$Out = (Join-Path (Split-Path $PSScriptRoot -Parent) 'res\drawable-nodpi')
)
Add-Type -AssemblyName System.Drawing
if (-not (Test-Path $Out)) { New-Item -ItemType Directory -Force -Path $Out | Out-Null }

$W = 620; $H = 360

function New-Canvas {
    $bmp = New-Object System.Drawing.Bitmap($W, $H, [System.Drawing.Imaging.PixelFormat]::Format32bppArgb)
    $g = [System.Drawing.Graphics]::FromImage($bmp)
    $g.Clear([System.Drawing.Color]::Transparent)
    $g.InterpolationMode = [System.Drawing.Drawing2D.InterpolationMode]::HighQualityBicubic
    $g.PixelOffsetMode = [System.Drawing.Drawing2D.PixelOffsetMode]::HighQuality
    $g.SmoothingMode = [System.Drawing.Drawing2D.SmoothingMode]::HighQuality
    return @($bmp, $g)
}

function Draw-Img($g, $img, [single]$x, [single]$y, [single]$w, [single]$h) {
    $dest = New-Object System.Drawing.RectangleF($x, $y, $w, $h)
    $g.DrawImage($img, $dest)
}

$case  = [System.Drawing.Image]::FromFile((Join-Path $Src 'case.png'))
$left  = [System.Drawing.Image]::FromFile((Join-Path $Src 'left.png'))
$right = [System.Drawing.Image]::FromFile((Join-Path $Src 'right.png'))

# 耳机盒在所有状态里保持同一位置/大小，方便切换时视觉稳定
$caseW = 300.0; $caseH = $caseW * $case.Height / $case.Width
$caseX = ($W - $caseW) / 2.0; $caseY = 58.0
# 单只耳机
$budH = 168.0; $budW = $budH * $left.Width / $left.Height
$budY = $H - $budH - 6.0
$leftX  = 42.0
$rw = $budH * $right.Width / $right.Height
$rightX = $W - $rw - 42.0

function Save($name, $drawLeft, $drawRight) {
    $pair = New-Canvas
    $bmp = $pair[0]; $g = $pair[1]
    Draw-Img $g $case $caseX $caseY $caseW $caseH
    if ($drawLeft)  { Draw-Img $g $left  $leftX  $budY $budW  $budH }
    if ($drawRight) { Draw-Img $g $right $rightX $budY $rw $budH }
    $g.Dispose()
    $bmp.Save((Join-Path $Out $name), [System.Drawing.Imaging.ImageFormat]::Png)
    $bmp.Dispose()
    Write-Host "saved $name"
}

Save 'art_both_out.png'      $true  $true
Save 'art_left_out.png'      $true  $false
Save 'art_right_out.png'     $false $true

# 都在盒里（连接后默认图）：用 vivo TWS 4 官方资源包 setting_connect/device_120.png（开盖 + 两只耳机在盒内，自带透明底）
$openSrc = Join-Path $env:TEMP 'vivo_refs\model_120_x\setting_connect\device_120.png'
if (Test-Path $openSrc) {
    $open = [System.Drawing.Image]::FromFile($openSrc)
    $pair = New-Canvas
    $bmp = $pair[0]; $g = $pair[1]
    $oh = 320.0
    $ow = $oh * $open.Width / $open.Height
    Draw-Img $g $open ((($W - $ow) / 2.0)) ((($H - $oh) / 2.0)) $ow $oh
    $g.Dispose()
    # 裁掉四周空白，保证画面占比与另外三张一致
    $minX = $W; $minY = $H; $maxX = 0; $maxY = 0
    for ($y = 0; $y -lt $H; $y += 2) {
        for ($x = 0; $x -lt $W; $x += 2) {
            if ($bmp.GetPixel($x, $y).A -gt 8) {
                if ($x -lt $minX) { $minX = $x }; if ($x -gt $maxX) { $maxX = $x }
                if ($y -lt $minY) { $minY = $y }; if ($y -gt $maxY) { $maxY = $y }
            }
        }
    }
    $pad = 10
    $minX = [Math]::Max(0, $minX - $pad); $minY = [Math]::Max(0, $minY - $pad)
    $maxX = [Math]::Min($W - 1, $maxX + $pad); $maxY = [Math]::Min($H - 1, $maxY + $pad)
    $outBmp = $bmp.Clone((New-Object System.Drawing.Rectangle($minX, $minY, ($maxX - $minX + 1), ($maxY - $minY + 1))),
        [System.Drawing.Imaging.PixelFormat]::Format32bppArgb)
    $outBmp.Save((Join-Path $Out 'art_in_case.png'), [System.Drawing.Imaging.ImageFormat]::Png)
    $outBmp.Dispose(); $bmp.Dispose(); $open.Dispose()
    Write-Host "saved art_in_case.png (open case, official)"
} else {
    Write-Host "WARN: open-case source not found: $openSrc"
}

$case.Dispose(); $left.Dispose(); $right.Dispose()