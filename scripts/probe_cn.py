"""Check the China section in a stations.pack snapshot. No audio is saved.
Python 3.11+, pip install aiohttp av numpy. One JSONL record per URL per pass.
"""
import argparse, asyncio, collections, gzip, hashlib, io, json, pathlib, random
import ipaddress, re, socket, sqlite3, ssl, time, urllib.parse as url
from datetime import datetime
import aiohttp
import av
import numpy as np

av.logging.set_level(av.logging.PANIC)
AGENT = "WanderDial/0.1 (Android)"
def read_pack(path):
    db = sqlite3.connect(":memory:")
    db.deserialize(gzip.decompress(path.read_bytes()))
    rows = list(db.execute("select rowid,name,area,sources from stations where code='CN' order by rowid"))
    db.close()
    return [(i,name,area,s[0],s[1]) for i,name,area,data in rows for s in json.loads(data)]

def valid(address):
    p = url.urlsplit(address)
    if not p.hostname or p.scheme not in ('http','https') or p.username is not None:
        return False
    try:
        return ipaddress.ip_address(p.hostname).is_global
    except ValueError:
        return "." in p.hostname and not p.hostname.endswith(('.local','.lan','.internal'))

class Resolver(aiohttp.resolver.ThreadedResolver):
    async def resolve(self, *a, **kw):
        result=await super().resolve(*a,**kw)
        public=[item for item in result if ipaddress.ip_address(item["host"]).is_global]
        if not public: raise OSError("non-public host")
        return public

def decode(data,mime):
    # Only in-memory audio/transport formats. Never let a demuxer fetch a URL.
    formats="mpegts,mp3,aac,ogg,flac,mov,matroska,wav,flv,asf,ac3"
    extra={}
    while data.startswith(b'ID3') and len(data)>10:
        size=sum((data[6+i]&127)<<(21-7*i) for i in range(4))
        if size+10>=len(data): break
        data=data[size+10:]
    if data[:1] == b'G' and data[188:189]==b'G':
        extra['format']='mpegts'
    elif mime in ('audio/aacp','audio/aac') or data[:2] in (b'\xff\xf1', b'\xff\xf9'):
        extra['format']='aac'
    try:
        with av.open(io.BytesIO(data),mode='r',options={'format_whitelist':formats,'protocol_whitelist':'pipe'},**extra) as media:
            if not media.streams.audio: return dict(status='no_audio')
            audio=media.streams.audio[0]
            duration=peak=0
            def frames():
                for packet in media.demux(audio):
                    try:
                        yield from packet.decode()
                    except av.error.InvalidDataError:
                        continue
            for frame in frames():
                duration+=frame.samples/frame.sample_rate
                if peak<0.00005:
                    values=frame.to_ndarray()
                    level=float(np.max(np.abs(values.astype('float32'))))
                    if values.dtype.kind in 'iu': level/=np.iinfo(values.dtype).max
                    peak=max(peak,level)
                if duration>=0.38 and peak>=0.00005: break
            out=dict(codec=audio.codec_context.name, audio_ms=round(1000*duration),hz=audio.codec_context.sample_rate)
            if duration<0.12: return dict(status='short_audio',**out)
            return dict(status='ok' if peak>=0.00005 else 'silent', **out)
    except Exception as e:
        return dict(status='decode',detail=type(e).__name__,signature=data[:6].hex())

async def request(client,address,extended=False,metadata=None):
    for _ in range(7):
        if not valid(address): raise ValueError("URL")
        async with client.get(address, allow_redirects=False) as reply:
            if reply.status in (301,302,303,307,308) and reply.headers.get('Location'):
                address=url.urljoin(str(reply.url),reply.headers['Location'])
                continue
            if reply.status not in (200,206): raise ValueError('HTTP_'+str(reply.status))
            kind=reply.content_type.lower()
            if metadata is not None and not metadata.get('hls'):
                if reply.content_length is not None:metadata['content_length']=reply.content_length
                path=reply.url.path.lower()
                if re.search(r'geo[-_]?(?:block|restrict)|geobanning|outside[-_]?(?:uk|us)|region[-_]?blocked',path):
                    metadata['notice']='restricted'
                elif '/omny_testdemo_p/' in path:
                    metadata['notice']='demo'
                elif '/cogeco3aac.aac' in path and reply.headers.get('icy-name','').lower()=='occasionnel':
                    metadata['notice']='temporary'
            data=bytearray()
            async for block in reply.content.iter_chunked(8192):
                data.extend(block)
                if len(data)<16: continue
                if data[:1024].lstrip(b'\xef\xbb\xbf \r\n\t').startswith(b'#EXTM3U'):
                    if len(data)>4*1024*1024: raise ValueError("playlist_too_big")
                    continue
                if data[:128].lstrip().lower().startswith((b'<html',b'<!doctype',b'<?xml',b'{"')):
                    raise ValueError('not_audio')
                limit=(393216 if extended else 65536) if data[0]==71 and data[188:189]==b'G' else (65536 if extended else 16384)
                if 'lhttp' in url.urlsplit(address).hostname and kind=='audio/mpeg': limit=8192
                if len(data)>=limit: break
            if not data: raise ValueError('empty')
            return bytes(data),str(reply.url),kind
    raise ValueError("redirect_limit")

async def check(client,addr,attempt,meta,prior=None):
    init=b''
    for depth in range(5):
        data,base,kind=await request(client,addr,prior and prior.get('status') in ('decode','short_audio','silent','no_audio'),meta)
        if not meta.get('hls'):
            meta['target']=hashlib.sha256(base.encode()).hexdigest()[:24]
        if not data[:1024].lstrip(b'\xef\xbb\xbf \r\n\t').startswith(b'#EXTM3U'):
            meta.update(size=len(data),mime=kind,hash=hashlib.sha256(data[:8192]).hexdigest()[:20])
            meta.update(await asyncio.to_thread(decode,init+data,kind))
            return
        meta['hls']=True
        text=data.decode('utf-8-sig',errors='replace')
        segments=[s.strip() for s in text.splitlines() if s.strip() and not s.strip().startswith('#')]
        if not segments: raise ValueError('empty_playlist')
        if '#EXT-X-STREAM-INF' in text:
            master_audio=re.search(r'#EXT-X-MEDIA:.*TYPE=AUDIO.*?URI="([^"]+)"',text)
            addr=url.urljoin(base,master_audio[1] if master_audio else segments[0])
            continue
        if '#EXTINF:' not in text: raise ValueError('not_hls')
        if mapping:=re.search(r'#EXT-X-MAP:.*?URI="([^"]+)"',text):
            init,_,_=await request(client,url.urljoin(base,mapping[1]),True)
        meta['tail']=hashlib.sha1(segments[-1].encode()).hexdigest()[:16]
        if seq:=re.search(r'(?m)^#EXT-X-MEDIA-SEQUENCE:\s*(\d+)',text):
            meta['sequence']=int(seq[1])+len(segments)-1
        if '#EXT-X-ENDLIST' in text: meta['ended']=True
        if prior and prior.get('tail')==meta['tail']: meta['unchanged']=True
        idx=-2 if len(segments)>1 and attempt%2 else -1
        addr=url.urljoin(base,segments[idx])
        meta['segment']=url.urlsplit(addr).hostname
    raise ValueError('manifest_depth')

async def probe(client,row,attempt,prior):
    i,name,area,u,fmt=row
    t=time.monotonic()
    rec=dict(id=i,name=name,area=area,url=u,fmt=fmt,attempt=attempt,
             at=datetime.now().astimezone().isoformat(timespec='seconds'))
    try:
        async with asyncio.timeout(20 if attempt==1 else 32):
            await check(client,u,attempt,rec,prior)
    except (asyncio.TimeoutError,TimeoutError): rec.update(status='timeout')
    except aiohttp.ClientConnectorCertificateError: rec.update(status='cert')
    except aiohttp.ClientSSLError: rec.update(status='tls')
    except aiohttp.ClientConnectorError as e: rec.update(status='connect',detail=str(e.os_error)[:100])
    except ValueError as e: rec.update(status=str(e)[:64])
    except Exception as e: rec.update(status=type(e).__name__,detail=str(e)[:100])
    rec['ms']=round((time.monotonic()-t)*1000)
    return rec

def logs(path):
    out=collections.defaultdict(list)
    if path.exists():
        for line in path.read_text(encoding="utf8").splitlines():
            if not line.strip(): continue
            r=json.loads(line)
            out[r["url"]].append(r)
    return out

async def run(args):
    records=logs(args.results)
    grouped=collections.defaultdict(list)
    for row in read_pack(args.pack):
        old=records[row[3]]
        if args.attempt>1 and not old:continue
        if old and max(r['attempt'] for r in old)>=args.attempt: continue
        if args.attempt>1 and old and not args.all:
            has_audio=any(r['status']=='ok' for r in old)
            is_live=not any(r.get('hls') for r in old) or len({r['tail'] for r in old if 'tail' in r})>1
            if has_audio and is_live: continue
        if args.only and row[3] not in args.only:continue
        grouped[url.urlsplit(row[3]).hostname].append(row)
    size=sum(map(len,grouped.values()))
    print(f"Starting {size} URLs / {len(grouped)} hosts",flush=True)
    random.seed(args.attempt)
    for group in grouped.values():random.shuffle(group)
    lock=asyncio.Semaphore(args.jobs)
    counts=collections.Counter()
    ctx=ssl.create_default_context()
    connector=aiohttp.TCPConnector(limit=args.jobs,limit_per_host=args.host_jobs,resolver=Resolver(),ssl=ctx,ttl_dns_cache=300)
    timeout=aiohttp.ClientTimeout(total=14 if args.attempt==1 else 22,connect=8 if args.attempt==1 else 14,sock_read=10 if args.attempt==1 else 16)
    t=time.monotonic()
    async with aiohttp.ClientSession(connector=connector,timeout=timeout,headers={'User-Agent':AGENT,'Accept-Encoding':'identity'},cookie_jar=aiohttp.DummyCookieJar()) as client:
        with args.results.open('a',encoding='utf8',buffering=1) as sink:
            async def worker(group,delay):
                await asyncio.sleep(delay)
                while group:
                    async with lock:
                        if not group: break
                        row=group.pop()
                        prior=records[row[3]]
                        rec=await probe(client,row,args.attempt,prior[-1] if prior else None)
                        sink.write(json.dumps(rec,ensure_ascii=False)+'\n')
                        counts[rec['status']]+=1
                        total=sum(counts.values())
                        if total%50==0 or total==size:
                            print(f"{total}/{size} after {time.monotonic()-t:.1f}s",counts.most_common(6),flush=True)
                    await asyncio.sleep(0.25+random.random()*.35)
            await asyncio.gather(*(worker(g,i*.1) for g in sorted(grouped.values(),key=len,reverse=True)
                                   for i in range(min(args.host_jobs,len(g)))))
if __name__=='__main__':
    p=argparse.ArgumentParser()
    p.add_argument('pack',type=pathlib.Path)
    p.add_argument('results',type=pathlib.Path)
    p.add_argument('--attempt',type=int,default=1)
    p.add_argument('--all',action='store_true')
    p.add_argument('--only',type=pathlib.Path)
    p.add_argument('--jobs',type=int,default=42)
    p.add_argument('--host-jobs',type=int,default=10)
    args=p.parse_args()
    if args.only:args.only=set(args.only.read_text(encoding="utf8").splitlines())
    asyncio.run(run(args))
