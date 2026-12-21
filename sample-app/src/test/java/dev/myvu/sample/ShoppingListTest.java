package dev.myvu.sample;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class ShoppingListTest {
    @Test public void parsesPlainBulletedNumberedAndCheckedLines() {
        ShoppingList list = ShoppingList.parse("Milk\n- Bread\n2. Apples\n[x] Coffee\n\u2611 Tea");
        assertEquals(5, list.size());
        assertEquals(3, list.remaining());
        assertEquals("Milk", list.items().get(0).text);
        assertTrue(list.items().get(3).checked);
        assertTrue(list.items().get(4).checked);
    }

    @Test public void toggleChecksCurrentAndAdvancesToNextPendingItem() {
        ShoppingList list = ShoppingList.parse("Milk\nBread\nCoffee");
        list.toggleSelected();
        assertTrue(list.items().get(0).checked);
        assertEquals(1, list.selected());
        assertEquals(2, list.remaining());
    }

    @Test public void movementIsBoundedAndToggleCanUndo() {
        ShoppingList list = ShoppingList.parse("[x] Milk\nBread");
        assertEquals(1, list.selected());
        list.move(5);
        assertEquals(1, list.selected());
        list.toggleSelected();
        assertEquals(0, list.remaining());
        list.toggleSelected();
        assertFalse(list.items().get(1).checked);
    }

    @Test public void rendersStableEditorAndParagraphText() {
        ShoppingList list = ShoppingList.parse("Milk\n[x] Bread");
        assertEquals("[ ] Milk\n[x] Bread", list.editorText());
        assertEquals("\u2610 Milk\n\n\u2713 Bread", list.glassesText());
        assertEquals("1 из 2 осталось", list.status());
    }

    @Test public void blankLinesDoNotCreateItems() {
        assertTrue(ShoppingList.parse(" \n\n").isEmpty());
    }
}
