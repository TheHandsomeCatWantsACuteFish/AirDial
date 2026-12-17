"""Publish a content-addressed pack before switching the small release manifest."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import tempfile

TAG='catalog-v1'

def gh(*args, read=False):
    result=subprocess.run(['gh','release',*args,'--repo',os.environ['GITHUB_REPOSITORY']],
                          text=True,stdout=subprocess.PIPE if read else None,check=True)
    return result.stdout

def info(path):
    data=json.loads(path.read_text(encoding='utf-8'))
    if (data['schema']!=3 or not re.fullmatch('[a-f0-9]{64}',data['sha256']) or
            not 30000<=data['stations']<=150000 or not data['stations']<=data['streams']<=300000 or
            not 0<data['bytes']<=24*1024**2 or not isinstance(data['revision'],int)):
        raise ValueError('Bad manifest')
    return data

def pack_name(data):
    return 'stations-'+data['sha256']+'.pack'

def verify(path, data):
    if path.stat().st_size!=data['bytes'] or hashlib.sha256(path.read_bytes()).hexdigest()!=data['sha256']:
        raise ValueError('Catalog checksum failed')

def download(name,target):
    gh('download',TAG,'--pattern',name,'--output',str(target))

def previous(work):
    work.mkdir(exist_ok=True,parents=True)
    download('manifest.json',work/'previous.json')
    m=info(work/'previous.json')
    download(pack_name(m),work/'previous.pack')
    verify(work/'previous.pack',m)

def publish(folder,seed):
    m=info(folder/'manifest.json')
    source=folder/'stations.pack'
    verify(source,m)
    asset=folder/pack_name(m)
    shutil.copyfile(source,asset)
    if seed:
        # Never overwrite an existing catalog on a code push or a repeated seed request.
        gh('create',TAG,str(asset),str(folder/'manifest.json'),'--target',os.environ['GITHUB_SHA'],
           '--title','世界之声 · 在线电台目录','--notes',
           '供 WanderDial 自动更新使用。请保留此标签及其附件。应用安装包单独发布。',
           '--prerelease','--latest=false')
    else:
        download('manifest.json',folder/'live.json')
        old=info(folder/'live.json')
        if old!=info(folder/'previous.json') or m['revision']<=old['revision']:
            raise RuntimeError('The published catalog changed. Start a new run.')
        assets=json.loads(gh('view',TAG,'--json','assets',read=True))['assets']
        if asset.name not in {a['name'] for a in assets}:
            gh('upload',TAG,str(asset))
        with tempfile.TemporaryDirectory() as d:
            check=Path(d)/'check.pack'
            download(asset.name,check)
            verify(check,m)
        gh('upload',TAG,str(folder/'manifest.json'),'--clobber')
    download('manifest.json',folder/'published.json')
    if info(folder/'published.json')!=m:raise RuntimeError('Manifest verification failed')
    download(asset.name,folder/'published.pack')
    verify(folder/'published.pack',m)
    print(f"Published {m['stations']} stations and {m['streams']} routes")
    if not seed:
        # Remove only our own versioned packs. Keep two prior editions for slow clients.
        older=[a for a in assets if re.fullmatch(r'stations-[a-f0-9]{64}\.pack',a['name'])
               and a['name'] not in (asset.name,pack_name(old))]
        for stale in sorted(older,key=lambda a:a['createdAt'],reverse=True)[2:]:
            gh('delete-asset',TAG,stale['name'],'--yes')

if __name__=='__main__':
    p=argparse.ArgumentParser()
    p.add_argument('mode',choices=['previous','publish','seed'])
    p.add_argument('work',type=Path)
    args=p.parse_args()
    if args.mode=='previous':previous(args.work)
    else:publish(args.work,args.mode=='seed')
