import copy
import importlib.util
import json
import pathlib
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[1]
spec = importlib.util.spec_from_file_location("catalog",ROOT/"scripts/catalog.py")
catalog = importlib.util.module_from_spec(spec); spec.loader.exec_module(catalog)


class CatalogTest(unittest.TestCase):
    def setUp(self):
        self.data=json.loads((ROOT/"channels.json").read_text())
    def reject(self,change):
        change(self.data)
        with self.assertRaises((AssertionError,ValueError,KeyError,TypeError)):catalog.validate(self.data)
    def test_default_catalog(self):catalog.validate(self.data)
    def test_empty(self):self.reject(lambda d:d.update(channels=[]))
    def test_duplicate_id(self):self.reject(lambda d:d["channels"].append(copy.deepcopy(d["channels"][0])))
    def test_non_http(self):self.reject(lambda d:d["channels"][0]["streams"][0].update(url="file:///etc/passwd"))
    def test_credentials(self):self.reject(lambda d:d["channels"][0]["streams"][0].update(url="https://user:secret@example.com/live.m3u8"))
    def test_header_injection(self):self.reject(lambda d:d["channels"][0]["streams"][0].update(headers={"Referer":"x\r\nX: value"}))
    def test_cookie(self):self.reject(lambda d:d["channels"][0]["streams"][0].update(headers={"Cookie":"secret"}))
    def test_future_app(self):self.reject(lambda d:d.update(min_app_version=999))
    def test_fraction_revision(self):self.reject(lambda d:d.update(revision=1.5))
    def test_alias_type(self):self.reject(lambda d:d["channels"][0].update(aliases=["CCTV"]))
    def test_audio_requirement(self):
        self.data["channels"][0]["streams"][0]["required_audio_mime"]="audio/ac3"
        catalog.validate(self.data)
        self.reject(lambda d:d["channels"][0]["streams"][0].update(required_audio_mime="video/hevc"))
    def test_old_catalog_without_optional_fields(self):
        self.data.pop("web_channels",None)
        for channel in self.data["channels"]:channel.pop("aliases",None)
        catalog.validate(self.data)
    def web(self,url="https://tv.cctv.com/live/cctv1/"):
        self.data["web_channels"]=[{"id":"web-cctv1","name":"CCTV-1 综合","url":url,"aliases":"中央一台"}]
    def test_official_entry(self):
        self.web();catalog.validate(self.data)
        self.assertNotIn("tv.cctv.com/live/cctv1/",catalog.export(self.data))
    def test_unofficial_entry(self):
        for url in ["http://tv.cctv.com/live/cctv1/","https://tv.cctv.com.evil.example/live/cctv1/",
                    "https://tv.cctv.com/live/cctv1/?redirect=elsewhere",
                    "https://tv.cctv.com:8443/live/cctv1/","https://tv.cctv.com/other/"]:
            self.web(url)
            with self.assertRaises((AssertionError,ValueError)):catalog.validate(self.data)
    def test_duplicate_official_entry(self):
        self.web()
        self.reject(lambda d:d["web_channels"].append(copy.deepcopy(d["web_channels"][0])))
    def test_m3u_matches_json(self):
        self.assertEqual((ROOT/"channels.m3u").read_text(),catalog.export(self.data))


if __name__=="__main__":unittest.main()
