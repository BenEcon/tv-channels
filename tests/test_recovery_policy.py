import os
import pathlib
import shutil
import subprocess
import tempfile
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[1]


class RecoveryPolicyTests(unittest.TestCase):
    def test_retry_budget_and_permanent_errors(self):
        java_home = pathlib.Path(os.environ.get(
            "JAVA_HOME", "/Library/Java/JavaVirtualMachines/amazon-corretto-11.jdk/Contents/Home"))
        javac = str(java_home / "bin/javac") if java_home.exists() else shutil.which("javac")
        java = str(java_home / "bin/java") if java_home.exists() else shutil.which("java")
        if not javac or not java:
            self.skipTest("JDK required")
        with tempfile.TemporaryDirectory() as folder:
            subprocess.run([javac, "-source", "8", "-target", "8", "-d", folder,
                            ROOT / "android/src/app/publictv/tv/RecoveryPolicy.java",
                            ROOT / "tests/RecoveryPolicyTest.java"], check=True, timeout=60)
            subprocess.run([java, "-cp", folder, "app.publictv.tv.RecoveryPolicyTest"],
                           check=True, timeout=30)
