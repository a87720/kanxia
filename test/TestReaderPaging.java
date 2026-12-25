import com.dali.noveldownloader.ReaderPaging;

import java.util.List;

/** v2.1 阅读器翻页切页 + 阅读设置离线自测。 */
public class TestReaderPaging {

    private static int passed = 0;

    private static void check(boolean cond, String name) {
        if (!cond) {
            throw new AssertionError("失败：" + name);
        }
        passed++;
        System.out.println("ok - " + name);
    }

    private static String join(List<ReaderPaging.Page> pages) {
        StringBuilder sb = new StringBuilder();
        for (ReaderPaging.Page p : pages) {
            sb.append(p.text);
        }
        return sb.toString();
    }

    public static void main(String[] args) {
        // ---- 切页不丢字、页长不超限 ----
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 60; i++) {
            sb.append("这是第").append(i).append("段正文，")
                    .append("内容内容内容内容内容。".repeat(6))
                    .append("\n\n");
        }
        String body = sb.toString();
        List<ReaderPaging.Page> pages = ReaderPaging.paginate(body, 500);
        check(pages.size() > 3, "长章切多页，实际" + pages.size());
        check(join(pages).equals(body), "所有页拼起来与原文逐字相等");
        boolean within = true;
        boolean contiguous = true;
        for (int i = 0; i < pages.size(); i++) {
            ReaderPaging.Page p = pages.get(i);
            if (p.text.length() > 500) {
                within = false;
            }
            if (p.end - p.start != p.text.length()) {
                contiguous = false;
            }
            if (i > 0 && pages.get(i - 1).end != p.start) {
                contiguous = false;
            }
        }
        check(within, "每页不超一屏字数");
        check(contiguous, "页偏移连续无缝");

        // ---- 段落边界优先 ----
        String para = "甲".repeat(300) + "\n\n" + "乙".repeat(300)
                + "\n\n" + "丙".repeat(300);
        List<ReaderPaging.Page> pp = ReaderPaging.paginate(para, 500);
        check(pp.get(0).text.endsWith("\n\n"),
                "断页落在段落边界，首尾=" + pp.get(0).text.length());
        check(join(pp).equals(para), "段落切页不丢字");

        // 无段落无标点：硬切也不丢字
        String flat = "字".repeat(1234);
        List<ReaderPaging.Page> fp = ReaderPaging.paginate(flat, 500);
        check(fp.size() == 3 && join(fp).equals(flat), "无边界硬切不丢字");

        // 句末标点断页
        String sent = "这是一句话。".repeat(120);
        List<ReaderPaging.Page> sp = ReaderPaging.paginate(sent, 400);
        check(sp.get(0).text.endsWith("。"), "无段落时在句号后断页");
        check(join(sp).equals(sent), "句号切页不丢字");

        // 空/短正文
        check(ReaderPaging.paginate("", 500).size() == 1, "空正文一页兜底");
        check(ReaderPaging.paginate(null, 500).size() == 1, "null 正文一页兜底");
        check(ReaderPaging.paginate("短", 500).get(0).text.equals("短"),
                "短正文一页");

        // ---- 偏移定位 ----
        check(ReaderPaging.pageIndexForOffset(pages, 0) == 0, "偏移0在第一页");
        int mid = pages.get(2).start + 1;
        check(ReaderPaging.pageIndexForOffset(pages, mid) == 2,
                "章内偏移定位到对应页");
        check(ReaderPaging.pageIndexForOffset(pages, body.length())
                == pages.size() - 1, "末尾偏移归最后一页");
        check(ReaderPaging.pageIndexForOffset(pages, pages.get(1).start) == 1,
                "页边界偏移归后一页");

        // ---- 跨章翻页定位 ----
        int[] counts = {3, 1, 4};
        int[] s1 = ReaderPaging.step(0, 2, 1, counts);
        check(s1 != null && s1[0] == 1 && s1[1] == 0, "翻完一章进下一章首页");
        int[] s2 = ReaderPaging.step(1, 0, 1, counts);
        check(s2 != null && s2[0] == 2 && s2[1] == 0, "单页章往后跨章");
        int[] s3 = ReaderPaging.step(2, 0, -1, counts);
        check(s3 != null && s3[0] == 1 && s3[1] == 0, "往回翻进上一章末页");
        int[] s4 = ReaderPaging.step(1, 0, -1, counts);
        check(s4 != null && s4[0] == 0 && s4[1] == 2, "往回翻进多页章末页");
        check(ReaderPaging.step(2, 3, 1, counts) == null, "全书最后一页再翻为空");
        check(ReaderPaging.step(0, 0, -1, counts) == null, "全书第一页往回为空");

        // ---- 一屏字数估算 ----
        int small = ReaderPaging.charsPerPage(1080, 1800, 16, 3f, 1.6f);
        int big = ReaderPaging.charsPerPage(1080, 1800, 24, 3f, 1.6f);
        check(small > big, "字号越大一屏字越少 " + small + ">" + big);
        int loose = ReaderPaging.charsPerPage(1080, 1800, 18, 3f, 1.9f);
        int tight = ReaderPaging.charsPerPage(1080, 1800, 18, 3f, 1.35f);
        check(tight > loose, "行距越紧一屏字越多");
        check(ReaderPaging.charsPerPage(0, 0, 18, 3f, 1.6f) > 0,
                "尺寸未知有兜底值");

        // ---- 阅读设置序列化/默认值/钳制 ----
        ReaderPaging.Settings def = ReaderPaging.Settings.decode(null, 18);
        check(def.mode == ReaderPaging.MODE_SCROLL
                && def.effect == ReaderPaging.EFFECT_SLIDE
                && def.font == ReaderPaging.FONT_DEFAULT
                && def.line == ReaderPaging.LINE_STANDARD
                && def.bg == ReaderPaging.BG_THEME
                && def.fontSp == 18, "设置默认值");
        ReaderPaging.Settings s = new ReaderPaging.Settings();
        s.mode = ReaderPaging.MODE_TAP;
        s.effect = ReaderPaging.EFFECT_COVER;
        s.font = ReaderPaging.FONT_SERIF;
        s.line = ReaderPaging.LINE_LOOSE;
        s.bg = ReaderPaging.BG_GREEN;
        s.fontSp = 21;
        ReaderPaging.Settings back =
                ReaderPaging.Settings.decode(s.encode(), 18);
        check(back.mode == s.mode && back.effect == s.effect
                && back.font == s.font && back.line == s.line
                && back.bg == s.bg && back.fontSp == 21, "设置序列化往返");
        ReaderPaging.Settings bad =
                ReaderPaging.Settings.decode("99,-1,abc,7,42,100", 18);
        check(bad.mode == ReaderPaging.MODE_SWIPE && bad.effect == 0
                && bad.font == ReaderPaging.FONT_DEFAULT
                && bad.line == ReaderPaging.LINE_LOOSE
                && bad.bg == ReaderPaging.BG_BLACK && bad.fontSp == 26,
                "坏设置逐项钳制");
        check(ReaderPaging.Settings.decode("", 20).fontSp == 20,
                "旧字号偏好迁移为默认字号");
        check(new ReaderPaging.Settings().lineSpacing() == 1.6f,
                "标准行距1.6");

        // ---- 按真实行高切页（v2.2 StaticLayout 度量分组）----
        // 模拟 25 行、每行 10 字、行高 40px，可用高度 200px -> 每页 5 行
        StringBuilder lb = new StringBuilder();
        int lineCount = 25;
        int[] starts = new int[lineCount];
        int[] tops = new int[lineCount];
        int[] bottoms = new int[lineCount];
        for (int i = 0; i < lineCount; i++) {
            starts[i] = i * 10;
            tops[i] = i * 40;
            bottoms[i] = i * 40 + 40;
            lb.append("字".repeat(10));
        }
        String lineBody = lb.toString();
        List<ReaderPaging.Page> lp = ReaderPaging.paginateByLines(
                lineBody, starts, tops, bottoms, 200);
        check(lp.size() == 5, "行高切页每页5行共5页，实际" + lp.size());
        check(join(lp).equals(lineBody), "行高切页不丢字");
        boolean heightOk = true;
        for (int i = 0; i < lp.size(); i++) {
            int firstLine = lp.get(i).start / 10;
            int lastLine = (lp.get(i).end - 1) / 10;
            if (bottoms[lastLine] - tops[firstLine] > 200) {
                heightOk = false;
            }
        }
        check(heightOk, "每页高度不超过可用高度（末行不被切）");
        // 可用高度只够 4 行半 -> 每页 4 行，宁可留白不切行
        List<ReaderPaging.Page> lp2 = ReaderPaging.paginateByLines(
                lineBody, starts, tops, bottoms, 190);
        check(lp2.size() == 7 && join(lp2).equals(lineBody),
                "高度不够整行时少装一行不切字，实际" + lp2.size() + "页");
        // 单行比可用高度还高：该行独占一页，不死循环不丢字
        List<ReaderPaging.Page> lp3 = ReaderPaging.paginateByLines(
                lineBody, starts, tops, bottoms, 30);
        check(lp3.size() == lineCount && join(lp3).equals(lineBody),
                "超高单行独占一页");
        // 行高不一（段落空行/标题行）：按实际上下边分组
        int[] ls2 = {0, 10, 20, 30, 40};
        int[] lt2 = {0, 40, 110, 150, 190};
        int[] lb2 = {40, 110, 150, 190, 230};
        String body2 = "字".repeat(50);
        List<ReaderPaging.Page> lp4 = ReaderPaging.paginateByLines(
                body2, ls2, lt2, lb2, 160);
        check(lp4.size() == 2 && lp4.get(0).end == 30
                && join(lp4).equals(body2),
                "不等行高按实际高度切页，首页面末偏移=" + lp4.get(0).end);
        check(ReaderPaging.paginateByLines("", starts, tops, bottoms, 200)
                .size() == 1, "行高切页空正文兜底");
        check(join(ReaderPaging.paginateByLines(lineBody, null, null, null,
                200)).equals(lineBody), "行数据缺失时回退字数切页不丢字");

        System.out.println("TestReaderPaging: " + passed + "/" + passed
                + " 通过");
    }
}
