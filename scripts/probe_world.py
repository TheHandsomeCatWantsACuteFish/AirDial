"""Validate all non-CN streams from a fixed catalog. Resume by repeating the same pass."""
import argparse, asyncio, collections, concurrent.futures, gzip, heapq, json
import pathlib, random, sqlite3, ssl, time, urllib.parse as url, urllib.request
import socket, ipaddress, hashlib
from contextlib import asynccontextmanager
import aiohttp
from yarl import URL
import probe_cn as core

class SystemClient:
    """Use only an already-configured local system proxy. Keep the public URL checks."""
    def __init__(self, session):
        self.session = session
        self.proxies = {k:v for k,v in urllib.request.getproxies().items()
                        if k in ('http','https') and url.urlsplit(v).scheme=='http'
                        and url.urlsplit(v).hostname in ('localhost','127.0.0.1','::1')
                        and url.urlsplit(v).username is None}
        if not self.proxies: raise RuntimeError('No local HTTP proxy configured')
        self.resolver = core.Resolver()
        self.checked = set()

    @asynccontextmanager
    async def get(self,address,**kwargs):
        uri=URL(address)
        if uri.raw_host not in self.checked:
            await self.resolver.resolve(uri.raw_host,uri.port,family=socket.AF_UNSPEC)
            self.checked.add(uri.raw_host)
        async with self.session.get(address,proxy=self.proxies.get(uri.scheme),**kwargs) as r:
            yield r

async def icy(row,attempt,ctx):
    """Some legacy public streams respond with 'ICY 200 OK' instead of HTTP."""
    i,name,area,address,fmt=row
    start=time.monotonic()
    out=dict(id=i,name=name,area=area,url=address,fmt=fmt,attempt=attempt,
             at=core.datetime.now().astimezone().isoformat(timespec='seconds'),icy=True)
    try:
        async with asyncio.timeout(17):
            if not core.valid(address): raise ValueError('URL')
            uri=URL(address)
            opts={} if uri.scheme=='http' else dict(ssl=ctx,server_hostname=uri.raw_host)
            hosts=await core.Resolver().resolve(uri.raw_host,uri.port,family=socket.AF_UNSPEC)
            peer=hosts[0]['host']
            if not ipaddress.ip_address(peer).is_global: raise ValueError('URL')
            reader,writer=await asyncio.open_connection(peer,uri.port,**opts)
            try:
                msg=(f'GET {uri.raw_path_qs} HTTP/1.1\r\nHost: {uri.raw_authority}\r\n'
                     f'User-Agent: {core.AGENT}\r\nAccept-Encoding: identity\r\nConnection: close\r\n\r\n')
                writer.write(msg.encode('ascii'))
                await writer.drain()
                headers=(await reader.readuntil(b'\r\n\r\n')).decode('latin1').split('\r\n')
                if not headers[0].startswith(('ICY 200','HTTP/1.0 200','HTTP/1.1 200')):
                    raise ValueError('invalid_response')
                mime=next((s.partition(':')[2].strip().lower().split(';')[0] for s in headers
                           if s.lower().startswith('content-type:')),'')
                data=await reader.readexactly(16384)
            finally:
                writer.close()
            out.update(mime=mime,size=len(data),hash=hashlib.sha256(data[:8192]).hexdigest()[:20],
                       target=hashlib.sha256(str(uri).encode()).hexdigest()[:24])
            out.update(await asyncio.to_thread(core.decode,data,mime))
    except TimeoutError: out['status']='timeout'
    except Exception as e: out['status']=type(e).__name__
    out['ms']=round((time.monotonic()-start)*1000)
    return out

def read_pack(path, include_cn=False):
    db = sqlite3.connect(':memory:')
    db.deserialize(gzip.decompress(path.read_bytes()))
    rows = list(db.execute("SELECT rowid,name,code,sources FROM stations WHERE ? OR code!='CN' ORDER BY rowid",
                           (int(include_cn),)))
    db.close()
    return [(i,name,code,s[0],s[1]) for i,name,code,data in rows for s in json.loads(data)]

def sequence_advanced(prior):
    # Some HLS publishers rotate segments under stable filenames.
    seq=[p['sequence'] for p in prior if p.get('sequence') is not None]
    return any(a<b for a,b in zip(seq,seq[1:]))

def needs_test(prior, attempt):
    if not prior: return attempt == 1
    if max(p['attempt'] for p in prior) >= attempt: return False
    if any(p['status']=='HTTP_429' for p in prior): return False
    if any(p.get('notice') for p in prior):return len(prior)<2
    if attempt>=3 and all(p['status'] in ('HTTP_401','HTTP_403','HTTP_404','HTTP_410','cert','HTTP_451','not_audio') for p in prior): return False
    if attempt>=3 and any(p.get('ended') for p in prior): return False
    if any(p['status']=='ok' for p in prior):
        if not any(p.get('hls') for p in prior): return False
        if len({p['tail'] for p in prior if 'tail' in p}) > 1: return False
        if sequence_advanced(prior): return False
    return True

async def run(args):
    records = core.logs(args.results)
    if args.previous:
        with args.previous.open('rb') as handle:
            for line in handle:
                if line.endswith(b'\n') and line.strip():
                    entry=json.loads(line)
                    records[entry['url']].append(entry)
        for history in records.values():history.sort(key=lambda r:r['attempt'])
    only = set(args.only.read_text(encoding='utf-8-sig').splitlines()) if args.only else None
    grouped = collections.defaultdict(list)
    cutoff=time.time()-args.min_age
    for row in read_pack(args.pack,args.include_cn):
        if only is not None and row[3] not in only: continue
        if args.min_age and records[row[3]] and core.datetime.fromisoformat(records[row[3]][-1]['at']).timestamp()>cutoff:
            continue
        if needs_test(records[row[3]],args.attempt):
            grouped[url.urlsplit(row[3]).hostname].append(row)
    size = sum(map(len,grouped.values()))
    print(f'Pass {args.attempt}: {size} URLs / {len(grouped)} hosts', flush=True)
    rng = random.Random(args.attempt)
    for group in grouped.values(): rng.shuffle(group)
    counts, active = collections.Counter(), collections.Counter()
    ready, waiting, pending = [], [], {}
    # Start the largest queues early. Each origin has a separate rate and concurrency limit.
    for h,g in grouped.items(): heapq.heappush(ready,(-len(g),rng.random(),h))
    loop = asyncio.get_running_loop()
    loop.set_default_executor(concurrent.futures.ThreadPoolExecutor(max_workers=48))
    ctx=ssl.create_default_context()
    conn = aiohttp.TCPConnector(limit=args.jobs,limit_per_host=args.host_jobs,resolver=core.Resolver(),
                                ssl=ctx,ttl_dns_cache=600)
    timeout = aiohttp.ClientTimeout(total=args.timeout,connect=args.connect,sock_read=args.timeout-2)
    start = time.monotonic()
    jobs = args.jobs
    async with aiohttp.ClientSession(connector=conn,timeout=timeout,cookie_jar=aiohttp.DummyCookieJar(),
                                     headers={'User-Agent':core.AGENT,'Accept-Encoding':'identity'}) as session:
        client=SystemClient(session) if args.system_proxy else session
        with args.results.open('a',encoding='utf8',buffering=1) as sink:
            while ready or waiting or pending:
                now = time.monotonic()
                while waiting and waiting[0][0]<=now:
                    _,h = heapq.heappop(waiting)
                    heapq.heappush(ready,(-len(grouped[h]),rng.random(),h))
                while ready and len(pending)<jobs:
                    _,_,h = heapq.heappop(ready)
                    row = grouped[h].pop()
                    prior = records[row[3]]
                    legacy = any(p['status']=='ClientResponseError' for p in prior) and (
                        not any(p.get('icy') for p in prior) or
                        (prior[-1].get('icy') and prior[-1]['status']=='timeout'))
                    task = asyncio.create_task(icy(row,args.attempt,ctx) if legacy else
                                               core.probe(client,row,args.attempt,prior[-1] if prior else None))
                    pending[task]=h
                    active[h]+=1
                    if grouped[h] and active[h]<args.host_jobs:
                        heapq.heappush(waiting,(now+args.interval,h))
                delay = max(0,waiting[0][0]-time.monotonic()) if waiting and len(pending)<jobs else None
                if not pending:
                    await asyncio.sleep(delay or 0)
                    continue
                done,_ = await asyncio.wait(pending,timeout=delay,return_when=asyncio.FIRST_COMPLETED)
                for task in done:
                    h=pending.pop(task)
                    result=task.result()
                    sink.write(json.dumps(result,ensure_ascii=False)+'\n')
                    if active[h]==args.host_jobs and grouped[h]:
                        heapq.heappush(waiting,(time.monotonic()+args.interval,h))
                    active[h]-=1
                    counts[result['status']]+=1
                    n=sum(counts.values())
                    if args.control and n%100==0 and args.control.exists():
                        current=args.control.read_text().strip()
                        if current.isdigit(): jobs=min(args.jobs,max(1,int(current)))
                        if current=='stop':
                            ready.clear()
                            waiting.clear()
                            for group in grouped.values(): group.clear()
                    if n%500==0 or n==size:
                        print(f'{n}/{size} after {time.monotonic()-start:.1f}s',counts.most_common(7),flush=True)

if __name__=='__main__':
    p=argparse.ArgumentParser()
    p.add_argument('pack',type=pathlib.Path)
    p.add_argument('results',type=pathlib.Path)
    p.add_argument('--attempt',type=int,default=1)
    p.add_argument('--only',type=pathlib.Path)
    p.add_argument('--include-cn', action='store_true',help='Check the entire catalog, including CN')
    p.add_argument('--previous',type=pathlib.Path,help='Earlier pass log when retrying in a separate file')
    p.add_argument('--min-age',type=int,default=0,help='Minimum seconds since previous request')
    p.add_argument('--control',type=pathlib.Path,help='Optional live concurrency cap, or stop to drain')
    p.add_argument('--system-proxy',action='store_true',help='Honor configured loopback HTTP proxy')
    p.add_argument('--jobs',type=int,default=80)
    p.add_argument('--host-jobs',type=int,default=6)
    p.add_argument('--interval',type=float,default=.22)
    p.add_argument('--timeout',type=int,default=10)
    p.add_argument('--connect',type=int,default=6)
    asyncio.run(run(p.parse_args()))
