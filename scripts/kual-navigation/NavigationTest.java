import java.io.*;
import java.nio.file.*;
import java.util.*;
import com.inkpika.kual.MenuWatch;
import com.inkpika.kual.Navigation;
import com.mobileread.ixtab.kindlelauncher.resources.KualEntry;
import com.mobileread.ixtab.kindlelauncher.resources.KualMenu;

public final class NavigationTest {
    private static KualMenu menu() throws Exception {
        KualMenu m = new KualMenu(new BufferedReader(new StringReader("")));
        for (int i = 0; i < 10; i++) m.getLevel(i).clear();
        return m;
    }
    private static KualEntry add(KualMenu menu, int level, String id, String label, boolean submenu) throws Exception {
        String action = submenu ? "^" + (level + 1) + ":" + id + "..aa$" : "/tmp;:";
        KualEntry e = new KualEntry("e", level + ":" + id + "aa", label, action);
        menu.getLevel(level).put(e.id, e);
        return e;
    }
    private static KualEntry[] path(KualMenu menu, String id, String detail) throws Exception {
        KualEntry[] result = new KualEntry[10];
        result[0] = add(menu, 0, id, "InkPika", true);
        result[1] = add(menu, 1, id + "01", "全部书籍 · 0/8 已下载", true);
        result[2] = add(menu, 2, id + "0105", detail, true);
        return result;
    }
    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
    private static void checkStatusPath(String idle, String running) throws Exception {
        KualMenu old = menu(), fresh = menu();
        KualEntry[] trail = new KualEntry[10];
        trail[0] = add(old, 0, "01", "InkPika", true);
        trail[1] = add(old, 1, "0102", idle, true);
        Navigation saved = Navigation.capture(trail, 2, new int[10]);
        add(fresh, 0, "02", "InkPika", true);
        KualEntry expected = add(fresh, 1, "0202", running, true);
        check(Navigation.restore(fresh, trail, saved) == 2 && trail[1] == expected, "lost " + idle);
    }
    private static void checkMenuChanges(KualEntry[] trail) throws Exception {
        Path dir = Files.createTempDirectory("inkpika-menu-test");
        Path file = dir.resolve("menu.json");
        Files.write(file, new byte[1]);
        int[] refreshes = {0};
        MenuWatch watch = new MenuWatch((before, after, message) -> refreshes[0]++, file.toFile());
        try {
            watch.beforeParse();
            watch.displayed(trail, 1);
            Files.write(dir.resolve("unrelated"), new byte[1]);
            watch.actionPerformed(null);
            check(refreshes[0] == 0, "unchanged menu refreshed");
            Files.move(Files.write(dir.resolve("new"), new byte[2]), file, StandardCopyOption.REPLACE_EXISTING);
            watch.actionPerformed(null);
            check(refreshes[0] == 1, "download transition missed");
            watch.refreshStarted();
            watch.beforeParse();
            Files.write(file, new byte[3]);
            watch.actionPerformed(null);
            check(refreshes[0] == 1, "overlapping refresh");
            watch.status("Menu refreshed.");
            watch.actionPerformed(null);
            check(refreshes[0] == 2, "change during reload lost");
            watch.displayed(trail, 0);
            watch.actionPerformed(null);
            check(refreshes[0] == 2, "root menu refreshed");
            watch.displayed(trail, 1);
            watch.lifecycle(true);
            watch.displayed(trail, 1);
            watch.actionPerformed(null);
            check(refreshes[0] == 2, "closed booklet refreshed");
        } finally {
            watch.lifecycle(true);
            Files.deleteIfExists(dir.resolve("unrelated"));
            Files.deleteIfExists(file);
            Files.delete(dir);
        }
    }
    public static void main(String[] args) throws Exception {
        if (args.length > 0 && args[0].equals("verify")) {
            Class<?> cls = Class.forName("com.mobileread.ixtab.kindlelauncher.KualBooklet", false, NavigationTest.class.getClassLoader());
            cls.getDeclaredMethods(); // Force verification/resolution before installing.
            check(cls.getDeclaredField("inkpikaNavigation") != null, "patch field missing");
        }
        KualMenu old = menu();
        KualEntry[] oldPath = path(old, "01", "[NEW] book.azw3");
        int[] positions = new int[10]; positions[3] = 6;
        Navigation saved = Navigation.capture(oldPath, 3, positions);
        check(saved != null, "sync path not captured");
        positions[3] = 0; // capture must own its copy
        KualMenu fresh = menu();
        KualEntry[] expected = path(fresh, "09", "[OK] book.azw3");
        fresh.getLevel(0).clear();
        expected[0] = add(fresh, 0, "09", "InkPika", true);
        check(Navigation.capture(expected, 3, positions) != null, "project menu not captured");
        fresh.getLevel(1).clear();
        expected[1] = add(fresh, 1, "0901", "全部书籍 · 8/8 已下载", true);
        KualEntry wrongParent = add(fresh, 0, "03", "Other", true);
        add(fresh, 1, "0301", "全部书籍 · 8/8 已下载", true);
        KualEntry[] trail = new KualEntry[10];
        int depth = Navigation.restore(fresh, trail, saved);
        check(depth == 3 && trail[0] == expected[0] && trail[2] == expected[2], "fresh IDs/parent resolution failed");
        for (int i = 0; i < 8; i++) add(fresh, 3, "090105" + (10 + i), "item", false);
        int[] restored = new int[10];
        Navigation.restoreOffsets(fresh, trail, depth, restored, saved, 6);
        check(restored[3] == 6, "page position not preserved");
        fresh.getLevel(3).clear();
        Navigation.restoreOffsets(fresh, trail, depth, restored, saved, 6);
        check(restored[3] == 0, "shorter menu not clamped");
        fresh.getLevel(2).clear();
        check(Navigation.restore(fresh, trail, saved) == 2 && trail[2] == null, "removed submenu must return to sync parent");
        add(fresh, 0, "08", "InkPika", true);
        check(Navigation.restore(fresh, trail, saved) == 0, "ambiguous path must not enter arbitrary extension");
        check(Navigation.restore(menu(), trail, saved) == 0, "removed extension must return to root");
        check(Navigation.capture(oldPath, 0, positions) == null, "root behavior changed");
        Navigation main = Navigation.capture(oldPath, 1, positions);
        check(main != null && Navigation.restore(old, trail, main) == 1, "flat main menu must be retained");
        checkStatusPath("View status · Checking", "Downloading · book.azw3");
        checkStatusPath("Downloading · book.azw3", "View status");
        checkStatusPath("All books · 0/8 downloaded", "All books · 1/8 downloaded");
        checkStatusPath("查看状态", "正在下载 · book.azw3");
        checkMenuChanges(oldPath);
        oldPath[0] = wrongParent;
        check(Navigation.capture(oldPath, 3, positions) == null, "another extension was captured");
        System.out.println("PASS: sync navigation, fresh IDs, parent matching, paging, changed/removed menus, other extensions");
    }
}
