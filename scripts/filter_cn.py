"""Publish only verified CN streams, retain other catalog rows unchanged. Python 3.11+."""
import argparse
import collections
import csv
import gzip
import json
import os
from pathlib import Path
import re
import sqlite3
import statistics
import unicodedata
from urllib.parse import urlsplit, urlunsplit

ALIASES = json.loads(Path(__file__).with_name("cn_aliases.json").read_text(encoding="utf-8"))
CN = "CN"


def cleanup(name):
    name = re.sub(r"(?i)\s*[(（](?:hls|aac\+?|mp3)[)）]\s*$", "", name)
    return name.strip()


def norm(name):
    return re.sub(r"\s+", "", unicodedata.normalize("NFKC", cleanup(name)).casefold())


def identity(address):
    """Station IDs are scoped to one platform. Keep frequency/edition in names otherwise."""
    parsed = urlsplit(address)
    host, path = parsed.hostname, parsed.path
    if host.endswith((".qingting.fm", ".qtfm.cn")):
        m = re.fullmatch(r"/live/(\d+)(?:/\d+k)?\.(?:m3u8|mp3)", path)
        if m:
            return "qt/" + m[1]
    if host in {"live.ximalaya.com", "live.xmcdn.com"}:
        m = re.search(r"/live/(\d+)/", path)
        if m:
            return "xm/" + m[1]
    if host in {"ngcdn001.cnr.cn", "ngcdn002.cnr.cn"}:
        return "cnr/" + path
    if host in {"stream3.hndt.com", "play-radio-stream3.hndt.com"} and path.startswith("/now/"):
        return "hndt/" + path.split("/")[2]
    if host == "live.hznet.tv":
        path = path.replace("/32K/", "/32k/")
    return parsed.netloc + path + ("?" + parsed.query if parsed.query else "")


def group_rows(rows):
    parent = {i: i for i in rows}
    seen = {}
    aliases = {norm(alias): norm(group[0]) for group in ALIASES for alias in group}
    preferred = set(group[0] for group in ALIASES)

    def root(i):
        while i != parent[i]:
            parent[i] = parent[parent[i]]
            i = parent[i]
        return i

    def union(key, i):
        a, b = root(seen.setdefault(key, i)), root(i)
        parent[max(a, b)] = min(a, b)

    # A mislabelled city feed in the provincial traffic entry belongs to Haikou.
    city = next((i for i, row in rows.items() if row[0] == "海口交通广播"), None)
    source_owner = {}
    for i, (name, _, area, genre, keywords, sources) in rows.items():
        key = norm(name)
        union(("name", aliases.get(key, key)), i)
        for address, *_ in sources:
            provider = identity(address)
            owner = city if city and name == "海南交通广播" and provider == "qt/5022079" else i
            source_owner[address] = owner
            union(("stream", provider), owner)
    by_id = collections.defaultdict(list)
    for i in rows:
        by_id[root(i)].append(i)
    groups = {}
    owner_of = {}
    for group_id, members in by_id.items():
        def label_order(i):
            name = cleanup(rows[i][0])
            return (name not in preferred, not bool(re.search("[一-鿿]", name)), i)
        best = min(members, key=label_order)
        label = cleanup(rows[best][0])
        known = {identity(u) for i in members for u, *_ in rows[i][5]}
        if "qt/15318317" in known and "CNR-1 中国之声" in [rows[i][0] for i in members]:
            label = "CNR-1 中国之声"
        if "qt/5022308" in known and any("圆环之理" in rows[i][0] for i in members):
            label = "圆环之理广播电台"
        if "qt/1951" in known and any("安徽小说评书" in rows[i][0] for i in members):
            label = "安徽小说评书广播"
        area = rows[best][2] or next((rows[i][2] for i in members if rows[i][2]), "")
        genre = rows[best][3]
        if genre == "综合":
            genre = next((rows[i][3] for i in members if rows[i][3] != "综合"), genre)
        keywords = " ".join(dict.fromkeys(rows[i][4] for i in members))
        groups[group_id] = [label, CN, area, genre, keywords, []]
        owner_of.update({i: group_id for i in members})
    return groups, owner_of, {u: owner_of[i] for u, i in source_owner.items()}


def verdict(checks):
    """A decoded non-silent sample is required. A live HLS playlist must also advance."""
    ok = [r for r in checks if r["status"] == "ok"]
    states = [r["status"] for r in checks]
    if not ok:
        if all(s in ("HTTP_404", "HTTP_410") for s in states):
            return "地址不存在"
        if "silent" in states:
            return "仅解出静音，暂不收录"
        if any(s in states for s in ("short_audio", "no_audio", "decode", "not_audio", "empty", "empty_playlist")):
            return "清单或音频未通过验证"
        if any(s.startswith("HTTP_") or s in ("cert", "tls") for s in states):
            return "HTTP 或证书错误"
        return "多次连接失败或超时"
    if any(r.get("hls") for r in checks):
        tails = [r["tail"] for r in checks if r.get("tail")]
        if any(r.get("ended") for r in checks):
            return "已结束的播放清单"
        if len(set(tails)) < 2:
            return "清单未更新" if len(tails) >= 2 else "未能确认直播更新"
    return ""


def rank(item, log):
    link, fmt, rate = item
    attempts = log[link]
    ok = [s for s in attempts if s["status"] == "ok"]
    host = urlsplit(link).hostname
    direct = host.endswith((".cnr.cn", ".rbc.cn", ".cri.cn", ".yicai.com", ".radio.cn"))
    return (len(ok) / len(attempts), direct, link.startswith("https:"), len(ok),
            fmt == "HLS", min(rate, 320), -statistics.median(s["ms"] for s in ok))


def report_line(values):
    # Keep station metadata as text when opened with desktop spreadsheet software.
    return ["'" + x if isinstance(x, str) and x.lstrip().startswith(("=", "+", "-", "@")) else x
            for x in values]


def publish(pack, checks, output, report):
    db = sqlite3.connect(":memory:")
    db.deserialize(gzip.decompress(pack.read_bytes()))
    rows = {i: (n, c, a, g, k, json.loads(src)) for i, n, c, a, g, k, src in
            db.execute("SELECT rowid,* FROM stations WHERE code='CN' ORDER BY rowid")}
    log = collections.defaultdict(list)
    for line in checks.read_text(encoding="utf8").splitlines():
        if line.strip():
            r = json.loads(line)
            log[r["url"]].append(r)
    original = {s[0] for row in rows.values() for s in row[5]}
    if set(log) != original or any(len(v) < 2 and (v[0]["status"] != "ok" or v[0].get("hls"))
                                   for v in log.values()):
        raise ValueError("Incomplete probe results. Retry failures and sample HLS playlists twice.")
    groups, row_group, source_group = group_rows(rows)
    excluded = {u: verdict(log[u]) for u in original}
    unique = set()
    for u in sorted(original, key=lambda s: (len(s), s)):
        if excluded[u]:
            continue
        key = urlunsplit(urlsplit(u)._replace(fragment=""))
        if key in unique:
            excluded[u] = "重复地址"
        unique.add(key)
    for row in rows.values():
        for stream in row[5]:
            u = stream[0]
            if not excluded[u]:
                if any(r.get("hls") for r in log[u]):
                    stream[1] = "HLS"
                groups[source_group[u]][5].append(stream)

    pos = {}
    for i, new in groups.items():
        streams = new[5]
        streams.sort(key=lambda s: rank(s, log), reverse=True)
        if len(streams) > 2:
            first = urlsplit(streams[0][0]).hostname
            # Prefer an independent host as first fallback if one is available.
            other = next((j for j, s in enumerate(streams) if urlsplit(s[0]).hostname != first), None)
            if other:
                streams.insert(1, streams.pop(other))
        pos.update({s[0]: idx for idx, s in enumerate(streams)})
    if not pos or len(pos) < len(original) / 2:
        raise ValueError("Too few successes. Check the network before publishing.")
    # Keep non-CN rows (including their display order) byte-for-byte unchanged.
    db.execute("DELETE FROM stations WHERE code='CN'")
    db.execute("DROP TABLE IF EXISTS cn_renames")
    db.execute("CREATE TABLE cn_renames (old_name TEXT PRIMARY KEY, current_name TEXT)")
    for i, new in groups.items():
        if new[5]:
            sources = json.dumps(new[5], ensure_ascii=False, separators=(",", ":"))
            db.execute("INSERT INTO stations(rowid,name,code,area,genre,keywords,sources) VALUES(?,?,?,?,?,?,?)",
                       (i, *new[:5], sources))
    db.executemany("INSERT INTO cn_renames VALUES(?,?)",
                   ((row[0], groups[row_group[i]][0]) for i, row in rows.items() if groups[row_group[i]][5]))
    db.execute("PRAGMA user_version=2")
    db.commit()
    db.execute("VACUUM")
    if db.execute("PRAGMA quick_check").fetchone() != ("ok",):
        raise ValueError("SQLite integrity check failed")
    written = list(db.execute("SELECT name,sources FROM stations WHERE code='CN'"))
    processed = [item[0] for _, raw in written for item in json.loads(raw)]
    assert len(set(n for n,_ in written)) == len(written)
    assert len(processed) == len(set(processed)) == len(pos) and set(pos) == set(processed)
    assert all(not excluded[u] for u in processed)
    counts = collections.Counter(len(json.loads(s)) for _, s in written)
    print("CN", len(rows), "->",len(groups),"groups ->",len(written),"stations",len(pos),"streams", sorted(counts.items()))
    print("All stations", db.execute("SELECT count(*) FROM stations").fetchone()[0])
    print("Excluded",collections.Counter(s for s in excluded.values() if s))
    report.parent.mkdir(parents=True, exist_ok=True)
    with report.open("w", newline="", encoding="utf-8-sig") as f:
        w = csv.writer(f)
        w.writerow(["原始条目编号","原台名","原地区","归并台名","处理结果","线路位置","原因","原标注格式","实际编码",
                    "探测次数","解码成功次数","清单尾段变化次数","成功耗时中位数毫秒","各轮结果","首次检测","末次检测","线路域名","原地址"])
        for i, row in rows.items():
            for u, fmt, _ in row[5]:
                v = sorted(log[u], key=lambda r:r["at"])
                good = [r for r in v if r["status"] == "ok"]
                tails = [r["tail"] for r in v if "tail" in r]
                name = groups[source_group[u]][0]
                state = "保留" if u in pos else "剔除"
                role = ("主线路" if pos.get(u) == 0 else f"备用 {pos.get(u)}") if u in pos else ""
                w.writerow(report_line([i,row[0],row[2],name,state,role,excluded[u],fmt,good[-1]["codec"] if good else "",
                         len(v),len(good),sum(a!=b for a,b in zip(tails,tails[1:])) if tails else "",
                         round(statistics.median(s["ms"] for s in good)) if good else "",
                         " / ".join(r["status"] for r in v),v[0]["at"],v[-1]["at"],urlsplit(u).hostname,u]))
    data = gzip.compress(db.serialize(), compresslevel=6, mtime=0)
    output.parent.mkdir(parents=True, exist_ok=True)
    temp = output.with_suffix(".tmp")
    temp.write_bytes(data)
    os.replace(temp,output)
    db.close()


if __name__ == "__main__":
    p = argparse.ArgumentParser()
    for argument in ("pack","checks","output","report"):
        p.add_argument(argument,type=Path)
    publish(**vars(p.parse_args()))
