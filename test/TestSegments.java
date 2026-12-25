import com.dali.noveldownloader.Fetcher;
import com.dali.noveldownloader.ScanEngine;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * v1.2 离线自测：同书名、不同章节段、不同链接（用户截图场景）。
 * 覆盖：搜索结果/列表页分组升序、同名不同作者不串、多组选书、
 * 单段入口站内搜索（GET/POST）、搜索分页、重复/重叠段、缺段提示、
 * 合并顺序严格递增。v1.3 追加：入口B 只搜到入口段时换关键词/表单/
 * 编码重试、标题标点差异放宽匹配、全失败诊断提示。
 * v1.4 追加：cool18 真实搜索接口 /search.php（旧 bbs4 兜底）、
 * li/p.lf 结果结构解析、段模式不拆章、搜索全失败清单只剩入口段。
 * 全部通过才退出码 0。
 */
public class TestSegments {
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

    /** 表单提交处理器：按 action/关键词/编码返回不同搜索结果页。 */
    private interface FormHandler {
        String handle(String actionUrl, String method,
                      Map<String, String> params, String charset)
                throws IOException;
    }

    /** 假页面源：支持普通抓取 + 站内搜索表单提交，记录表单调用。 */
    private static final class FakeSource implements ScanEngine.FormPageSource {
        FormHandler handler;
        final List<String> formCalls = new ArrayList<String>();
        final Map<String, String> pages = new HashMap<String, String>();
        final Map<String, String> charsets = new HashMap<String, String>();
        final List<String> fetched = new ArrayList<String>();
        String formResultHtml;
        String formResultUrl;
        String lastMethod;
        String lastCharset;
        Map<String, String> lastParams;

        @Override
        public Fetcher.Result fetch(String url) throws IOException {
            fetched.add(url);
            String html = pages.get(url);
            if (html == null) {
                throw new IOException("假页面源没有这个网址：" + url);
            }
            String cs = charsets.get(url);
            return new Fetcher.Result(html, url, cs == null ? "UTF-8" : cs);
        }

        @Override
        public Fetcher.Result fetchForm(String actionUrl, String method,
                                        Map<String, String> params, String charset)
                throws IOException {
            lastMethod = method;
            lastCharset = charset;
            lastParams = new LinkedHashMap<String, String>(params);
            formCalls.add(actionUrl + "|" + method + "|" + charset + "|"
                    + params);
            if (handler != null) {
                String html = handler.handle(actionUrl, method, params, charset);
                return new Fetcher.Result(html,
                        formResultUrl == null ? actionUrl : formResultUrl,
                        charset);
            }
            if (formResultHtml == null) {
                throw new IOException("假页面源没有搜索结果");
            }
            return new Fetcher.Result(formResultHtml,
                    formResultUrl == null ? actionUrl : formResultUrl, charset);
        }
    }

    private static String segLink(int tid, String book, String range, String author,
                                  String date) {
        return "<div class=\"row\"><a href=\"/thread-" + tid + "-1-1.html\">"
                + "【禁忌书屋】【" + book + "】(" + range + ")</a> 作者：" + author
                + " <span>" + date + "</span></div>";
    }

    /** 截图式搜索结果页：8 段倒序（新到旧），带分类前缀、作者、日期。 */
    private static String listingPage(String book, String author) {
        String[] ranges = {"16-18", "14-15", "12-13", "10-11",
                "8-9", "6-7", "4-5", "1-3"};
        StringBuilder sb = new StringBuilder();
        sb.append("<html><head><title>搜索结果 - 酷18</title></head><body>");
        sb.append("<form action=\"/search.php\" method=\"get\">"
                + "<input type=\"text\" name=\"keyword\" placeholder=\"搜索内容\">"
                + "<input type=\"submit\" value=\"搜索\"></form>");
        for (int i = 0; i < ranges.length; i++) {
            sb.append(segLink(108 - i, book, ranges[i], author,
                    "2026-12-" + (22 - i) + " 21:50"));
        }
        sb.append("<div>第1/1页 首页 1 尾页</div></body></html>");
        return sb.toString();
    }

    private static String rangesOf(List<ScanEngine.Item> items) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < items.size(); i++) {
            if (i > 0) {
                sb.append(",");
            }
            ScanEngine.Item it = items.get(i);
            sb.append(it.coverStart).append("-").append(it.coverEnd);
            if (it.duplicate) {
                sb.append("(dup)");
            }
        }
        return sb.toString();
    }

    private static String body(String marker) {
        return "<p>这是" + marker + "的正文第一段，写得足够长，"
                + "让正文提取能认出来，不会被当成导航或者广告过滤掉。</p>"
                + "<p>这是" + marker + "的正文第二段，继续把故事往下讲，"
                + "人物说了话，事情有了新的进展，段落之间应该空一行。</p>";
    }

    public static void main(String[] args) throws Exception {
        // ---- 段链接文字解析：各种范围写法
        ScanEngine.SegmentInfo i1 = ScanEngine.parseSegmentLink(
                "【禁忌书屋】【测试书：副标题】(16-18)", "作者：FL 2026-12-22 21:50");
        check("parse screenshot link",
                i1 != null && i1.core.equals("测试书：副标题") && i1.start == 16
                        && i1.end == 18 && i1.author.equals("FL"),
                i1 == null ? "null" : i1.core + " " + i1.start + "-" + i1.end
                        + " " + i1.author);
        ScanEngine.SegmentInfo i2 = ScanEngine.parseSegmentLink(
                "测试书（16—18）", "");
        check("parse fullwidth bracket emdash",
                i2 != null && i2.start == 16 && i2.end == 18 && i2.core.equals("测试书"),
                i2 == null ? "null" : i2.core + " " + i2.start + "-" + i2.end);
        ScanEngine.SegmentInfo i3 = ScanEngine.parseSegmentLink(
                "测试书 第16-18章", "");
        check("parse di-range-zhang",
                i3 != null && i3.start == 16 && i3.end == 18,
                i3 == null ? "null" : i3.start + "-" + i3.end);
        ScanEngine.SegmentInfo i4 = ScanEngine.parseSegmentLink("测试书 16~18", "");
        check("parse tilde range",
                i4 != null && i4.start == 16 && i4.end == 18,
                i4 == null ? "null" : i4.start + "-" + i4.end);
        ScanEngine.SegmentInfo i5 = ScanEngine.parseSegmentLink("测试书（19）", "");
        check("parse single paren",
                i5 != null && i5.start == 19 && i5.end == 19,
                i5 == null ? "null" : i5.start + "-" + i5.end);
        ScanEngine.SegmentInfo i6 = ScanEngine.parseSegmentLink("测试书（续）", "");
        check("parse xu order hint",
                i6 != null && i6.start == -1 && i6.orderHint == 4
                        && i6.orderLabel.equals("续"),
                i6 == null ? "null" : i6.orderHint + " " + i6.orderLabel);
        check("non-segment link rejected",
                ScanEngine.parseSegmentLink("下一页", "") == null
                        && ScanEngine.parseSegmentLink("第一章 开始", "") == null,
                "nav/chapter link parsed as segment");

        // ---- ① 截图式列表页：分组 + 清单升序（页面是倒序）
        FakeSource src = new FakeSource();
        src.pages.put("https://cool.example.com/search.php?keyword=x",
                listingPage("测试书：副标题", "FL"));
        ScanEngine.Result r = ScanEngine.scan(
                "https://cool.example.com/search.php?keyword=x", null, src, null);
        check("listing segments mode", r.mode.equals("segments")
                && !r.needsGroupChoice, r.mode + " choice=" + r.needsGroupChoice);
        check("listing book name", r.bookName.equals("测试书：副标题"), r.bookName);
        check("listing ranges ascending",
                rangesOf(r.items).equals(
                        "1-3,4-5,6-7,8-9,10-11,12-13,14-15,16-18"),
                rangesOf(r.items));
        boolean allSegSelected = r.items.size() == 8;
        for (int i = 0; i < r.items.size(); i++) {
            ScanEngine.Item it = r.items.get(i);
            if (!it.segment || !it.selected || it.duplicate
                    || !"FL".equals(it.author)) {
                allSegSelected = false;
            }
        }
        check("listing items segment+selected+author", allSegSelected,
                rangesOf(r.items));
        check("listing no missing", r.missing.isEmpty() && r.missingFrom == -1,
                "missing=" + r.missing + " from=" + r.missingFrom);
        check("listing scan does not fetch segment pages",
                src.fetched.size() == 1, src.fetched.toString());

        // ---- ⑧ 合并顺序：按清单逐段渲染，章节标题严格递增
        StringBuilder merged = new StringBuilder();
        for (int i = 0; i < r.items.size(); i++) {
            ScanEngine.Item it = r.items.get(i);
            if (!it.selected) {
                continue;
            }
            StringBuilder raw = new StringBuilder();
            for (int n = it.coverStart; n <= it.coverEnd; n++) {
                if (raw.length() > 0) {
                    raw.append("\n\n");
                }
                raw.append("第").append(n).append("章 标题").append(n)
                        .append("\n\n").append("第").append(n)
                        .append("章的正文，足够长足够长足够长，故事往下讲。");
            }
            if (merged.length() > 0) {
                merged.append("\n\n\n");
            }
            merged.append(ScanEngine.renderSegmentText(it, raw.toString()));
        }
        String mergedText = merged.toString();
        boolean increasing = true;
        int lastPos = -1;
        for (int n = 1; n <= 18; n++) {
            int pos = mergedText.indexOf("第" + n + "章 标题" + n);
            if (pos <= lastPos) {
                increasing = false;
            }
            lastPos = pos;
        }
        check("merged segment chapters strictly increasing 1..18", increasing,
                mergedText.substring(0, Math.min(200, mergedText.length())));
        // 段内无标题：保留段标题行整段写入
        ScanEngine.Item noHead = r.items.get(0);
        String rendered = ScanEngine.renderSegmentText(noHead,
                "没有章节标题的整段正文，第一段足够长足够长。\n\n第二段继续讲故事。");
        check("segment without headings keeps segment title",
                rendered.startsWith(noHead.title + "\n\n没有章节标题"),
                rendered.substring(0, Math.min(80, rendered.length())));

        // ---- ②③ 同名不同作者分开成组 + 多组选书
        FakeSource two = new FakeSource();
        two.pages.put("https://cool.example.com/list",
                "<html><head><title>搜索结果</title></head><body>"
                        + segLink(201, "同名书", "4-6", "FL", "2026-12-01")
                        + segLink(202, "同名书", "1-3", "FL", "2026-11-01")
                        + segLink(203, "同名书", "7-9", "FL", "2026-12-10")
                        + segLink(301, "同名书", "1-2", "张三", "2026-12-02")
                        + segLink(302, "同名书", "3-4", "张三", "2026-12-03")
                        + segLink(303, "同名书", "5-6", "张三", "2026-12-04")
                        + "</body></html>");
        ScanEngine.Result tr = ScanEngine.scan(
                "https://cool.example.com/list", null, two, null);
        check("same name diff author needs choice",
                tr.needsGroupChoice && tr.groups.size() == 2 && tr.items.isEmpty(),
                "choice=" + tr.needsGroupChoice + " groups=" + tr.groups.size());
        int zhangIdx = -1;
        for (int i = 0; i < tr.groups.size(); i++) {
            if (tr.groups.get(i).author.equals("张三")) {
                zhangIdx = i;
            }
        }
        ScanEngine.chooseGroup(tr, zhangIdx);
        boolean onlyZhang = tr.items.size() == 3;
        for (int i = 0; i < tr.items.size(); i++) {
            if (!"张三".equals(tr.items.get(i).author)) {
                onlyZhang = false;
            }
        }
        check("chooseGroup lists only that author ascending",
                onlyZhang && rangesOf(tr.items).equals("1-2,3-4,5-6"),
                rangesOf(tr.items));

        // 一组明显占多数时直接列该组，不弹选择
        FakeSource dom = new FakeSource();
        StringBuilder domHtml = new StringBuilder(
                "<html><head><title>搜索结果</title></head><body>");
        String[] domRanges = {"1-3", "4-5", "6-7", "8-9", "10-11", "12-13", "14-15"};
        for (int i = 0; i < domRanges.length; i++) {
            domHtml.append(segLink(400 + i, "主书", domRanges[i], "FL", "2026-12-01"));
        }
        domHtml.append(segLink(499, "别的书", "1-9", "路人", "2026-12-01"));
        domHtml.append("</body></html>");
        dom.pages.put("https://cool.example.com/dom", domHtml.toString());
        ScanEngine.Result dr = ScanEngine.scan(
                "https://cool.example.com/dom", null, dom, null);
        check("dominant group direct",
                !dr.needsGroupChoice && dr.bookName.equals("主书")
                        && dr.items.size() == 7,
                dr.bookName + " items=" + dr.items.size());

        // ---- ⑤ 搜索结果分页收集
        FakeSource paged = new FakeSource();
        paged.pages.put("https://cool.example.com/search?page=1",
                "<html><head><title>搜索结果</title></head><body>"
                        + segLink(503, "分页书", "7-9", "FL", "2026-12-03")
                        + segLink(504, "分页书", "10-12", "FL", "2026-12-04")
                        + "<a href=\"/search?page=2\">下一页</a></body></html>");
        paged.pages.put("https://cool.example.com/search?page=2",
                "<html><head><title>搜索结果</title></head><body>"
                        + segLink(501, "分页书", "1-3", "FL", "2026-12-01")
                        + segLink(502, "分页书", "4-6", "FL", "2026-12-02")
                        + "</body></html>");
        ScanEngine.Result pr = ScanEngine.scan(
                "https://cool.example.com/search?page=1", null, paged, null);
        check("listing pagination collected ascending",
                rangesOf(pr.items).equals("1-3,4-6,7-9,10-12")
                        && paged.fetched.size() == 2,
                rangesOf(pr.items) + " fetched=" + paged.fetched);

        // ---- ⑥ 重复/重叠段：默认只勾一份，其余标重叠
        FakeSource over = new FakeSource();
        over.pages.put("https://cool.example.com/over",
                "<html><head><title>搜索结果</title></head><body>"
                        + segLink(601, "重叠书", "1-3", "FL", "2026-12-01")
                        + segLink(602, "重叠书", "4-6", "FL", "2026-12-02")
                        + segLink(603, "重叠书", "5-7", "FL", "2026-12-03")
                        + segLink(604, "重叠书", "4-6", "FL", "2026-12-04")
                        + segLink(605, "重叠书", "8-9", "FL", "2026-12-05")
                        + "</body></html>");
        ScanEngine.Result orr = ScanEngine.scan(
                "https://cool.example.com/over", null, over, null);
        int selectedOver = 0;
        boolean overlapMarked = true;
        for (int i = 0; i < orr.items.size(); i++) {
            ScanEngine.Item it = orr.items.get(i);
            if (it.selected) {
                selectedOver++;
            }
            if (it.duplicate && (it.selected || !it.overlapped)) {
                overlapMarked = false;
            }
        }
        check("overlap segments default single selection",
                orr.items.size() == 5 && selectedOver == 3 && overlapMarked,
                rangesOf(orr.items) + " selected=" + selectedOver);
        check("overlap order stable",
                rangesOf(orr.items).startsWith("1-3,4-6"),
                rangesOf(orr.items));

        // ---- ⑦ 缺段提示
        FakeSource miss = new FakeSource();
        miss.pages.put("https://cool.example.com/miss",
                "<html><head><title>搜索结果</title></head><body>"
                        + segLink(701, "缺段书", "1-3", "FL", "2026-12-01")
                        + segLink(702, "缺段书", "7-9", "FL", "2026-12-02")
                        + "</body></html>");
        ScanEngine.Result mr = ScanEngine.scan(
                "https://cool.example.com/miss", null, miss, null);
        check("missing segment range detected",
                mr.missing.size() == 3 && mr.missing.get(0) == 4
                        && ScanEngine.missingText(mr).contains("第4-6章"),
                "missing=" + mr.missing + " text=" + ScanEngine.missingText(mr));
        FakeSource miss2 = new FakeSource();
        miss2.pages.put("https://cool.example.com/miss2",
                "<html><head><title>搜索结果</title></head><body>"
                        + segLink(711, "缺头书", "4-5", "FL", "2026-12-01")
                        + segLink(712, "缺头书", "7-9", "FL", "2026-12-02")
                        + "</body></html>");
        ScanEngine.Result mr2 = ScanEngine.scan(
                "https://cool.example.com/miss2", null, miss2, null);
        check("missing head and middle detected",
                mr2.missingFrom == 3 && mr2.missing.size() == 1
                        && mr2.missing.get(0) == 6
                        && ScanEngine.missingText(mr2).contains("第1-3章"),
                "from=" + mr2.missingFrom + " missing=" + mr2.missing);

        // ---- ④ 入口B：单段帖子 + 站内搜索 GET（GBK 页面）
        FakeSource get = new FakeSource();
        String entryUrl = "https://cool.example.com/thread-105-1-1.html";
        get.pages.put(entryUrl,
                "<html><head><meta charset=\"gb2312\">"
                        + "<title>【禁忌书屋】【测试书：副标题】(10-11) - 酷18</title></head>"
                        + "<body>"
                        + "<form action=\"/login.php\" method=\"post\">"
                        + "<input type=\"text\" name=\"username\">"
                        + "<input type=\"password\" name=\"password\">"
                        + "<input type=\"submit\" value=\"登录\"></form>"
                        + "<form id=\"searchform\" action=\"/search.php\" method=\"get\">"
                        + "<input type=\"hidden\" name=\"type\" value=\"title\">"
                        + "<input type=\"text\" name=\"keyword\" placeholder=\"搜索内容\">"
                        + "<input type=\"submit\" value=\"搜索\"></form>"
                        + "<div id=\"content\"><p>第十章 转折</p>" + body("第十章")
                        + "<p>第十一章 推进</p>" + body("第十一章") + "</div>"
                        + "</body></html>");
        get.charsets.put(entryUrl, "gb2312");
        get.formResultHtml = listingPage("测试书：副标题", "FL");
        get.formResultUrl = "https://cool.example.com/search.php?keyword=x";
        ScanEngine.Result gr = ScanEngine.scan(entryUrl, null, get, null);
        check("single segment via site search GET",
                gr.mode.equals("segments") && gr.items.size() == 8
                        && rangesOf(gr.items).equals(
                                "1-3,4-5,6-7,8-9,10-11,12-13,14-15,16-18"),
                gr.mode + " " + rangesOf(gr.items));
        check("search form GET keyword+hidden+GBK charset",
                "get".equals(get.lastMethod) && "GBK".equals(get.lastCharset)
                        && "测试书：副标题".equals(get.lastParams.get("keyword"))
                        && "title".equals(get.lastParams.get("type")),
                get.lastMethod + " " + get.lastCharset + " " + get.lastParams);
        // GBK 编码中文关键词与 UTF-8 不同，提交时必须按页面编码
        Map<String, String> kw = new LinkedHashMap<String, String>();
        kw.put("keyword", "测试");
        check("form params GBK encoding",
                Fetcher.encodeParams(kw, "GBK").equals("keyword=%B2%E2%CA%D4"),
                Fetcher.encodeParams(kw, "GBK"));

        // ---- ④ 入口B：站内搜索 POST
        FakeSource post = new FakeSource();
        String postEntry = "https://forum.example.com/thread-802-1-1.html";
        post.pages.put(postEntry,
                "<html><head><title>帖子书（4-5） - 某论坛</title></head><body>"
                        + "<form action=\"/search\" method=\"post\">"
                        + "<input type=\"hidden\" name=\"formhash\" value=\"abc123\">"
                        + "<input type=\"text\" name=\"q\" placeholder=\"搜书名\">"
                        + "<select name=\"srchtype\"><option value=\"title\" selected>"
                        + "标题</option><option value=\"full\">全文</option></select>"
                        + "<input type=\"submit\" name=\"searchsubmit\" value=\"搜索\">"
                        + "</form>"
                        + "<div id=\"content\"><p>第四章 雨夜</p>" + body("第四章")
                        + "<p>第五章 误会</p>" + body("第五章") + "</div>"
                        + "</body></html>");
        post.formResultHtml = "<html><head><title>搜索结果</title></head><body>"
                + segLink(803, "帖子书", "6-7", "作者甲", "2026-12-03")
                + segLink(802, "帖子书", "4-5", "作者甲", "2026-12-02")
                + segLink(801, "帖子书", "1-3", "作者甲", "2026-12-01")
                + "</body></html>";
        post.formResultUrl = "https://forum.example.com/search";
        ScanEngine.Result por = ScanEngine.scan(postEntry, null, post, null);
        check("single segment via site search POST",
                por.mode.equals("segments")
                        && rangesOf(por.items).equals("1-3,4-5,6-7"),
                por.mode + " " + rangesOf(por.items));
        check("search form POST params preserved",
                "post".equals(post.lastMethod)
                        && "帖子书".equals(post.lastParams.get("q"))
                        && "abc123".equals(post.lastParams.get("formhash"))
                        && "title".equals(post.lastParams.get("srchtype")),
                post.lastMethod + " " + post.lastParams);

        // ---- 入口B 无搜索框：如实说明，不装作全本
        FakeSource noForm = new FakeSource();
        noForm.pages.put("https://cool.example.com/thread-901-1-1.html",
                "<html><head><title>孤段书（7-9） - 酷18</title></head><body>"
                        + "<div id=\"content\"><p>第七章 出游</p>" + body("第七章")
                        + "<p>第九章 归来</p>" + body("第九章") + "</div>"
                        + "</body></html>");
        ScanEngine.Result nr = ScanEngine.scan(
                "https://cool.example.com/thread-901-1-1.html", null, noForm, null);
        boolean noted = false;
        for (int i = 0; i < nr.notes.size(); i++) {
            if (nr.notes.get(i).contains("搜索结果页")) {
                noted = true;
            }
        }
        check("no search form noted honestly", noted, nr.notes.toString());

        // ---- 加入扫描：段清单并入重排，保留勾选
        FakeSource joinSrc = new FakeSource();
        joinSrc.pages.put("https://cool.example.com/j1",
                "<html><head><title>搜索结果</title></head><body>"
                        + segLink(1001, "补段书", "1-3", "FL", "2026-12-01")
                        + segLink(1002, "补段书", "4-5", "FL", "2026-12-02")
                        + "</body></html>");
        joinSrc.pages.put("https://cool.example.com/j2",
                "<html><head><title>搜索结果</title></head><body>"
                        + segLink(1004, "补段书", "8-9", "FL", "2026-12-04")
                        + segLink(1003, "补段书", "6-7", "FL", "2026-12-03")
                        + "</body></html>");
        ScanEngine.Result base = ScanEngine.scan(
                "https://cool.example.com/j1", null, joinSrc, null);
        base.items.get(0).selected = false;
        ScanEngine.Result extra = ScanEngine.scan(
                "https://cool.example.com/j2", "补段书", joinSrc, null);
        ScanEngine.mergeInto(base, extra);
        check("join scan segments merge ascending keep selection",
                rangesOf(base.items).equals("1-3,4-5,6-7,8-9")
                        && !base.items.get(0).selected
                        && base.items.get(1).selected,
                rangesOf(base.items));

        // ---- v1.3 入口B 重试：关键词变体生成
        ScanEngine.SegmentInfo kwInfo = new ScanEngine.SegmentInfo();
        kwInfo.core = "山外山：云深处";
        kwInfo.author = "FL";
        List<String> kws = ScanEngine.searchKeywords(kwInfo);
        check("v1.3 keyword variants",
                kws.toString().equals("[山外山：云深处, 山外山, 云深处, "
                        + "山外山云深处, FL 山外山]"),
                kws.toString());

        String searchFormGbk = "<form id=\"searchform\" action=\"/search.php\""
                + " method=\"get\"><input type=\"hidden\" name=\"type\""
                + " value=\"title\"><input type=\"text\" name=\"keyword\""
                + " placeholder=\"搜索内容\"><input type=\"submit\""
                + " value=\"搜索\"></form>";
        String onlyEntryPage = "<html><head><title>搜索结果 - 酷18</title>"
                + "</head><body>"
                + segLink(105, "测试书：副标题", "10-11", "FL", "2026-09-15")
                + "</body></html>";

        // ---- v1.3 ① 首个关键词只搜到入口段，换主书名搜到全部 8 段
        final FakeSource kwRetry = new FakeSource();
        String kwEntry = "https://cool.example.com/thread-105-1-1.html";
        kwRetry.pages.put(kwEntry,
                "<html><head><meta charset=\"gb2312\">"
                        + "<title>【禁忌书屋】【测试书：副标题】(10-11) - 酷18</title>"
                        + "</head><body>" + searchFormGbk
                        + "<div id=\"content\"><p>第十章 转折</p>" + body("第十章")
                        + "<p>第十一章 推进</p>" + body("第十一章") + "</div>"
                        + "</body></html>");
        kwRetry.charsets.put(kwEntry, "gb2312");
        kwRetry.handler = new FormHandler() {
            @Override
            public String handle(String action, String method,
                                 Map<String, String> params, String charset) {
                if ("测试书".equals(params.get("keyword"))) {
                    return listingPage("测试书：副标题", "FL");
                }
                return onlyEntryPage;
            }
        };
        ScanEngine.Result kwr = ScanEngine.scan(kwEntry, null, kwRetry, null);
        check("v1.3 keyword retry finds all 8 ascending",
                kwr.mode.equals("segments") && kwr.items.size() == 8
                        && rangesOf(kwr.items).equals(
                                "1-3,4-5,6-7,8-9,10-11,12-13,14-15,16-18"),
                kwr.mode + " " + rangesOf(kwr.items) + " calls="
                        + kwRetry.formCalls);
        boolean kwDiag = false;
        for (int i = 0; i < kwr.notes.size(); i++) {
            String n = kwr.notes.get(i);
            if (n.contains("站内搜索尝试") && n.contains("关键词「测试书：副标题」")
                    && n.contains("GET /search.php") && n.contains("编码 GBK")
                    && n.contains("响应页标题") && n.contains("识别段链接 1 个")
                    && n.contains("只有入口段本身")) {
                kwDiag = true;
            }
        }
        check("v1.3 diagnostic note for entry-only attempt", kwDiag,
                kwr.notes.toString());

        // ---- v1.3 ② 第一个候选表单搜不到，第二个表单搜到
        final FakeSource formRetry = new FakeSource();
        String formEntry = "https://cool.example.com/thread-802-1-1.html";
        String twoForms = "<form id=\"searchform\" action=\"/search-all.php\""
                + " method=\"get\"><input type=\"text\" name=\"keyword\""
                + " placeholder=\"搜索内容\"><input type=\"submit\""
                + " value=\"搜索\"></form>"
                + "<form action=\"/bbs/search.php\" method=\"get\">"
                + "<input type=\"text\" name=\"q\" placeholder=\"搜书名\">"
                + "<input type=\"submit\" value=\"搜索\"></form>";
        formRetry.pages.put(formEntry,
                "<html><head><title>帖子书（4-5） - 某论坛</title></head><body>"
                        + twoForms
                        + "<div id=\"content\"><p>第四章 雨夜</p>" + body("第四章")
                        + "<p>第五章 误会</p>" + body("第五章") + "</div>"
                        + "</body></html>");
        List<ScanEngine.SearchForm> candForms = ScanEngine.findSearchForms(
                formRetry.pages.get(formEntry), formEntry, "UTF-8");
        check("v1.3 search form candidates kept in score order",
                candForms.size() == 2
                        && candForms.get(0).action.endsWith("/search-all.php")
                        && candForms.get(1).action.endsWith("/bbs/search.php"),
                "forms=" + candForms.size());
        formRetry.handler = new FormHandler() {
            @Override
            public String handle(String action, String method,
                                 Map<String, String> params, String charset) {
                if (action.contains("search-all")) {
                    return "<html><head><title>搜索结果</title></head>"
                            + "<body>没有找到相关帖子</body></html>";
                }
                return "<html><head><title>搜索结果</title></head><body>"
                        + segLink(803, "帖子书", "6-7", "作者甲", "2026-12-03")
                        + segLink(802, "帖子书", "4-5", "作者甲", "2026-12-02")
                        + segLink(801, "帖子书", "1-3", "作者甲", "2026-12-01")
                        + "</body></html>";
            }
        };
        ScanEngine.Result frr = ScanEngine.scan(formEntry, null, formRetry, null);
        check("v1.3 second form candidate finds segments",
                frr.mode.equals("segments")
                        && rangesOf(frr.items).equals("1-3,4-5,6-7")
                        && formRetry.formCalls.toString()
                                .contains("/bbs/search.php"),
                frr.mode + " " + rangesOf(frr.items) + " calls="
                        + formRetry.formCalls);

        // ---- v1.3 ③ GBK 编码只搜到入口段，UTF-8 重试搜到全部
        final FakeSource csRetry = new FakeSource();
        csRetry.pages.put(kwEntry, kwRetry.pages.get(kwEntry));
        csRetry.charsets.put(kwEntry, "gb2312");
        csRetry.handler = new FormHandler() {
            @Override
            public String handle(String action, String method,
                                 Map<String, String> params, String charset) {
                if ("UTF-8".equals(charset)) {
                    return listingPage("测试书：副标题", "FL");
                }
                return onlyEntryPage;
            }
        };
        ScanEngine.Result csr = ScanEngine.scan(kwEntry, null, csRetry, null);
        check("v1.3 charset retry GBK then UTF-8 same keyword",
                csr.items.size() == 8 && csRetry.formCalls.size() >= 2
                        && csRetry.formCalls.get(0).contains("|GBK|")
                        && csRetry.formCalls.get(0).contains("测试书：副标题")
                        && csRetry.formCalls.get(1).contains("|UTF-8|")
                        && csRetry.formCalls.get(1).contains("测试书：副标题"),
                rangesOf(csr.items) + " calls=" + csRetry.formCalls);

        // ---- v1.3 ④ 搜索结果标题与入口核心名有差异仍能匹配分组
        FakeSource punct = new FakeSource();
        String punctEntry = "https://cool.example.com/thread-105-1-1.html";
        punct.pages.put(punctEntry,
                "<html><head><title>【禁忌书屋】【山外山：云深处】(10-11)"
                        + " - 酷18</title></head><body>" + searchFormGbk
                        + "<div id=\"content\"><p>第十章 转折</p>" + body("第十章")
                        + "<p>第十一章 推进</p>" + body("第十一章") + "</div>"
                        + "</body></html>");
        punct.formResultHtml = listingPage("山外山：云深不知处", "FL");
        punct.formResultUrl = "https://cool.example.com/search.php?keyword=x";
        ScanEngine.Result pur = ScanEngine.scan(punctEntry, null, punct, null);
        check("v1.3 relaxed core match by main title",
                pur.mode.equals("segments") && pur.items.size() == 8
                        && rangesOf(pur.items).equals(
                                "1-3,4-5,6-7,8-9,10-11,12-13,14-15,16-18")
                        && pur.bookName.equals("山外山：云深处"),
                pur.mode + " " + pur.bookName + " " + rangesOf(pur.items));

        // ---- v1.3 ⑤ 所有尝试都只有入口段：明确提示，不装作全本
        final FakeSource allFail = new FakeSource();
        allFail.pages.put(kwEntry, kwRetry.pages.get(kwEntry));
        allFail.charsets.put(kwEntry, "gb2312");
        allFail.handler = new FormHandler() {
            @Override
            public String handle(String action, String method,
                                 Map<String, String> params, String charset) {
                return onlyEntryPage;
            }
        };
        ScanEngine.Result afr = ScanEngine.scan(kwEntry, null, allFail, null);
        boolean failNoted = false;
        int diagCount = 0;
        for (int i = 0; i < afr.notes.size(); i++) {
            String n = afr.notes.get(i);
            if (n.contains("站内搜索尝试")) {
                diagCount++;
            }
            if (n.contains("站内搜索没找到其他段")
                    && n.contains("只有粘贴的这一段，不是全本")
                    && n.contains("搜索结果页网址")) {
                failNoted = true;
            }
        }
        // v1.4：搜索全失败清单只剩入口段 1 项（不拆章），提示不是全本
        check("v1.3 all attempts entry-only noted honestly",
                failNoted && diagCount == allFail.formCalls.size()
                        && allFail.formCalls.size() >= 6
                        && afr.mode.equals("segments")
                        && afr.items.size() == 1
                        && afr.items.get(0).segment
                        && afr.items.get(0).coverStart == 10
                        && afr.items.get(0).coverEnd == 11,
                "mode=" + afr.mode + " calls=" + allFail.formCalls.size()
                        + " diag=" + diagCount + " notes=" + afr.notes);


        // ---- v1.4 cool18 入口B：真实接口 /search.php，li/p.lf 结构
        // 入口标题是真机格式：【书名】（16-18）作者：FL[AI辅助]
        String coolEntry = "https://www.cool18.com/bbs4/index.php"
                + "?app=forum&act=threadview&tid=108";
        String coolEntryHtml = "<html><head><title>"
                + "【测试书：副标题】（16-18）作者：FL[AI辅助]</title></head><body>"
                + "<div id=\"content\"><p>第十六章 较劲</p>" + body("第十六章")
                + "<p>第十七章 出差</p>" + body("第十七章")
                + "<p>第十八章 回应</p>" + body("第十八章") + "</div>"
                + "</body></html>";
        check("v1.4 screenshot title core/author stripped",
                com.dali.noveldownloader.NovelParser.coreBookName(
                        "【测试书：副标题】（16-18）作者：FL[AI辅助]")
                        .equals("测试书：副标题")
                        && ScanEngine.parseAuthor("作者：FL[AI辅助]").equals("FL"),
                com.dali.noveldownloader.NovelParser.coreBookName(
                        "【测试书：副标题】（16-18）作者：FL[AI辅助]"));
        ScanEngine.SegmentInfo coolInfo = ScanEngine.parseSegmentTitle(
                "【测试书：副标题】（16-18）作者：FL[AI辅助]", "");
        check("v1.4 cool18 keywords from screenshot title",
                coolInfo != null && coolInfo.core.equals("测试书：副标题")
                        && coolInfo.author.equals("FL")
                        && ScanEngine.cool18Keywords(coolInfo).toString()
                                .equals("[测试书：副标题, 测试书, 副标题]"),
                coolInfo == null ? "null" : coolInfo.core + " "
                        + coolInfo.author + " "
                        + ScanEngine.cool18Keywords(coolInfo));
        String expectSearchUrl = "https://www.cool18.com/search.php?keyword="
                + java.net.URLEncoder.encode("测试书：副标题", "UTF-8")
                + "&sa=" + java.net.URLEncoder.encode("全成人区搜索", "UTF-8");
        check("v1.4 cool18 search url utf8",
                ScanEngine.cool18SearchUrl(coolEntry, "测试书：副标题", 1, false)
                        .equals(expectSearchUrl)
                        && ScanEngine.cool18SearchUrl(coolEntry, "测试书", 2, false)
                                .endsWith("&p=2")
                        && ScanEngine.cool18SearchUrl(coolEntry, "测试书", 1, true)
                                .contains("/bbs4/index.php?action=search"
                                        + "&bbsdr=bbs4&act=threadsearch"
                                        + "&app=forum&keywords=")
                        && ScanEngine.isCool18Host(coolEntry)
                        && !ScanEngine.isCool18Host(
                                "https://cool.example.com/thread-1"),
                ScanEngine.cool18SearchUrl(coolEntry, "测试书：副标题", 1, false));

        // /search.php 结果页：li>a[threadview]，p.lf 版块+标题，p.lr 日期，8段倒序
        StringBuilder coolResults = new StringBuilder(
                "<html><head><title>搜索结果 - 酷18</title></head><body><ul>");
        String[] coolRanges = {"16-18", "14-15", "12-13", "10-11",
                "8-9", "6-7", "4-5", "1-3"};
        for (int i = 0; i < coolRanges.length; i++) {
            coolResults.append("<li><a href=\"/bbs4/index.php?app=forum"
                    + "&amp;act=threadview&amp;tid=").append(108 - i)
                    .append("\"><p class=\"lf\">禁忌书屋</p>"
                            + "<p class=\"lf\">【测试书：副标题】(")
                    .append(coolRanges[i])
                    .append(") 作者：FL</p><p class=\"lr\">2026-12-")
                    .append(22 - i).append(" 21:50</p></a></li>");
        }
        coolResults.append("</ul></body></html>");

        FakeSource cool = new FakeSource();
        cool.pages.put(coolEntry, coolEntryHtml);
        cool.pages.put(expectSearchUrl, coolResults.toString());
        ScanEngine.Result coolr = ScanEngine.scan(coolEntry, null, cool, null);
        check("v1.4 cool18 search.php finds 8 segments ascending",
                coolr.mode.equals("segments") && coolr.items.size() == 8
                        && rangesOf(coolr.items).equals(
                                "1-3,4-5,6-7,8-9,10-11,12-13,14-15,16-18")
                        && cool.fetched.contains(expectSearchUrl)
                        && cool.formCalls.isEmpty(),
                coolr.mode + " " + rangesOf(coolr.items)
                        + " fetched=" + cool.fetched);
        boolean coolSegOnly = coolr.items.size() == 8;
        for (int i = 0; i < coolr.items.size(); i++) {
            if (!coolr.items.get(i).segment) {
                coolSegOnly = false;
            }
        }
        check("v1.4 segment list one item per link, no chapter split",
                coolSegOnly && coolr.bookName.equals("测试书：副标题"),
                coolr.bookName + " " + rangesOf(coolr.items));

        // ---- v1.4 search.php 无结果时兜底旧 bbs4 接口
        FakeSource legacy = new FakeSource();
        legacy.pages.put(coolEntry, coolEntryHtml);
        String emptyResults = "<html><head><title>搜索结果 - 酷18</title></head>"
                + "<body>没有找到相关帖子</body></html>";
        String[] kws3 = {"测试书：副标题", "测试书", "副标题"};
        for (int i = 0; i < kws3.length; i++) {
            legacy.pages.put(ScanEngine.cool18SearchUrl(
                    coolEntry, kws3[i], 1, false), emptyResults);
        }
        String legacyUrl = ScanEngine.cool18SearchUrl(
                coolEntry, "测试书：副标题", 1, true);
        legacy.pages.put(legacyUrl, coolResults.toString());
        ScanEngine.Result legr = ScanEngine.scan(coolEntry, null, legacy, null);
        check("v1.4 legacy bbs4 search fallback finds 8",
                legr.items.size() == 8
                        && rangesOf(legr.items).equals(
                                "1-3,4-5,6-7,8-9,10-11,12-13,14-15,16-18")
                        && legacy.fetched.contains(legacyUrl)
                        && legacyUrl.contains("&submit="
                                + java.net.URLEncoder.encode("查询", "UTF-8")),
                rangesOf(legr.items) + " fetched=" + legacy.fetched);

        // ---- v1.4 cool18 搜索分页 p=2 收集
        FakeSource coolPaged = new FakeSource();
        coolPaged.pages.put(coolEntry, coolEntryHtml);
        StringBuilder page1 = new StringBuilder(
                "<html><head><title>搜索结果 - 酷18</title></head><body><ul>");
        for (int i = 0; i < 4; i++) {
            page1.append("<li><a href=\"/bbs4/index.php?app=forum"
                    + "&amp;act=threadview&amp;tid=").append(108 - i)
                    .append("\"><p class=\"lf\">禁忌书屋</p>"
                            + "<p class=\"lf\">【测试书：副标题】(")
                    .append(coolRanges[i])
                    .append(") 作者：FL</p><p class=\"lr\">2026-12-22</p>"
                            + "</a></li>");
        }
        page1.append("</ul><a href=\"/search.php?keyword=x&amp;p=2\">下一页</a>"
                + "</body></html>");
        StringBuilder page2 = new StringBuilder(
                "<html><head><title>搜索结果 - 酷18</title></head><body><ul>");
        for (int i = 4; i < 8; i++) {
            page2.append("<li><a href=\"/bbs4/index.php?app=forum"
                    + "&amp;act=threadview&amp;tid=").append(108 - i)
                    .append("\"><p class=\"lf\">禁忌书屋</p>"
                            + "<p class=\"lf\">【测试书：副标题】(")
                    .append(coolRanges[i])
                    .append(") 作者：FL</p><p class=\"lr\">2026-12-22</p>"
                            + "</a></li>");
        }
        page2.append("</ul></body></html>");
        coolPaged.pages.put(expectSearchUrl, page1.toString());
        coolPaged.pages.put(ScanEngine.cool18SearchUrl(
                coolEntry, "测试书：副标题", 2, false), page2.toString());
        ScanEngine.Result cpr = ScanEngine.scan(
                coolEntry, null, coolPaged, null);
        check("v1.4 cool18 search pagination p=2 collected",
                cpr.items.size() == 8
                        && rangesOf(cpr.items).equals(
                                "1-3,4-5,6-7,8-9,10-11,12-13,14-15,16-18")
                        && coolPaged.fetched.toString().contains("&p=2"),
                rangesOf(cpr.items) + " fetched=" + coolPaged.fetched);

        // ---- v1.4 段下载合并：整段写入，段内标题保留在正文里，段序递增
        StringBuilder segMerged = new StringBuilder();
        for (int i = 0; i < coolr.items.size(); i++) {
            ScanEngine.Item it = coolr.items.get(i);
            StringBuilder raw = new StringBuilder();
            for (int n = it.coverStart; n <= it.coverEnd; n++) {
                if (raw.length() > 0) {
                    raw.append("\n\n");
                }
                raw.append("第").append(n).append("章 标题").append(n)
                        .append("\n\n第").append(n)
                        .append("章的正文，足够长足够长足够长，故事往下讲。");
            }
            if (segMerged.length() > 0) {
                segMerged.append("\n\n\n");
            }
            segMerged.append(ScanEngine.renderSegmentText(it, raw.toString()));
        }
        String segText = segMerged.toString();
        boolean segIncreasing = true;
        int lastPos2 = -1;
        for (int n = 1; n <= 18; n++) {
            int pos = segText.indexOf("第" + n + "章 标题" + n);
            if (pos <= lastPos2) {
                segIncreasing = false;
            }
            lastPos2 = pos;
        }
        check("v1.4 whole-segment merge keeps headings, order increasing",
                segIncreasing
                        && segText.contains("测试书：副标题（16-18）\n\n"
                                + "第十六章".replace("第十六章", "第16章 标题16")),
                segText.substring(0, Math.min(160, segText.length())));

        // ---- v1.4 cool18 搜索全失败：清单 1 项（入口段），提示不是全本
        FakeSource coolFail = new FakeSource();
        coolFail.pages.put(coolEntry, coolEntryHtml);
        for (int lg = 0; lg <= 1; lg++) {
            for (int i = 0; i < kws3.length; i++) {
                coolFail.pages.put(ScanEngine.cool18SearchUrl(
                        coolEntry, kws3[i], 1, lg == 1), emptyResults);
            }
        }
        ScanEngine.Result cfr = ScanEngine.scan(coolEntry, null, coolFail, null);
        boolean coolFailNoted = false;
        int coolDiag = 0;
        for (int i = 0; i < cfr.notes.size(); i++) {
            String n = cfr.notes.get(i);
            if (n.contains("cool18站内搜索尝试")) {
                coolDiag++;
            }
            if (n.contains("没找到其他段") && n.contains("不是全本")) {
                coolFailNoted = true;
            }
        }
        check("v1.4 cool18 search all fail single segment item",
                cfr.mode.equals("segments") && cfr.items.size() == 1
                        && cfr.items.get(0).segment
                        && cfr.items.get(0).coverStart == 16
                        && cfr.items.get(0).coverEnd == 18
                        && coolFailNoted && coolDiag == 6
                        && cfr.missingFrom == 15,
                cfr.mode + " items=" + cfr.items.size() + " diag=" + coolDiag
                        + " notes=" + cfr.notes);

        // ---- v1.4 目录页模式仍一章一项（不受段模式影响）
        FakeSource catSrc = new FakeSource();
        catSrc.pages.put("https://example.com/book/9/",
                "<html><head><title>目录书最新章节_某作者_笔趣阁</title></head>"
                        + "<body><a href=\"/book/9/1.html\">第一章 开始</a>"
                        + "<a href=\"/book/9/2.html\">第二章 转折</a>"
                        + "<a href=\"/book/9/3.html\">第三章 决战</a>"
                        + "</body></html>");
        ScanEngine.Result catr = ScanEngine.scan(
                "https://example.com/book/9/", null, catSrc, null);
        boolean catChapters = catr.mode.equals("catalog")
                && catr.items.size() == 3;
        for (int i = 0; i < catr.items.size(); i++) {
            if (catr.items.get(i).segment
                    || catr.items.get(i).number != i + 1) {
                catChapters = false;
            }
        }
        check("v1.4 catalog mode still one item per chapter", catChapters,
                catr.mode + " items=" + catr.items.size());

        System.out.println("---- passed=" + passed + " failed=" + failed);
        if (failed > 0) {
            System.exit(1);
        }
    }
}
