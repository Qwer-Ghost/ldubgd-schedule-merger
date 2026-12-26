package ua.ldubgd.schedule_merger;

import org.jsoup.Connection;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;
import org.springframework.stereotype.Service;

import java.net.URLEncoder;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class ScheduleService {

    private static final String URL = "https://rozklad.ldubgd.edu.ua/cgi-bin/timetable.cgi?n=700";
    private static final Charset WIN_1251 = Charset.forName("windows-1251");
    private static final Pattern SUBGROUP_PATTERN = Pattern.compile("(?i)(\\(?\\d?\\s*підгр\\.?\\s*\\d?\\)?|\\(?підгрупа\\s*\\d\\)?)");
    private static final Pattern DATE_HEADER_PATTERN = Pattern.compile("(\\d{2}\\.\\d{2}\\.\\d{4})\\s*(.*)");

    // Шаблони повідомлень про зміни в розкладі
    private static final Pattern MOVED_ROOM_PATTERN = Pattern.compile(
            "(?i)Увага!\\s*Заняття перенесено у іншу аудиторію\\s+([^!]+)!"
    );
    private static final Pattern REPLACEMENT_PATTERN = Pattern.compile(
            "(?i)Увага!\\s*Заміна!\\s*(.+?замість:\\s*[А-ЯІЇЄҐа-яіїєґ'\\-\\s\\.]+?)(?=\\s+[А-ЯІЇЄҐ][а-яіїєґ]+\\s+.*\\(|\\s*$)"
    );

    public List<Lesson> getMergedSchedule(List<String> groups, String startDate, String endDate) {
        List<Lesson> allLessons = new ArrayList<>();
        for (String group : groups) {
            String trimmed = group.trim();
            try {
                List<Lesson> found = fetchLessonsForGroup(trimmed, startDate, endDate);
                System.out.println("Група [" + trimmed + "] -> знайдено пар: " + found.size());
                allLessons.addAll(found);
            } catch (Exception e) {
                System.err.println("Помилка для групи " + trimmed + ": " + e.getMessage());
            }
        }
        return allLessons;
    }

    private List<Lesson> fetchLessonsForGroup(String group, String startDate, String endDate) throws Exception {
        String encodedGroup = URLEncoder.encode(group, WIN_1251);
        String body = "faculty=0&teacher=&course=0&group=" + encodedGroup
                + "&sdate=" + startDate + "&edate=" + endDate + "&n=700";

        Connection.Response response = Jsoup.connect(URL)
                .method(Connection.Method.POST)
                .header("Content-Type", "application/x-www-form-urlencoded")
                .requestBody(body)
                .timeout(15000)
                .execute();

        String html = new String(response.bodyAsBytes(), WIN_1251);
        Document doc = Jsoup.parse(html);

        List<Lesson> lessons = new ArrayList<>();
        Elements tables = doc.select("table.table");

        for (Element table : tables) {
            String date = "";
            String dayOfWeek = "";
            Element prev = table.previousElementSibling();
            while (prev != null) {
                String text = prev.text().trim();
                Matcher dm = DATE_HEADER_PATTERN.matcher(text);
                if (dm.find()) {
                    date = dm.group(1).trim();
                    dayOfWeek = dm.group(2).trim();
                    break;
                }
                prev = prev.previousElementSibling();
            }

            Elements rows = table.select("tbody tr");
            for (Element row : rows) {
                Elements cols = row.select("td");
                if (cols.size() < 3) continue;

                String pairNumber = cols.get(0).text().trim();
                String time = cols.get(1).text().trim();
                Element infoCell = cols.get(2);

                // 1. Витягуємо попередження про відміну / перенесення / заміну з усієї клітинки
                String fullCellText = infoCell.text();
                boolean isCancelled = fullCellText.toLowerCase().contains("заняття відмінено");

                String movedRoom = "";
                Matcher moveMatcher = MOVED_ROOM_PATTERN.matcher(fullCellText);
                if (moveMatcher.find()) {
                    movedRoom = moveMatcher.group(1).trim();
                }

                String replacementText = "";
                Matcher replMatcher = REPLACEMENT_PATTERN.matcher(fullCellText);
                if (replMatcher.find()) {
                    replacementText = replMatcher.group(1).trim();
                }

                List<Lesson.SubLesson> subLessons = new ArrayList<>();

                String cellHtml = infoCell.html();
                String[] chunks = cellHtml.contains("room_name")
                        ? cellHtml.split("(?i)(?=<span[^>]*class=['\"]?room_name)")
                        : new String[]{cellHtml};

                for (String chunk : chunks) {
                    Document part = Jsoup.parseBodyFragment(chunk);
                    String subject = part.select(".p_name").text().trim();
                    if (subject.isEmpty()) continue;

                    String room = part.select(".room_name").text().trim();
                    String type = part.select(".p_type_name").text().trim();
                    String teacher = part.select(".t_name").text().trim();

                    String partText = part.text();
                    List<String> notes = new ArrayList<>();

                    Matcher m = SUBGROUP_PATTERN.matcher(partText);
                    if (m.find()) {
                        notes.add(m.group(1).trim());
                    } else if (partText.contains("Збірна група")) {
                        notes.add(partText.substring(partText.indexOf("Збірна група")).trim());
                    } else if (partText.contains("Потік")) {
                        notes.add(partText.substring(partText.indexOf("Потік")).trim());
                    }

                    // 2. Підставляємо зміни, якщо вони були в цій парі
                    if (!movedRoom.isEmpty()) {
                        room = movedRoom;
                        notes.add("Перенесено");
                    }
                    if (!replacementText.isEmpty()) {
                        teacher = "Заміна: " + replacementText;
                    }
                    if (isCancelled) {
                        notes.add("ВІДМІНЕНО");
                    }

                    String note = String.join(" | ", notes);
                    subLessons.add(new Lesson.SubLesson(room, subject, type, teacher, note));
                }

                if (!subLessons.isEmpty()) {
                    lessons.add(new Lesson(group, date, dayOfWeek, pairNumber, time, subLessons));
                }
            }
        }
        return lessons;
    }
}