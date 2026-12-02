package dev.myvu.sample;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class NavigationNotificationParserTest {
    @Test public void parsesYandexStyleRightTurn() {
        NavigationNotificationParser.Frame f = NavigationNotificationParser.parse(
                "Через 300 м", "Поверните направо на улицу Ленина", "5,4 км · 12 мин");
        assertEquals(8, f.icon);
        assertEquals(300, f.nextTurnDistanceM);
        assertEquals(5400, f.remainingDistanceM);
        assertEquals(720, f.remainingSeconds);
        assertEquals("Поверните направо на улицу Ленина", f.instruction);
    }

    @Test public void parsesTwoGisStyleRoundaboutAndHours() {
        NavigationNotificationParser.Frame f = NavigationNotificationParser.parse(
                "1,2 км", "На круговом движении второй съезд", "1 ч 5 мин · 18 км");
        assertEquals(37, f.icon);
        assertEquals(1200, f.nextTurnDistanceM);
        assertEquals(18000, f.remainingDistanceM);
        assertEquals(3900, f.remainingSeconds);
    }

    @Test public void recognizesDirectionVariants() {
        assertEquals(2, NavigationNotificationParser.parse("", "Выполните разворот", "").icon);
        assertEquals(5, NavigationNotificationParser.parse("", "Держитесь левее", "").icon);
        assertEquals(9, NavigationNotificationParser.parse("", "Резко направо", "").icon);
        assertEquals(6, NavigationNotificationParser.parse("", "Двигайтесь прямо", "").icon);
    }

    @Test public void usesHeadingWhenBodyIsOnlyDistance() {
        NavigationNotificationParser.Frame f = NavigationNotificationParser.parse(
                "Поверните налево", "250 м", "");
        assertEquals(4, f.icon);
        assertEquals("Поверните налево", f.instruction);
    }
}
