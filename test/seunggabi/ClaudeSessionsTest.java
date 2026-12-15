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

  private static String usage(String id, int in, int out) {
    return "{\"type\":\"assistant\",\"requestId\":\"" + id + "\",\"message\":{\"usage\":{\"input_tokens\":" + in
        + ",\"output_tokens\":" + out + "}}}\n";
  }

  @Test void totalsOffsetStaysOnLineBoundariesAfterInvalidUtf8(@TempDir Path dir) throws Exception {
    Path f = dir.resolve("t.jsonl");
    byte[] bad = {'{', '"', 'x', '"', ':', '"', (byte) 0xC3, (byte) 0x28, (byte) 0xFF, '"', '}', '\n'}; // invalid UTF-8
    Files.write(f, bad);
    Files.writeString(f, usage("r1", 10, 1), java.nio.file.StandardOpenOption.APPEND);
    ClaudeSessions.Totals t = ClaudeSessions.totals(f, new ClaudeSessions.Totals(), 1 << 20);
    assertEquals(Files.size(f), t.offset, "offset is the byte length, not a re-encoded length");
    Files.writeString(f, usage("r2", 20, 2), java.nio.file.StandardOpenOption.APPEND);
    ClaudeSessions.totals(f, t, 1 << 20);
    assertEquals(30, t.in);
    assertEquals(3, t.out);
  }

  @Test void totalsKeepTheLastRealUsageLine(@TempDir Path dir) throws Exception {
    Path f = dir.resolve("t.jsonl");
    String synthetic = "{\"type\":\"assistant\",\"message\":{\"model\":\"<synthetic>\",\"usage\":{\"input_tokens\":0}}}\n";
    Files.writeString(f, usage("r1", 3, 1) + synthetic);
    ClaudeSessions.Totals t = ClaudeSessions.totals(f, new ClaudeSessions.Totals(), 1 << 20);
    assertEquals(3, t.turn.context(), "a synthetic line is not the model's last turn");
    assertFalse(t.behind);
    Files.writeString(f, usage("r2", 5, 1), java.nio.file.StandardOpenOption.APPEND);
    ClaudeSessions.totals(f, t, 1 << 20);
    assertEquals(5, t.turn.context());
  }

  @Test void totalsAreBehindUntilABacklogIsDrained(@TempDir Path dir) throws Exception {
    Path f = dir.resolve("t.jsonl");
    StringBuilder b = new StringBuilder();
    for (int i = 0; i < 100; i++) b.append(usage("r" + i, i, 1));
    Files.writeString(f, b);
    ClaudeSessions.Totals t = ClaudeSessions.totals(f, new ClaudeSessions.Totals(), 1000);
    assertTrue(t.behind, "the last line read so far is not the file's last line yet");
    for (int i = 0; i < 100 && t.behind; i++) ClaudeSessions.totals(f, t, 1000);
    assertFalse(t.behind);
    assertEquals(99, t.turn.context());
  }

  @Test void totalsDrainsABigBacklogOverSeveralReads(@TempDir Path dir) throws Exception {
    Path f = dir.resolve("t.jsonl");
    StringBuilder b = new StringBuilder();
    for (int i = 0; i < 100; i++) b.append(usage("r" + i, 1, 1));
    Files.writeString(f, b);
    ClaudeSessions.Totals t = new ClaudeSessions.Totals();
    ClaudeSessions.totals(f, t, 1000);
    assertTrue(t.in > 0 && t.in < 100, "one read takes at most the cap");
    for (int i = 0; i < 100 && t.offset < Files.size(f); i++) ClaudeSessions.totals(f, t, 1000);
    assertEquals(100, t.in);
  }

  @Test void totalsSkipsALineLongerThanOneRead(@TempDir Path dir) throws Exception {
    Path f = dir.resolve("t.jsonl");
    Files.writeString(f, usage("r1", 5, 1) + "{\"big\":\"" + "x".repeat(5000) + "\"}\n" + usage("r2", 7, 1));
    ClaudeSessions.Totals t = new ClaudeSessions.Totals();
    for (int i = 0; i < 50 && t.offset < Files.size(f); i++) ClaudeSessions.totals(f, t, 1000);
    assertEquals(Files.size(f), t.offset, "the long line does not stall the offset");
    assertEquals(12, t.in);
  }

  @Test void totalsKeepsAHalfWrittenLastLine(@TempDir Path dir) throws Exception {
    Path f = dir.resolve("t.jsonl");
    String line = usage("r1", 4, 1);
    Files.writeString(f, line.substring(0, 20));
    ClaudeSessions.Totals t = ClaudeSessions.totals(f, new ClaudeSessions.Totals(), 1 << 20);
    assertEquals(0, t.offset);
    Files.writeString(f, line.substring(20), java.nio.file.StandardOpenOption.APPEND);
    ClaudeSessions.totals(f, t, 1 << 20);
    assertEquals(4, t.in);
  }

  @Test void variantsResolveSymlinksAndRetryAMissingFolder(@TempDir Path dir) throws Exception {
    Path real = Files.createDirectory(dir.resolve("real")), link = Files.createSymbolicLink(dir.resolve("link"), real);
    assertTrue(ClaudeSessions.variants(link.toString()).contains(real.toRealPath().toString()));
    Path later = dir.resolve("later");
    assertEquals(java.util.Set.of(later.toString()), ClaudeSessions.variants(later.toString()));
    Files.createDirectory(later);
    assertTrue(ClaudeSessions.variants(later.toString()).contains(later.toRealPath().toString()), "a missing folder is not cached");
  }

  @Test void totalsStartOverCleanlyWhenARewriteFollowsALongLine(@TempDir Path dir) throws Exception {
    Path f = dir.resolve("t.jsonl");
    Files.writeString(f, "{\"big\":\"" + "x".repeat(5000) + "\"}\n");
    ClaudeSessions.Totals t = new ClaudeSessions.Totals();
    ClaudeSessions.totals(f, t, 1000);
    assertTrue(t.skipping);
    Files.writeString(f, usage("r1", 9, 1)); // rewritten, shorter than the offset
    ClaudeSessions.totals(f, t, 1000);
    assertEquals(9, t.in, "the first line of the new file is not dropped as the tail of the old long line");
  }

  @Test void noTmuxFolderMeansNoServer(@TempDir Path dir) throws Exception {
    assertFalse(ClaudeSessions.serverMayRun(dir.toString(), 501), "no tmux-<uid> folder: skip the spawn");
    Files.createDirectory(dir.resolve("tmux-501"));
    assertTrue(ClaudeSessions.serverMayRun(dir.toString(), 501));
    assertFalse(ClaudeSessions.serverMayRun(dir.toString(), 502), "another user's server is not ours");
  }

  @Test void panelsShareOnePaneRead() {
    assertSame(ClaudeSessions.panes(), ClaudeSessions.panes(), "a second panel within 2.5 s reuses the list, no new tmux");
  }

  @Test void paneIsInTheFolderElseTheOnlyOneBelow() {
    java.util.List<String[]> panes = java.util.List.of(
        new String[]{"%1", "/w/h/airflow/batch", "2.1.347"}, new String[]{"%2", "/w/h", "zsh"}, new String[]{"%3", "/w/a", "2.1.347"});
    assertEquals("%3", ClaudeSessions.pane(java.util.Set.of("/w/a"), panes));
    assertEquals("%1", ClaudeSessions.pane(java.util.Set.of("/w/h"), panes), "agent in a subfolder, the folder's own pane is a shell");
    assertEquals("", ClaudeSessions.pane(java.util.Set.of("/w"), panes), "two below: ambiguous");
    assertEquals("", ClaudeSessions.pane(java.util.Set.of("/w/ha"), panes), "a sibling with the same prefix is not below");
  }
}
