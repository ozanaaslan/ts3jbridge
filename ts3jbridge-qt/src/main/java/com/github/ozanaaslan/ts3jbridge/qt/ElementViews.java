package com.github.ozanaaslan.ts3jbridge.qt;

import com.github.ozanaaslan.ts3jbridge.api.widget.Element;
import com.github.ozanaaslan.ts3jbridge.runtime.widget.WidgetRegistry.Slot;
import io.qt.core.Qt;
import io.qt.gui.QFont;
import io.qt.gui.QPixmap;
import io.qt.widgets.QAbstractItemView;
import io.qt.widgets.QBoxLayout;
import io.qt.widgets.QCheckBox;
import io.qt.widgets.QComboBox;
import io.qt.widgets.QFrame;
import io.qt.widgets.QHBoxLayout;
import io.qt.widgets.QLabel;
import io.qt.widgets.QLineEdit;
import io.qt.widgets.QListWidget;
import io.qt.widgets.QProgressBar;
import io.qt.widgets.QPushButton;
import io.qt.widgets.QSizePolicy;
import io.qt.widgets.QSlider;
import io.qt.widgets.QVBoxLayout;
import io.qt.widgets.QWidget;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Turns {@link Element}s into Qt widgets. A new description changes the existing widgets where the
 * kind of element is the same, so that a text field keeps its text and a slider the mouse. UI thread.
 */
final class ElementViews {

    private ElementViews() {}

    abstract static class View {
        final Slot slot;
        QWidget widget;

        View(Slot slot) {
            this.slot = slot;
        }

        /** Shows {@code e} if this view can; false: a new view is needed. */
        abstract boolean show(Element e);
    }

    static View create(Slot slot, Element e) {
        View v = switch (e) {
            case Element.Text t -> new TextView(slot);
            case Element.Button b -> new ButtonView(slot);
            case Element.Image i -> new ImageView(slot);
            case Element.Picture p -> new ImageView(slot);
            case Element.Items i -> new ItemsView(slot);
            case Element.Slider s -> new SliderView(slot);
            case Element.Check c -> new CheckView(slot);
            case Element.Choice c -> new ChoiceView(slot);
            case Element.Input i -> new InputView(slot);
            case Element.Bar b -> new BarView(slot);
            case Element.Line l -> new LineView(slot);
            case Element.Row r -> new BoxView(slot, true);
            case Element.Column c -> new BoxView(slot, false);
        };
        v.show(e);
        return v;
    }

    private static String plain(String s) {
        return s == null ? "" : s;
    }

    private static final class TextView extends View {
        private final QLabel label = new QLabel();
        private Element.Style style;

        TextView(Slot slot) {
            super(slot);
            widget = label;
            label.setTextFormat(Qt.TextFormat.PlainText); // names may contain anything
            label.setWordWrap(true);
            // Without this a long word would force the info area to be wide.
            label.setSizePolicy(QSizePolicy.Policy.Ignored, QSizePolicy.Policy.Preferred);
        }

        @Override
        boolean show(Element e) {
            if (!(e instanceof Element.Text t)) {
                return false;
            }
            if (t.style() != style) {
                style = t.style();
                QFont font = new QFont(io.qt.widgets.QApplication.font());
                double size = font.pointSizeF() > 0 ? font.pointSizeF() : 9;
                font.setBold(style == Element.Style.TITLE || style == Element.Style.BOLD);
                font.setPointSizeF(style == Element.Style.TITLE ? size * 1.3 : style == Element.Style.SMALL ? size * 0.88 : size);
                label.setFont(font);
            }
            if (!label.text().equals(plain(t.text()))) {
                label.setText(plain(t.text()));
            }
            return true;
        }
    }

    private static final class ButtonView extends View {
        private final QPushButton button = new QPushButton();
        private Element.Button current;

        ButtonView(Slot slot) {
            super(slot);
            widget = button;
            button.setMinimumWidth(10);
            button.clicked.connect(Slots.run(() -> slot.perform(current.onClick())));
        }

        @Override
        boolean show(Element e) {
            if (!(e instanceof Element.Button b)) {
                return false;
            }
            current = b;
            String text = plain(b.text()).replace("&", "&&");
            if (!button.text().equals(text)) {
                button.setText(text);
            }
            return true;
        }
    }

    private static final class ImageView extends View {
        private final QLabel label = new QLabel();
        private String loaded = "";
        private Element.Picture drawn;

        ImageView(Slot slot) {
            super(slot);
            widget = label;
            label.setAlignment(Qt.AlignmentFlag.AlignCenter);
            label.setSizePolicy(QSizePolicy.Policy.Ignored, QSizePolicy.Policy.Fixed);
        }

        @Override
        boolean show(Element e) {
            if (e instanceof Element.Picture p) {
                if (drawn == null || drawn.picture() != p.picture() || drawn.height() != p.height()) {
                    drawn = p;
                    loaded = "";
                    draw(pixmap(p.picture()), p.height());
                }
                return true;
            }
            if (!(e instanceof Element.Image i)) {
                return false;
            }
            drawn = null;
            long changed = 0;
            try {
                changed = Files.getLastModifiedTime(i.file()).toMillis();
            } catch (java.io.IOException missing) {
                // shown as missing below
            }
            String key = i.file() + "|" + i.height() + "|" + changed;
            if (!key.equals(loaded)) {
                loaded = key;
                QPixmap picture = new QPixmap(i.file().toString());
                if (picture.isNull()) {
                    label.setText("No picture " + i.file().getFileName());
                } else {
                    draw(picture, i.height());
                }
            }
            return true;
        }

        private void draw(QPixmap picture, int most) {
            int height = Math.max(1, Math.min(most, 2000));
            label.setPixmap(picture.height() > height ? picture.scaledToHeight(height, Qt.TransformationMode.SmoothTransformation) : picture);
        }

        private static QPixmap pixmap(java.awt.image.BufferedImage picture) {
            java.awt.image.BufferedImage plain = new java.awt.image.BufferedImage(picture.getWidth(), picture.getHeight(), java.awt.image.BufferedImage.TYPE_INT_RGB);
            java.awt.Graphics2D g = plain.createGraphics();
            g.drawImage(picture, 0, 0, null);
            g.dispose();
            java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
            try {
                javax.imageio.ImageIO.write(plain, "bmp", bytes);
            } catch (java.io.IOException impossible) {
                throw new java.io.UncheckedIOException(impossible);
            }
            QPixmap made = new QPixmap();
            made.loadFromData(bytes.toByteArray());
            return made;
        }
    }

    private static final class ItemsView extends View {
        private static final int MAX_VISIBLE = 8;
        private final QListWidget list = new QListWidget();
        private Element.Items current;

        ItemsView(Slot slot) {
            super(slot);
            widget = list;
            list.setMinimumWidth(10);
            list.setEditTriggers(QAbstractItemView.EditTrigger.NoEditTriggers);
            list.setSizePolicy(QSizePolicy.Policy.Ignored, QSizePolicy.Policy.Fixed);
            list.itemClicked.connect(Slots.accept(item -> {
                int index = list.row(item);
                Element.Items now = current;
                if (index >= 0 && now.onClick() != null) {
                    slot.perform(() -> now.onClick().accept(index));
                }
            }));
        }

        @Override
        boolean show(Element e) {
            if (!(e instanceof Element.Items i)) {
                return false;
            }
            if (current == null || !current.items().equals(i.items())) {
                int selected = list.currentRow();
                list.clear();
                for (String s : i.items()) {
                    list.addItem(s);
                }
                if (selected >= 0 && selected < i.items().size()) {
                    list.setCurrentRow(selected);
                }
                int rowHeight = i.items().isEmpty() ? list.fontMetrics().height() + 4 : Math.max(8, list.sizeHintForRow(0));
                list.setFixedHeight(rowHeight * Math.max(1, Math.min(MAX_VISIBLE, i.items().size())) + 2 * list.frameWidth() + 2);
            }
            current = i;
            return true;
        }
    }

    private static final class SliderView extends View {
        private static final int STEPS = 1000;
        private final QWidget box = new QWidget();
        private final QLabel label = new QLabel();
        private final QSlider slider = new QSlider(Qt.Orientation.Horizontal);
        private final AtomicReference<Double> latest = new AtomicReference<>();
        private Element.Slider current;

        SliderView(Slot slot) {
            super(slot);
            widget = box;
            QVBoxLayout layout = new QVBoxLayout(box);
            layout.setContentsMargins(0, 0, 0, 0);
            layout.setSpacing(1);
            label.setTextFormat(Qt.TextFormat.PlainText);
            label.setSizePolicy(QSizePolicy.Policy.Ignored, QSizePolicy.Policy.Preferred);
            slider.setRange(0, STEPS);
            slider.setMinimumWidth(10);
            layout.addWidget(label);
            layout.addWidget(slider);
            slider.valueChanged.connect(Slots.<Integer>accept(v -> {
                Element.Slider now = current;
                // Dragging sends many values: only the newest one waiting is delivered.
                if (latest.getAndSet(now.min() + (now.max() - now.min()) * v / STEPS) == null) {
                    slot.perform(() -> now.onChange().accept(latest.getAndSet(null)));
                }
            }));
        }

        @Override
        boolean show(Element e) {
            if (!(e instanceof Element.Slider s)) {
                return false;
            }
            current = s;
            label.setText(plain(s.label()));
            label.setVisible(!plain(s.label()).isEmpty());
            if (!slider.isSliderDown() && latest.get() == null) {
                slider.blockSignals(true);
                slider.setValue((int) Math.round((s.value() - s.min()) / (s.max() - s.min()) * STEPS));
                slider.blockSignals(false);
            }
            return true;
        }
    }

    private static final class CheckView extends View {
        private final QCheckBox check = new QCheckBox();
        private Element.Check current;

        CheckView(Slot slot) {
            super(slot);
            widget = check;
            check.setMinimumWidth(10);
            check.clicked.connect(Slots.run(() -> {
                Element.Check now = current;
                boolean on = check.isChecked();
                slot.perform(() -> now.onChange().accept(on));
            }));
        }

        @Override
        boolean show(Element e) {
            if (!(e instanceof Element.Check c)) {
                return false;
            }
            current = c;
            check.setText(plain(c.label()).replace("&", "&&"));
            check.setChecked(c.checked()); // emits no click
            return true;
        }
    }

    private static final class ChoiceView extends View {
        private final QComboBox box = new QComboBox();
        private Element.Choice current;

        ChoiceView(Slot slot) {
            super(slot);
            widget = box;
            box.setMinimumWidth(10);
            box.setSizePolicy(QSizePolicy.Policy.Ignored, QSizePolicy.Policy.Fixed); // long names must not make the info area wide
            box.textActivated.connect(Slots.<String>accept(text -> {
                Element.Choice now = current;
                if (now.onChoose() != null) {
                    slot.perform(() -> now.onChoose().accept(text));
                }
            }));
        }

        @Override
        boolean show(Element e) {
            if (!(e instanceof Element.Choice c)) {
                return false;
            }
            if (current == null || !current.options().equals(c.options())) {
                box.clear();
                box.addItems(c.options());
            }
            current = c;
            box.setEnabled(c.onChoose() != null);
            int index = c.options().indexOf(c.chosen());
            if (box.currentIndex() != index && !box.view().isVisible()) { // not while the user is choosing
                box.setCurrentIndex(index);
            }
            return true;
        }
    }

    private static final class InputView extends View {
        private final QLineEdit line = new QLineEdit();
        private Element.Input current;

        InputView(Slot slot) {
            super(slot);
            widget = line;
            line.setMinimumWidth(10);
            line.returnPressed.connect(Slots.run(() -> {
                Element.Input now = current;
                String text = line.text();
                line.clear();
                slot.perform(() -> now.onEnter().accept(text));
            }));
        }

        @Override
        boolean show(Element e) {
            if (!(e instanceof Element.Input i)) {
                return false;
            }
            current = i;
            line.setPlaceholderText(plain(i.hint()));
            return true;
        }
    }

    private static final class BarView extends View {
        private final QProgressBar bar = new QProgressBar();

        BarView(Slot slot) {
            super(slot);
            widget = bar;
            bar.setRange(0, 1000);
            bar.setMinimumWidth(10);
        }

        @Override
        boolean show(Element e) {
            if (!(e instanceof Element.Bar b)) {
                return false;
            }
            bar.setFormat(plain(b.label()).replaceAll("%(?=[pvm])", "%\u200B")); // Qt would put numbers there, and knows no escape
            bar.setValue((int) Math.round(Math.max(0, Math.min(1, b.value())) * 1000));
            return true;
        }
    }

    private static final class LineView extends View {
        LineView(Slot slot) {
            super(slot);
            QFrame line = new QFrame();
            line.setFrameShape(QFrame.Shape.HLine);
            line.setFrameShadow(QFrame.Shadow.Sunken);
            widget = line;
        }

        @Override
        boolean show(Element e) {
            return e instanceof Element.Line;
        }
    }

    private static final class BoxView extends View {
        private final boolean horizontal;
        private final QBoxLayout layout;
        private final List<View> children = new ArrayList<>();

        BoxView(Slot slot, boolean horizontal) {
            super(slot);
            this.horizontal = horizontal;
            widget = new QWidget();
            layout = horizontal ? new QHBoxLayout(widget) : new QVBoxLayout(widget);
            layout.setContentsMargins(0, 0, 0, 0);
            layout.setSpacing(4);
        }

        @Override
        boolean show(Element e) {
            List<Element> wanted;
            if (horizontal && e instanceof Element.Row r) {
                wanted = r.children();
            } else if (!horizontal && e instanceof Element.Column c) {
                wanted = c.children();
            } else {
                return false;
            }
            for (int i = 0; i < wanted.size(); i++) {
                if (i < children.size() && children.get(i).show(wanted.get(i))) {
                    continue;
                }
                View fresh = create(slot, wanted.get(i));
                if (i < children.size()) {
                    remove(children.set(i, fresh));
                } else {
                    children.add(fresh);
                }
                layout.insertWidget(i, fresh.widget, horizontal ? 1 : 0);
                fresh.widget.show();
            }
            while (children.size() > wanted.size()) {
                remove(children.remove(children.size() - 1));
            }
            return true;
        }

        private void remove(View v) {
            layout.removeWidget(v.widget);
            v.widget.hide();
            v.widget.disposeLater();
        }
    }
}
