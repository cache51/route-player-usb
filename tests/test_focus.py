import subprocess
import tempfile
import unittest


class FocusPlayback(unittest.TestCase):
    def test_hold_manual_pause_stop_and_control_connection(self):
        with tempfile.TemporaryDirectory() as classes:
            subprocess.run([
                'javac', '-d', classes,
                'app/src/main/java/dev/routelab/direct/SlimClient.java',
                'tests/FocusPlayback.java',
            ], check=True)
            subprocess.run(['java', '-ea', '-cp', classes, 'dev.routelab.direct.FocusPlayback'],
                           check=True, timeout=15)
