"""Publish a non-CN catalog from local check logs, preserving the CN directory."""
import argparse, collections, csv, gzip, json, sqlite3, statistics
from pathlib import Path
from urllib.parse import urlsplit
from filter_cn import report_line,verdict
from probe_cn import logs
from probe_world import sequence_advanced
from world_stations import read_sources,groups,display,key,endpoint,channel,similar_name

def reason(history):
    for r in history:
        if r.get('notice'):
            return {'restricted':'地区限制提示音','demo':'演示音频','temporary':'多个频道共用的临时节目'}[r['notice']]
    states={r['status'] for r in history}
    if 'ok' not in states:
        if 'HTTP_429' in states: return '服务限流，未确认可播'
        if states<={'cert','tls'}: return '证书或 TLS 错误'
        if states<={'HTTP_401','HTTP_403','HTTP_451'}: return '访问受限'
        if states & {'not_hls','playlist_too_big','manifest_depth','redirect_limit','ValueError'}:
            return '未能验证直播清单或跳转'
    status=verdict(history)
    if status in ('清单未更新','未能确认直播更新') and sequence_advanced(history): return ''
    return status

def rank(line,history):
    addr,fmt,rate=line.stream
    ok=[p for p in history if p['status']=='ok']
    ms=statistics.median(p['ms'] for p in ok)
    return (len(ok)/len(history),addr.startswith('https:'),ms<6000,
            len(ok)>1,min(rate,256),-ms,-len(addr))

def preferred(group,split):
    votes=collections.Counter((s.country,key(s.name)) for s in group)
    def scoring(s):
        return (s.country!='ZZ',s.row not in split,votes[s.country,key(s.name)],
                s.name==display(s.name),-s.order)
    leader=max(group,key=scoring)
    name=display(leader.name)
    for number in ('1','2'):
        if any(channel(r.address)==('npo','radio'+number) for r in group):
            name='NPO Radio '+number
            leader=next((s for s in group if s.name==name),leader)
    if any(channel(r.address)==('streamerr','italiavera') for r in group):
        leader=next((s for s in group if s.country=='IT' and 'Antenna Web' in s.name),leader)
        name=leader.name.lstrip('_')
    if any(channel(r.address)==('rp','main') for r in group): name='Radio Paradise Main Mix'
    if len(group)>10 and all(s.name.lower().startswith('antenna web') for s in group):
        name='Antenna Web'
    return leader,name

def process(data,history):
    for s in data:
        checks=history.get(s.address,[])
        if not checks or 1 not in [p['attempt'] for p in checks]:
            raise ValueError('Incomplete first pass')
        if len(checks)==1 and reason(checks) and checks[0]['status']!='HTTP_429':
            raise ValueError('Retry unsuccessful streams and HLS before publishing')
        if len(set(p['attempt'] for p in checks))!=len(checks):raise ValueError('Duplicate attempt')
        if any(p['id']!=s.row or p['area']!=s.country or p['name']!=s.name for p in checks):
            raise ValueError('Log refers to a different catalog')
    if len(data)!=len(history): raise ValueError('Unexpected URLs')
    good={addr:[p for p in h if p['status']=='ok'] for addr,h in history.items()}
    excluded={addr:reason(h) for addr,h in history.items()}
    targets={addr:v[-1]['target'] for addr,v in good.items() if v and v[-1].get('target') and not excluded[addr]}
    clusters=groups(data,targets)
    origins=collections.defaultdict(list)
    for ix,g in enumerate(clusters):
        for s in g: origins[s.row].append(ix)
    split={row for row,ids in origins.items() if len(set(ids))>1}
    chosen={}
    labels={}
    for ix,g in enumerate(clusters):
        eligible=[s for s in g if not excluded[s.address]]
        if not eligible: continue
        # Within an exact duplicate set prefer the shortest clean link and HTTPS.
        seen=set()
        keep=[]
        for s in sorted(eligible,key=lambda r:(r.address!=endpoint(r.address),
                                                not r.address.startswith('https:'),len(r.address),r.order)):
            addr=s.address
            ids={('url',endpoint(addr))}
            if addr in targets: ids.add(('target',targets[addr]))
            duplicate=seen.intersection(ids)
            seen.update(ids)
            if duplicate:
                excluded[addr]='重复地址或相同最终播放入口'
                continue
            checks=good[addr]
            if any(p.get('hls') for p in checks): s.stream[1]='HLS'
            else:
                codec=checks[-1]['codec']
                s.stream[1]={'mp3float':'MP3','mp3':'MP3','aac':'AAC','aac_latm':'AAC',
                             'vorbis':'Vorbis','flac':'FLAC','opus':'Opus'}.get(codec,codec.upper())
            keep.append(s)
        keep.sort(key=lambda r:rank(r,history[r.address]),reverse=True)
        if len(keep)>2:
            first=urlsplit(keep[0].address).hostname
            alt=next((i for i,s in enumerate(keep) if urlsplit(s.address).hostname!=first),None)
            if alt:keep.insert(1,keep.pop(alt))
        chosen[ix]=keep
        labels[ix]=preferred(g,split)
    if not chosen: raise ValueError('No streams validated')
    counts=collections.Counter((leader.country,name.casefold()) for leader,name in labels.values())
    occupied=set()
    positions={}
    output={}
    final={}
    aliases={}
    for ix,keep in chosen.items():
        g=clusters[ix]
        leader,name=labels[ix]
        country=leader.country
        area=leader.area or next((s.area for s in g if s.country==country and s.area),'')
        if counts[country,name.casefold()]>1:
            qualifier=area or urlsplit(keep[0].address).hostname
            name=f'{name} · {qualifier}'
        base=name
        seq=1
        while (country,name.casefold()) in occupied:
            seq+=1
            name=f'{base} ({seq})'
        occupied.add((country,name.casefold()))
        query=' '.join(dict.fromkeys([name.lower(),*[s.keywords for s in g if s.row not in split or s.row==leader.row]]))
        output[ix]=(name,country,area,leader.genre,query,
                    json.dumps([s.stream for s in keep],ensure_ascii=False,separators=(',',':')))
        for n,s in enumerate(keep):positions[s.address]=n
        for s in g:final[s.address]=(country,name)
    # Old versions stored a station by code/name plus its original ordered URLs.
    # If an old row contained local namesakes, follow its first surviving route.
    for s in data:
        old=(s.country,s.name)
        if old in aliases: continue
        kept=[ix for ix in dict.fromkeys(origins[s.row]) if ix in chosen]
        if not kept:continue
        def affinity(ix):
            label,cc=output[ix][:2]
            return (old==(cc,label),key(s.name)==key(label) and cc==s.country,
                    similar_name(s.name,label) and cc==s.country,
                    any(x.row==s.row for x in chosen[ix]))
        idx=max(kept,key=affinity)
        aliases[old]=(output[idx][1],output[idx][0])
    aliases={old:new for old,new in aliases.items() if old!=new}
    print('Old rows',len(origins),'split',len(split),'input groups',len(clusters),
          'merged groups',sum(len({s.row for s in g})>1 for g in clusters),
          'all excluded',len(clusters)-len(output),'renamed',len(aliases))
    print('Kept stations',len(output),'streams',len(positions),'backups',len(positions)-len(output),
          'with backups',sum(len(g)>1 for g in chosen.values()))
    print('Distribution',sorted(collections.Counter(map(len,chosen.values())).items()))
    print('Reasons',collections.Counter(r for r in excluded.values() if r))
    print('Checks',sum(map(len,history.values())),'HLS',sum(s.stream[1]=='HLS' for g in chosen.values() for s in g))
    return output,aliases,positions,final,excluded,clusters

def write_database(db,pack,output,aliases,positions,clusters):
    domestic=list(db.execute("SELECT rowid,* FROM stations WHERE code='CN' ORDER BY rowid"))
    maxid=db.execute("SELECT max(rowid) FROM stations").fetchone()[0]
    db.execute("DELETE FROM stations WHERE code!='CN'")
    db.execute("DROP TABLE IF EXISTS world_renames")
    db.execute("CREATE TABLE world_renames(old_code TEXT,old_name TEXT,current_code TEXT,current_name TEXT,"
               "PRIMARY KEY(old_code,old_name)) WITHOUT ROWID")
    db.executemany('INSERT INTO world_renames VALUES(?,?,?,?)',((*old,*new) for old,new in aliases.items()))
    used=set()
    for ix,station in output.items():
        rowid=clusters[ix][0].row
        if rowid in used:
            maxid+=1
            rowid=maxid
        used.add(rowid)
        db.execute('INSERT INTO stations(rowid,name,code,area,genre,keywords,sources) VALUES(?,?,?,?,?,?,?)',
                   (rowid,*station))
    db.execute("CREATE UNIQUE INDEX IF NOT EXISTS station_identity ON stations(code,name)")
    db.execute('PRAGMA user_version=3')
    db.commit()
    db.execute('VACUUM')
    assert db.execute("PRAGMA integrity_check").fetchone()==('ok',)
    assert list(db.execute("SELECT rowid,* FROM stations WHERE code='CN' ORDER BY rowid"))==domestic
    assert not db.execute("SELECT 1 FROM world_renames a WHERE NOT EXISTS (SELECT 1 FROM stations b "
                          "WHERE a.current_code=b.code AND a.current_name=b.name)").fetchone()
    addresses=[r[0] for raw, in db.execute("SELECT sources FROM stations WHERE code!='CN'") for r in json.loads(raw)]
    assert len(set(addresses))==len(addresses)==len(positions) and set(addresses)==set(positions)
    print('All stations',db.execute('SELECT count(*) FROM stations').fetchone()[0])
    pack.parent.mkdir(exist_ok=True,parents=True)
    temp=pack.with_suffix('.tmp')
    temp.write_bytes(gzip.compress(db.serialize(),compresslevel=6,mtime=0))
    temp.replace(pack)

def write_report(path,summary,data,history,output,positions,final,excluded):
    from babel import Locale
    territories=dict(Locale.parse('zh_Hans_CN').territories)
    territories['ZZ']='未标注地区'
    path.parent.mkdir(exist_ok=True,parents=True)
    regions=collections.defaultdict(lambda:[set(),0,0,0,0,0,0,0])
    with path.open('w',encoding='utf-8-sig',newline='') as f:
        w=csv.writer(f)
        w.writerow(['原始条目编号','原地区代码','原国家或地区','原台名','原州省或城市','归并地区代码','归并国家或地区','归并台名','处理结果','线路位置',
                    '原因','原标注格式','实际编码','探测次数','解码成功次数','清单尾段变化次数','分片序号递增','成功耗时中位数毫秒',
                    '各轮结果','首次检测','末次检测','线路域名','原地址'])
        for s in data:
            addr=s.address
            h=history[addr]
            ok=[r for r in h if r['status']=='ok']
            tails=[r['tail'] for r in h if 'tail' in r]
            kept=addr in positions
            origin=regions[s.country]
            origin[0].add(s.row)
            origin[1]+=1
            origin[2]+=int(kept)
            origin[3]+=int(excluded[addr].startswith('重复'))
            role=('主线路' if positions.get(addr)==0 else f'备用 {positions[addr]}') if kept else ''
            cc,label=final.get(addr,('',''))
            w.writerow(report_line([s.row,s.country,territories.get(s.country,s.country),s.name,s.area,
                      cc,territories.get(cc,cc),label,'保留' if kept else '剔除',
                      role,excluded[addr],h[0]['fmt'],ok[-1]['codec'] if ok else '',len(h),len(ok),
                      sum(a!=b for a,b in zip(tails,tails[1:])) if tails else '',
                      '是' if sequence_advanced(h) else '',
                      round(statistics.median(p['ms'] for p in ok)) if ok else '',
                      ' / '.join(p['status'] for p in h),h[0]['at'],h[-1]['at'],urlsplit(addr).hostname,addr]))
    for _,cc,_,_,_,raw in output.values():
        dest=regions[cc]
        n=len(json.loads(raw))
        dest[4]+=1
        dest[5]+=n
        dest[6]+=int(n>1)
        dest[7]+=n-1
    summary.parent.mkdir(exist_ok=True,parents=True)
    with summary.open('w',encoding='utf-8-sig',newline='') as f:
        w=csv.writer(f)
        w.writerow(['地区代码','国家或地区','原条目','原线路','原线路中保留','重复线路','未通过验证','归并后电台','归并后线路','有备用的电台','备用线路'])
        for cc,(old,total,kept,dup,*now) in sorted(regions.items(),key=lambda r:(-r[1][4],r[0])):
            w.writerow([cc,territories.get(cc,cc),len(old),total,kept,dup,total-kept-dup,*now])

if __name__=='__main__':
    p=argparse.ArgumentParser()
    for item in ('pack','checks','output','report','summary'):p.add_argument(item,type=Path)
    p.add_argument('--export',type=Path,help='Original Radio Browser JSON array, for local editions')
    args=p.parse_args()
    db=sqlite3.connect(':memory:')
    db.deserialize(gzip.decompress(args.pack.read_bytes()))
    if db.execute('PRAGMA user_version').fetchone()[0]!=2:raise ValueError('Use the CN-checked snapshot')
    data=read_sources(db,args.export)
    log=logs(args.checks)
    for h in log.values():h.sort(key=lambda x:x['attempt'])
    result,aliases,positions,final,excluded,clusters=process(data,log)
    write_report(args.report,args.summary,data,log,result,positions,final,excluded)
    write_database(db,args.output,result,aliases,positions,clusters=clusters)
