package seunggabi;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

class ProjectTabsTest {
  private static final Pattern RELEASE = ProjectTabs.releasePattern("^release([/-].*)?$");

  // tab = project name, branches by project
  private static final Map<String, String> BRANCH = Map.of(
      "d", "release", "a", "feature/x", "C", "main", "b", "release/1.2", "e", "release-2026", "f", "releases");
  private static final Function<String, String> NAME = s -> s;
  private static final Predicate<String> REL = s -> RELEASE.matcher(BRANCH.get(s)).find();

  @Test void defaultReleasePattern() {
    assertTrue(RELEASE.matcher("release").find());
    assertTrue(RELEASE.matcher("release/1.2").find());
    assertTrue(RELEASE.matcher("release-2026").find());
    assertFalse(RELEASE.matcher("releases").find());
    assertFalse(RELEASE.matcher("feature/release").find());
  }

  @Test void blankOrInvalidPatternIsNull() {
    assertNull(ProjectTabs.releasePattern(""));
    assertNull(ProjectTabs.releasePattern("  "));
    assertNull(ProjectTabs.releasePattern("(["));
  }

  @Test void releaseNeedsAKnownBranchAndARegex() {
    assertTrue(ProjectTabs.isRelease("release/1", RELEASE));
    assertFalse(ProjectTabs.isRelease("feature/x", RELEASE));
    assertFalse(ProjectTabs.isRelease("", ProjectTabs.releasePattern(".*")), "branch not read yet");
    assertFalse(ProjectTabs.isRelease("release/1", null), "blank or invalid regex");
  }

  @Test void releaseTabsGoLastKeepingTheirOrder() {
    assertEquals(List.of("a", "C", "f", "d", "e", "b"), ProjectTabs.order(List.of("d", "a", "e", "C", "b", "f"), NAME, REL, true));
  }

  @Test void waitingThenWorkingReleaseTabsComeFirstAmongRelease() {
    java.util.function.ToIntFunction<String> rank = o -> o.equals("e") ? 0 : o.equals("b") ? 1 : 2;
    assertEquals(List.of("a", "C", "f", "e", "b", "d"), ProjectTabs.order(List.of("d", "a", "e", "C", "b", "f"), NAME, REL, rank, true));
    assertNotEquals(ProjectTabs.groupKey(List.of("a", "d"), NAME, REL, o -> 2), ProjectTabs.groupKey(List.of("a", "d"), NAME, REL, o -> 1));
  }

  @Test void releaseByNameSortsInsideEachRank() {
    java.util.function.ToIntFunction<String> rank = o -> o.equals("e") ? 0 : 2;
    assertEquals(List.of("a", "C", "f", "e", "b", "d"), ProjectTabs.order(List.of("d", "a", "e", "C", "b", "f"), NAME, REL, rank, true, true));
  }

  @Test void manualOrderIsKeptInsideEachHalf() {
    assertEquals(List.of("f", "C", "a", "e", "d", "b"), ProjectTabs.order(List.of("e", "f", "d", "C", "a", "b"), NAME, REL, false));
  }

  @Test void alreadySortedStaysTheSame() {
    List<String> tabs = List.of("a", "C", "d");
    assertEquals(tabs, ProjectTabs.order(tabs, NAME, REL, true));
  }

  @Test void groupKeyIgnoresOrderButNotReleaseState() {
    String k = ProjectTabs.groupKey(List.of("a", "d", "C"), NAME, REL);
    assertEquals(k, ProjectTabs.groupKey(List.of("d", "C", "a"), NAME, REL));
    assertEquals("C,a|d", k);
    assertNotEquals(k, ProjectTabs.groupKey(List.of("a", "d", "C"), NAME, s -> s.equals("a")));
    assertNotEquals(k, ProjectTabs.groupKey(List.of("a", "d"), NAME, REL));
  }

  @Test void windowsOffMacUseTheTabOrder() {
    List<String> opened = List.of("d", "a", "e", "C", "b", "f");
    assertEquals(List.of("a", "C", "f", "d", "e", "b"), ProjectTabs.windowOrder(opened, NAME, REL, true, true));
    assertEquals(List.of("a", "C", "f", "d", "e", "b"), ProjectTabs.windowOrder(opened, NAME, REL, true, false));
  }

  @Test void windowsKeepOpeningOrderWhenSortingIsOff() {
    List<String> opened = List.of("d", "a", "e");
    assertEquals(opened, ProjectTabs.windowOrder(opened, NAME, REL, false, true));
    assertNotSame(opened, ProjectTabs.windowOrder(opened, NAME, REL, false, true));
  }

  @Test void windowsWithoutReleasePatternAreByName() {
    assertEquals(List.of("a", "b", "C", "d"), ProjectTabs.windowOrder(List.of("d", "C", "b", "a"), NAME, s -> false, true, true));
  }

  // #30: AppKit aborted the IDE when tabs were moved while windows were still joining the group or in full screen

  @Test void sortWaitsOneTickAfterTheWindowsChange() {
    ProjectTabs.settled(Set.of("reset"));
    assertFalse(ProjectTabs.settled(Set.of("a", "b")), "a window just joined: skip this tick");
    assertTrue(ProjectTabs.settled(Set.of("b", "a")), "same windows, any order: sort now");
    assertFalse(ProjectTabs.settled(Set.of("a", "b", "c")), "another window joined: skip again");
    assertFalse(ProjectTabs.settled(Set.of("a", "c")), "a window closed: skip again");
    assertTrue(ProjectTabs.settled(Set.of("a", "c")));
  }

  @Test void fullScreenOrUnshownSelectedTabBlocksTheMove() {
    long fullScreen = 1L << 14, titled = 1, resizable = 1 << 3;
    assertTrue(ProjectTabs.canMove(titled | resizable, true));
    assertFalse(ProjectTabs.canMove(titled | resizable | fullScreen, true));
    assertFalse(ProjectTabs.canMove(fullScreen, true));
    assertFalse(ProjectTabs.canMove(titled, false));
  }

  @Test void notifiesOncePerBlockedStateAndOnlyWhenIdle() {
    java.util.Set<String> a = java.util.Set.of("g1"), ab = java.util.Set.of("g1", "g2"), none = java.util.Set.of();
    assertTrue(ProjectTabs.shouldNotify(a, none, 3000, false));
    assertFalse(ProjectTabs.shouldNotify(a, none, 2999, false), "typing");
    assertFalse(ProjectTabs.shouldNotify(a, a, 60000, false), "same state: keep the old notification");
    assertTrue(ProjectTabs.shouldNotify(ab, a, 3000, false), "a new resort is needed");
    assertFalse(ProjectTabs.shouldNotify(none, a, 3000, false), "nothing to sort");
    assertFalse(ProjectTabs.shouldNotify(a, none, 3000, true), "a resort is running");
  }

  @Test void fullScreenChangeIsGivenUpAfterThreeSeconds() {
    assertFalse(ProjectTabs.waitedTooLong(2999));
    assertTrue(ProjectTabs.waitedTooLong(3000));
  }

  // the window ID type loads the native library, which the Linux CI image does not have
  @org.junit.jupiter.api.condition.EnabledOnOs(org.junit.jupiter.api.condition.OS.MAC)
  @Test void staleFullScreenFlagStopsBlockingAfterTheWait() {
    com.intellij.ui.mac.foundation.ID w = new com.intellij.ui.mac.foundation.ID(424242);
    assertTrue(ProjectTabs.closing(w, 1L << 14, 0), "still in full screen");
    assertTrue(ProjectTabs.closing(w, 0, 1000), "just left: the exit animation may still run");
    assertTrue(ProjectTabs.closing(w, 0, 3999));
    assertFalse(ProjectTabs.closing(w, 0, 4000), "windowed for 3 s: the flag is stale");
    assertTrue(ProjectTabs.closing(w, 1L << 14, 5000), "full screen again");
    assertTrue(ProjectTabs.closing(w, 0, 5001), "the wait starts over");
  }

  @Test void laggingFlagGetsOneMoreWaitBeforeGivingUp() {
    assertTrue(ProjectTabs.gaveUp(3000, false), "the window never changed");
    assertFalse(ProjectTabs.gaveUp(3000, true), "the flag expires just after this");
    assertTrue(ProjectTabs.gaveUp(6000, true));
  }

  @Test void automaticSortWaitsForQuietInput() {
    assertFalse(ProjectTabs.quiet(1499), "a drag may still be in progress");
    assertTrue(ProjectTabs.quiet(1500));
  }

  @Test void fullScreenBitIsRead() {
    assertTrue(ProjectTabs.fullScreen(1L << 14 | 1));
    assertFalse(ProjectTabs.fullScreen(1 | 1 << 3));
  }

  @Test void selectionIsRestoredOnlyWhenTheMovesChangedIt() {
    // window IDs stand in as strings: ID is JNA-backed on some IDE versions and needs the native library
    String nil = "nil";
    assertFalse(ProjectTabs.reselect("a", new String("a"), nil), "still selected: no extra tab swap");
    assertTrue(ProjectTabs.reselect("a", "b", nil));
    assertTrue(ProjectTabs.reselect("a", nil, nil));
    assertFalse(ProjectTabs.reselect(null, "b", nil));
    assertFalse(ProjectTabs.reselect(nil, "b", nil));
  }

  @Test void activeTabsSortByBranchThenNameReleaseKeepOrder() {
    Map<String, String> br = Map.of("z", "feat/a", "y", "feat/a-b", "x", "feat/a", "w", "release/1", "v", "release/2");
    Predicate<String> rel = s -> RELEASE.matcher(br.get(s)).find();
    Function<String, String> key = s -> ProjectTabs.sortKey(s, br.get(s), rel.test(s));
    assertEquals(List.of("x", "z", "y", "w", "v"), ProjectTabs.order(List.of("w", "y", "z", "v", "x"), key, rel, true));
  }

  @Test void naturalOrderComparesDigitRunsByValue() {
    List<String> l = new java.util.ArrayList<>(List.of("feat/#10", "BACKLOG-1049", "feat/#9", "backlog-999", "feat/#09x", "a", "A1"));
    l.sort(ProjectTabs::natural);
    assertEquals(List.of("a", "A1", "backlog-999", "BACKLOG-1049", "feat/#9", "feat/#09x", "feat/#10"), l);
    assertEquals(0, ProjectTabs.natural("Abc", "abc"));
    assertTrue(ProjectTabs.natural("a\u0000z", "a-b\u0000a") < 0);
  }
}
