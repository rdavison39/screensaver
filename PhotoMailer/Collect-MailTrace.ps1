Clear-Host
$downloads = "$env:USERPROFILE\Downloads"
$report = & {
    Write-Output '===== BUILD003A PHOTO MAIL TRACE ====='
    Get-Date
    Write-Output '===== TV MAIL TRACE ====='
    adb -s 192.168.0.38:5555 logcat -d -v time -s 'ScreenSaverMail:I' '*:S'
    Write-Output '===== PI MAIL TRACE ====='
    ssh -o BatchMode=yes RaspberryPi-Home 'sudo -n journalctl -u screensaver-mail --since=-20min --no-pager -o short-iso | grep MAIL_DIAG'
    Write-Output '===== REQUEST RECORDS ====='
    @'
import sqlite3, json, hashlib
from datetime import datetime
with open('/etc/screensaver-mail/config.json') as f:
    cfg=json.load(f)
digest=hashlib.sha256(json.dumps([[],[cfg['test_recipient']],True]).encode()).hexdigest()
with sqlite3.connect('file:/var/lib/screensaver-mail/requests.sqlite?mode=ro',uri=True) as db:
    for stamp,key,status,message in db.execute('SELECT at,digest,status,message FROM requests ORDER BY at DESC LIMIT 15'):
        print(datetime.fromtimestamp(stamp),'TEST' if key==digest else 'PHOTO',status,message)
'@ | ssh -o BatchMode=yes RaspberryPi-Home 'sudo -n python3 -'
    Write-Output '===== COMPLETE ====='
} 2>&1 | Out-String -Width 240
$report
$path = Join-Path $downloads "ScreenSaver-BUILD003A-MailTrace-$(Get-Date -Format 'yyyyMMdd-HHmmss').txt"
$report | Set-Content -LiteralPath $path -Encoding UTF8
$report | Set-Clipboard
Write-Host "Report saved to $path and copied to clipboard." -ForegroundColor Green
