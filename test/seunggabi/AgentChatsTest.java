package seunggabi;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AgentChatsTest {
  @Test void rowsFillAGrid() {
    assertEquals(List.of(1), AgentChats.rows(1));
    assertEquals(List.of(2), AgentChats.rows(2));
    assertEquals(List.of(2, 1), AgentChats.rows(3));
    assertEquals(List.of(3, 2), AgentChats.rows(5));
    assertEquals(17, AgentChats.rows(17).stream().mapToInt(i -> i).sum());
  }

  @Test void savedRoomsWaitForTheirProject() {
    assertEquals(List.of("B", "A"), AgentChats.open(List.of("/b", "/closed", "/a"), java.util.Map.of("/a", "A", "/b", "B", "/c", "C")));
  }

  @Test void waitingComesFirst() {
    assertTrue(AgentChats.urgency("🔴 waiting") < AgentChats.urgency("🟡 working"));
    assertTrue(AgentChats.urgency("🟢 idle") < AgentChats.urgency("⚪ no agent"));
  }

  @Test void messagesKeepTalkAndFoldTools() {
    String jsonl = String.join("\n",
        "{\"type\":\"user\",\"message\":{\"role\":\"user\",\"content\":\"고쳐줘 \\\"x\\\"\\n둘째 줄\"}}",
        "{\"type\":\"assistant\",\"message\":{\"content\":[{\"type\":\"tool_use\",\"id\":\"t1\",\"name\":\"Bash\",\"input\":{}}]}}",
        "{\"type\":\"user\",\"message\":{\"role\":\"user\",\"content\":[{\"tool_use_id\":\"t1\",\"type\":\"tool_result\",\"content\":[{\"type\":\"text\",\"text\":\"out\"}]}]}}",
        "{\"type\":\"assistant\",\"message\":{\"content\":[{\"type\":\"tool_use\",\"id\":\"t2\",\"name\":\"Bash\",\"input\":{}}]}}",
        "{\"type\":\"assistant\",\"message\":{\"content\":[{\"type\":\"tool_use\",\"id\":\"t3\",\"name\":\"Edit\",\"input\":{}}]}}",
        "{\"type\":\"user\",\"isMeta\":true,\"message\":{\"role\":\"user\",\"content\":\"hidden\"}}",
        "{\"type\":\"user\",\"message\":{\"role\":\"user\",\"content\":\"<bash-stdout></bash-stdout>\"}}",
        "{\"type\":\"assistant\",\"message\":{\"content\":[{\"type\":\"text\",\"text\":\"했습니다\"}]}}",
        "{\"type\":\"user\",\"message\":{\"role\":\"user\",\"content\":[{\"type\":\"text\",\"text\":\"이미지와 함께\"}]}}");
    assertEquals(List.of(new ClaudeSessions.Msg("user", "고쳐줘 \"x\"\n둘째 줄", 0), new ClaudeSessions.Msg("tool", "Bash, Edit", 0),
        new ClaudeSessions.Msg("agent", "했습니다", 0), new ClaudeSessions.Msg("user", "이미지와 함께", 0)), ClaudeSessions.messages(jsonl));
  }

  private static final String HUMAN = "\"commandMode\":\"prompt\",\"origin\":{\"kind\":\"human\"},\"timestamp\":\"2026-01-01T00:00:05.000Z\",\"humanTurn\":true},\"type\":\"attachment\"}";

  private static List<String> mine(String... lines) {
    return ClaudeSessions.messages(String.join("\n", lines)).stream().filter(m -> m.who().equals("user")).map(ClaudeSessions.Msg::text).toList();
  }

  @Test void messagesSentWhileTheAgentWorksAreShown() {
    assertEquals(List.of("도중에 \"보냄\""), mine("{\"attachment\":{\"type\":\"queued_command\",\"prompt\":\"도중에 \\\"보냄\\\"\"," + HUMAN));
    assertEquals(List.of("그림"), mine("{\"attachment\":{\"type\":\"queued_command\",\"prompt\":[{\"type\":\"text\",\"text\":\"그림\"}]," + HUMAN));
    assertEquals(List.of(), mine("{\"attachment\":{\"type\":\"queued_command\",\"prompt\":\"다른 에이전트\"," + HUMAN.replace("human\"", "peer\"")),
        "another agent's message is not yours");
    assertEquals(List.of(), mine("{\"attachment\":{\"type\":\"queued_command\",\"prompt\":\"x\"," + HUMAN.replace("\"prompt\"", "\"task-notification\"")));
  }

  @Test void queuedMessageShowsAtOnceAndOnlyOnce() {
    String in = "{\"type\":\"queue-operation\",\"operation\":\"enqueue\",\"timestamp\":\"2026-01-01T00:00:05.000Z\",\"content\":\"hi\"}";
    String note = in.replace("hi", "<task-notification>x</task-notification>");
    String out = "{\"type\":\"queue-operation\",\"operation\":\"remove\",\"content\":\"hi\"}";
    String next = "{\"type\":\"queue-operation\",\"operation\":\"dequeue\"}";
    String user = "{\"type\":\"user\",\"message\":{\"role\":\"user\",\"content\":\"hi\"}}";
    assertEquals(List.of("hi"), mine(in));
    assertEquals(List.of("hi"), mine(in, out, "{\"attachment\":{\"type\":\"queued_command\",\"prompt\":\"hi\"," + HUMAN));
    assertEquals(List.of("hi"), mine(in, next, user));
    assertEquals(List.of("hi"), mine(note, in, next), "dequeue takes the hidden notification, not yours");
  }

  @Test void growingTranscriptIsReadOnFromWhereItWas(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
    java.nio.file.Path f = dir.resolve("t.jsonl");
    String one = "{\"type\":\"user\",\"message\":{\"role\":\"user\",\"content\":\"하나\"}}\n", two = one.replace("하나", "둘");
    byte[] b = two.getBytes(java.nio.charset.StandardCharsets.UTF_8);
    java.nio.file.Files.writeString(f, one);
    ClaudeSessions.Talk t = new ClaudeSessions.Talk(f);
    assertEquals(1, t.read().size());
    java.nio.file.Files.write(f, java.util.Arrays.copyOf(b, b.length - 6), java.nio.file.StandardOpenOption.APPEND);
    assertEquals(1, t.read().size(), "a line still being written waits");
    java.nio.file.Files.write(f, java.util.Arrays.copyOfRange(b, b.length - 6, b.length), java.nio.file.StandardOpenOption.APPEND);
    assertEquals(List.of("하나", "둘"), t.read().stream().map(ClaudeSessions.Msg::text).toList());
    java.nio.file.Files.writeString(f, two);
    assertEquals(List.of("둘"), t.read().stream().map(ClaudeSessions.Msg::text).toList(), "a shorter file is read anew");
  }

  @Test void commandsShowAsTypedAndSummariesNot() {
    String u = "{\"type\":\"user\",\"message\":{\"role\":\"user\",\"content\":\"%s\"}%s}";
    assertEquals(List.of("pasted\nlook", "/done now", "/compact", "! ls"), mine(
        u.formatted("<pasted_content id=\\\"a1\\\">\\npasted\\n</pasted_content>\\nlook", ""),
        u.formatted("<command-message>done</command-message>\\n<command-name>/done</command-name>\\n<command-args>now</command-args>", ""),
        u.formatted("<command-name>/compact</command-name>\\n<command-args></command-args>", ""),
        u.formatted("<bash-input>ls</bash-input>", ""),
        u.formatted("This session is being continued", ",\"isCompactSummary\":true")));
  }

  @Test void timeIsTheRecordsOwn() {
    assertEquals(java.time.Instant.parse("2026-01-01T00:00:05Z").toEpochMilli(), ClaudeSessions.messages(
        "{\"type\":\"assistant\",\"message\":{\"content\":[{\"type\":\"tool_use\",\"id\":\"t\",\"name\":\"X\",\"input\":{\"timestamp\":\"2020-01-01T00:00:00Z\"}}]},\"timestamp\":\"2026-01-01T00:00:05.000Z\"}").get(0).time());
  }

  @Test void bubblesHaveADayLineAndOneTimePerMinute() {
    var utc = java.time.ZoneOffset.UTC;
    long day = 86_400_000L;
    var rows = ChatBubbles.rows(List.of(new ClaudeSessions.Msg("user", "a", day), new ClaudeSessions.Msg("user", "b", day + 1000),
        new ClaudeSessions.Msg("user", "c", day + 60_000), new ClaudeSessions.Msg("agent", "d", 2 * day)), utc);
    assertEquals(List.of("day", "user", "user", "user", "day", "agent"), rows.stream().map(ClaudeSessions.Msg::who).toList());
    assertEquals("", ChatBubbles.time(rows, 1, utc), "the next one is in the same minute");
    for (int i : new int[]{2, 3, 5}) assertTrue(!ChatBubbles.time(rows, i, utc).isEmpty());
  }

  @Test void longChatsShowTheEndInSteps() {
    assertEquals(0, ChatBubbles.from(100));
    assertEquals(50, ChatBubbles.from(101));
    assertEquals(50, ChatBubbles.from(149));
    assertEquals(100, ChatBubbles.from(150));
  }

  @Test void inputFollowsTheState() {
    assertEquals("menu", ChatRoom.card("🔴 waiting", "Trust this folder?"));
    assertEquals("text", ChatRoom.card("🔴 waiting", ""));
    assertEquals("start", ChatRoom.card("⚪ no agent", ""));
  }
}
