package seunggabi;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.options.advanced.AdvancedSettings;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.startup.ProjectActivity;
import kotlin.Unit;
import kotlin.coroutines.Continuation;
import com.intellij.terminal.ui.TerminalWidget;
import org.jetbrains.plugins.terminal.TerminalTabState;
import org.jetbrains.plugins.terminal.TerminalToolWindowManager;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;

/**
 * Starts the project's Claude Code session in a terminal tab: `claude-dashboard new` (tmux, attaches to the project's
 * session if one is running, else continues the folder's last conversation) when claude-dashboard is installed, else the command set in settings. Loaded only with the
 * terminal plugin (branch-title-terminal.xml).
 */
public final class AgentStarter implements ProjectActivity {

  // Open project: run it right away when claude-dashboard is installed (setting, on by default)
  @Override public Object execute(Project p, Continuation<? super Unit> c) {
    // Never on its own in a project the user has not trusted: the agent would run its hooks and settings. Never in the
    // IDE's own welcome project (~/IdeaProjects/IdeaHome). Otherwise in a git repository, or in any folder that already
    // has a claude-dashboard session (reattach after a restart); tmux is asked last, so git projects never spawn it
    if (AdvancedSettings.getBoolean("branch.tab.agent.autostart") && dashboard() != null
        && com.intellij.ide.trustedProjects.TrustedProjects.isProjectTrusted(p)) {
      String base = p.getBasePath();
      boolean home = BranchTitleInfoProvider.home(p);
      boolean git = BranchTitleInfoProvider.gitRepo(base);
      if (autostart(git, home, !home && !git && ClaudeSessions.sessionExists(base))) {
        ApplicationManager.getApplication().invokeLater(() -> start(p), p.getDisposed());
      }
    }
    return Unit.INSTANCE;
  }

  /** Autostart in a git repository or where a claude-dashboard session already runs, never in the welcome project. */
  static boolean autostart(boolean gitRepo, boolean home, boolean sessionExists) {
    return !home && (gitRepo || sessionExists);
  }

  static String dashboard() {
    return Setup.dashboard();
  }

  /** "Start Agent" button: a new terminal tab in the project folder running the agent command. */
  static void start(Project p) {
    if (p.isDisposed() || p.getBasePath() == null) return;
    String base = p.getBasePath();
    // the transcript folder is listed off the EDT (it can hold thousands of files); the terminal opens back on it
    ApplicationManager.getApplication().executeOnPooledThread(() -> {
      String dash = dashboard();
      boolean resume = dash != null && AdvancedSettings.getBoolean("branch.tab.agent.continue") && ClaudeSessions.hasTranscript(base);
      ApplicationManager.getApplication().invokeLater(() -> {
        String cmd = dash != null ? command(dash, resume) : AdvancedSettings.getString("branch.tab.agent.command").trim();
        if (dash == null) Setup.dashboardMissing(p);
        if (!cmd.isEmpty()) run(p, base, "Claude", cmd);
      }, p.getDisposed());
    });
  }

  /**
   * `claude-dashboard new`; with an earlier conversation in the folder, `--args "-c"` so a new session continues it
   * (claude -c). An existing tmux session is attached to as before. Without a conversation -c would end at once.
   */
  static String command(String dash, boolean resume) {
    return "'" + dash.replace("'", "'\\''") + "' new" + (resume ? " --args \"-c\"" : "");
  }

  /** A new terminal tab in dir running cmd. Callers outside this class catch NoClassDefFoundError (no terminal plugin). */
  static void run(Project p, String dir, String title, String cmd) {
    // createNewSession(runner, state) is what the deprecated createShellWidget delegates to (same tab, focused); it returns
    // no widget, but registers it synchronously, so the new one is the widget that was not there before
    TerminalToolWindowManager m = TerminalToolWindowManager.getInstance(p);
    TerminalTabState state = new TerminalTabState();
    state.myTabName = title;
    state.myWorkingDirectory = dir;
    Set<TerminalWidget> before = new HashSet<>(m.getTerminalWidgets());
    m.createNewSession(m.getTerminalRunner(), state);
    for (TerminalWidget w : m.getTerminalWidgets()) {
      if (!before.contains(w)) w.sendCommandToExecute(cmd);
    }
  }
}
