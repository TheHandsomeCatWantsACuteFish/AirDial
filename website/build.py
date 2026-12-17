"""Render static Chinese and English pages from the same verified GitHub release."""
import hashlib
import html
import json
from pathlib import Path
import re
import shutil
from string import Template
import sys

HERE = Path(__file__).resolve().parent
ROOT = HERE.parent
OUT = ROOT / "build/site"
REPO = "https://github.com/TheHandsomeCatWantsACuteFish/WanderDial"
BASE = "https://thehandsomecatwantsacutefish.github.io/WanderDial/"
OFFLINE = REPO + "/releases/download/catalog-v1/WanderDial-stations.airdial"
IMAGES = {"windows": (1080, 739), "home": (1179, 2556), "extension": (420, 574)}
PLATFORMS = ("Android", "Windows", "Chrome / Edge")


def downloads(release, directory):
    tag = release["tag_name"]
    if release["prerelease"] or release["draft"] or not re.fullmatch(r"v\d+\.\d+\.\d+", tag):
        raise ValueError("Expected a stable versioned release")
    assets = {a["name"]: a for a in release["assets"] if a["state"] == "uploaded"}
    if "SHA256SUMS.txt" not in assets:
        raise ValueError("Missing release checksums")
    sums = {}
    for row in (directory / "SHA256SUMS.txt").read_text(encoding="ascii").splitlines():
        if row.strip():
            digest, name = row.split()
            sums[name] = digest
    version = tag[1:]
    names = [f"WanderDial-{version}.apk", f"WanderDial-Windows-x64-{version}.zip",
             f"WanderDial-Chrome-Edge-{version}.zip"]
    prefix = f"{REPO}/releases/download/{tag}/"
    files = []
    for name in names:
        if name not in assets:
            raise ValueError(f"Required package not uploaded: {name}")
        asset = assets[name]
        data = (directory / name).read_bytes()
        sha = hashlib.sha256(data).hexdigest()
        if not data or len(data) != asset["size"] or sha != sums.get(name):
            raise ValueError(f"Release file failed verification: {name}")
        if asset.get("digest") and asset["digest"] != "sha256:" + sha:
            raise ValueError(f"Unexpected GitHub digest: {name}")
        if asset.get("browser_download_url", prefix + name) != prefix + name:
            raise ValueError("Unexpected release origin or file name")
        files.append((prefix + name, f"{len(data)/1_000_000:.1f} MB", name[-3:].upper()))
    return version, files, prefix + "SHA256SUMS.txt"


def render(lang, version, files, checksums):
    zh = lang == "zh"
    path = "" if zh else "en/"
    other = "en/" if zh else "../"
    root = "./" if zh else "../"
    locale = "zh-CN" if zh else "en"
    img_suffix = "" if zh else "-en"
    strings = json.loads((HERE / f"{lang}.json").read_text(encoding="utf-8"))
    names = ("android", "windows", "extension")
    cards = []
    for i, (link, size, kind) in enumerate(files):
        cards.append(Template((HERE / "platform.html").read_text(encoding="utf-8")).substitute(
            id=names[i], platform=PLATFORMS[i], requirement=strings["requirements"][i],
            download=strings["download"], url=link, size=size, kind=kind,
            instructions=strings["instructions"][i], guide=strings["guide"]))
    faq = "".join(f'<details><summary>{q}</summary><p>{a}</p></details>'
                  for q,a in strings["questions"])
    screens = []
    for i, (key, (width, height)) in enumerate(IMAGES.items()):
        image = f"{root}assets/{key}{img_suffix}.png"
        screens.append(f'<figure id="panel-{key}" aria-labelledby="show-{key}" class="screen {key}">'
                       f'<img src="{image}" alt="{html.escape(strings["alts"][i])}" '
                       f'width="{width}" height="{height}" loading="lazy" decoding="async"></figure>')
    structured = {
        "@context": "https://schema.org", "@type": "SoftwareApplication",
        "name": "世界之声" if zh else "WanderDial", "alternateName": "WanderDial" if zh else "世界之声",
        "url": BASE + path, "inLanguage": ["zh-CN","en"], "applicationCategory": "MultimediaApplication",
        "operatingSystem": "Android, Windows, Chrome, Edge", "softwareVersion": version,
        "description": strings["description"], "image": BASE + "assets/logo.svg",
        "screenshot": [BASE + f"assets/{key}{img_suffix}.png" for key in IMAGES],
        "downloadUrl": [f[0] for f in files], "sameAs": REPO,
        "offers": {"@type": "Offer", "price": "0", "priceCurrency": "USD"}
    }
    template = Template((HERE / "index.html").read_text(encoding="utf-8"))
    page = template.substitute(
        strings, root=root, locale=locale, canonical=BASE + path, base=BASE,
        og_locale="zh_CN" if zh else "en_US", og_other="en_US" if zh else "zh_CN",
        other=other, other_lang="en" if zh else "zh-CN", repo=REPO, version=version,
        notes=REPO + "/releases/latest", icon_defs=(HERE / "icons.svg").read_text(encoding="utf-8"),
        offline=OFFLINE, checksums=checksums, questions_html=faq, cards="".join(cards),
        screens="".join(screens), schema=json.dumps(structured, ensure_ascii=False),
        social=f"windows{img_suffix}.png")
    if any(page.count(f'href="{url}"') != 1 for url, _, _ in files):
        raise ValueError("Missing or repeated platform download")
    target = OUT / path
    target.mkdir(parents=True, exist_ok=True)
    (target / "index.html").write_text(page, encoding="utf-8")


def main(manifest, packages):
    version, files, checksums = downloads(json.loads(manifest.read_text(encoding="utf-8")), packages)
    assets = OUT / "assets"
    assets.mkdir(parents=True, exist_ok=True)
    for path in (ROOT / "clients/logo.svg", HERE / "style.css", HERE / "site.js",
                 HERE / "radio.svg", HERE / "hills.svg"):
        shutil.copyfile(path, assets / path.name)
    for suffix in ("","-en"):
        for name in IMAGES:
            path = ROOT / f"docs/{name}{suffix}.png"
            shutil.copyfile(path, assets / path.name)
    for lang in ("zh","en"):
        render(lang, version, files, checksums)
    (OUT / "robots.txt").write_text(f"User-agent: *\nAllow: /WanderDial/\nSitemap: {BASE}sitemap.xml\n")
    locations = "".join(f"<url><loc>{BASE}{path}</loc></url>" for path in ("", "en/"))
    (OUT / "sitemap.xml").write_text('<?xml version="1.0" encoding="UTF-8"?>\n'
        '<urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">' + locations + '</urlset>\n')
    (OUT / ".nojekyll").touch()
    print(f"WanderDial {version}: verified downloads and built / and /en/")


if __name__ == "__main__":
    main(Path(sys.argv[1]), Path(sys.argv[2]))
