#!/usr/bin/env python3
"""LAN-only TLS photo mail service. No third-party Python packages required."""
import argparse
import getpass
import hashlib
import hmac
import json
import mimetypes
import os
import re
import secrets
import smtplib
import sqlite3
import ssl
import time
import uuid
from email.message import EmailMessage
from email.utils import formataddr, make_msgid
from http.server import BaseHTTPRequestHandler, HTTPServer
from pathlib import Path
from urllib.request import Request, build_opener, HTTPRedirectHandler

CONFIG = Path('/etc/screensaver-mail/config.json')
STATE = Path('/var/lib/screensaver-mail/requests.sqlite')
LIMIT = 16 * 1024 * 1024  # total raw attachments, below Gmail's MIME limit
UUID = re.compile(r'^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$')
EMAIL = re.compile(r'^[A-Za-z0-9.!#$%&\'*+/=?^_`{|}~-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}$')

def diag(event):
    print("MAIL_DIAG " + event, flush=True)

class Problem(Exception):
    def __init__(self, status, message):
        super().__init__(message)
        self.status, self.message = status, message

class NoRedirect(HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None

class Immich:
    def __init__(self, cfg):
        self.base = cfg['immich_url'].rstrip('/')
        self.key = cfg['immich_key']
        self.opener = build_opener(NoRedirect())
    def get(self, path, limit):
        try:
            with self.opener.open(Request(self.base + '/api/' + path, headers={'x-api-key': self.key}), timeout=18) as resp:
                if resp.headers.get('Content-Length') and int(resp.headers['Content-Length']) > limit:
                    raise Problem(413, 'Original attachments exceed 16 MiB total. Send one smaller photo.')
                data = resp.read(limit + 1)
                if len(data) > limit:
                    raise Problem(413, 'Original attachments exceed 16 MiB total. Send one smaller photo.')
                return data, resp.headers.get_content_type()
        except Problem:
            raise
        except Exception:
            raise Problem(502, 'Immich could not provide the photo. Check its API permissions or connection.') from None
    def info(self, asset):
        data, _ = self.get('assets/' + asset, 2*1024*1024)
        try:
            obj = json.loads(data)
            if obj.get('id') != asset or obj.get('type') != 'IMAGE' or obj.get('isTrashed') or obj.get('isOffline'):
                raise ValueError()
            return obj
        except (ValueError, AttributeError):
            raise Problem(422, 'Immich did not return an eligible photograph.') from None
    def original(self, asset, limit):
        return self.get('assets/' + asset + '/original', limit)

def value(obj, name):
    v = obj.get(name)
    return str(v)[:500] if isinstance(v, (str, int, float)) else ''

def description(info):
    exif = info.get('exifInfo') or {}
    if not isinstance(exif, dict):
        exif = {}
    date = value(exif,'dateTimeOriginal') or value(info,'localDateTime')
    place = ', '.join(dict.fromkeys(filter(None, (value(exif,k) for k in ('city','state','country')))))
    rows = [('Date taken',date),('Location',place),('Description',value(exif,'description'))]
    return '\n'.join(f'{label}: {v}' for label,v in rows if v)

class MailService:
    def __init__(self, config, state=STATE, immich=None, smtp_factory=smtplib.SMTP, clock=time.time):
        self.config = config
        self.immich = immich or Immich(config)
        self.smtp_factory, self.clock = smtp_factory, clock
        self.db = sqlite3.connect(state)
        self.db.execute('CREATE TABLE IF NOT EXISTS requests (id TEXT PRIMARY KEY, digest TEXT NOT NULL, at REAL NOT NULL, status INTEGER NOT NULL, message TEXT NOT NULL)')
        self.db.commit()
    def recipients(self):
        return [{'id': key, 'name': item['name']} for key,item in self.config['recipients'].items()]
    def authorize(self, auth):
        return hmac.compare_digest(auth or '', 'Bearer ' + self.config['token'])
    def validate(self, body, test=False):
        if not isinstance(body, dict) or set(body) != ({'requestId'} if test else {'requestId','assets','recipients'}):
            raise Problem(400,'Invalid request.')
        rid = body['requestId']
        if not isinstance(rid,str) or not UUID.fullmatch(rid):
            raise Problem(400,'Invalid request identifier.')
        assets = [] if test else body['assets']
        recipients = [self.config['test_recipient']] if test else body['recipients']
        if not isinstance(assets,list) or (not test and not 1 <= len(assets) <= 2) or any(not isinstance(a,str) or not UUID.fullmatch(a) for a in assets) or len(set(assets)) != len(assets):
            raise Problem(400,'Choose one or two distinct photographs.')
        if not isinstance(recipients,list) or not 1 <= len(recipients) <= len(self.config['recipients']) or any(not isinstance(r,str) or r not in self.config['recipients'] for r in recipients) or len(set(recipients)) != len(recipients):
            raise Problem(400,'Choose configured recipients only.')
        return rid, assets, recipients
    def process(self, body, test=False):
        rid, assets, recipients = self.validate(body,test)
        diag("validated route=" + ("test" if test else "photo") + " assets=" + str(len(assets)) + " recipients=" + str(len(recipients)))
        digest = hashlib.sha256(json.dumps([sorted(assets),sorted(recipients),test]).encode()).hexdigest()
        now = self.clock()
        self.db.execute('DELETE FROM requests WHERE at < ?', (now - 7*86400,))
        existing = self.db.execute('SELECT digest,status,message FROM requests WHERE id=?',(rid,)).fetchone()
        if existing:
            if existing[0] != digest: raise Problem(409,'Request identifier already used for another selection.')
            return existing[1], existing[2]
        recent = self.db.execute('SELECT status,message FROM requests WHERE digest=? AND at>? ORDER BY at DESC LIMIT 1',(digest,now-300)).fetchone()
        if recent: return 409, 'Same selection was requested in the past five minutes. Check the inbox before retrying.'
        if self.db.execute('SELECT count(*) FROM requests WHERE at>?',(now-60,)).fetchone()[0] >= 5:
            return 429, 'Too many requests. Try again later.'
        # Commit before any external action. A crash is ambiguous, never automatically retry.
        self.db.execute('INSERT INTO requests VALUES (?,?,?,?,?)',(rid,digest,now,409,'Delivery status uncertain. Check inbox before retrying.'))
        self.db.commit()
        diag("recorded")
        try:
            message = self.build_message(assets, test)
            diag("message prepared")
        except Problem as e:
            diag("prepare rejected status=" + str(e.status))
            status, result = e.status,e.message
        except Exception as e:
            diag("prepare exception=" + type(e).__name__)
            status,result = 500,'Unable to prepare the email.'
        else:
            addresses = [self.config['recipients'][r]['email'] for r in recipients]
            try:
                diag("smtp begin")
                refused = self.deliver(message, addresses)
                accepted = len(addresses)-len(refused)
                status = 200 if accepted == len(addresses) else 207 if accepted else 502
                result = (f'Gmail accepted email for {accepted} of {len(addresses)} recipient(s).' if accepted else 'Gmail did not accept any recipients.')
            except smtplib.SMTPAuthenticationError:
                status,result = 502,'Gmail authentication failed. Check the Pi app password.'
            except smtplib.SMTPRecipientsRefused:
                status,result = 502,'Gmail rejected the recipients.'
            except Exception:
                status,result = 502,'Gmail delivery not confirmed. Check inbox before retrying.'
        self.db.execute('UPDATE requests SET status=?,message=? WHERE id=?',(status,result,rid)); self.db.commit()
        diag("record updated status=" + str(status))
        return status,result
    def build_message(self, assets, test):
        message = EmailMessage()
        message['From'] = formataddr(('Family ScreenSaver', self.config['gmail_user']))
        message['To'] = 'Undisclosed recipients:;'
        message['Subject'] = 'ScreenSaver test email' if test else 'Photos from the family screensaver'
        message['Message-ID'] = make_msgid()
        attachments, remaining, descriptions = [], LIMIT, []
        for asset in assets:
            info = self.immich.info(asset)
            raw, content_type = self.immich.original(asset, remaining)
            remaining -= len(raw)
            if not raw or remaining < 0: raise Problem(413,'Original attachments exceed 16 MiB total. Send one smaller photo.')
            filename = re.sub(r'[\x00-\x1f\x7f]', '_', value(info,'originalFileName').replace('\\','/').split('/')[-1]) or 'photo.jpg'
            if not content_type.startswith('image/'):
                content_type = mimetypes.guess_type(filename)[0] or 'application/octet-stream'
            if not content_type.startswith('image/'):
                # Original RAW/HEIC may be served as octet-stream; only accept known image extensions or verified asset type.
                content_type = 'application/octet-stream'
            maintype, subtype = content_type.split('/',1)
            attachments.append((raw,maintype,subtype,filename))
            descriptions.append(filename + ('\n' + description(info) if description(info) else ''))
        message.set_content('The ScreenSaver email service is working.' if test else 'From the family screensaver.\n\n' + '\n\n'.join(descriptions))
        for raw,maintype,subtype,name in attachments:
            message.add_attachment(raw,maintype=maintype,subtype=subtype,filename=name)
        return message
    def deliver(self, message, addresses):
        smtp = self.smtp_factory('smtp.gmail.com',587,timeout=25)
        try:
            smtp.ehlo(); smtp.starttls(context=ssl.create_default_context()); smtp.ehlo()
            smtp.login(self.config['gmail_user'],self.config['gmail_app_password'])
            return smtp.send_message(message, from_addr=self.config['gmail_user'],to_addrs=addresses)
        finally:
            # QUIT failure after successful DATA must not cause a resend.
            try: smtp.quit()
            except Exception: smtp.close()

class Handler(BaseHTTPRequestHandler):
    def log_message(self,*args): pass  # Never log credentials, recipients or asset IDs.
    def reply(self,status,obj):
        diag("response status=" + str(status))
        data = json.dumps(obj).encode(); self.send_response(status)
        self.send_header('Content-Type','application/json'); self.send_header('Cache-Control','no-store')
        self.send_header('Content-Length',str(len(data))); self.end_headers(); self.wfile.write(data)
        diag("response written")
    def authenticated(self):
        if not self.server.service.authorize(self.headers.get('Authorization')):
            self.reply(401,{'message':'Unauthorized.'}); return False
        return True
    def do_GET(self):
        if not self.authenticated(): return
        if self.path == '/recipients': self.reply(200,{'recipients':self.server.service.recipients()})
        else: self.reply(404,{'message':'Not found.'})
    def do_POST(self):
        route = "photo" if self.path == "/send" else "test" if self.path == "/test" else "other"
        diag("POST route=" + route)
        if not self.authenticated(): return
        try:
            if self.path not in ('/send','/test'): raise Problem(404,'Not found.')
            if self.headers.get('Transfer-Encoding'): raise Problem(400,'Invalid request.')
            try: size=int(self.headers.get('Content-Length','0'))
            except ValueError: raise Problem(400,'Invalid request.') from None
            if not 1 <= size <= 8192: raise Problem(400,'Invalid request size.')
            try: body=json.loads(self.rfile.read(size))
            except (ValueError,UnicodeError): raise Problem(400,'Invalid JSON.') from None
            status,msg=self.server.service.process(body,self.path=='/test'); self.reply(status,{'message':msg})
        except Problem as e: self.reply(e.status,{'message':e.message})
        except (BrokenPipeError,ConnectionResetError,TimeoutError) as e:
            diag("transport exception=" + type(e).__name__); return
        except Exception as e:
            diag("handler exception=" + type(e).__name__)
            self.reply(500,{'message':'Email request failed. Check inbox before retrying.'})

class LanServer(HTTPServer):
    def handle_error(self, request, client_address):
        import sys
        diag("server exception=" + sys.exc_info()[0].__name__)
    def get_request(self):
        sock, addr = super().get_request(); sock.settimeout(15); return sock,addr
    def verify_request(self, request, address):
        return address[0] in self.allowed

def configure(seed):
    old = json.loads(CONFIG.read_text()) if CONFIG.exists() else {}
    recipients = old.get('recipients') or json.loads(Path(seed).read_text())
    gmail = input(f'Gmail sender [{old.get("gmail_user", "")}]: ').strip() or old.get('gmail_user','')
    if not EMAIL.fullmatch(gmail): raise SystemExit('Invalid sender.')
    password = getpass.getpass('Gmail app password (blank retains existing): ').replace(' ','') or old.get('gmail_app_password','')
    key = getpass.getpass('Immich API key (blank retains existing): ').strip() or old.get('immich_key','')
    if not password or not key: raise SystemExit('Gmail and Immich credentials are required.')
    cfg = dict(gmail_user=gmail,gmail_app_password=password,immich_key=key,immich_url='http://127.0.0.1:2283',
               token=old.get('token') or secrets.token_hex(32),recipients=recipients,test_recipient='ron',
               bind='192.168.0.115',port=8766,allowed=['192.168.0.38','192.168.0.115'])
    write_config(cfg)
    print('Configuration saved. Credentials were not printed.')

def write_config(cfg):
    CONFIG.parent.mkdir(mode=0o750,parents=True,exist_ok=True)
    import grp
    gid=grp.getgrnam('screensaver-mail').gr_gid
    tmp=CONFIG.with_suffix('.tmp')
    fd=os.open(tmp,os.O_CREAT|os.O_WRONLY|os.O_TRUNC,0o640)
    with os.fdopen(fd,'w') as f: json.dump(cfg,f,indent=2)
    os.chown(tmp,0,gid); os.chmod(tmp,0o640); os.replace(tmp,CONFIG)

def edit_recipients():
    cfg=json.loads(CONFIG.read_text()); recipients=cfg['recipients']
    print('Current recipients: ' + ', '.join(f'{k}: {v["name"]}' for k,v in recipients.items()))
    choice=input('Recipient ID to add or edit (or remove:<id>): ').strip().lower()
    if choice.startswith('remove:'):
        key=choice[7:]
        if key==cfg['test_recipient']: raise SystemExit('Cannot remove configured test recipient.')
        recipients.pop(key,None)
    else:
        if not re.fullmatch('[a-z0-9_-]{1,30}',choice): raise SystemExit('Invalid ID.')
        name=input('Display name: ').strip(); address=input('Email address: ').strip()
        if not name or len(name)>50 or not EMAIL.fullmatch(address): raise SystemExit('Invalid recipient.')
        if len(recipients)>=12 and choice not in recipients: raise SystemExit('Recipient limit reached.')
        if any(key != choice and item['email'].lower() == address.lower() for key,item in recipients.items()): raise SystemExit('Email already configured.')
        recipients[choice]={'name':name,'email':address}
    write_config(cfg); print('Recipients saved; restart screensaver-mail to apply.')

def main():
    parser=argparse.ArgumentParser(); parser.add_argument('--configure'); parser.add_argument('--edit-recipients',action='store_true'); parser.add_argument('--show-tv-config',action='store_true'); args=parser.parse_args()
    if args.configure: configure(args.configure); return
    if args.edit_recipients: edit_recipients(); return
    cfg=json.loads(CONFIG.read_text())
    if args.show_tv_config:
        pem=Path('/etc/screensaver-mail/server.crt').read_text(); pin=hashlib.sha256(ssl.PEM_cert_to_DER_cert(pem)).hexdigest()
        print(f'https://{cfg["bind"]}:{cfg["port"]}\nCertificate SHA-256: {pin}\nTV access token: {cfg["token"]}')
        return
    service=MailService(cfg)
    server=LanServer((cfg['bind'],cfg['port']),Handler); server.allowed=set(cfg['allowed']); server.service=service
    ctx=ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER); ctx.minimum_version=ssl.TLSVersion.TLSv1_2
    ctx.load_cert_chain('/etc/screensaver-mail/server.crt','/etc/screensaver-mail/server.key')
    # Restrict peer before TLS handshake, and bound handshake duration.
    original=server.get_request
    def secure_request():
        sock,addr=original()
        if addr[0] not in server.allowed:
            sock.close(); raise OSError('Peer not allowed')
        try: return ctx.wrap_socket(sock,server_side=True),addr
        except (OSError,ssl.SSLError) as e:
            diag("TLS exception=" + type(e).__name__)
            sock.close(); raise OSError('TLS handshake failed') from None
    server.get_request=secure_request
    print('ScreenSaver mail service listening on configured LAN address.',flush=True)
    server.serve_forever()

if __name__=='__main__': main()
