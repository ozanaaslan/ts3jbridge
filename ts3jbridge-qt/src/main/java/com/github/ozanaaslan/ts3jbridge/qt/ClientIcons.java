package com.github.ozanaaslan.ts3jbridge.qt;

import com.github.ozanaaslan.ts3jbridge.api.ui.ServerPage;
import io.qt.core.QBuffer;
import io.qt.core.QByteArray;
import io.qt.core.QDir;
import io.qt.core.QSize;
import io.qt.core.Qt;
import io.qt.gui.QColor;
import io.qt.gui.QIcon;
import io.qt.gui.QImage;
import io.qt.gui.QImageReader;
import io.qt.gui.QPainter;
import io.qt.gui.QPixmap;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Icons from the pack that the user has chosen in TeamSpeak. UI thread only. */
final class ClientIcons {

    private static final Map<ServerPage.Icon, String> NAMES = new EnumMap<>(Map.of(
            ServerPage.Icon.SERVER, "SERVER_GREEN",
            ServerPage.Icon.CHANNEL, "CHANNEL_GREEN_SUBSCRIBED",
            ServerPage.Icon.SILENT, "PLAYER_OFF",
            ServerPage.Icon.TALKING, "PLAYER_ON",
            ServerPage.Icon.MICROPHONE_MUTED, "INPUT_MUTED",
            ServerPage.Icon.SPEAKERS_MUTED, "OUTPUT_MUTED",
            ServerPage.Icon.AWAY, "AWAY",
            ServerPage.Icon.CHANNEL_LOCKED, "CHANNEL_YELLOW_SUBSCRIBED",
            ServerPage.Icon.CHANNEL_FULL, "CHANNEL_RED_SUBSCRIBED"));

    static {
        NAMES.put(ServerPage.Icon.CHANNEL_TEXT, "CHANNEL_CHAT");
    }

    private final Map<ServerPage.Icon, QIcon> icons = new EnumMap<>(ServerPage.Icon.class);
    private final Map<String, java.util.Optional<QIcon>> named = new java.util.HashMap<>();
    private final double scale;

    ClientIcons(double scale) {
        this.scale = scale;
        List<String> places = QDir.searchPaths("iconpath"); // set by the client
        if (!places.isEmpty()) {
            try (Pack pack = new Pack(places.get(0))) {
                String list = new String(pack.read("settings.ini"), StandardCharsets.UTF_8);
                NAMES.forEach((icon, name) -> {
                    QIcon made = pack.icon(list, name, scale);
                    if (made != null) {
                        icons.put(icon, made);
                    }
                });
            } catch (IOException | RuntimeException e) {
                // drawn ones instead
            }
        }
        for (ServerPage.Icon i : ServerPage.Icon.values()) {
            icons.computeIfAbsent(i, ClientIcons::drawn);
        }
        icons.put(ServerPage.Icon.SPACER, new QIcon());
    }

    /** One by its name in the pack, such as "channel_create", or null. */
    QIcon named(String name) {
        if (!name.matches("[a-z0-9_]{1,60}")) {
            return null;
        }
        return named.computeIfAbsent(name, n -> {
            List<String> places = QDir.searchPaths("iconpath");
            if (places.isEmpty()) {
                return java.util.Optional.empty();
            }
            try (Pack pack = new Pack(places.get(0))) {
                return java.util.Optional.ofNullable(pack.icon(new String(pack.read("settings.ini"), StandardCharsets.UTF_8), n.toUpperCase(Locale.ROOT), scale));
            } catch (IOException | RuntimeException e) {
                return java.util.Optional.empty();
            }
        }).orElse(null);
    }

    QIcon get(ServerPage.Icon icon) {
        return icons.get(icon);
    }

    private static QIcon drawn(ServerPage.Icon icon) {
        QPixmap p = new QPixmap(32, 32);
        p.fill(new QColor(0, 0, 0, 0));
        QPainter g = new QPainter(p);
        g.setRenderHint(QPainter.RenderHint.Antialiasing);
        g.setPen(Qt.PenStyle.NoPen);
        g.setBrush(new io.qt.gui.QBrush(switch (icon) {
            case TALKING -> new QColor(0x3B, 0xA5, 0x5D);
            case MICROPHONE_MUTED, SPEAKERS_MUTED -> new QColor(0xB0, 0x40, 0x40);
            case CHANNEL_LOCKED -> new QColor(0xC9, 0xA2, 0x27);
            case CHANNEL_FULL -> new QColor(0xB0, 0x40, 0x40);
            default -> new QColor(0x5A, 0x78, 0x9C);
        }));
        if (icon == ServerPage.Icon.SERVER || icon.name().startsWith("CHANNEL")) {
            g.drawRect(5, 7, 22, 18);
        } else {
            g.drawEllipse(5, 5, 22, 22);
        }
        g.end();
        return new QIcon(p);
    }

    /** A folder, or the archive of the same name that TeamSpeak reads. */
    private static final class Pack implements AutoCloseable {
        private final Path folder;
        private final ZipFile zip;

        Pack(String place) throws IOException {
            folder = Path.of(place.replaceAll("[/\\\\]+$", ""));
            zip = Files.isDirectory(folder) ? null : new ZipFile(folder.resolveSibling(folder.getFileName() + ".zip").toFile());
        }

        byte[] read(String name) {
            try {
                if (zip == null) {
                    Path file = folder.resolve(name).normalize();
                    return file.startsWith(folder) && Files.isRegularFile(file) ? Files.readAllBytes(file) : new byte[0];
                }
                ZipEntry e = zip.getEntry(name);
                return e == null ? new byte[0] : zip.getInputStream(e).readNBytes(1 << 20);
            } catch (IOException e) {
                return new byte[0];
            }
        }

        QIcon icon(String list, String name, double scale) {
            var line = java.util.regex.Pattern.compile("(?m)^\\s*" + name + "\\s*=\\s*([^\\r\\n]+?)\\s*$").matcher(list);
            String lower = name.toLowerCase(Locale.ROOT);
            for (String file : new String[] {line.find() ? line.group(1) : "", "16x16_" + lower + ".png", lower + ".svg", lower + ".png"}) {
                byte[] data = file.isEmpty() ? new byte[0] : read(file);
                if (data.length == 0) {
                    continue;
                }
                QBuffer buffer = new QBuffer();
                buffer.setData(new QByteArray(data));
                buffer.open(io.qt.core.QIODevice.OpenModeFlag.ReadOnly);
                QImageReader reader = new QImageReader(buffer);
                if (file.endsWith(".svg")) {
                    int side = (int) Math.round(16 * Math.max(1, scale));
                    reader.setScaledSize(new QSize(side, side));
                }
                QImage picture = reader.read();
                buffer.close();
                if (!picture.isNull()) {
                    return new QIcon(QPixmap.fromImage(picture));
                }
            }
            return null;
        }

        @Override
        public void close() throws IOException {
            if (zip != null) {
                zip.close();
            }
        }
    }
}
