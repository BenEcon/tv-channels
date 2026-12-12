"""Public catalog deployment: version immutability and rollback after nginx validation."""
import hashlib
import importlib.util
import json
import pathlib
import subprocess
import tempfile
import unittest
from unittest.mock import patch

ROOT=pathlib.Path(__file__).resolve().parents[1]
spec=importlib.util.spec_from_file_location("activate_catalog",ROOT/"scripts/activate_catalog.py")
module=importlib.util.module_from_spec(spec);spec.loader.exec_module(module)


class CatalogMirrorTest(unittest.TestCase):
    def test_monotonic_and_immutable_revision(self):
        current={"revision":5,"channels":[{"id":"a"}]}
        module.check_version(current,current)
        module.check_version(current,dict(current,revision=6))
        for candidate in (dict(current,revision=4),dict(current,channels=[{"id":"b"}]),
                          dict(current,revision=True),dict(current,channels=[])):
            with self.assertRaises(ValueError):module.check_version(current,candidate)

    def deploy(self,fail=False):
        with tempfile.TemporaryDirectory() as folder:
            root=pathlib.Path(folder);config=root/"site.conf";dest=root/"channels.json";source=root/"upload.json"
            original="server {\n    # TV-APPS-MAINTENANCE-BEGIN\n}\n";config.write_text(original)
            old=json.dumps({"revision":5,"channels":[{"id":"old"}]}).encode();dest.write_bytes(old)
            new=json.dumps({"revision":6,"channels":[{"id":"new"}]}).encode();source.write_bytes(new)
            with patch.object(module,"CONFIG",config),patch.object(module,"DESTINATION",dest), \
                    patch.object(module.subprocess,"check_call",side_effect=subprocess.CalledProcessError(1,["nginx"]) if fail else None):
                if fail:
                    with self.assertRaises(subprocess.CalledProcessError):
                        module.activate(source,hashlib.sha256(new).hexdigest())
                    self.assertEqual(config.read_text(),original);self.assertEqual(dest.read_bytes(),old)
                else:
                    result=module.activate(source,hashlib.sha256(new).hexdigest())
                    self.assertEqual(result["revision"],6);self.assertEqual(dest.read_bytes(),new)
                    self.assertEqual(config.read_text().count(module.MARKER),1)
                    module.activate(source,hashlib.sha256(new).hexdigest())
                    self.assertEqual(config.read_text().count(module.MARKER),1)
                    with self.assertRaises(ValueError):module.activate(source,"a"*64)
                    self.assertEqual(dest.read_bytes(),new)

    def test_install_is_idempotent(self):self.deploy()
    def test_nginx_failure_restores_previous_catalog_and_config(self):self.deploy(True)
