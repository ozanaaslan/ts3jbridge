package com.github.ozanaaslan.ts3jbridge.runtime.manager;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import com.github.ozanaaslan.ts3jbridge.api.settings.Setting;
import com.github.ozanaaslan.ts3jbridge.runtime.module.SettingsImpl;
import com.github.ozanaaslan.ts3jbridge.runtime.module.TestSettings;
import java.awt.Component;
import java.awt.Container;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JSpinner;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SettingsPageTest {

    @TempDir
    Path folder;

    private static <T extends Component> T find(Container in, Class<T> type) {
        for (Component c : in.getComponents()) {
            if (c.getClass() == type) {
                return type.cast(c);
            }
            T inside = c instanceof Container box ? find(box, type) : null;
            if (inside != null) {
                return inside;
            }
        }
        return null;
    }

    private static void layout(Component c) {
        c.doLayout();
        if (c instanceof Container box) {
            for (Component child : box.getComponents()) {
                layout(child);
            }
        }
    }

    @Test
    void changesAreSavedAtOnce() throws Exception {
        SettingsImpl settings = TestSettings.in(folder);
        Setting<Boolean> on = settings.check("on", "Greet people who join", true);
        Setting<String> text = settings.text("text", "Greeting", "Hello!").help("The name is added at the end.");
        Setting<Integer> pause = settings.number("pause", "Pause in seconds", 5, 0, 60);
        Setting<String> where = settings.choice("where", "Where", "Only for me", "Only for me", "Private message");
        List<String> status = new ArrayList<>();
        SwingUtilities.invokeAndWait(() -> {
            SettingsPage page = new SettingsPage(status::add);
            page.show(settings);
            find(page, JCheckBox.class).doClick();
            find(page, JSpinner.class).setValue(6);
            find(page, JComboBox.class).setSelectedIndex(1);
            JTextField field = find(page, JTextField.class);
            field.setText("Hi");
            page.show(settings);
            assertSame(field, find(page, JTextField.class), "not drawn again while the user works on it");

            page.setSize(520, 220);
            layout(page);
            BufferedImage image = new BufferedImage(520, 220, BufferedImage.TYPE_INT_RGB);
            page.paint(image.createGraphics());
            try {
                javax.imageio.ImageIO.write(image, "png", Path.of("target", "settings-page.png").toFile());
            } catch (java.io.IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
            try {
                Thread.sleep(1500); // a slow computer: the pause after typing is over, but its event still waits
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
            page.show(null); // the user picks another module right after typing
        });
        assertEquals(List.of(false, "Hi", 6, "Private message"), List.of(on.get(), text.get(), pause.get(), where.get()));
        assertEquals(4, status.size(), status.toString());
        SettingsImpl next = TestSettings.in(folder);
        assertEquals("Hi", next.text("text", "Greeting", "Hello!").get());
    }
}
