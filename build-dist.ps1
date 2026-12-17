#Requires -Version 5.1
<#
.SYNOPSIS
    构建 Wuwa Rotation Helper 的 Windows 免安装分发包（zip）。

.DESCRIPTION
    1. mvn -o clean package -Pdist  生成 target\<app.binary>.jar（默认 WuwaRotationHelper）
       （-Pdist 让 templates/ 不进 jar，改由包内 templates\ 目录提供）
       注意：templates/ 下的图片素材由本地维护、不提交到仓库（meta/ 档案 JSON 已入库）；
       前端产物 src\main\resources\static\index.html
       也需本地已生成（打包脚本会跳过前端构建，但会先检查该文件是否存在）。
    2. 组装 dist\<app.binary>-<版本>-win64\ ：
         <app.binary>.jar / jre\ / templates\ / config\ / rotations\ /
         LICENSE / NOTICE / 使用说明.txt / 启动.bat
       不再生成 exe，统一由「启动.bat」用包内 JRE 运行 jar。
    3. 只打成 dist\<app.binary>-<版本>-win64.zip（zip 内含同名根目录，解压即用）

.PARAMETER Version
    包版本号，默认从 pom.xml 的 <version> 读，去掉 -SNAPSHOT。

.PARAMETER JreHome
    JRE 所在目录（必须含 bin\javaw.exe）。默认取 $env:JAVA_HOME\jre（JDK8 自带）
    或 $env:JAVA_HOME。

.PARAMETER SkipBuild
    跳过 Maven 构建，直接用已有的 target\ 产物重新打包（改说明/换 JRE 时省时间）。

.PARAMETER NoZip
    只组装目录，不生成 zip。

.EXAMPLE
    .\build-dist.ps1

.EXAMPLE
    .\build-dist.ps1 -SkipBuild -JreHome 'C:\Java\jre1.8.0_431'
#>
[CmdletBinding()]
param(
    [string]$Version = '',
    [string]$JreHome = '',
    [string]$Mvn = '',
    [switch]$SkipBuild,
    [switch]$NoZip,
    # 组装目录的父目录。默认 dist；当 dist\包名 正被运行中的程序占用
    # （例如用户正开着 jar 测试）时，可指到别的目录先打包。
    [string]$PkgRoot = ''
)

$ErrorActionPreference = 'Stop'
$root = $PSScriptRoot
Set-Location $root

function Write-Step($msg) { Write-Host "`n=== $msg ===" -ForegroundColor Cyan }

# ---------------------------------------------------------------- 版本号
# 用 XML 解析，不要用正则匹配相邻的 <artifactId> 和 <version>：
# 两者之间夹一行注释或换行就会匹配失败（改 pom 注释时踩过）。
$pomXml = New-Object System.Xml.XmlDocument
$pomXml.Load((Join-Path $root 'pom.xml'))
if (-not $Version) {
    $versionNode = $pomXml.SelectSingleNode("/*[local-name()='project']/*[local-name()='version']")
    if (-not $versionNode -or -not $versionNode.InnerText.Trim()) { throw '无法从 pom.xml 解析版本号，请用 -Version 显式指定' }
    $Version = $versionNode.InnerText.Trim() -replace '-SNAPSHOT$', ''
}
# jar 的基名，跟 pom 的 properties/app.binary 保持一致
$binaryNode = $pomXml.SelectSingleNode("/*[local-name()='project']/*[local-name()='properties']/*[local-name()='app.binary']")
$binary = if ($binaryNode -and $binaryNode.InnerText.Trim()) { $binaryNode.InnerText.Trim() } else { 'WuwaRotationHelper' }
$pkgName = "$binary-$Version-win64"
Write-Host "版本: $Version   包名: $pkgName   jar: $binary.jar"

$jar = Join-Path $root "target\$binary.jar"

# templates/ 下的图片素材是本地维护的（.gitignore 已忽略，meta/ 档案 JSON 在仓库中）；
# 打包前先确认目录存在，避免新 clone 静默打出缺素材的包。
$templatesSrc = Join-Path $root 'src\main\resources\templates'
if (-not (Test-Path -LiteralPath $templatesSrc)) {
    throw "缺少本地模板目录: $templatesSrc（图片素材不提交到仓库，请先补齐本地备份/发布包中的 templates 后再打包）"
}

# ---------------------------------------------------------------- 构建
if (-not $SkipBuild) {
    Write-Step 'Maven 构建 (offline, -Pdist, 跳过前端与测试)'
    $staticIndex = Join-Path $root 'src\main\resources\static\index.html'
    if (-not (Test-Path -LiteralPath $staticIndex)) {
        throw "缺少前端构建产物: $staticIndex。请先执行一次完整构建（不要加 -Dfrontend.skip=true）生成前端页面，或补齐 static/ 后再打包。"
    }
    if (-not $Mvn) {
        $mvnCmd = Get-Command 'mvn.cmd' -ErrorAction SilentlyContinue
        if (-not $mvnCmd) { $mvnCmd = Get-Command 'mvn' -ErrorAction SilentlyContinue }
        if (-not $mvnCmd) { throw '找不到 Maven（mvn.cmd/mvn），请安装并加入 PATH，或用 -Mvn 指定完整路径' }
        $Mvn = $mvnCmd.Source
    }
    if (-not (Test-Path -LiteralPath $Mvn)) { throw "找不到 Maven: $Mvn（可用 -Mvn 指定）" }
    # 参数用数组逐个传：PowerShell 会把 -Dxxx.yyy=1 里的点当成参数分隔拆开
    & $Mvn @('-o', '-B', 'clean', 'package', '-Pdist', '-Dfrontend.skip=true', '-DskipTests')
    if ($LASTEXITCODE -ne 0) { throw "Maven 构建失败 (exit $LASTEXITCODE)" }
}

if (-not (Test-Path -LiteralPath $jar)) { throw "缺少产物: $jar（先跑一次完整构建）" }

# 保险：确认 templates/ 没被打进 jar（打进去会导致外部覆盖失效 + 体积翻倍）
$jarTool = if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME 'bin\jar.exe' } else { '' }
if ($jarTool -and (Test-Path -LiteralPath $jarTool)) {
    $hit = & $jarTool tf $jar | Select-String -SimpleMatch 'BOOT-INF/classes/templates/'
    if ($hit) { throw "jar 里仍有 templates/，构建时忘记加 -Pdist 了？" }
}

# ---------------------------------------------------------------- 找 JRE
Write-Step '定位 JRE'
$candidates = @()
if ($JreHome) { $candidates += $JreHome }
if ($env:JAVA_HOME) {
    $candidates += (Join-Path $env:JAVA_HOME 'jre')   # JDK8 的运行时子目录
    $candidates += $env:JAVA_HOME
}

$jreSrc = $null
foreach ($c in $candidates) {
    if ($c -and (Test-Path -LiteralPath (Join-Path $c 'bin\javaw.exe'))) { $jreSrc = (Resolve-Path -LiteralPath $c).Path; break }
}
if (-not $jreSrc) {
    throw "找不到可用的 64 位 JRE（需含 bin\javaw.exe）。候选: $($candidates -join ' | ')；请设置 JAVA_HOME 或用 -JreHome 指定"
}
$javawVer = ''
$eap = $ErrorActionPreference
$ErrorActionPreference = 'Continue'   # java -version 往 stderr 写，PS 会当成错误抛
try {
    $verOut = & (Join-Path $jreSrc 'bin\java.exe') -version 2>&1
    $javawVer = @($verOut) -join ' '
} finally { $ErrorActionPreference = $eap }
$javawVer = ($javawVer -replace '\s+', ' ').Trim()
Write-Host "JRE 来源: $jreSrc"
Write-Host "java -version: $javawVer"

# ---------------------------------------------------------------- 组装目录
$distRoot = Join-Path $root 'dist'
$stageRoot = if ($PkgRoot) { Join-Path $root $PkgRoot } else { $distRoot }
$pkgDir = Join-Path $stageRoot $pkgName
Write-Step "组装 $pkgDir"
if (Test-Path -LiteralPath $pkgDir) { Remove-Item -LiteralPath $pkgDir -Recurse -Force }
New-Item -ItemType Directory -Path $pkgDir -Force | Out-Null

Copy-Item -LiteralPath $jar -Destination (Join-Path $pkgDir "$binary.jar")
# AGPL-3.0 要求随二进制一并分发许可证全文
Copy-Item -LiteralPath (Join-Path $root 'LICENSE') -Destination (Join-Path $pkgDir 'LICENSE')
# §7 附加条款（署名保留 / 名称与图标不授权）写在本文件中
Copy-Item -LiteralPath (Join-Path $root 'NOTICE') -Destination (Join-Path $pkgDir 'NOTICE')

function Invoke-Robocopy($src, $dst, $what) {
    Write-Host "  复制 $what ..."
    robocopy $src $dst /E /XD '.idea' /NFL /NDL /NJH /NJS /NP /R:2 /W:2 | Out-Null
    if ($LASTEXITCODE -ge 8) { throw "robocopy 失败 ($what, exit $LASTEXITCODE)" }
    $global:LASTEXITCODE = 0
}

Invoke-Robocopy $jreSrc (Join-Path $pkgDir 'jre') 'jre'
Invoke-Robocopy $templatesSrc (Join-Path $pkgDir 'templates') 'templates'

# 程序运行时从包根目录读取 config\ 和 rotations\，把模板里的初始文件一并放进包里：
# config\match-cases.json、rotations\*.json，避免首次启动缺少这些必要文件。
foreach ($seedDir in @('config', 'rotations')) {
    $seedSrc = Join-Path $root "src\main\resources\templates\$seedDir"
    if (-not (Test-Path -LiteralPath $seedSrc)) { throw "缺少模板初始目录: $seedSrc" }
    $seedDst = Join-Path $pkgDir $seedDir
    New-Item -ItemType Directory -Path $seedDst -Force | Out-Null
    Invoke-Robocopy $seedSrc $seedDst $seedDir
}

# ---------------------------------------------------------------- 使用说明
Write-Step '生成使用说明.txt'
$readme = @"
Wuwa Rotation Helper $Version  (Windows 64 位免安装版)
作者：Laniakea（GitHub @Spica-39）
==================================================

声明
--------------------------------------------------
  · 纯屏幕画面识别：只截屏做图像匹配，不读游戏内存、不注入 DLL、
    不修改游戏文件（类 OBS/ACT 原理）。
  · 完全免费且开源：官方发布不收取任何费用，作者未提供付费授权或商业支持；
    若你是付费获得的请向卖家退款。代码以 AGPL-3.0 发布，可自由使用、修改、
    再分发（也允许商业使用与分发；协议全文见同目录 LICENSE 文件，源码：
    https://github.com/Spica-39/wuwa-rotation-helper）。
  · 使用建议：本项目主要用于学习 Java、OpenCV 图像识别与桌面/Web UI 开发，
    作者不建议用于商业或营利用途；该建议不构成对 AGPL-3.0 许可的额外限制。
  · 名称与修改版：项目名称、Logo 和图标不在 AGPL 授权范围内；修改版请更换
    名称与图标，注明"基于 Wuwa Rotation Helper 修改"，并保留版权声明与 NOTICE 文件。
  · 第三方素材与商标：《鸣潮》/ Wuthering Waves 及其角色、游戏图像、图标、名称
    和相关商标归库洛游戏及相关权利人所有，不属于本项目 AGPL 许可范围；相关
    素材仅用于画面识别与兼容性用途。
  · 封号风险：使用第三方工具可能违反游戏用户协议，存在账号被处罚或封禁
    的风险，请了解风险后自行决定是否使用。
  · 本项目与《鸣潮》官方及库洛游戏无任何关联。

一、怎么用
  1. 把整个 $pkgName 文件夹解压到硬盘上任意位置（不要放在 C:\ 根目录、
     也不要放进 C:\Program Files\ —— 那里没有写权限，程序建不了 config 等目录）。
     推荐：D:\WuwaRotationHelper\ 或 桌面\WuwaRotationHelper\

     >> 建议用 7-Zip / Bandizip 解压（右键压缩包 -> 7-Zip -> 提取到 "..."）。
        用 Windows 自带的"全部解压缩"会把"来自 Internet"的标记一起传给
        文件，第一次启动可能弹"Windows 已保护你的电脑"或安全提示。
        用 7-Zip 解压不会带这个标记，可以直接双击运行。

  2. 双击「启动.bat」启动程序。启动器会先清掉 $binary.jar 与
     jre\bin\javaw.exe 的下载标记，再用包内 JRE 运行 jar。
     启动时会短暂闪过一个命令行窗口，随后自动关闭，不是程序窗口。
     首次启动约需 5~15 秒，随后会自动打开浏览器配置面板
     http://127.0.0.1:18080
     如果双击「启动.bat」本身弹出"Windows 已保护你的电脑"，看第三部分第一条。
     如果启动后托盘里没有图标，先看第三部分最后一条：多半是解压出来的
     jre 文件带了"低完整性"标签（重新解压一次即可）。此时悬浮窗会自动
     切成可点击，右键悬浮窗能打开同样的菜单。
  3. 关闭：右键任务栏托盘图标 -> 退出。
     如果托盘区找不到图标（被系统折叠到"^"里，或被安全软件挡住），
     可以直接在悬浮窗上点右键 —— 菜单项和托盘里完全一样；
     也可以用浏览器打开 http://127.0.0.1:18080/api/system/quit 退出。

  不需要安装 Java、Node 或任何运行库 —— 包里的 jre\ 就是运行时。
  启动.bat、$binary.jar 和 jre\ 必须放在同一层目录，不要单独移动。

二、目录说明（都在程序目录下）
  config\        配置（JSON）。包内已带 match-cases.json；其余文件会在首次运行/保存时生成。
  logs\          运行日志 wuwa-rotation-helper.log，出问题先看这里。
  rotations\     技能循环配置（*.json）。包内已带初始轴文件。
  debug-output\  调试截图，平时为空。
  runtime\       程序自己的临时目录（Tomcat 工作区、解压出来的 OpenCV dll）。
                 启动时自动清 7 天前的残留，也可以随手删；不要设成只读。

三、常见问题
  * 第一次双击时弹出"Windows 已保护你的电脑 / 发布者未知"
    这是 SmartScreen 的默认行为：zip 是从网上下载的，用 Windows 自带的
    "全部解压缩"会把"来自 Internet"的标记传到文件；而包内的 javaw.exe
    没有买代码签名证书，Windows 无法验证发布者是谁。不是病毒，也不影响使用。
    （用 7-Zip / Bandizip 解压就不会带这个标记，也就不会弹框。）
    已经弹了的话，两种处理方式任选一种：

      (A) 在提示框里点"更多信息" -> "仍要运行"（弹的是 启动.bat 或 javaw.exe 都适用）；
      (B) 右键被拦的文件 -> 属性 -> 勾选最下方的"解除锁定" -> 确定。
    之后重新双击「启动.bat」即可；它会自动清掉 jar 和 javaw.exe 的下载标记。

    处理过一次后，同一台电脑上的这份文件就不会再问了。
    想彻底不出现这个框，只能买代码签名证书（EV 证书能立即获得信任，
    个人开发者一年约 100 欧元起）；图标和版本信息只能改善观感，消不掉它。
  * 杀毒软件报毒 / 拦截
    本程序未做代码签名，且 OpenCV 会在临时目录释放 dll，容易被误判。
    如被拦截：把整个文件夹加入杀软信任区，或选择"仍要运行"。
  * 双击没反应 / 一闪而过
    1) 确认是 64 位 Windows（本包不支持 32 位系统）；
    2) 看 logs\wuwa-rotation-helper.log 最后几行；
    3) 极少数精简版系统缺 VC++ 运行库，装一次
       "Microsoft Visual C++ 2015-2022 Redistributable (x64)" 即可。
  * 任务栏托盘里没有图标
    Windows 会先把新程序的图标折叠进任务栏的"^"展开区，点开看一眼。
    还是没有的话，直接在悬浮窗上点右键：菜单和托盘完全一样。
    程序发现托盘注册不成功时，会自动把悬浮窗切成可点击（平时是鼠标穿透），
    所以右键一定能打开；托盘正常时悬浮窗仍然穿透，不挡游戏操作。
    也可以打开 http://127.0.0.1:18080/api/system/status，
    看 traySupported / trayRegistered 的真实值（程序启动时会自己向 Windows 验证一次）；
    页面上还有「Try it out」按钮可以调用 POST /api/system/tray-retry，让程序重注册一次托盘图标。
    某些受限环境（沙箱、企业管控系统、组策略）会禁止程序注册托盘图标，
    日志里能看到"Windows 接受注册: false"；不影响识图和轴执行。
  * 托盘里没有图标（日志里能看到"Windows 接受注册: false"）
    这不是代码问题，是 Windows 的「强制完整性控制」：
      · 低完整性(Low IL)进程不能向任务栏发"注册图标"的消息 —— 资源管理器
        是中完整性，UIPI 会直接拒绝（ERROR_ACCESS_DENIED）；而 Java 的
        SystemTray.add() 不检查这个返回值，所以程序以为成功了，日志里也
        不报错 —— 这就是"看起来一切正常、就是没图标"的原因。
      · 决定进程完整性级别的，除了启动它的父进程，还有 javaw.exe 文件自身
        携带的"完整性标签"：磁盘上的 javaw.exe 被标成 Low，从它启动的进程
        会被压到 Low，哪怕你是从资源管理器双击的。
    这种标签通常来自：文件由低权限工具生成或解压（某些打包脚本、沙箱、
    远程控制软件），或从被降权的环境里复制出来。判断方法（cmd 里执行）：
        icacls "<解压目录>\jre\bin\javaw.exe"
    末尾出现 "Mandatory Label\Low Mandatory Level" 就是它。
    解决（任选其一）：
        (1) 重新解压一次 —— 正常解压出来的文件是中完整性，最省事；
        (2) 用管理员身份执行：
            icacls "<解压目录>" /setintegritylevel (OI)(CI)Medium /T /C
        (3) 确认现状：浏览器打开
            http://127.0.0.1:18080/api/system/status
            integrityLevel 显示"低(Low)"即命中本条；此时悬浮窗会自动切成
            可点击，右键悬浮窗同样能打开菜单，不影响识图和轴执行。
    注：zip 不保存 NTFS 完整性标签，所以别人解压你的包不会继承这个
    问题；打包脚本最后也会尝试把产物标签归一化成 Medium。
  * 浏览器打不开配置面板
    (1) 端口 18080 被占用：关掉占用它的程序，或改 config 里的端口配置；
    (2) 程序已退出：看托盘图标是否还在。
  * 想确认用的是不是包里的 Java
    任务管理器 -> 详细信息 -> 找 javaw.exe -> 右键"打开文件所在位置"，
    路径应指向本文件夹下的 jre\bin\javaw.exe。

四、升级
  直接用新版文件覆盖旧文件即可（至少替换 $binary.jar 和 启动.bat），
  config\、templates\、jre\ 不用动。

五、卸载
  整个文件夹删掉即可。程序不写注册表、不装服务。
"@
$readmePath = Join-Path $pkgDir '使用说明.txt'
[System.IO.File]::WriteAllText($readmePath, ($readme -replace "`r?`n", "`r`n"), (New-Object System.Text.UTF8Encoding($true)))

# ---------------------------------------------------------------- 启动.bat
# 作用：
#   1. 清掉 jar 与 jre\bin\javaw.exe 的下载标记（Zone.Identifier），绕开 SmartScreen；
#   2. 直接用包内 javaw 运行 jar。
# 背景：以前打包还会带一个 exe，且极少数机器上双击 exe 会以「低完整性」进程启动
# （父进程降权），这种身份无法注册托盘图标；由 cmd 拉起 javaw 时通常是中完整性。
# 用 javaw（不是 java）所以启动后不会留控制台窗口。
# 内容保持纯 ASCII、用 GBK 写盘，避免 cmd 控制台乱码。
$bat = @"
@echo off
setlocal
cd /d "%~dp0"
powershell -NoProfile -ExecutionPolicy Bypass -Command "Unblock-File -LiteralPath '%~dp0$binary.jar'; Unblock-File -LiteralPath '%~dp0jre\bin\javaw.exe'" >nul 2>&1
start "" "%~dp0jre\bin\javaw.exe" -jar "%~dp0$binary.jar"
"@
$batPath = Join-Path $pkgDir '启动.bat'
[System.IO.File]::WriteAllText($batPath, ($bat -replace "`r?`n", "`r`n"), [System.Text.Encoding]::GetEncoding(936))

# ------------------------------------------- 完整性标签归一化 + 自检
# 背景：NTFS 的「完整性标签」(SACL 里的 Mandatory Label) 会决定从该文件
# 启动的进程的完整性级别 —— 被标成 Low 的 javaw.exe 会让程序以低完整性
# 运行，而低完整性进程无法向资源管理器（中完整性）注册托盘图标
# （UIPI 拒绝，ERROR_ACCESS_DENIED），JDK 又不检查这个返回值。
# 由低权限工具（沙箱、远程控制软件、部分打包脚本）生成的文件会带 Low 标签。
# zip 不保存 SACL，所以用户解压出来的文件一般是 Medium；这里把构建产物
# 本身也归一化，避免有人直接拿文件夹去跑时踩坑。
Write-Step '检查完整性标签'
$prevEap = $ErrorActionPreference
$ErrorActionPreference = 'Continue'
try {
    $probeExe = Join-Path $pkgDir 'jre\bin\javaw.exe'
    $probeLine = (& icacls $probeExe 2>&1 | Select-String 'Mandatory Label' | Select-Object -First 1)
    if ($probeLine) {
        Write-Host "  jre\bin\javaw.exe -> $($probeLine.ToString().Trim())"
    }
    if ($probeLine -and $probeLine -match 'Low Mandatory') {
        Write-Host '  产物带 Low 标签，尝试归一化为 Medium ...' -ForegroundColor DarkYellow
        & icacls $pkgDir /setintegritylevel '(OI)(CI)Medium' /T /C /Q 2>&1 | Out-Null
        if ($LASTEXITCODE -ne 0) {
            Write-Host '  跳过：修改 SACL 需要管理员权限。zip 不保存这个标签，发布不受影响；' -ForegroundColor DarkYellow
            Write-Host '  只有"直接运行这个文件夹"才可能没托盘图标，届时重新解压或用 icacls 修复。' -ForegroundColor DarkYellow
        } else {
            Write-Host '  已归一化为 Medium'
        }
    } elseif (-not $probeLine) {
        Write-Host '  读取标签失败，已跳过（不影响打包）' -ForegroundColor DarkYellow
    }
} catch {
    Write-Host "  标签检查失败，已跳过: $($_.Exception.Message)" -ForegroundColor DarkYellow
} finally {
    $ErrorActionPreference = $prevEap
    $global:LASTEXITCODE = 0
}

# ---------------------------------------------------------------- 打 zip
if (-not $NoZip) {
    $zipPath = Join-Path $distRoot "$pkgName.zip"
    Write-Step "压缩 $zipPath"
    if (Test-Path -LiteralPath $zipPath) { Remove-Item -LiteralPath $zipPath -Force }
    # 旧版脚本会额外生成 .7z；发布只需要一个 zip，顺手清掉同版本的残留
    $legacy7z = [System.IO.Path]::ChangeExtension($zipPath, '.7z')
    if (Test-Path -LiteralPath $legacy7z) {
        Remove-Item -LiteralPath $legacy7z -Force
        Write-Host "  已清理旧产物: $legacy7z"
    }
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    [System.IO.Compression.ZipFile]::CreateFromDirectory(
        $pkgDir, $zipPath,
        [System.IO.Compression.CompressionLevel]::Optimal,
        $true)   # includeBaseDirectory -> zip 里有 WuwaRotationHelper-x-win64\ 根目录
}

# ---------------------------------------------------------------- 报告
Write-Step '完成'
$dirSize = (Get-ChildItem -LiteralPath $pkgDir -Recurse -File | Measure-Object Length -Sum).Sum
Write-Host ("目录: {0}  ({1:N0} MB)" -f $pkgDir, ($dirSize / 1MB))
if (-not $NoZip) {
    $z = Get-Item -LiteralPath $zipPath
    Write-Host ("压缩包: {0}  ({1:N0} MB)" -f $z.FullName, ($z.Length / 1MB))
}
Write-Host @"

发布提示：
  * 只发 zip 这一种包即可，GitHub Releases 的 Windows 附件通常就是 zip。
  * 在发布页写上"用 7-Zip 解压"，能避免大部分 SmartScreen 提示。
  * 建议同时附上 SHA256 和 VirusTotal 查毒链接，装机用户会看这个。

自测建议（在本机）：
  1. 解压 zip 到 D:\tmp\ 之类的新目录；
  2. 临时清空 JAVA_HOME/PATH 里的 java，再双击「启动.bat」；
  3. Get-Process javaw | Select-Object Path   -> 应指向 <解压目录>\jre\bin\javaw.exe
  4. 浏览器开 http://127.0.0.1:18080 ，确认 config\match-cases.json 与 rotations\ 初始轴可用、overlay 正常。
"@ -ForegroundColor DarkGray
