package dev.routelab.direct;

/** Compare stable vMAJOR.MINOR.PATCH tags numerically, including double-digit fields. */
final class ReleaseVersion {
    static boolean isNewer(String installed, String tag) {
        if (installed == null || tag == null || !tag.startsWith("v")) throw new IllegalArgumentException();
        String[] local = parts(installed);
        String[] remote = parts(tag.substring(1));
        for (int i = 0; i < 3; ++i) {
            int cmp = Integer.compare(Integer.parseInt(remote[i]), Integer.parseInt(local[i]));
            if (cmp != 0) return cmp > 0;
        }
        return false;
    }

    private static String[] parts(String version) {
        if (!version.matches("[0-9]{1,9}([.][0-9]{1,9}){2}")) throw new IllegalArgumentException();
        return version.split("[.]");
    }

    private ReleaseVersion() {}
}
