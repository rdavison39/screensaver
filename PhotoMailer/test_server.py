import unittest, tempfile, uuid, json
from pathlib import Path
from unittest.mock import Mock
import server

A=str(uuid.uuid4()); B=str(uuid.uuid4())
class Tests(unittest.TestCase):
    def setUp(self):
        self.dir=tempfile.TemporaryDirectory(); self.addCleanup(self.dir.cleanup)
        self.cfg={'token':'a'*64,'gmail_user':'sender@example.com','gmail_app_password':'not-real', 'test_recipient':'ron','recipients':{'ron':{'name':'Ron','email':'ron@example.com'},'other':{'name':'Other','email':'other@example.com'}}}
        self.immich=Mock(); self.immich.info.side_effect=lambda id: {'id':id,'type':'IMAGE','originalFileName':id+'.jpg','exifInfo':{'city':'Banff','dateTimeOriginal':'2024-07-18'}}
        self.immich.original.return_value=(b'original','image/jpeg')
        self.smtp=Mock(); self.smtp.send_message.return_value={}
        self.service=server.MailService(self.cfg,Path(self.dir.name)/'db',self.immich,Mock(return_value=self.smtp),lambda:1000)
        self.addCleanup(self.service.db.close)
    def body(self, assets=None, to=None): return {'requestId':str(uuid.uuid4()),'assets':assets if assets is not None else [A],'recipients':to if to is not None else ['ron']}
    def test_auth(self):
        self.assertFalse(self.service.authorize('Bearer bad')); self.assertTrue(self.service.authorize('Bearer '+'a'*64)); self.assertNotIn('email',self.service.recipients()[0])
    def test_invalid_recipient(self):
        with self.assertRaises(server.Problem): self.service.process(self.body(to=['stranger@example.com']))
        self.smtp.send_message.assert_not_called()
    def test_invalid_assets(self):
        for assets in [[],[A,A],[A,B,str(uuid.uuid4())],['../../']]:
            with self.assertRaises(server.Problem): self.service.process(self.body(assets))
    def test_pair_and_multi_recipient(self):
        status,message=self.service.process(self.body([A,B],['ron','other'])); self.assertEqual(status,200)
        msg=self.smtp.send_message.call_args.args[0]; self.assertEqual(len(list(msg.iter_attachments())),2)
        self.assertEqual(self.smtp.send_message.call_args.kwargs['to_addrs'],['ron@example.com','other@example.com'])
        self.assertIn('Banff',msg.get_body().get_content()); self.smtp.starttls.assert_called_once(); self.smtp.login.assert_called_once()
    def test_duplicate(self):
        body=self.body(); self.assertEqual(self.service.process(body)[0],200); self.assertEqual(self.service.process(body)[0],200)
        self.assertEqual(self.service.process(self.body())[0],409); self.smtp.send_message.assert_called_once()
    def test_id_reuse_conflict(self):
        body=self.body(); self.service.process(body); body['assets']=[B]
        with self.assertRaises(server.Problem): self.service.process(body)
    def test_oversized(self):
        self.immich.original.return_value=(b'x'*(server.LIMIT+1),'image/jpeg'); self.assertEqual(self.service.process(self.body())[0],413); self.smtp.send_message.assert_not_called()
    def test_partial(self):
        self.smtp.send_message.return_value={'other@example.com':(550,b'refused')}; status,msg=self.service.process(self.body(to=['ron','other'])); self.assertEqual(status,207); self.assertIn('1 of 2',msg)
    def test_smtp_failure(self):
        self.smtp.send_message.side_effect=OSError(); body=self.body(); self.assertEqual(self.service.process(body)[0],502); self.service.process(body); self.smtp.send_message.assert_called_once()
    def test_test_email(self):
        self.assertEqual(self.service.process({'requestId':str(uuid.uuid4())},test=True)[0],200); self.immich.original.assert_not_called()
    def test_info_original_failure(self):
        self.immich.info.side_effect=server.Problem(502,'Unavailable'); self.assertEqual(self.service.process(self.body())[0],502); self.smtp.send_message.assert_not_called()
    def test_pending_request(self):
        b=self.body(); digest=server.hashlib.sha256(json.dumps([[A],['ron'],False]).encode()).hexdigest(); self.service.db.execute('INSERT INTO requests VALUES(?,?,?,?,?)',(b['requestId'],digest,1000,409,'uncertain')); self.service.db.commit(); self.assertEqual(self.service.process(b)[0],409); self.smtp.send_message.assert_not_called()

if __name__=='__main__': unittest.main()
