package com.github.ozanaaslan.ts3jbridge.api.ui;

import java.awt.image.BufferedImage;

/** A small symbol right behind somebody's name in the channel tree, see {@link Ui#badge}. */
public interface Badge {

    /** Shows this picture, as high as the row; null hides it. Draw it about 48 pixels high, so that it is sharp on every screen. */
    Badge show(BufferedImage picture);

    void remove();
}
