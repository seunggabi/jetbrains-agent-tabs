package seunggabi;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.ui.DocumentAdapter;
import com.intellij.ui.JBColor;
import com.intellij.ui.components.JBTextArea;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.WrapLayout;

import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.event.DocumentEvent;
import javax.swing.text.DefaultCaret;
import javax.swing.text.DefaultEditorKit;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.event.ActionEvent;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.List;

/** One conversation in Agent Chats: its messages, a border in the color of its state, and the input that state needs. */
final class ChatRoom extends JPanel {
  /** label: ProjectLoad.label; screen: the whole terminal screen while its input box is not there (a question is open), else "". */
  record View(String name, String label, List<ClaudeSessions.Msg> msgs, String screen) {}

  /** What the room asks for; the owner knows the project and its tmux pane. */
  interface Actions {
    void send(String text);

    /** screen: what the room showed when the button was pressed. */
    void key(String key, String screen);

    void go();

    void startAgent();

    void close();

    /** Shows only this room, or all again. */
    void zoom();

    /** A web address or file[:line] in a message was clicked. */
    void open(String link);

    /** You clicked the room or its text field. */
    void selected();

    /** The project folder, or null: where its slash commands are. */
    String base();
  }

  static final Color RED = new JBColor(new Color(0xE5484D), new Color(0xE5484D));
  private static final Color YELLOW = new JBColor(new Color(0xE2A300), new Color(0xD9A514));
  private static final Color BLUE = new JBColor(new Color(0x3574F0), new Color(0x548AF7));
  private static final Color GRAY = new JBColor(new Color(0xC9CCD6), new Color(0x4E5157));

  // The room you are in is lit, the others are a shade darker
  private static final Color ROOM = new JBColor(new Color(0xF2F3F5), new Color(0x1E1F22));
  private static final Color ROOM_LIT = new JBColor(Color.WHITE, new Color(0x32353B));
  private static final Color HEADER = new JBColor(new Color(0xE6E8EC), new Color(0x2B2D30));
  private static final Color HEADER_LIT = new JBColor(new Color(0xC2D6FC), new Color(0x4B5A78));

  private final JPanel header = new JPanel(new BorderLayout());
  private final JLabel title = new JLabel();
  private final ChatBubbles log;
  private final JTextArea question = new JTextArea();
  private final JPanel keys = new JPanel(new WrapLayout(FlowLayout.LEFT, 4, 2));
  private final Actions actions;
  private List<String> options;
  private final JLabel note = new JLabel();
  private final CardLayout cards = new CardLayout();
  private final JPanel input = new JPanel(cards);
  final JBTextArea field = new JBTextArea(1, 0);
  // Slash commands that match what is typed, in the room itself: a popup window would take the focus from the field
  private final JList<String> commands = new JList<>();
  private final JScrollPane hints = new JScrollPane(commands);
  private List<String> hinted = List.of();
  private java.util.Map<String, String> described = java.util.Map.of();
  private final JButton zoom, latest;
  private List<ClaudeSessions.Msg> shown;
  private int textSize;
  private String label = "";
  private boolean lit;
  private boolean seen; // you clicked the room since it began waiting: stop blinking

  ChatRoom(Actions a) {
    super(new BorderLayout(0, 2));
    title.putClientProperty("html.disable", true);
    note.putClientProperty("html.disable", true);
    JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 2, 0));
    buttons.setOpaque(false);
    zoom = small("🔍", "Show only this room, or all again (also: double-click the header)", a::zoom);
    buttons.add(small("🎯", "Go to the project window", a::go));
    buttons.add(zoom);
    buttons.add(small("❌", "Close this room (the agent keeps running)", a::close));
    header.add(title, BorderLayout.CENTER);
    header.add(buttons, BorderLayout.EAST);
    add(header, BorderLayout.NORTH);

    MouseAdapter click = new MouseAdapter() {
      @Override public void mousePressed(MouseEvent e) {
        acknowledge(a);
      }
    };
    log = new ChatBubbles(click, a::open, this::quote);
    JScrollPane scroll = new JScrollPane(log);
    add(scroll, BorderLayout.CENTER);
    latest = button("⬇ Latest", this::toEnd);
    latest.setVisible(false);
    scroll.getVerticalScrollBar().addAdjustmentListener(e -> {
      if (atEnd()) latest.setText("⬇ Latest");
      latest.setVisible(!atEnd());
    });
    header.addMouseListener(new MouseAdapter() {
      @Override public void mouseClicked(MouseEvent e) {
        if (e.getClickCount() == 2) a.zoom();
      }
    });

    field.getEmptyText().setText("Message, Enter to send, Shift+Enter for a new line");
    field.setLineWrap(true);
    field.setWrapStyleWord(true);
    field.getInputMap().put(KeyStroke.getKeyStroke("ENTER"), "send");
    field.getInputMap().put(KeyStroke.getKeyStroke("shift ENTER"), DefaultEditorKit.insertBreakAction);
    field.getActionMap().put("send", new AbstractAction() {
      @Override public void actionPerformed(ActionEvent e) {
        if (!field.getText().isBlank()) a.send(field.getText().strip());
      }
    });
    field.getDocument().addDocumentListener(new DocumentAdapter() {
      @Override protected void textChanged(DocumentEvent e) {
        suggest();
        SwingUtilities.invokeLater(() -> { // the text's height is known once it is laid out; long lines wrap
          float h = field.getUI().getRootView(field).getPreferredSpan(javax.swing.text.View.Y_AXIS);
          field.setRows(Math.max(1, Math.min(6, Math.round(h / field.getFontMetrics(field.getFont()).getHeight()))));
          fit();
        });
      }
    });
    commands.setFocusable(false);
    // Name and description as in Claude Code; labels, not HTML: a description is text from a file
    JPanel row = new JPanel(new BorderLayout(12, 0));
    JLabel name = new JLabel(), about = new JLabel();
    about.putClientProperty("html.disable", true);
    row.setBorder(JBUI.Borders.empty(1, 6));
    row.add(name, BorderLayout.WEST);
    row.add(about, BorderLayout.CENTER);
    commands.setCellRenderer((list, value, index, selected, focus) -> {
      name.setText(value);
      about.setText(described.getOrDefault(value.substring(1), ""));
      row.setBackground(selected ? list.getSelectionBackground() : list.getBackground());
      name.setForeground(selected ? list.getSelectionForeground() : list.getForeground());
      about.setForeground(selected ? list.getSelectionForeground() : JBColor.GRAY);
      return row;
    });
    commands.addMouseListener(new MouseAdapter() {
      @Override public void mouseClicked(MouseEvent e) {
        complete();
      }
    });
    hints.setVisible(false);
    // Before the field's own keys: while commands are listed, the arrows pick one and Enter or Tab takes it
    field.addKeyListener(new KeyAdapter() {
      @Override public void keyPressed(KeyEvent e) {
        if (!hints.isVisible()) return;
        int i = commands.getSelectedIndex(), n = hinted.size();
        switch (e.getKeyCode()) {
          case KeyEvent.VK_DOWN -> pick((i + 1) % n);
          case KeyEvent.VK_UP -> pick(i <= 0 ? n - 1 : i - 1);
          case KeyEvent.VK_ESCAPE -> hint(List.of());
          case KeyEvent.VK_TAB -> {
            if (i < 0) pick(0);
            else complete();
          }
          case KeyEvent.VK_ENTER -> {
            // As in Claude Code: Enter runs the highlighted command (the field's own Enter sends it), Tab only fills it in;
            // with none highlighted (a typo) what you typed is sent
            if (!e.isShiftDown() && commands.getSelectedValue() != null && SlashCommands.typing(commands.getSelectedValue()))
              field.setText(commands.getSelectedValue());
            return;
          }
          default -> {
            return;
          }
        }
        e.consume();
      }
    });
    question.setEditable(false);
    question.setLineWrap(true); // a long command must not run out of sight
    ((DefaultCaret) question.getCaret()).setUpdatePolicy(DefaultCaret.NEVER_UPDATE); // or it scrolls back to the top
    question.setFont(new Font(Font.MONOSPACED, Font.PLAIN, question.getFont().getSize()));
    actions = a;
    JPanel menu = new JPanel(new BorderLayout());
    menu.add(new JScrollPane(question), BorderLayout.CENTER);
    menu.add(keys, BorderLayout.SOUTH);
    JPanel text = new JPanel(new BorderLayout());
    text.add(new JScrollPane(field), BorderLayout.CENTER);
    JPanel start = new JPanel(new FlowLayout(FlowLayout.CENTER));
    start.add(button("🤖 Start Agent", a::startAgent));
    // CardLayout is as tall as its tallest card: only the shown one counts here, or the question's height is always taken
    addCard(text, "text");
    addCard(menu, "menu");
    addCard(start, "start");
    JPanel south = new JPanel(new BorderLayout());
    JPanel info = new JPanel(new BorderLayout());
    info.add(note, BorderLayout.CENTER);
    info.add(latest, BorderLayout.EAST);
    info.add(hints, BorderLayout.SOUTH);
    south.add(info, BorderLayout.NORTH);
    south.add(input, BorderLayout.CENTER);
    add(south, BorderLayout.SOUTH);

    for (java.awt.Component c : new java.awt.Component[]{this, header, question}) c.addMouseListener(click);
    field.addFocusListener(new FocusAdapter() {
      @Override public void focusGained(FocusEvent e) {
        acknowledge(a);
      }

      @Override public void focusLost(FocusEvent e) {
        hint(List.of()); // also when a question takes the field's place, or the IDE's own Esc moves the focus away
      }
    });
    lit(false);
  }

  private void addCard(JPanel card, String name) {
    input.add(card, name);
    card.setVisible(false);
  }

  private static JButton button(String text, Runnable r) {
    JButton b = new JButton(text);
    b.addActionListener(e -> r.run());
    return b;
  }

  // Three normal buttons would hide the name in a narrow room
  private static JButton small(String text, String tip, Runnable r) {
    JButton b = button(text, r);
    b.setToolTipText(tip);
    b.setBorder(JBUI.Borders.empty(3, 6));
    b.setContentAreaFilled(false);
    return b;
  }

  /** text, menu or start: which input a state needs. */
  static String card(String label, String screen) {
    return label.startsWith("⚪") ? "start" : screen.isEmpty() ? "text" : "menu";
  }

  static Color color(String label) {
    return label.startsWith("🔴") ? RED : label.startsWith("🟡") ? YELLOW : label.startsWith("🔵") ? BLUE : GRAY;
  }

  boolean waiting() {
    return label.startsWith("🔴");
  }

  // Only the answers the question has, then the keys that work in any question
  private void showKeys(List<String> next) {
    if (next.equals(options)) return;
    options = next;
    keys.removeAll();
    for (String n : next) keys.add(key(n, n));
    keys.add(key("↑", "Up"));
    keys.add(key("↓", "Down"));
    keys.add(key("⏎", "Enter"));
    keys.add(key("🚫 Esc", "Escape"));
    keys.revalidate();
    keys.repaint();
  }

  private JButton key(String text, String tmuxKey) {
    return button(text, () -> actions.key(tmuxKey, question.getText()));
  }

  private void acknowledge(Actions a) {
    seen = true;
    a.selected();
    frame(color(label));
  }

  void lit(boolean on) {
    lit = on;
    log.setBackground(on ? ROOM_LIT : ROOM);
    frame(color(label));
  }

  /** Called on a timer by the owner: a room that waits for you blinks until you click it. */
  void blink(boolean on) {
    if (waiting() && !seen) frame(on ? RED : GRAY);
  }

  private void frame(Color c) {
    setBorder(BorderFactory.createLineBorder(c, 3));
    header.setBackground(waiting() && c == RED ? RED : lit ? HEADER_LIT : HEADER);
    title.setForeground(waiting() && c == RED ? Color.WHITE : null);
  }

  void note(String text) {
    note.setText(text);
  }

  void update(View v) {
    boolean was = waiting();
    label = v.label();
    if (!waiting() || !was) seen = false; // each new question blinks again
    title.setText(" " + v.label() + "  " + v.name());
    if (!waiting() || !was || seen) frame(color(label));
    if (!question.getText().equals(v.screen())) {
      question.setText(v.screen());
      question.setRows(Math.min(12, question.getLineCount())); // the answers are at the end: longer text scrolls to it
      var bar = ((JScrollPane) SwingUtilities.getAncestorOfClass(JScrollPane.class, question)).getVerticalScrollBar();
      SwingUtilities.invokeLater(() -> bar.setValue(bar.getMaximum())); // after the new size is laid out
    }
    showKeys(new AgentTerminal.Screen(v.screen()).options());
    String card = card(label, v.screen());
    if (!card.equals(input.getName())) {
      input.setName(card);
      cards.show(input, card);
    }
    fit(); // every time: the question's length and the wrapping of its buttons change while its card is shown
    if (!v.msgs().equals(shown) || textSize != ChatBubbles.textSize()) {
      textSize = ChatBubbles.textSize();
      shown = v.msgs();
      render();
    }
  }

  /** "> text" lines after what is typed already, then a new line for your comment; several quotes add up. */
  static String quoted(String typed, String text) {
    return (typed.isBlank() ? "" : typed.stripTrailing() + "\n\n") + "> " + text.strip().replace("\n", "\n> ") + "\n";
  }

  private void quote(String text) {
    field.setText(quoted(field.getText(), text));
    field.setCaretPosition(field.getDocument().getLength());
    field.requestFocusInWindow();
  }

  private void suggest() {
    String typed = field.getText();
    if (!SlashCommands.typing(typed)) {
      hint(List.of());
      return;
    }
    ApplicationManager.getApplication().executeOnPooledThread(() -> { // the command folders are read off the UI thread
      java.util.Map<String, String> all = SlashCommands.cached(actions.base());
      SwingUtilities.invokeLater(() -> {
        described = all;
        if (typed.equals(field.getText())) hint(SlashCommands.matching(all.keySet(), typed).stream().map(n -> "/" + n).toList());
      });
    });
  }

  private void hint(List<String> next) {
    if (!next.equals(hinted)) {
      boolean end = atEnd();
      hinted = next;
      commands.setListData(next.toArray(String[]::new));
      commands.setVisibleRowCount(Math.min(8, next.size()));
      hints.setVisible(!next.isEmpty());
      revalidate();
      if (end) toEnd();
    }
    // Only a name you are typing is highlighted: a command that merely contains the letters must not run on Enter
    if (!next.isEmpty() && SlashCommands.typing(field.getText()) && SlashCommands.begins(next.get(0).substring(1), field.getText())) pick(0);
    else commands.clearSelection();
  }

  private void pick(int i) {
    commands.setSelectedIndex(i);
    commands.ensureIndexIsVisible(i);
  }

  private void complete() {
    if (commands.getSelectedValue() != null) field.setText(commands.getSelectedValue() + " ");
  }

  private void fit() {
    boolean end = atEnd();
    for (java.awt.Component c : input.getComponents()) {
      if (c.isVisible() && !c.getPreferredSize().equals(input.getPreferredSize())) {
        input.setPreferredSize(c.getPreferredSize());
        revalidate();
        if (end) toEnd(); // a growing input must not cover the last message
      }
    }
  }

  /** others: how many rooms that are hidden now wait for you. */
  void zoomed(boolean on, int others) {
    String t = !on ? "🔍" : others == 0 ? "🔲 All" : "🔲 All 🔴" + others;
    if (!t.equals(zoom.getText())) zoom.setText(t);
  }

  private JScrollPane scroll() {
    return (JScrollPane) SwingUtilities.getAncestorOfClass(JScrollPane.class, log);
  }

  private boolean atEnd() {
    var bar = scroll().getVerticalScrollBar();
    return bar.getValue() + bar.getVisibleAmount() >= bar.getMaximum() - 40;
  }

  private void toEnd() {
    SwingUtilities.invokeLater(() -> {
      validate(); // the new height first, or it stops short of the last message
      scroll().getVerticalScrollBar().setValue(Integer.MAX_VALUE);
    });
  }

  // Reading further up is not disturbed: the button says that something came
  private void render() {
    boolean end = atEnd();
    log.show(shown);
    if (end) toEnd();
    else latest.setText("⬇ New");
  }
}
