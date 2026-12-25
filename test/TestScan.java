import com.dali.noveldownloader.Fetcher;
import com.dali.noveldownloader.NovelParser;
import com.dali.noveldownloader.ScanEngine;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * v1.1 离线自测：同名分部扫描（cool18 式分帖）、排序、去重、缺章、
 * 目录页只列清单不逐章抓、加入扫描合并。v1.4 按用户要求改段模式：
 * 一个段链接一项、不拆段内章节，相关断言随之更新。全部通过才退出码 0。
 */
public class TestScan {
    private static int passed = 0;
    private static int failed = 0;

    private static void check(String name, boolean ok, String detail) {
        if (ok) {
            passed++;
            System.out.println("PASS " + name);
        } else {
            failed++;
            System.out.println("FAIL " + name + " :: " + detail);
        }
    }

    /** 假页面源：按网址返回预置 HTML，记录抓取次数，未预置的网址抛错。 */
    private static final class FakeSource implements ScanEngine.PageSource {
        final Map<String, String> pages = new HashMap<String, String>();
        final List<String> fetched = new ArrayList<String>();

        @Override
        public Fetcher.Result fetch(String url) throws IOException {
            fetched.add(url);
            String html = pages.get(url);
            if (html == null) {
                throw new IOException("假页面源没有这个网址：" + url);
            }
            return new Fetcher.Result(html, url);
        }
    }

    private static String body(String marker) {
        return "<p>这是" + marker + "的正文第一段，写得足够长，"
                + "让正文提取能认出来，不会被当成导航或者广告过滤掉。</p>"
                + "<p>这是" + marker + "的正文第二段，继续把故事往下讲，"
                + "人物说了话，事情有了新的进展，段落之间应该空一行。</p>";
    }

    private static String post(String title, String linksHtml, String contentHtml) {
        return "<html><head><meta charset=\"utf-8\"><title>" + title + "</title></head>"
                + "<body><div class=\"links\">" + linksHtml + "</div>"
                + "<div id=\"content\">" + contentHtml + "</div></body></html>";
    }

    private static FakeSource forumSource() {
        FakeSource src = new FakeSource();
        // 入口帖（1-3）：分部链接故意打乱顺序 + 重复链接 + 无关链接
        src.pages.put("https://forum.example.com/thread/1", post(
                "和女友闺蜜合租（1-3） - 某论坛",
                "<a href=\"/thread/3\">和女友闺蜜合租（7-9）</a>"
                        + "<a href=\"/thread/4\">和女友闺蜜合租（6）</a>"
                        + "<a href=\"/thread/2\">和女友闺蜜合租（4-6）</a>"
                        + "<a href=\"/thread/2\">和女友闺蜜合租（4-6）</a>"
                        + "<a href=\"/thread/99\">别的书（1-9）</a>"
                        + "<a href=\"https://other.example.com/thread/5\">和女友闺蜜合租（10-12）</a>",
                "<p>第一章 初见</p>" + body("第一章")
                        + "<p>第二章 合租</p>" + body("第二章")
                        + "<p>第三章 晚饭</p>" + body("第三章")));
        src.pages.put("https://forum.example.com/thread/2", post(
                "和女友闺蜜合租（4-6） - 某论坛",
                "<a href=\"/thread/1\">和女友闺蜜合租（1-3）</a>"
                        + "<a href=\"/thread/3\">和女友闺蜜合租（7-9）</a>",
                "<p>第四章 雨夜</p>" + body("第四章")
                        + "<p>第五章 误会</p>" + body("第五章")
                        + "<p>第六章 和解</p>" + body("第六章完整版")));
        // 第 8 章标题缺失（源站缺），只有 7 和 9
        src.pages.put("https://forum.example.com/thread/3", post(
                "和女友闺蜜合租（7-9） - 某论坛",
                "<a href=\"/thread/1\">和女友闺蜜合租（1-3）</a>",
                "<p>第七章 出游</p>" + body("第七章")
                        + "<p>第九章 归来</p>" + body("第九章")));
        // 重叠分部：只有第六章的短版，与 thread/2 里的第六章重复
        src.pages.put("https://forum.example.com/thread/4", post(
                "和女友闺蜜合租（6） - 某论坛",
                "",
                "<p>第六章 和解</p><p>短版正文，只有这一小段，明显比完整版短得多，"
                        + "但也要长到能被正文提取认出来才行啊。</p>"));
        return src;
    }

    private static String numbersOf(List<ScanEngine.Item> items) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < items.size(); i++) {
            if (i > 0) {
                sb.append(",");
            }
            sb.append(items.get(i).number);
            if (items.get(i).duplicate) {
                sb.append("(dup)");
            }
        }
        return sb.toString();
    }

    public static void main(String[] args) throws Exception {
        // ---- 基础：书名核心名 / 范围 / 裸数字章节号
        check("coreBookName range suffix",
                NovelParser.coreBookName("和女友闺蜜合租（13-15） - 某论坛")
                        .equals("和女友闺蜜合租"),
                NovelParser.coreBookName("和女友闺蜜合租（13-15） - 某论坛"));
        check("coreBookName chapter page",
                NovelParser.coreBookName("第一章 开始_测试小说_笔趣阁").equals("测试小说"),
                NovelParser.coreBookName("第一章 开始_测试小说_笔趣阁"));
        int[] range = NovelParser.chapterRange("书名（13-15）");
        check("chapterRange paren", range != null && range[0] == 13 && range[1] == 15,
                range == null ? "null" : range[0] + "-" + range[1]);
        int[] range2 = NovelParser.chapterRange("书名 第16-25章");
        check("chapterRange di-zhang", range2 != null && range2[0] == 16 && range2[1] == 25,
                range2 == null ? "null" : range2[0] + "-" + range2[1]);
        check("chapterRange date excluded",
                NovelParser.chapterRange("2026-12-25 更新") == null, "date parsed as range");
        check("chapterNumber bare", NovelParser.chapterNumber("13、标题") == 13,
                String.valueOf(NovelParser.chapterNumber("13、标题")));

        // ---- 同名分部扫描：打乱链接、重复链接、重叠段、缺段
        // v1.4：一段一项不拆章，清单是 1-3 / 4-6 / 6(dup) / 7-9 四段
        FakeSource src = forumSource();
        ScanEngine.Result r = ScanEngine.scan(
                "https://forum.example.com/thread/1", null, src, null);
        check("parts mode is segments", r.mode.equals("segments"), r.mode);
        check("parts book name", r.bookName.equals("和女友闺蜜合租"), r.bookName);
        check("parts one item per segment link, overlap marked",
                r.items.size() == 4
                        && numbersOf(r.items).equals("1,4,6(dup),7"),
                numbersOf(r.items) + " size=" + r.items.size());
        boolean allSegment = true;
        for (int i = 0; i < r.items.size(); i++) {
            if (!r.items.get(i).segment) {
                allSegment = false;
            }
        }
        check("parts items are segments not chapters", allSegment,
                numbersOf(r.items));
        ScanEngine.Item seg46 = null;
        ScanEngine.Item dup6 = null;
        for (int i = 0; i < r.items.size(); i++) {
            ScanEngine.Item it = r.items.get(i);
            if (it.coverStart == 4 && it.coverEnd == 6) {
                seg46 = it;
            }
            if (it.coverStart == 6 && it.coverEnd == 6) {
                dup6 = it;
            }
        }
        check("overlap segment default unselected, primary selected",
                seg46 != null && dup6 != null && seg46.selected
                        && !dup6.selected && dup6.duplicate,
                "seg46=" + seg46 + " dup6=" + dup6);
        check("segment whole content cached incl chapter headings",
                seg46 != null && seg46.cachedContent != null
                        && seg46.cachedContent.contains("第四章 雨夜")
                        && seg46.cachedContent.contains("第六章完整版"),
                seg46 == null ? "null" : String.valueOf(seg46.cachedContent));
        // 段范围 7-9 覆盖第8章：段模式下不报缺章（源站段内缺标题看不出来）
        check("segment range covers inner chapters, no missing",
                r.missing.isEmpty() && r.missingFrom == -1,
                "missing=" + r.missing + " from=" + r.missingFrom);
        check("part content cached with blank lines",
                r.items.get(0).cachedContent != null
                        && r.items.get(0).cachedContent.contains("\n\n"),
                String.valueOf(r.items.get(0).cachedContent));
        check("unrelated/other-host parts not fetched",
                !src.fetched.contains("https://forum.example.com/thread/99")
                        && src.fetched.size() == 4,
                src.fetched.toString());

        // 合并顺序：已选段按范围升序，整段渲染后正文标记顺序一致
        StringBuilder merged = new StringBuilder();
        int lastStart = 0;
        boolean strictlyIncreasing = true;
        for (int i = 0; i < r.items.size(); i++) {
            ScanEngine.Item it = r.items.get(i);
            if (!it.selected) {
                continue;
            }
            if (it.coverStart <= lastStart) {
                strictlyIncreasing = false;
            }
            lastStart = it.coverStart;
            merged.append(ScanEngine.renderSegmentText(it, it.cachedContent))
                    .append("\n\n\n");
        }
        check("merged selected segments strictly increasing",
                strictlyIncreasing, numbersOf(r.items));
        String mergedText = merged.toString();
        check("merged body order, headings kept in body",
                mergedText.indexOf("第一章 初见") < mergedText.indexOf("第四章 雨夜")
                        && mergedText.indexOf("第四章 雨夜")
                                < mergedText.indexOf("第六章完整版的正文")
                        && mergedText.indexOf("第六章完整版的正文")
                                < mergedText.indexOf("第九章 归来")
                        && !mergedText.contains("短版正文"),
                "merged order wrong");

        // ---- 从中间分部扫（该页无外链、找不到前面的分部）：开头缺失提示
        FakeSource isolated = new FakeSource();
        isolated.pages.put("https://forum.example.com/thread/3", post(
                "和女友闺蜜合租（7-9） - 某论坛", "",
                "<p>第七章 出游</p>" + body("第七章")
                        + "<p>第九章 归来</p>" + body("第九章")));
        ScanEngine.Result mid = ScanEngine.scan(
                "https://forum.example.com/thread/3", null, isolated, null);
        // 段模式：只有 7-9 一段，开头缺 1-6；段内第8章被范围覆盖不单报
        check("missing from start detected (segment)",
                mid.items.size() == 1 && mid.missingFrom == 6
                        && mid.missing.isEmpty(),
                "items=" + mid.items.size() + " from=" + mid.missingFrom
                        + " missing=" + mid.missing);

        // ---- 加入扫描合并：保留勾选、去重、重排序（段模式）
        FakeSource src2 = forumSource();
        ScanEngine.Result base = ScanEngine.scan(
                "https://forum.example.com/thread/2", "和女友闺蜜合租", src2, null);
        // base 经 BFS 应已找全；手动模拟漏扫：只留 4-6 段并取消勾选
        List<ScanEngine.Item> keep = new ArrayList<ScanEngine.Item>();
        for (int i = 0; i < base.items.size(); i++) {
            ScanEngine.Item it = base.items.get(i);
            if (it.coverStart == 4 && it.coverEnd == 6 && !it.duplicate) {
                it.selected = false;
                keep.add(it);
            }
        }
        base.items.clear();
        base.items.addAll(keep);
        ScanEngine.Result extra = ScanEngine.scan(
                "https://forum.example.com/thread/3", "和女友闺蜜合租",
                isolated, null);
        ScanEngine.mergeInto(base, extra);
        check("mergeInto segment order",
                base.items.size() == 2
                        && numbersOf(base.items).equals("4,7"),
                numbersOf(base.items));
        check("mergeInto preserves selection",
                !base.items.get(0).selected && base.items.get(1).selected,
                numbersOf(base.items));

        // ---- 目录页：只列清单，不逐章抓，乱序链接按章节号排
        FakeSource cat = new FakeSource();
        cat.pages.put("https://example.com/book/1/",
                "<html><head><title>测试小说最新章节_某作者_笔趣阁</title></head><body>"
                        + "<a href=\"/book/1/3.html\">第三章 决战</a>"
                        + "<a href=\"/book/1/1.html\">第一章 开始</a>"
                        + "<a href=\"/book/1/2.html\">第二章 转折</a>"
                        + "</body></html>");
        ScanEngine.Result cr = ScanEngine.scan(
                "https://example.com/book/1/", null, cat, null);
        check("catalog mode sorted by number",
                cr.mode.equals("catalog") && numbersOf(cr.items).equals("1,2,3"),
                cr.mode + " " + numbersOf(cr.items));
        check("catalog scan fetches only catalog page",
                cat.fetched.size() == 1, cat.fetched.toString());
        check("catalog items not cached (fetch at download)",
                cr.items.get(0).cachedContent == null, "cached unexpectedly");

        // ---- 序章最前、番外最后
        String content = "序章\n\n" + "序章的正文，足够长足够长足够长，讲的是故事开始之前的事情。"
                + "\n\n第一章 开始\n\n" + "第一章的正文，足够长足够长足够长，故事正式开始了。"
                + "\n\n第二章 继续\n\n" + "第二章的正文，足够长足够长足够长，故事继续往下走。"
                + "\n\n番外 小剧场\n\n" + "番外的正文，足够长足够长足够长，和主线没有关系。";
        List<ScanEngine.Item> split = ScanEngine.splitPartContent(
                content, "某书（1-2）", new int[]{1, 2}, "https://x.example.com/1", 0);
        ScanEngine.Result sr = new ScanEngine.Result();
        sr.items.addAll(split);
        ScanEngine.finish(sr);
        check("preface first extra last",
                sr.items.size() == 4
                        && sr.items.get(0).title.startsWith("序章")
                        && sr.items.get(1).number == 1
                        && sr.items.get(2).number == 2
                        && sr.items.get(3).title.startsWith("番外"),
                numbersOf(sr.items) + " " + sr.items.size());

        System.out.println("---- passed=" + passed + " failed=" + failed);
        if (failed > 0) {
            System.exit(1);
        }
    }
}
