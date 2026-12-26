import pathlib
import subprocess
import tempfile
import unittest


class AutoEqLibrary(unittest.TestCase):
    def test_offline_library_and_saved_baselines(self):
        src = pathlib.Path("app/src/main/java/dev/routelab/direct")
        with tempfile.TemporaryDirectory() as out:
            subprocess.run(["javac", "-d", out, src / "Peq.java", src / "AutoEq.java",
                            "tests/AutoEqChecks.java"], check=True)
            subprocess.run(["java", "-ea", "-cp", out, "dev.routelab.direct.AutoEqChecks"], check=True)
