import pathlib
import subprocess
import tempfile
import unittest


class ReleaseVersionChecks(unittest.TestCase):
    def test_stable_releases_only(self):
        with tempfile.TemporaryDirectory() as tmp:
            test = pathlib.Path(tmp) / "VersionChecks.java"
            test.write_text("""
package dev.routelab.direct;

public class VersionChecks {
    public static void main(String[] args) {
        assert !ReleaseVersion.isNewer("0.7.0", "v0.7.0");
        assert !ReleaseVersion.isNewer("0.7.0", "v0.6.15");
        assert !ReleaseVersion.isNewer("1.0.0", "v0.99.99");
        assert ReleaseVersion.isNewer("0.7.0", "v0.7.1");
        assert ReleaseVersion.isNewer("0.7.0", "v0.10.0");
        assert ReleaseVersion.isNewer("0.7.9", "v0.7.10");
        assert ReleaseVersion.isNewer("0.7.0", "v1.0.0");
        for (String tag : new String[]{null,"","0.7.1","v0.7.1-beta1","v1.0","v.7.1","v1.x.9",
                "v1.2.33333333333333","v1.0.3/path","v1.2.3.4"}) {
            try {
                ReleaseVersion.isNewer("0.7.0", tag);
                throw new AssertionError(tag);
            } catch (IllegalArgumentException expected) {}
        }
    }
}
""")
            subprocess.run(["javac", "-d", tmp,
                "app/src/main/java/dev/routelab/direct/ReleaseVersion.java", test], check=True)
            subprocess.run(["java", "-ea", "-cp", tmp, "dev.routelab.direct.VersionChecks"], check=True)
