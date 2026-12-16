"""Build an offline directory from a Radio Browser JSON export (Python 3.10+)."""
import argparse
import collections
import gzip
import ipaddress
import json
import pathlib
import random
import re
import shutil
import socket
import sqlite3
import tempfile
import unicodedata
import urllib.parse
import urllib.request

ROOT = pathlib.Path(__file__).resolve().parents[1]
OUTPUT = ROOT / "app/src/main/assets/stations.pack"
CN = dict(part.split(":") for part in (
    "BJ:北京 TJ:天津 HE:河北 SX:山西 NM:内蒙古 LN:辽宁 JL:吉林 HL:黑龙江 SH:上海 JS:江苏 "
    "ZJ:浙江 AH:安徽 FJ:福建 JX:江西 SD:山东 HA:河南 HB:湖北 HN:湖南 GD:广东 GX:广西 "
    "HI:海南 CQ:重庆 SC:四川 GZ:贵州 YN:云南 XZ:西藏 SN:陕西 GS:甘肃 QH:青海 NX:宁夏 "
    "XJ:新疆 HK:香港 MO:澳门 TW:台湾").split())
FEATURED = [
    ("CN", "CNR-3 音乐之声"), ("CN", "北京交通广播"), ("FR", "FIP"),
    ("CN", "CNR-1 中国之声"), ("US", "Jazz24"), ("CN", "广东音乐之声"),
    ("GB", "BBC World Service"), ("CN", "上海动感101"), ("CH", "Radio Swiss Jazz"),
    ("CN", "浙江之声"), ("FR", "France Musique"), ("CN", "清晨音乐台"),
    ("GB", "Classic FM"), ("CN", "第一财经"), ("US", "KEXP 90.3 Seattle, WA"),
]
GENRES = [
    ("交通", "交通|traffic|路况"),
    ("古典", "古典|classical|classic music|klassik|classique|交响|opera"),
    ("爵士", "爵士|jazz|blues"),
    ("新闻", "新闻|news|actualité|noticias|nachrichten|新闻|资讯|时政|中国之声"),
    ("谈话", "故事|相声|talk|访谈|comedy|评书|小说|脱口秀|文艺|文化|culture"),
    ("体育", "体育|sport|fútbol|football"),
    ("音乐", "音乐|乐曲|music|música|musique|pop|hits|rock|hip hop|ambient|dance|chill|folk|electronic|country|金曲|怀旧|流行|动感101"),
]


def download():
    servers = set()
    try:
        for ip in socket.gethostbyname_ex("all.api.radio-browser.info")[2]:
            try:
                host = socket.gethostbyaddr(ip)[0].rstrip(".")
                if host.endswith(".api.radio-browser.info"):
                    servers.add(host)
            except OSError:
                pass
    except OSError:
        pass
    servers = list(servers or {"de1.api.radio-browser.info", "de2.api.radio-browser.info"})
    random.shuffle(servers)
    for host in servers:
        url = f"https://{host}/json/stations/search?hidebroken=true&order=votes&reverse=true&limit=100000"
        try:
            request = urllib.request.Request(url, headers={"User-Agent": "AirDial/0.1 (Android; offline directory)"})
            with urllib.request.urlopen(request, timeout=120) as response:
                rows = json.load(response)
                if len(rows) > 10000:
                    return rows
        except (OSError, ValueError) as exc:
            print(host, exc)
    raise RuntimeError("Directory unavailable. Use --input with a local JSON export.")


def clean(value, size):
    return " ".join(re.sub(r"[\x00-\x1f\u200b-\u200f\u202a-\u202e\ufeff]", " ", value or "").split())[:size]


def valid(url):
    if not url or len(url) > 1200 or re.search(r'[\s\\|<>"]', url):
        return False
    try:
        u = urllib.parse.urlsplit(url)
        host = u.hostname
        if u.scheme not in ("http", "https") or not host or u.username is not None or u.port == 0:
            return False
        if re.search(r"(?i)(token|auth|cookie|password|key|signature|session|expires|user(name)?)=", u.query):
            return False
        if host.endswith((".localhost", ".local", ".lan", ".internal")):
            return False
        try:
            return ipaddress.ip_address(host).is_global
        except ValueError:
            return "." in host and not re.fullmatch(r"[\d.]+", host)
    except ValueError:
        return False


def normalize(row):
    name = clean(row.get("name"), 96)
    code = row.get("countrycode") or "ZZ"
    if not re.fullmatch("[A-Z]{2}", code):
        code = "ZZ"
    area = CN.get((row.get("iso_3166_2") or "")[3:], "") if code == "CN" else clean(row.get("state"), 40)
    if code == "CN":
        name = re.sub(r"(?i)[(（]\s*(aac\+?|mp3)\s*[）)]$", "", name).strip()
        name = {"BRTV北京交通广播": "北京交通广播", "Shanghai FM 101 上海动感101": "上海动感101",
                "上海流行音乐广播 动感101 FM101.7": "上海动感101", "中国之声": "CNR-1 中国之声"}.get(name, name)
        if name.startswith("CNR-"):
            area = "中央广播电视总台"
    if not name or row.get("lastcheckok") != 1 or "H.264" in (row.get("codec") or ""):
        return
    url = (row.get("url") or "").strip()
    if re.search(r"(?i)\.(m3u|pls|asx|xspf)($|\?)", url):
        url = (row.get("url_resolved") or "").strip()
    if not valid(url) or re.search(r"(?i)\.(m3u|pls|asx|xspf|flv)($|\?)", url):
        return
    if name == "CNR-1 中国之声" and "cctv" in url.lower():
        return
    tags = clean(row.get("tags"), 110)
    text = (name + " " + tags).lower()
    genre = next((g for g, pattern in GENRES if re.search(pattern, text)), "综合")
    codec = clean(row.get("codec"), 12)
    hls = bool(row.get("hls") or ".m3u8" in url.lower())
    source = [url, "HLS" if hls else codec if codec != "UNKNOWN" else "音频", row.get("bitrate") or 0]
    search = " ".join((name, code, area, clean(row.get("country"), 48), genre, tags, clean(row.get("language"), 48)))
    key = (code, unicodedata.normalize("NFKC", name).lower())
    return key, [name, code, area, genre, search.lower(), []], source


def quality(source):
    url, fmt, rate = source
    host = urllib.parse.urlsplit(url).hostname
    return (url.startswith("https:"), host.endswith((".cnr.cn", ".rbc.cn", ".radiofrance.fr")),
            fmt == "HLS", min(rate, 320))


def create(rows, output=OUTPUT):
    entries = {}
    seen = set()
    for row in rows:
        record = normalize(row)
        if not record:
            continue
        key, station, source = record
        if source[0] in seen:
            continue
        seen.add(source[0])
        entries.setdefault(key, station)[5].append(source)
    order = {(cc, name.lower()): i for i, (cc, name) in enumerate(FEATURED)}
    keys = sorted(entries, key=lambda key: order.get(key, len(order)))
    if len(keys) < 10000:
        raise RuntimeError("Unexpectedly small snapshot. Keeping the previous file.")
    with tempfile.TemporaryDirectory() as folder:
        path = pathlib.Path(folder) / "stations.db"
        db = sqlite3.connect(path)
        db.execute("CREATE TABLE stations (name TEXT, code TEXT, area TEXT, genre TEXT, keywords TEXT, sources TEXT)")
        db.executemany("INSERT INTO stations VALUES(?,?,?,?,?,?)", (
            (*entries[key][:5], json.dumps(sorted(entries[key][5], key=quality, reverse=True),
                                           ensure_ascii=False, separators=(",", ":"))) for key in keys))
        db.execute("CREATE INDEX region ON stations(code,area)")
        db.execute("CREATE INDEX category ON stations(genre)")
        db.execute("PRAGMA user_version = 1")
        db.commit()
        db.close()
        output.parent.mkdir(parents=True, exist_ok=True)
        with path.open("rb") as raw, output.with_suffix(".tmp").open("wb") as out:
            with gzip.GzipFile(filename="", mode="wb", fileobj=out, mtime=0, compresslevel=6) as packed:
                shutil.copyfileobj(raw, packed)
        output.with_suffix(".tmp").replace(output)
    counts = collections.Counter(k[0] for k in keys)
    print(f"{len(keys)} stations / {len(seen)} streams / {len(counts)-int('ZZ' in counts)} region codes / {counts['CN']} CN")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--input", type=pathlib.Path, help="existing Radio Browser JSON array")
    parser.add_argument("--output", type=pathlib.Path, default=ROOT / "out/raw.pack",
                        help="write an unchecked snapshot here (default: out/raw.pack)")
    parser.add_argument("--save-export", type=pathlib.Path, help="save a private copy for regional disambiguation")
    args = parser.parse_args()
    rows = json.loads(args.input.read_text(encoding="utf-8-sig")) if args.input else download()
    if args.save_export:
        args.save_export.parent.mkdir(parents=True, exist_ok=True)
        with args.save_export.open("x", encoding="utf8") as file:
            json.dump(rows, file, ensure_ascii=False)
    create(rows, args.output)
