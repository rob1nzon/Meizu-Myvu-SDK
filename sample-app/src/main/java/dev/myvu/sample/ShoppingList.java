package dev.myvu.sample;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Small, platform-independent shopping-list model used by the app and ring remote. */
final class ShoppingList {
    private static final Pattern CHECKBOX = Pattern.compile("^\\s*(?:[-*\u2022]\\s*)?\\[([ xX\u2713\u2714])\\]\\s*(.+)$");
    private static final Pattern SYMBOL = Pattern.compile("^\\s*([\u2610\u2611\u2705\u2713\u2714])\\s*(.+)$");
    private static final Pattern PREFIX = Pattern.compile("^\\s*(?:(?:[-*\u2022])|(?:\\d+[.)]))\\s+(.+)$");

    static final class Item {
        final String text;

        Item(String text) {
            this.text = text;
        }
    }

    private final List<Item> items;
    private int selected;

    private ShoppingList(List<Item> items) {
        this.items = items;
        selected = 0;
    }

    static ShoppingList parse(String source) {
        List<Item> parsed = new ArrayList<>();
        if (source != null) {
            for (String line : source.split("\\r\\n|\\n|\\r")) {
                String value = line.trim();
                if (value.isEmpty()) continue;
                Matcher checkbox = CHECKBOX.matcher(value);
                Matcher symbol = SYMBOL.matcher(value);
                Matcher prefix = PREFIX.matcher(value);
                if (checkbox.matches()) {
                    value = checkbox.group(2).trim();
                } else if (symbol.matches()) {
                    value = symbol.group(2).trim();
                } else if (prefix.matches()) {
                    value = prefix.group(1).trim();
                }
                if (!value.isEmpty()) parsed.add(new Item(value));
            }
        }
        return new ShoppingList(parsed);
    }

    boolean isEmpty() { return items.isEmpty(); }
    int size() { return items.size(); }
    int selected() { return selected; }

    List<Item> items() { return Collections.unmodifiableList(items); }

    void move(int delta) {
        if (items.isEmpty() || delta == 0) return;
        selected = Math.max(0, Math.min(items.size() - 1, selected + delta));
    }

    String editorText() {
        StringBuilder out = new StringBuilder();
        for (Item item : items) {
            if (out.length() > 0) out.append('\n');
            out.append(item.text);
        }
        return out.toString();
    }

    String glassesText() {
        StringBuilder out = new StringBuilder();
        for (Item item : items) {
            if (out.length() > 0) out.append("\n\n");
            out.append(item.text);
        }
        return out.toString();
    }

    String status() { return size() + " товаров"; }
}
