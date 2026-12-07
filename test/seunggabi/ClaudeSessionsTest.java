package seunggabi;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ClaudeSessionsTest {
  @Test void parsesStateWithEpoch() {
    assertEquals(new ClaudeSessions.DashState("waiting", 1765000000), ClaudeSessions.parseState("waiting:1765000000"));
  }

  @Test void parsesStateWithoutOrWithBadEpoch() {
    assertEquals(new ClaudeSessions.DashState("active", 0), ClaudeSessions.parseState("active"));
    assertEquals(new ClaudeSessions.DashState("idle", 0), ClaudeSessions.parseState("idle:soon"));
    assertEquals(new ClaudeSessions.DashState("idle", 42), ClaudeSessions.parseState("idle: 42 "));
  }

  @Test void marksEachState() {
    assertEquals("❓", ClaudeSessions.mark("waiting"));
    assertEquals("⏳", ClaudeSessions.mark("active"));
    assertEquals("✓", ClaudeSessions.mark("idle"));
    assertEquals("✓", ClaudeSessions.mark("something-new"));
  }

  @Test void ranksWaitingOverActiveOverIdle() {
    assertTrue(ClaudeSessions.rank("waiting") > ClaudeSessions.rank("active"));
    assertTrue(ClaudeSessions.rank("active") > ClaudeSessions.rank("idle"));
    assertEquals(ClaudeSessions.rank("idle"), ClaudeSessions.rank("unknown"));
  }

  @Test void strongerPicksMoreUrgentStateWhateverTheOrder() {
    var w = new ClaudeSessions.DashState("waiting", 200);
    var a = new ClaudeSessions.DashState("active", 100);
    var i = new ClaudeSessions.DashState("idle", 50);
    assertSame(w, ClaudeSessions.stronger(w, a));
    assertSame(w, ClaudeSessions.stronger(a, w));
    assertSame(a, ClaudeSessions.stronger(i, a));
  }

  @Test void strongerPrefersTheLongerWaitBetweenEquals() {
    var early = new ClaudeSessions.DashState("waiting", 100);
    var late = new ClaudeSessions.DashState("waiting", 200);
    var unknown = new ClaudeSessions.DashState("waiting", 0);
    assertSame(early, ClaudeSessions.stronger(late, early));
    assertSame(early, ClaudeSessions.stronger(early, late));
    assertSame(early, ClaudeSessions.stronger(unknown, early));
    assertSame(early, ClaudeSessions.stronger(early, unknown));
  }

  @Test void parsesTmuxSessionList() {
    Map<String, ClaudeSessions.DashState> m = ClaudeSessions.parseSessions(
        "/p/a\tactive:10\n/p/b\t\n/p/a\twaiting:20\n/p/c\tidle:5\nbroken line\n\n");
    assertEquals(new ClaudeSessions.DashState("waiting", 20), m.get("/p/a"));
    assertFalse(m.containsKey("/p/b"));
    assertEquals(new ClaudeSessions.DashState("idle", 5), m.get("/p/c"));
    assertEquals(2, m.size());
  }

  @Test void findsStateByPathAsGiven() {
    var d = new ClaudeSessions.DashState("active", 1);
    assertSame(d, ClaudeSessions.find(Map.of("/no/such/project", d), "/no/such/project"));
    assertNull(ClaudeSessions.find(Map.of("/no/such/project", d), "/no/such/other"));
    assertNull(ClaudeSessions.find(Map.of("/x", d), null));
  }

  @Test void findsStateByResolvedPath(@TempDir Path dir) throws Exception {
    Path real = Files.createDirectory(dir.resolve("real"));
    Path link = Files.createSymbolicLink(dir.resolve("link"), real);
    var d = new ClaudeSessions.DashState("waiting", 7);
    // tmux reports the real path (/private/tmp on macOS); the IDE may hold the symlinked one (/tmp)
    assertSame(d, ClaudeSessions.find(Map.of(real.toRealPath().toString(), d), link.toString()));
    assertTrue(ClaudeSessions.variants(link.toString()).contains(real.toRealPath().toString()));
    assertEquals(1, ClaudeSessions.variants("/no/such/project").size());
  }

  @Test void formatsRateLimits() {
    String json = "{\"session_id\":\"x\",\"rate_limits\":{\"five_hour\":{\"used_percentage\":33.6,\"resets_at\":10000},"
        + "\"seven_day\":{\"used_percentage\":53,\"resets_at\":275800}}}";
    assertEquals("5h 34% (resets 2h10m) · 7d 53% (resets 3d4h)", ClaudeSessions.rateLimits(json, 10000 - 7800));
  }

  @Test void rateLimitsDropRolledOverWindowsAndMissingFields() {
    String json = "{\"rate_limits\":{\"five_hour\":{\"used_percentage\":90,\"resets_at\":100},\"seven_day\":{\"used_percentage\":12}}}";
    assertEquals("7d 12%", ClaudeSessions.rateLimits(json, 200));
    assertEquals("", ClaudeSessions.rateLimits("{\"model\":\"x\"}", 0));
    assertEquals("", ClaudeSessions.rateLimits("{\"rate_limits\":{\"five_hour\":{\"resets_at\":5}}}", 0));
  }

  @Test void formatsDurations() {
    assertEquals("0s", ClaudeSessions.duration(-3));
    assertEquals("45s", ClaudeSessions.duration(45));
    assertEquals("7m", ClaudeSessions.duration(7 * 60 + 59));
    assertEquals("2h", ClaudeSessions.duration(7200));
    assertEquals("2h10m", ClaudeSessions.duration(7800));
    assertEquals("3d", ClaudeSessions.duration(3 * 86400));
    assertEquals("3d4h", ClaudeSessions.duration(3 * 86400 + 4 * 3600 + 59));
  }

  @Test void formatsTokensAndModel() {
    assertEquals("", ClaudeSessions.tokens(0));
    assertEquals("999", ClaudeSessions.tokens(999));
    assertEquals("1k", ClaudeSessions.tokens(1000));
    assertEquals("2k", ClaudeSessions.tokens(1500));
    assertEquals("150k", ClaudeSessions.tokens(150_000));
    assertEquals("opus-4-8", ClaudeSessions.shortModel("claude-opus-4-8"));
    assertEquals("gpt-5", ClaudeSessions.shortModel("gpt-5"));
  }

  // A long prompt overflowed the stack: the old pattern recursed once per character
  @Test void longUserPromptDoesNotOverflowTheStack() {
    String text = "x\\\"y".repeat(50_000); // x\"y: plain text with an escaped quote, 200k chars
    String line = "{\"message\":{\"role\":\"user\",\"content\":\"" + text + "\"},\"isMeta\":false}";
    java.util.regex.Matcher m = ClaudeSessions.USER_TEXT.matcher(line);
    assertTrue(m.find());
    assertEquals(text, m.group(1));
  }

  @Test void userPromptStopsAtTheClosingQuote() {
    java.util.regex.Matcher m = ClaudeSessions.USER_TEXT.matcher("\"message\":{\"role\":\"user\",\"content\":\"a \\\"b\\\" c\\\\\"}");
    assertTrue(m.find());
    assertEquals("a \\\"b\\\" c\\\\", m.group(1));
  }
}
