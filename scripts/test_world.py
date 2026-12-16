"""Small offline regression tests for station identity and live playback decisions."""
import unittest
from filter_world import reason, process
from world_stations import Source, groups, channel, key, endpoint

class WorldTest(unittest.TestCase):
    def line(self, i, title, address, region='', country='US', row=None):
        return Source(i,i+1 if row is None else row,title,country,region,'音乐',title.lower(),
                      [address,'MP3',128],'',region)

    def test_quality_only(self):
        self.assertEqual(key('Jazz24 [AAC/64 kbit]'),key('Jazz24'))
        self.assertEqual(key('KEXP 90.3 FM Seattle, WA'),key('KEXP 90.3 Seattle, WA'))
        self.assertNotEqual(key('Radio 1'),key('Radio 1 Dance'))
        self.assertNotEqual(key('Radio 90.3'),key('Radio 90.5'))
        self.assertNotEqual(key('Jazz+'),key('Jazz'))

    def test_mounts(self):
        base='https://playerservices.streamtheworld.com/api/livestream-redirect/'
        self.assertNotEqual(channel(base+'SAM04AAC33_SC'),channel(base+'SAM04AAC34_SC'))
        self.assertEqual(channel(base+'WABC.mp3'),channel(base+'WABCAAC_SC'))
        self.assertNotEqual(channel('https://icecast.omroep.nl/radio1-bb-aac'),
                            channel('https://icecast.omroep.nl/radio2-bb-aac'))
        self.assertNotEqual(endpoint('https://x.example/a?id=1'),endpoint('https://x.example/a?id=2'))

    def test_namesakes(self):
        data=[self.line(0,'The Eagle','https://x.example/a','US-VA',row=1),
              self.line(1,'The Eagle','https://x.example/b','US-NE',row=1),
              self.line(2,'The Eagle','https://x.example/c',row=1),
              self.line(3,'The Eagle','https://x.example/d',country='CA')]
        self.assertEqual(len(groups(data,{})),4)

    def test_live_check(self):
        frame={'status':'ok','hls':True,'tail':'same','sequence':10}
        self.assertTrue(reason([frame,frame]))
        self.assertFalse(reason([frame,dict(frame,sequence=11)]))
        self.assertTrue(reason([frame,dict(frame,tail='new',ended=True)]))
        self.assertTrue(reason([{'status':'silent'},{'status':'timeout'}]))
        self.assertFalse(reason([{'status':'timeout'},{'status':'ok'}]))

    def test_mixed_old_favorite(self):
        base='https://stream.live.vc.bbcmedia.co.uk/'
        data=[self.line(0,'BBC World Service',base+'bbc_world_service',country='GB'),
              self.line(1,'BBC Arabic Radio',base+'bbc_arabic_radio',country='GB'),
              self.line(2,'BBC Arabic',base+'bbc_arabic_radio#old',country='GB',row=3),
              self.line(3,'BBC Arabic',base+'bbc_world_service?v=1',country='GB',row=3)]
        log={x.address:[dict(status='ok',codec='aac',ms=20,attempt=1,area=x.country,
                             name=x.name,id=x.row)] for x in data}
        result,aliases,*_=process(data,log)
        self.assertEqual(len(result),2)
        self.assertEqual(aliases['GB','BBC Arabic'],('GB','BBC Arabic Radio'))

    def test_routes(self):
        data=[self.line(0,'One [AAC]','https://a.example/live'),
              self.line(1,'One','https://a.example/live#tag'),
              self.line(2,'One','http://b.example/live'),
              self.line(3,'One','https://a.example/second'),
              self.line(4,'One','https://a.example/bad')]
        log={x.address:[dict(status='ok',codec='mp3',ms=x.order*10,attempt=1,
                             area=x.country,name=x.name,id=x.row)] for x in data}
        bad=log[data[-1].address]
        bad[0]['status']='HTTP_404'
        bad.append(dict(bad[0],attempt=2))
        rows,aliases,pos,final,excluded,_=process(data,log)
        self.assertEqual(len(rows),1)
        self.assertEqual(pos,{data[0].address:0,data[2].address:1,data[3].address:2})
        self.assertTrue(excluded[data[1].address].startswith('重复'))
        self.assertEqual(aliases[('US','One [AAC]')],('US','One'))

if __name__=='__main__':unittest.main()
