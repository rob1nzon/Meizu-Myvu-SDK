package dev.myvu.sample;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Small, platform-independent shopping-list model used by the app and ring remote. */
final class ShoppingList {
    private static final Pattern CHECKBOX = Pattern.compile("^\\s*(?:[-*\u2022]\\s*)?\\[([ xX\u2713\u2714])\\]\\s*(.+)$");
    private static final Pattern SYMBOL = Pattern.compile("^\\s*([\u2610\u2611\u2705\u2713\u2714])\\s*(.+)$");
    private static final Pattern PREFIX = Pattern.compile("^\\s*(?:(?:[-*\u2022])|(?:\\d+[.)]))\\s+(.+)$");

    static final class Item {
        final String text;
        boolean checked;

        Item(String text, boolean checked) {
            this.text = text;
            this.checked = checked;
        }
    }

    private final List<Item> items;
    private int selected;

    private ShoppingList(List<Item> items) {
        this.items = items;
        selected = firstPending(items);
    }

    static ShoppingList parse(String source) {
        List<Item> parsed = new ArrayList<>();
        if (source != null) {
            for (String line : source.split("\\r\\n|\\n|\\r")) {
                String value = line.trim();
                if (value.isEmpty()) continue;
                boolean checked = false;
                Matcher checkbox = CHECKBOX.matcher(value);
                Matcher symbol = SYMBOL.matcher(value);
                Matcher prefix = PREFIX.matcher(value);
                if (checkbox.matches()) {
                    checked = !checkbox.group(1).trim().isEmpty();
                    value = checkbox.group(2).trim();
                } else if (symbol.matches()) {
                    checked = !"\u2610".equals(symbol.group(1));
                    value = symbol.group(2).trim();
                } else if (prefix.matches()) {
                    value = prefix.group(1).trim();
                }
                if (!value.isEmpty()) parsed.add(new Item(value, checked));
            }
        }
        return new ShoppingList(parsed);
    }

    boolean isEmpty() { return items.isEmpty(); }
    int size() { return items.size(); }
    int selected() { return selected; }
    int remaining() {
        int count = 0;
        for (Item item : items) if (!item.checked) count++;
        return count;
    }

    List<Item> items() { return Collections.unmodifiableList(items); }

    void move(int delta) {
        if (items.isEmpty() || delta == 0) return;
        selected = Math.max(0, Math.min(items.size() - 1, selected + delta));
    }

    void toggleSelected() {
        if (items.isEmpty()) return;
        items.get(selected).checked = !items.get(selected).checked;
        if (items.get(selected).checked) {
            for (int i = selected + 1; i < items.size(); i++) {
                if (!items.get(i).checked) { selected = i; return; }
            }
        }
    }

    String editorText() {
        StringBuilder out = new StringBuilder();
        for (Item item : items) {
            if (out.length() > 0) out.append('\n');
            out.append(item.checked ? "[x] " : "[ ] ").append(item.text);
        }
        return out.toString();
    }

    String glassesText() {
        StringBuilder out = new StringBuilder();
        for (Item item : items) {
            if (out.length() > 0) out.append("\n\n");
            out.append(item.checked ? "\u2713 " : "\u2610 ").append(item.text);
        }
        return out.toString();
    }

    String status() {
        return String.format(Locale.ROOT, "%d из %d осталось", remaining(), size());
    }

    private static int firstPending(List<Item> items) {
        for (int i = 0; i < items.size(); i++) if (!items.get(i).checked) return i;
        return 0;
    }
}
