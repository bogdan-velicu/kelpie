package io.github.bogdanvelicu.kelpie.util.feedback;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * One unit of work a module tried (a walk, a commission, a fight): opened by {@link Attempts#begin}, closed once by
 * {@link #end}, which writes its one-line record. Client thread.
 */
public final class Attempt {
    /** How an attempt ended. */
    public enum Outcome { OK, FAILED, ABANDONED, TIMEOUT }

    final String module;
    final String kind;
    final String detail;
    final long startMs;
    final String area;
    final int[] from;
    final Map<String, Integer> counts = new LinkedHashMap<>();
    String incident;
    int repeat;
    private boolean ended;

    Attempt(String module, String kind, String detail, long startMs, String area, int[] from) {
        this.module = module;
        this.kind = kind;
        this.detail = detail;
        this.startMs = startMs;
        this.area = area;
        this.from = from;
    }

    /** Adds one to the counter {@code key} (re-paths, teleports, clicks). */
    public Attempt count(String key) {
        return count(key, 1);
    }

    /** Adds {@code n} to the counter {@code key}. */
    public Attempt count(String key, int n) {
        counts.merge(key, n, Integer::sum);
        return this;
    }

    /** The incident report saved while this attempt ran (its file name). */
    public void incident(String file) {
        if (incident == null) {
            incident = file;
        }
    }

    /** One more time the same incident came up and was only counted. */
    public void repeat() {
        repeat++;
    }

    public boolean ended() {
        return ended;
    }

    public String kind() {
        return kind;
    }

    /**
     * Closes the attempt and writes its record; later calls are ignored (a walk finished and then cancelled counts
     * once). {@code cause} is a short fixed code ({@code no_path}, {@code stuck}, ...) with a few words at most.
     */
    public void end(Outcome outcome, String cause) {
        if (ended) {
            return;
        }
        ended = true;
        Attempts.ended(this, outcome, cause);
    }
}
