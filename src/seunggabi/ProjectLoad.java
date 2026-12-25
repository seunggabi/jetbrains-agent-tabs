package seunggabi;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.options.advanced.AdvancedSettings;
import com.intellij.openapi.project.DumbAware;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.DumbService;
import com.intellij.ide.util.PropertiesComponent;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.wm.ToolWindowAnchor;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.util.text.StringUtil;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.wm.ToolWindow;
import com.intellij.openapi.wm.ToolWindowFactory;
import com.intellij.openapi.wm.ToolWindowManager;
import com.intellij.ui.content.Content;
import com.intellij.ui.content.ContentFactory;

import javax.swing.AbstractAction;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.Timer;
import javax.swing.table.AbstractTableModel;
import com.intellij.util.ui.WrapLayout;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Tab manager (bottom tool window "Project Tabs", Cmd+0). All projects share one JVM heap, so there is no
 * per-project byte count: open editors and terminals are what a project adds, and closing its editors frees the most
 * without touching terminals. Claude Code model and context come from its transcripts; /compact goes through tmux.
 */
final class ProjectLoad {
  static final String TOOL_WINDOW = "Project Tabs";

  record Row(Project project, String branch, String status, String pr, int editors, int terminals, long lastActive,
             boolean release, ClaudeSessions.Info claude, AgentTerminal terminal, String path, String name, boolean asleep) {
    /** Selection key that survives reloads: the project, or the folder of a hibernated one. */
    Object key() {
      return project != null ? project : path;
    }
  }

  /** What a background read found for one project. */
  record Agent(ClaudeSessions.Info claude, AgentTerminal terminal, boolean none) {
    static final Agent UNREAD = new Agent(ClaudeSessions.Info.NONE, AgentTerminal.NONE, false);

    static Agent read(String path) {
      return new Agent(ClaudeSessions.info(path), AgentTerminal.at(path), AgentTerminal.none(path));
    }
  }

  private ProjectLoad() {}

  static int editors(Project p) {
    return FileEditorManager.getInstance(p).getOpenFiles().length;
  }

  static int terminals(Project p) {
    ToolWindow tw = ToolWindowManager.getInstance(p).getToolWindow("Terminal");
    return tw == null ? 0 : tw.getContentManager().getContentCount();
  }

  /** EDT: what the IDE knows; the agents are merged in from the last background read. */
  static List<Row> rows(Project any, Map<Project, Agent> agents) {
    Pattern release = ProjectTabs.releasePattern();
    List<Row> out = new ArrayList<>();
    for (ProjectTabs.Tab t : ProjectTabs.tabs(any)) {
      Project p = t.project();
      if (p.isDisposed() || BranchTitleInfoProvider.home(p)) continue; // not the IDE's own welcome project
      String b = BranchTitleInfoProvider.cachedBranch(p);
      Agent agent = agents.getOrDefault(p, Agent.UNREAD);
      String st = label(p, agent.none());
      if (DumbService.getInstance(p).isDumb()) st += " idx";
      out.add(new Row(p, b, st, BranchTitleInfoProvider.pr(p).label(), editors(p), terminals(p), BranchTitleInfoProvider.lastActive(p),
          ProjectTabs.isRelease(b, release), agent.claude(), agent.terminal(),
          p.getBasePath(), p.getName(), false));
    }
    // Hibernated (💤): closed windows whose folder is remembered; their tmux Claude session may still run
    Set<String> openPaths = new HashSet<>();
    for (Row r : out) openPaths.add(r.path());
    for (String path : Hibernate.hibernated()) {
      if (openPaths.contains(path)) continue;
      String st = ClaudeSessions.dashboardStatus(path);
      out.add(new Row(null, BranchTitleInfoProvider.cachedBranch(path), "💤" + (st == null ? "" : " " + label(st, false, false)), "", 0, 0, 0, false,
          ClaudeSessions.Info.NONE, AgentTerminal.NONE, path, Hibernate.name(path), true));
    }
    return out;
  }

  /** EDT. The project's state now, with how long it has waited or worked: "🔴 waiting 3m". */
  static String label(Project p, boolean noAgent) {
    String st = BranchTitleInfoProvider.status(p);
    long since = "❓".equals(st) ? BranchTitleInfoProvider.waitingSince(p) : "⏳".equals(st) ? BranchTitleInfoProvider.workingSince(p) : 0;
    return label(st, BranchTitleInfoProvider.unseen(p), noAgent)
        + (since > 0 ? " " + ClaudeSessions.duration((System.currentTimeMillis() - since) / 1000) : "");
  }

  /** Panel text of a ❓ / ⏳ / ✓ status; a finish not looked at yet (● in the title) is told apart from idle. */
  static String label(String status, boolean unseen, boolean noAgent) {
    return switch (status) {
      case "❓" -> "🔴 waiting";
      case "⏳" -> "🟡 working";
      default -> unseen ? "🔵 done" : noAgent ? "⚪ no agent" : "🟢 idle";
    };
  }

  /** "🔴 1", "🟡 2": how many open tabs are in each state, states without a tab left out. */
  static List<String> counts(List<String> labels) {
    List<String> out = new ArrayList<>();
    for (String icon : List.of("🔴", "🟡", "🔵", "🟢", "⚪")) {
      long n = labels.stream().filter(l -> l.startsWith(icon)).count();
      if (n > 0) out.add(icon + " " + n);
    }
    return out;
  }

  /** `first`, then the rest of `all` in its own order. */
  static List<String> recent(List<String> first, List<String> all) {
    java.util.LinkedHashSet<String> s = new java.util.LinkedHashSet<>(first);
    s.addAll(all);
    return List.copyOf(s);
  }

  static String heap() {
    Runtime r = Runtime.getRuntime();
    long used = (r.totalMemory() - r.freeMemory()) >> 20, max = r.maxMemory() >> 20;
    return "IDE heap " + used + " / " + max + " MB, shared by all tabs";
  }

  static String ago(long t) {
    if (t == 0) return "–";
    long s = (System.currentTimeMillis() - t) / 1000;
    return s < 60 ? "now" : s < 3600 ? (s / 60) + "m" : (s / 3600) + "h";
  }

  /** Cmd+0 (with 2+ project windows, see ProjectTabs.digit; Ctrl+Alt+0 on Windows/Linux): show the tab manager, or hide it when it is already active. */
  public static final class Show extends DumbAwareAction {
    @Override public ActionUpdateThread getActionUpdateThread() {
      return ActionUpdateThread.EDT;
    }

    @Override public void update(AnActionEvent e) {
      e.getPresentation().setEnabled(e.getProject() != null);
    }

    @Override public void actionPerformed(AnActionEvent e) {
      if (e.getProject() != null) toggle(e.getProject());
    }

    static void toggle(Project p) {
      ToolWindow tw = ToolWindowManager.getInstance(p).getToolWindow(TOOL_WINDOW);
      if (tw == null) return;
      if (tw.isActive()) tw.hide(null);
      else tw.activate(null);
    }
  }

  public static final class Factory implements ToolWindowFactory, DumbAware {
    @Override public void createToolWindowContent(Project project, ToolWindow tw) {
      // Projects that met an earlier build keep the right-side placement it had; move them to the bottom once
      PropertiesComponent props = PropertiesComponent.getInstance(project);
      if (!props.getBoolean("branch.tab.panel.bottom")) {
        props.setValue("branch.tab.panel.bottom", true);
        if (tw.getAnchor() != ToolWindowAnchor.BOTTOM) tw.setAnchor(ToolWindowAnchor.BOTTOM, null);
      }
      Panel panel = new Panel(project, tw);
      Content c = ContentFactory.getInstance().createContent(panel.root, "", false);
      c.setPreferredFocusableComponent(panel.table); // Cmd+0, arrows, Enter
      tw.getContentManager().addContent(c);
      Disposer.register(c, panel);
    }
  }

  static final class Panel implements Disposable {
    private static final String[] COLUMNS = {"#", "Project", "Branch", "Status", "PR", "Claude", "In/Out", "E/T", "Seen"};
    private static final String RECENT = "agent.tabs.buttons.recent"; // one list for all projects
    final JComponent root;
    private final Project project;
    private final ToolWindow tw;
    private final JLabel heapLabel = new JLabel();
    private final JPanel states = new JPanel(new FlowLayout(FlowLayout.LEFT, 2, 0)); // one button per state
    private List<String> shownStates = List.of();
    private final Model model = new Model();
    private final JTable table = new JTable(model) {
      @Override public String getToolTipText(MouseEvent ev) { // full text of a cut-off cell
        int r = rowAtPoint(ev.getPoint()), c = columnAtPoint(ev.getPoint());
        String s = r < 0 || c < 0 ? "" : String.valueOf(getValueAt(r, c));
        return s.isEmpty() ? null : "<html>" + StringUtil.escapeXmlEntities(s) + "</html>";
      }
    };
    private final Timer timer, order;
    private List<Row> rows = List.of();
    private Map<Project, Agent> agents = Map.of(); // from the last background read; empty until then
    private String limits = "";
    private boolean reading;

    Panel(Project project, ToolWindow tw) {
      this.project = project;
      this.tw = tw;
      table.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
      table.setAutoCreateRowSorter(false);
      // A project or branch named "<html>..." must show as text
      ((JComponent) table.getDefaultRenderer(Object.class)).putClientProperty("html.disable", true);
      int[] widths = {24, 0, 0, 130, 80, 0, 0, 44, 40};
      for (int i = 0; i < widths.length; i++) if (widths[i] > 0) table.getColumnModel().getColumn(i).setMaxWidth(widths[i]);
      table.addMouseListener(new MouseAdapter() {
        @Override public void mouseClicked(MouseEvent ev) {
          int r = table.rowAtPoint(ev.getPoint());
          if (ev.getClickCount() == 2 && r >= 0 && r < rows.size()) open(rows.get(r));
        }
      });
      // Enter opens the selected row; Swing's default only moves the selection down
      table.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "openRow");
      table.getActionMap().put("openRow", new AbstractAction() {
        @Override public void actionPerformed(ActionEvent e) {
          go();
        }
      });
      // Wraps in a narrow side panel instead of hiding buttons
      JPanel buttons = new JPanel(new WrapLayout(FlowLayout.LEFT, 4, 2));
      buttons.add(button("🎯 Go", this::go));
      buttons.add(button("👉 Me", this::selectMe));
      buttons.add(button("📦 Select Release", this::selectRelease));
      buttons.add(button("🔃 Re-sort", () -> {
        ProjectTabs.resort();
        refresh();
      }));
      buttons.add(button("💬 Chats", () -> AgentChats.open(project, selected())));
      buttons.add(button("🤖 Start Agent", this::startAgent));
      buttons.add(button("🧹 /compact", this::compact));
      buttons.add(button("🔄 Sync Base", this::syncBase));
      buttons.add(button("📋 Copy Handoff", this::copyHandoff));
      buttons.add(button("📄 Close Editors", this::closeEditors));
      buttons.add(button("💻 Close Terminals", this::closeTerminals));
      buttons.add(button("💤 Hibernate", this::hibernate));
      buttons.add(button("⏰ Wake", this::wake));
      table.addMouseListener(new MouseAdapter() {
        @Override public void mousePressed(MouseEvent ev) { // macOS and Linux
          popup(ev, buttons);
        }

        @Override public void mouseReleased(MouseEvent ev) { // Windows
          popup(ev, buttons);
        }
      });
      // Recently used first, but not under the pointer: a second click would hit another button
      order = new Timer(500, e -> {
        if (tw.isVisible() && buttons.getMousePosition(true) == null)
          reorder(buttons, PropertiesComponent.getInstance().getValue(RECENT, "").lines().toList());
      });
      order.start();
      JPanel top = new JPanel();
      top.setLayout(new BoxLayout(top, BoxLayout.Y_AXIS));
      JPanel head = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
      head.add(states);
      head.add(heapLabel);
      top.add(head);
      top.add(buttons);
      JPanel p = new JPanel(new BorderLayout(0, 4));
      p.add(top, BorderLayout.NORTH);
      p.add(new JScrollPane(table), BorderLayout.CENTER);
      JLabel hint = new JLabel("Double-click or Enter: open tab or wake 💤 · Close Editors and Hibernate keep terminals' tmux sessions and agents running · Close Terminals closes only idle shells");
      hint.setEnabled(false);
      p.add(hint, BorderLayout.SOUTH);
      root = p;
      timer = new Timer(3000, e -> {
        if (tw.isVisible()) refresh();
      });
      timer.start();
      refresh();
    }

    private static JButton button(String text, Runnable r) {
      JButton b = new JButton(text);
      b.addActionListener(e -> {
        PropertiesComponent props = PropertiesComponent.getInstance();
        props.setValue(RECENT, String.join("\n", recent(List.of(text), props.getValue(RECENT, "").lines().toList())));
        r.run();
      });
      return b;
    }

    static void reorder(JPanel buttons, List<String> recent) {
      Map<String, java.awt.Component> byText = new java.util.LinkedHashMap<>();
      for (java.awt.Component c : buttons.getComponents()) byText.put(((JButton) c).getText(), c);
      List<String> used = recent.stream().filter(byText::containsKey).toList();
      List<String> order = recent(used, List.copyOf(byText.keySet()));
      if (order.equals(List.copyOf(byText.keySet()))) return;
      // Not remove + add: that would drop the keyboard focus of a button
      for (int i = 0; i < order.size(); i++) buttons.setComponentZOrder(byText.get(order.get(i)), i);
      buttons.revalidate();
      buttons.repaint();
    }

    private List<Project> selected() {
      List<Project> out = new ArrayList<>();
      for (int r : table.getSelectedRows()) if (r < rows.size() && rows.get(r).project() != null) out.add(rows.get(r).project());
      return out;
    }

    /** Selected projects, else the one this tool window belongs to (unless it is the IDE's welcome project). */
    private List<Project> targets() {
      List<Project> s = selected();
      return !s.isEmpty() || project.isDisposed() || BranchTitleInfoProvider.home(project) ? s : List.of(project);
    }

    private List<Row> selectedRows() {
      List<Row> out = new ArrayList<>();
      for (int r : table.getSelectedRows()) if (r < rows.size()) out.add(rows.get(r));
      return out;
    }

    private static void open(Row r) {
      if (r.asleep()) Hibernate.wake(r.path());
      else if (r.project() != null) ProjectTabs.focus(r.project());
    }

    private void hibernate() {
      List<String> skipped = new ArrayList<>();
      for (Project p : selected()) if (!Hibernate.hibernate(p)) skipped.add(p.getName());
      if (!skipped.isEmpty()) Messages.showInfoMessage(project, "Not hibernated, unsaved changes: " + String.join(", ", skipped), "Hibernate");
      refresh();
    }

    private void wake() {
      for (Row r : selectedRows()) if (r.asleep()) Hibernate.wake(r.path());
    }

    private void refresh() {
      if (project.isDisposed()) return;
      show(rows(project, agents));
      if (reading) return;
      // Transcripts and tmux are read off the EDT, then merged in on the next paint
      reading = true;
      Map<Project, String> paths = new HashMap<>();
      for (Row r : rows) if (r.project() != null) paths.put(r.project(), r.project().getBasePath());
      ApplicationManager.getApplication().executeOnPooledThread(() -> {
        // `reading` must be cleared even when a read throws, or the panel never refreshes again
        try {
          Map<Project, Agent> next = new HashMap<>();
          paths.forEach((p, path) -> next.put(p, Agent.read(path)));
          String nextLimits = ClaudeSessions.rateLimits();
          ApplicationManager.getApplication().invokeLater(() -> {
            agents = next;
            limits = nextLimits;
            if (!project.isDisposed()) show(rows(project, agents));
          });
        } finally {
          ApplicationManager.getApplication().invokeLater(() -> reading = false);
        }
      });
    }

    // Keep the selection by project across reloads; the order follows the tab bar
    private void show(List<Row> next) {
      Set<Object> keep = new HashSet<>();
      for (Row r : selectedRows()) keep.add(r.key());
      rows = next;
      showStates(counts(rows.stream().filter(r -> !r.asleep()).map(Row::status).toList()));
      heapLabel.setText(heap() + (limits.isEmpty() ? "" : "  ·  " + limits));
      model.fireTableDataChanged();
      for (int i = 0; i < rows.size(); i++) if (keep.contains(rows.get(i).key())) table.addRowSelectionInterval(i, i);
    }

    private void go() {
      List<Row> s = selectedRows();
      if (!s.isEmpty()) open(s.get(0));
    }

    // Terminal plugin is optional: without it there is nowhere to run the agent
    private void startAgent() {
      try {
        for (Project p : targets()) AgentStarter.start(p);
      } catch (NoClassDefFoundError e) {
        Messages.showInfoMessage(project, "The Terminal plugin is disabled.", "Start Agent");
      }
    }

    // A prompt to continue the selected tab's work elsewhere: where it is, what changed, what was asked
    private void copyHandoff() {
      List<Project> s = targets();
      if (s.isEmpty()) return;
      Project p = s.get(0);
      String path = p.getBasePath(), branch = BranchTitleInfoProvider.cachedBranch(p), name = p.getName();
      ClaudeSessions.Info c = agents.getOrDefault(p, Agent.UNREAD).claude();
      if (path == null) return;
      ApplicationManager.getApplication().executeOnPooledThread(() -> {
        StringBuilder b = new StringBuilder("Continue the work below. Read the changed files before editing.\n\n");
        b.append("Project: ").append(path).append("\nBranch: ").append(branch).append('\n');
        if (!c.model().isEmpty()) b.append("Previous agent: ").append(c.model()).append(", context ").append(ClaudeSessions.tokens(c.context())).append('\n');
        List<String> prompts = ClaudeSessions.recentPrompts(path, 5);
        if (!prompts.isEmpty()) {
          b.append("\nRecent requests (oldest first):\n");
          for (String q : prompts) b.append("- ").append(q.replace("\n", "\n  ")).append('\n');
        }
        // An untrusted repository's config (filters, gpg.program, ...) could run commands: no git there
        if (com.intellij.ide.trustedProjects.TrustedProjects.isProjectTrusted(p)) {
          String base = git(path, "rev-parse", "--verify", "-q", "release").isBlank() ? (git(path, "rev-parse", "--verify", "-q", "main").isBlank() ? "" : "main") : "release";
          section(b, "Uncommitted changes", git(path, "status", "--short"));
          section(b, "Diff stat", git(path, "diff", "--no-ext-diff", "--no-textconv", "--stat", "HEAD"));
          if (!base.isEmpty() && !base.equals(branch)) section(b, "Commits on this branch (not in " + base + ")", git(path, "log", "--oneline", "-20", base + "..HEAD"));
        } else b.append("\n(git details skipped: project not trusted)\n");
        String text = b.toString();
        ApplicationManager.getApplication().invokeLater(() -> {
          com.intellij.openapi.ide.CopyPasteManager.getInstance().setContents(new java.awt.datatransfer.StringSelection(text));
          new com.intellij.notification.Notification("Agent Tabs", "Handoff copied: " + name,
              text.lines().count() + " lines on the clipboard", com.intellij.notification.NotificationType.INFORMATION).notify(project);
        });
      });
    }

    private static void section(StringBuilder b, String title, String body) {
      if (!body.isBlank()) b.append('\n').append(title).append(":\n```\n").append(body.strip()).append("\n```\n");
    }

    // /usr/bin/git on macOS and Linux; Git for Windows from PATH
    private static String gitExe() {
      if (!com.intellij.openapi.util.SystemInfo.isWindows) return "/usr/bin/git";
      String g = Setup.onPath("git", System.getenv("PATH"), true);
      return g != null ? g : "git";
    }

    private static String git(String dir, String... args) {
      // The repository's own config must not run anything: no fsmonitor, hooks, external diff or textconv
      // --no-optional-locks: `git status` must not take index.lock and fail the user's own commit or rebase
      List<String> cmd = new ArrayList<>(List.of(gitExe(), "--no-optional-locks", "-C", dir, "-c", "core.fsmonitor=false",
          "-c", "core.hooksPath=/dev/null", "-c", "diff.external=", "-c", "core.pager=cat", "-c", "log.showSignature=false"));
      cmd.addAll(List.of(args));
      String out = Procs.output(new ProcessBuilder(cmd).redirectError(ProcessBuilder.Redirect.DISCARD), 5);
      return out == null ? "" : out;
    }

    // "🔴 2" selects those two rows; rebuilt only on a change, or a click between press and release would be lost
    private void showStates(List<String> counts) {
      if (counts.equals(shownStates)) return;
      shownStates = counts;
      states.removeAll();
      for (String c : counts) {
        JButton b = new JButton(c);
        String icon = c.substring(0, c.indexOf(' '));
        b.setToolTipText("Select these tabs");
        b.addActionListener(e -> {
          table.clearSelection();
          for (int i = 0; i < rows.size(); i++) if (rows.get(i).status().startsWith(icon)) table.addRowSelectionInterval(i, i);
        });
        states.add(b);
      }
      states.revalidate();
      states.repaint();
    }

    // The same actions as the buttons, for the row under the pointer (or the selection it is part of)
    private void popup(MouseEvent ev, JPanel buttons) {
      int r = table.rowAtPoint(ev.getPoint());
      if (!ev.isPopupTrigger() || r < 0) return;
      if (!table.isRowSelected(r)) table.setRowSelectionInterval(r, r);
      JPopupMenu m = new JPopupMenu();
      for (java.awt.Component c : buttons.getComponents()) m.add(((JButton) c).getText()).addActionListener(e -> ((JButton) c).doClick());
      m.show(table, ev.getX(), ev.getY());
    }

    private void selectMe() {
      table.clearSelection();
      for (int i = 0; i < rows.size(); i++) if (rows.get(i).project() == project) {
        table.addRowSelectionInterval(i, i);
        table.scrollRectToVisible(table.getCellRect(i, 0, true));
      }
    }

    private void selectRelease() {
      table.clearSelection();
      for (int i = 0; i < rows.size(); i++) if (rows.get(i).release()) table.addRowSelectionInterval(i, i);
    }

    private void closeEditors() {
      for (Project p : targets()) {
        if (p.isDisposed()) continue;
        FileEditorManager fem = FileEditorManager.getInstance(p);
        for (VirtualFile f : fem.getOpenFiles()) fem.closeFile(f);
      }
      refresh();
    }

    // Idle shells only, one kept; tabs running a command (agent, tmux attach, server) stay
    private void closeTerminals() {
      try {
        for (Project p : targets()) Terminals.closeIdle(p, n -> refresh());
      } catch (NoClassDefFoundError e) {
        Messages.showInfoMessage(project, "The Terminal plugin is disabled.", "Close Terminals");
      }
    }

    // git pull origin <base> in each selected tab's folder (else this window's project); a conflict goes to its agent
    private void syncBase() {
      for (Project p : targets()) ApplicationManager.getApplication().executeOnPooledThread(() -> BaseSync.run(p, true));
    }

    // Types /compact into each selected project's tmux pane, after a confirmation naming them. The pane is looked up
    // now (tmux, off the EDT), not taken from the last panel refresh, which may be empty or 3 s old
    private void compact() {
      List<Row> picked = selectedRows();
      // Nothing selected: this window's own project
      if (picked.isEmpty()) for (Row r : rows) if (r.project() == project) picked.add(r);
      ApplicationManager.getApplication().executeOnPooledThread(() -> {
        List<String> names = new ArrayList<>();
        List<AgentTerminal> terminals = new ArrayList<>();
        for (Row r : picked) {
          AgentTerminal t = AgentTerminal.at(r.path());
          if (!t.exists()) t = r.terminal();
          if (!t.exists()) continue;
          names.add(r.name());
          terminals.add(t);
        }
        ApplicationManager.getApplication().invokeLater(() -> confirmCompact(names, terminals));
      });
    }

    private void confirmCompact(List<String> names, List<AgentTerminal> terminals) {
      if (project.isDisposed()) return;
      if (terminals.isEmpty()) {
        Messages.showInfoMessage(project, "No selected (or current) tab has a Claude Code session in tmux.", "/compact");
        return;
      }
      if (Messages.showYesNoDialog(project, "Send /compact to " + String.join(", ", names) + "?", "/compact", null) != Messages.YES) return;
      ApplicationManager.getApplication().executeOnPooledThread(() -> {
        List<String> failed = new ArrayList<>();
        for (int i = 0; i < terminals.size(); i++) if (terminals.get(i).type("/compact") != AgentTerminal.Result.SENT) failed.add(names.get(i));
        if (!failed.isEmpty()) ApplicationManager.getApplication().invokeLater(() ->
            Messages.showErrorDialog(project, "Not sent, the input box is not on the screen (a question is open?) or tmux failed: " + String.join(", ", failed), "/compact"));
      });
    }

    // "opus-5-5 273k ▣": model, context of the last turn, ▣ when a tmux pane runs it (so /compact can reach it)
    private static String claude(ClaudeSessions.Info c, AgentTerminal t) {
      String s = (ClaudeSessions.shortModel(c.model()) + " " + ClaudeSessions.tokens(c.context())).trim();
      int k = com.intellij.openapi.options.advanced.AdvancedSettings.getInt("branch.tab.compact.threshold");
      if (k > 0 && c.context() >= k * 1000L) s += " ⚠"; // past the /compact threshold
      return t.exists() ? (s + " ▣").trim() : s;
    }

    @Override public void dispose() {
      timer.stop();
      order.stop();
    }

    private final class Model extends AbstractTableModel {
      @Override public int getRowCount() {
        return rows.size();
      }

      @Override public int getColumnCount() {
        return COLUMNS.length;
      }

      @Override public String getColumnName(int c) {
        return COLUMNS[c];
      }

      @Override public Object getValueAt(int r, int c) {
        Row x = rows.get(r);
        return switch (c) {
          case 0 -> r + 1;
          case 1 -> (x.project() == project ? "👉 " : "") + x.name();
          case 2 -> x.branch();
          case 3 -> x.status();
          case 4 -> x.pr();
          case 5 -> claude(x.claude(), x.terminal());
          case 6 -> x.claude().in() + x.claude().out() == 0 ? ""
              : ClaudeSessions.tokens(x.claude().in()) + "/" + ClaudeSessions.tokens(x.claude().out());
          case 7 -> x.asleep() ? "" : x.editors() + "/" + x.terminals();
          default -> x.asleep() ? "💤" : ago(x.lastActive());
        };
      }
    }
  }
}
