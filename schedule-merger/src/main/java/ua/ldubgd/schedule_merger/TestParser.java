package ua.ldubgd.schedule_merger;

import org.jsoup.Connection;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;

import java.net.URLEncoder;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.List;

public class TestParser {

    private static final String URL = "https://rozklad.ldubgd.edu.ua/cgi-bin/timetable.cgi?n=700";
    private static final Charset WIN_1251 = Charset.forName("windows-1251");

    public static void main(String[] args) throws Exception {
        // 1. Вказуємо список груп, які хочемо об'єднати (підстав свої реальні назви)
        List<String> groups = List.of("ЦБ21к", "ЦБ22к","ЦБі21к","КН21к");
        String startDate = "14.12.2026";
        String endDate = "20.12.2026";

        // 2. Спільний список, куди зберуться пари всіх груп
        List<Lesson> allLessons = new ArrayList<>();

        for (String group : groups) {
            System.out.println("Завантажую розклад для групи: " + group + "...");
            List<Lesson> groupLessons = fetchLessonsForGroup(group, startDate, endDate);
            allLessons.addAll(groupLessons);
        }

        // 3. Виводимо об'єднаний результат
        System.out.println("\n=== УСЬОГО ЗНАЙДЕНО ПАР: " + allLessons.size() + " ===");
        for (Lesson lesson : allLessons) {
            System.out.println(lesson);
        }
    }

    // Окремий метод, який отримує і парсить розклад для ОДНІЄЇ групи
    private static List<Lesson> fetchLessonsForGroup(String group, String startDate, String endDate) throws Exception {
        String encodedGroup = URLEncoder.encode(group, WIN_1251);

        String body = "faculty=0"
                + "&teacher="
                + "&course=0"
                + "&group=" + encodedGroup
                + "&sdate=" + startDate
                + "&edate=" + endDate
                + "&n=700";

        Connection.Response response = Jsoup.connect(URL)
                .method(Connection.Method.POST)
                .header("Content-Type", "application/x-www-form-urlencoded")
                .requestBody(body)
                .timeout(15000)
                .execute();

        String html = new String(response.bodyAsBytes(), WIN_1251);
        Document doc = Jsoup.parse(html);

        List<Lesson> lessons = new ArrayList<>();
        Elements rows = doc.select("table.table tbody tr");

        for (Element row : rows) {
            Elements cols = row.select("td");
            if (cols.size() < 3) continue;

            String pairNumber = cols.get(0).text().trim();
            String time = cols.get(1).text().trim();

            Element infoCell = cols.get(2);
            String subject = infoCell.select(".p_name").text().trim();
            if (subject.isEmpty()) continue;

            String room = infoCell.select(".room_name").text().trim();
            String type = infoCell.select(".p_type_name").text().trim();
            String teacher = infoCell.select(".t_name").text().trim();

            Lesson.SubLesson sub = new Lesson.SubLesson(room, subject, type, teacher, "");
            lessons.add(new Lesson(group, "", "", pairNumber, time, List.of(sub)));
        }

        return lessons;
    }
}