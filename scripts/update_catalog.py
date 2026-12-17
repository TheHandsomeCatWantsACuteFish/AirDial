"""Maintain the v3 offline SQLite catalog. Python 3.11+."""
import argparse
import collections
import gzip
import hashlib
import json
import os
from pathlib import Path
import sqlite3
import time
from urllib.parse import urlsplit

import catalog
import filter_cn
from filter_world import reason
from probe_cn import logs
from public_streams import public_url
import world_stations as world

BUNDLE = Path('app/src/main/assets/stations.pack')
ALIASES = {filter_cn.norm(name): filter_cn.norm(group[0])
           for group in filter_cn.ALIASES for name in group}

def sha(data):
    return hashlib.sha256(data).hexdigest()

def read(pack):
    db = sqlite3.connect(':memory:')
    with gzip.open(pack, 'rb') as source:
        data = source.read(128 * 1024**2 + 1)
    if len(data)>128 * 1024**2:
        raise ValueError('Catalog too large')
    db.deserialize(data)
    if db.execute('pragma user_version').fetchone() != (3,) or db.execute('pragma quick_check').fetchone()!=('ok',):
        raise ValueError('Incompatible or corrupt database')
    return db

def write(db, path):
    db.commit()
    db.execute('VACUUM')
    if db.execute('pragma integrity_check').fetchone()!=('ok',):
        raise ValueError('Integrity check failed')
    path.parent.mkdir(exist_ok=True, parents=True)
    tmp = path.with_suffix('.tmp')
    tmp.write_bytes(gzip.compress(db.serialize(),compresslevel=6,mtime=0))
    tmp.replace(path)

def rows(db):
    return {i:[name,cc,area,genre,tags,json.loads(src)] for i,name,cc,area,genre,tags,src in
            db.execute("select rowid,* from stations order by rowid")}

def encode(streams):
    return json.dumps(streams,ensure_ascii=False,separators=(',',':'))

def name_key(cc,name):
    if cc=='CN':
        key=filter_cn.norm(name)
        return cc,ALIASES.get(key,key)
    key=world.key(name)
    return cc,key if len(key)>=3 else name.casefold()

def channel_key(cc,addr):
    return filter_cn.identity(addr) if cc=='CN' else world.channel(addr)

def merge(db, records):
    """Preserve existing order, names and aliases. New candidates stay private until verified."""
    current=rows(db)
    seen=set()
    names=collections.defaultdict(set)
    ids=collections.defaultdict(set)
    by_name={}
    for i,(name,cc,area,genre,search,streams) in current.items():
        by_name[cc,name]=i
        names[name_key(cc,name)].add(i)
        for addr,*_ in streams:
            seen.add(addr)
            if k:=channel_key(cc,addr): ids[cc,k].add(i)
    for old,new in db.execute('select * from cn_renames'):
        if i:=by_name.get(('CN',new)):names[name_key('CN',old)].add(i)
    for cc,old,dest,new in db.execute('select * from world_renames'):
        if i:=by_name.get((dest,new)):names[name_key(cc,old)].add(i)
    last=max(current)
    new_id=last
    touched=set()
    for entry in records:
        item=catalog.normalize(entry)
        if not item: continue
        _,station,stream=item
        addr=public_url(stream[0])
        if not addr or addr in seen: continue
        stream[0]=addr
        name,cc,area=station[:3]
        ident=channel_key(cc,addr)
        provider=ids.get((cc,ident),set()) if ident else set()
        possible=provider or names.get(name_key(cc,name),set())
        if not provider and cc!='CN':
            possible={i for i in possible if current[i][1]==cc and
                      (not area or not current[i][2] or world.key(area)==world.key(current[i][2]))}
            if ident:
                # A provider-specific subchannel ID outweighs an ambiguous name.
                possible={i for i in possible if not any(
                    other and other[0]==ident[0] and other!=ident
                    for other in (world.channel(s[0]) for s in current[i][5]))}
        if len(possible)==1:
            i=next(iter(possible))
        else:
            if (cc,name) in by_name:
                if not area: continue
                name=f'{name} · {area}'
                if (cc,name) in by_name:continue
                station[0]=name
            new_id+=1
            i=new_id
            current[i]=station
            names[name_key(cc,name)].add(i)
            by_name[cc,name]=i
        if len(current[i][5])>=128:continue
        if ident:ids[cc,ident].add(i)
        current[i][5].append(stream)
        touched.add(i)
        seen.add(addr)
    if len(seen)>150000: raise ValueError('Unexpectedly large candidate set')
    for i in sorted(touched):
        row=current[i]
        if i>last:
            db.execute('insert into stations(rowid,name,code,area,genre,keywords,sources) values(?,?,?,?,?,?,?)',
                       (i,*row[:5],encode(row[5])))
        else:
            db.execute('update stations set sources=? where rowid=?',(encode(row[5]),i))
    return len(seen)

def clean_aliases(db):
    db.execute("delete from cn_renames where not exists "
               "(select 1 from stations where code='CN' and name=current_name)")
    db.execute("delete from world_renames where not exists "
               "(select 1 from stations where code=current_code and name=current_name)")

def public_seed(db, audit):
    """One-time conversion from an older, locally checked catalog for public distribution."""
    used=set()
    original=rows(db)
    unchanged={s[0] for r in original.values() for s in r[5] if public_url(s[0])==s[0]}
    for i,row in original.items():
        keep=[]
        for old,fmt,rate in row[5]:
            addr=public_url(old)
            if not addr or addr in used:continue
            if old!=addr:
                if addr in unchanged:continue
                if not audit.get(addr):raise ValueError('Missing verification for changed public URL')
                if reason(audit[addr]):continue
            used.add(addr)
            keep.append([addr,fmt,rate])
        if not keep:db.execute("delete from stations where rowid=?",(i,))
        elif keep!=row[5]:db.execute("update stations set sources=? where rowid=?",(encode(keep),i))
    clean_aliases(db)
    return len(used)

def select(db, previous, history, day):
    """A single scan is insufficient to retire an existing route. Failed new routes never enter."""
    old={s[0]:row[1] for row in rows(previous).values() for s in row[5]}
    candidates=rows(db)
    routes={s[0] for row in candidates.values() for s in row[5]}
    if routes!=set(history) or not old.keys()<=routes: raise ValueError('Incomplete coverage')
    for i,row in candidates.items():
        for addr,*_ in row[5]:
            h=history[addr]
            if not h or [r['attempt'] for r in h]!=list(range(1,len(h)+1)) or any(
                    r['id']!=i or r['area']!=row[1] or r['name']!=row[0] for r in h):
                raise ValueError('Probe log does not match candidate catalog')
            if len(h)<2 and reason(h) and h[0]['status']!='HTTP_429':
                raise ValueError('Unconfirmed failure or HLS')
    passed={a for a,h in history.items() if not reason(h)}
    totals=collections.Counter(old.values())
    successes=collections.Counter(cc for a,cc in old.items() if a in passed)
    if len(old.keys() & passed)<len(old)*.70:
        raise ValueError('Mass connectivity failure, keep the last release')
    frozen={cc for cc,n in totals.items() if n>=20 and successes[cc]<n*.5}
    # Resolve redirect aliases globally, including candidates entered under other countries.
    # Keep established working URLs first. A common audio intro alone is never identity.
    known=set()
    redundant=set()
    for addr in sorted(passed,key=lambda a:(a not in old,not a.startswith('https:'),len(a),a)):
        identities={('path',world.endpoint(addr))}
        target=next((p['target'] for p in reversed(history[addr])
                     if p['status']=='ok' and p.get('target')),None)
        if target: identities.add(('destination',target))
        if addr not in old and known.intersection(identities):
            redundant.add(addr)
        else:
            known.update(identities)
    db.execute('create table if not exists failures(digest text primary key,day integer)')
    failed=dict(db.execute('select * from failures'))
    db.execute('delete from failures')
    kept=set()
    for i,row in candidates.items():
        validated,grace=[],[]
        for stream in row[5]:
            addr=stream[0]
            if addr in redundant:continue
            h=history[addr]
            if addr in passed:
                success=[r for r in h if r['status']=='ok']
                if any(r.get('hls') for r in success):stream[1]='HLS'
                elif addr not in old:
                    codec=success[-1]['codec']
                    stream[1]={'mp3float':'MP3','vorbis':'Vorbis','opus':'Opus'}.get(codec,codec.upper())
                validated.append(stream)
                continue
            if addr not in old:continue
            digest=sha(addr.encode())
            # Runner-specific blocking, throttling and regional outages are inconclusive.
            uncertain=row[1] in frozen or any(r['status'] in ('HTTP_429','HTTP_451','HTTP_403') for r in h)
            if not uncertain:
                if digest in failed and failed[digest]<day:continue
                db.execute('insert into failures values(?,?)',(digest,day))
            grace.append(stream)
        # Stable ties avoid reshuffling working primary streams for small latency fluctuations.
        validated.sort(key=lambda s: (sum(r['status']=='ok' for r in history[s[0]])/len(history[s[0]]),
                        s[0].startswith('https:'),s[0] in old,min(s[2],320)),reverse=True)
        if len(validated)>2:
            host=urlsplit(validated[0][0]).hostname
            alt=next((k for k,s in enumerate(validated) if urlsplit(s[0]).hostname!=host),None)
            if alt:validated.insert(1,validated.pop(alt))
        result=[]
        for stream in validated+grace:
            kept.add(stream[0])
            result.append(stream)
        if not result:
            db.execute('delete from stations where rowid=?',(i,))
        else:
            db.execute('update stations set sources=? where rowid=?',(encode(result),i))
    if len(kept & old.keys())<.85*len(old):
        raise ValueError('Too many removals in one update')
    clean_aliases(db)
    return dict(probed=len(routes),valid=len(passed),added=len(kept-old.keys()),
                duplicates=len(redundant),removed=len(old.keys()-kept),retained_unconfirmed=len(kept-passed),
                protected_regions=sorted(frozen))

def manifest(pack, revision):
    db=read(pack)
    data=rows(db)
    urls=[s[0] for r in data.values() for s in r[5]]
    if not 30000<=len(data)<=150000 or sum(r[1]=='CN' for r in data.values())<500:
        raise ValueError('Catalog size guard failed')
    if len(urls)!=len(set(urls)) or not all(public_url(u)==u for u in urls):
        raise ValueError('Duplicate or non-public URL in release')
    if not all(1<=len(r[5])<=128 for r in data.values()):raise ValueError('Invalid station')
    return dict(schema=3,revision=int(revision),stations=len(data),streams=len(urls),
                sha256=sha(pack.read_bytes()),bytes=pack.stat().st_size)

def main():
    p=argparse.ArgumentParser()
    p.add_argument('mode',choices=['prepare','filter','seed','publish-seed','check'])
    p.add_argument('--work',type=Path,default=Path('out/update'))
    p.add_argument('--input',type=Path)
    args=p.parse_args()
    work=args.work
    work.mkdir(parents=True,exist_ok=True)
    base=work/'previous.pack'
    dest=work/'release'
    dest.mkdir(exist_ok=True)
    output=dest/'stations.pack'
    if args.mode=='seed':
        db=read(args.input)
        print('Public URLs',public_seed(db,logs(work/'clean.jsonl')))
        write(db,BUNDLE)
        return
    if args.mode=='prepare':
        db=read(base)
        records=json.loads(args.input.read_text(encoding='utf8')) if args.input else catalog.download()
        if not 10000<=len(records)<=100000: raise ValueError('Incomplete community directory')
        print('Candidates',merge(db,records))
        write(db,work/'candidates.pack')
        return
    if args.mode=='check':
        print(json.dumps(manifest(args.input or BUNDLE,int(time.time()))))
        return
    if args.mode=='filter':
        db=read(work/'candidates.pack')
        report=select(db,read(base),logs(work/'checks.jsonl'),int(time.time()//86400))
        print(json.dumps(report))
        if os.getenv('GITHUB_STEP_SUMMARY'):
            with open(os.environ['GITHUB_STEP_SUMMARY'],'a',encoding='utf8') as f:
                f.write('## WanderDial 线路检测\n\n')
                for k,val in report.items():f.write(f'- {k} = {val}\n')
        write(db,output)
    else:output.write_bytes(BUNDLE.read_bytes())
    m=manifest(output,int(time.time()))
    print(json.dumps(m))
    (dest/'manifest.json').write_text(json.dumps(m,indent=2)+'\n',encoding='utf8')

if __name__=='__main__':main()
