package seunggabi;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ProjectLoadTest {
  @Test void labelTellsStatesApart() {
    assertEquals("🔴 waiting", ProjectLoad.label("❓", true, true));
    assertEquals("🟡 working", ProjectLoad.label("⏳", true, true));
    assertEquals("🔵 done", ProjectLoad.label("✓", true, true));
    assertEquals("🟢 idle", ProjectLoad.label("✓", false, false));
    assertEquals("⚪ no agent", ProjectLoad.label("✓", false, true));
  }

  @Test void lastUsedButtonMovesToTheFront() {
    assertEquals(List.of("Wake", "Go", "Me"), ProjectLoad.recent(List.of("Wake"), List.of("Go", "Wake", "Me")));
    assertEquals(List.of("Go", "Me"), ProjectLoad.recent(List.of(), List.of("Go", "Me")));
  }

  @Test void buttonsFollowTheRecentOrder() {
    javax.swing.JPanel p = new javax.swing.JPanel();
    for (String t : List.of("Go", "Me", "Chats", "Wake")) p.add(new javax.swing.JButton(t));
    ProjectLoad.Panel.reorder(p, List.of("Wake", "gone in this version", "Chats"));
    assertEquals(List.of("Wake", "Chats", "Go", "Me"),
        java.util.Arrays.stream(p.getComponents()).map(c -> ((javax.swing.JButton) c).getText()).toList());
  }

  @Test void countsSkipEmptyStates() {
    assertEquals(List.of("🔴 1", "🟢 2", "⚪ 1"), ProjectLoad.counts(List.of("🟢 idle", "🔴 waiting 3m", "🟢 idle idx", "⚪ no agent")));
    assertEquals(List.of(), ProjectLoad.counts(List.of()));
  }
}
