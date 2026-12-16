"""Offline tests for the weekly update policy and release metadata."""
import json
import sqlite3
import tempfile
import unittest
from unittest.mock import patch
from pathlib import Path
import catalog_files
import catalog_release
import catalog
import update_catalog as updates
from public_streams import public_url

def fixture():
    db=sqlite3.connect(':memory:')
    db.executescript("""
        create table stations(name text,code text,area text,genre text,keywords text,sources text);
        create table cn_renames(old_name text,current_name text);
        create table world_renames(old_code text,old_name text,current_code text,current_name text);
        pragma user_version=3;
    """)
    for i in range(80):
        code='CN' if i<20 else 'GB'
        db.execute('insert into stations values(?,?,?,?,?,?)',
                   (f'Radio {i}',code,'','音乐',f'radio {i}',json.dumps([[addr(i),'AAC',128]])))
    db.commit()
    return db

def addr(i):return f'https://stream.example/live/{i}'

def results(db,failed=(),status='timeout'):
    log={}
    for i,row in updates.rows(db).items():
        for a,*_ in row[5]:
            log[a]=[dict(id=i,area=row[1],name=row[0],url=a,status=status if a in failed else 'ok',
                         codec='aac',attempt=n) for n in range(1,3 if a in failed else 2)]
    return log

def new(name,i):
    return dict(name=name,countrycode='GB',url=addr(i),lastcheckok=1,codec='AAC',bitrate=128)

class Updates(unittest.TestCase):
    @patch("catalog.socket.gethostbyname_ex",side_effect=OSError)
    @patch("catalog.time.sleep")
    def test_directory_pages_retry_and_deduplicate(self, _sleep, _dns):
        pages=[]
        def page(address):
            offset=int(address.rsplit("=",1)[1])
            pages.append(offset)
            if pages==[0,3000]:raise catalog.http.client.IncompleteRead(b'partial')
            return [{"stationuuid":str(i)} for i in range(max(0,offset-1),min(12008,max(0,offset-1)+3000))]
        with patch("catalog.fetch_page",side_effect=page):
            self.assertEqual(12008,len(catalog.download()))
        self.assertEqual([0,3000,3000,6000,9000,12000],pages)

    @patch("catalog.socket.gethostbyname_ex",side_effect=OSError)
    @patch("catalog.time.sleep")
    def test_permanent_page_failure_aborts(self,_sleep,_dns):
        with patch("catalog.fetch_page",side_effect=ValueError):
            with self.assertRaises(RuntimeError):catalog.download()

    def test_add_and_group_only_verified(self):
        old,db=fixture(),fixture()
        updates.merge(db,[new('Radio 51 (AAC)',100),new('Fresh',101),new('Dead',102)])
        stats=updates.select(db,old,results(db,{addr(102)}),1)
        self.assertEqual(2,stats['added'])
        stations=updates.rows(db)
        self.assertEqual(len(stations),81)
        self.assertEqual([a[0] for a in stations[52][5]],[addr(51),addr(100)])

    def test_multiple_checks_same_day_do_not_retire(self):
        old,db=fixture(),fixture()
        for day,n in [(1,0),(1,0),(8,1)]:
            stats=updates.select(db,old,results(db,{addr(2)}),day)
            self.assertEqual(stats['removed'],n)
        self.assertEqual(len(updates.rows(db)),79)

    def test_new_redirects_do_not_resurrect_duplicates(self):
        old,db=fixture(),fixture()
        updates.merge(db,[new('Unrelated alias',101),new('Different feed',102)])
        log=results(db)
        log[addr(5)][0]['target']=log[addr(101)][0]['target']='same-endpoint'
        log[addr(5)][0]['hash']=log[addr(102)][0]['hash']='same-intro'
        stats=updates.select(db,old,log,1)
        self.assertEqual((stats['duplicates'],stats['added'],stats['removed']),(1,1,0))
        self.assertIn('Different feed',[r[0] for r in updates.rows(db).values()])

    def test_recovery_resets_failure_counter(self):
        old,db=fixture(),fixture()
        for day,failed in [(1,{addr(3)}),(8,set()),(15,{addr(3)})]:
            self.assertEqual(updates.select(db,old,results(db,failed),day)['removed'],0)

    def test_region_is_protected(self):
        old,db=fixture(),fixture()
        for day in (1,8):
            status=updates.select(db,old,results(db,{addr(i) for i in range(20)}),day)
            self.assertEqual(['CN'],status['protected_regions'])
            self.assertEqual(0,status['removed'])

    def test_incomplete_or_failed_sweep(self):
        db,old=fixture(),fixture()
        log=results(db)
        del log[addr(4)]
        with self.assertRaises(ValueError):updates.select(db,old,log,1)
        with self.assertRaises(ValueError):updates.select(db,old,results(db,{addr(i) for i in range(40)}),1)

    def test_release_integrity(self):
        with tempfile.TemporaryDirectory() as d:
            path=Path(d)/'snapshot'
            path.write_bytes(b'test')
            m=dict(bytes=4,sha256=updates.sha(b'test'))
            catalog_release.verify(path,m)
            path.write_bytes(b'fail')
            with self.assertRaises(ValueError):catalog_release.verify(path,m)

    def test_offline_package(self):
        with tempfile.TemporaryDirectory() as d:
            path = Path(d)
            data = dict(schema=3,revision=123,stations=55448,streams=62047,
                        bytes=4,sha256=updates.sha(b'test'))
            manifest, pack, output = path/'manifest.json', path/'stations.pack', path/'offline.airdial'
            manifest.write_text(json.dumps(data), encoding='utf-8')
            pack.write_bytes(b'test')
            catalog_files.package(manifest,pack,output)
            header, payload = output.read_bytes().split(b'\n',1)
            self.assertEqual(json.loads(header),data)
            self.assertEqual(payload,b'test')
            pack.write_bytes(b'fail')
            with self.assertRaises(ValueError):
                catalog_files.package(manifest,pack,output)
            self.assertEqual(output.read_bytes().split(b'\n',1)[1],b'test')

    def test_clean_public_urls(self):
        self.assertEqual(addr(1)+'?id=92',public_url(addr(1)+'?id=92&playSessionID=test&txSecret=x#test'))
        self.assertIsNone(public_url('http://127.0.0.1/a'))

if __name__=='__main__':unittest.main()
