package seunggabi;

import com.intellij.ide.BrowserUtil;
import com.intellij.ide.util.PropertiesComponent;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.fileEditor.OpenFileDescriptor;
import com.intellij.openapi.project.DumbAware;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.project.ProjectManager;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.util.Key;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.wm.ToolWindow;
import com.intellij.openapi.wm.ToolWindowFactory;
import com.intellij.openapi.wm.ToolWindowManager;
import com.intellij.ui.OnePixelSplitter;
import com.intellij.ui.content.Content;
import com.intellij.ui.content.ContentFactory;

import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingConstants;
import javax.swing.Timer;
import java.awt.BorderLayout;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/** "Agent Chats" tool window: the conversations of several project tabs side by side, split like terminal panes. */
final class AgentChats {
  static final String TOOL_WINDOW = "Agent Chats";
  private static final int DEFAULT_ROOMS = 4;
  private static final Key<Panel> PANEL = Key.create("agent.chats.panel");

  private static final String ROOMS = "agent.chats.rooms"; // project folders, one list for every window

  private AgentChats() {}

  private static List<String> saved() {
    return PropertiesComponent.getInstance().getValue(ROOMS, "").lines().toList();
  }

  private static void save(List<String> paths) {
    PropertiesComponent.getInstance().setValue(ROOMS, String.join("\n", paths));
  }

  /** The saved rooms whose project is open, in their order; the others come back when their project opens. */
  static <P> List<P> open(List<String> paths, Map<String, P> byPath) {
    return paths.stream().map(byPath::get).filter(java.util.Objects::nonNull).toList();
  }

  private static List<Project> openRooms() {
    Map<String, Project> byPath = new HashMap<>();
    for (Project p : ProjectManager.getInstance().getOpenProjects()) if (!p.isDisposed() && p.getBasePath() != null) byPath.put(p.getBasePath(), p);
    return open(saved(), byPath);
  }

  /** Shows these projects' conversations; none given: the ones that need you most. */
  static void open(Project p, List<Project> picked) {
    ToolWindow tw = ToolWindowManager.getInstance(p).getToolWindow(TOOL_WINDOW);
    if (tw == null) return;
    tw.activate(() -> {
      Panel panel = p.getUserData(PANEL);
      if (panel != null) panel.show(picked);
    });
  }

  /** Sizes of the rows for n rooms: 1, 2, 2+1, 2+2, 3+2, 3+3, ... */
  static List<Integer> rows(int n) {
    int cols = (int) Math.ceil(Math.sqrt(n));
    List<Integer> out = new ArrayList<>();
    for (int left = n; left > 0; left -= cols) out.add(Math.min(cols, left));
    return out;
  }

  /** Equal shares with draggable dividers. */
  static JComponent split(List<? extends JComponent> parts, boolean vertical) {
    if (parts.size() == 1) return parts.get(0);
    OnePixelSplitter s = new OnePixelSplitter(vertical, 1f / parts.size());
    s.setFirstComponent(parts.get(0));
    s.setSecondComponent(split(parts.subList(1, parts.size()), vertical));
    return s;
  }

  static JComponent grid(List<? extends JComponent> rooms) {
    List<JComponent> rows = new ArrayList<>();
    int i = 0;
    for (int n : rows(rooms.size())) rows.add(split(rooms.subList(i, i += n), false));
    return split(rows, true);
  }

  /** Waiting first, then working, done, idle; no agent last. */
  static int urgency(String label) {
    int i = List.of("🔴", "🟡", "🔵", "🟢").indexOf(label.isEmpty() ? "" : new String(Character.toChars(label.codePointAt(0))));
    return i < 0 ? 4 : i;
  }

  public static final class Factory implements ToolWindowFactory, DumbAware {
    @Override public void createToolWindowContent(Project project, ToolWindow tw) {
      Panel panel = new Panel(project, tw);
      Content c = ContentFactory.getInstance().createContent(panel.root, "", false);
      tw.getContentManager().addContent(c);
      Disposer.register(c, panel);
      project.putUserData(PANEL, panel);
      // Restored with the IDE: the saved rooms' projects may still be opening, do not replace them
      if (saved().isEmpty()) panel.show(List.of());
      else panel.refresh();
    }
  }

  static final class Panel implements Disposable {
    final JPanel root = new JPanel(new BorderLayout());
    private final Project project;
    private final Map<Project, ChatRoom> rooms = new LinkedHashMap<>();
    private final Timer refresh, blink;
    private boolean reading, on;
    private Project zoomed; // the only room shown, null for all

    Panel(Project project, ToolWindow tw) {
      this.project = project;
      refresh = new Timer(2000, e -> {
        if (tw.isVisible()) refresh();
      });
      refresh.start();
      blink = new Timer(600, e -> {
        on = !on;
        if (!tw.isVisible()) return;
        int waiting = (int) rooms.entrySet().stream().filter(e2 -> e2.getKey() != zoomed && e2.getValue().waiting()).count();
        rooms.values().forEach(r -> {
          r.blink(on);
          r.zoomed(zoomed != null, waiting);
        });
      });
      blink.start();
    }

    void show(List<Project> picked) {
      List<Project> next = new ArrayList<>(picked);
      if (next.isEmpty()) {
        if (!openRooms().isEmpty()) { // reopened: keep the rooms
          refresh();
          return;
        }
        for (ProjectTabs.Tab t : ProjectTabs.tabs(project)) if (!t.project().isDisposed() && !BranchTitleInfoProvider.home(t.project())) next.add(t.project());
        next.sort(Comparator.comparingInt(p -> urgency(ProjectLoad.label(p, false))));
        next = next.subList(0, Math.min(DEFAULT_ROOMS, next.size()));
      }
      save(next.stream().map(Project::getBasePath).filter(java.util.Objects::nonNull).toList());
      refresh();
    }

    // Another window may have opened or closed rooms; a room that stays keeps its unsent text
    private void sync() {
      List<Project> next = openRooms();
      if (next.equals(List.copyOf(rooms.keySet())) && root.getComponentCount() > 0) return;
      Map<Project, ChatRoom> old = new HashMap<>(rooms);
      rooms.clear();
      for (Project p : next) rooms.put(p, old.containsKey(p) ? old.get(p) : new ChatRoom(actions(p)));
      layout();
    }

    private void layout() {
      root.removeAll();
      if (!rooms.containsKey(zoomed)) zoomed = null; // its room was closed
      if (zoomed != null) root.add(rooms.get(zoomed));
      else root.add(rooms.isEmpty() ? new JLabel("Select tabs in Project Tabs, then Chats", SwingConstants.CENTER) : grid(List.copyOf(rooms.values())));
      root.revalidate();
      root.repaint();
    }

    private void refresh() {
      if (project.isDisposed()) return;
      sync();
      if (reading) return;
      reading = true;
      Map<Project, String> paths = new HashMap<>();
      for (Project p : rooms.keySet()) paths.put(p, p.getBasePath());
      ApplicationManager.getApplication().executeOnPooledThread(() -> {
        Map<Project, ChatRoom.View> views = new HashMap<>();
        try {
          paths.forEach((p, path) -> {
            AgentTerminal.Screen screen = AgentTerminal.at(path).screen();
            views.put(p, new ChatRoom.View(p.getName() + "  " + BranchTitleInfoProvider.cachedBranch(p),
                AgentTerminal.none(path) ? "⚪" : "", ClaudeSessions.chat(path), screen.ready() ? "" : screen.text()));
          });
        } finally {
          ApplicationManager.getApplication().invokeLater(() -> {
            reading = false;
            views.forEach((p, v) -> {
              ChatRoom r = rooms.get(p);
              if (r != null && !p.isDisposed()) r.update(new ChatRoom.View(v.name(), state(p, v), v.msgs(), v.screen()));
            });
          });
        }
      });
    }

    // An open question counts as waiting even when no hook reported it (the folder-trust question comes before any hook)
    private static String state(Project p, ChatRoom.View v) {
      String l = ProjectLoad.label(p, !v.label().isEmpty());
      return new AgentTerminal.Screen(v.screen()).asks() && !l.startsWith("🔴") ? ProjectLoad.label("❓", false, false) : l;
    }

    private ChatRoom.Actions actions(Project p) {
      return new ChatRoom.Actions() {
        // The question may have opened since the last refresh: Enter would then pick its highlighted answer
        @Override public void send(String text) {
          type(p, "Not sent: the input box is not on the screen (a question is open?)", t -> t.type(text), () -> rooms.get(p).field.setText(""));
        }

        @Override public void key(String key, String shown) {
          type(p, "Not pressed: the screen has changed, look again", t -> t.press(key, shown), () -> {});
        }

        @Override public void go() {
          if (!p.isDisposed()) ProjectTabs.focus(p);
        }

        @Override public void startAgent() {
          try {
            if (!p.isDisposed()) AgentStarter.start(p);
          } catch (NoClassDefFoundError e) {
            rooms.get(p).note("The Terminal plugin is disabled");
          }
        }

        @Override public void zoom() {
          zoomed = zoomed == null && rooms.size() > 1 ? p : null;
          layout();
        }

        @Override public void open(String link) {
          if (link.startsWith("https://") || link.startsWith("http://")) BrowserUtil.browse(link);
          else openFile(p, link);
        }

        @Override public void selected() {
          rooms.forEach((q, r) -> r.lit(q == p));
        }

        @Override public String base() {
          return p.getBasePath();
        }

        @Override public void close() {
          save(saved().stream().filter(s -> !s.equals(p.getBasePath())).toList());
          refresh();
        }
      };
    }

    private void openFile(Project p, String link) {
      String base = p.getBasePath();
      ApplicationManager.getApplication().executeOnPooledThread(() -> {
        java.nio.file.Path f = base == null ? null : ChatText.inside(base, link);
        VirtualFile v = f == null ? null : LocalFileSystem.getInstance().refreshAndFindFileByNioFile(f);
        ApplicationManager.getApplication().invokeLater(() -> {
          ChatRoom room = rooms.get(p);
          if (p.isDisposed() || room == null) return;
          boolean ok = v != null && v.isValid() && !v.isDirectory();
          room.note(ok ? "" : "No such file in the project: " + link);
          if (!ok) return;
          ProjectTabs.focus(p);
          new OpenFileDescriptor(p, v, ChatText.line(link), 0).navigate(true);
        });
      });
    }

    /** Runs `act` on the project's agent off the EDT; `refused` is why it did not touch the screen. */
    private void type(Project p, String refused, Function<AgentTerminal, AgentTerminal.Result> act, Runnable done) {
      ChatRoom room = rooms.get(p);
      String path = p.getBasePath();
      room.field.setEnabled(false); // a second Enter while sending would send it twice
      ApplicationManager.getApplication().executeOnPooledThread(() -> {
        AgentTerminal.Result r = AgentTerminal.Result.FAILED;
        try {
          r = act.apply(AgentTerminal.at(path));
        } finally {
          String note = switch (r) {
            case SENT -> "";
            case NO_AGENT -> "No agent session in tmux";
            case UNREADABLE -> "Cannot read the terminal";
            case REFUSED -> refused;
            case FAILED -> "Not sent: tmux failed, check the terminal";
          };
          ApplicationManager.getApplication().invokeLater(() -> {
            room.field.setEnabled(true);
            room.note(note);
            if (note.isEmpty() && rooms.get(p) == room) done.run();
            refresh();
          });
        }
      });
    }

    @Override public void dispose() {
      refresh.stop();
      blink.stop();
      project.putUserData(PANEL, null);
    }
  }
}
