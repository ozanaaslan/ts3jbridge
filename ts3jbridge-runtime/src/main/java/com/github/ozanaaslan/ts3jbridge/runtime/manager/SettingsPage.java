package com.github.ozanaaslan.ts3jbridge.runtime.manager;

import com.github.ozanaaslan.ts3jbridge.runtime.module.SettingsImpl;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.util.function.Consumer;
import javax.swing.BorderFactory;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTextField;
import javax.swing.SpinnerNumberModel;
import javax.swing.Timer;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

/** The options of the selected module. Changes count at once, there is no "save". */
final class SettingsPage extends JPanel {

    private static final long serialVersionUID = 1L;
    private static final int TYPING_PAUSE_MS = 500;

    private final transient Consumer<String> status;
    private transient SettingsImpl shown;
    private int shownVersion;
    private transient Runnable unsavedText = () -> {};

    SettingsPage(Consumer<String> status) {
        super(new BorderLayout());
        this.status = status;
    }

    /** EDT. Draws the page again only if something changed, so that typing is not interrupted. */
    void show(SettingsImpl settings) {
        if (settings == shown && (settings == null || settings.version() == shownVersion)) {
            return;
        }
        unsavedText.run();
        unsavedText = () -> {};
        shown = settings;
        removeAll();
        if (settings != null) {
            shownVersion = settings.version();
            JPanel form = new JPanel(new GridBagLayout());
            form.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
            int row = 0;
            for (SettingsImpl.Item<?> item : settings.items()) {
                row = add(form, item, row);
            }
            JPanel top = new JPanel(new BorderLayout());
            top.add(form, BorderLayout.NORTH);
            JScrollPane scroll = new JScrollPane(top);
            scroll.setBorder(null);
            scroll.getVerticalScrollBar().setUnitIncrement(16);
            add(scroll, BorderLayout.CENTER);
        }
        revalidate();
        repaint();
    }

    private int add(JPanel form, SettingsImpl.Item<?> item, int row) {
        JComponent field = field(item);
        GridBagConstraints c = new GridBagConstraints();
        c.gridy = row;
        c.insets = new Insets(4, 4, 0, 8);
        c.anchor = GridBagConstraints.LINE_START;
        if (item.kind() != SettingsImpl.Kind.CHECK) {
            JLabel label = new JLabel(item.label());
            label.putClientProperty("html.disable", Boolean.TRUE);
            label.setLabelFor(field);
            c.gridx = 0;
            form.add(label, c);
        }
        c.gridx = 1;
        c.weightx = 1;
        if (item.kind() == SettingsImpl.Kind.TEXT) {
            c.fill = GridBagConstraints.HORIZONTAL;
        }
        form.add(field, c);
        if (!item.help().isBlank()) {
            JLabel help = new JLabel(item.help());
            help.putClientProperty("html.disable", Boolean.TRUE);
            help.setForeground(Color.GRAY);
            field.getAccessibleContext().setAccessibleDescription(item.help());
            c.gridy = ++row;
            c.insets = new Insets(0, 4, 4, 8);
            form.add(help, c);
        }
        return row + 1;
    }

    private JComponent field(SettingsImpl.Item<?> item) {
        return switch (item.kind()) {
            case CHECK -> {
                JCheckBox box = new JCheckBox(item.label(), (Boolean) item.get());
                box.putClientProperty("html.disable", Boolean.TRUE);
                box.addActionListener(e -> change(item, box.isSelected()));
                yield box;
            }
            case NUMBER -> {
                JSpinner spinner = new JSpinner(new SpinnerNumberModel((int) (Integer) item.get(), item.min(), item.max(), 1));
                spinner.addChangeListener(e -> change(item, spinner.getValue()));
                spinner.setToolTipText(item.min() + " to " + item.max());
                yield spinner;
            }
            case CHOICE -> {
                JComboBox<String> box = new JComboBox<>(item.options().toArray(String[]::new));
                box.setSelectedItem(item.get());
                box.addActionListener(e -> change(item, box.getSelectedItem()));
                yield box;
            }
            case TEXT -> textField(item);
        };
    }

    private JTextField textField(SettingsImpl.Item<?> item) {
        JTextField field = new JTextField((String) item.get(), 24);
        field.setMinimumSize(new Dimension(120, field.getPreferredSize().height));
        boolean[] typed = {false}; // the timer does not tell: it counts as stopped before its action has run
        Runnable save = () -> {
            if (typed[0]) {
                typed[0] = false;
                change(item, field.getText());
            }
        };
        Timer pause = new Timer(TYPING_PAUSE_MS, e -> save.run());
        pause.setRepeats(false);
        field.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                typed[0] = true;
                pause.restart();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                typed[0] = true;
                pause.restart();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                // only styles
            }
        });
        Runnable before = unsavedText;
        unsavedText = () -> {
            before.run();
            pause.stop();
            save.run();
        };
        return field;
    }

    private void change(SettingsImpl.Item<?> item, Object value) {
        try {
            if (item.change(value)) {
                status.accept("Saved: " + item.label());
            }
        } catch (RuntimeException e) {
            status.accept("Not saved: " + e.getMessage());
        }
    }
}
