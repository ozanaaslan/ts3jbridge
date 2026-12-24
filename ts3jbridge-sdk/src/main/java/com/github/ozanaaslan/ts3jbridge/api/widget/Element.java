package com.github.ozanaaslan.ts3jbridge.api.widget;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.DoubleConsumer;
import java.util.function.IntConsumer;

/**
 * What a widget shows, as a plain description: {@code column(title("Dice"), button("Roll", this::roll))}.
 * Handlers run on the module's widget thread, not on TeamSpeak's UI thread; the widget is drawn
 * again after each of them.
 */
public sealed interface Element {

    enum Style { NORMAL, TITLE, BOLD, SMALL }

    record Text(String text, Style style) implements Element {}

    record Button(String text, Runnable onClick) implements Element {}

    record Image(Path file, int height) implements Element {}

    record Picture(java.awt.image.BufferedImage picture, int height) implements Element {}

    record Items(List<String> items, IntConsumer onClick) implements Element {
        public Items {
            items = List.copyOf(items);
        }
    }

    record Slider(String label, double min, double max, double value, DoubleConsumer onChange) implements Element {
        public Slider {
            if (!(max > min)) {
                throw new IllegalArgumentException("A slider needs max above min");
            }
        }
    }

    record Check(String label, boolean checked, Consumer<Boolean> onChange) implements Element {}

    record Choice(List<String> options, String chosen, Consumer<String> onChoose) implements Element {
        public Choice {
            options = List.copyOf(options);
        }
    }

    record Input(String hint, Consumer<String> onEnter) implements Element {}

    record Bar(String label, double value) implements Element {}

    record Line() implements Element {}

    record Row(List<Element> children) implements Element {
        public Row {
            children = List.copyOf(children);
        }
    }

    record Column(List<Element> children) implements Element {
        public Column {
            children = List.copyOf(children);
        }
    }

    static Element text(String text) {
        return new Text(text, Style.NORMAL);
    }

    static Element title(String text) {
        return new Text(text, Style.TITLE);
    }

    static Element bold(String text) {
        return new Text(text, Style.BOLD);
    }

    static Element small(String text) {
        return new Text(text, Style.SMALL);
    }

    static Element button(String text, Runnable onClick) {
        return new Button(text, onClick);
    }

    /** A picture file, scaled to at most this height. */
    static Element image(Path file, int height) {
        return new Image(file, height);
    }

    /** A picture from memory, scaled to at most this height. Do not change it afterwards; for a new one make a new image. */
    static Element picture(java.awt.image.BufferedImage picture, int height) {
        return new Picture(picture, height);
    }

    /** A list; {@code onClick} gets the index of the clicked line. */
    static Element items(List<String> items, IntConsumer onClick) {
        return new Items(items, onClick);
    }

    static Element slider(String label, double min, double max, double value, DoubleConsumer onChange) {
        return new Slider(label, min, max, value, onChange);
    }

    static Element check(String label, boolean checked, Consumer<Boolean> onChange) {
        return new Check(label, checked, onChange);
    }

    /**
     * A drop-down list; {@code onChoose} gets the option the user picks. {@code null} instead of it shows the
     * list greyed out, for something that cannot be changed.
     */
    static Element choice(List<String> options, String chosen, Consumer<String> onChoose) {
        return new Choice(options, chosen, onChoose);
    }

    /** A text field; {@code onEnter} gets the text when Enter is pressed, then the field is emptied. */
    static Element input(String hint, Consumer<String> onEnter) {
        return new Input(hint, onEnter);
    }

    /** A progress bar from 0 to 1. */
    static Element bar(String label, double value) {
        return new Bar(label, value);
    }

    static Element line() {
        return new Line();
    }

    /** Side by side. */
    static Element row(Element... children) {
        return new Row(Arrays.asList(children));
    }

    /** One below the other. */
    static Element column(Element... children) {
        return new Column(Arrays.asList(children));
    }
}
