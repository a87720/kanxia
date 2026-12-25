package com.dali.noveldownloader;

import java.io.UnsupportedEncodingException;
import java.net.URL;
import java.nio.ByteBuffer;
import java.nio.charset.Charset;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 纯 Java 的小说页面解析逻辑，不依赖 Android，可在桌面 JVM 上自测。
 * 逻辑参照原 Python 版 novel_downloader.py，并做了几处加强：
 * 正文容器按标签嵌套平衡提取（不会被内层 div 截断）、目录去重保留
 * 最后一次出现（避开目录页顶部「最新章节」重复列表）、章节倒序时自动反转。
 */
public final class NovelParser {

    private NovelParser() {
    }

    public static final class Link {
        public final String url;
        public final String text;
        /** 链接后紧跟的页面文字（作者、日期常写在这里，不在链接文字里）。 */
        public String context = "";

        public Link(String url, String text) {
            this.url = url;
            this.text = text;
        }
    }

    public static final class Chapter {
        public final String url;
        public final String title;

        public Chapter(String url, String title) {
            this.url = url;
            this.title = title;
        }
    }

    private static final Pattern CHAPTER_RE = Pattern.compile(
            "第\\s*[0-9零一二三四五六七八九十百千两万]+\\s*[章节回卷集部篇]"
                    + "|chapter\\s*\\d+|序章|楔子|引子|尾声|后记|番外|上架感言|完本感言|大结局",
            Pattern.CASE_INSENSITIVE);

    private static final String[] AD_PATTERNS = {
            "请记住本书首发域名", "最新章节请", "手机用户请浏览", "天才一秒记住",
            "一秒记住", "笔趣阁", "最新章节", "加入书签", "推荐票", "月票",
            "www\\.[a-z0-9\\-]+\\.(com|net|org|cc|info|xyz)", "https?://\\S+",
            "本章未完", "点击下一页", "继续阅读", "求收藏", "求订阅", "求推荐",
            "^上一[章节页]$", "^下一[章节页]$", "^目录$", "^返回目录$",
            "^章节目录$", "^返回书页$", "^加入书架$", "^投票推荐$"
    };
    private static final Pattern[] AD_RES = new Pattern[AD_PATTERNS.length];

    static {
        for (int i = 0; i < AD_PATTERNS.length; i++) {
            AD_RES[i] = Pattern.compile(AD_PATTERNS[i], Pattern.CASE_INSENSITIVE);
        }
    }

    private static final String[] CONTENT_IDS = {
            "content", "chaptercontent", "chapter-content", "booktext",
            "txt", "text", "article", "readcontent", "htmlcontent", "nr1", "nr",
            "contenttxt", "textcontent", "chapter", "bookcontent", "readtxt"
    };

    private static final Pattern SCRIPT_RE = Pattern.compile(
            "(?is)<script\\b.*?</script>|<style\\b.*?</style>|<iframe\\b.*?</iframe>"
                    + "|<noscript\\b.*?</noscript>|<!--.*?-->");
    private static final Pattern LINK_RE = Pattern.compile(
            "(?is)<a\\b[^>]*?href\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s>]+))[^>]*>(.*?)</a>");
    private static final Pattern TITLE_RE = Pattern.compile("(?is)<title[^>]*>(.*?)</title>");
    private static final Pattern H1_RE = Pattern.compile("(?is)<h1[^>]*>(.*?)</h1>");
    private static final Pattern H2_RE = Pattern.compile("(?is)<h2[^>]*>(.*?)</h2>");
    private static final Pattern OPEN_BLOCK_RE = Pattern.compile(
            "(?is)<(div|article|section)\\b([^>]*)>");
    private static final Pattern ATTR_RE = Pattern.compile(
            "(?is)\\b(id|class)\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)')");

    // ---------------------------------------------------------------- 编码

    /** 按声明 charset + meta 嗅探 + UTF-8/GB18030/Big5 回退解码，带乱码评分。 */
    public static String decode(byte[] raw, String headerCharset) {
        if (raw == null || raw.length == 0) {
            return "";
        }
        // BOM
        if (raw.length >= 3 && (raw[0] & 0xFF) == 0xEF && (raw[1] & 0xFF) == 0xBB
                && (raw[2] & 0xFF) == 0xBF) {
            try {
                return new String(raw, 3, raw.length - 3, "UTF-8");
            } catch (UnsupportedEncodingException e) {
                // fall through
            }
        }
        List<String> candidates = new ArrayList<String>();
        addCandidate(candidates, normalizeCharset(headerCharset));
        addCandidate(candidates, normalizeCharset(sniffMetaCharset(raw)));
        addCandidate(candidates, "UTF-8");
        addCandidate(candidates, "GB18030");
        addCandidate(candidates, "Big5");

        String best = null;
        double bestScore = -1e18;
        for (int i = 0; i < candidates.size(); i++) {
            String cs = candidates.get(i);
            String s = strictDecode(raw, cs);
            if (s == null) {
                continue;
            }
            // 声明的编码（前两个候选）给一点优先分，避免误判
            double score = scoreText(s) + (i < 2 ? 0.15 : 0.0) - i * 0.01;
            if (score > bestScore) {
                bestScore = score;
                best = s;
            }
        }
        if (best != null) {
            return best;
        }
        try {
            return new String(raw, "UTF-8");
        } catch (UnsupportedEncodingException e) {
            return new String(raw);
        }
    }

    private static void addCandidate(List<String> list, String cs) {
        if (cs != null && !list.contains(cs)) {
            list.add(cs);
        }
    }

    private static String normalizeCharset(String cs) {
        if (cs == null) {
            return null;
        }
        cs = cs.trim().toLowerCase();
        if (cs.length() == 0) {
            return null;
        }
        if (cs.equals("utf8") || cs.equals("utf-8")) {
            return "UTF-8";
        }
        if (cs.equals("gb2312") || cs.equals("gbk") || cs.equals("x-gbk")
                || cs.equals("gb18030") || cs.equals("gb_2312-80")) {
            return "GB18030";
        }
        if (cs.startsWith("big5") || cs.equals("big-5")) {
            return "Big5";
        }
        try {
            return Charset.forName(cs).name();
        } catch (Exception e) {
            return null;
        }
    }

    public static String sniffMetaCharset(byte[] raw) {
        int n = Math.min(raw.length, 8192);
        String head;
        try {
            head = new String(raw, 0, n, "ISO-8859-1");
        } catch (UnsupportedEncodingException e) {
            return null;
        }
        Matcher m = Pattern.compile("(?i)charset\\s*=\\s*[\"']?\\s*([A-Za-z0-9_\\-]+)")
                .matcher(head);
        if (m.find()) {
            return m.group(1);
        }
        return null;
    }

    private static String strictDecode(byte[] raw, String charset) {
        try {
            CharsetDecoder dec = Charset.forName(charset).newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT);
            return dec.decode(ByteBuffer.wrap(raw)).toString();
        } catch (Exception e) {
            return null;
        }
    }

    private static final String COMMON_CHARS =
            "的了是在人不有他这中大来上国个到说们为子和你地出道也时年得就那要下以生会自着去之过家学对可她里后小么心多天而能好都然没日于起还发成事只作当想看文无开手十用主行方又如前所本见经头面公同三已老从动两长知民样现分将外但身些与高意进把法此好";

    /** 平均每字得分：常用字加分，替换符/私用区/控制符重罚。 */
    private static double scoreText(String s) {
        if (s.length() == 0) {
            return 0;
        }
        long score = 0;
        int n = Math.min(s.length(), 20000);
        for (int i = 0; i < n; i++) {
            char c = s.charAt(i);
            if (COMMON_CHARS.indexOf(c) >= 0) {
                score += 3;
            } else if (c >= 0x4E00 && c <= 0x9FFF) {
                score += 1;
            } else if (c == 0xFFFD || (c >= 0xE000 && c <= 0xF8FF)
                    || (c < 0x20 && c != '\n' && c != '\r' && c != '\t')) {
                score -= 10;
            }
        }
        return (double) score / n;
    }

    // ---------------------------------------------------------------- 标题

    /** 页面 &lt;title&gt; 原文（去标签压成一行），没有返回空串。 */
    public static String rawTitle(String page) {
        if (page == null) {
            return "";
        }
        Matcher m = TITLE_RE.matcher(page);
        return m.find() ? stripInline(m.group(1)) : "";
    }

    public static String pageTitle(String page) {
        String name = cleanFileName(coreBookName(rawTitle(page)));
        return name.length() == 0 ? "小说" : name;
    }

    /**
     * 从页面标题里抽书名核心名：去掉分部范围（13-15）、第X-Y章、（续）、
     * 最新章节等尾巴，跳过章节名段与站名段。同名分部扫描靠它认书。
     */
    public static String coreBookName(String rawTitle) {
        if (rawTitle == null) {
            return "";
        }
        String title = rawTitle.replace("《", "").replace("》", "").trim();
        // 只按 _ | — 和带空格的连字符分段，避免把 13-15 里的连字符当分隔符
        String[] parts = title.split("[_|—]|\\s+-\\s+");
        String fallback = "";
        for (int i = 0; i < parts.length; i++) {
            String p = stripPartSuffix(parts[i].trim());
            if (p.length() == 0) {
                continue;
            }
            if (fallback.length() == 0) {
                fallback = p;
            }
            if (p.length() < 2) {
                continue;
            }
            // 章节名段（如「第一章 开始」）不是书名，跳过看下一段
            if (CHAPTER_RE.matcher(p).find() && chapterNumber(p) > 0
                    && p.replaceAll("第\\s*[0-9零一二三四五六七八九十百千两万]+\\s*[章节回]", "")
                            .trim().length() <= 12) {
                continue;
            }
            if (p.matches(".*(笔趣阁|小说网|文学网|论坛|书库|最新章节|章节目录).*")
                    && p.length() <= 12) {
                continue;
            }
            return p;
        }
        return fallback;
    }

    /** 去掉标题尾巴上的分部标记：范围、（续）、完结、最新章节等。 */
    public static String stripPartSuffix(String s) {
        if (s == null) {
            return "";
        }
        String p = s.trim();
        // 作者尾巴先剥：「【书名】（16-18）作者：FL[AI辅助]」这类标题
        p = p.replaceAll("作者\\s*[:：].*$", "").trim();
        p = p.replaceAll("^【[^】]{1,12}】(?=【)", "").trim();
        // 【禁忌书屋】书名：分类前缀剥掉（书名本身在【】里时不剥，下面解包）
        p = p.replaceAll("^【[^】]{0,12}(书屋|论坛|小说|文学|书库|版区|专区|分类|频道|书院|阅读网|网)】\\s*(?=\\S)", "").trim();
        p = p.replaceAll("^\\[[^\\]]{1,12}\\](?=【|\\[)", "").trim();
        for (int i = 0; i < 6; i++) {
            String before = p;
            p = p.replaceAll("\\[[^\\]]{1,20}\\]\\s*$", "");
            // 书名后面的【分类】尾巴去掉；整串就是【书名】时下面解包，不在这里删
            if (!p.startsWith("【")) {
                p = p.replaceAll("【[^】]{1,20}】\\s*$", "");
            }
            p = p.replaceAll("[（(【\\[]\\s*第?\\s*[0-9]+\\s*[-—~～至到]\\s*[0-9]+\\s*章?\\s*[）)】\\]]\\s*$", "");
            p = p.replaceAll("第\\s*[0-9零一二三四五六七八九十百千两万]+\\s*[-—~～至到]\\s*"
                    + "[0-9零一二三四五六七八九十百千两万]+\\s*章\\s*$", "");
            p = p.replaceAll("[（(]\\s*[0-9]+\\s*[）)]\\s*$", "");
            p = p.replaceAll("[（(]\\s*(续|完|全本|完结|上|中|下|更新中|连载中)\\s*[）)]\\s*$", "");
            p = p.replaceAll("(最新章节|全文阅读|免费阅读|章节目录|无弹窗|笔趣阁|全文|完结|全本)+$", "");
            p = p.trim();
            if (p.equals(before)) {
                break;
            }
        }
        // 整串就是【书名】：解包取里面
        Matcher bm = Pattern.compile("^【([^】]+)】$").matcher(p.trim());
        if (bm.find()) {
            p = bm.group(1).trim();
        }
        return p.trim();
    }

    public static String cleanFileName(String name) {
        if (name == null) {
            return "";
        }
        name = name.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "").trim();
        name = name.replaceAll("^[.\\s]+|[.\\s]+$", "");
        if (name.length() > 60) {
            name = name.substring(0, 60).trim();
        }
        return name;
    }

    public static String chapterTitle(String page, String fallback) {
        Matcher m = H1_RE.matcher(page);
        if (m.find()) {
            String t = stripInline(m.group(1));
            if (t.length() > 0 && t.length() <= 100) {
                return t;
            }
        }
        m = H2_RE.matcher(page);
        if (m.find()) {
            String t = stripInline(m.group(1));
            if (t.length() > 0 && t.length() <= 100 && CHAPTER_RE.matcher(t).find()) {
                return t;
            }
        }
        m = TITLE_RE.matcher(page);
        if (m.find()) {
            String t = stripInline(m.group(1));
            String[] parts = t.split("[_\\-|—]");
            for (int i = 0; i < parts.length; i++) {
                String p = parts[i].trim();
                if (CHAPTER_RE.matcher(p).find() && p.length() <= 100) {
                    return p;
                }
            }
        }
        return fallback == null ? "" : fallback;
    }

    // ---------------------------------------------------------------- 链接

    public static List<Link> extractLinks(String page, String baseUrl) {
        List<Link> links = new ArrayList<Link>();
        URL base;
        try {
            base = new URL(baseUrl);
        } catch (Exception e) {
            return links;
        }
        // 先收集全部链接位置，方便取每条链接后面紧跟的文字作 context
        // （搜索结果页的「作者：FL 2026-12-22」通常在链接外、同一行里）
        List<int[]> spans = new ArrayList<int[]>();
        List<String[]> rawLinks = new ArrayList<String[]>();
        Matcher m = LINK_RE.matcher(page);
        while (m.find()) {
            String href = m.group(1) != null ? m.group(1)
                    : (m.group(2) != null ? m.group(2) : m.group(3));
            spans.add(new int[]{m.start(), m.end()});
            rawLinks.add(new String[]{href, m.group(4)});
        }
        for (int i = 0; i < rawLinks.size(); i++) {
            String href = rawLinks.get(i)[0];
            if (href == null) {
                continue;
            }
            href = unescape(href.trim());
            if (href.length() == 0 || href.startsWith("#")
                    || href.toLowerCase().startsWith("javascript:")
                    || href.toLowerCase().startsWith("mailto:")
                    || href.toLowerCase().startsWith("tel:")) {
                continue;
            }
            String abs;
            try {
                URL u = new URL(base, href);
                abs = new URL(u.getProtocol(), u.getHost(), u.getPort(), u.getFile())
                        .toExternalForm();
            } catch (Exception e) {
                continue;
            }
            Link link = new Link(abs, stripInline(rawLinks.get(i)[1]));
            int ctxFrom = spans.get(i)[1];
            int ctxTo = i + 1 < spans.size() ? spans.get(i + 1)[0] : page.length();
            ctxTo = Math.min(ctxTo, ctxFrom + 600);
            if (ctxTo > ctxFrom) {
                String ctx = stripInline(page.substring(ctxFrom, ctxTo));
                link.context = ctx.length() > 120 ? ctx.substring(0, 120) : ctx;
            }
            links.add(link);
        }
        return links;
    }

    /** 从目录页提取章节链接：同域名、标题像章节、去重保序（保留最后一次出现）。 */
    public static List<Chapter> findChapters(String page, String baseUrl) {
        String host = "";
        try {
            host = new URL(baseUrl).getHost();
        } catch (Exception e) {
            // ignore
        }
        String baseTrim = trimSlash(baseUrl);
        LinkedHashMap<String, Chapter> map = new LinkedHashMap<String, Chapter>();
        List<Link> links = extractLinks(page, baseUrl);
        for (int i = 0; i < links.size(); i++) {
            Link l = links.get(i);
            try {
                if (!new URL(l.url).getHost().equalsIgnoreCase(host)) {
                    continue;
                }
            } catch (Exception e) {
                continue;
            }
            if (trimSlash(l.url).equals(baseTrim)) {
                continue;
            }
            if (l.text.length() == 0 || l.text.length() > 80) {
                continue;
            }
            if (!CHAPTER_RE.matcher(l.text).find()) {
                continue;
            }
            map.remove(l.url); // 保留最后一次出现的位置
            map.put(l.url, new Chapter(l.url, l.text));
        }
        List<Chapter> chapters = new ArrayList<Chapter>(map.values());
        // 章节号明显倒序（最新在前）时反转
        List<Integer> nums = new ArrayList<Integer>();
        for (int i = 0; i < chapters.size(); i++) {
            int n = chapterNumber(chapters.get(i).title);
            if (n > 0) {
                nums.add(Integer.valueOf(n));
            }
        }
        if (nums.size() >= 5) {
            int asc = 0, desc = 0;
            for (int i = 1; i < nums.size(); i++) {
                if (nums.get(i).intValue() > nums.get(i - 1).intValue()) {
                    asc++;
                } else if (nums.get(i).intValue() < nums.get(i - 1).intValue()) {
                    desc++;
                }
            }
            if (desc >= 4 && desc > asc * 2) {
                Collections.reverse(chapters);
            }
        }
        return chapters;
    }

    private static String trimSlash(String url) {
        if (url == null) {
            return "";
        }
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }

    /** 找「下一页/下一章」链接。分章分页时下一页优先，免得跳过本章后半。 */
    public static Link findNext(String page, String baseUrl) {
        List<Link> links = extractLinks(page, baseUrl);
        Link nextPage = null;
        Link nextChapter = null;
        for (int i = 0; i < links.size(); i++) {
            Link l = links.get(i);
            if (trimSlash(l.url).equals(trimSlash(baseUrl))) {
                continue;
            }
            String t = l.text.replaceAll("\\s+", "");
            if (t.equals("下一页") || t.startsWith("下一页")) {
                if (nextPage == null) {
                    nextPage = l;
                }
            } else if (t.contains("下一章") || t.contains("下一节") || t.contains("下一回")
                    || t.toLowerCase().contains("nextchapter")) {
                if (nextChapter == null) {
                    nextChapter = l;
                }
            }
        }
        return nextPage != null ? nextPage : nextChapter;
    }

    // ---------------------------------------------------------------- 正文

    public static String extractContent(String page) {
        String clean = SCRIPT_RE.matcher(page).replaceAll("");
        // 1) 常见正文容器 id/class
        List<String[]> blocks = collectBlocks(clean); // [attrs, fragment]
        for (int c = 0; c < CONTENT_IDS.length; c++) {
            String best = "";
            for (int i = 0; i < blocks.size(); i++) {
                if (attrMatches(blocks.get(i)[0], CONTENT_IDS[c])) {
                    String text = stripTags(blocks.get(i)[1]);
                    if (text.length() > best.length()) {
                        best = text;
                    }
                }
            }
            if (best.length() > 200) {
                return best;
            }
        }
        // 2) 文字量大、链接少的块（链接密度惩罚，避免选中整页外壳）
        String best = "";
        double bestScore = 0;
        for (int i = 0; i < blocks.size(); i++) {
            String frag = blocks.get(i)[1];
            if (frag.length() < 200) {
                continue;
            }
            String text = stripTags(frag);
            if (text.length() <= 200) {
                continue;
            }
            int linkChars = 0;
            Matcher lm = LINK_RE.matcher(frag);
            while (lm.find()) {
                linkChars += stripInline(lm.group(4)).length();
            }
            double score = text.length() - linkChars * 2.0;
            if (score > bestScore) {
                bestScore = score;
                best = text;
            }
        }
        if (best.length() > 200) {
            return best;
        }
        // 3) 整页兜底
        Matcher bm = Pattern.compile("(?is)<body[^>]*>(.*)</body>").matcher(clean);
        return stripTags(bm.find() ? bm.group(1) : clean);
    }

    /** 收集所有 div/article/section 块，按同名标签嵌套平衡找闭合处。 */
    private static List<String[]> collectBlocks(String html) {
        List<String[]> blocks = new ArrayList<String[]>();
        Matcher m = OPEN_BLOCK_RE.matcher(html);
        while (m.find()) {
            String tag = m.group(1).toLowerCase();
            String attrs = m.group(2) == null ? "" : m.group(2);
            if (attrs.trim().endsWith("/")) {
                continue;
            }
            int contentStart = m.end();
            Pattern tagRe = Pattern.compile("(?is)<(/?)" + tag + "\\b[^>]*?(/?)>");
            Matcher tm = tagRe.matcher(html);
            tm.region(contentStart, html.length());
            int depth = 1;
            int contentEnd = -1;
            while (tm.find()) {
                boolean closing = "/".equals(tm.group(1));
                boolean selfClose = "/".equals(tm.group(2));
                if (closing) {
                    depth--;
                    if (depth == 0) {
                        contentEnd = tm.start();
                        break;
                    }
                } else if (!selfClose) {
                    depth++;
                }
            }
            if (contentEnd > contentStart) {
                blocks.add(new String[]{attrs, html.substring(contentStart, contentEnd)});
            }
            if (blocks.size() > 400) {
                break;
            }
        }
        return blocks;
    }

    private static boolean attrMatches(String attrs, String wanted) {
        Matcher m = ATTR_RE.matcher(attrs);
        while (m.find()) {
            String v = m.group(2) != null ? m.group(2) : m.group(3);
            if (v == null) {
                continue;
            }
            String[] tokens = v.toLowerCase().split("[\\s_]+");
            for (int i = 0; i < tokens.length; i++) {
                if (tokens[i].equals(wanted)) {
                    return true;
                }
            }
            if (v.toLowerCase().equals(wanted)) {
                return true;
            }
        }
        return false;
    }

    /** HTML 片段转纯文本：一段一行、段间空行，过滤广告/导航行。 */
    public static String stripTags(String fragment) {
        if (fragment == null) {
            return "";
        }
        String s = SCRIPT_RE.matcher(fragment).replaceAll("");
        s = s.replaceAll("(?i)<br\\s*/?>", "\n");
        s = s.replaceAll("(?i)</(p|div|li|tr|h[1-6]|section|article|blockquote)\\s*>", "\n");
        s = s.replaceAll("(?i)<(p|div|li|tr|h[1-6]|section|article|blockquote)\\b[^>]*>", "\n");
        s = s.replaceAll("<[^>]+>", "");
        s = unescape(s);
        StringBuilder out = new StringBuilder();
        String prev = null;
        String[] lines = s.split("\n");
        for (int i = 0; i < lines.length; i++) {
            String line = trimLine(lines[i]);
            if (line.length() == 0) {
                continue;
            }
            if (line.equals(prev)) {
                continue;
            }
            if (line.length() < 80 && isAdLine(line)) {
                continue;
            }
            if (out.length() > 0) {
                out.append("\n\n");
            }
            out.append(line);
            prev = line;
        }
        return out.toString();
    }

    private static boolean isAdLine(String line) {
        for (int i = 0; i < AD_RES.length; i++) {
            if (AD_RES[i].matcher(line).find()) {
                return true;
            }
        }
        return false;
    }

    private static String trimLine(String line) {
        int a = 0, b = line.length();
        while (a < b && isSpace(line.charAt(a))) {
            a++;
        }
        while (b > a && isSpace(line.charAt(b - 1))) {
            b--;
        }
        return line.substring(a, b).replaceAll("[ \\t]{2,}", " ");
    }

    private static boolean isSpace(char c) {
        return c == ' ' || c == '\t' || c == '\r' || c == '　' || c == ' '
                || c == ' ' || c == '​';
    }

    /** 去标签并压成一行（链接文字、标题用）。 */
    public static String stripInline(String fragment) {
        if (fragment == null) {
            return "";
        }
        String s = SCRIPT_RE.matcher(fragment).replaceAll("");
        s = s.replaceAll("(?i)<br\\s*/?>", " ");
        s = s.replaceAll("<[^>]+>", "");
        s = unescape(s);
        s = s.replace('　', ' ').replace(' ', ' ');
        return s.replaceAll("\\s+", " ").trim();
    }

    private static final Map<String, String> ENTITIES = new HashMap<String, String>();

    static {
        ENTITIES.put("nbsp", " ");
        ENTITIES.put("amp", "&");
        ENTITIES.put("lt", "<");
        ENTITIES.put("gt", ">");
        ENTITIES.put("quot", "\"");
        ENTITIES.put("apos", "'");
        ENTITIES.put("ldquo", "“");
        ENTITIES.put("rdquo", "”");
        ENTITIES.put("lsquo", "‘");
        ENTITIES.put("rsquo", "’");
        ENTITIES.put("hellip", "…");
        ENTITIES.put("mdash", "—");
        ENTITIES.put("ndash", "–");
        ENTITIES.put("middot", "·");
        ENTITIES.put("copy", "©");
    }

    public static String unescape(String s) {
        if (s == null || s.indexOf('&') < 0) {
            return s == null ? "" : s;
        }
        Matcher m = Pattern.compile("&(#x[0-9a-fA-F]+|#\\d+|[a-zA-Z]+);").matcher(s);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            String body = m.group(1);
            String rep = null;
            try {
                if (body.startsWith("#x") || body.startsWith("#X")) {
                    rep = String.valueOf((char) Integer.parseInt(body.substring(2), 16));
                } else if (body.startsWith("#")) {
                    rep = String.valueOf((char) Integer.parseInt(body.substring(1)));
                } else {
                    rep = ENTITIES.get(body.toLowerCase());
                }
            } catch (Exception e) {
                rep = null;
            }
            m.appendReplacement(sb, Matcher.quoteReplacement(rep == null ? m.group(0) : rep));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    // ---------------------------------------------------------------- 章节号

    /** 数字 token（阿拉伯或中文）转 int，解析不了返回 -1。 */
    public static int parseNumberToken(String num) {
        if (num == null) {
            return -1;
        }
        num = num.trim();
        try {
            return Integer.parseInt(num);
        } catch (NumberFormatException e) {
            return chineseNumber(num);
        }
    }

    /**
     * 从标题解析章节号：认「第X章」（阿拉伯/中文数字）、「Chapter N」、
     * 行首「13、」「（13）」这类分部帖常见写法。解析不了返回 -1。
     */
    public static int chapterNumber(String title) {
        if (title == null) {
            return -1;
        }
        Matcher m = Pattern.compile("第\\s*([0-9]+|[零一二三四五六七八九十百千两万]+)\\s*[章节回]")
                .matcher(title);
        if (m.find()) {
            return parseNumberToken(m.group(1));
        }
        m = Pattern.compile("(?i)chapter\\s*(\\d+)").matcher(title);
        if (m.find()) {
            return parseNumberToken(m.group(1));
        }
        m = Pattern.compile("^\\s*[（(]?\\s*(\\d{1,5})\\s*[）)]?\\s*[、.．:：]").matcher(title);
        if (m.find()) {
            return parseNumberToken(m.group(1));
        }
        m = Pattern.compile("^\\s*[（(]\\s*(\\d{1,5})\\s*[）)]\\s*\\S").matcher(title);
        if (m.find()) {
            return parseNumberToken(m.group(1));
        }
        return -1;
    }

    /**
     * 从标题/链接文字解析章节范围，如「（13-15）」「第16-25章」「13~15」。
     * 返回 [start, end]，没有合理范围返回 null（日期之类会被排除）。
     */
    public static int[] chapterRange(String text) {
        if (text == null) {
            return null;
        }
        Matcher m = Pattern.compile(
                "第\\s*([0-9]+|[零一二三四五六七八九十百千两万]+)\\s*[-—~～至到]\\s*"
                        + "([0-9]+|[零一二三四五六七八九十百千两万]+)\\s*章").matcher(text);
        if (m.find()) {
            int[] r = validRange(parseNumberToken(m.group(1)), parseNumberToken(m.group(2)));
            if (r != null) {
                return r;
            }
        }
        m = Pattern.compile("(?<![0-9])(\\d{1,4})\\s*[-—~～]\\s*(\\d{1,4})(?![0-9])").matcher(text);
        while (m.find()) {
            int[] r = validRange(parseNumberToken(m.group(1)), parseNumberToken(m.group(2)));
            if (r != null) {
                return r;
            }
        }
        return null;
    }

    private static int[] validRange(int start, int end) {
        if (start >= 1 && end > start && end - start <= 2000 && end <= 100000) {
            return new int[]{start, end};
        }
        return null;
    }

    private static int chineseNumber(String s) {
        String digits = "零一二三四五六七八九";
        int result = 0;
        int section = 0;
        int number = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            int d = digits.indexOf(c);
            if (c == '两') {
                d = 2;
            }
            if (d >= 0) {
                number = d;
            } else if (c == '十') {
                section += (number == 0 ? 1 : number) * 10;
                number = 0;
            } else if (c == '百') {
                section += (number == 0 ? 1 : number) * 100;
                number = 0;
            } else if (c == '千') {
                section += (number == 0 ? 1 : number) * 1000;
                number = 0;
            } else if (c == '万') {
                section = (section + number) * 10000;
                result += section;
                section = 0;
                number = 0;
            } else {
                return -1;
            }
        }
        int total = result + section + number;
        return total > 0 ? total : -1;
    }
}
