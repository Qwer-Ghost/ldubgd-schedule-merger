package ua.ldubgd.schedule_merger;

import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;

@RestController
public class ScheduleController {

    private final ScheduleService scheduleService;
    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("dd.MM.yyyy");

    private static final Map<Integer, String> DEFAULT_TIMES = Map.of(
            1, "09:15\n–\n10:35",
            2, "10:50\n–\n12:10",
            3, "12:25\n–\n13:45",
            4, "14:30\n–\n15:50",
            5, "16:00\n–\n17:20"
    );

    public ScheduleController(ScheduleService scheduleService) {
        this.scheduleService = scheduleService;
    }

    @GetMapping(value = "/api/schedule/print", produces = MediaType.TEXT_HTML_VALUE + ";charset=UTF-8")
    public String getPrintableSchedule(
            @RequestParam String groups,
            @RequestParam String sdate,
            @RequestParam String edate
    ) {
        List<String> groupList = Arrays.stream(groups.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();

        List<Lesson> allLessons = scheduleService.getMergedSchedule(groupList, sdate, edate);

        Map<LocalDate, List<Lesson>> byDate = new TreeMap<>();
        for (Lesson l : allLessons) {
            if (l.date() == null || l.date().isBlank()) continue;
            try {
                LocalDate parsedDate = LocalDate.parse(l.date().trim(), DATE_FMT);
                byDate.computeIfAbsent(parsedDate, k -> new ArrayList<>()).add(l);
            } catch (Exception ignored) {
            }
        }

        StringBuilder html = new StringBuilder();
        html.append("""
            <!DOCTYPE html>
            <html lang="uk">
            <head>
                <meta charset="UTF-8">
                <title>Об'єднаний розклад</title>
                <link rel="stylesheet" href="/style.css?v=3">
                <style>
                    @keyframes spin { 0% { transform: rotate(0deg); } 100% { transform: rotate(360deg); } }
                </style>
                <script src="https://cdnjs.cloudflare.com/ajax/libs/html2pdf.js/0.10.1/html2pdf.bundle.min.js"></script>
            </head>
            <body>
            <div class="controls no-print">
                <a href="/">← Назад до форми</a>
                <button onclick="window.print()">Друкувати</button>
                <button id="pdfBtn" class="btn-pdf" onclick="downloadPDF()">Завантажити PDF</button>
            </div>

            <div id="loading-overlay" class="no-print" style="
                display: none;
                position: fixed;
                top: 0; left: 0;
                width: 100vw; height: 100vh;
                background: #ffffff;
                z-index: 9999;
                flex-direction: column;
                justify-content: center;
                align-items: center;
                font-family: Arial, sans-serif;
                font-size: 18px;
                font-weight: bold;
                color: #111;
            ">
                <div style="
                    width: 48px; height: 48px;
                    border: 5px solid #e0e0e0;
                    border-top: 5px solid #000;
                    border-radius: 50%;
                    animation: spin 0.8s linear infinite;
                    margin-bottom: 14px;
                "></div>
                <p style="margin: 0;">Генерую PDF, зачекайте кілька секунд...</p>
            </div>
            <div id="pdf-content">
        """);

        boolean hasAnyDay = false;

        for (Map.Entry<LocalDate, List<Lesson>> entry : byDate.entrySet()) {
            String dateStr = entry.getKey().format(DATE_FMT);
            List<Lesson> dayLessons = entry.getValue();
            String dayName = dayLessons.isEmpty() ? "" : dayLessons.get(0).dayOfWeek();

            int maxPair = 0;
            for (Lesson l : dayLessons) {
                try {
                    int p = Integer.parseInt(l.pairNumber().replaceAll("\\D", ""));
                    if (p > maxPair) maxPair = p;
                } catch (NumberFormatException ignored) {}
            }
            if (maxPair == 0) continue;
            hasAnyDay = true;

            Map<String, Map<Integer, Lesson>> grid = new HashMap<>();
            Map<Integer, String> pairTimes = new HashMap<>();
            for (String g : groupList) grid.put(g, new HashMap<>());
            for (Lesson l : dayLessons) {
                try {
                    int p = Integer.parseInt(l.pairNumber().replaceAll("\\D", ""));
                    grid.computeIfAbsent(l.group(), k -> new HashMap<>()).put(p, l);
                    if (!l.time().isBlank()) {
                        pairTimes.putIfAbsent(p, l.time().trim().replace(" ", "\n–\n"));
                    }
                } catch (NumberFormatException ignored) {}
            }

            boolean[][] skipped = new boolean[maxPair + 1][groupList.size()];

            html.append("<div class='day-sheet'>");
            html.append("<div class='day-header'>")
                    .append("<h2>").append(dayName.isEmpty() ? "РОЗКЛАД" : dayName).append("</h2>")
                    .append("<div class='date-label'>").append(dateStr).append("</div>")
                    .append("</div>");

            html.append("<table><thead><tr>")
                    .append("<th class='col-num'>№</th>")
                    .append("<th class='col-time'>Час</th>");
            for (String g : groupList) {
                html.append("<th>").append(g).append("</th>");
            }
            html.append("</tr></thead><tbody>");

            for (int p = 1; p <= maxPair; p++) {
                String timeText = pairTimes.getOrDefault(p, DEFAULT_TIMES.getOrDefault(p, ""));
                html.append("<tr>")
                        .append("<td class='col-num'>").append(p).append("</td>")
                        .append("<td class='col-time'>").append(timeText.replace("\n", "<br>")).append("</td>");

                for (int gi = 0; gi < groupList.size(); gi++) {
                    if (skipped[p][gi]) continue;

                    String g = groupList.get(gi);
                    Lesson current = grid.get(g).get(p);

                    if (current == null) {
                        html.append("<td class='empty-cell'></td>");
                    } else {
                        int colSpan = 1;
                        while (gi + colSpan < groupList.size() && !skipped[p][gi + colSpan]) {
                            Lesson right = grid.get(groupList.get(gi + colSpan)).get(p);
                            if (current.isSameAs(right)) {
                                colSpan++;
                            } else {
                                break;
                            }
                        }

                        int rowSpan = 1;
                        outer:
                        while (p + rowSpan <= maxPair) {
                            for (int c = 0; c < colSpan; c++) {
                                Lesson below = grid.get(groupList.get(gi + c)).get(p + rowSpan);
                                if (!current.isSameAs(below)) {
                                    break outer;
                                }
                            }
                            rowSpan++;
                        }

                        for (int r = 0; r < rowSpan; r++) {
                            for (int c = 0; c < colSpan; c++) {
                                if (r == 0 && c == 0) continue;
                                skipped[p + r][gi + c] = true;
                            }
                        }

                        html.append("<td");
                        if (colSpan > 1) html.append(" colspan='").append(colSpan).append("'");
                        if (rowSpan > 1) html.append(" rowspan='").append(rowSpan).append("'");
                        html.append(">");

                        for (Lesson.SubLesson sub : current.subLessons()) {
                            String extraClass = sub.note().contains("ВІДМІНЕНО") ? " cancelled" : "";
                            html.append("<div class='sub-lesson").append(extraClass).append("'>");
                            if (!sub.room().isEmpty()) {
                                html.append("<span class='room'>").append(sub.room()).append("</span>");
                            }
                            html.append("<span class='subject'>").append(sub.subject()).append("</span>");
                            if (!sub.type().isEmpty()) {
                                html.append(" <span class='type'>(").append(sub.type()).append(")</span>");
                            }
                            if (!sub.teacher().isEmpty()) {
                                html.append("<span class='teacher'>").append(sub.teacher()).append("</span>");
                            }
                            if (!sub.note().isEmpty()) {
                                html.append("<span class='stream-note'>").append(sub.note()).append("</span>");
                            }
                            html.append("</div>");
                        }

                        html.append("</td>");
                    }
                }
                html.append("</tr>");
            }
            html.append("</tbody></table></div>");
        }

        if (!hasAnyDay) {
            html.append("<p>На обрані дати пар не знайдено.</p>");
        }

        html.append("""
            </div>
            <script>
                function downloadPDF() {
                    const btn = document.getElementById('pdfBtn');
                    const overlay = document.getElementById('loading-overlay');
                    const element = document.getElementById('pdf-content');

                    const oldBtnText = btn.textContent;
                    btn.disabled = true;
                    btn.textContent = 'Формую PDF...';
                    overlay.style.display = 'flex';

                    const oldScrollY = window.scrollY;
                    window.scrollTo(0, 0);

                    setTimeout(() => {
                        const oldWidth = element.style.width;
                        element.style.width = '285mm';
                        element.classList.add('pdf-mode');

                        const sheets = element.querySelectorAll('.day-sheet');
                        const oldZooms = [];
                        const maxHeightPx = 735;

                        sheets.forEach((sheet, i) => {
                            oldZooms[i] = sheet.style.zoom;
                            sheet.style.zoom = 1;
                            const h = sheet.scrollHeight;
                            if (h > maxHeightPx) {
                                sheet.style.zoom = (maxHeightPx / h).toFixed(3);
                            }
                        });

                        const opt = {
                            margin:       [4, 4, 4, 4],
                            filename:     'rozklad.pdf',
                            image:        { type: 'jpeg', quality: 0.98 },
                            html2canvas:  { scale: 2, useCORS: true, scrollX: 0, scrollY: 0 },
                            jsPDF:        { unit: 'mm', format: 'a4', orientation: 'landscape' },
                            pagebreak:    { mode: ['css', 'legacy'] }
                        };

                        html2pdf().set(opt).from(element).save()
                            .catch(err => {
                                alert('Помилка під час створення PDF: ' + err.message);
                            })
                            .finally(() => {
                                sheets.forEach((sheet, i) => {
                                    sheet.style.zoom = oldZooms[i];
                                });
                                element.classList.remove('pdf-mode');
                                element.style.width = oldWidth;

                                overlay.style.display = 'none';
                                btn.disabled = false;
                                btn.textContent = oldBtnText;
                                window.scrollTo(0, oldScrollY);
                            });
                    }, 80);
                }
            </script>
            </body></html>
        """);
        return html.toString();
    }
}