package seunggabi;

import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.options.Configurable;
import com.intellij.openapi.options.ConfigurationException;
import com.intellij.openapi.options.ShowSettingsUtil;
import com.intellij.openapi.options.advanced.AdvancedSettings;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.util.SystemInfo;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;
import java.awt.Component;
import java.awt.FlowLayout;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/** Settings → Tools → Agent Tabs: one switch per feature. Values live in Advanced Settings (same ids). */
public final class BranchTabConfigurable implements Configurable {
  private final Map<String, JCheckBox> flags = new LinkedHashMap<>();
  private final Map<String, JTextField> texts = new LinkedHashMap<>();
  private final Map<String, JTextField> ints = new LinkedHashMap<>();
  // macOS `defaults`, not an Advanced Setting: read when the page opens, written only when changed
  private final JCheckBox tabs = new JCheckBox("Open new project windows as tabs (macOS, restart needed)");
  private boolean tabsNow;

  @Override public String getDisplayName() {
    return "Agent Tabs";
  }

  @Override public JComponent createComponent() {
    JPanel root = new JPanel();
    root.setLayout(new BoxLayout(root, BoxLayout.Y_AXIS));
    root.add(flag("branch.title.enabled", "Show ⏳|✓ and branch in the window title"));
    root.add(indent(flag("branch.title.load", "Add open editor count (· 12📄); ⌃⌘L shows the load of every tab")));
    root.add(text("branch.title.regex", "Branch regex", "empty = full name, e.g. ^feature/([A-Z]+-[0-9]+)_(.+)$"));
    root.add(text("branch.title.replacement", "Replacement", "e.g. $1 $2"));
    root.add(Box.createVerticalStrut(8));
    root.add(flag("branch.tab.sort", SystemInfo.isMac ? "Move release-branch tabs to the back (macOS window tabs)"
        : "Number project windows with release branches last (shortcuts and Project Tabs order)"));
    root.add(indent(flag("branch.tab.sort.by.name", "By name inside each half (off = keep opening order)")));
    root.add(indent(flag("branch.tab.release.attention", "Release tabs: ❓ waiting, then ⏳ working / ● unseen first (the tab you are in stays put)")));
    root.add(indent(flag("branch.tab.release.by.name", "Release tabs: by name inside each rank (off = keep their order)")));
    root.add(text("branch.tab.release.regex", "Release branch regex", "e.g. ^(release|main)([/-].*)?$"));
    root.add(Box.createVerticalStrut(8));
    root.add(flag("branch.tab.shortcuts", (SystemInfo.isMac ? "Tab" : "Window") + " shortcuts: "
        + Shortcuts.summary(Shortcuts.os(SystemInfo.isMac, SystemInfo.isWindows))));
    root.add(flag("branch.tab.agent.autostart", "Run agent9s new (claude-dashboard new up to v0.27.1) in a terminal tab when a project opens (if installed)"));
    root.add(flag("branch.tab.agent.continue", "Continue the folder's last Claude Code conversation in a new session (claude -c)"));
    root.add(text("branch.tab.agent.command", "Start Agent without agent9s", "e.g. claude"));
    root.add(flag("branch.tab.pr", "PR number and CI (#123 ✓ / ⏳ / ✗) per tab via gh, every 60 s (trusted projects only)"));
    root.add(flag("branch.tab.notify", "● and system notification when a background terminal goes ⏳ → ✓"));
    root.add(flag("branch.tab.sync", "Merge the base branch into idle tabs (git pull origin <base>); conflicts go to the tab's agent"));
    root.add(number("branch.tab.sync.minutes", "Every (minutes)"));
    root.add(text("branch.tab.sync.base", "Base branch", "empty = origin/release, else origin's default, else main / master"));
    root.add(number("branch.tab.compact.threshold", "Suggest /compact when an idle agent's context passes (k tokens, 0 = off)"));
    if (SystemInfo.isMac) { // no window tabs elsewhere
      tabs.setAlignmentX(Component.LEFT_ALIGNMENT);
      root.add(tabs);
    }
    root.add(Box.createVerticalStrut(8));
    JLabel memory = new JLabel("Memory");
    memory.setAlignmentX(Component.LEFT_ALIGNMENT);
    root.add(memory);
    root.add(flag("branch.tab.autoclose", "Close editors of tabs left alone (keeps unsaved and pinned files, terminals and agents)"));
    root.add(flag("branch.tab.autoclose.terminals", "Close idle terminals of tabs left alone (keeps one, and every tab running a command: agent, tmux, server)"));
    root.add(number("branch.tab.autoclose.minutes", "After (minutes)"));
    root.add(flag("branch.tab.hibernate", "Hibernate idle projects: close the window, keep its tmux Claude session, wake from Project Tabs (💤)"));
    root.add(indent(flag("branch.tab.hibernate.release", "Only projects on a release branch")));
    root.add(number("branch.tab.hibernate.minutes", "Idle for (minutes)"));
    JPanel outer = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
    outer.add(root);
    reset();
    return outer;
  }

  private JComponent flag(String id, String label) {
    JCheckBox c = new JCheckBox(label);
    c.setAlignmentX(Component.LEFT_ALIGNMENT);
    flags.put(id, c);
    return c;
  }

  private static JComponent indent(JComponent c) {
    c.setBorder(BorderFactory.createEmptyBorder(0, 24, 0, 0));
    return c;
  }

  private JComponent text(String id, String label, String hint) {
    JTextField f = new JTextField(32);
    texts.put(id, f);
    JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
    row.setBorder(BorderFactory.createEmptyBorder(0, 24, 0, 0));
    row.add(new JLabel(label));
    row.add(f);
    JLabel h = new JLabel(hint);
    h.setEnabled(false);
    row.add(h);
    row.setAlignmentX(Component.LEFT_ALIGNMENT);
    return row;
  }

  private JComponent number(String id, String label) {
    JTextField f = new JTextField(5);
    ints.put(id, f);
    JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
    row.setBorder(BorderFactory.createEmptyBorder(0, 24, 0, 0));
    row.add(new JLabel(label));
    row.add(f);
    row.setAlignmentX(Component.LEFT_ALIGNMENT);
    return row;
  }

  @Override public boolean isModified() {
    if (SystemInfo.isMac && tabs.isSelected() != tabsNow) return true;
    for (var e : ints.entrySet()) if (!e.getValue().getText().trim().equals(Integer.toString(AdvancedSettings.getInt(e.getKey())))) return true;
    for (var e : flags.entrySet()) if (e.getValue().isSelected() != AdvancedSettings.getBoolean(e.getKey())) return true;
    for (var e : texts.entrySet()) if (!e.getValue().getText().equals(AdvancedSettings.getString(e.getKey()))) return true;
    return false;
  }

  @Override public void apply() throws ConfigurationException {
    for (String id : new String[]{"branch.title.regex", "branch.tab.release.regex"}) {
      try {
        Pattern.compile(texts.get(id).getText());
      } catch (PatternSyntaxException e) {
        throw new ConfigurationException("Invalid regex: " + e.getDescription(), getDisplayName());
      }
    }
    String bad = BranchTitleInfoProvider.replacementError(texts.get("branch.title.regex").getText(), texts.get("branch.title.replacement").getText());
    if (bad != null) throw new ConfigurationException("Invalid replacement: " + bad, getDisplayName());
    for (var e : ints.entrySet()) {
      try {
        if (Integer.parseInt(e.getValue().getText().trim()) < min(e.getKey())) throw new NumberFormatException();
      } catch (NumberFormatException x) {
        throw new ConfigurationException(min(e.getKey()) == 0 ? "The /compact threshold must be a whole number of 0 or more"
            : "Minutes must be a whole number of 1 or more", getDisplayName());
      }
    }
    ints.forEach((id, f) -> AdvancedSettings.setInt(id, Integer.parseInt(f.getText().trim())));
    if (SystemInfo.isMac && tabs.isSelected() != tabsNow) {
      Setup.setTabbing(tabs.isSelected());
      tabsNow = tabs.isSelected();
    }
    flags.forEach((id, c) -> AdvancedSettings.setBoolean(id, c.isSelected()));
    texts.forEach((id, f) -> AdvancedSettings.setString(id, f.getText()));
  }

  // 0 turns the /compact suggestion off; minutes start at 1
  private static int min(String id) {
    return id.equals("branch.tab.compact.threshold") ? 0 : 1;
  }

  @Override public void reset() {
    flags.forEach((id, c) -> c.setSelected(AdvancedSettings.getBoolean(id)));
    texts.forEach((id, f) -> f.setText(AdvancedSettings.getString(id)));
    ints.forEach((id, f) -> f.setText(Integer.toString(AdvancedSettings.getInt(id))));
    tabsNow = Setup.tabbing();
    tabs.setSelected(tabsNow);
  }

  /** Find Action → "Agent Tabs Settings" opens this page directly. */
  public static final class Open extends DumbAwareAction {
    @Override public ActionUpdateThread getActionUpdateThread() {
      return ActionUpdateThread.BGT;
    }

    @Override public void actionPerformed(AnActionEvent e) {
      ShowSettingsUtil.getInstance().showSettingsDialog(e.getProject(), BranchTabConfigurable.class);
    }
  }
}
