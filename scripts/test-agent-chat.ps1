# ============================================================
# 一键命令行对话测试脚本（连接真实本地后端 + 真实 DeepSeek）
# 用法：先在另一终端启动后端（设置好 DEEPSEEK_API_KEY），然后运行：
#   .\scripts\test-agent-chat.ps1
# ============================================================

param(
    [string]$BaseUrl = "http://localhost:8080",
    [string]$UserId = "seed-user-001",
    [string]$Password = "123456"
)

[Console]::OutputEncoding = [System.Text.Encoding]::UTF8
[Console]::InputEncoding  = [System.Text.Encoding]::UTF8

Write-Host "1. 正在登录账号 [$UserId] ..." -ForegroundColor Cyan
try {
    $loginResp = Invoke-RestMethod -Method Post -Uri "$BaseUrl/doLogin?userId=$UserId&password=$Password"
} catch {
    Write-Host "连接后端失败，请先启动 Spring Boot（确保已设置 DEEPSEEK_API_KEY）：" -ForegroundColor Red
    Write-Host '  $env:DEEPSEEK_API_KEY="你的key"; .\mvnw.cmd spring-boot:run' -ForegroundColor Yellow
    exit 1
}

if ($loginResp.code -ne 200 -or -not $loginResp.data) {
    Write-Host "登录失败：$($loginResp | ConvertTo-Json -Compress)" -ForegroundColor Red
    exit 1
}

$token = $loginResp.data
Write-Host "登录成功！现在可以直接输入你的学习/复习问题（输入 exit 退出，clear 清空历史）。" -ForegroundColor Green

Add-Type -AssemblyName System.Net.Http
$httpClient = [System.Net.Http.HttpClient]::new()
$httpClient.Timeout = [TimeSpan]::FromSeconds(120)

$history = [System.Collections.ArrayList]::new()

while ($true) {
    Write-Host ""
    $inputMsg = Read-Host "你"
    if ([string]::IsNullOrWhiteSpace($inputMsg)) { continue }
    if ($inputMsg -eq "exit") { break }
    if ($inputMsg -eq "clear") {
        $history.Clear()
        Write-Host "[已清空本轮对话历史]" -ForegroundColor DarkGray
        continue
    }

    $payload = @{
        message = $inputMsg
        history = @($history)
    } | ConvertTo-Json -Depth 5 -Compress

    $request = [System.Net.Http.HttpRequestMessage]::new([System.Net.Http.HttpMethod]::Post, "$BaseUrl/agent/study")
    $request.Headers.Add("satoken", $token)
    $request.Content = [System.Net.Http.StringContent]::new($payload, [System.Text.Encoding]::UTF8, "application/json")

    $response = $httpClient.SendAsync($request, [System.Net.Http.HttpCompletionOption]::ResponseHeadersRead).GetAwaiter().GetResult()
    $contentType = if ($response.Content.Headers.ContentType) { $response.Content.Headers.ContentType.MediaType } else { "" }

    if ($contentType -ne "text/event-stream") {
        $rawJson = $response.Content.ReadAsStringAsync().GetAwaiter().GetResult()
        Write-Host "[预检返回] $rawJson" -ForegroundColor Yellow
        continue
    }

    $stream = $response.Content.ReadAsStreamAsync().GetAwaiter().GetResult()
    $reader = [System.IO.StreamReader]::new($stream, [System.Text.Encoding]::UTF8)

    $currentEvent = "message"
    $assistantReply = [System.Text.StringBuilder]::new()
    $printedDeltaHeader = $false

    while (-not $reader.EndOfStream) {
        $line = $reader.ReadLine()
        if ([string]::IsNullOrEmpty($line)) { continue }
        if ($line.StartsWith(":")) { continue }

        if ($line.StartsWith("event:")) {
            $currentEvent = $line.Substring(6).Trim()
            continue
        }
        if ($line.StartsWith("data:")) {
            $jsonStr = $line.Substring(5).Trim()
            $packet = $jsonStr | ConvertFrom-Json

            switch ($currentEvent) {
                "status" {
                    Write-Host "  [状态] $($packet.data.text)" -ForegroundColor DarkCyan
                }
                "books" {
                    Write-Host "`n  === 推荐馆藏书单 ===" -ForegroundColor Green
                    foreach ($b in $packet.data) {
                        $statusText = if ($b.borrowed) { "已借出" } else { "在馆可借" }
                        Write-Host "  - [$($b.id)] $($b.name)（$($b.author) | $statusText）" -ForegroundColor Green
                        Write-Host "    理由：$($b.reason)" -ForegroundColor Gray
                        [void]$assistantReply.AppendLine("推荐《$($b.name)》（$statusText）：$($b.reason)")
                    }
                }
                "delta" {
                    if (-not $printedDeltaHeader) {
                        Write-Host "`n  [复习建议] " -NoNewline -ForegroundColor Magenta
                        $printedDeltaHeader = $true
                    }
                    $piece = [string]$packet.data.text
                    Write-Host $piece -NoNewline
                    [void]$assistantReply.Append($piece)
                }
                "done" {
                    if ($packet.data.type -ne "recommend" -and $packet.data.text) {
                        Write-Host "`nAI：$($packet.data.text)" -ForegroundColor Cyan
                        [void]$assistantReply.Append($packet.data.text)
                    } else {
                        Write-Host ""
                    }
                }
                "error" {
                    Write-Host "`n  [错误 $($packet.code)] $($packet.message)" -ForegroundColor Red
                }
            }
        }
    }

    $reader.Dispose()
    $response.Dispose()

    if ($assistantReply.Length -gt 0) {
        [void]$history.Add(@{ role = "user"; content = $inputMsg })
        [void]$history.Add(@{ role = "assistant"; content = $assistantReply.ToString().Trim() })
    }
}

$httpClient.Dispose()
