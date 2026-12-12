import os
import pathlib
import shutil
import subprocess
import tempfile
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[1]


class PlaybackHealthTests(unittest.TestCase):
    def test_complete_segment_probe(self):
        java_home = pathlib.Path(os.environ.get(
            "JAVA_HOME", "/Library/Java/JavaVirtualMachines/amazon-corretto-11.jdk/Contents/Home"))
        javac = str(java_home / "bin/javac") if java_home.exists() else shutil.which("javac")
        java = str(java_home / "bin/java") if java_home.exists() else shutil.which("java")
        if not javac or not java:
            self.skipTest("JDK required")
        with tempfile.TemporaryDirectory() as folder:
            subprocess.run([javac, "-d", folder,
                            ROOT / "android/src/app/publictv/tv/StreamProbe.java",
                            ROOT / "android/src/app/publictv/tv/RegionalSource.java",
                            ROOT / "tests/StreamProbeTest.java"], check=True, timeout=60)
            subprocess.run([java, "-cp", folder, "app.publictv.tv.StreamProbeTest"], check=True, timeout=35)

    def test_update_source_selection_and_migration(self):
        java_home = pathlib.Path(os.environ.get(
            "JAVA_HOME", "/Library/Java/JavaVirtualMachines/amazon-corretto-11.jdk/Contents/Home"))
        javac = str(java_home / "bin/javac") if java_home.exists() else shutil.which("javac")
        java = str(java_home / "bin/java") if java_home.exists() else shutil.which("java")
        if not javac or not java:
            self.skipTest("JDK required")
        with tempfile.TemporaryDirectory() as folder:
            subprocess.run([javac, "-d", folder,
                            ROOT / "android/src/app/publictv/tv/UpdateSources.java",
                            ROOT / "tests/UpdateSourcesTest.java"], check=True, timeout=60)
            subprocess.run([java, "-cp", folder, "app.publictv.tv.UpdateSourcesTest"], check=True, timeout=30)

    def test_line_capability_and_catalog_revision(self):
        java_home = pathlib.Path(os.environ.get(
            "JAVA_HOME", "/Library/Java/JavaVirtualMachines/amazon-corretto-11.jdk/Contents/Home"))
        javac = str(java_home / "bin/javac") if java_home.exists() else shutil.which("javac")
        java = str(java_home / "bin/java") if java_home.exists() else shutil.which("java")
        if not javac or not java:
            self.skipTest("JDK required for line selection regression test")
        with tempfile.TemporaryDirectory() as folder:
            subprocess.run([javac, "-d", folder,
                            ROOT / "android/src/app/publictv/tv/LineSelection.java",
                            ROOT / "tests/LineSelectionTest.java"], check=True, timeout=60)
            subprocess.run([java, "-cp", folder, "app.publictv.tv.LineSelectionTest"], check=True, timeout=30)

    def test_stall_decisions(self):
        java_home = pathlib.Path(os.environ.get(
            "JAVA_HOME", "/Library/Java/JavaVirtualMachines/amazon-corretto-11.jdk/Contents/Home"))
        javac = str(java_home / "bin/javac") if java_home.exists() else shutil.which("javac")
        java = str(java_home / "bin/java") if java_home.exists() else shutil.which("java")
        if not javac or not java:
            self.skipTest("JDK required for the playback state regression test")
        with tempfile.TemporaryDirectory() as folder:
            subprocess.run([javac, "-d", folder,
                            ROOT / "android/src/app/publictv/tv/PlaybackHealth.java",
                            ROOT / "tests/PlaybackHealthTest.java"], check=True, timeout=60)
            subprocess.run([java, "-cp", folder, "PlaybackHealthTest"], check=True, timeout=30)
