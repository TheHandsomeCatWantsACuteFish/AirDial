"""Tests use only temporary files and do not publish releases."""
import hashlib
import json
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import patch
from xml.etree import ElementTree

import build


class SiteTest(unittest.TestCase):
    def setUp(self):
        tmp = TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.folder = Path(tmp.name)
        self.release = {"tag_name": "v9.8.7", "prerelease": False, "draft": False}
        self.prefix = build.REPO + "/releases/download/v9.8.7/"
        names = ["WanderDial-9.8.7.apk", "WanderDial-Windows-x64-9.8.7.zip",
                 "WanderDial-Chrome-Edge-9.8.7.zip"]
        assets = []
        sums = []
        for name in names:
            data = name.encode()
            (self.folder / name).write_bytes(data)
            digest = hashlib.sha256(data).hexdigest()
            sums.append(f"{digest}  {name}")
            assets.append(dict(name=name, size=len(data), state="uploaded",
                               digest="sha256:" + digest, browser_download_url=self.prefix + name))
        (self.folder / "SHA256SUMS.txt").write_text("\n".join(sums))
        assets.append(dict(name="SHA256SUMS.txt", state="uploaded"))
        self.release["assets"] = assets

    def test_release_updates_both_languages(self):
        manifest = self.folder / "release.json"
        manifest.write_text(json.dumps(self.release))
        with patch.object(build, "OUT", self.folder / "site"):
            build.main(manifest, self.folder)
            urls = [node.text for node in ElementTree.parse(build.OUT / "sitemap.xml").iter()
                    if node.tag.endswith("}loc")]
            self.assertEqual(urls, [build.BASE, build.BASE + "en/"])
            for path in ("", "en/"):
                page = (build.OUT / path / "index.html").read_text(encoding="utf-8")
                self.assertIn(f'rel="canonical" href="{build.BASE}{path}"', page)
                self.assertIn('"softwareVersion": "9.8.7"', page)
                for asset in self.release["assets"]:
                    self.assertEqual(page.count(f'href="{self.prefix}{asset["name"]}"'), 1)

    def test_skip_previews_and_station_catalog(self):
        for changes in [dict(draft=True), dict(prerelease=True), dict(tag_name="catalog-v1")]:
            with self.subTest(changes=changes), self.assertRaises(ValueError):
                build.downloads({**self.release, **changes}, self.folder)

    def test_reject_incomplete_or_mismatched_files(self):
        apk = self.release["assets"][0]
        for changes in [dict(state="new"), dict(size=0), dict(digest="sha256:deadbeef"),
                        dict(browser_download_url="https://example.org/unexpected.apk")]:
            with patch.dict(apk, changes), self.subTest(changes=changes), self.assertRaises(ValueError):
                build.downloads(self.release, self.folder)
        (self.folder / apk["name"]).write_bytes(b"x" * apk["size"])
        with self.assertRaisesRegex(ValueError, "failed verification"):
            build.downloads(self.release, self.folder)
