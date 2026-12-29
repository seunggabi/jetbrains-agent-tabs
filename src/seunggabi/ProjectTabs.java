package seunggabi;

import com.intellij.ide.IdeEventQueue;
import com.intellij.notification.Notification;
import com.intellij.notification.NotificationAction;
import com.intellij.notification.NotificationType;
import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.keymap.KeymapManager;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.options.advanced.AdvancedSettings;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.project.ProjectManager;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.util.SystemInfo;
import com.intellij.openapi.wm.IdeFocusManager;
import com.intellij.openapi.wm.IdeFrame;
import com.intellij.openapi.wm.WindowManager;
import com.intellij.openapi.wm.ToolWindow;
import com.intellij.openapi.wm.ToolWindowManager;
import com.intellij.ui.mac.foundation.Foundation;
import com.intellij.ui.mac.foundation.ID;
import com.intellij.ui.mac.foundation.MacUtil;

import javax.swing.JFrame;
import javax.swing.KeyStroke;
import java.awt.AWTEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.Component;
import javax.swing.Timer;
import java.lang.reflect.Method;
import com.intellij.openapi.wm.StatusBar;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * Project windows in tab-bar order, and moving release-branch projects behind the rest when merged into macOS tabs. On
 * Windows and Linux there are no window tabs: each project is its own window, numbered in the same order (release
 * branches last, by name), and switching brings that window to the front.
 */
final class ProjectTabs {
  record Tab(Project project, JFrame frame, ID window) {}

  private static final long NS_WINDOW_ABOVE = 1, NS_WINDOW_BELOW = -1; // NSWindowOrderingMode is an NSInteger
  private static final long NS_WINDOW_STYLE_MASK_FULL_SCREEN = 1L << 14;
  private static final Logger LOG = Logger.getInstance(ProjectTabs.class);
  private static Timer timer;
  private static boolean redrawBroken;

  private ProjectTabs() {}

  /** One app-wide poller: the tab group is shared by all projects. */
  static synchronized void start() {
    if (timer != null) return;
    // the automatic sort waits until the mouse and keyboard are quiet: a tab drag in progress must not race the tab bar redraw
    timer = new Timer(1000, e -> {
      long now = System.currentTimeMillis();
      if (mouseDown()) lastPress = now;
      watchFlags();
      if (!busy && quiet(Math.min(IdeEventQueue.getInstance().getIdleTime(), now - lastPress))) sortAll();
      notifyIfIdle();
    });
    timer.start();
    java.util.concurrent.ScheduledFuture<?> states = com.intellij.util.concurrency.AppExecutorUtil.getAppScheduledExecutorService()
        .scheduleWithFixedDelay(ClaudeSessions::refreshStates, 0, 2, java.util.concurrent.TimeUnit.SECONDS);
    // The terminal keeps keystrokes for the shell; take our shortcuts before any component sees them
    IdeEventQueue.getInstance().addPreprocessor(ProjectTabs::shortcut, ApplicationManager.getApplication());
    Disposer.register(ApplicationManager.getApplication(), () -> {
      synchronized (ProjectTabs.class) {
        timer.stop();
        timer = null;
        if (note != null) note.expire();
        states.cancel(false);
      }
    });
  }

  private static List<Tab> openTabs() {
    List<Tab> all = new ArrayList<>();
    WindowManager wm = WindowManager.getInstance();
    for (IdeFrame f : wm.getAllProjectFrames()) {
      Project p = f.getProject();
      if (p == null || p.isDisposed()) continue;
      JFrame jf = wm.getFrame(p);
      if (jf == null || !jf.isDisplayable()) continue;
      ID w = SystemInfo.isMac ? MacUtil.getWindowFromJavaWindow(jf) : null;
      all.add(new Tab(p, jf, w == null || ID.NIL.equals(w) ? null : w));
    }
    return all;
  }

  /**
   * Tabs of the window group `p` is in, in tab-bar order; every project window when it is not in a tab group. Off macOS:
   * every project window in Agent Tabs order.
   */
  static List<Tab> tabs(Project p) {
    if (!SystemInfo.isMac) return windows();
    List<Tab> all = openTabs();
    for (Tab t : all) {
      if (t.project() == p) {
        List<Tab> group = group(t, all);
        return group.size() > 1 ? group : all;
      }
    }
    return all;
  }

  /** Windows/Linux: project windows in opening order, then release branches last and by name (as the macOS tabs). */
  private static List<Tab> windows() {
    List<Tab> open = new ArrayList<>();
    WindowManager wm = WindowManager.getInstance();
    for (Project p : ProjectManager.getInstance().getOpenProjects()) {
      if (p.isDisposed()) continue;
      JFrame jf = wm.getFrame(p);
      if (jf != null && jf.isDisplayable()) open.add(new Tab(p, jf, null));
    }
    Pattern release = releasePattern();
    return windowOrder(open, o -> sortKey(o.project(), release), o -> release != null && isRelease(o.project(), release),
        o -> rank(o, force), AdvancedSettings.getBoolean("branch.tab.sort"), AdvancedSettings.getBoolean("branch.tab.sort.by.name"),
        AdvancedSettings.getBoolean("branch.tab.release.by.name"));
  }

  /** Window order off macOS: as opened when sorting is off, else non-release first, then release (see order). */
  static <T> List<T> windowOrder(List<T> open, java.util.function.Function<T, String> name, java.util.function.Predicate<T> release,
                                 boolean sort, boolean byName) {
    return sort ? order(open, name, release, byName) : new ArrayList<>(open);
  }

  static <T> List<T> windowOrder(List<T> open, java.util.function.Function<T, String> name, java.util.function.Predicate<T> release,
                                 java.util.function.ToIntFunction<T> rank, boolean sort, boolean byName, boolean releaseByName) {
    return sort ? order(open, name, release, rank, byName, releaseByName) : new ArrayList<>(open);
  }

  // NSWindow.tabbedWindows is nil when the window is not tabbed; non-project windows are skipped
  private static List<Tab> group(Tab t, List<Tab> all) {
    List<Tab> out = new ArrayList<>();
    if (!SystemInfo.isMac || t.window() == null) return out;
    ID arr = Foundation.invoke(t.window(), "tabbedWindows");
    if (arr == null || ID.NIL.equals(arr)) return out;
    int n = Foundation.invoke(arr, "count").intValue();
    for (int i = 0; i < n; i++) {
      ID w = Foundation.invoke(arr, "objectAtIndex:", (long) i);
      for (Tab o : all) if (w.equals(o.window())) out.add(o);
    }
    return out;
  }

  /** Groups already sorted for their current set of tabs and release states; a hand-dragged order is kept until one changes. */
  private static Set<String> settled = new HashSet<>();
  private static boolean force;
  /** Windows seen on the last tick: moving tabs while a window is still joining the group can abort AppKit (#30). */
  private static Set<?> lastWindows = Set.of();

  /** True when the same windows were open on the last tick too; a change is remembered and waits for the next tick. */
  static boolean settled(Set<?> windows) {
    if (windows.equals(lastWindows)) return true;
    lastWindows = windows;
    return false;
  }

  /** A group can be reordered only when no window is in (or entering) full screen and the selected tab is shown (#30). */
  static boolean canMove(long styleMask, boolean visible) {
    return visible && (styleMask & NS_WINDOW_STYLE_MASK_FULL_SCREEN) == 0;
  }

  /** Re-select the saved tab only if the moves changed the selection: an extra tab swap is what aborted AppKit (#30). */
  static <T> boolean reselect(T saved, T now, T nil) {
    return saved != null && !nil.equals(saved) && !saved.equals(now);
  }

  /** Groups whose sort is blocked by full screen (EDT only); a change of this set is what the user is told about. */
  private static final Set<String> pending = new HashSet<>();
  private static Set<String> shownFor = Set.of();
  private static Notification note;
  private static boolean busy;
  private static final long IDLE_MS = 3000, FULL_SCREEN_WAIT_MS = 3000, SETTLE_MS = 500, POLL_MS = 100, QUIET_MS = 1500;

  /** No input for QUIET_MS: any tab drag has been dropped and IntelliJ's own move has run. */
  static boolean quiet(long idleMs) {
    return idleMs >= QUIET_MS;
  }

  private static long lastPress;

  /** AppKit tracks a native tab drag itself, so IntelliJ sees no input and its idle time keeps growing while the tab is held. */
  private static boolean mouseDown() {
    return SystemInfo.isMac && Foundation.invoke("NSEvent", "pressedMouseButtons").longValue() != 0;
  }

  static boolean fullScreen(long styleMask) {
    return (styleMask & NS_WINDOW_STYLE_MASK_FULL_SCREEN) != 0;
  }

  /**
   * EDT: IntelliJ's own full screen flag, set on AppKit's didEnter and cleared only after didExit. The window's bit
   * clears before the exit animation ends, and a tab move then aborts the IDE ("windowToTakeFrom should be in FS").
   */
  private static boolean ideFullScreen(JFrame f) {
    return Boolean.TRUE.equals(f.getRootPane().getClientProperty("Idea.Is.In.FullScreen.Mode.Now"));
  }

  private static Set<ID> flagged(List<Tab> tabs) {
    Set<ID> out = new HashSet<>();
    for (Tab t : tabs) if (t.window() != null && ideFullScreen(t.frame())) out.add(t.window());
    return out;
  }

  /** When each flagged window was first seen out of full screen. */
  private static final Map<ID, Long> outSince = new java.util.concurrent.ConcurrentHashMap<>();

  /**
   * Is a flagged window still in, or still leaving, full screen? IntelliJ also sets its flag from the saved state and
   * clears it only on that tab's own didExit, which a background tab may never get: the flag then stays for good and
   * blocked every sort. So it counts only for FULL_SCREEN_WAIT_MS after the window's own bit was first seen clear.
   */
  static boolean closing(ID window, long styleMask, long now) {
    if (fullScreen(styleMask)) {
      outSince.remove(window);
      return true;
    }
    Long since = outSince.putIfAbsent(window, now);
    return since == null || !waitedTooLong(now - since);
  }

  /** EDT, every second: a flagged window seen in full screen starts its wait over, whether or not a sort is tried meanwhile. */
  private static void watchFlags() {
    if (!SystemInfo.isMac) return;
    Set<ID> flagged = flagged(openTabs());
    outSince.keySet().retainAll(flagged); // closed windows, and a cleared flag
    if (flagged.isEmpty()) return;
    Foundation.executeOnMainThread(true, false, () -> {
      try {
        for (ID w : flagged) closing(w, Foundation.invoke(w, "styleMask").longValue(), System.currentTimeMillis());
      } catch (RuntimeException e) {
        LOG.debug("Reading full screen state failed", e);
      }
    });
  }

  /** A window that does not change is given up after the wait; a lagging flag expires by itself, so it gets one more wait. */
  static boolean gaveUp(long elapsedMs, boolean windowsThere) {
    return waitedTooLong(windowsThere ? elapsedMs / 2 : elapsedMs);
  }

  /** Tell the user once per distinct blocked state, and only while they are not typing or moving the mouse. */
  static boolean shouldNotify(Set<String> pending, Set<String> shownFor, long idleMs, boolean busy) {
    return !busy && !pending.isEmpty() && !pending.equals(shownFor) && idleMs >= IDLE_MS;
  }

  /** The full-screen change is waited for this long; after that nothing more is done. */
  static boolean waitedTooLong(long elapsedMs) {
    return elapsedMs >= FULL_SCREEN_WAIT_MS;
  }

  private static void notifyIfIdle() {
    if (pending.isEmpty() && note != null) { // sorted meanwhile (or by hand)
      note.expire();
      note = null;
      shownFor = Set.of();
    }
    if (!shouldNotify(pending, shownFor, IdeEventQueue.getInstance().getIdleTime(), busy)) return;
    if (note != null) note.expire();
    shownFor = new HashSet<>(pending);
    note = new Notification("Agent Tabs", "Tab order needs a re-sort",
        "Release-branch tabs are out of order, but the windows are in full screen.", NotificationType.INFORMATION);
    note.addAction(NotificationAction.createSimpleExpiring("지금 정렬", () -> { if (!pending.isEmpty()) resort(); }));
    note.notify(null);
  }

  /**
   * Re-sort button / action / notification: sort now even if nothing changed since the last sort. In full screen the
   * window is taken out of it first, the tabs are sorted, then it goes back (the only place that touches full screen).
   */
  static void resort() {
    if (busy) return;
    if (!SystemInfo.isMac) { force = true; sortAll(); return; }
    busy = true;
    Set<ID> live = new HashSet<>();
    for (Tab t : openTabs()) if (t.window() != null) live.add(t.window());
    // AppKit thread: the selected window of every tab group that is in full screen (one toggle moves the whole group)
    List<ID> fs = new ArrayList<>();
    Foundation.executeOnMainThread(true, false, () -> {
      try {
        Set<ID> groups = new HashSet<>();
        for (ID w : live) {
          ID group = Foundation.invoke(w, "tabGroup");
          if (group == null || ID.NIL.equals(group) || !groups.add(group)) continue;
          ID sel = Foundation.invoke(group, "selectedWindow");
          if (live.contains(sel) && fullScreen(Foundation.invoke(sel, "styleMask").longValue())) fs.add(sel);
        }
      } catch (RuntimeException e) {
        LOG.warn("Reading full screen state failed", e);
        fs.clear();
        ApplicationManager.getApplication().invokeLater(() -> busy = false);
        return;
      }
      ApplicationManager.getApplication().invokeLater(() -> exitFullScreen(fs));
    });
  }

  /** EDT: toggle every still-open window into (`on`) or out of full screen, wait until AppKit shows them there, then `then`. */
  private static void toggle(List<ID> windows, boolean on, String what, Runnable then) {
    retainOpen(windows);
    Foundation.executeOnMainThread(true, false, () -> {
      try {
        for (ID w : windows) {
          if (fullScreen(Foundation.invoke(w, "styleMask").longValue()) != on) Foundation.invoke(w, "toggleFullScreen:", ID.NIL);
        }
      } catch (RuntimeException e) {
        LOG.warn("Full screen " + what + " failed", e);
        ApplicationManager.getApplication().invokeLater(() -> busy = false);
        return;
      }
      ApplicationManager.getApplication().invokeLater(() -> await(windows, on, what, System.currentTimeMillis(), then));
    });
  }

  /** EDT: poll until every window is in the wanted state; the animation still runs SETTLE_MS after that. */
  private static void await(List<ID> windows, boolean on, String what, long since, Runnable then) {
    if (ApplicationManager.getApplication().isDisposed()) { busy = false; return; }
    retainOpen(windows); // a window closed meanwhile is never touched again
    // on exit every tab shown in full screen leaves after the selected one, one by one: wait for all of them
    Set<ID> flagged = on ? Set.of() : flagged(openTabs());
    Foundation.executeOnMainThread(true, false, () -> {
      boolean there = true, closing = false;
      try {
        for (ID w : windows) there &= fullScreen(Foundation.invoke(w, "styleMask").longValue()) == on;
        for (ID w : flagged) closing |= closing(w, Foundation.invoke(w, "styleMask").longValue(), System.currentTimeMillis());
      } catch (RuntimeException e) {
        LOG.warn("Reading full screen state failed", e);
        ApplicationManager.getApplication().invokeLater(() -> busy = false);
        return;
      }
      boolean ok = there, leaving = closing;
      ApplicationManager.getApplication().invokeLater(() -> {
        if (ok && !on && !leaving) LOG.info("Full screen exit done at " + (System.currentTimeMillis() - since) + " ms");
        if (ok && !leaving) later(SETTLE_MS, () -> {
          try { then.run(); } catch (RuntimeException ex) { LOG.warn("Full screen follow-up failed", ex); busy = false; }
        });
        else if (gaveUp(System.currentTimeMillis() - since, ok)) {
          LOG.info("Full screen " + what + " did not complete in " + (System.currentTimeMillis() - since) + " ms ("
              + (ok ? "IntelliJ still shows full screen in " + names(openTabs().stream().filter(t -> ideFullScreen(t.frame())).toList())
                    : "the window did not change") + "): nothing more is done");
          busy = false;
        } else later(POLL_MS, () -> await(windows, on, what, since, then));
      });
    });
  }

  private static void retainOpen(List<ID> windows) {
    Set<ID> live = new HashSet<>();
    for (Tab t : openTabs()) if (t.window() != null) live.add(t.window());
    windows.retainAll(live);
  }

  private static void later(long ms, Runnable r) {
    Timer t = new Timer((int) ms, e -> r.run());
    t.setRepeats(false);
    t.start();
  }

  private static void exitFullScreen(List<ID> fs) {
    toggle(fs, false, "exit", () -> finish(fs));
  }

  /** The animation is over: sort, and once the moves have finished put the windows back into full screen. */
  private static void finish(List<ID> fs) {
    force = true;
    sortAll(() -> ApplicationManager.getApplication().invokeLater(() -> toggle(fs, true, "re-entry", () -> busy = false)));
  }

  static void sortAll() {
    sortAll(null);
  }

  /** `after` runs once every move started by this call has finished (on the AppKit thread, or at once when nothing moved). */
  private static void sortAll(Runnable after) {
    AtomicInteger open = new AtomicInteger(1);
    Runnable done = () -> { if (open.decrementAndGet() == 0 && after != null) after.run(); };
    try {
      sortAll(done, open);
    } finally {
      done.run();
    }
  }

  private static void sortAll(Runnable done, AtomicInteger open) {
    if (!SystemInfo.isMac || redrawBroken || !AdvancedSettings.getBoolean("branch.tab.sort")) return;
    List<Tab> all = openTabs();
    if (!settled(new HashSet<>(all.stream().map(Tab::window).toList()))) return;
    boolean now = force;
    force = false;
    Set<String> keys = new HashSet<>();
    Pattern release = releasePattern();
    if (release == null) return;
    Set<Tab> seen = new HashSet<>();
    for (Tab t : all) {
      if (seen.contains(t)) continue;
      List<Tab> current = group(t, all);
      seen.addAll(current);
      if (current.size() < 2) continue;
      // A project whose branch is not read yet would be taken as active and moved twice
      if (!current.stream().allMatch(o -> BranchTitleInfoProvider.ready(o.project()))) continue;
      // Active (non-release) first by branch, then release by name; or kept in opening/dragged order
      java.util.function.Function<Tab, String> name = o -> sortKey(o.project(), release);
      java.util.function.Predicate<Tab> rel = o -> isRelease(o.project(), release);
      java.util.function.ToIntFunction<Tab> busy = o -> rank(o, now);
      String key = groupKey(current, name, rel, busy);
      keys.add(key);
      if (!now && settled.contains(key)) continue;
      List<Tab> desired = order(current, name, rel, busy, AdvancedSettings.getBoolean("branch.tab.sort.by.name"),
          AdvancedSettings.getBoolean("branch.tab.release.by.name"));
      if (desired.equals(current)) {
        pending.remove(key);
      } else {
        LOG.debug("reorder " + names(current) + " -> " + names(desired));
        open.incrementAndGet();
        reorder(t.window(), desired, key, flagged(desired), why(current, desired, busy),
            desired.get(0).project(), done);
      }
    }
    pending.retainAll(keys);
    settled = keys;
  }

  /** Non-release tabs first (by name, case-insensitive, or kept in the given order), then release ones in the given order. */
  static <T> List<T> order(List<T> tabs, java.util.function.Function<T, String> name, java.util.function.Predicate<T> release, boolean byName) {
    return order(tabs, name, release, o -> 2, byName, false);
  }

  /** As above; release tabs are ranked by `rank` (lower first: waiting, working, idle), equal ranks in the given order. */
  static <T> List<T> order(List<T> tabs, java.util.function.Function<T, String> name, java.util.function.Predicate<T> release,
                           java.util.function.ToIntFunction<T> rank, boolean byName) {
    return order(tabs, name, release, rank, byName, false);
  }

  /** As above; `releaseByName` also sorts the release tabs by name before ranking (equal ranks then by name). */
  static <T> List<T> order(List<T> tabs, java.util.function.Function<T, String> name, java.util.function.Predicate<T> release,
                           java.util.function.ToIntFunction<T> rank, boolean byName, boolean releaseByName) {
    List<T> active = new ArrayList<>(), idle = new ArrayList<>();
    for (T o : tabs) (release.test(o) ? idle : active).add(o);
    if (byName && releaseByName) idle.sort(Comparator.comparing(name, ProjectTabs::natural));
    idle.sort(Comparator.comparingInt(rank));
    if (byName) {
      active.sort(Comparator.comparing(name, ProjectTabs::natural));
    }
    List<T> out = new ArrayList<>(active);
    out.addAll(idle);
    return out;
  }

  /** Case-insensitive, digit runs by value: "#9" before "#10", "BACKLOG-999" before "BACKLOG-1049". */
  static int natural(String a, String b) {
    int i = 0, j = 0;
    while (i < a.length() && j < b.length()) {
      if (Character.isDigit(a.charAt(i)) && Character.isDigit(b.charAt(j))) {
        int si = i, sj = j;
        while (i < a.length() && Character.isDigit(a.charAt(i))) i++;
        while (j < b.length() && Character.isDigit(b.charAt(j))) j++;
        String x = a.substring(si, i).replaceFirst("^0+(?=.)", ""), y = b.substring(sj, j).replaceFirst("^0+(?=.)", "");
        int d = x.length() != y.length() ? Integer.compare(x.length(), y.length()) : x.compareTo(y);
        if (d != 0) return d;
      } else {
        int d = Character.compare(Character.toLowerCase(a.charAt(i)), Character.toLowerCase(b.charAt(j)));
        if (d != 0) return d;
        i++;
        j++;
      }
    }
    return Integer.compare(a.length() - i, b.length() - j);
  }

  /** Same set of tabs and release states → same key, whatever their order: a hand-dragged order is kept until it changes. */
  static <T> String groupKey(List<T> tabs, java.util.function.Function<T, String> name, java.util.function.Predicate<T> release) {
    return groupKey(tabs, name, release, o -> 2);
  }

  /** A release tab changing rank (starting work, waiting, being looked at) changes the key, so the group is sorted again. */
  static <T> String groupKey(List<T> tabs, java.util.function.Function<T, String> name, java.util.function.Predicate<T> release,
                             java.util.function.ToIntFunction<T> rank) {
    return String.join(",", tabs.stream().filter(release.negate()).map(name).sorted().toList())
        + "|" + String.join(",", tabs.stream().filter(release).map(o -> (rank.applyAsInt(o) < 2 ? rank.applyAsInt(o) : "") + name.apply(o)).sorted().toList());
  }

  private static final Map<Project, Integer> shownRank = java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());

  /**
   * Release-tab rank (see BranchTitleInfoProvider.attention). The tab you are in keeps the rank it had when you
   * arrived, so it does not jump under you while you work in it; it moves once you leave (or Re-sort is pressed).
   */
  static int rank(Tab t, boolean refresh) {
    if (!AdvancedSettings.getBoolean("branch.tab.release.attention")) return 2;
    int r = BranchTitleInfoProvider.attention(t.project());
    if (!refresh && t.frame().isActive()) return shownRank.getOrDefault(t.project(), r);
    shownRank.put(t.project(), r);
    return r;
  }

  private static String sortKey(Project p, Pattern release) {
    String branch = BranchTitleInfoProvider.cachedBranch(p);
    return sortKey(p.getName(), branch, isRelease(branch, release));
  }

  /** Active tabs sort by branch, then project name; release tabs (all on similar branches) by project name. */
  static String sortKey(String name, String branch, boolean release) {
    // NUL sorts before any character, so branch "a" comes before "a-b"
    return release ? name : branch + "\u0000" + name;
  }

  /** Why the order changes, for the status bar: the first tab that moves and what put it there. */
  private static String why(List<Tab> current, List<Tab> desired, java.util.function.ToIntFunction<Tab> rank) {
    for (int i = 0; i < desired.size(); i++) {
      Tab t = desired.get(i);
      if (t.equals(current.get(i))) continue;
      int r = rank.applyAsInt(t);
      String reason = r == 0 ? "waits for input ❓" : r == 1 && isRelease(t.project(), releasePattern()) ? "is working ⏳ or unseen ●" : "tab order updated";
      return "Agent Tabs: " + t.project().getName() + " moved to position " + (i + 1) + " — " + reason;
    }
    return "Agent Tabs: tab order updated";
  }

  private static List<String> names(List<Tab> tabs) {
    List<String> out = new ArrayList<>();
    for (Tab t : tabs) out.add(t.project().getName());
    return out;
  }

  private static boolean isRelease(Project p, Pattern release) {
    return isRelease(BranchTitleInfoProvider.cachedBranch(p), release);
  }

  /** A known branch matching the release regex; never with no regex (blank or invalid). */
  static boolean isRelease(String branch, Pattern release) {
    return release != null && !branch.isEmpty() && release.matcher(branch).find();
  }

  static Pattern releasePattern() {
    return releasePattern(AdvancedSettings.getString("branch.tab.release.regex"));
  }

  /** null when blank or invalid. */
  static Pattern releasePattern(String re) {
    if (re.isBlank()) return null;
    try {
      return Pattern.compile(re);
    } catch (PatternSyntaxException e) {
      return null;
    }
  }

  /**
   * Index of the tab on screen. The action's project lags right after a switch (the data context still points at the
   * previous frame), so prefer the active frame, then the tab group's selected window.
   */
  static int current(List<Tab> tabs, Project fallback) {
    for (int i = 0; i < tabs.size(); i++) if (tabs.get(i).frame().isActive()) return i;
    if (SystemInfo.isMac && !tabs.isEmpty() && tabs.get(0).window() != null) {
      ID group = Foundation.invoke(tabs.get(0).window(), "tabGroup");
      if (group != null && !ID.NIL.equals(group)) {
        ID sel = Foundation.invoke(group, "selectedWindow");
        for (int i = 0; i < tabs.size(); i++) if (sel.equals(tabs.get(i).window())) return i;
      }
    }
    for (int i = 0; i < tabs.size(); i++) if (tabs.get(i).project() == fallback) return i;
    return -1;
  }

  /** A key bound (in the active keymap, so rebinding works) to one of our actions runs it and is consumed. */
  private static boolean shortcut(AWTEvent ev) {
    if (!(ev instanceof KeyEvent k) || k.getID() != KeyEvent.KEY_PRESSED || k.isConsumed()) return false;
    if ((k.getModifiersEx() & (InputEvent.CTRL_DOWN_MASK | InputEvent.META_DOWN_MASK | InputEvent.ALT_DOWN_MASK)) == 0) return false;
    if (!AdvancedSettings.getBoolean("branch.tab.shortcuts")) return false;
    // a modal dialog (Settings, Commit…) has the keys: switching the project behind it would be a surprise
    if (com.intellij.openapi.application.ModalityState.current() != com.intellij.openapi.application.ModalityState.nonModal()) return false;
    if (!SystemInfo.isMac) return keymap(k);
    if (terminal(k)) return true;
    if (ProjectManager.getInstance().getOpenProjects().length < 2) return false; // one window: Cmd+[ stays Back, Cmd+1 Project
    if (digit(k)) return true;
    if (attention(k)) return true;
    for (String id : KeymapManager.getInstance().getActiveKeymap().getActionIds(KeyStroke.getKeyStrokeForEvent(k))) {
      if (!id.startsWith("BranchTab.")) continue;
      AnAction a = ActionManager.getInstance().getAction(id);
      if (a == null) continue;
      // a disabled action (nothing unseen, nothing to re-sort) leaves the key to the IDE and the terminal
      if (ActionManager.getInstance().tryToExecute(a, k, k.getComponent(), "BranchTabKeys", true).isRejected()) continue;
      k.consume();
      return true;
    }
    return false;
  }

  /**
   * Windows/Linux: every key comes from the active keymap (Ctrl+Alt+… by default, rebindable). A disabled action (no such
   * window, a single window) leaves the key to the IDE and the terminal; so does a Ctrl+Alt key that types a character
   * (AltGr on Windows).
   */
  private static boolean keymap(KeyEvent k) {
    if (Shortcuts.typesChar(k.getModifiersEx(), k.getKeyChar(), k.getKeyCode())) return false;
    String[] ids = KeymapManager.getInstance().getActiveKeymap().getActionIds(KeyStroke.getKeyStrokeForEvent(k));
    // A key the keymap also gives to another action (a user binding, a plugin) stays with the IDE
    if (!Shortcuts.ours(java.util.List.of(ids))) return false;
    for (String id : ids) {
      if (!id.startsWith("BranchTab.")) continue;
      AnAction a = ActionManager.getInstance().getAction(id);
      if (a == null) continue;
      if (ActionManager.getInstance().tryToExecute(a, k, k.getComponent(), "BranchTabKeys", true).isRejected()) continue;
      k.consume();
      return true;
    }
    return false;
  }

  /**
   * Cmd+1..8 = n-th tab, Cmd+9 = last, Cmd+0 = tab manager, Cmd+[ / ] = previous / next, taken before the tool window keys (Cmd+1 = Project) and the terminal. With one
   * project window, or no such tab, the key is left alone so the tool window shortcut still works.
   */
  private static boolean digit(KeyEvent k) {
    int code = k.getKeyCode();
    boolean bracket = code == KeyEvent.VK_OPEN_BRACKET || code == KeyEvent.VK_CLOSE_BRACKET;
    if ((code < KeyEvent.VK_0 || code > KeyEvent.VK_9) && !bracket) return false;
    int mods = k.getModifiersEx() & (InputEvent.CTRL_DOWN_MASK | InputEvent.META_DOWN_MASK | InputEvent.ALT_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK);
    if (mods != InputEvent.META_DOWN_MASK) return false;
    Project[] open = ProjectManager.getInstance().getOpenProjects();
    if (open.length < 2) return false;
    Project p = open[0];
    for (Project o : open) {
      JFrame f = WindowManager.getInstance().getFrame(o);
      if (f != null && f.isActive()) p = o;
    }
    if (code == KeyEvent.VK_0) { // Cmd+0 = tab manager (instead of the Commit tool window)
      k.consume();
      ProjectLoad.Show.toggle(p);
      return true;
    }
    List<Tab> tabs = tabs(p);
    if (tabs.size() < 2) return false;
    int cur = current(tabs, p);
    int i = Shortcuts.index(code, cur, tabs.size());
    if (i < 0) return false;
    k.consume();
    if (i != cur) focus(tabs.get(i).project());
    return true;
  }

  /**
   * Cmd+' = the tab that has waited longest for input (❓), else the one with the oldest unseen finish (●). The tab on
   * screen is skipped; with no such tab the key is left alone.
   */
  private static boolean attention(KeyEvent k) {
    if (k.getKeyCode() != KeyEvent.VK_QUOTE) return false;
    int mods = k.getModifiersEx() & (InputEvent.CTRL_DOWN_MASK | InputEvent.META_DOWN_MASK | InputEvent.ALT_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK);
    if (mods != InputEvent.META_DOWN_MASK) return false;
    Project target = next(ProjectManager.getInstance().getOpenProjects(), activeProject());
    if (target == null) return false;
    k.consume();
    focus(target);
    return true;
  }

  static Project next(Project[] open, Project current) {
    Project best = null;
    long bestT = Long.MAX_VALUE;
    for (Project o : open) {
      long t = skip(o, current) ? 0 : BranchTitleInfoProvider.waitingSince(o);
      if (t > 0 && t < bestT) { best = o; bestT = t; }
    }
    if (best != null) return best;
    for (Project o : open) {
      long t = skip(o, current) ? 0 : BranchTitleInfoProvider.unseenSince(o);
      if (t > 0 && t < bestT) { best = o; bestT = t; }
    }
    return best;
  }

  // The tab on screen and the IDE's own welcome project are never the next one
  private static boolean skip(Project o, Project current) {
    return o == current || o.isDisposed() || BranchTitleInfoProvider.home(o);
  }

  /**
   * Cmd+T shows the terminal (instead of Update Project). With the terminal already focused the key is left alone, so
   * it stays the terminal's own New Tab; Shift+Esc hides it.
   */
  private static boolean terminal(KeyEvent k) {
    if (k.getKeyCode() != KeyEvent.VK_T) return false;
    int mods = k.getModifiersEx() & (InputEvent.CTRL_DOWN_MASK | InputEvent.META_DOWN_MASK | InputEvent.ALT_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK);
    if (mods != InputEvent.META_DOWN_MASK) return false;
    ToolWindow tw = terminalWindow(activeProject());
    if (tw == null || tw.isActive()) return false;
    k.consume();
    tw.activate(null);
    return true;
  }

  static ToolWindow terminalWindow(Project p) {
    return p == null || p.isDisposed() ? null : ToolWindowManager.getInstance(p).getToolWindow("Terminal");
  }

  /** Shows the terminal, or hides it when it already has focus. */
  static void toggleTerminal(Project p) {
    ToolWindow tw = terminalWindow(p);
    if (tw == null) return;
    if (tw.isActive()) tw.hide(null);
    else tw.activate(null);
  }

  static Project activeProject() {
    for (Project o : ProjectManager.getInstance().getOpenProjects()) {
      JFrame f = WindowManager.getInstance().getFrame(o);
      if (f != null && f.isActive()) return o;
    }
    return null;
  }

  /** Brings the project's window (its tab, when merged) to the front. */
  static void focus(Project p) {
    JFrame f = WindowManager.getInstance().getFrame(p);
    if (f == null) return;
    // Windows/Linux: a separate window. Always user initiated (key, panel, notification click), so the IDE's helper may
    // take focus even when the IDE is in the background
    if (!SystemInfo.isMac) com.intellij.ide.impl.ProjectUtil.focusProjectWindow(p, true);
    if ((f.getExtendedState() & JFrame.ICONIFIED) != 0) f.setExtendedState(f.getExtendedState() & ~JFrame.ICONIFIED);
    f.toFront();
    // Put keyboard focus back where it was in that window, so the next shortcut goes there and not to the old tab
    IdeFocusManager fm = IdeFocusManager.getInstance(p);
    Component c = fm.getLastFocusedFor(f);
    fm.requestFocus(c != null ? c : f.getRootPane(), true);
  }

  // addTabbedWindow:ordered: moves a window that is already in the group; the selected tab is restored after
  private static void reorder(ID anyWindow, List<Tab> desired, String key, Set<ID> flagged, String why, Project owner, Runnable done) {
    List<ID> ids = new ArrayList<>();
    for (Tab t : desired) ids.add(t.window());
    Foundation.executeOnMainThread(true, false, () -> { try {
      ID group = Foundation.invoke(anyWindow, "tabGroup");
      if (group == null || ID.NIL.equals(group)) return;
      // moving a tab while the user drags one aborts AppKit in NSTabBar insertTabBarViewItem:atIndex:
      if (mouseDown()) {
        LOG.debug("reorder skipped: a mouse button is down");
        ApplicationManager.getApplication().invokeLater(() -> force = true);
        return;
      }
      ID selected = Foundation.invoke(group, "selectedWindow");
      ID windows = Foundation.invoke(group, "windows");
      int n = Foundation.invoke(windows, "count").intValue();
      Set<ID> live = new HashSet<>();
      boolean fs = false, closing = false;
      for (int i = 0; i < n; i++) {
        ID w = Foundation.invoke(windows, "objectAtIndex:", (long) i);
        live.add(w);
        // background tabs are ordered out (isVisible is NO), so only the selected one must be on screen
        boolean shown = !w.equals(selected) || Foundation.invoke(w, "isVisible").intValue() != 0;
        long mask = Foundation.invoke(w, "styleMask").longValue();
        fs |= fullScreen(mask);
        if (!canMove(mask, shown)) {
          LOG.debug("reorder skipped: full screen or not shown yet");
          boolean full = fs || fullScreen(mask); // only full screen is worth telling the user about
          ApplicationManager.getApplication().invokeLater(() -> { force = true; if (full) pending.add(key); }); // sort again once it can, not only on the next tab change
          return;
        }
        closing |= flagged.contains(w) && closing(w, mask, System.currentTimeMillis());
      }
      if (closing) {
        LOG.debug("reorder skipped: full screen is still closing");
        ApplicationManager.getApplication().invokeLater(() -> force = true);
        return;
      }
      // a window read on the EDT left the group meanwhile: its ID could be a closed window
      if (!live.containsAll(ids)) {
        LOG.debug("reorder skipped: the tab group changed");
        return;
      }
      for (int i = 0; i < ids.size(); i++) {
        ID arr = Foundation.invoke(group, "windows");
        if (Foundation.invoke(arr, "count").intValue() != ids.size()) return; // a tab opened or closed meanwhile
        if (Foundation.invoke(arr, "objectAtIndex:", (long) i).equals(ids.get(i))) continue;
        if (i == 0) Foundation.invoke(Foundation.invoke(arr, "objectAtIndex:", 0L), "addTabbedWindow:ordered:", ids.get(0), NS_WINDOW_BELOW);
        else Foundation.invoke(ids.get(i - 1), "addTabbedWindow:ordered:", ids.get(i), NS_WINDOW_ABOVE);
      }
      if (reselect(selected, Foundation.invoke(group, "selectedWindow"), ID.NIL)) Foundation.invoke(group, "setSelectedWindow:", selected);
      ApplicationManager.getApplication().invokeLater(() -> {
        pending.remove(key);
        redrawTabBars();
        if (!owner.isDisposed()) StatusBar.Info.set(why, owner);
      });
    } finally { done.run(); } });
  }

  /**
   * IntelliJ draws its own tab bar from the native order only when tabs are added, removed, dragged or merged, so a
   * programmatic move leaves it stale. There is no API for a redraw: call the handler's merge refresh reflectively.
   * If that fails, stop sorting: a stale bar would make ⌘1…⌘9 jump to tabs other than the ones shown.
   */
  private static void redrawTabBars() {
    try {
      Method m = Class.forName("com.intellij.ui.mac.MacWinTabsHandlerV2").getDeclaredMethod("updateTabBarsAfterMerge");
      m.setAccessible(true);
      m.invoke(null);
    } catch (java.lang.reflect.InvocationTargetException e) {
      LOG.warn("Window tab bar redraw failed once", e.getCause()); // the method is there: a passing failure, keep sorting
    } catch (ReflectiveOperationException | RuntimeException e) {
      redrawBroken = true;
      LOG.warn("Cannot redraw the window tab bar; tab sorting is turned off for this session", e);
    }
  }
}
