package io.github.bogdanvelicu.kelpie.modules.crimson.dojo;

/** Whether the block at a place has anything to bump into. */
@FunctionalInterface
interface Solid {
    boolean at(int x, int y, int z);
}
