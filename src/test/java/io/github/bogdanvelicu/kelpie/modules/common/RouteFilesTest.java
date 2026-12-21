package io.github.bogdanvelicu.kelpie.modules.common;

import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Saved routes on disk ({@link RouteFiles}): no route may take, keep or delete another one's file. */
class RouteFilesTest {
    @TempDir
    Path dir;
    private final List<String> problems = new ArrayList<>();
    private RouteFiles files;

    @BeforeEach
    void open() {
        files = new RouteFiles(dir, problems::add);
        files.load();
    }

    private static MiningRoutes.Route route(String name, int x) {
        return new MiningRoutes.Route(name, List.of(new BlockPos(x, 2, 3)), List.of(new BlockPos(4, 5, 6)));
    }

    private Set<String> reread() {
        files = new RouteFiles(dir, problems::add);
        return files.load().keySet();
    }

    @Test
    void aRouteComesBackAsItWasWritten() {
        assertTrue(files.write(route("Gold", 1)));
        assertEquals(route("Gold", 1), new RouteFiles(dir, problems::add).load().get("gold"));
    }

    @Test
    void namesThatMakeTheSameFileNameKeepTheirOwnFiles() {
        files.write(route("a_b", 1));
        files.write(route("a/b", 2));
        files.write(route("\u0417\u043e\u043b\u043e\u0442\u043e", 3));
        files.write(route("\u0410\u043b\u043c\u0430\u0437\u044b".substring(0, 6), 4));
        assertEquals(4, reread().size());
        files.delete("a/b");
        assertTrue(reread().contains("a_b"));
        assertEquals(3, reread().size());
    }

    @Test
    void aFileThatCannotBeReadIsLeftAlone() throws IOException {
        Files.writeString(dir.resolve("Gold.json"), "{ \"name\": \"Gold\", oops");
        reread();
        files.write(route("Gold", 1));
        files.delete("Gold");
        assertEquals("{ \"name\": \"Gold\", oops", Files.readString(dir.resolve("Gold.json")));
        assertEquals(1, problems.size());
    }

    @Test
    void aRouteStaysInTheFileItCameFrom() throws IOException {
        files.write(route("Gold", 1));
        Files.move(dir.resolve("Gold.json"), dir.resolve("mine.json"));
        reread();
        files.write(route("Gold", 7));
        assertEquals(route("Gold", 7), new RouteFiles(dir, problems::add).load().get("gold"));
        files.delete("GOLD");
        assertEquals(Set.of(), reread());
    }

    @Test
    void ofTwoFilesWithTheSameRouteTheFirstIsUsedAndTheOtherReported() throws IOException {
        files.write(route("Gold", 1));
        Files.copy(dir.resolve("Gold.json"), dir.resolve("copy.json"));
        assertEquals(Set.of("gold"), reread());
        assertEquals(1, problems.size());
        assertTrue(problems.getFirst().contains("Gold.json") && problems.getFirst().contains("copy.json"), problems.toString());
    }
}
