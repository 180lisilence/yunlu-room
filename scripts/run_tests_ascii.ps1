# 云麓空间 本机单测标准跑法（固化旁路）
#
# 根因：工程目录含非 ASCII 字符「9-云麓空间」。AGP 8.7.3 / Gradle 8.9 的 TestWorker
# 在 fork 测试 JVM 时，classpath 上的中文路径解析失败，表现为测试类
# ClassNotFoundException（编译产物 .class 实际已正常输出、javap 可读）。
# 在源码目录直接跑 `gradle :app:testReleaseUnitTest` 必现该故障。
#
# 旁路：通过纯 ASCII junction 指向 src_ascii，从 junction 路径执行 Gradle，
# 使测试 classpath 全程为 ASCII 路径。已验证全量 66 用例通过、0 失败 0 错误。
#
# 用法：在本机 PowerShell 直接运行本脚本即可；junction 缺失会自动重建。

$ErrorActionPreference = "Stop"

$Target = "E:\new-address\9-云麓空间\src_ascii"
$Link   = "E:\new-address\yl_ascii"
$Java   = "E:\tool\java"
$Gradle = "E:\tool\gradle-8.9\bin\gradle.bat"

if (-not (Test-Path $Link)) {
    cmd /c mklink /J "$Link" "$Target" | Out-Null
}

$env:JAVA_HOME = $Java
$env:PATH = "$Java\bin;$env:PATH"
Set-Location $Link

& $Gradle ":app:testReleaseUnitTest" "--console=plain"
exit $LASTEXITCODE
