package com.github.ozanaaslan.ts3jbridge.runtime.hook;

import com.github.ozanaaslan.ts3jbridge.api.log.Logger;
import com.github.ozanaaslan.ts3jbridge.api.ui.ClientObject;
import com.github.ozanaaslan.ts3jbridge.api.ui.ClientObjects;
import com.github.ozanaaslan.ts3jbridge.api.ui.MethodInfo;
import com.github.ozanaaslan.ts3jbridge.api.ui.ObjectNode;
import com.github.ozanaaslan.ts3jbridge.api.ui.PropertyInfo;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Records which classes the running client is made of and what they offer (signals, slots,
 * properties), adding to the list as windows and menus are opened. Writes names only, never
 * values, so no chat text, nicknames or addresses end up in the file.
 */
public final class ClientSurvey {

    private static final int MAX_NAMES = 400;

    private static final class Seen {
        final ClientObject sample;
        final Set<String> parents = new TreeSet<>();
        final Set<String> names = new TreeSet<>();

        Seen(ClientObject sample) {
            this.sample = sample;
        }
    }

    private final ClientObjects objects;
    private final Path file;
    private final Logger logger;
    private final Map<String, Seen> classes = new TreeMap<>(); // timer thread
    private ScheduledExecutorService timer;

    public ClientSurvey(ClientObjects objects, Path file, Logger logger) {
        this.objects = objects;
        this.file = file;
        this.logger = logger;
    }

    /** Starts or stops recording; returns whether it now records. */
    public synchronized boolean toggle() {
        if (timer != null) {
            stop();
            return false;
        }
        timer = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "ts3jbridge-survey");
            t.setDaemon(true);
            return t;
        });
        timer.scheduleWithFixedDelay(this::look, 0, 2, TimeUnit.SECONDS);
        return true;
    }

    public synchronized void stop() {
        if (timer != null) {
            timer.shutdownNow();
            timer = null;
        }
    }

    private void look() {
        try {
            if (add(objects.tree().get(10, TimeUnit.SECONDS), "")) {
                Files.writeString(file, toText());
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            logger.warn("Client survey: {}", e.toString());
        }
    }

    private boolean add(ObjectNode node, String parent) {
        ClientObject o = node.object();
        boolean news = !classes.containsKey(o.className());
        Seen seen = classes.computeIfAbsent(o.className(), k -> new Seen(o));
        if (!parent.isEmpty()) {
            news |= seen.parents.add(parent);
        }
        if (!o.objectName().isEmpty() && seen.names.size() < MAX_NAMES) {
            news |= seen.names.add(o.objectName());
        }
        for (ObjectNode child : node.children()) {
            news |= add(child, o.className());
        }
        return news;
    }

    private String toText() throws IOException {
        StringBuilder sb = new StringBuilder("Classes in the running TeamSpeak client: " + classes.size() + "\n");
        classes.forEach((name, seen) -> {
            sb.append("\n== ").append(String.join(" : ", seen.sample.classHierarchy())).append('\n');
            sb.append("  inside: ").append(String.join(", ", seen.parents)).append('\n');
            if (!seen.names.isEmpty()) {
                sb.append("  object names: ").append(String.join(", ", seen.names)).append('\n');
            }
            for (MethodInfo m : seen.sample.classInfo().methods()) {
                if (!isQt(m.declaringClass())) {
                    sb.append("  ").append(m).append('\n');
                }
            }
            for (PropertyInfo p : seen.sample.classInfo().properties()) {
                if (!isQt(p.declaringClass())) {
                    sb.append("  ").append(p).append('\n');
                }
            }
        });
        return sb.toString();
    }

    private static boolean isQt(String className) {
        return className.length() > 1 && className.charAt(0) == 'Q' && Character.isUpperCase(className.charAt(1));
    }
}
