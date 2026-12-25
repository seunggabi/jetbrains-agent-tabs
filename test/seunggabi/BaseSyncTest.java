package seunggabi;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class BaseSyncTest {
  @Test void releaseWinsThenOriginHeadThenMainThenMaster() {
    assertEquals("release", BaseSync.pick("main", Set.of("release", "main")::contains));
    assertEquals("develop", BaseSync.pick("develop", b -> false));
    assertEquals("main", BaseSync.pick("", Set.of("main", "master")::contains));
    assertEquals("master", BaseSync.pick("", Set.of("master")::contains));
    assertNull(BaseSync.pick("", b -> false));
  }

  @Test void promptIsOneLine() {
    String s = BaseSync.prompt("release", List.of("a.txt", "b/c.txt"));
    assertFalse(s.contains("\n"));
    assertTrue(s.contains("a.txt, b/c.txt"));
  }

  private static void sh(Path dir, String... cmd) throws Exception {
    Process p = new ProcessBuilder(cmd).directory(dir.toFile()).redirectErrorStream(true).start();
    String out = new String(p.getInputStream().readAllBytes());
    assertEquals(0, p.waitFor(), String.join(" ", cmd) + "\n" + out);
  }

  private static void git(Path dir, String... a) throws Exception {
    String[] c = new String[a.length + 5];
    c[0] = "git"; c[1] = "-c"; c[2] = "user.name=t"; c[3] = "-c"; c[4] = "user.email=t@t";
    System.arraycopy(a, 0, c, 5, a.length);
    sh(dir, c);
  }

  private static void write(Path f, String s) throws Exception {
    Files.writeString(f, s);
  }

  // origin (bare) with release; clone `me` on feat; clone `other` pushes to release
  @Test void mergesCleanThenReportsConflicts(@TempDir Path t) throws Exception {
    Path origin = t.resolve("origin.git"), me = t.resolve("me"), other = t.resolve("other");
    Files.createDirectories(origin);
    git(origin, "init", "--bare", "-b", "release");
    git(t, "clone", origin.toString(), "me");
    // sync() runs plain git, and a merge needs an identity: a CI runner has none
    git(me, "config", "user.name", "t");
    git(me, "config", "user.email", "t@t");
    write(me.resolve("f.txt"), "one\n");
    git(me, "add", ".");
    git(me, "commit", "-m", "init");
    git(me, "push", "origin", "HEAD:release");
    git(me, "checkout", "-b", "feat");
    git(t, "clone", origin.toString(), "other");
    write(other.resolve("g.txt"), "new\n");
    git(other, "add", ".");
    git(other, "commit", "-m", "g");
    git(other, "push", "origin", "release");

    BaseSync.Result ok = BaseSync.sync(me.toString(), true, "");
    assertEquals(BaseSync.Kind.OK, ok.kind(), ok.text());
    assertTrue(Files.exists(me.resolve("g.txt")));

    write(me.resolve("f.txt"), "mine\n");
    git(me, "commit", "-am", "mine");
    write(other.resolve("f.txt"), "theirs\n");
    git(other, "commit", "-am", "theirs");
    git(other, "push", "origin", "release");
    write(me.resolve("dirty.txt"), "x\n");
    assertEquals(BaseSync.Kind.SKIPPED, BaseSync.sync(me.toString(), true, "").kind(), "auto skips a dirty tree");
    Files.delete(me.resolve("dirty.txt"));

    BaseSync.Result c = BaseSync.sync(me.toString(), true, "");
    assertEquals(BaseSync.Kind.CONFLICT, c.kind(), c.text());
    assertTrue(c.text().contains("f.txt"));
    assertEquals(BaseSync.Kind.SKIPPED, BaseSync.sync(me.toString(), false, "").kind(), "merge in progress is left to the agent");
  }
}
