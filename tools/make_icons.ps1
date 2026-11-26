# Draws the app icons (192, 512, maskable 512) with System.Drawing.
Add-Type -AssemblyName System.Drawing
$root = Split-Path -Parent $PSScriptRoot
$dir = Join-Path $root "icons"
New-Item -ItemType Directory -Force $dir | Out-Null

function Draw-Icon([int]$size, [string]$path, [bool]$maskable) {
  $bmp = New-Object System.Drawing.Bitmap $size, $size
  $g = [System.Drawing.Graphics]::FromImage($bmp)
  $g.SmoothingMode = 'AntiAlias'; $g.TextRenderingHint = 'AntiAliasGridFit'
  $rect = New-Object System.Drawing.Rectangle 0, 0, $size, $size
  $c1 = [System.Drawing.Color]::FromArgb(19,163,160); $c2 = [System.Drawing.Color]::FromArgb(33,63,147)
  $grad = New-Object System.Drawing.Drawing2D.LinearGradientBrush $rect, $c1, $c2, 45
  if ($maskable) { $g.FillRectangle($grad, $rect) }
  else {
    $r = [int]($size * 0.22); $gp = New-Object System.Drawing.Drawing2D.GraphicsPath
    $gp.AddArc(0,0,$r*2,$r*2,180,90); $gp.AddArc($size-$r*2,0,$r*2,$r*2,270,90)
    $gp.AddArc($size-$r*2,$size-$r*2,$r*2,$r*2,0,90); $gp.AddArc(0,$size-$r*2,$r*2,$r*2,90,90); $gp.CloseFigure()
    $g.FillPath($grad, $gp)
  }
  $s = if ($maskable) { $size * 0.78 } else { $size }
  $o = ($size - $s) / 2
  # bubble 1 (white)
  $w = [System.Drawing.Brushes]::White
  $b1 = New-Object System.Drawing.RectangleF ($o + $s*0.12), ($o + $s*0.16), ($s*0.50), ($s*0.38)
  $g.FillEllipse($w, $b1)
  $tail1 = @( (New-Object System.Drawing.PointF ($o+$s*0.20), ($o+$s*0.46)), (New-Object System.Drawing.PointF ($o+$s*0.14), ($o+$s*0.62)), (New-Object System.Drawing.PointF ($o+$s*0.32), ($o+$s*0.50)) )
  $g.FillPolygon($w, $tail1)
  # bubble 2 (saffron)
  $sf = New-Object System.Drawing.SolidBrush ([System.Drawing.Color]::FromArgb(240,181,90))
  $b2 = New-Object System.Drawing.RectangleF ($o + $s*0.38), ($o + $s*0.44), ($s*0.50), ($s*0.38)
  $g.FillEllipse($sf, $b2)
  $tail2 = @( (New-Object System.Drawing.PointF ($o+$s*0.80), ($o+$s*0.74)), (New-Object System.Drawing.PointF ($o+$s*0.86), ($o+$s*0.90)), (New-Object System.Drawing.PointF ($o+$s*0.68), ($o+$s*0.78)) )
  $g.FillPolygon($sf, $tail2)
  # letters
  $fmt = New-Object System.Drawing.StringFormat; $fmt.Alignment = 'Center'; $fmt.LineAlignment = 'Center'
  $fmt.FormatFlags = [System.Drawing.StringFormatFlags]::DirectionRightToLeft
  $font = New-Object System.Drawing.Font "Tahoma", ([float]($s*0.20)), ([System.Drawing.FontStyle]::Bold), ([System.Drawing.GraphicsUnit]::Pixel)
  $teal = New-Object System.Drawing.SolidBrush ([System.Drawing.Color]::FromArgb(11,127,131))
  $navy = New-Object System.Drawing.SolidBrush ([System.Drawing.Color]::FromArgb(43,26,0))
  $g.DrawString([string][char]0x0639, $font, $teal, $b1, $fmt)   # ع
  $g.DrawString([string][char]0x0641, $font, $navy, $b2, $fmt)   # ف
  $bmp.Save($path, [System.Drawing.Imaging.ImageFormat]::Png)
  $g.Dispose(); $bmp.Dispose()
}
Draw-Icon 192 (Join-Path $dir "icon-192.png") $false
Draw-Icon 512 (Join-Path $dir "icon-512.png") $false
Draw-Icon 512 (Join-Path $dir "maskable-512.png") $true
"icons written to $dir"
