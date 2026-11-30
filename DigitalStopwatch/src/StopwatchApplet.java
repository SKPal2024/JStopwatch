import java.awt.*;
import java.awt.event.*;
import java.awt.font.TextAttribute;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.plaf.basic.BasicScrollBarUI;

/**
 * Digital Stopwatch - a custom-painted Swing interface (pure Java, no libraries).
 *
 * The old java.applet.Applet API was removed from the JDK, so this is a normal
 * Swing panel shown in a JFrame (see main()).
 *
 * Keyboard: SPACE = start / stop, L = lap, R = reset
 */
public class StopwatchApplet extends JPanel {

    private static final long serialVersionUID = 1L;

    // ------------------------------------------------------------------ theme

    static final Color BG_TOP = new Color(0x0E1120);
    static final Color BG_BOTTOM = new Color(0x1A1F3A);
    static final Color TEXT = new Color(0xE8ECF8);
    static final Color MUTED = new Color(0x8A93B2);
    static final Color ACCENT_A = new Color(0x22D3EE);   // cyan
    static final Color ACCENT_B = new Color(0x8B5CF6);   // violet
    static final Color GREEN = new Color(0x34D399);
    static final Color RED = new Color(0xF87171);
    static final Color BLUE = new Color(0x60A5FA);
    static final Color AMBER = new Color(0xFBBF24);

    static final String UI_FONT = pickFont("Segoe UI", "Helvetica Neue", "Arial", Font.SANS_SERIF);
    static final String MONO_FONT = pickFont("Consolas", "JetBrains Mono", "Menlo", Font.MONOSPACED);

    // ------------------------------------------------------------- components

    private ClockFace clock;
    private StatusPill status;
    private PillButton startButton;
    private PillButton stopButton;
    private PillButton lapButton;
    private PillButton resetButton;
    private JLabel lapCountLabel;
    private final DefaultListModel<LapRecord> lapModel = new DefaultListModel<>();

    // Stopwatch thread (does the timing in the background)
    private transient StopwatchThread stopwatchThread;

    private boolean running;
    private long elapsed;

    // ------------------------------------------------------------------- setup

    public void init() {

        setLayout(new BorderLayout(28, 18));
        setBorder(new EmptyBorder(22, 28, 16, 28));

        add(buildHeader(), BorderLayout.NORTH);
        add(buildCenter(), BorderLayout.CENTER);
        add(buildLapPanel(), BorderLayout.EAST);
        add(new KeyHints(), BorderLayout.SOUTH);

        bindKeys();

        stopwatchThread = new StopwatchThread(this);

        refreshState();
    }

    private JComponent buildHeader() {

        JPanel titles = new JPanel();
        titles.setOpaque(false);
        titles.setLayout(new BoxLayout(titles, BoxLayout.Y_AXIS));

        JLabel title = new JLabel("STOPWATCH");
        title.setFont(tracked(font(UI_FONT, Font.BOLD, 20), 0.2f));
        title.setForeground(TEXT);

        JLabel subtitle = new JLabel("Precision timing with lap history");
        subtitle.setFont(font(UI_FONT, Font.PLAIN, 13));
        subtitle.setForeground(MUTED);

        titles.add(title);
        titles.add(Box.createVerticalStrut(2));
        titles.add(subtitle);

        status = new StatusPill();
        JPanel statusHolder = transparent(new GridBagLayout());
        statusHolder.add(status);

        JPanel header = transparent(new BorderLayout());
        header.add(titles, BorderLayout.WEST);
        header.add(statusHolder, BorderLayout.EAST);
        return header;
    }

    private JComponent buildCenter() {

        clock = new ClockFace();

        startButton = new PillButton("START", GREEN, true);
        stopButton = new PillButton("STOP", RED, true);
        lapButton = new PillButton("LAP", BLUE, true);
        resetButton = new PillButton("RESET", MUTED, false);

        startButton.addActionListener(e -> doStart());
        stopButton.addActionListener(e -> doStop());
        lapButton.addActionListener(e -> doLap());
        resetButton.addActionListener(e -> doReset());

        // GridLayout: four equal-width buttons that shrink/grow with the window
        JPanel buttons = transparent(new GridLayout(1, 4, 12, 0));
        buttons.setBorder(new EmptyBorder(0, 10, 0, 10));
        buttons.add(startButton);
        buttons.add(stopButton);
        buttons.add(lapButton);
        buttons.add(resetButton);

        JPanel center = transparent(new BorderLayout(0, 16));
        center.add(clock, BorderLayout.CENTER);
        center.add(buttons, BorderLayout.SOUTH);
        return center;
    }

    private JComponent buildLapPanel() {

        JLabel title = new JLabel("LAPS");
        title.setFont(tracked(font(UI_FONT, Font.BOLD, 13), 0.18f));
        title.setForeground(TEXT);

        lapCountLabel = new JLabel();
        lapCountLabel.setFont(font(UI_FONT, Font.PLAIN, 12));
        lapCountLabel.setForeground(MUTED);

        JPanel head = transparent(new BorderLayout());
        head.setBorder(new EmptyBorder(0, 4, 0, 8));
        head.add(title, BorderLayout.WEST);
        head.add(lapCountLabel, BorderLayout.EAST);

        LapList list = new LapList(lapModel);

        JScrollPane scroll = new JScrollPane(list);
        scroll.setBorder(null);
        scroll.setOpaque(false);
        scroll.getViewport().setOpaque(false);
        scroll.setColumnHeaderView(new LapColumns());
        scroll.getColumnHeader().setOpaque(false);
        scroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.getVerticalScrollBar().setUI(new SlimScrollBarUI());
        scroll.getVerticalScrollBar().setOpaque(false);
        scroll.getVerticalScrollBar().setPreferredSize(new Dimension(8, 0));
        scroll.getVerticalScrollBar().setUnitIncrement(16);

        Card card = new Card();
        card.setLayout(new BorderLayout(0, 10));
        card.setBorder(new EmptyBorder(16, 14, 12, 10));
        card.setPreferredSize(new Dimension(310, 0));
        card.add(head, BorderLayout.NORTH);
        card.add(scroll, BorderLayout.CENTER);
        card.add(new Legend(), BorderLayout.SOUTH);
        return card;
    }

    private void bindKeys() {
        InputMap im = getInputMap(WHEN_IN_FOCUSED_WINDOW);
        ActionMap am = getActionMap();
        bind(im, am, "SPACE", "toggle", () -> {
            if (running) {
                doStop();
            } else {
                doStart();
            }
        });
        bind(im, am, "L", "lap", this::doLap);
        bind(im, am, "R", "reset", this::doReset);
    }

    private static void bind(InputMap im, ActionMap am, String key, String name, Runnable task) {
        im.put(KeyStroke.getKeyStroke(key), name);
        am.put(name, new KeyAction(task));
    }

    // ---------------------------------------------------------------- actions

    private void doStart() {
        if (running) {
            return;
        }
        stopwatchThread.startStopwatch();
        running = true;
        refreshState();
    }

    private void doStop() {
        if (!running) {
            return;
        }
        stopwatchThread.stopStopwatch();
        running = false;
        updateTime();
        refreshState();
    }

    private void doLap() {
        if (running) {
            stopwatchThread.recordLap();
        }
    }

    private void doReset() {
        if (elapsed == 0 && lapModel.isEmpty() && !running) {
            return;
        }
        stopwatchThread.resetStopwatch();
        running = false;
        lapModel.clear();
        updateTime();
        refreshState();
    }

    // Enables/disables buttons and updates the status pill
    private void refreshState() {

        boolean hasTime = elapsed > 0 || !lapModel.isEmpty();

        startButton.setEnabled(!running);
        startButton.setText(hasTime && !running ? "RESUME" : "START");
        stopButton.setEnabled(running);
        lapButton.setEnabled(running);
        resetButton.setEnabled(hasTime || running);

        if (running) {
            status.setState("RUNNING", GREEN);
        } else if (hasTime) {
            status.setState("PAUSED", AMBER);
        } else {
            status.setState("READY", BLUE);
        }

        int n = lapModel.size();
        lapCountLabel.setText(n == 1 ? "1 lap" : n + " laps");
    }

    // --------------------------------------------- called by StopwatchThread

    // Reads the current time from the thread and redraws the dial
    public void updateTime() {
        elapsed = stopwatchThread.getElapsed();
        clock.setElapsed(elapsed, running);
    }

    // Adds a lap to the top of the list
    public void addLap(LapRecord lap) {
        lapModel.add(0, lap);
        refreshState();
    }

    // Stops the background thread when the window closes
    public void destroy() {
        if (stopwatchThread != null) {
            stopwatchThread.shutdown();
        }
    }

    // --------------------------------------------------------- painting

    @Override
    protected void paintComponent(Graphics g) {
        Graphics2D g2 = smooth(g);
        int w = getWidth();
        int h = getHeight();

        g2.setPaint(new GradientPaint(0, 0, BG_TOP, 0, h, BG_BOTTOM));
        g2.fillRect(0, 0, w, h);

        // two soft coloured glows in the background
        paintGlow(g2, w * 0.15, h * 0.1, Math.max(w, h) * 0.55, withAlpha(ACCENT_A, 28));
        paintGlow(g2, w * 0.9, h * 0.95, Math.max(w, h) * 0.6, withAlpha(ACCENT_B, 34));

        g2.dispose();
    }

    private static void paintGlow(Graphics2D g2, double x, double y, double radius, Color c) {
        g2.setPaint(new RadialGradientPaint(new Point2D.Double(x, y), (float) radius,
                new float[]{0f, 1f}, new Color[]{c, withAlpha(c, 0)}));
        g2.fill(new Ellipse2D.Double(x - radius, y - radius, radius * 2, radius * 2));
    }

    // ================================================================ helpers

    static Graphics2D smooth(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g2.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        return g2;
    }

    static Color withAlpha(Color c, int alpha) {
        return new Color(c.getRed(), c.getGreen(), c.getBlue(), alpha);
    }

    static Color scale(Color c, double f) {
        return new Color(
                Math.min(255, (int) (c.getRed() * f)),
                Math.min(255, (int) (c.getGreen() * f)),
                Math.min(255, (int) (c.getBlue() * f)),
                c.getAlpha());
    }

    static Font font(String family, int style, int size) {
        return new Font(family, style, size);
    }

    static Font tracked(Font f, float tracking) {
        Map<TextAttribute, Object> attrs = new HashMap<>();
        attrs.put(TextAttribute.TRACKING, tracking);
        return f.deriveFont(attrs);
    }

    static String pickFont(String... families) {
        Set<String> installed = new HashSet<>(Arrays.asList(
                GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames()));
        for (String f : families) {
            if (installed.contains(f)) {
                return f;
            }
        }
        return families[families.length - 1];
    }

    static JPanel transparent(LayoutManager layout) {
        JPanel p = new JPanel(layout);
        p.setOpaque(false);
        return p;
    }

    static void drawCentered(Graphics2D g2, String s, double cx, double baseline) {
        FontMetrics fm = g2.getFontMetrics();
        g2.drawString(s, (float) (cx - fm.stringWidth(s) / 2.0), (float) baseline);
    }

    static void drawRight(Graphics2D g2, String s, double right, double baseline) {
        FontMetrics fm = g2.getFontMetrics();
        g2.drawString(s, (float) (right - fm.stringWidth(s)), (float) baseline);
    }

    // ========================================================== inner widgets

    /** Big circular dial: progress ring for the current minute + digital time. */
    static class ClockFace extends JComponent {

        private static final long serialVersionUID = 1L;

        private long elapsed;
        private boolean running;

        ClockFace() {
            setPreferredSize(new Dimension(360, 360));
        }

        void setElapsed(long millis, boolean isRunning) {
            elapsed = millis;
            running = isRunning;
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = smooth(g);

            double w = getWidth();
            double h = getHeight();
            double d = Math.max(140, Math.min(w, h) - 24);
            double cx = w / 2;
            double cy = h / 2;
            double r = d / 2;
            float ring = (float) Math.max(6, d * 0.034);

            // outer glow
            double gr = r * 1.18;
            g2.setPaint(new RadialGradientPaint(new Point2D.Double(cx, cy), (float) gr,
                    new float[]{0f, 0.75f, 1f},
                    new Color[]{withAlpha(ACCENT_B, 46), withAlpha(ACCENT_A, 14), withAlpha(ACCENT_A, 0)}));
            g2.fill(circle(cx, cy, gr));

            // inner glass disc
            double inner = r - ring * 1.7;
            g2.setPaint(new GradientPaint(0, (float) (cy - inner), new Color(255, 255, 255, 20),
                    0, (float) (cy + inner), new Color(255, 255, 255, 4)));
            g2.fill(circle(cx, cy, inner));
            g2.setColor(new Color(255, 255, 255, 18));
            g2.setStroke(new BasicStroke(1f));
            g2.draw(circle(cx, cy, inner));

            // ring track
            g2.setStroke(new BasicStroke(ring, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g2.setColor(new Color(255, 255, 255, 20));
            g2.draw(circle(cx, cy, r));

            // 60 tick marks (one per second)
            long secondNow = (elapsed / 1000) % 60;
            for (int i = 0; i < 60; i++) {
                boolean major = i % 5 == 0;
                boolean passed = elapsed > 0 && i <= secondNow;
                double a = Math.toRadians(i * 6 - 90);
                double r2 = inner - d * 0.025;
                double r1 = r2 - (major ? d * 0.045 : d * 0.022);
                g2.setStroke(new BasicStroke(major ? 2.2f : 1.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                int alpha = major ? 120 : 45;
                g2.setColor(passed ? withAlpha(ACCENT_A, Math.min(255, alpha + 80)) : new Color(255, 255, 255, alpha));
                g2.draw(new Line2D.Double(cx + Math.cos(a) * r1, cy + Math.sin(a) * r1,
                        cx + Math.cos(a) * r2, cy + Math.sin(a) * r2));
            }

            // progress arc for the current minute
            double frac = (elapsed % 60_000) / 60_000.0;
            if (elapsed > 0) {
                g2.setPaint(new GradientPaint((float) (cx - r), (float) (cy - r), ACCENT_A,
                        (float) (cx + r), (float) (cy + r), ACCENT_B));
                g2.setStroke(new BasicStroke(ring, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g2.draw(new Arc2D.Double(cx - r, cy - r, r * 2, r * 2, 90, -frac * 360, Arc2D.OPEN));

                // glowing head at the end of the arc
                double a = Math.toRadians(90 - frac * 360);
                double hx = cx + r * Math.cos(a);
                double hy = cy - r * Math.sin(a);
                double glow = ring * 2.4;
                g2.setPaint(new RadialGradientPaint(new Point2D.Double(hx, hy), (float) glow,
                        new float[]{0f, 1f},
                        new Color[]{new Color(255, 255, 255, running ? 170 : 80), new Color(255, 255, 255, 0)}));
                g2.fill(circle(hx, hy, glow));
                g2.setColor(Color.WHITE);
                g2.fill(circle(hx, hy, ring * 0.32));
            }

            // digital read-out
            long hours = elapsed / 3_600_000;
            long minutes = (elapsed / 60_000) % 60;
            long seconds = (elapsed / 1_000) % 60;
            long millis = elapsed % 1_000;

            String main = hours > 0
                    ? String.format("%d:%02d:%02d", hours, minutes, seconds)
                    : String.format("%02d:%02d", minutes, seconds);

            g2.setFont(font(MONO_FONT, Font.BOLD, (int) (d * (hours > 0 ? 0.16 : 0.2))));
            FontMetrics fm = g2.getFontMetrics();
            double baseline = cy + fm.getAscent() * 0.32;

            g2.setColor(TEXT);
            drawCentered(g2, main, cx, baseline);

            g2.setFont(font(MONO_FONT, Font.BOLD, (int) (d * 0.075)));
            g2.setPaint(new GradientPaint((float) (cx - d * 0.1), 0, ACCENT_A, (float) (cx + d * 0.1), 0, ACCENT_B));
            drawCentered(g2, String.format(".%03d", millis), cx, baseline + d * 0.115);

            g2.setFont(tracked(font(UI_FONT, Font.BOLD, (int) Math.max(10, d * 0.032)), 0.3f));
            g2.setColor(MUTED);
            drawCentered(g2, hours > 0 ? "HRS : MIN : SEC" : "MIN : SEC", cx, baseline - fm.getAscent() * 0.95);

            g2.dispose();
        }

        private static Ellipse2D circle(double cx, double cy, double r) {
            return new Ellipse2D.Double(cx - r, cy - r, r * 2, r * 2);
        }
    }

    /** Rounded "pill" button with gradient fill and hover / press effects. */
    static class PillButton extends JButton {

        private static final long serialVersionUID = 1L;

        private final Color accent;
        private final boolean filled;

        PillButton(String text, Color accent, boolean filled) {
            super(text);
            this.accent = accent;
            this.filled = filled;
            setFont(tracked(font(UI_FONT, Font.BOLD, 14), 0.12f));
            setContentAreaFilled(false);
            setBorderPainted(false);
            setFocusPainted(false);
            setFocusable(false);           // keeps SPACE for the keyboard shortcut
            setOpaque(false);
            setRolloverEnabled(true);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setPreferredSize(new Dimension(110, 50));
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = smooth(g);
            ButtonModel m = getModel();
            boolean enabled = isEnabled();
            boolean hover = enabled && m.isRollover();
            boolean pressed = enabled && m.isPressed();

            if (!enabled) {
                g2.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.3f));
            }

            int w = getWidth();
            int h = getHeight() - 4;          // leave room for the shadow
            int y = pressed ? 2 : 0;
            RoundRectangle2D shape = new RoundRectangle2D.Double(1, y, w - 2, h, h, h);

            Color text;
            if (filled) {
                Color base = pressed ? scale(accent, 0.85) : hover ? scale(accent, 1.12) : accent;
                if (enabled && !pressed) {
                    g2.setColor(withAlpha(accent, hover ? 90 : 45));
                    g2.fill(new RoundRectangle2D.Double(4, 5, w - 8, h, h, h));
                }
                g2.setPaint(new GradientPaint(0, y, scale(base, 1.12), 0, y + h, scale(base, 0.88)));
                g2.fill(shape);
                g2.setColor(new Color(255, 255, 255, 60));
                g2.setStroke(new BasicStroke(1f));
                g2.draw(new RoundRectangle2D.Double(1.5, y + 0.5, w - 3, h - 1, h, h));
                text = new Color(0x0B1020);
            } else {
                g2.setColor(new Color(255, 255, 255, pressed ? 10 : hover ? 30 : 14));
                g2.fill(shape);
                g2.setColor(new Color(255, 255, 255, hover ? 110 : 60));
                g2.setStroke(new BasicStroke(1.2f));
                g2.draw(shape);
                text = TEXT;
            }

            g2.setFont(getFont());
            g2.setColor(text);
            FontMetrics fm = g2.getFontMetrics();
            double baseline = y + (h - fm.getHeight()) / 2.0 + fm.getAscent();
            drawCentered(g2, getText(), w / 2.0, baseline);

            g2.dispose();
        }
    }

    /** Small rounded badge showing READY / RUNNING / PAUSED. */
    static class StatusPill extends JComponent {

        private static final long serialVersionUID = 1L;

        private String text = "READY";
        private Color color = BLUE;

        StatusPill() {
            setFont(tracked(font(UI_FONT, Font.BOLD, 12), 0.15f));
        }

        void setState(String newText, Color newColor) {
            if (!newText.equals(text)) {
                text = newText;
                color = newColor;
                revalidate();
                repaint();
            }
        }

        @Override
        public Dimension getPreferredSize() {
            FontMetrics fm = getFontMetrics(getFont());
            return new Dimension(fm.stringWidth(text) + 44, 30);
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = smooth(g);
            int w = getWidth();
            int h = getHeight();
            RoundRectangle2D shape = new RoundRectangle2D.Double(0.5, 0.5, w - 1, h - 1, h, h);
            g2.setColor(withAlpha(color, 30));
            g2.fill(shape);
            g2.setColor(withAlpha(color, 110));
            g2.draw(shape);

            g2.setColor(withAlpha(color, 70));
            g2.fill(new Ellipse2D.Double(10, h / 2.0 - 7, 14, 14));
            g2.setColor(color);
            g2.fill(new Ellipse2D.Double(14, h / 2.0 - 3, 6, 6));

            g2.setFont(getFont());
            FontMetrics fm = g2.getFontMetrics();
            g2.drawString(text, 32, (float) ((h - fm.getHeight()) / 2.0 + fm.getAscent()));
            g2.dispose();
        }
    }

    /** Translucent rounded panel used behind the lap list. */
    static class Card extends JPanel {

        private static final long serialVersionUID = 1L;

        Card() {
            setOpaque(false);
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = smooth(g);
            RoundRectangle2D shape = new RoundRectangle2D.Double(0.5, 0.5, getWidth() - 1, getHeight() - 1, 24, 24);
            g2.setPaint(new GradientPaint(0, 0, new Color(255, 255, 255, 18), 0, getHeight(), new Color(255, 255, 255, 8)));
            g2.fill(shape);
            g2.setColor(new Color(255, 255, 255, 30));
            g2.draw(shape);
            g2.dispose();
        }
    }

    // Column positions shared by the lap header and the lap rows
    static double splitRight(int width) {
        return width * 0.63;
    }

    static double totalRight(int width) {
        return width - 12;
    }

    /** Column titles above the lap list. */
    static class LapColumns extends JComponent {

        private static final long serialVersionUID = 1L;

        LapColumns() {
            setPreferredSize(new Dimension(0, 24));
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = smooth(g);
            g2.setFont(tracked(font(UI_FONT, Font.BOLD, 10), 0.2f));
            g2.setColor(MUTED);
            int w = getWidth();
            float base = 14;
            g2.drawString("LAP", 12, base);
            drawRight(g2, "SPLIT", splitRight(w), base);
            drawRight(g2, "TOTAL", totalRight(w), base);
            g2.setColor(new Color(255, 255, 255, 22));
            g2.fillRect(4, getHeight() - 1, w - 8, 1);
            g2.dispose();
        }
    }

    /** Transparent JList that shows a friendly message when empty. */
    static class LapList extends JList<LapRecord> {

        private static final long serialVersionUID = 1L;

        LapList(ListModel<LapRecord> model) {
            super(model);
            setOpaque(false);
            setFocusable(false);
            setFixedCellHeight(42);
            setCellRenderer(new LapRenderer());
            setSelectionModel(new NoSelection());
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            if (getModel().getSize() == 0) {
                Graphics2D g2 = smooth(g);
                Rectangle v = getVisibleRect();
                double cx = v.getCenterX();
                double cy = v.getCenterY();

                g2.setColor(new Color(255, 255, 255, 30));
                g2.setStroke(new BasicStroke(2f));
                g2.draw(new Ellipse2D.Double(cx - 18, cy - 52, 36, 36));
                g2.draw(new Line2D.Double(cx, cy - 34, cx, cy - 44));
                g2.draw(new Line2D.Double(cx, cy - 34, cx + 7, cy - 30));

                g2.setFont(font(UI_FONT, Font.BOLD, 14));
                g2.setColor(TEXT);
                drawCentered(g2, "No laps yet", cx, cy + 4);
                g2.setFont(font(UI_FONT, Font.PLAIN, 12));
                g2.setColor(MUTED);
                drawCentered(g2, "Press LAP (or L) while running", cx, cy + 24);
                g2.dispose();
            }
        }
    }

    /** Draws one lap row; fastest lap in green, slowest in red. */
    static class LapRenderer extends JComponent implements ListCellRenderer<LapRecord> {

        private static final long serialVersionUID = 1L;

        private transient LapRecord lap;
        private int kind;          // 0 normal, 1 fastest, 2 slowest
        private boolean striped;

        @Override
        public Component getListCellRendererComponent(JList<? extends LapRecord> list, LapRecord value,
                                                      int index, boolean isSelected, boolean cellHasFocus) {
            lap = value;
            striped = index % 2 == 0;
            kind = 0;

            ListModel<? extends LapRecord> model = list.getModel();
            if (model.getSize() >= 2) {
                long min = Long.MAX_VALUE;
                long max = Long.MIN_VALUE;
                for (int i = 0; i < model.getSize(); i++) {
                    long t = model.getElementAt(i).getLapTime();
                    min = Math.min(min, t);
                    max = Math.max(max, t);
                }
                if (min != max) {
                    if (value.getLapTime() == min) {
                        kind = 1;
                    } else if (value.getLapTime() == max) {
                        kind = 2;
                    }
                }
            }
            return this;
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = smooth(g);
            int w = getWidth();
            int h = getHeight();
            Color tag = kind == 1 ? GREEN : kind == 2 ? RED : null;

            RoundRectangle2D row = new RoundRectangle2D.Double(2, 3, w - 4, h - 6, 12, 12);
            if (tag != null) {
                g2.setColor(withAlpha(tag, 26));
                g2.fill(row);
                g2.setColor(tag);
                g2.fill(new RoundRectangle2D.Double(4, 11, 3, h - 22, 3, 3));
            } else if (striped) {
                g2.setColor(new Color(255, 255, 255, 9));
                g2.fill(row);
            }

            g2.setFont(font(UI_FONT, Font.BOLD, 13));
            FontMetrics fm = g2.getFontMetrics();
            float base = (float) ((h - fm.getHeight()) / 2.0 + fm.getAscent());

            g2.setColor(MUTED);
            g2.drawString(String.format("%02d", lap.getLapNumber()), 14, base);

            g2.setFont(font(MONO_FONT, Font.BOLD, 14));
            g2.setColor(tag != null ? tag : TEXT);
            drawRight(g2, StopwatchUtils.formatShort(lap.getLapTime()), splitRight(w), base);

            g2.setFont(font(MONO_FONT, Font.PLAIN, 13));
            g2.setColor(MUTED);
            drawRight(g2, StopwatchUtils.formatShort(lap.getTotalTime()), totalRight(w), base);

            g2.dispose();
        }
    }

    /** "● Fastest  ● Slowest" legend under the lap list. */
    static class Legend extends JComponent {

        private static final long serialVersionUID = 1L;

        Legend() {
            setPreferredSize(new Dimension(0, 20));
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = smooth(g);
            g2.setFont(font(UI_FONT, Font.PLAIN, 11));
            FontMetrics fm = g2.getFontMetrics();
            float base = (float) ((getHeight() - fm.getHeight()) / 2.0 + fm.getAscent());
            int x = 6;
            x = item(g2, x, base, GREEN, "Fastest", fm) + 16;
            item(g2, x, base, RED, "Slowest", fm);
            g2.dispose();
        }

        private int item(Graphics2D g2, int x, float base, Color c, String label, FontMetrics fm) {
            g2.setColor(c);
            g2.fill(new Ellipse2D.Double(x, getHeight() / 2.0 - 3.5, 7, 7));
            g2.setColor(MUTED);
            g2.drawString(label, x + 13, base);
            return x + 13 + fm.stringWidth(label);
        }
    }

    /** Footer showing keyboard shortcuts as little key caps. */
    static class KeyHints extends JComponent {

        private static final long serialVersionUID = 1L;

        private static final String[][] HINTS = {
                {"SPACE", "Start / Stop"}, {"L", "Lap"}, {"R", "Reset"}
        };

        KeyHints() {
            setPreferredSize(new Dimension(0, 26));
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = smooth(g);
            Font keyFont = font(UI_FONT, Font.BOLD, 10);
            Font labelFont = font(UI_FONT, Font.PLAIN, 12);
            FontMetrics kfm = g2.getFontMetrics(keyFont);
            FontMetrics lfm = g2.getFontMetrics(labelFont);

            int gap = 26;
            int total = 0;
            for (String[] hint : HINTS) {
                total += kfm.stringWidth(hint[0]) + 14 + 8 + lfm.stringWidth(hint[1]) + gap;
            }
            total -= gap;

            int h = getHeight();
            int x = (getWidth() - total) / 2;
            for (String[] hint : HINTS) {
                int kw = kfm.stringWidth(hint[0]) + 14;
                RoundRectangle2D cap = new RoundRectangle2D.Double(x, h / 2.0 - 10, kw, 20, 8, 8);
                g2.setColor(new Color(255, 255, 255, 16));
                g2.fill(cap);
                g2.setColor(new Color(255, 255, 255, 50));
                g2.draw(cap);

                g2.setFont(keyFont);
                g2.setColor(TEXT);
                g2.drawString(hint[0], x + 7, (float) ((h - kfm.getHeight()) / 2.0 + kfm.getAscent()));

                x += kw + 8;
                g2.setFont(labelFont);
                g2.setColor(MUTED);
                g2.drawString(hint[1], x, (float) ((h - lfm.getHeight()) / 2.0 + lfm.getAscent()));
                x += lfm.stringWidth(hint[1]) + gap;
            }
            g2.dispose();
        }
    }

    /** Thin rounded scrollbar without arrow buttons. */
    static class SlimScrollBarUI extends BasicScrollBarUI {

        @Override
        protected void paintTrack(Graphics g, JComponent c, Rectangle r) {
            // transparent track
        }

        @Override
        protected void paintThumb(Graphics g, JComponent c, Rectangle r) {
            if (r.isEmpty()) {
                return;
            }
            Graphics2D g2 = smooth(g);
            g2.setColor(new Color(255, 255, 255, isThumbRollover() ? 90 : 50));
            g2.fill(new RoundRectangle2D.Double(r.x + 2, r.y + 2, r.width - 4, r.height - 4, 6, 6));
            g2.dispose();
        }

        @Override
        protected JButton createDecreaseButton(int orientation) {
            return zeroButton();
        }

        @Override
        protected JButton createIncreaseButton(int orientation) {
            return zeroButton();
        }

        private static JButton zeroButton() {
            JButton b = new JButton();
            b.setPreferredSize(new Dimension(0, 0));
            return b;
        }
    }

    /** Selection model that never selects anything (rows are display-only). */
    static class NoSelection extends DefaultListSelectionModel {

        private static final long serialVersionUID = 1L;

        @Override
        public void setSelectionInterval(int a, int b) {
            // ignore
        }

        @Override
        public void addSelectionInterval(int a, int b) {
            // ignore
        }
    }

    /** Swing Action that runs a Runnable (used for keyboard shortcuts). */
    static class KeyAction extends AbstractAction {

        private static final long serialVersionUID = 1L;

        private final transient Runnable task;

        KeyAction(Runnable task) {
            this.task = task;
        }

        @Override
        public void actionPerformed(ActionEvent e) {
            task.run();
        }
    }

    // ================================================================== main

    private static Image createIcon() {
        int s = 64;
        BufferedImage img = new BufferedImage(s, s, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g2 = smooth(img.getGraphics());
        g2.setColor(BG_TOP);
        g2.fill(new Ellipse2D.Double(2, 2, s - 4, s - 4));
        g2.setStroke(new BasicStroke(7f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g2.setPaint(new GradientPaint(0, 0, ACCENT_A, s, s, ACCENT_B));
        g2.draw(new Arc2D.Double(9, 9, s - 18, s - 18, 90, -270, Arc2D.OPEN));
        g2.setColor(Color.WHITE);
        g2.setStroke(new BasicStroke(4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g2.draw(new Line2D.Double(s / 2.0, s / 2.0, s / 2.0, 20));
        g2.dispose();
        return img;
    }

    public static void main(String[] args) {

        System.setProperty("awt.useSystemAAFontSettings", "on");

        SwingUtilities.invokeLater(() -> {
            JFrame frame = new JFrame("Digital Stopwatch");
            StopwatchApplet app = new StopwatchApplet();
            app.init();

            frame.setContentPane(app);
            frame.setIconImage(createIcon());
            frame.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
            frame.addWindowListener(new WindowAdapter() {
                @Override
                public void windowClosed(WindowEvent e) {
                    app.destroy();
                    System.exit(0);
                }
            });

            frame.setSize(920, 580);
            frame.setMinimumSize(new Dimension(780, 500));
            frame.setLocationRelativeTo(null);
            frame.setVisible(true);
        });
    }
}
