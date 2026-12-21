package dev.myvu.sample;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class ShoppingListTest {
    @Test public void parsesPlainBulletedNumberedAndCheckboxPrefixedLinesAsPlainItems() {
        ShoppingList list = ShoppingList.parse("Milk\n- Bread\n2. Apples\n[x] Coffee\n\u2611 Tea");
        assertEquals(5, list.size());
        assertEquals("Milk", list.items().get(0).text);
        assertEquals("Coffee", list.items().get(3).text);
        assertEquals("Tea", list.items().get(4).text);
    }

    @Test public void movementIsBounded() {
        ShoppingList list = ShoppingList.parse("[x] Milk\nBread");
        assertEquals(0, list.selected());
        list.move(5);
        assertEquals(1, list.selected());
        list.move(-5);
        assertEquals(0, list.selected());
    }

    @Test public void rendersStableEditorAndParagraphText() {
        ShoppingList list = ShoppingList.parse("Milk\n[x] Bread");
        assertEquals("Milk\nBread", list.editorText());
        assertEquals("Milk\n\nBread", list.glassesText());
        assertEquals("2 товаров", list.status());
    }

    @Test public void blankLinesDoNotCreateItems() {
        assertTrue(ShoppingList.parse(" \n\n").isEmpty());
    }
}
