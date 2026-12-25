package com.dali.noveldownloader;

import java.util.ArrayList;
import java.util.List;

/**
 * 阅读器翻页切页 + 阅读设置（纯逻辑，无 Android 依赖，可离线自测）。
 * 翻页模式下把当前章正文按一屏字数切页：优先在段落边界断页，
 * 其次句末标点，最后才硬切；所有页拼起来与原文逐字相等，不丢字。
 * 进度以「章内字符偏移」定位，切换翻页方式/字号不丢位置。
 */
public final class ReaderPaging {

    private ReaderPaging() {
    }

    // 翻页方式
    public static final int MODE_SCROLL = 0; // 上下滚动
    public static final int MODE_TAP = 1;    // 点击翻页
    public static final int MODE_SWIPE = 2;  // 左右滑动翻页
    public static final String[] MODE_NAMES = {"上下滚动", "点击翻页", "左右滑动"};

    // 翻页效果
    public static final int EFFECT_NONE = 0;
    public static final int EFFECT_SLIDE = 1;
    public static final int EFFECT_COVER = 2;
    public static final int EFFECT_FADE = 3;
    public static final String[] EFFECT_NAMES = {"无动画", "滑动", "覆盖", "淡入淡出"};

    // 字体
    public static final int FONT_DEFAULT = 0;
    public static final int FONT_SANS = 1;  // 黑体
    public static final int FONT_SERIF = 2; // 宋体
    public static final int FONT_KAI = 3;   // 楷体
    public static final String[] FONT_NAMES = {"系统默认", "黑体", "宋体", "楷体"};

    // 行距
    public static final int LINE_COMPACT = 0;
    public static final int LINE_STANDARD = 1;
    public static final int LINE_LOOSE = 2;
    public static final String[] LINE_NAMES = {"紧凑", "标准", "宽松"};

    // 阅读背景
    public static final int BG_THEME = 0;
    public static final int BG_CREAM = 1; // 米黄
    public static final int BG_GREEN = 2; // 护眼绿
    public static final int BG_BLACK = 3; // 纯黑
    public static final String[] BG_NAMES = {"跟随主题", "米黄", "护眼绿", "纯黑"};

    public static final class Settings {
        public int mode = MODE_SCROLL;
        public int effect = EFFECT_SLIDE;
        public int font = FONT_DEFAULT;
        public int line = LINE_STANDARD;
        public int bg = BG_THEME;
        public int fontSp = 18;
        public int swipeDir = 0; //0左滑下一页 1右滑下一页
        public int tapDir = 0; //0左上一页右下一页 1左下一页右上一页

        public float lineSpacing() {
            if (line == LINE_COMPACT) {
                return 1.35f;
            }
            if (line == LINE_LOOSE) {
                return 1.9f;
            }
            return 1.6f;
        }

        /** 序列化成一行存偏好；解码时逐项钳制，坏数据回默认值。 */
        public String encode() {
            return mode + "," + effect + "," + font + "," + line
                    + "," + bg + "," + fontSp + "," + swipeDir + "," + tapDir;
        }

        public static Settings decode(String s, int fallbackFontSp) {
            Settings out = new Settings();
            if (fallbackFontSp >= 14 && fallbackFontSp <= 26) {
                out.fontSp = fallbackFontSp;
            }
            if (s == null) {
                return out;
            }
            String[] f = s.split(",");
            out.mode = clamp(parse(f, 0, out.mode), 0, MODE_NAMES.length - 1);
            out.effect = clamp(parse(f, 1, out.effect), 0,
                    EFFECT_NAMES.length - 1);
            out.font = clamp(parse(f, 2, out.font), 0, FONT_NAMES.length - 1);
            out.line = clamp(parse(f, 3, out.line), 0, LINE_NAMES.length - 1);
            out.bg = clamp(parse(f, 4, out.bg), 0, BG_NAMES.length - 1);
            out.fontSp = clamp(parse(f, 5, out.fontSp), 14, 26);
            out.swipeDir = clamp(parse(f, 6, 0), 0, 1);
            out.tapDir = clamp(parse(f, 7, 0), 0, 1);
            return out;
        }

        private static int parse(String[] f, int i, int fallback) {
            if (i >= f.length) {
                return fallback;
            }
            try {
                return Integer.parseInt(f[i].trim());
            } catch (Exception e) {
                return fallback;
            }
        }

        private static int clamp(int v, int lo, int hi) {
            return v < lo ? lo : (v > hi ? hi : v);
        }
    }

    public static final class Page {
        public final int start; // 章内字符偏移（含）
        public final int end;   // 章内字符偏移（不含）
        public final String text;

        Page(int start, int end, String text) {
            this.start = start;
            this.end = end;
            this.text = text;
        }
    }

    /**
     * 按一屏字数切页。断页优先级：段落边界（空行/换行）> 句末标点
     * > 硬切；只在 [55%, 100%] 区间内找软边界，免得一页太空。
     * 拼接所有页文本与原文逐字相等。
     */
    public static List<Page> paginate(String body, int charsPerPage) {
        List<Page> out = new ArrayList<Page>();
        String text = body == null ? "" : body;
        int limit = charsPerPage < 50 ? 50 : charsPerPage;
        if (text.length() == 0) {
            out.add(new Page(0, 0, ""));
            return out;
        }
        int pos = 0;
        while (pos < text.length()) {
            int remain = text.length() - pos;
            if (remain <= limit) {
                out.add(new Page(pos, text.length(),
                        text.substring(pos)));
                break;
            }
            int hard = pos + limit;
            int floor = pos + (int) (limit * 0.55);
            int cut = lastIndexOfAny(text, floor, hard,
                    new String[]{"\n\n", "\n"});
            if (cut <= pos) {
                cut = lastSentenceEnd(text, floor, hard);
            }
            if (cut <= pos) {
                cut = hard;
                // 不把代理对（emoji 等）劈成两半
                if (cut < text.length()
                        && Character.isHighSurrogate(text.charAt(cut - 1))
                        && Character.isLowSurrogate(text.charAt(cut))) {
                    cut--;
                }
            }
            out.add(new Page(pos, cut, text.substring(pos, cut)));
            pos = cut;
        }
        return out;
    }

    /** 在 [floor, hard] 内找最后一个段落边界，返回边界之后的位置。 */
    private static int lastIndexOfAny(String text, int floor, int hard,
                                      String[] marks) {
        int best = -1;
        for (int m = 0; m < marks.length; m++) {
            int idx = text.lastIndexOf(marks[m], hard - marks[m].length());
            if (idx >= floor) {
                int after = idx + marks[m].length();
                if (after > best && after <= hard) {
                    best = after;
                }
            }
        }
        return best;
    }

    /** 在 [floor, hard] 内找最后一个句末标点，返回标点之后的位置。 */
    private static int lastSentenceEnd(String text, int floor, int hard) {
        for (int i = hard - 1; i >= floor; i--) {
            char c = text.charAt(i);
            if (c == '。' || c == '！' || c == '？' || c == '；'
                    || c == '.' || c == '!' || c == '?') {
                return i + 1;
            }
        }
        return -1;
    }

    /**
     * 按真实排版行高切页（v2.2）：调用方用 StaticLayout 按当前字体/
     * 字号/行距/页宽算出每行的起止偏移与上下边，这里只做纯逻辑分组——
     * 每页装尽可能多的整行，页高（末行下边 - 首行上边）不超过可用高度，
     * 保证整页文字完整落在可视区内、最后一行不被切掉；单行本身比
     * 可用高度还高时该行独占一页。拼接所有页与原文逐字相等。
     */
    public static List<Page> paginateByLines(String body, int[] lineStarts,
                                             int[] lineTops,
                                             int[] lineBottoms,
                                             int availHeightPx) {
        List<Page> out = new ArrayList<Page>();
        String text = body == null ? "" : body;
        if (text.length() == 0) {
            out.add(new Page(0, 0, ""));
            return out;
        }
        if (lineStarts == null || lineTops == null || lineBottoms == null
                || lineStarts.length == 0
                || lineStarts.length != lineTops.length
                || lineStarts.length != lineBottoms.length) {
            return paginate(text, 600);
        }
        int avail = availHeightPx < 1 ? 1 : availHeightPx;
        int n = lineStarts.length;
        int line = 0;
        while (line < n) {
            int top = lineTops[line];
            int last = line;
            while (last + 1 < n
                    && lineBottoms[last + 1] - top <= avail) {
                last++;
            }
            int start = line == 0 ? 0 : lineStarts[line];
            if (start < 0) {
                start = 0;
            }
            if (start > text.length()) {
                start = text.length();
            }
            int end = last + 1 < n ? lineStarts[last + 1] : text.length();
            if (end <= start) {
                end = Math.min(text.length(), start + 1);
            }
            if (end > text.length()) {
                end = text.length();
            }
            out.add(new Page(start, end, text.substring(start, end)));
            line = last + 1;
        }
        return out;
    }

    /** 字符偏移落在第几页（偏移在页边界时归后一页，末尾归最后一页）。 */
    public static int pageIndexForOffset(List<Page> pages, int offset) {
        if (pages == null || pages.isEmpty()) {
            return 0;
        }
        for (int i = 0; i < pages.size(); i++) {
            if (offset < pages.get(i).end) {
                return i;
            }
        }
        return pages.size() - 1;
    }

    /**
     * 跨章翻页定位：给定当前章/页与每章页数，往后（delta=+1）或
     * 往前（delta=-1）翻一页，返回 {章, 页}；到全书首/尾返回 null。
     */
    public static int[] step(int chapter, int page, int delta,
                             int[] pageCounts) {
        if (pageCounts == null || pageCounts.length == 0 || delta == 0) {
            return null;
        }
        int ch = chapter;
        int pg = page + delta;
        while (ch >= 0 && ch < pageCounts.length) {
            if (pg < 0) {
                ch--;
                if (ch < 0) {
                    return null;
                }
                pg = pageCounts[ch] - 1;
            } else if (pg >= pageCounts[ch]) {
                pg -= pageCounts[ch];
                ch++;
                if (ch >= pageCounts.length) {
                    return null;
                }
            } else {
                return new int[]{ch, pg};
            }
        }
        return null;
    }

    /**
     * 估算一屏字数：中文全角字宽约 1em，行高 = 字号 × 行距，
     * 再留 8% 余量防溢出。字号越大一屏字越少。
     */
    public static int charsPerPage(int widthPx, int heightPx, int fontSp,
                                   float density, float lineSpacing) {
        if (widthPx <= 0 || heightPx <= 0 || fontSp <= 0 || density <= 0) {
            return 600;
        }
        double charPx = fontSp * density;
        int perLine = (int) (widthPx / charPx);
        int lines = (int) (heightPx / (charPx * lineSpacing));
        if (perLine < 5) {
            perLine = 5;
        }
        if (lines < 3) {
            lines = 3;
        }
        int n = (int) (perLine * lines * 0.92);
        if (n < 150) {
            n = 150;
        }
        if (n > 3000) {
            n = 3000;
        }
        return n;
    }
}
