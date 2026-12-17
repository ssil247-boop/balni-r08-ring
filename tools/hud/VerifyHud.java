import com.balni.r08ring.core.DiagLog;
import com.balni.r08ring.core.ExtraList;
import com.balni.r08ring.core.HudItem;
import com.balni.r08ring.core.HudLayout;
import com.balni.r08ring.core.HudModel;
import com.balni.r08ring.core.HudScene;
import com.balni.r08ring.core.RingAction;
import com.balni.r08ring.core.RingSettings;
import com.balni.r08ring.core.TextMetrics;

import javax.imageio.ImageIO;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontFormatException;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.font.FontRenderContext;
import java.awt.font.LineMetrics;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * 실제 한글 폰트(Noto Sans CJK KR)로 480x640 / 480x480 HUD 를 검사하고 미리보기 PNG 를 만든다.
 * 안드로이드 없이 core 패키지만 컴파일해 돌아간다.
 *
 * <pre>
 *   java -Djava.awt.headless=true -cp build/classes hud.VerifyHud [출력폴더]
 * </pre>
 */
public final class VerifyHud {

    private static final int[][] SIZES = {{480, 640}, {480, 480}};

    private static Font baseFont;
    private static final FontRenderContext FRC = new FontRenderContext(null, true, true);
    private static int failures = 0;
    /** 지금 그리는 화면에서 '접근성 켜기' 버튼에 커서가 있는지. */
    private static boolean accessFocused;
    private static final StringBuilder report = new StringBuilder();

    public static void main(String[] args) throws IOException {
        String outDir = args.length > 0 ? args[0] : ".";
        baseFont = loadFont();
        log("HUD 검증 — 실제 폰트: " + baseFont.getFontName());
        log("글래스 기준 480x640 / 480x480 두 화면 크기에서 글자 겹침·넘침을 검사합니다.");
        TextMetrics metrics = new TextMetrics() {
            @Override
            public float width(String text, float sizePx, boolean bold) {
                if (text == null || text.isEmpty()) {
                    return 0f;
                }
                return (float) font(sizePx, bold).getStringBounds(text, FRC).getWidth();
            }
        };

        List<HudModel> models = scenarios();
        for (int[] size : SIZES) {
            for (HudModel model : models) {
                HudScene scene = HudLayout.build(model, size[0], size[1], metrics);
                verify(scene, size[0], size[1], metrics, model.screen + "/" + size[0] + "x" + size[1]);
            }
        }

        File dir = new File(outDir);
        if (!dir.exists() && !dir.mkdirs()) {
            log("출력 폴더를 만들 수 없습니다: " + dir);
        }
        render(models, metrics, dir);

        log("");
        log(failures == 0 ? "결과: 글자 겹침 0건, 화면 밖 넘침 0건 — 통과" : "결과: 실패 " + failures + "건");
        File reportFile = new File(dir, "hud-report.txt");
        writeText(reportFile, report.toString());
        System.out.println(report);
        if (failures > 0) {
            System.exit(1);
        }
    }

    // ------------------------------------------------------------ 검사

    private static void verify(HudScene scene, int w, int h, TextMetrics metrics, String label) {
        int overlaps = 0;
        int overflows = 0;
        int outside = 0;
        List<HudItem> texts = new ArrayList<>();
        for (HudItem item : scene.items) {
            if (item.left < 0 || item.top < 0 || item.right > w || item.bottom > h) {
                outside++;
                log("  [" + label + "] 화면 밖: id=" + item.id + " rect=" + item.left + "," + item.top
                        + "," + item.right + "," + item.bottom);
            }
            if (item.isText() && item.text != null && !item.text.isEmpty()) {
                texts.add(item);
                float measured = metrics.width(item.text, item.size, item.bold);
                if (measured > item.width() + 1f) {
                    overflows++;
                    log("  [" + label + "] 가로 넘침: \"" + item.text + "\" " + measured + " > " + item.width());
                }
                if (item.size > item.height() + 8f) {
                    overflows++;
                    log("  [" + label + "] 세로 넘침: \"" + item.text + "\" size=" + item.size
                            + " height=" + item.height());
                }
            }
        }
        for (int i = 0; i < texts.size(); i++) {
            for (int j = i + 1; j < texts.size(); j++) {
                HudItem a = texts.get(i);
                HudItem b = texts.get(j);
                if (a.overlapsText(b)) {
                    overlaps++;
                    log("  [" + label + "] 겹침: \"" + a.text + "\" ↔ \"" + b.text + "\"");
                }
            }
        }
        failures += overlaps + overflows + outside;
        log(String.format("%-28s 글자 %2d개 · 겹침 %d · 넘침 %d · 화면밖 %d %s",
                label, texts.size(), overlaps, overflows, outside,
                (overlaps + overflows + outside) == 0 ? "OK" : "FAIL"));
    }

    // ------------------------------------------------------------ 그리기

    private static void render(List<HudModel> models, TextMetrics metrics, File dir) throws IOException {
        for (HudModel model : models) {
            String name = null;
            int w = 480;
            int h = 640;
            if (model.screen == HudModel.Screen.MAIN && HudModel.Link.CONNECTED == model.link
                    && !model.settings.isHideScreen() && model.battery == 82
                    && model.settings.isBatteryInStatus()) {
                name = "preview_glasses_r08.png";
            } else if (model.screen == HudModel.Screen.MAIN && !model.settings.isAlwaysActive()) {
                name = "preview_main_sleep_480x640.png";
            } else if (model.screen == HudModel.Screen.MAIN && model.accessibilityPrompt) {
                name = "preview_accessibility_480x640.png";
            } else if (model.screen == HudModel.Screen.MAIN && HudModel.Link.ERROR == model.link) {
                name = "preview_error_480x640.png";
            } else if (model.screen == HudModel.Screen.EXTRAS) {
                name = model.scrollTop > 0
                        ? "preview_extras_end_480x640.png" : "preview_extras_480x640.png";
            } else if (model.screen == HudModel.Screen.OPTIONS) {
                name = "preview_options_480x640.png";
            } else if (model.screen == HudModel.Screen.GUIDE) {
                name = "preview_guide_480x640.png";
            } else if (model.screen == HudModel.Screen.APPS) {
                name = "preview_apps_480x640.png";
            } else if (model.screen == HudModel.Screen.DIAG) {
                name = "preview_diag_480x640.png";
            }
            if (name == null) {
                continue;
            }
            draw(HudLayout.build(model, w, h, metrics), w, h, new File(dir, name));
            if (name.startsWith("preview_glasses_r08")) {
                draw(HudLayout.build(model, 480, 480, metrics), 480, 480,
                        new File(dir, "preview_main_480x480.png"));
                // 커서가 '스마트링 작동(절전/상시)' 칸으로 내려온 모습(1.3 포커스 강조).
                String before = model.focusAction;
                model.focusAction = HudLayout.ACTION_SWITCH;
                draw(HudLayout.build(model, w, h, metrics), w, h,
                        new File(dir, "preview_main_switch_focus_480x640.png"));
                // 커서가 1터치 줄에 있을 때도 같은 강조인지.
                model.focusAction = HudLayout.PREFIX_ROW + "1";
                draw(HudLayout.build(model, w, h, metrics), w, h,
                        new File(dir, "preview_main_row_focus_480x640.png"));
                model.focusAction = before;
            }
            if (name.startsWith("preview_accessibility")) {
                draw(HudLayout.build(model, 480, 480, metrics), 480, 480,
                        new File(dir, "preview_accessibility_480x480.png"));
                // 커서가 '접근성 켜기' 버튼으로 내려온 모습(1.2 포커스 강조)도 남긴다.
                String before = model.focusAction;
                model.focusAction = HudLayout.ACTION_ACCESSIBILITY;
                draw(HudLayout.build(model, 480, 640, metrics), 480, 640,
                        new File(dir, "preview_accessibility_focus_480x640.png"));
                model.focusAction = before;
            }
        }
    }

    private static void draw(HudScene scene, int w, int h, File out) throws IOException {
        BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setColor(new Color(0x0B0B0F));
        g.fillRect(0, 0, w, h);

        HudItem accessBox = scene.find(HudLayout.ID_ACCESS_BOX);
        accessFocused = accessBox != null && accessBox.focused;
        for (HudItem item : scene.items) {
            if (item.kind == HudItem.BOX) {
                drawBox(g, item);
            } else if (item.kind == HudItem.DIVIDER) {
                g.setColor(new Color(0x2A2A33));
                g.fillRect(item.left, item.top, item.width(), Math.max(1, item.height()));
            }
        }
        for (HudItem item : scene.items) {
            if (item.isText()) {
                drawText(g, item);
            }
        }
        g.dispose();
        ImageIO.write(image, "png", out);
        log("미리보기 저장: " + out.getPath());
    }

    /** HudView.drawBox 와 같은 색·두께로 그린다(1.2 부터 포커스는 흰 테두리 + 왼쪽 막대). */
    private static void drawBox(Graphics2D g, HudItem item) {
        boolean pill = item.id == HudLayout.ID_MODE_PILL_BOX;
        boolean button = item.id == HudLayout.ID_CONNECT_BOX || item.id == HudLayout.ID_GUIDE_BOX;
        int radius = pill ? item.height() / 2 : Math.min(14, item.height() / 3);
        if (item.id == HudLayout.ID_ACCESS_BOX) {
            g.setColor(new Color(item.focused ? 0x4A3814 : 0x2E2410));
            g.fillRoundRect(item.left, item.top, item.width(), item.height(), radius, radius);
            g.setColor(new Color(item.focused ? 0xFFE082 : 0xFFC46B));
            g.setStroke(new BasicStroke(item.focused ? 4.5f : 2.5f));
            g.drawRoundRect(item.left + 1, item.top + 1, item.width() - 2, item.height() - 2, radius, radius);
            drawFocusBar(g, item);
            return;
        }
        if (button) {
            g.setColor(new Color(item.focused ? 0x249658 : 0x1C7A46));
            g.fillRoundRect(item.left, item.top, item.width(), item.height(), radius, radius);
            g.setColor(item.focused ? Color.WHITE : new Color(0x39D98A));
            g.setStroke(new BasicStroke(item.focused ? 4.5f : 2.5f));
            g.drawRoundRect(item.left + 1, item.top + 1, item.width() - 2, item.height() - 2, radius, radius);
            drawFocusBar(g, item);
            return;
        }
        if (pill) {
            g.setColor(item.selected ? new Color(0x1C7A46) : new Color(0x232330));
            g.fillRoundRect(item.left, item.top, item.width(), item.height(), radius, radius);
            g.setColor(item.selected ? new Color(0x39D98A) : new Color(0x555566));
            g.setStroke(new BasicStroke(1.6f));
            g.drawRoundRect(item.left, item.top, item.width(), item.height(), radius, radius);
            return;
        }
        g.setColor(item.focused ? new Color(0x16281F) : new Color(0x15151B));
        g.fillRoundRect(item.left, item.top, item.width(), item.height(), radius, radius);
        if (item.focused) {
            g.setColor(Color.WHITE);
            g.setStroke(new BasicStroke(4.5f));
            g.drawRoundRect(item.left + 1, item.top + 1, item.width() - 2, item.height() - 2, radius, radius);
            drawFocusBar(g, item);
        } else if (item.selected) {
            g.setColor(new Color(0x2E6E4C));
            g.setStroke(new BasicStroke(1.6f));
            g.drawRoundRect(item.left + 1, item.top + 1, item.width() - 2, item.height() - 2, radius, radius);
        }
    }

    /** 포커스된 상자 왼쪽의 흰 세로 막대(커서 위치 표시). */
    private static void drawFocusBar(Graphics2D g, HudItem item) {
        if (!item.focused) {
            return;
        }
        float barWidth = Math.max(4f, Math.min(7f, item.height() * 0.10f));
        float inset = Math.max(3f, item.height() * 0.12f);
        if (item.bottom - inset <= item.top + inset) {
            return;
        }
        float cx = item.left + inset + barWidth / 2f;
        g.setColor(Color.WHITE);
        g.fillRoundRect(Math.round(cx - barWidth / 2f), Math.round(item.top + inset),
                Math.round(barWidth), Math.round(item.bottom - item.top - inset * 2f),
                Math.round(barWidth), Math.round(barWidth));
    }

    private static void drawText(Graphics2D g, HudItem item) {
        Font font = font(item.size, item.bold);
        g.setFont(font);
        LineMetrics lm = font.getLineMetrics(item.text, FRC);
        int baseline = (int) (item.centerY() + (lm.getAscent() - lm.getDescent()) / 2f);
        int x = item.left;
        if (item.align == HudItem.ALIGN_CENTER) {
            x = item.left + (int) ((item.width() - g.getFontMetrics(font).stringWidth(item.text)) / 2f);
        } else if (item.align == HudItem.ALIGN_RIGHT) {
            x = item.right - g.getFontMetrics(font).stringWidth(item.text);
        }
        Color color;
        switch (item.id) {
            case HudLayout.ID_STATUS:
                color = item.text.startsWith("절전") ? new Color(0xFFC46B) : new Color(0xE8E8EE);
                break;
            case HudLayout.ID_STATUS_RIGHT:
                color = new Color(0x8FE3B0);
                break;
            case HudLayout.ID_MESSAGE:
            case HudLayout.ID_HINT:
                color = new Color(0x9A9AA6);
                break;
            case HudLayout.ID_ALERT:
                color = new Color(0xFFC46B);
                break;
            case HudLayout.ID_ACCESS_TEXT:
                color = accessFocused ? Color.WHITE : new Color(0xFFC46B);
                break;
            case HudLayout.ID_CONNECT_TEXT:
            case HudLayout.ID_GUIDE_TEXT:
                color = Color.WHITE;
                break;
            case HudLayout.ID_MODE_PILL_TEXT:
                color = new Color(0xEAFFF2);
                break;
            case HudLayout.ID_TITLE:
            case HudLayout.ID_EXTRAS_LABEL:
            case HudLayout.ID_GUIDE_LINE:
                color = new Color(0xF2F2F6);
                break;
            case HudLayout.ID_LIST_VALUE:
                color = new Color(0x8FE3B0);
                break;
            default:
                color = item.dimmed ? new Color(0x6C6C79) : new Color(0xF2F2F6);
                break;
        }
        g.setColor(color);
        g.drawString(item.text, x, baseline);
    }

    // ------------------------------------------------------------ 준비물

    private static Font loadFont() {
        String[] candidates = {
                "/usr/share/fonts/pickle-hwp/NotoSansCJKkr-Regular.ttf",
                "/usr/share/fonts/opentype/noto/NotoSansCJKkr-Regular.otf",
                "/usr/share/fonts/opentype/noto/NotoSansCJK-Regular.ttc",
                "/usr/share/fonts/truetype/noto/NotoSansCJK-Regular.ttc"
        };
        for (String path : candidates) {
            File file = new File(path);
            if (!file.isFile()) {
                continue;
            }
            try {
                return Font.createFont(Font.TRUETYPE_FONT, file);
            } catch (FontFormatException | IOException ignored) {
                // 다음 후보
            }
        }
        return new Font("SansSerif", Font.PLAIN, 20);
    }

    private static Font font(float size, boolean bold) {
        return baseFont.deriveFont(bold ? Font.BOLD : Font.PLAIN, size);
    }

    private static void log(String line) {
        report.append(line).append('\n');
    }

    private static void writeText(File file, String text) {
        try {
            java.nio.file.Files.writeString(file.toPath(), text,
                    java.nio.charset.StandardCharsets.UTF_8);
        } catch (IOException exception) {
            System.err.println("보고서 저장 실패: " + exception);
        }
    }

    // ------------------------------------------------------------ 화면 시나리오

    private static List<HudModel> scenarios() {
        List<HudModel> models = new ArrayList<>();
        models.add(main(HudModel.Link.CONNECTED, 82, false, false, false, true));
        models.add(main(HudModel.Link.DISCONNECTED, -1, false, false, false, true));
        models.add(main(HudModel.Link.SCANNING, -1, false, false, false, true));
        models.add(main(HudModel.Link.CONNECTING, -1, false, false, false, true));
        models.add(main(HudModel.Link.CONNECTED, 12, true, false, false, true));
        models.add(main(HudModel.Link.CONNECTED, 82, false, true, false, true));
        models.add(main(HudModel.Link.ERROR, -1, false, false, false, true));
        models.add(errorWithReason());
        models.add(needsAccessibility());
        models.add(main(HudModel.Link.CONNECTED, 82, false, false, true, true));
        models.add(main(HudModel.Link.CONNECTED, 82, false, false, false, false));
        models.add(options());
        models.add(extras());
        models.add(extrasEnd());
        models.add(apps());
        models.add(guide());
        models.add(diagLog());
        return models;
    }

    private static HudModel main(HudModel.Link link, int battery, boolean charging, boolean sleeping,
                                 boolean dnd, boolean batteryVisible) {
        HudModel model = new HudModel();
        model.screen = HudModel.Screen.MAIN;
        model.link = link;
        model.battery = battery;
        model.charging = charging;
        model.settings.setAlwaysActive(!sleeping);
        model.settings.setHideScreen(dnd);
        model.settings.setBatteryInStatus(batteryVisible);
        model.slotLabels = model.settings.slotLabels(java.util.Collections.emptyMap());
        if (dnd) {
            model.message = "화면 가리기 켜짐 · 길게 누르면 다시 보입니다";
        }
        return model;
    }

    private static HudModel options() {
        HudModel model = new HudModel();
        model.screen = HudModel.Screen.OPTIONS;
        model.title = "3터치 동작";
        model.listLabels = RingAction.labels();
        model.selectedIndex = 5;
        model.focusAction = "list:5";
        return model;
    }

    private static HudModel extras() {
        HudModel model = new HudModel();
        model.screen = HudModel.Screen.EXTRAS;
        model.title = "부가기능";
        List<ExtraList.Row> rows = ExtraList.rows(model.settings);
        model.listLabels = new String[rows.size()];
        model.listValues = new String[rows.size()];
        model.listDisabled = new boolean[rows.size()];
        for (int i = 0; i < rows.size(); i++) {
            model.listLabels[i] = rows.get(i).label;
            model.listValues[i] = rows.get(i).value;
            model.listDisabled[i] = !rows.get(i).enabled;
        }
        model.focusAction = "list:0";
        return model;
    }

    /** 1.9 — 부가기능 맨 아래: '접근성 자동 유지(Self-arm)' 줄과 완료 안내가 함께 보이는 화면. */
    private static HudModel extrasEnd() {
        HudModel model = extras();
        int last = model.listLabels.length - 1;
        model.scrollTop = last;
        model.focusAction = "list:" + last;
        model.message = "자동 유지 완료 — 워치독 pid 4321 · 1초 전";
        return model;
    }

    private static HudModel apps() {
        HudModel model = new HudModel();
        model.screen = HudModel.Screen.APPS;
        model.title = "앱 실행 고르기";
        model.listLabels = new String[]{
                "로키드 실행기", "네이버 지도", "카메라", "설정", "음악", "Balni 내비게이션", "시계"
        };
        model.focusAction = "list:0";
        return model;
    }

    private static HudModel guide() {
        HudModel model = new HudModel();
        model.screen = HudModel.Screen.GUIDE;
        model.title = "접근성 켜기";
        model.guideLines = new String[]{
                "설정에서 'Balni 스마트링'을 켜 주세요.",
                "켠 뒤 돌아오면 자동으로 이어집니다.",
                "한 번만 하면 됩니다."
        };
        model.focusAction = "guide";
        return model;
    }

    /** 1.8 — 진단 로그 화면(접근성 연결·태스크 닫힘·마지막 반지 키). */
    private static HudModel diagLog() {
        HudModel model = new HudModel();
        model.screen = HudModel.Screen.DIAG;
        model.title = "진단 로그";
        long now = System.currentTimeMillis();
        String[] labels = {
                DiagLog.keyLine(now - 15_000L, now, 85, "R08-1234"),
                DiagLog.line(now - 42_000L, now, "앱 태스크 닫힘 — 감시 재예약"),
                DiagLog.line(now - 42_500L, now, "접근성 다시 켜짐"),
                DiagLog.line(now - 48_500L, now, "접근성 꺼짐 감지"),
                DiagLog.line(now - 49_000L, now, "셸로 접근성 다시 켬"),
                DiagLog.keyLine(now - 90_000L, now, 87, "R08-1234"),
                DiagLog.line(now - 3_600_000L, now, "감시 서비스 시작"),
                DiagLog.line(now - 3_601_000L, now, "접근성 연결"),
        };
        model.listLabels = labels;
        model.message = "2터치 뒤로 · 누르면 새로 고침";
        model.focusAction = "list:0";
        return model;
    }

    /** 연결 오류 + 사유(반지 못 찾음 — 폰 QRing 연결 해제). */
    private static HudModel errorWithReason() {
        HudModel model = main(HudModel.Link.ERROR, -1, false, false, false, true);
        model.linkDetail = "반지 못 찾음 — 폰 QRing 연결 해제";
        return model;
    }

    /** 접근성이 꺼져 있어 '접근성 켜기 (설정 열기)' 버튼이 뜬 화면. */
    private static HudModel needsAccessibility() {
        HudModel model = main(HudModel.Link.DISCONNECTED, -1, false, false, false, true);
        model.accessibilityPrompt = true;
        model.message = "접근성만 켜면 반지 조작이 됩니다";
        model.messageAction = HudLayout.ACTION_ACCESSIBILITY;
        return model;
    }
}
