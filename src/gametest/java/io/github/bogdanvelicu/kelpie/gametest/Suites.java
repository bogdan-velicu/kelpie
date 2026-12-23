package io.github.bogdanvelicu.kelpie.gametest;

import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Picks which gametest suites run. Pass {@code -Psuites=framework,mining} to {@code runClientGameTest}
 * (it becomes the {@code kelpie.suites} system property); with none given every suite runs.
 * Names: framework, clickgui, solvers, mining, combat, slayer, recorder, devbridge, and
 * mines (only when named: it needs a Bobby cache of the Dwarven Mines).
 */
final class Suites {
    private static final Set<String> ONLY = Arrays.stream(System.getProperty("kelpie.suites", "").split(","))
            .map(String::trim).filter(s -> !s.isEmpty()).collect(Collectors.toSet());

    private Suites() {
    }

    /** True unless {@code name} was asked for by name (suites too slow or setup-dependent for "run everything"). */
    static boolean skipUnlessNamed(String name) {
        if (ONLY.contains(name)) {
            return false;
        }
        System.out.println("[gametest] skipping " + name + " (run it with -Psuites=" + name + ")");
        return true;
    }

    /** True when {@code name} should not run this time (and says so in the log). */
    static boolean skip(String name) {
        if (ONLY.isEmpty() || ONLY.contains(name)) {
            return false;
        }
        System.out.println("[gametest] skipping " + name);
        return true;
    }
}
