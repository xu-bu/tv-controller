$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Drawing

. (Join-Path $PSScriptRoot 'make-icon-functions.ps1')

$targets = @{
    'StoreLogo.png'          = 50
    'Square44x44Logo.png'    = 44
    'Square150x150Logo.png'  = 150
    'Wide310x150Logo.png'    = 310
    'SplashScreen.png'       = 620
}

foreach ($name in $targets.Keys) {
    $size = $targets[$name]
    if ($name -eq 'Wide310x150Logo.png' -or $name -eq 'SplashScreen.png') {
        $height = if ($name -eq 'SplashScreen.png') { 300 } else { 150 }
        $bmp = New-Object System.Drawing.Bitmap($size, $height, [System.Drawing.Imaging.PixelFormat]::Format32bppArgb)
        $g = [System.Drawing.Graphics]::FromImage($bmp)
        $g.Clear([System.Drawing.Color]::Transparent)
        $icon = New-IconBitmap ([Math]::Min($size, $height))
        $x = [int](($size - $icon.Width) / 2)
        $y = [int](($height - $icon.Height) / 2)
        $g.DrawImage($icon, $x, $y)
        $g.Dispose()
        $icon.Dispose()
    } else {
        $bmp = New-IconBitmap $size
    }
    $bmp.Save((Join-Path $PSScriptRoot $name), [System.Drawing.Imaging.ImageFormat]::Png)
    $bmp.Dispose()
    "wrote $name"
}
