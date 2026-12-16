"""Station identity rules for catalog rows outside CN. No online lookups."""
import collections
from dataclasses import dataclass
import json
import re
import unicodedata
from urllib.parse import urlsplit,urlunsplit
import catalog

@dataclass
class Source:
    order: int
    row: int
    name: str
    country: str
    area: str
    genre: str
    keywords: str
    stream: list
    home: str
    region: str

    @property
    def address(self):
        return self.stream[0]

def metadata(path):
    # Use the same original export as catalog.py, not a newer online directory.
    out={}
    for item in json.loads(path.read_text(encoding='utf-8-sig')):
        record=catalog.normalize(item)
        if not record: continue
        addr=record[2][0]
        if addr not in out:
            out[addr]=(record[1][2],item.get('homepage') or '',item.get('iso_3166_2') or '',record[1][4])
    return out

def read_sources(db,export):
    meta=metadata(export) if export else {}
    data=[]
    for i,name,cc,area,genre,search,raw in db.execute(
            "SELECT rowid,* FROM stations WHERE code!='CN' ORDER BY rowid"):
        for stream in json.loads(raw):
            if export and stream[0] not in meta: raise ValueError('Use the original JSON export for this snapshot')
            state,site,region,tags=meta.get(stream[0],(area,'','',search))
            try: home=(urlsplit(site).hostname or '').removeprefix('www.')
            except ValueError: home=''
            data.append(Source(len(data),i,name,cc,state,genre,tags,stream,home,region))
    return data

def clean(s):
    return unicodedata.normalize('NFKC',s).strip()

# Keep FM/AM frequencies, language, local editions and subchannel numbers.
CODEC=r'(?:he[- ]?)?aac(?:p|\+|plus)?|mp3|ogg|opus|vorbis|flac|hls|m3u8|mpeg|lossless'
RATE=r'(?:[0-9]{2,4}\s*k(?:bps|b/s|bit(?:/s|s)?)?)'
FORMAT=re.compile(rf'(?i)[\s\(\[{{|/·–—_-]+(?:official )?(?:{CODEC}|{RATE})(?:[\s/+,._-]*(?:{CODEC}|{RATE}|hd|stereo|[0-9]{{2,3}}))*[\s\])}}]*$')

def display(name):
    s=name.strip()
    s=re.sub(r'(?i)(flac|ogg)\+meta(?:data)?$',r'\1',s)
    if s.lower().startswith('bbc '):
        s=re.sub(r'(?i)\s*\(UK-HLS-Akamai\)$','',s)
    while (m:=FORMAT.search(s)) and m.start()>1:
        s=s[:m.start()].rstrip(' -–—/|([,')
    return s or name

def key(name):
    text=clean(display(name)).casefold()
    text=re.sub(r'^bbc radio one\b','bbc radio 1',text)
    text=re.sub(r'(\d),(?=\d)',r'\1.',text)
    text=re.sub(r'(?<=\d)\s*(?:mhz|fm)\b', '',text)
    text=re.sub(r'\bfm\s*(?=\d{2,3}[.]\d\b)','',text)
    text=re.sub(r'(?<!\d)[.]|[.](?!\d)','',text)
    return re.sub(r'[\s_:\-‐‑–—|/·,\'’"“”()\[\]{}!]+','',text)

def similar_name(a,b):
    """Corroborate an existing shared label without linking different frequencies."""
    def reduced(name):
        text=key(name)
        text=re.sub(r'^(?:radio|rtbf)|(?:radio|live)$','',text)
        text=text.replace('ü','ue').replace('ö','oe').replace('ä','ae')
        return ''.join(c for c in unicodedata.normalize('NFKD',text) if not unicodedata.combining(c))
    x,y=reduced(a),reduced(b)
    return bool(x and y) and x==y

def endpoint(addr):
    """Remove fragments and known tracking parameters only. Keep station selectors."""
    p=urlsplit(addr)
    query=[]
    for pair in p.query.split('&'):
        k=pair.partition('=')[0].lower()
        if not pair or k.startswith(('utm_','aw_')) or k in {
                'listenerid','playsessionid','nocache','awparams','referrer','referer'}: continue
        if p.hostname.endswith('.radiofrance.fr') and k=='id' and p.path.strip('/'): continue
        if p.hostname.endswith('.streamabc.net') and k in ('sabc','amsparams'): continue
        if p.hostname.endswith('.audiocdn.com') and k=='uuid':continue
        if p.hostname=='stream.live.vc.bbcmedia.co.uk' and k in ('s','e','h'): continue
        if p.hostname.endswith('.streamtheworld.com') and k in ('dist','_','uuid','t302','ref'): continue
        if p.hostname=='stream.radiojar.com' and k in ('rj-ttl','rj-tok'): continue
        query.append(pair)
    return urlunsplit(p._replace(fragment='',query='&'.join(query)))

def channel(addr):
    """Provider-specific station IDs. Never treat an entire network as one station."""
    p=urlsplit(addr)
    h=p.hostname
    path=p.path.strip('/')
    if h in ('stream.zeno.fm','stream.zenolive.com') and re.fullmatch(r'[a-zA-Z0-9_-]{6,}',path):
        return ('zeno',path)
    if h=='stream.laut.fm' and path: return ('laut',path)
    if h.endswith('.somafm.com') and (m:=re.fullmatch(r'([\w-]+?)-\d+k?-(?:mp3|aac|aacp|ogg|opus)',path)):
        return ('soma',m[1])
    if h.endswith('.radioparadise.com') and path=='rp_192m.ogg':return ('rp','main')
    if h.endswith('.radioparadise.com') and path=='serenity':return ('rp','serenity')
    if h.endswith('.radioparadise.com') and (m:=re.fullmatch(r'(?:(.+)-)?(24|32|64|96|128|192|256|320|flacm?|flacbg)',path)):
        return ('rp','main' if m[1] in (None,'aac','mp3','ti-main') else m[1])
    if h in ('stream.radiofrance.fr','icecast.radiofrance.fr','direct.fipradio.fr','direct.franceinter.fr','direct.francemusique.fr','radio-metadata.fr'):
        name=path.removeprefix('live/').split('/')[0]
        name=re.sub(r'(?:[-_](?:lofi|midfi|hifi))?[.](?:aac|mp3|m3u8)$','',name)
        name={'fip-webradio3':'fipgroove','fip-webradio4':'fiprock','fip-webradio5':'fipnouveautes',
              'fip-webradio6':'fipreggae','fip-webradio8':'fipelectro','fipmonde':'fipworld'}.get(name,name)
        if name: return ('rf',name)
    if (h=='italiavera.radioca.st' and path=='stream') or (
            h=='halo.streamerr.co' and path=='listen/italiavera/stream.mp3'):
        return ('streamerr','italiavera')
    if h=='stream.srg-ssr.ch' and (m:=re.match(r'(?:m|srgssr)/([^/]+)/',path)):
        return ('srg',{'drsmw':'srfmw','drs4news':'srf4news'}.get(m[1],m[1]))
    if h.endswith(('.bbci.co.uk','.bbcmedia.co.uk','.bbc.co.uk')) or (
            h.endswith('.akamaized.net') and 'bbc_' in path):
        if m:=re.search(r'(?:^|/)(bbc_[a-z0-9_]+)(?:/|[.]|$)',path):
            return ('bbc',m[1])
    if h.endswith('.streamtheworld.com'):
        station=path.removeprefix('api/livestream-redirect/').split('/')[0]
        station=re.sub(r'(?i)(?:[.](?:aac|mp3|m3u8)|_(?:SC|HLS))$','',station)
        # SAM04AAC33 and SAM04AAC34 are independent mounts, not bitrates.
        station=re.sub(r'(?:AAC|MP3)$','',station)
        if len(station)>2: return ('stw',station.removesuffix('_PREM').upper())
    if h=='icecast.omroep.nl' and (m:=re.fullmatch(r'(.+?)(?:-bb|-sb)?-(?:aac|mp3)',path)):
        return ('npo',m[1])
    if h=='streams.fluxfm.de' and (m:=re.match(r'([^/]+)/(?:mp3|aac)-\d+/',path)):
        return ('flux',m[1])
    if h.endswith('.ihrhls.com') and (m:=re.match(r'(zc[0-9]+)(?:/|$)',path)): return ('ihr',m[1])
    if h=='live.amperwave.net' and (m:=re.fullmatch(r'direct/(.+?)(?:mp3|aac)-i[mb]c\d*',path)):
        return ('amp',m[1])
    if h.endswith('.audiocdn.com') and (m:=re.fullmatch(r'(\d+)_\d+k',path)): return (h,m[1])
    if (h.endswith('.kexp.org') or h=='kexp.streamguys1.com') and re.fullmatch(r'kexp\d+\.(mp3|aac)',path):
        return ('kexp','main')
    if h.endswith('.streamabc.net') and (m:=re.fullmatch(r'(.+)-(?:mp3|aac|aacplus)-\d+-\d+',path)):
        return (h,m[1])
    return None

def groups(sources,targets):
    parent=list(range(len(sources)))
    seen={}
    def root(x):
        while parent[x]!=x:
            parent[x]=parent[parent[x]]
            x=parent[x]
        return x
    def join(a,b):
        a,b=root(a),root(b)
        if a!=b: parent[max(a,b)]=min(a,b)
    def link(k,i):
        join(seen.setdefault(k,i),i)

    names=collections.defaultdict(list)
    for s in sources:
        i,addr=s.order,s.address
        link(('path',endpoint(addr).split('://',1)[1]),i)
        if addr in targets: link(('target',targets[addr]),i)
        if ident:=channel(addr): link(('provider',ident),i)
        k=key(s.name)
        names[(s.country,k if len(k)>=3 else s.name.casefold())].append(s)

    # Within each name, split known local editions. Avoid using a missing state as
    # a bridge between two known cities. Streaming provider homepages are often shared.
    anchors={i:key(sources[root(i)].name) for i in range(len(sources))}
    for rows in names.values():
        if len(rows)<2: continue
        known={r.region for r in rows if r.region}
        states={key(r.area) for r in rows if r.area}
        conflicting=len(known)>1 or (len(states)>1 and not known)
        providers=collections.defaultdict(set)
        for r in rows:
            ident=channel(r.address)
            if ident and ident[0] in ('bbc','srg','rf','rp','soma','ihr','amp','stw','npo','flux'):
                providers[ident[0]].add(ident[1])
        distinct=any(len(ids)>1 for ids in providers.values())
        for idx,a in enumerate(rows):
            for b in rows[:idx]:
                if root(a.order)==root(b.order): continue
                if anchors[a.order]!=anchors[b.order] and not similar_name(anchors[a.order],anchors[b.order]):
                    continue
                aid,bid=channel(a.address),channel(b.address)
                if distinct and aid!=bid: continue
                if conflicting:
                    same_region=(a.region and a.region==b.region) or (a.area and key(a.area)==key(b.area))
                    common_site=(a.home and a.home==b.home and a.home not in
                                 {'amperwave.net','ais-sa1.streamon.fm','streaming.live365.com','iheart.com',
                                  'facebook.com','stream.zeno.fm','zeno.fm','radio.net','tunein.com',
                                  'onlineradiobox.com','playerservices.streamtheworld.com'})
                    if not same_region and not common_site:
                        pa,pb=urlsplit(a.address),urlsplit(b.address)
                        if (pa.netloc!=pb.netloc or not pa.port or pa.path.split(';')[0]!=pb.path.split(';')[0]):
                            continue
                join(a.order,b.order)
    grouped=collections.defaultdict(list)
    for s in sources: grouped[root(s.order)].append(s)
    return list(grouped.values())
