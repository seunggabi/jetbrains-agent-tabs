package seunggabi;

import com.intellij.ide.impl.ProjectUtil;
import com.intellij.ide.util.PropertiesComponent;
import com.intellij.notification.Notification;
import com.intellij.notification.NotificationAction;
import com.intellij.notification.NotificationType;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.fileEditor.ex.FileEditorManagerEx;
import com.intellij.openapi.fileEditor.impl.EditorWindow;
import com.intellij.openapi.options.advanced.AdvancedSettings;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.project.ProjectManager;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.wm.WindowManager;

import javax.swing.JFrame;
import javax.swing.Timer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Less memory for idle tabs. Hibernate closes a project window that has been idle (its tmux Claude session keeps
 * running, closing the terminal only detaches) and remembers its folder; the Project Tabs window lists it with 💤 and
 * wakes it. Auto close closes the editors of tabs left alone for a while.
 */
final class Hibernate {
  private static final String KEY = "branch.tab.hibernated";
  private static final Map<String, String> lastStatus = new java.util.concurrent.ConcurrentHashMap<>(); // EDT watcher and background project opening
  private static Timer timer;

  private Hibernate() {}

  /** App-wide: notices when a hibernated project's agent starts waiting for input. */
  static synchronized void start() {
    if (timer != null) return;
    timer = new Timer(3000, e -> watch());
    timer.start();
    Disposer.register(ApplicationManager.getApplication(), (Disposable) () -> timer.stop());
  }

  static synchronized List<String> hibernated() {
    String v = PropertiesComponent.getInstance().getValue(KEY, "");
    List<String> out = new ArrayList<>();
    for (String s : v.split("\\|")) if (!s.isBlank()) out.add(s);
    return out;
  }

  private static synchronized void save(List<String> paths) {
    PropertiesComponent.getInstance().setValue(KEY, String.join("|", new LinkedHashSet<>(paths)), "");
  }

  private static synchronized void add(String path) {
    if (path.contains("|")) return; // the list separator
    List<String> l = hibernated();
    l.add(path);
    save(l);
  }

  static synchronized void remove(String path) {
    List<String> l = hibernated();
    if (l.remove(path)) save(l);
    lastStatus.remove(path);
  }

  /** A project opened in any way: it is no longer asleep. */
  static void opened(Project p) {
    if (p.getBasePath() != null) remove(p.getBasePath());
  }

  static String name(String path) {
    Path f = Path.of(path).getFileName();
    return f == null ? path : f.toString();
  }

  private static void watch() {
    for (String path : hibernated()) {
      String st = ClaudeSessions.dashboardStatus(path);
      String prev = lastStatus.put(path, st == null ? "" : st);
      if ("❓".equals(st) && !"❓".equals(prev)) {
        Notification n = new Notification("Agent Tabs", name(path) + " is waiting for your input",
            "💤 hibernated · " + BranchTitleInfoProvider.cachedBranch(path), NotificationType.INFORMATION);
        n.addAction(NotificationAction.createSimpleExpiring("Open", () -> wake(path)));
        n.notify(null);
      }
    }
  }

  /** Opens a hibernated project folder again (new window; macOS merges it into the tab group when tabbing is on). */
  static void wake(String path) {
    ApplicationManager.getApplication().invokeLater(() -> {
      remove(path);
      if (!Files.isDirectory(Path.of(path))) {
        Messages.showInfoMessage("The folder is gone: " + path, "Wake");
        return;
      }
      Project p = ProjectUtil.openOrImport(Path.of(path), null, true);
      if (p != null) mergeWindowsLater(p);
    });
  }

  /** Window → Merge All Windows, so a woken project joins the tab group even when macOS opened it as its own window. */
  private static void mergeWindowsLater(Project p) {
    // the new NSWindow is ordered in after the open returns; merging before that leaves it out
    Timer t = new Timer(1000, e -> {
      JFrame f = p.isDisposed() ? null : WindowManager.getInstance().getFrame(p);
      AnAction a = ActionManager.getInstance().getAction("MergeAllWindowsAction"); // macOS only; disabled when nothing to merge
      if (f != null && a != null) ActionManager.getInstance().tryToExecute(a, null, f.getRootPane(), "AgentTabs.Wake", true);
    });
    t.setRepeats(false);
    t.start();
  }

  static boolean unsaved(Project p) {
    FileDocumentManager fdm = FileDocumentManager.getInstance();
    for (VirtualFile f : FileEditorManager.getInstance(p).getOpenFiles()) if (fdm.isFileModified(f)) return true;
    String base = p.getBasePath();
    if (base == null) return false;
    for (Document d : fdm.getUnsavedDocuments()) {
      VirtualFile f = fdm.getFile(d);
      if (f != null && f.getPath().startsWith(base + "/")) return true;
    }
    return false;
  }

  private static boolean active(Project p) {
    JFrame f = WindowManager.getInstance().getFrame(p);
    return f != null && f.isActive();
  }

  /** Closes queued but not run yet (EDT only): two idle projects on the same tick must not both close the last windows. */
  private static int closing;

  private static int open() {
    int n = 0;
    for (Project o : ProjectManager.getInstance().getOpenProjects()) if (!o.isDisposed()) n++;
    return n;
  }

  /** Closes the window and remembers the folder. Returns false (and does nothing) with unsaved changes. */
  static boolean hibernate(Project p) {
    if (p.isDisposed() || p.getBasePath() == null || BranchTitleInfoProvider.home(p) || unsaved(p)) return false;
    String path = p.getBasePath();
    BranchTitleInfoProvider.rememberBranch(path, BranchTitleInfoProvider.cachedBranch(p));
    closing++;
    ApplicationManager.getApplication().invokeLater(() -> {
      closing--;
      if (!p.isDisposed() && ProjectManager.getInstance().closeAndDispose(p)) add(path);
    });
    return true;
  }

  /** Idle long enough, agent idle (✓), nothing unsaved, not the window in use, not the last window. */
  static boolean qualifies(Project p, boolean frameActive, long idleSince) {
    if (p.isDisposed() || frameActive || open() - closing < 2 || BranchTitleInfoProvider.home(p)) return false;
    long minutes = Math.max(1, AdvancedSettings.getInt("branch.tab.hibernate.minutes"));
    if (System.currentTimeMillis() - idleSince < minutes * 60_000L) return false;
    if (!"✓".equals(BranchTitleInfoProvider.status(p))) return false;
    if (AdvancedSettings.getBoolean("branch.tab.hibernate.release")) {
      if (!ProjectTabs.isRelease(BranchTitleInfoProvider.cachedBranch(p), ProjectTabs.releasePattern())) return false;
    }
    return !unsaved(p);
  }

  /** Once a minute per project (from its title poller, EDT). */
  static void minute(Project p, boolean frameActive, long idleSince) {
    BaseSync.minute(p);
    if (AdvancedSettings.getBoolean("branch.tab.autoclose")) autoClose(p, frameActive, idleSince);
    if (AdvancedSettings.getBoolean("branch.tab.autoclose.terminals") && leftAlone(p, frameActive, idleSince)) {
      try {
        Terminals.closeIdle(p, n -> {});
      } catch (NoClassDefFoundError e) {
        // no terminal plugin: no terminals to close
      }
    }
    if (AdvancedSettings.getBoolean("branch.tab.hibernate") && qualifies(p, frameActive, idleSince)) hibernate(p);
  }

  /**
   * Closes editors of a tab left alone for branch.tab.autoclose.minutes, like Close Editors in Project Tabs, but keeps
   * files with unsaved changes and pinned tabs. Terminals and agents are untouched.
   */
  static void autoClose(Project p, boolean frameActive, long idleSince) {
    if (!leftAlone(p, frameActive, idleSince)) return;
    FileEditorManager fem = FileEditorManager.getInstance(p);
    VirtualFile[] files = fem.getOpenFiles();
    if (files.length == 0) return;
    FileDocumentManager fdm = FileDocumentManager.getInstance();
    Set<VirtualFile> pinned = pinned(p);
    for (VirtualFile f : files) if (!fdm.isFileModified(f) && !pinned.contains(f)) fem.closeFile(f);
  }

  /** Not the active window and not active for branch.tab.autoclose.minutes (editors and terminals share it). */
  private static boolean leftAlone(Project p, boolean frameActive, long idleSince) {
    long minutes = Math.max(1, AdvancedSettings.getInt("branch.tab.autoclose.minutes"));
    return !p.isDisposed() && !frameActive && System.currentTimeMillis() - idleSince >= minutes * 60_000L;
  }

  private static Set<VirtualFile> pinned(Project p) {
    Set<VirtualFile> out = new java.util.HashSet<>();
    try {
      for (EditorWindow w : FileEditorManagerEx.getInstanceEx(p).getWindows()) {
        for (VirtualFile f : w.getFileList()) if (w.isFilePinned(f)) out.add(f);
      }
    } catch (RuntimeException | LinkageError e) {
      // no pin information: treat nothing as pinned
    }
    return out;
  }

  /** Runs the idle check now on every open project, ignoring the on/off setting. Returns the names hibernated. */
  static List<String> hibernateIdleNow() {
    List<String> done = new ArrayList<>();
    for (Project p : ProjectManager.getInstance().getOpenProjects()) {
      if (open() - done.size() < 2) break;
      if (qualifies(p, active(p), BranchTitleInfoProvider.idleSince(p)) && hibernate(p)) done.add(p.getName());
    }
    return done;
  }

  public static final class HibernateIdle extends DumbAwareAction {
    @Override public ActionUpdateThread getActionUpdateThread() {
      return ActionUpdateThread.BGT;
    }

    @Override public void actionPerformed(AnActionEvent e) {
      List<String> done = hibernateIdleNow();
      new Notification("Agent Tabs", done.isEmpty() ? "No project is idle enough to hibernate" : "Hibernated " + String.join(", ", done),
          "Idle " + AdvancedSettings.getInt("branch.tab.hibernate.minutes") + "+ min, ✓, nothing unsaved"
              + (AdvancedSettings.getBoolean("branch.tab.hibernate.release") ? ", release branch" : ""),
          NotificationType.INFORMATION).notify(e.getProject());
    }
  }

  public static final class Wake extends DumbAwareAction {
    @Override public ActionUpdateThread getActionUpdateThread() {
      return ActionUpdateThread.BGT;
    }

    @Override public void update(AnActionEvent e) {
      e.getPresentation().setEnabled(!hibernated().isEmpty());
    }

    @Override public void actionPerformed(AnActionEvent e) {
      for (String path : hibernated()) wake(path);
    }
  }
}
