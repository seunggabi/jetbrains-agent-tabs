package seunggabi;

import com.intellij.ui.JBColor;
import com.intellij.ui.components.JBTextField;
import com.intellij.util.ui.WrapLayout;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextPane;
import javax.swing.SwingUtilities;
import javax.swing.text.BadLocationException;
import javax.swing.text.DefaultCaret;
import javax.swing.text.SimpleAttributeSet;
import javax.swing.text.StyleConstants;
import javax.swing.text.StyledDocument;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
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

    /** You clicked the room or its text field. */
    void selected();
  }

  static final Color RED = new JBColor(new Color(0xE5484D), new Color(0xE5484D));
  private static final Color YELLOW = new JBColor(new Color(0xE2A300), new Color(0xD9A514));
  private static final Color BLUE = new JBColor(new Color(0x3574F0), new Color(0x548AF7));
  private static final Color GRAY = new JBColor(new Color(0xC9CCD6), new Color(0x4E5157));
  private static final Color MINE = new JBColor(new Color(0xFEE97D), new Color(0x6B5C1E));
  private static final Color THEIRS = new JBColor(new Color(0xEBECF0), new Color(0x4A4D54));
  // Set on every message: a text pane does not reliably take the dark theme's text color for styled text
  private static final Color TEXT = new JBColor(new Color(0x1E1F22), new Color(0xF0F1F2));
  private static final Color TOOL = new JBColor(new Color(0x6C707E), new Color(0xA8ADBD));

  // The room you are in is lit, the others are a shade darker
  private static final Color ROOM = new JBColor(new Color(0xF2F3F5), new Color(0x1E1F22));
  private static final Color ROOM_LIT = new JBColor(Color.WHITE, new Color(0x32353B));
  private static final Color HEADER = new JBColor(new Color(0xE6E8EC), new Color(0x2B2D30));
  private static final Color HEADER_LIT = new JBColor(new Color(0xC2D6FC), new Color(0x4B5A78));

  private final JPanel header = new JPanel(new BorderLayout());
  private final JLabel title = new JLabel();
  private final JTextPane log = new JTextPane();
  private final JTextArea question = new JTextArea();
  private final JPanel keys = new JPanel(new WrapLayout(FlowLayout.LEFT, 4, 2));
  private final Actions actions;
  private List<String> options;
  private final JLabel note = new JLabel();
  private final CardLayout cards = new CardLayout();
  private final JPanel input = new JPanel(cards);
  final JBTextField field = new JBTextField();
  private List<ClaudeSessions.Msg> shown;
  private String label = "";
  private boolean lit;
  private boolean seen; // you clicked the room since it began waiting: stop blinking

  ChatRoom(Actions a) {
    super(new BorderLayout(0, 2));
    title.putClientProperty("html.disable", true);
    note.putClientProperty("html.disable", true);
    JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 2, 0));
    buttons.setOpaque(false);
    buttons.add(button("🎯 Go", a::go));
    buttons.add(button("❌", a::close));
    header.add(title, BorderLayout.CENTER);
    header.add(buttons, BorderLayout.EAST);
    add(header, BorderLayout.NORTH);

    log.setEditable(false);
    add(new JScrollPane(log), BorderLayout.CENTER);

    field.getEmptyText().setText("Message, Enter to send");
    field.addActionListener(e -> {
      if (!field.getText().isBlank()) a.send(field.getText().strip());
    });
    question.setEditable(false);
    question.setLineWrap(true); // a long command must not run out of sight
    ((DefaultCaret) question.getCaret()).setUpdatePolicy(DefaultCaret.NEVER_UPDATE); // or it scrolls back to the top
    question.setFont(new Font(Font.MONOSPACED, Font.PLAIN, log.getFont().getSize()));
    actions = a;
    JPanel menu = new JPanel(new BorderLayout());
    menu.add(new JScrollPane(question), BorderLayout.CENTER);
    menu.add(keys, BorderLayout.SOUTH);
    JPanel text = new JPanel(new BorderLayout());
    text.add(field, BorderLayout.SOUTH);
    JPanel start = new JPanel(new FlowLayout(FlowLayout.CENTER));
    start.add(button("🤖 Start Agent", a::startAgent));
    // CardLayout is as tall as its tallest card: only the shown one counts here, or the question's height is always taken
    addCard(text, "text");
    addCard(menu, "menu");
    addCard(start, "start");
    JPanel south = new JPanel(new BorderLayout());
    south.add(note, BorderLayout.NORTH);
    south.add(input, BorderLayout.CENTER);
    add(south, BorderLayout.SOUTH);

    MouseAdapter click = new MouseAdapter() {
      @Override public void mousePressed(MouseEvent e) {
        acknowledge(a);
      }
    };
    for (java.awt.Component c : new java.awt.Component[]{this, header, log, question}) c.addMouseListener(click);
    field.addFocusListener(new FocusAdapter() {
      @Override public void focusGained(FocusEvent e) {
        acknowledge(a);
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

  /** text, menu or start: which input a state needs. */
  static String card(String label, String screen) {
    return label.startsWith("⚪") ? "start" : screen.isEmpty() ? "text" : "menu";
  }

  static Color color(String label) {
    return label.startsWith("🔴") ? RED : label.startsWith("🟡") ? YELLOW : label.startsWith("🔵") ? BLUE : GRAY;
  }

  private boolean waiting() {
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
    // Every time: the question's length and the wrapping of its buttons change while its card is shown
    for (java.awt.Component c : input.getComponents()) {
      if (c.isVisible() && !c.getPreferredSize().equals(input.getPreferredSize())) {
        input.setPreferredSize(c.getPreferredSize());
        revalidate();
      }
    }
    if (!v.msgs().equals(shown)) {
      shown = v.msgs();
      render();
    }
  }

  // Plain styled text, never HTML: messages hold whatever the agent or a web page wrote
  private void render() {
    JScrollPane sp = (JScrollPane) SwingUtilities.getAncestorOfClass(JScrollPane.class, log);
    var bar = sp.getVerticalScrollBar();
    boolean bottom = bar.getValue() + bar.getVisibleAmount() >= bar.getMaximum() - 40;
    int at = bar.getValue();
    StyledDocument d = log.getStyledDocument();
    try {
      d.remove(0, d.getLength());
      for (ClaudeSessions.Msg m : shown) {
        boolean mine = m.who().equals("user"), tool = m.who().equals("tool");
        SimpleAttributeSet s = new SimpleAttributeSet();
        StyleConstants.setAlignment(s, mine ? StyleConstants.ALIGN_RIGHT : StyleConstants.ALIGN_LEFT);
        StyleConstants.setLeftIndent(s, mine ? 60 : 6);
        StyleConstants.setRightIndent(s, mine ? 6 : 60);
        StyleConstants.setSpaceAbove(s, 3);
        StyleConstants.setForeground(s, tool ? TOOL : TEXT);
        if (!tool) StyleConstants.setBackground(s, mine ? MINE : THEIRS);
        int from = d.getLength();
        d.insertString(from, (tool ? "🔧 " : "") + m.text() + "\n", s);
        d.setParagraphAttributes(from, d.getLength() - from, s, true);
        d.insertString(d.getLength(), "\n", new SimpleAttributeSet());
      }
    } catch (BadLocationException e) {
      throw new IllegalStateException(e);
    }
    SwingUtilities.invokeLater(() -> bar.setValue(bottom ? bar.getMaximum() : at));
  }
}
