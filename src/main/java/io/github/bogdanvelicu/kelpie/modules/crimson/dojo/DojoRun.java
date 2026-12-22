package io.github.bogdanvelicu.kelpie.modules.crimson.dojo;

/** Plays one test of the Dojo. A new one is made for every run; keys, aim and scans end with the run. */
interface DojoRun {
    /** One tick, with the middle of the arena known and no screen in the way. */
    void tick(Arena a);
}
