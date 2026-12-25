import subprocess
import tempfile
import unittest


class LmsReceiver(unittest.TestCase):
    def test_volume_profiles_error_order_and_saved_identities(self):
        with tempfile.TemporaryDirectory() as classes:
            subprocess.run([
                'javac', '-d', classes,
                'app/src/main/java/dev/routelab/direct/SlimClient.java',
                'tests/LmsProtocol.java',
            ], check=True)
            subprocess.run(['java', '-ea', '-cp', classes, 'dev.routelab.direct.LmsProtocol'],
                           check=True, timeout=10)
