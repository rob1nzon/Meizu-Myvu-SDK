package dev.myvu.sample.ai;

/** Three-turn reply flow. Recipient is frozen before dictation, expires, and sends at most once. */
public final class ReplyFlow {
    public interface Target { String label(); boolean valid(); void send(String text) throws Exception; }
    public interface Source { Target latest(); }
    private final Source source;
    private final java.util.function.LongSupplier clock;
    private Target target;
    private String draft;
    private long deadline;
    public ReplyFlow(Source source, java.util.function.LongSupplier clock) { this.source = source; this.clock = clock; }
    public synchronized String handle(String speech) {
        String command = normalize(speech);
        if (target != null && (clock.getAsLong() > deadline || !target.valid())) {
            clear(); return "Ответ отменён: уведомление изменилось, исчезло или истекло время";
        }
        if (command.equals("отмена") || command.equals("отменить")) {
            clear(); return "Ответ отменён";
        }
        if (target != null) {
            if (draft == null) {
                if (command.equals("отправить") || command.equals("ответить")) return "Сначала продиктуй текст ответа";
                String text = speech.trim();
                if (text.isEmpty() || text.length() > 2000) return "Продиктуй ответ длиной до двух тысяч символов";
                draft = text;
                return "Ответ для " + target.label() + ": " + draft + ". Скажи отправить или отмена";
            }
            if (!command.equals("отправить")) return "Ответ ещё не отправлен. Скажи отправить или отмена";
            Target recipient = target; String text = draft; clear();
            try { recipient.send(text); return "Ответ передан приложению. Доставка зависит от сети"; }
            catch (Exception e) { return "Отправка не подтверждена. Проверь чат перед повтором"; }
        }
        if (command.equals("отправить")) return "Нет подготовленного ответа";
        if (!command.equals("ответить")) return null;
        target = source.latest();
        if (target == null || !target.valid()) { clear(); return "В последнем уведомлении нет доступного быстрого ответа"; }
        deadline = clock.getAsLong() + 120000;
        return "Ответ для " + target.label() + ". Продиктуй текст следующим нажатием AI-кнопки";
    }
    private void clear() { target = null; draft = null; deadline = 0; }
    public static String normalize(String text) {
        return text.toLowerCase(java.util.Locale.ROOT).replace('ё','е')
                .replaceAll("[^а-яa-z0-9 ]", "").trim().replaceAll(" +", " ");
    }
}
