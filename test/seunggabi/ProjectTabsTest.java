package seunggabi;

import org.junit.jupiter.api.Test;

import com.intellij.ui.mac.foundation.ID;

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

  @Test void releaseTabsGoLastSortedByNameCaseInsensitive() {
    assertEquals(List.of("a", "C", "f", "b", "d", "e"), ProjectTabs.order(List.of("d", "a", "e", "C", "b", "f"), NAME, REL, true));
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
    assertEquals(List.of("a", "C", "f", "b", "d", "e"), ProjectTabs.windowOrder(opened, NAME, REL, true, true));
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

  @Test void selectionIsRestoredOnlyWhenTheMovesChangedIt() {
    ID a = new ID(1), b = new ID(2);
    assertFalse(ProjectTabs.reselect(a, new ID(1)), "still selected: no extra tab swap");
    assertTrue(ProjectTabs.reselect(a, b));
    assertTrue(ProjectTabs.reselect(a, ID.NIL));
    assertFalse(ProjectTabs.reselect(null, b));
    assertFalse(ProjectTabs.reselect(ID.NIL, b));
  }
}
