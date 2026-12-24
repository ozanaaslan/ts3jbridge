package com.github.ozanaaslan.ts3jbridge.effects;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Rectangle;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.JToggleButton;
import javax.swing.Scrollable;
import javax.swing.SwingConstants;
import javax.swing.Timer;
import javax.swing.plaf.basic.BasicButtonUI;
import javax.swing.plaf.basic.BasicToggleButtonUI;

/** The window: one card for each effect, in the order the sound goes through them. */
final class RackPanel extends JPanel {

    private static final long serialVersionUID = 1L;

    private final transient EffectsModule.Target[] targets;
    private final transient Presets presets;
    private final transient EffectsModule.Trial trial;
    private final JPanel top = new JPanel(new BorderLayout(0, 10));
    private final JPanel cards = new Cards();
    private final JPanel bottom = new JPanel(new BorderLayout(0, 6));
    private final Bar before = new Bar("In");
    private final Bar after = new Bar("Out");
    private final Spectrum spectrum = new Spectrum();
    private final JPanel trialLine = new JPanel(new BorderLayout(8, 0));
    private final transient java.util.Map<Kind, JLabel> changes = new java.util.EnumMap<>(Kind.class);
    private String trialShown = "";
    private boolean offShown;
    private transient EffectsModule.Target target;

    RackPanel(EffectsModule.Target mine, EffectsModule.Target others, Presets presets, EffectsModule.Trial trial) {
        super(new BorderLayout(0, 10));
        targets = new EffectsModule.Target[] {mine, others};
        target = mine;
        this.presets = presets;
        this.trial = trial;
        trialLine.setOpaque(false);
        setBorder(BorderFactory.createEmptyBorder(12, 12, 10, 12));
        top.setOpaque(false);
        bottom.setOpaque(false);
        cards.setOpaque(false);
        cards.setLayout(new BoxLayout(cards, BoxLayout.Y_AXIS));
        JScrollPane scroll = new JScrollPane(cards, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED, JScrollPane.HORIZONTAL_SCROLLBAR_NEVER) {
            private static final long serialVersionUID = 1L;

            @Override
            public void updateUI() {
                super.updateUI();
                setBorder(BorderFactory.createEmptyBorder());
                Look.slimScrollBar(getVerticalScrollBar());
            }
        };
        scroll.setOpaque(false);
        scroll.getViewport().setOpaque(false);
        scroll.getVerticalScrollBar().setUnitIncrement(24);
        add(top, BorderLayout.NORTH);
        add(scroll, BorderLayout.CENTER);
        add(bottom, BorderLayout.SOUTH);
        JPanel meters = new JPanel();
        meters.setOpaque(false);
        meters.setLayout(new BoxLayout(meters, BoxLayout.Y_AXIS));
        trialLine.setAlignmentX(LEFT_ALIGNMENT);
        before.setAlignmentX(LEFT_ALIGNMENT);
        after.setAlignmentX(LEFT_ALIGNMENT);
        meters.add(trialLine);
        meters.add(Box.createVerticalStrut(8));
        meters.add(before);
        meters.add(Box.createVerticalStrut(4));
        meters.add(after);
        bottom.add(meters, BorderLayout.SOUTH);
        showTarget(mine);

        Timer timer = new Timer(50, e -> {
            if (isShowing()) {
                before.show(target.meter.before.take());
                after.show(target.meter.after.take());
                spectrum.show(target.meter);
                changes.forEach((kind, label) -> {
                    long db = Math.round(target.meter.change(kind));
                    String text = db == 0 || target.isOff() ? "" : (db > 0 ? "+" : "\u2212") + Math.abs(db) + " dB";
                    if (!text.equals(label.getText())) {
                        label.setText(text);
                    }
                });
                showTrial();
                if (offShown != target.isOff()) { // a hotkey
                    showTarget(target);
                }
            }
        });
        addHierarchyListener(e -> {
            if (isDisplayable()) {
                timer.start();
            } else {
                timer.stop();
            }
        });
    }

    void showTarget(EffectsModule.Target chosen) {
        target = chosen;
        target.meter.before.take(); // old peaks
        target.meter.after.take();
        offShown = target.isOff();
        top.removeAll();
        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        left.setOpaque(false);
        for (EffectsModule.Target t : targets) {
            left.add(new Look.Flat(t.label, t == target, () -> showTarget(t)));
            left.add(Box.createHorizontalStrut(6));
        }
        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        right.setOpaque(false);
        Look.Flat[] button = new Look.Flat[1];
        button[0] = new Look.Flat("Presets", false, () -> presetMenu(button[0]));
        right.add(button[0]);
        right.add(Box.createHorizontalStrut(12));
        Switch all = new Switch("All effects", !target.isOff(), on -> {
            target.setOff(!on);
            showTarget(target);
        });
        all.setToolTipText("All effects on or off, to compare");
        right.add(all);
        JPanel line = new JPanel(new BorderLayout());
        line.setOpaque(false);
        line.add(left, BorderLayout.WEST);
        line.add(right, BorderLayout.EAST);
        top.add(line, BorderLayout.NORTH);
        top.add(spectrum, BorderLayout.CENTER);
        trialShown = "";
        showTrial();
        endNaming();
        rebuild();
    }

    private void change(Chain chain) {
        target.set(chain, true);
        rebuild();
    }

    private void rebuild() {
        cards.removeAll();
        changes.clear();
        var steps = target.chain().steps();
        for (int i = 0; i < steps.size(); i++) {
            cards.add(new Card(steps.get(i), i > 0, i < steps.size() - 1));
            cards.add(Box.createVerticalStrut(8));
        }
        JPanel more = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0)) {
            private static final long serialVersionUID = 1L;

            @Override
            public Dimension getMaximumSize() {
                return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
            }
        };
        more.setOpaque(false);
        more.setAlignmentX(LEFT_ALIGNMENT);
        if (steps.size() < Kind.values().length) {
            Look.Flat[] button = new Look.Flat[1];
            button[0] = new Look.Flat("Add effect", steps.isEmpty(), () -> effectMenu(button[0]));
            more.add(button[0]);
        }
        if (steps.isEmpty()) {
            JLabel hint = new JLabel("or start with one of the presets");
            hint.setForeground(Look.quiet());
            more.add(Box.createHorizontalStrut(10));
            more.add(hint);
        }
        cards.add(more);
        revalidate();
        repaint();
    }

    private void effectMenu(JComponent at) {
        JPopupMenu menu = new JPopupMenu();
        for (Kind.Group group : Kind.Group.values()) {
            javax.swing.JMenu part = new javax.swing.JMenu(group.label);
            for (Kind kind : Kind.values()) {
                if (kind.group == group && !target.chain().has(kind)) {
                    part.add(kind.label).addActionListener(e -> change(target.chain().on(kind)));
                    part.getItem(part.getItemCount() - 1).setToolTipText(kind.help);
                }
            }
            part.setEnabled(part.getItemCount() > 0);
            menu.add(part);
        }
        menu.show(at, 0, at.getHeight() + 2);
    }

    // ---- trying it out

    /** Only for the own voice: a few recorded words, with and without the effects. */
    private void showTrial() {
        String now = target != targets[0] ? "none" : trial.isRecording() ? "recording" : trial.isReady() ? "ready" + trial.problem() : "empty";
        if (now.equals("recording") && trialShown.equals(now)) {
            ((JLabel) trialLine.getClientProperty("text")).setText(recordingText());
            return;
        }
        if (now.equals(trialShown)) {
            return;
        }
        trialShown = now;
        trialLine.removeAll();
        trialLine.setVisible(!now.equals("none"));
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        buttons.setOpaque(false);
        JLabel text = new JLabel();
        text.setForeground(Look.quiet());
        if (now.equals("recording")) {
            text.setText(recordingText());
            buttons.add(new Look.Flat("Cancel", false, trial::cancel));
        } else if (now.startsWith("ready")) {
            text.setText(trial.problem().isEmpty() ? "Only you hear this" : trial.problem());
            buttons.add(new Look.Flat("With effects", true, () -> play(target.chain())));
            buttons.add(Box.createHorizontalStrut(6));
            buttons.add(new Look.Flat("Without", false, () -> play(Chain.EMPTY)));
            buttons.add(Box.createHorizontalStrut(6));
            buttons.add(new Look.Flat("Record again", false, trial::record));
        } else {
            text.setText("Record " + EffectsModule.Trial.SECONDS + " seconds and hear yourself");
            buttons.add(new Look.Flat("Try it", false, trial::record));
        }
        trialLine.putClientProperty("text", text);
        trialLine.add(buttons, BorderLayout.WEST);
        trialLine.add(text, BorderLayout.CENTER);
        revalidate();
        repaint();
    }

    private String recordingText() {
        return trial.progress() == 0 ? "Waiting for your microphone (connect, and press push-to-talk if you use it)"
                : "Speak now, others do not hear it: " + Math.round(trial.progress() * 100) + " %";
    }

    /** Preparing takes a moment, so not in the window's thread. */
    private void play(Chain chain) {
        Thread thread = new Thread(() -> trial.play(chain), "effects-trial");
        thread.setDaemon(true);
        thread.start();
    }

    // ---- presets

    private void presetMenu(JComponent at) {
        JPopupMenu menu = new JPopupMenu();
        Presets.READY.forEach((name, chain) -> menu.add(name).addActionListener(e -> change(chain)));
        if (!presets.own().isEmpty()) {
            menu.addSeparator();
        }
        for (String name : presets.own()) {
            menu.add(name).addActionListener(e -> change(presets.get(name)));
        }
        menu.addSeparator();
        menu.add("Save as\u2026").addActionListener(e -> askName());
        if (!presets.own().isEmpty()) {
            javax.swing.JMenu remove = new javax.swing.JMenu("Remove");
            presets.own().forEach(name -> remove.add(name).addActionListener(e -> presets.remove(name)));
            menu.add(remove);
        }
        menu.addSeparator();
        menu.add("Copy as text, to send to somebody").addActionListener(e -> {
            var text = new java.awt.datatransfer.StringSelection(target.chain().save());
            getToolkit().getSystemClipboard().setContents(text, null);
        });
        menu.add("Paste from text").addActionListener(e -> paste());
        menu.show(at, at.getWidth() - menu.getPreferredSize().width, at.getHeight() + 2);
    }

    private void paste() {
        try {
            Object text = getToolkit().getSystemClipboard().getData(java.awt.datatransfer.DataFlavor.stringFlavor);
            Chain chain = Chain.restore(String.valueOf(text));
            if (!chain.steps().isEmpty()) { // otherwise it was something else
                change(chain);
                return;
            }
        } catch (java.awt.datatransfer.UnsupportedFlavorException | java.io.IOException | IllegalStateException nothing) {
            // the same as no effects
        }
        getToolkit().beep();
    }

    /** A line at the bottom instead of a dialog. */
    void askName() {
        endNaming();
        JTextField name = new JTextField();
        name.setBorder(new Look.FieldBorder());
        name.setToolTipText("A name for this preset");
        JLabel label = new JLabel("Name");
        Runnable save = () -> {
            if (presets.save(name.getText(), target.chain())) {
                endNaming();
            } else {
                label.setText(name.getText().isBlank() ? "Name" : "This name is taken");
                name.requestFocusInWindow();
            }
        };
        name.addActionListener(e -> save.run());
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        buttons.setOpaque(false);
        buttons.add(new Look.Flat("Cancel", false, this::endNaming));
        buttons.add(new Look.Flat("Save", true, save));
        JPanel line = new JPanel(new BorderLayout(8, 0));
        line.setOpaque(false);
        line.add(label, BorderLayout.WEST);
        line.add(name, BorderLayout.CENTER);
        line.add(buttons, BorderLayout.EAST);
        bottom.add(line, BorderLayout.NORTH);
        revalidate();
        repaint();
        name.requestFocusInWindow();
    }

    private void endNaming() {
        if (((BorderLayout) bottom.getLayout()).getLayoutComponent(BorderLayout.NORTH) instanceof JComponent line) {
            bottom.remove(line);
            revalidate();
            repaint();
        }
    }

    // ---- parts

    /** As wide as the window, as high as needed. */
    private static final class Cards extends JPanel implements Scrollable {
        private static final long serialVersionUID = 1L;

        @Override
        public Dimension getPreferredScrollableViewportSize() {
            return getPreferredSize();
        }

        @Override
        public int getScrollableUnitIncrement(Rectangle visible, int orientation, int direction) {
            return 24;
        }

        @Override
        public int getScrollableBlockIncrement(Rectangle visible, int orientation, int direction) {
            return visible.height - 24;
        }

        @Override
        public boolean getScrollableTracksViewportWidth() {
            return true;
        }

        @Override
        public boolean getScrollableTracksViewportHeight() {
            return false;
        }
    }

    private final class Card extends JPanel {
        private static final long serialVersionUID = 1L;

        Card(Chain.Step step, boolean up, boolean down) {
            super(new BorderLayout(0, 8));
            Kind kind = step.kind();
            setOpaque(false);
            setBorder(BorderFactory.createEmptyBorder(8, 12, 8, 8));
            setAlignmentX(LEFT_ALIGNMENT);

            JPanel head = new JPanel(new BorderLayout(10, 0));
            head.setOpaque(false);
            head.add(new Switch(kind.label, step.on(), on -> change(target.chain().with(target.chain().step(kind).with(on)))), BorderLayout.WEST);
            JLabel title = new JLabel(kind.label);
            title.setFont(Look.bold(title));
            JLabel help = new JLabel(kind.help);
            help.setFont(Look.small(help));
            help.setForeground(Look.quiet());
            JPanel words = new JPanel(new BorderLayout(10, 0));
            words.setOpaque(false);
            words.add(title, BorderLayout.WEST);
            words.add(help, BorderLayout.CENTER);
            JLabel difference = new JLabel("", SwingConstants.RIGHT);
            difference.setFont(Look.small(difference));
            difference.setForeground(Look.quiet());
            difference.setToolTipText("How much louder or quieter this effect makes it right now");
            words.add(difference, BorderLayout.EAST);
            if (step.on()) {
                changes.put(kind, difference);
            }
            head.add(words, BorderLayout.CENTER);
            JPanel arrows = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
            arrows.setOpaque(false);
            arrows.add(new Arrow(Arrow.UP, "Move " + kind.label + " up", up, () -> change(target.chain().move(kind, -1))));
            arrows.add(new Arrow(Arrow.DOWN, "Move " + kind.label + " down", down, () -> change(target.chain().move(kind, 1))));
            arrows.add(new Arrow(Arrow.CROSS, "Remove " + kind.label, true, () -> change(target.chain().without(kind))));
            head.add(arrows, BorderLayout.EAST);
            add(head, BorderLayout.NORTH);
            if (step.on()) {
                add(kind == Kind.EQUALIZER ? bands(step) : sliders(step), BorderLayout.CENTER);
            }
        }

        private void moved(Kind kind, int index, Look.Slim slider) {
            Chain now = target.chain();
            if (now.has(kind)) {
                target.set(now.with(now.step(kind).with(index, slider.getValue())), !slider.getValueIsAdjusting());
            }
        }

        /** The equalizer: one upright slider for each band. */
        private JPanel bands(Chain.Step step) {
            JPanel row = new JPanel(new java.awt.GridLayout(1, 0));
            row.setOpaque(false);
            for (int i = 0; i < step.values().size(); i++) {
                int index = i;
                Kind.Value v = step.kind().values.get(i);
                JLabel number = new JLabel(signed(step.values().get(i)), SwingConstants.CENTER);
                number.setFont(Look.small(number));
                JLabel name = new JLabel(v.label(), SwingConstants.CENTER);
                name.setFont(Look.small(name));
                name.setForeground(Look.quiet());
                Look.Slim slider = new Look.Slim(javax.swing.JSlider.VERTICAL, v.min(), v.max(), step.values().get(i));
                slider.getAccessibleContext().setAccessibleName("Equalizer: " + v.label() + " Hz");
                slider.setToolTipText(v.label() + " Hz, double-click for 0");
                slider.addChangeListener(e -> {
                    number.setText(signed(slider.getValue()));
                    moved(step.kind(), index, slider);
                });
                slider.addMouseListener(new java.awt.event.MouseAdapter() {
                    @Override
                    public void mouseClicked(java.awt.event.MouseEvent e) {
                        if (e.getClickCount() == 2) {
                            slider.setValue(0);
                        }
                    }
                });
                JPanel band = new JPanel(new BorderLayout());
                band.setOpaque(false);
                band.add(number, BorderLayout.NORTH);
                band.add(slider, BorderLayout.CENTER);
                band.add(name, BorderLayout.SOUTH);
                row.add(band);
            }
            return row;
        }

        private JPanel sliders(Chain.Step step) {
            JPanel grid = new JPanel(new GridBagLayout());
            grid.setOpaque(false);
            var metrics = getFontMetrics(getFont());
            int widest = step.kind().values.stream().mapToInt(v -> metrics.stringWidth(v.label())).max().orElse(0);
            for (int i = 0; i < step.values().size(); i++) {
                int index = i;
                Kind.Value v = step.kind().values.get(i);
                JLabel number = new JLabel(text(v, step.values().get(i)), SwingConstants.RIGHT);
                number.setPreferredSize(new Dimension(number.getFontMetrics(number.getFont()).stringWidth("1000 ms+"), number.getPreferredSize().height));
                JLabel name = new JLabel(v.label());
                name.setPreferredSize(new Dimension(widest + 12, name.getPreferredSize().height));
                Look.Slim slider = new Look.Slim(v.min(), v.max(), step.values().get(i));
                slider.getAccessibleContext().setAccessibleName(step.kind().label + ": " + v.label());
                slider.addChangeListener(e -> {
                    number.setText(text(v, slider.getValue()));
                    moved(step.kind(), index, slider);
                });
                grid.add(name, new GridBagConstraints(0, i, 1, 1, 0, 0, GridBagConstraints.WEST, GridBagConstraints.NONE, new Insets(1, 0, 1, 8), 0, 0));
                grid.add(slider, new GridBagConstraints(1, i, 1, 1, 1, 0, GridBagConstraints.CENTER, GridBagConstraints.HORIZONTAL, new Insets(1, 0, 1, 8), 0, 0));
                grid.add(number, new GridBagConstraints(2, i, 1, 1, 0, 0, GridBagConstraints.EAST, GridBagConstraints.NONE, new Insets(1, 0, 1, 6), 0, 0));
            }
            return grid;
        }

        @Override
        public Dimension getMaximumSize() {
            return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = Look.smooth(g);
            g2.setColor(Look.card());
            g2.fill(Look.round(0, 0, getWidth(), getHeight(), Look.CORNER));
            Look.ring(g2, this, Look.line(), 1, Look.CORNER);
            g2.dispose();
        }
    }

    static String text(Kind.Value v, int value) {
        return value + " " + v.unit();
    }

    private static String signed(int value) {
        return value > 0 ? "+" + value : value < 0 ? "\u2212" + -value : "0";
    }

    private static final class Switch extends JToggleButton {
        private static final long serialVersionUID = 1L;

        Switch(String name, boolean on, java.util.function.Consumer<Boolean> changed) {
            super("", on);
            getAccessibleContext().setAccessibleName(name);
            setOpaque(false);
            setContentAreaFilled(false);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            addActionListener(e -> changed.accept(isSelected()));
        }

        @Override
        public void updateUI() {
            setUI(new BasicToggleButtonUI());
            setBorder(BorderFactory.createEmptyBorder());
        }

        @Override
        public Dimension getPreferredSize() {
            return new Dimension(30, 18);
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = Look.smooth(g);
            double y = (getHeight() - 16) / 2.0;
            g2.setColor(isSelected() ? Look.highlight() : Look.mix(Look.card(), Look.text(), 0.3));
            g2.fill(Look.round(0.5, y, 29, 16, 16));
            g2.setColor(Color.WHITE);
            g2.fill(new Ellipse2D.Double(isSelected() ? 15.5 : 2.5, y + 2, 12, 12));
            if (isFocusOwner() || Look.plain()) {
                g2.setColor(Look.text());
                g2.draw(Look.round(0.5, y, 29, 16, 16));
            }
            g2.dispose();
        }
    }

    private static final class Arrow extends JButton {
        private static final long serialVersionUID = 1L;
        static final int UP = 0;
        static final int DOWN = 1;
        static final int CROSS = 2;
        private final int shape;

        Arrow(int shape, String name, boolean enabled, Runnable action) {
            this.shape = shape;
            setToolTipText(name);
            getAccessibleContext().setAccessibleName(name);
            setEnabled(enabled);
            setOpaque(false);
            setContentAreaFilled(false);
            setRolloverEnabled(true);
            addActionListener(e -> action.run());
        }

        @Override
        public void updateUI() {
            setUI(new BasicButtonUI());
            setBorder(BorderFactory.createEmptyBorder());
        }

        @Override
        public Dimension getPreferredSize() {
            return new Dimension(22, 18);
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = Look.smooth(g);
            g2.setColor(!isEnabled() ? Look.line() : getModel().isRollover() || isFocusOwner() ? Look.text() : Look.quiet());
            double x = getWidth() / 2.0;
            double y = getHeight() / 2.0;
            double d = shape == UP ? 2 : -2;
            Path2D line = new Path2D.Double();
            if (shape == CROSS) {
                line.moveTo(x - 3.5, y - 3.5);
                line.lineTo(x + 3.5, y + 3.5);
                line.moveTo(x + 3.5, y - 3.5);
                line.lineTo(x - 3.5, y + 3.5);
            } else {
                line.moveTo(x - 4, y + d);
                line.lineTo(x, y - d);
                line.lineTo(x + 4, y + d);
            }
            g2.setStroke(new java.awt.BasicStroke(1.6f, java.awt.BasicStroke.CAP_ROUND, java.awt.BasicStroke.JOIN_ROUND));
            g2.draw(line);
            g2.dispose();
        }
    }

    /** A level from -60 to 0 dB. */
    private static final class Bar extends JComponent {
        private static final long serialVersionUID = 1L;
        private final String name;
        private double shown = -120;

        Bar(String name) {
            this.name = name;
        }

        void show(double db) {
            double next = Math.max(db, shown - 2.5); // falls slowly, 50 dB per second
            if (Math.abs(next - shown) > 0.05 && (next > -62 || shown > -62)) {
                repaint();
            }
            shown = Math.max(-120, next);
        }

        @Override
        public Dimension getPreferredSize() {
            return new Dimension(200, 14);
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = Look.smooth(g);
            g2.setFont(Look.small(this));
            var metrics = g2.getFontMetrics();
            int left = metrics.stringWidth("Out") + 8;
            int right = metrics.stringWidth("-00 dB") + 8;
            int base = (getHeight() + metrics.getAscent() - metrics.getDescent()) / 2;
            double width = getWidth() - left - right;
            g2.setColor(Look.quiet());
            g2.drawString(name, 0, base);
            String number = shown < -60 ? "\u2013" : Math.round(shown) + " dB";
            g2.drawString(number, getWidth() - metrics.stringWidth(number), base);
            double y = getHeight() / 2.0 - 2;
            g2.setColor(Look.line());
            g2.fill(new Rectangle2D.Double(left, y, width, 4));
            g2.setColor(shown > -0.5 ? new Color(0xB4544F) : Look.highlight()); // red: too loud, it gets cut off
            g2.fill(new Rectangle2D.Double(left, y, width * Math.max(0, Math.min(1, (shown + 60) / 60)), 4));
            g2.dispose();
        }
    }
}
