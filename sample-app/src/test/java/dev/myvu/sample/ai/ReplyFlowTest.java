package dev.myvu.sample.ai;
import org.junit.Test;
import static org.junit.Assert.*;
public class ReplyFlowTest {
    static class Target implements ReplyFlow.Target {
        int sends; String body; boolean valid = true;
        public String label() { return "Test"; }
        public boolean valid() { return valid; }
        public void send(String text) { sends++; body = text; }
    }
    @Test public void noSendWithoutConfirmation() {
        Target t = new Target(); ReplyFlow f = new ReplyFlow(() -> t, () -> 0);
        f.handle("ответить"); f.handle("Привет, буду скоро"); assertEquals(0,t.sends);
        f.handle("включить музыку"); assertEquals(0,t.sends);
        f.handle("Отправить."); assertEquals(1,t.sends); assertEquals("Привет, буду скоро",t.body);
        f.handle("отправить"); assertEquals(1,t.sends);
    }
    @Test public void cancellation() {
        Target t = new Target(); ReplyFlow f = new ReplyFlow(() -> t, () -> 0);
        f.handle("ответить"); f.handle("Привет"); f.handle("отмена"); f.handle("отправить"); assertEquals(0,t.sends);
    }
    @Test public void freezeRecipient() {
        Target first = new Target(), second = new Target(); Target[] latest = { first };
        ReplyFlow f = new ReplyFlow(() -> latest[0], () -> 0);
        f.handle("ответить"); latest[0] = second; f.handle("Привет"); f.handle("отправить");
        assertEquals(1,first.sends); assertEquals(0,second.sends);
    }
    @Test public void expiry() {
        Target t = new Target(); long[] now = { 0 }; ReplyFlow f = new ReplyFlow(() -> t, () -> now[0]);
        f.handle("ответить"); f.handle("Привет"); now[0] = 120001; f.handle("отправить"); assertEquals(0,t.sends);
    }
    @Test public void removedNotification() {
        Target t = new Target(); ReplyFlow f = new ReplyFlow(() -> t, () -> 0);
        f.handle("ответить"); f.handle("Привет"); t.valid = false; f.handle("отправить"); assertEquals(0,t.sends);
    }
    @Test public void unknownOutsideReplyMayGoToAi() { assertNull(new ReplyFlow(() -> null, () -> 0).handle("Как дела?")); }
    @Test public void noTargetNoSend() {
        ReplyFlow f = new ReplyFlow(() -> null, () -> 0);
        assertNotNull(f.handle("ответить")); assertNotNull(f.handle("отправить"));
    }
}
