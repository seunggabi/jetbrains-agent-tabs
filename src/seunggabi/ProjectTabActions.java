package seunggabi;

import com.intellij.openapi.actionSystem.ActionPromoter;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.DataContext;
import com.intellij.openapi.options.advanced.AdvancedSettings;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.Project;

import java.util.ArrayList;
import java.util.List;

/**
 * Browser-style tab switching: Cmd+1..8 = n-th tab, Cmd+9 = last (see ProjectTabs.digit), Cmd+] / [ = next / previous.
 * Windows/Linux: the same in window order, Ctrl+Alt+… from the keymap (ProjectTabs.keymap).
 */
public abstract class ProjectTabActions extends DumbAwareAction {
  /** Index to switch to, or -1. */
  abstract int target(int current, int size);

  @Override public ActionUpdateThread getActionUpdateThread() {
    return ActionUpdateThread.EDT;
  }

  // Disabled with a single project or no such tab, so Cmd+1.. falls back to the tool window shortcuts
  @Override public void update(AnActionEvent e) {
    Project p = e.getProject();
    List<ProjectTabs.Tab> tabs = p == null || !AdvancedSettings.getBoolean("branch.tab.shortcuts") ? List.of() : ProjectTabs.tabs(p);
    int i = tabs.size() > 1 ? target(ProjectTabs.current(tabs, p), tabs.size()) : -1;
    e.getPresentation().setEnabled(i >= 0 && i < tabs.size());
  }

  @Override public void actionPerformed(AnActionEvent e) {
    Project p = e.getProject();
    if (p == null) return;
    List<ProjectTabs.Tab> tabs = ProjectTabs.tabs(p);
    if (tabs.size() < 2) return; // the windows changed since update(): Next/Previous would divide by zero
    int cur = ProjectTabs.current(tabs, p);
    int i = target(cur, tabs.size());
    if (i >= 0 && i < tabs.size() && i != cur) ProjectTabs.focus(tabs.get(i).project());
  }

  abstract static class Nth extends ProjectTabActions {
    private final int n;
    Nth(int n) { this.n = n; }
    @Override int target(int current, int size) { return n - 1; }
  }

  public static final class Tab1 extends Nth { public Tab1() { super(1); } }
  public static final class Tab2 extends Nth { public Tab2() { super(2); } }
  public static final class Tab3 extends Nth { public Tab3() { super(3); } }
  public static final class Tab4 extends Nth { public Tab4() { super(4); } }
  public static final class Tab5 extends Nth { public Tab5() { super(5); } }
  public static final class Tab6 extends Nth { public Tab6() { super(6); } }
  public static final class Tab7 extends Nth { public Tab7() { super(7); } }
  public static final class Tab8 extends Nth { public Tab8() { super(8); } }

  public static final class Last extends ProjectTabActions {
    @Override int target(int current, int size) { return size - 1; }
  }

  public static final class Next extends ProjectTabActions {
    @Override int target(int current, int size) { return (current + 1) % size; }
  }

  public static final class Previous extends ProjectTabActions {
    @Override int target(int current, int size) { return (current - 1 + size) % size; }
  }

  /** Next tab, after the current one, whose terminal finished (⏳→✓) while it was in the background. */
  public static final class NextFinished extends ProjectTabActions {
    @Override public void update(AnActionEvent e) {
      Project p = e.getProject();
      e.getPresentation().setEnabled(p != null && AdvancedSettings.getBoolean("branch.tab.shortcuts") && pick(p) >= 0);
    }

    @Override int target(int current, int size) {
      return -1; // pick() needs the projects, see actionPerformed
    }

    @Override public void actionPerformed(AnActionEvent e) {
      Project p = e.getProject();
      if (p == null) return;
      List<ProjectTabs.Tab> tabs = ProjectTabs.tabs(p); // one read: a tab closing between two reads shifts the index
      int i = pick(p, tabs);
      if (i >= 0) ProjectTabs.focus(tabs.get(i).project());
    }

    private static int pick(Project p) {
      return pick(p, ProjectTabs.tabs(p));
    }

    private static int pick(Project p, List<ProjectTabs.Tab> tabs) {
      int cur = Math.max(0, ProjectTabs.current(tabs, p));
      for (int k = 1; k < tabs.size(); k++) {
        int i = (cur + k) % tabs.size();
        if (BranchTitleInfoProvider.unseen(tabs.get(i).project())) return i;
      }
      return -1;
    }
  }

  /** The project waiting longest for input (❓), else the oldest unseen finish (●); Cmd+' on macOS (ProjectTabs.attention). */
  public static final class Attention extends DumbAwareAction {
    @Override public ActionUpdateThread getActionUpdateThread() {
      return ActionUpdateThread.EDT;
    }

    @Override public void update(AnActionEvent e) {
      e.getPresentation().setEnabled(AdvancedSettings.getBoolean("branch.tab.shortcuts") && target() != null);
    }

    @Override public void actionPerformed(AnActionEvent e) {
      Project p = target();
      if (p != null) ProjectTabs.focus(p);
    }

    private static Project target() {
      return ProjectTabs.next(com.intellij.openapi.project.ProjectManager.getInstance().getOpenProjects(), ProjectTabs.activeProject());
    }
  }

  /** Shows the terminal, or hides it when it already has focus. macOS Cmd+T only shows it (ProjectTabs.terminal). */
  public static final class Terminal extends DumbAwareAction {
    @Override public ActionUpdateThread getActionUpdateThread() {
      return ActionUpdateThread.EDT;
    }

    @Override public void update(AnActionEvent e) {
      e.getPresentation().setEnabled(ProjectTabs.terminalWindow(e.getProject()) != null);
    }

    @Override public void actionPerformed(AnActionEvent e) {
      ProjectTabs.toggleTerminal(e.getProject());
    }
  }

  /** Sorts now; automatic sorting only runs when tabs or release states change, so hand-dragged order is kept. */
  public static final class Resort extends DumbAwareAction {
    @Override public ActionUpdateThread getActionUpdateThread() {
      return ActionUpdateThread.EDT;
    }

    @Override public void actionPerformed(AnActionEvent e) {
      ProjectTabs.resort();
    }
  }

  /** Cmd+1..9 are also tool window shortcuts: try these first; a disabled one lets the tool window action run. */
  public static final class Promoter implements ActionPromoter {
    @Override public List<AnAction> promote(List<? extends AnAction> actions, DataContext context) {
      List<AnAction> out = new ArrayList<>();
      for (AnAction a : actions) if (a instanceof ProjectTabActions) out.add(a);
      for (AnAction a : actions) if (!(a instanceof ProjectTabActions)) out.add(a);
      return out;
    }
  }
}
