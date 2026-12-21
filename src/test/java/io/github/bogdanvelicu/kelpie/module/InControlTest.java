package io.github.bogdanvelicu.kelpie.module;

import io.github.bogdanvelicu.kelpie.modules.mining.MiningMacro;
import io.github.bogdanvelicu.kelpie.modules.mining.commissions.CommissionMacroBase;
import io.github.bogdanvelicu.kelpie.modules.mining.commissions.CommissionsMacro;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** Which module moves the player right now. */
class InControlTest {
    private static class Plain extends Module {
        final boolean control;

        Plain(String name, boolean control) {
            super(name, Category.MISC, "test");
            this.control = control;
        }

        @Override
        public boolean hasControl() {
            return control;
        }
    }

    @Test
    void anotherModuleThatPlaysForThePlayer() {
        Module marks = new Plain("Marks", false);
        Module mines = new Plain("Mines", true);
        assertNull(ModuleManager.inControl(List.of(marks, mines), marks));
        mines.setEnabled(true);
        marks.setEnabled(true);
        assertEquals(mines, ModuleManager.inControl(List.of(marks, mines), marks));
        assertNull(ModuleManager.inControl(List.of(marks, mines), mines), "itself does not count");
        mines.setEnabled(false);
        assertNull(ModuleManager.inControl(List.of(marks, mines), marks));
    }

    @Test
    void everyMacroHasControl() throws Exception {
        for (Class<?> macro : List.of(MiningMacro.class, CommissionMacroBase.class, CommissionsMacro.class)) {
            assertNotEquals(Module.class, macro.getMethod("hasControl").getDeclaringClass(), macro.getSimpleName());
        }
    }
}
