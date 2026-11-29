package com.inkpika.kual;

import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.io.File;
import java.io.IOException;
import java.nio.file.*;
import javax.swing.Timer;
import com.mobileread.ixtab.kindlelauncher.resources.KualEntry;

/** Coalesce menu replacements while the user is looking at InkPika. */
public final class MenuWatch implements ActionListener {
    public interface Host {
        void refreshMenu(long beforeParser, long afterParser, String status);
    }

    private final Host host;
    private final File menu;
    private final Timer timer;
    private WatchService changes;
    private long parsedTime, parsedSize;
    private boolean refreshing, stopped;

    public MenuWatch(Host host) {
        this(host, new File("/mnt/us/extensions/inkpika/menu.json"));
    }

    public MenuWatch(Host host, File menu) {
        this.host = host;
        this.menu = menu;
        timer = new Timer(4000, this);
    }

    public synchronized void displayed(KualEntry[] trail, int depth) {
        if (stopped || depth < 1 || trail[0] == null || !"InkPika".equals(trail[0].getBareLabel())) {
            unwatch();
        } else if (!timer.isRunning()) {
            try {
                changes = menu.toPath().getFileSystem().newWatchService();
                menu.toPath().getParent().register(changes, StandardWatchEventKinds.ENTRY_CREATE,
                        StandardWatchEventKinds.ENTRY_MODIFY, StandardWatchEventKinds.ENTRY_DELETE);
            } catch (IOException | UnsupportedOperationException | SecurityException unavailable) {
                closeChanges(); // Fall back to comparing file time and size.
            }
            timer.start();
        }
    }

    private void closeChanges() {
        if (changes != null) {
            try { changes.close(); } catch (IOException ignored) {}
            changes = null;
        }
    }

    private void unwatch() {
        timer.stop();
        closeChanges();
    }

    private boolean drainChanges() {
        if (changes == null) return false;
        boolean dirty = false;
        WatchKey key;
        while ((key = changes.poll()) != null) {
            for (WatchEvent<?> event : key.pollEvents()) {
                if (event.kind() == StandardWatchEventKinds.OVERFLOW
                        || menu.toPath().getFileName().equals(event.context())) dirty = true;
            }
            if (!key.reset()) { closeChanges(); break; }
        }
        return dirty;
    }

    public synchronized void beforeParse() {
        drainChanges();
        parsedTime = menu.lastModified();
        parsedSize = menu.length();
    }

    public synchronized void refreshStarted() { refreshing = true; }

    public synchronized void status(String message) {
        if ("Menu refreshed.".equals(message) || "Exception logged.".equals(message)) refreshing = false;
    }

    public synchronized void lifecycle(boolean stopped) {
        this.stopped = stopped;
        if (stopped) {
            unwatch();
            refreshing = false;
        }
    }

    public void actionPerformed(ActionEvent event) {
        synchronized (this) {
            if (refreshing || !timer.isRunning()) return;
            if (!drainChanges() && parsedTime == menu.lastModified() && parsedSize == menu.length()) return;
            refreshing = true;
        }
        // KUAL touches Swing components and starts its asynchronous parser.
        // Release the watcher lock before entering the UI.
        host.refreshMenu(250L, 750L, null);
    }
}
