package ua.ldubgd.schedule_merger;

import java.util.List;

public record Lesson(
        String group,
        String date,
        String dayOfWeek,
        String pairNumber,
        String time,
        List<SubLesson> subLessons // список окремих занять у цій клітинці (1 для звичайної, 2+ для вибіркових/підгруп)
) {
    // Одна пара в межах клітинки
    public record SubLesson(String room, String subject, String type, String teacher, String note) {}

    public boolean isSameAs(Lesson other) {
        if (other == null) return false;
        return this.subLessons.equals(other.subLessons);
    }
}