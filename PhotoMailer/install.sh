#!/bin/bash
set -euo pipefail
[[ $EUID -eq 0 ]] || { echo 'Run with sudo'; exit 1; }
cd "$(dirname "$0")"
[[ -f private-recipients.json ]] || { echo 'Private recipients configuration missing'; exit 1; }
if ! systemctl is-active --quiet screensaver-mail.service && [[ -n $(ss -ltnH 'sport = :8766') ]]; then
  echo 'TCP port 8766 is already in use. No service changes made.'; exit 1
fi
getent group screensaver-mail >/dev/null || groupadd --system screensaver-mail
id screensaver-mail >/dev/null 2>&1 || useradd --system --gid screensaver-mail --no-create-home --shell /usr/sbin/nologin screensaver-mail
install -d -m 0755 /opt/screensaver-mail
install -d -m 0750 -o root -g screensaver-mail /etc/screensaver-mail
install -d -m 0700 -o screensaver-mail -g screensaver-mail /var/lib/screensaver-mail
install -m 0755 server.py /opt/screensaver-mail/server.py
if [[ ! -f /etc/screensaver-mail/server.crt || ! -f /etc/screensaver-mail/server.key ]]; then
  umask 077
  openssl req -x509 -newkey rsa:2048 -sha256 -days 730 -nodes -keyout /etc/screensaver-mail/server.key -out /etc/screensaver-mail/server.crt -subj '/CN=192.168.0.115' -addext 'subjectAltName=IP:192.168.0.115' 2>/dev/null
fi
chown root:screensaver-mail /etc/screensaver-mail/server.{crt,key}
chmod 0640 /etc/screensaver-mail/server.{crt,key}
python3 /opt/screensaver-mail/server.py --configure private-recipients.json
install -m 0644 screensaver-mail.service /etc/systemd/system/screensaver-mail.service
systemctl daemon-reload
systemctl enable screensaver-mail.service
systemctl restart screensaver-mail.service
systemctl is-active screensaver-mail.service
printf '\nTo retrieve private TV setup values locally (do not share):\n  sudo python3 /opt/screensaver-mail/server.py --show-tv-config\n'
