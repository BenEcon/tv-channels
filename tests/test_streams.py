import importlib.util
import pathlib
import unittest
from unittest.mock import patch

ROOT = pathlib.Path(__file__).resolve().parents[1]
spec = importlib.util.spec_from_file_location("check_streams", ROOT / "scripts/check_streams.py")
streams = importlib.util.module_from_spec(spec)
spec.loader.exec_module(streams)


class LiveCheckTest(unittest.TestCase):
    def probe(self, before, after):
        media = b"\x47" + b"\0" * 187 + b"\x47" + b"\0" * 187
        responses = [(before.encode(), "https://example.com/live.m3u8"),
                     (media, "https://example.com/a.ts"),
                     (after.encode(), "https://example.com/live.m3u8")]
        with patch.object(streams, "fetch", side_effect=responses), patch.object(streams.time, "sleep"):
            return streams.probe({"url": "https://example.com/live.m3u8"}, verify_live=True)

    def test_live_advances(self):
        before = "#EXTM3U\n#EXT-X-MEDIA-SEQUENCE:1\n#EXT-X-TARGETDURATION:8\na.ts\n"
        result = self.probe(before, before.replace("SEQUENCE:1", "SEQUENCE:2").replace("a.ts", "b.ts"))
        self.assertTrue(result["ok"])
        self.assertTrue(result["live_advanced"])

    def test_frozen_media_is_not_live(self):
        playlist = "#EXTM3U\n#EXT-X-MEDIA-SEQUENCE:1\na.ts\n"
        self.assertFalse(self.probe(playlist, playlist)["ok"])

    def test_ended_recording_is_not_live(self):
        playlist = "#EXTM3U\n#EXT-X-MEDIA-SEQUENCE:1\na.ts\n#EXT-X-ENDLIST\n"
        self.assertFalse(self.probe(playlist, playlist)["ok"])

    def test_token_change_alone_does_not_prove_live(self):
        playlist = "#EXTM3U\n#EXT-X-MEDIA-SEQUENCE:1\na.ts?token=old\n"
        self.assertFalse(self.probe(playlist, playlist.replace("old", "new"))["ok"])

    def test_non_hls_recheck_fails(self):
        self.assertFalse(self.probe("#EXTM3U\n#EXT-X-MEDIA-SEQUENCE:1\na.ts\n", "<html>error</html>")["ok"])
