package com.dali.noveldownloader;

import java.io.IOException;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 扫描引擎（纯 Java，可离线自测）：只读页面列清单，不写任何文件。
 *
 * 入口形态（v1.2 按用户截图纠正：同书名、不同章节段、不同链接）：
 * A. 搜索结果/列表页：一页里同书名多段链接，按核心名+作者分组，
 *    段清单按范围升序（页面倒序也排正），多本书先选书再列段，分页翻全。
 * B. 单个章节段帖子：解析书名后自动站内搜索找同名其他段。cool18
 *    直接走该站真实搜索接口 /search.php（旧 bbs4 接口兜底，UTF-8
 *    关键词，绕开表单发现——真机日志证实帖子页表单一个都认不出）；
 *    其他站用通用表单发现重试（v1.3）。只搜到入口段本身不算成功；
 *    找不到如实说明，清单只剩入口段一项，不装作全本（v1.4）。
 * C. 普通目录页只列章节链接；同名分部帖内互链 BFS；无目录「下一章」链。
 * 段模式一个段链接就是清单一项，不拆段内章节（用户明确要求，v1.4）；
 * 下载严格按清单顺序逐段/逐章合并，段正文整段写入、段内原有
 * 章节标题作为正文文字保留。
 *
 * 排序：章节号为第一键（阿拉伯/中文数字都认），序章/楔子/引子最前，
 * 番外/后记最后，无号的按发现顺序插在相邻位置；同号重复只默认勾选一份，
 * 其余标「重复」默认不勾。合并下载严格按清单顺序。
 */
public final class ScanEngine {

    private ScanEngine() {
    }

    public interface PageSource {
        Fetcher.Result fetch(String url) throws IOException;
    }

    /** 能提交站内搜索表单的页面源（入口B 用）。 */
    public interface FormPageSource extends PageSource {
        Fetcher.Result fetchForm(String actionUrl, String method,
                                 Map<String, String> params, String charset)
                throws IOException;
    }

    public interface Listener {
        void onProgress(String msg);

        boolean isStopped();
    }

    public static final int KIND_PREFACE = 0;
    public static final int KIND_NORMAL = 1;
    public static final int KIND_EXTRA = 2;

    public static final int MAX_PART_PAGES = 100;
    public static final int MAX_NEXT_PAGES = 3000;
    private static final long MAX_CACHED_CHARS = 30L * 1024 * 1024;

    public static final class Item {
        public String id = "";            // 唯一键：url#章节号#标题
        public String title = "";
        public String url = "";           // 来源页网址
        public int number = -1;           // 章节号，-1 表示无号
        public int kind = KIND_NORMAL;
        public int coverStart = -1;       // 覆盖的章节范围（整分部未拆时用）
        public int coverEnd = -1;
        public String cachedContent;      // 扫描时已抓到的正文，null 表示下载时再抓
        public boolean heading = true;    // 合并时是否写标题行（分章续页不写）
        public boolean duplicate = false; // 同号重复/段重叠（非首选份）
        public boolean segment = false;   // 章节段项（一个链接含一段章节）
        public boolean overlapped = false; // 与已选段范围重叠
        public String author = "";
        public String coreName = "";
        public int orderHint = 0;         // 无号段：上1 中2 下3 续4 完5
        public String orderLabel = "";
        public boolean selected = true;
        public String sourceLabel = "";   // 来源说明，如分部标题
        public int discovery = 0;         // 发现顺序
        double sortKey = 0;
    }

    public static final class Result {
        public String bookName = "小说";
        public String coreName = "";
        public String author = "";
        public String mode = "";          // segments / catalog / parts / next
        public final List<BookGroup> groups = new ArrayList<BookGroup>();
        public boolean needsGroupChoice = false; // 多本书，先选书再列段
        public Item pendingEntryItem;     // 入口B选组后并入的入口段
        public final List<Item> items = new ArrayList<Item>();
        public final List<Integer> missing = new ArrayList<Integer>();
        public int missingFrom = -1;      // 开头就缺：1..missingFrom 没找到（-1 表示不缺开头）
        public final List<String> notes = new ArrayList<String>();
        public int pagesFetched = 0;
        public boolean stopped = false;
    }

    // ------------------------------------------------------------ 入口

    /**
     * 扫描一个入口网址。knownCore 非空时用它认同名分部（「加入扫描」补分部时
     * 传已有书名核心名，保证认的是同一本书）。
     */
    public static Result scan(String entryUrl, String knownCore,
                              PageSource source, Listener listener) throws IOException {
        Result result = new Result();
        Fetcher.Result first = source.fetch(entryUrl);
        result.pagesFetched++;
        String rawTitle = NovelParser.rawTitle(first.html);
        String core = knownCore != null && knownCore.trim().length() >= 2
                ? knownCore.trim() : NovelParser.coreBookName(rawTitle);
        result.coreName = core;
        result.bookName = core.length() > 0 ? NovelParser.cleanFileName(core) : "小说";
        if (result.bookName.length() == 0) {
            result.bookName = "小说";
        }
        progress(listener, "书名：《" + result.bookName + "》，正在找章节……");

        List<NovelParser.Chapter> catalog =
                NovelParser.findChapters(first.html, first.finalUrl);
        List<NovelParser.Link> partLinks =
                findPartLinks(first.html, first.finalUrl, core);
        int[] entryRange = NovelParser.chapterRange(rawTitle);
        List<Item> entrySplit = splitPartContent(
                NovelParser.extractContent(first.html), rawTitle, entryRange,
                first.finalUrl, 0);
        boolean entryHasHeadings = entrySplit.size() >= 2
                || (entrySplit.size() == 1 && entrySplit.get(0).number > 0);

        // ---- 入口A：搜索结果/列表页，同书名多段链接分组列段清单
        List<BookGroup> listingGroups = groupListing(first.html, first.finalUrl);
        int totalSeg = totalSegments(listingGroups);
        int largestSeg = 0;
        for (int i = 0; i < listingGroups.size(); i++) {
            largestSeg = Math.max(largestSeg, listingGroups.get(i).items.size());
        }
        SegmentInfo entryInfo = parseSegmentTitle(rawTitle, "");
        boolean entryIsSegment = entryInfo != null && entrySplit.size() >= 1;
        boolean listingLike = totalSeg >= 2 && !entryHasHeadings
                && (catalog.size() < 3 || largestSeg >= 3);
        if (!listingLike && !entryIsSegment && knownCore != null
                && knownCore.trim().length() >= 2 && totalSeg >= 1) {
            for (int i = 0; i < listingGroups.size(); i++) {
                if (coreMatches(listingGroups.get(i).coreName, knownCore)) {
                    listingLike = true;
                    break;
                }
            }
        }
        if (listingLike) {
            progress(listener, "识别到同名章节段列表，正在分组排序……");
            collectListingPages(listingGroups, first.html, first.finalUrl,
                    source, listener, result);
            String kwCore = knownCore;
            if (kwCore == null || kwCore.trim().length() < 2) {
                java.util.regex.Matcher km = Pattern.compile(
                        "[?&](?:keywords|keyword|q)=([^&]+)")
                        .matcher(first.finalUrl);
                if (km.find()) {
                    try {
                        kwCore = java.net.URLDecoder.decode(
                                km.group(1), "UTF-8");
                    } catch (Exception ignored) {
                    }
                }
            }
            decideGroup(result, listingGroups, kwCore);
            if (!result.needsGroupChoice) {
                progress(listener, "《" + result.bookName + "》共找到 "
                        + result.items.size() + " 段，已按章节顺序排好"
                        + "（扫描只列清单，还没下载）。");
            }
            return result;
        }

        // ---- 入口B：单个章节段帖子，用站内搜索找同名其他段
        if (entryIsSegment) {
            result.coreName = entryInfo.core;
            result.bookName = NovelParser.cleanFileName(entryInfo.core);
            if (trySiteSearch(result, first, entryInfo, source, listener)) {
                if (!result.needsGroupChoice) {
                    progress(listener, "《" + result.bookName + "》共找到 "
                            + result.items.size() + " 段，已按章节顺序排好"
                            + "（扫描只列清单，还没下载）。");
                }
                return result;
            }
            // 搜索没成：帖内有同名段链接就顺链接找（每段一项、不拆章）；
            // 没有就清单只剩入口段一项，notes 已如实说明不是全本。
            core = entryInfo.core;
            result.coreName = core;
            if (partLinks.isEmpty()) {
                result.mode = "segments";
                Item only = makeSegmentItem(entryInfo, first.finalUrl, 0);
                String content = NovelParser.extractContent(first.html);
                if (content.trim().length() >= 20) {
                    only.cachedContent = content;
                }
                result.items.add(only);
                finish(result);
                return result;
            }
        }

        if (catalog.size() >= 3 && !entryHasHeadings) {
            // 普通目录页：只列链接，不逐章抓
            result.mode = "catalog";
            int d = 0;
            for (int i = 0; i < catalog.size(); i++) {
                NovelParser.Chapter ch = catalog.get(i);
                Item item = new Item();
                item.title = ch.title;
                item.url = ch.url;
                item.number = NovelParser.chapterNumber(ch.title);
                item.kind = kindOf(ch.title, item.number);
                item.coverStart = item.coverEnd = item.number;
                item.discovery = d++;
                item.id = makeId(item);
                result.items.add(item);
            }
            progress(listener, "识别到目录页，共 " + catalog.size()
                    + " 章（扫描只列清单，还没下载）。");
        } else if (partLinks.size() > 0 || entryHasHeadings) {
            result.mode = entryIsSegment ? "segments" : "parts";
            scanParts(result, first, rawTitle, entryRange, entrySplit,
                    partLinks, core, source, listener);
        } else {
            result.mode = "next";
            scanNextChain(result, first, source, listener);
        }

        finish(result);
        return result;
    }

    /** 排序 + 标重复 + 算缺章。加入扫描合并后也走这里。 */
    public static void finish(Result result) {
        sortAndMarkDuplicates(result.items, null);
        computeMissing(result);
    }

    /**
     * 把「加入扫描」新扫到的清单并入已有清单：同 id 去重（保留已有项的
     * 勾选状态），重新排序、标重复、算缺章。
     */
    public static void mergeInto(Result base, Result extra) {
        Set<String> existingIds = new HashSet<String>();
        int maxDiscovery = -1;
        for (int i = 0; i < base.items.size(); i++) {
            existingIds.add(base.items.get(i).id);
            maxDiscovery = Math.max(maxDiscovery, base.items.get(i).discovery);
        }
        Set<String> preserveSelected = new HashSet<String>(existingIds);
        for (int i = 0; i < extra.items.size(); i++) {
            Item item = extra.items.get(i);
            if (existingIds.contains(item.id)) {
                continue;
            }
            item.discovery = ++maxDiscovery;
            base.items.add(item);
            existingIds.add(item.id);
        }
        base.pagesFetched += extra.pagesFetched;
        sortAndMarkDuplicates(base.items, preserveSelected);
        computeMissing(base);
    }

    // ------------------------------------------------------------ 分部扫描

    private static void scanParts(Result result, Fetcher.Result first, String rawTitle,
                                  int[] entryRange, List<Item> entrySplit,
                                  List<NovelParser.Link> entryPartLinks, String core,
                                  PageSource source, Listener listener) {
        Queue<NovelParser.Link> queue = new LinkedList<NovelParser.Link>();
        Set<String> visited = new HashSet<String>();
        visited.add(normalizeUrl(first.finalUrl));
        int discovery = 0;

        // 入口页本身：有章节标题、或标题带范围、或没有别的分部链接时，
        // 它自己就是一个分部；只是索引帖（正文全是链接）时不算内容。
        boolean entryIsContent = entrySplit.size() >= 2
                || (entrySplit.size() == 1 && entrySplit.get(0).number > 0)
                || entryRange != null || entryPartLinks.size() == 0;
        if (entryIsContent) {
            discovery = addPartPageItem(result, rawTitle, rawTitle, entryRange,
                    NovelParser.extractContent(first.html), first.finalUrl,
                    entrySplit, discovery);
        } else {
            result.notes.add("入口页看起来是索引帖，只从它找分部链接。");
        }
        enqueue(queue, visited, entryPartLinks);

        int fetchedParts = 0;
        while (!queue.isEmpty()) {
            if (fetchedParts >= MAX_PART_PAGES) {
                result.notes.add("分部页已扫满 " + MAX_PART_PAGES
                        + " 页上限，先停下；没扫到的可用「加入扫描」补网址。");
                break;
            }
            if (listener != null && listener.isStopped()) {
                result.stopped = true;
                result.notes.add("扫描已停止，下面是已找到的部分。");
                break;
            }
            NovelParser.Link link = queue.poll();
            Fetcher.Result page;
            try {
                page = source.fetch(link.url);
            } catch (IOException e) {
                result.notes.add("分部页打开失败，已跳过：" + link.text
                        + "（" + e.getMessage() + "）");
                continue;
            }
            result.pagesFetched++;
            fetchedParts++;
            visited.add(normalizeUrl(page.finalUrl));
            String pageTitle = NovelParser.rawTitle(page.html);
            int[] range = NovelParser.chapterRange(pageTitle);
            if (range == null) {
                range = NovelParser.chapterRange(link.text);
            }
            // 校验确实是同名书：标题核心名对得上，或链接文字带书名，
            // 或正文里有落在链接范围内的章节标题
            String pageCore = NovelParser.coreBookName(pageTitle);
            List<Item> split = splitPartContent(
                    NovelParser.extractContent(page.html), pageTitle, range,
                    page.finalUrl, 0);
            boolean sameBook = coreMatches(pageCore, core)
                    || normalizeName(link.text).contains(normalizeName(core))
                    || splitHasNumberInRange(split, range);
            if (!sameBook) {
                result.notes.add("跳过一个对不上书名的链接：" + link.text);
                continue;
            }
            String label = pageTitle.length() > 0 ? pageTitle : link.text;
            String pageContent = NovelParser.extractContent(page.html);
            if (split.size() == 0 || pageContent.trim().length() < 20) {
                // 没拆出章节：可能是目录式分部，列它的章节链接
                List<NovelParser.Chapter> chapters =
                        NovelParser.findChapters(page.html, page.finalUrl);
                if (chapters.size() >= 3) {
                    for (int i = 0; i < chapters.size(); i++) {
                        Item item = new Item();
                        item.title = chapters.get(i).title;
                        item.url = chapters.get(i).url;
                        item.number = NovelParser.chapterNumber(item.title);
                        item.kind = kindOf(item.title, item.number);
                        item.coverStart = item.coverEnd = item.number;
                        item.sourceLabel = label;
                        item.discovery = discovery++;
                        item.id = makeId(item);
                        result.items.add(item);
                    }
                } else {
                    result.notes.add("分部页没找到正文，已跳过：" + label);
                }
            } else {
                discovery = addPartPageItem(result, label, link.text, range,
                        pageContent, page.finalUrl, split, discovery);
            }
            progress(listener, "已扫描分部：" + label
                    + "（累计找到 " + result.items.size() + " 项）");
            enqueue(queue, visited,
                    findPartLinks(page.html, page.finalUrl, core));
        }
    }

    /**
     * 一个分部/段页面 = 清单一项（v1.4 用户明确：一个链接里的不需要
     * 分章）。正文整段缓存，段内章节标题保留在正文里；覆盖范围取
     * 标题/链接里的范围，没有范围时用段内标题号的跨度估。
     */
    private static int addPartPageItem(Result result, String label,
                                       String linkText, int[] range,
                                       String content, String url,
                                       List<Item> split, int discovery) {
        SegmentInfo info = parseSegmentTitle(label, "");
        if (info == null && linkText != null && !linkText.equals(label)) {
            info = parseSegmentTitle(linkText, "");
        }
        Item item;
        if (info != null) {
            item = makeSegmentItem(info, url, discovery);
        } else {
            item = new Item();
            item.segment = true;
            item.title = NovelParser.stripPartSuffix(label);
            if (item.title.length() == 0) {
                item.title = label;
            }
            item.url = url;
            item.discovery = discovery;
            if (range != null) {
                item.number = range[0];
                item.coverStart = range[0];
                item.coverEnd = range[1];
                item.title = item.title + "（" + range[0] + "-"
                        + range[1] + "）";
            } else {
                int min = -1;
                int max = -1;
                if (split != null) {
                    for (int i = 0; i < split.size(); i++) {
                        int n = split.get(i).number;
                        if (n > 0) {
                            min = min < 0 ? n : Math.min(min, n);
                            max = Math.max(max, n);
                        }
                    }
                }
                item.number = min;
                item.coverStart = min;
                item.coverEnd = max;
            }
            item.kind = KIND_NORMAL;
            item.id = makeId(item);
        }
        if (content != null && content.trim().length() >= 20) {
            item.cachedContent = content.trim();
        }
        item.sourceLabel = label;
        result.items.add(item);
        return discovery + 1;
    }

    private static void enqueue(Queue<NovelParser.Link> queue, Set<String> visited,
                                List<NovelParser.Link> links) {
        for (int i = 0; i < links.size(); i++) {
            String key = normalizeUrl(links.get(i).url);
            if (!visited.contains(key)) {
                visited.add(key);
                queue.add(links.get(i));
            }
        }
    }

    private static boolean splitHasNumberInRange(List<Item> split, int[] range) {
        if (range == null) {
            return false;
        }
        for (int i = 0; i < split.size(); i++) {
            int n = split.get(i).number;
            if (n >= range[0] && n <= range[1]) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------ 下一章链扫描

    private static void scanNextChain(Result result, Fetcher.Result first,
                                      PageSource source, Listener listener) {
        result.notes.add("这一站没识别到目录，扫描顺着「下一章」逐页找，"
                + "章多时会慢；可随时停止，已扫到的部分能先下载。");
        String curUrl = first.finalUrl;
        String curHtml = first.html;
        boolean continuation = false;
        Set<String> seen = new HashSet<String>();
        long cachedChars = 0;
        int discovery = 0;
        while (curUrl != null && curUrl.length() > 0) {
            if (result.items.size() >= MAX_NEXT_PAGES) {
                result.notes.add("已扫满 " + MAX_NEXT_PAGES + " 章上限，先停下。");
                break;
            }
            if (seen.contains(normalizeUrl(curUrl))) {
                break;
            }
            seen.add(normalizeUrl(curUrl));
            String html = curHtml;
            String finalUrl = curUrl;
            if (html == null) {
                if (listener != null && listener.isStopped()) {
                    result.stopped = true;
                    result.notes.add("扫描已停止，下面是已找到的部分。");
                    break;
                }
                Fetcher.Result page;
                try {
                    page = source.fetch(curUrl);
                } catch (IOException e) {
                    result.notes.add("扫描到这里打开失败，先停下：" + e.getMessage());
                    break;
                }
                result.pagesFetched++;
                html = page.html;
                finalUrl = page.finalUrl;
                seen.add(normalizeUrl(finalUrl));
            }
            String title = NovelParser.chapterTitle(html,
                    "第" + (result.items.size() + 1) + "章");
            String content = NovelParser.extractContent(html);
            content = stripLeadingTitle(content, title);
            Item item = new Item();
            item.title = title;
            item.url = finalUrl;
            item.number = NovelParser.chapterNumber(title);
            item.kind = kindOf(title, item.number);
            item.coverStart = item.coverEnd = item.number;
            item.heading = !continuation;
            if (content.length() >= 20 && cachedChars + content.length() <= MAX_CACHED_CHARS) {
                item.cachedContent = content;
                cachedChars += content.length();
            }
            item.discovery = discovery++;
            item.id = makeId(item);
            result.items.add(item);
            if (result.items.size() % 20 == 0) {
                progress(listener, "已扫描 " + result.items.size() + " 章……");
            }
            NovelParser.Link next = NovelParser.findNext(html, finalUrl);
            if (next == null) {
                break;
            }
            continuation = next.text.replaceAll("\\s+", "").contains("下一页");
            curUrl = next.url;
            curHtml = null;
        }
    }

    // ------------------------------------------------------------ 分部链接识别

    private static final Pattern[] PART_MARKERS = {
            Pattern.compile("\\d{1,4}\\s*[-—~～]\\s*\\d{1,4}"),
            Pattern.compile("第\\s*[0-9零一二三四五六七八九十百千两万]+\\s*[-—~～至到]\\s*"
                    + "[0-9零一二三四五六七八九十百千两万]+\\s*章"),
            Pattern.compile("[（(]\\s*(续|完|全本|完结|上|中|下)\\s*[）)]"),
            Pattern.compile("[（(]\\s*\\d{1,4}\\s*[）)]"),
            Pattern.compile("(续篇|下篇|上篇|中篇|下一部分|上一部分|下一帖|全集|完结篇)"),
            Pattern.compile("第\\s*[0-9零一二三四五六七八九十百千两万]+\\s*[部卷]"),
            Pattern.compile("更新至\\s*第?\\s*\\d+\\s*章")
    };
    private static final Pattern RANGE_ONLY_RE = Pattern.compile(
            "^[（(【\\[]?\\s*第?\\s*\\d{1,4}\\s*[-—~～至到]\\s*\\d{1,4}\\s*章?\\s*[）)】\\]]?$");
    private static final Pattern NEXT_PART_RE = Pattern.compile(
            "(下一部分|下一帖|续篇|下篇|点击.*(继续|下一))");

    /**
     * 在页面链接里找同名分部：同站、文字含书名核心名且带分部标记，
     * 或文字就是纯章节范围（如「（13-15）」），或「下一部分」式链式链接。
     * 目录/最新章节/上下章等导航链接排除。
     */
    public static List<NovelParser.Link> findPartLinks(String page, String baseUrl,
                                                       String core) {
        List<NovelParser.Link> out = new ArrayList<NovelParser.Link>();
        String host = hostOf(baseUrl);
        String coreNorm = normalizeName(core);
        Set<String> seen = new HashSet<String>();
        List<NovelParser.Link> links = NovelParser.extractLinks(page, baseUrl);
        for (int i = 0; i < links.size(); i++) {
            NovelParser.Link l = links.get(i);
            if (!hostOf(l.url).equalsIgnoreCase(host)) {
                continue;
            }
            if (normalizeUrl(l.url).equals(normalizeUrl(baseUrl))) {
                continue;
            }
            String text = l.text.trim();
            if (text.length() == 0 || text.length() > 90) {
                continue;
            }
            String compact = text.replaceAll("\\s+", "");
            if (compact.contains("最新章节") || compact.contains("章节目录")
                    || compact.equals("目录") || compact.contains("返回目录")
                    || compact.contains("上一章") || compact.contains("下一章")
                    || compact.contains("上一页") || compact.contains("下一页")
                    || compact.contains("加入书架") || compact.contains("加入书签")) {
                continue;
            }
            boolean isPart = false;
            if (RANGE_ONLY_RE.matcher(compact).matches()) {
                isPart = true;
            } else if (NEXT_PART_RE.matcher(compact).find()) {
                isPart = true;
            } else if (coreNorm.length() >= 2
                    && normalizeName(text).contains(coreNorm)) {
                // 含书名且带分部标记；或文字恰好就是书名本身（链回首帖）
                if (normalizeName(text).equals(coreNorm)) {
                    isPart = true;
                } else {
                    for (int k = 0; k < PART_MARKERS.length; k++) {
                        if (PART_MARKERS[k].matcher(text).find()) {
                            isPart = true;
                            break;
                        }
                    }
                }
            }
            if (isPart && seen.add(normalizeUrl(l.url))) {
                out.add(l);
            }
        }
        return out;
    }

    // ------------------------------------------------------------ 分部正文拆章

    private static final Pattern HEADING_NUM_RE = Pattern.compile(
            "^第\\s*([0-9]+|[零一二三四五六七八九十百千两万]+)\\s*[章节回](.*)$");
    private static final Pattern HEADING_BARE_NUM_RE = Pattern.compile(
            "^[（(]?\\s*(\\d{1,5})\\s*[）)]?\\s*[、.．:：]\\s*(\\S.*)?$");
    private static final Pattern HEADING_PAREN_NUM_RE = Pattern.compile(
            "^[（(]\\s*(\\d{1,5})\\s*[）)]\\s*(\\S.*)?$");
    private static final Pattern HEADING_SPECIAL_RE = Pattern.compile(
            "^(序章|楔子|引子|番外|后记|尾声|大结局)(.*)$");

    /**
     * 标题行后半段是否像标题：空、分隔符/空格开头，或短且无句读。
     * 正文段落「第一章的正文……」「序章的正文……」会被这里挡掉。
     */
    private static boolean headingRestOk(String rest) {
        if (rest == null || rest.trim().length() == 0) {
            return true;
        }
        char first = rest.charAt(0);
        if (first == ' ' || first == '　' || first == ':' || first == '：'
                || first == '、' || first == '.' || first == '．'
                || first == '-' || first == '—' || first == '·') {
            return rest.trim().length() <= 50;
        }
        String r = rest.trim();
        if (r.length() > 16) {
            return false;
        }
        if ("的了里中时后前是就把被在和与也都还又".indexOf(r.charAt(0)) >= 0) {
            return false;
        }
        return r.indexOf('。') < 0 && r.indexOf('，') < 0 && r.indexOf('！') < 0
                && r.indexOf('？') < 0 && r.indexOf('；') < 0 && r.indexOf('、') < 0;
    }

    private static final class Heading {
        int lineIndex;
        int number;
        int kind;
        String title;
    }

    /**
     * 把一个分部页的正文按章节标题拆成单章清单项（正文缓存进 item）。
     * 拆不出标题时整页作一项，覆盖范围用标题里的章节范围。
     * 返回空表示这页没有像样正文。
     */
    public static List<Item> splitPartContent(String content, String pageTitle,
                                              int[] range, String url, int discoveryBase) {
        List<Item> items = new ArrayList<Item>();
        if (content == null || content.trim().length() < 20) {
            return items;
        }
        String[] lines = content.split("\n\n");
        List<Heading> candidates = new ArrayList<Heading>();
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].trim();
            if (line.length() == 0 || line.length() > 60) {
                continue;
            }
            Heading h = parseHeading(line);
            if (h != null) {
                h.lineIndex = i;
                candidates.add(h);
            }
        }
        List<Heading> headings = chooseHeadings(candidates, range);
        if (headings.size() == 0) {
            Item item = new Item();
            item.title = pageTitle != null && pageTitle.length() > 0
                    ? NovelParser.stripPartSuffix(pageTitle) : "未命名分部";
            if (range != null) {
                item.title = item.title + "（第" + range[0] + "-" + range[1] + "章）";
                item.number = range[0];
                item.coverStart = range[0];
                item.coverEnd = range[1];
            } else {
                item.number = NovelParser.chapterNumber(pageTitle);
                item.coverStart = item.coverEnd = item.number;
            }
            item.kind = kindOf(item.title, item.number);
            item.url = url;
            item.cachedContent = content.trim();
            item.discovery = discoveryBase;
            item.id = makeId(item);
            items.add(item);
            return items;
        }
        // 第一个标题之前的文字（引言/上章尾巴）并入第一章，不丢内容
        String prefix = joinLines(lines, 0, headings.get(0).lineIndex);
        for (int h = 0; h < headings.size(); h++) {
            Heading heading = headings.get(h);
            int from = heading.lineIndex + 1;
            int to = h + 1 < headings.size() ? headings.get(h + 1).lineIndex : lines.length;
            String body = joinLines(lines, from, to);
            if (h == 0 && prefix.length() > 0) {
                body = prefix + (body.length() > 0 ? "\n\n" + body : "");
            }
            Item item = new Item();
            item.title = heading.title;
            item.number = heading.number;
            item.kind = heading.kind;
            item.coverStart = item.coverEnd = heading.number;
            // 整个分部只拆出一章且标题带范围：这一项覆盖整个范围
            if (headings.size() == 1 && range != null && heading.number == range[0]) {
                item.coverEnd = range[1];
            }
            item.url = url;
            item.cachedContent = body;
            item.discovery = discoveryBase + h;
            item.id = makeId(item);
            items.add(item);
        }
        return items;
    }

    private static Heading parseHeading(String line) {
        Matcher m = HEADING_NUM_RE.matcher(line);
        if (m.find() && headingRestOk(m.group(2))) {
            Heading h = new Heading();
            h.number = NovelParser.parseNumberToken(m.group(1));
            h.kind = KIND_NORMAL;
            h.title = line;
            return h.number > 0 ? h : null;
        }
        m = HEADING_SPECIAL_RE.matcher(line);
        if (m.find() && headingRestOk(m.group(2))) {
            Heading h = new Heading();
            h.number = -1;
            h.kind = isPrefaceWord(m.group(1)) ? KIND_PREFACE : KIND_EXTRA;
            h.title = line;
            return h;
        }
        m = HEADING_BARE_NUM_RE.matcher(line);
        if (m.find()) {
            Heading h = new Heading();
            h.number = NovelParser.parseNumberToken(m.group(1));
            h.kind = KIND_NORMAL;
            h.title = line;
            return h.number > 0 ? h : null;
        }
        m = HEADING_PAREN_NUM_RE.matcher(line);
        if (m.find()) {
            Heading h = new Heading();
            h.number = NovelParser.parseNumberToken(m.group(1));
            h.kind = KIND_NORMAL;
            h.title = line;
            return h.number > 0 ? h : null;
        }
        return null;
    }

    /**
     * 从候选标题里挑可信的一串：有范围时只认范围内的号；无范围时挑
     * 最长的一串严格递增号（避开正文里「1、」式编号的干扰）。
     * 序章/番外类标题按位置保留。
     */
    private static List<Heading> chooseHeadings(List<Heading> candidates, int[] range) {
        List<Heading> numbered = new ArrayList<Heading>();
        List<Heading> specials = new ArrayList<Heading>();
        for (int i = 0; i < candidates.size(); i++) {
            Heading h = candidates.get(i);
            if (h.number > 0) {
                if (range == null || (h.number >= range[0] && h.number <= range[1])) {
                    numbered.add(h);
                }
            } else {
                specials.add(h);
            }
        }
        List<Heading> chosen = new ArrayList<Heading>();
        if (range != null) {
            // 范围内按出现顺序取严格递增的（同号只取第一个）
            int last = -1;
            for (int i = 0; i < numbered.size(); i++) {
                if (numbered.get(i).number > last) {
                    chosen.add(numbered.get(i));
                    last = numbered.get(i).number;
                }
            }
        } else if (numbered.size() == 1) {
            // 只有一个候选：标题写明「第X章」的才认，裸数字不认（怕误判）
            Heading h = numbered.get(0);
            if (h.title.startsWith("第")) {
                chosen.add(h);
            }
        } else {
            // 最长严格递增子串（贪心从每个起点试，取最长、最早的）
            List<Heading> best = new ArrayList<Heading>();
            for (int s = 0; s < numbered.size(); s++) {
                List<Heading> seq = new ArrayList<Heading>();
                int last = -1;
                for (int i = s; i < numbered.size(); i++) {
                    if (numbered.get(i).number > last) {
                        seq.add(numbered.get(i));
                        last = numbered.get(i).number;
                    }
                }
                if (seq.size() > best.size()) {
                    best = seq;
                }
            }
            if (best.size() >= 2) {
                chosen = best;
            }
        }
        // 特殊标题并入并按行序排；没有编号标题时只保留特殊标题串
        List<Heading> all = new ArrayList<Heading>(chosen);
        for (int i = 0; i < specials.size(); i++) {
            all.add(specials.get(i));
        }
        Collections.sort(all, new Comparator<Heading>() {
            @Override
            public int compare(Heading a, Heading b) {
                return a.lineIndex - b.lineIndex;
            }
        });
        return all;
    }

    private static String joinLines(String[] lines, int from, int to) {
        StringBuilder sb = new StringBuilder();
        for (int i = from; i < to && i < lines.length; i++) {
            String line = lines[i].trim();
            if (line.length() == 0) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append("\n\n");
            }
            sb.append(line);
        }
        return sb.toString();
    }

    // ------------------------------------------------------------ 排序/重复/缺章

    public static int kindOf(String title, int number) {
        if (title == null) {
            return KIND_NORMAL;
        }
        String t = title.trim();
        if (t.startsWith("序章") || t.startsWith("楔子") || t.startsWith("引子")
                || t.startsWith("前言")) {
            return KIND_PREFACE;
        }
        if (t.startsWith("番外") || t.startsWith("后记") || t.startsWith("尾声")
                || t.startsWith("完本感言") || t.startsWith("上架感言")) {
            return KIND_EXTRA;
        }
        return KIND_NORMAL;
    }

    private static boolean isPrefaceWord(String w) {
        return w.equals("序章") || w.equals("楔子") || w.equals("引子");
    }

    /**
     * 排序并标重复。preserveSelected 非空时，这些 id 的勾选状态不被
     * 重复标记改动（加入扫描时保留用户已有勾选）。
     */
    public static void sortAndMarkDuplicates(List<Item> items,
                                             Set<String> preserveSelected) {
        // 先按发现顺序给无号项插值排序键：跟在前一个有号项后面
        List<Item> byDiscovery = new ArrayList<Item>(items);
        Collections.sort(byDiscovery, new Comparator<Item>() {
            @Override
            public int compare(Item a, Item b) {
                return a.discovery - b.discovery;
            }
        });
        double lastKey = 0;
        for (int i = 0; i < byDiscovery.size(); i++) {
            Item item = byDiscovery.get(i);
            if (item.kind == KIND_PREFACE) {
                item.sortKey = -1000000 + item.discovery * 0.001;
            } else if (item.kind == KIND_EXTRA) {
                item.sortKey = 1000000 + item.discovery * 0.001;
            } else if (item.number > 0) {
                item.sortKey = item.number + item.orderHint * 0.1;
                if (item.number > lastKey) {
                    lastKey = item.number;
                }
            } else if (item.segment && item.orderHint > 0) {
                // （续）/（下）这类无号段排在有号段之后，按上<中<下<续<完
                item.sortKey = 900000 + item.orderHint + item.discovery * 0.001;
            } else {
                item.sortKey = lastKey + 0.5;
            }
        }
        // 段/整分部覆盖范围重叠：按起始号升序、范围宽的优先、正文长的优先
        // 贪心保留不重叠的一份，其余标重复/重叠默认不勾（清单可见可改）
        for (int i = 0; i < items.size(); i++) {
            items.get(i).duplicate = false;
            items.get(i).overlapped = false;
        }
        List<Item> coverItems = new ArrayList<Item>();
        for (int i = 0; i < items.size(); i++) {
            Item item = items.get(i);
            if (item.kind == KIND_NORMAL && item.coverStart > 0
                    && item.coverEnd >= item.coverStart
                    && (item.segment || item.coverEnd > item.coverStart)) {
                coverItems.add(item);
            }
        }
        Collections.sort(coverItems, new Comparator<Item>() {
            @Override
            public int compare(Item a, Item b) {
                if (a.coverStart != b.coverStart) {
                    return a.coverStart - b.coverStart;
                }
                if (a.coverEnd != b.coverEnd) {
                    return b.coverEnd - a.coverEnd;
                }
                if (cachedLen(a) != cachedLen(b)) {
                    return cachedLen(b) - cachedLen(a);
                }
                return a.discovery - b.discovery;
            }
        });
        List<int[]> keptRanges = new ArrayList<int[]>();
        for (int i = 0; i < coverItems.size(); i++) {
            Item item = coverItems.get(i);
            boolean overlap = false;
            for (int k = 0; k < keptRanges.size(); k++) {
                int[] r = keptRanges.get(k);
                if (item.coverStart <= r[1] && r[0] <= item.coverEnd
                        && !(item.coverStart == r[0]
                                && item.coverEnd == r[1]
                                && item.orderHint != r[2]
                                && item.orderHint > 0 && r[2] > 0)) {
                    overlap = true;
                    break;
                }
            }
            if (overlap) {
                item.duplicate = true;
                item.overlapped = true;
                if (preserveSelected == null || !preserveSelected.contains(item.id)) {
                    item.selected = false;
                }
            } else {
                keptRanges.add(new int[]{item.coverStart, item.coverEnd, item.orderHint});
            }
        }
        // 单章同号重复：正文缓存最长的一份为首选（没缓存时最早发现的）；
        // 章号落在已保留段范围内的单章也算重复，不重复下载同一章
        Map<Integer, Item> primaryByNumber = new HashMap<Integer, Item>();
        for (int i = 0; i < items.size(); i++) {
            Item item = items.get(i);
            if (item.kind != KIND_NORMAL || item.number <= 0 || !item.heading
                    || item.segment || item.coverEnd > item.coverStart) {
                continue;
            }
            if (insideKeptRange(keptRanges, item.number)) {
                item.duplicate = true;
                item.overlapped = true;
                if (preserveSelected == null || !preserveSelected.contains(item.id)) {
                    item.selected = false;
                }
                continue;
            }
            Item cur = primaryByNumber.get(Integer.valueOf(item.number));
            if (cur == null || cachedLen(item) > cachedLen(cur)
                    || (cachedLen(item) == cachedLen(cur)
                            && item.discovery < cur.discovery)) {
                primaryByNumber.put(Integer.valueOf(item.number), item);
            }
        }
        for (int i = 0; i < items.size(); i++) {
            Item item = items.get(i);
            if (item.kind != KIND_NORMAL || item.number <= 0 || !item.heading
                    || item.segment || item.coverEnd > item.coverStart
                    || item.duplicate) {
                continue;
            }
            Item primary = primaryByNumber.get(Integer.valueOf(item.number));
            if (primary != null && primary != item) {
                item.duplicate = true;
                if (preserveSelected == null || !preserveSelected.contains(item.id)) {
                    item.selected = false;
                }
            }
        }
        Collections.sort(items, new Comparator<Item>() {
            @Override
            public int compare(Item a, Item b) {
                int c = Double.compare(a.sortKey, b.sortKey);
                if (c != 0) {
                    return c;
                }
                if (a.coverEnd != b.coverEnd) {
                    return b.coverEnd - a.coverEnd;
                }
                if (a.duplicate != b.duplicate) {
                    return a.duplicate ? 1 : -1;
                }
                return a.discovery - b.discovery;
            }
        });
    }

    private static boolean insideKeptRange(List<int[]> keptRanges, int number) {
        for (int i = 0; i < keptRanges.size(); i++) {
            int[] r = keptRanges.get(i);
            if (number >= r[0] && number <= r[1]) {
                return true;
            }
        }
        return false;
    }

    private static int cachedLen(Item item) {
        return item.cachedContent == null ? 0 : item.cachedContent.length();
    }

    /** 缺章检测：按首选项的覆盖范围算，缺口与开头缺失分别记录。 */
    public static void computeMissing(Result result) {
        result.missing.clear();
        result.missingFrom = -1;
        Set<Integer> covered = new HashSet<Integer>();
        int min = Integer.MAX_VALUE;
        int max = -1;
        for (int i = 0; i < result.items.size(); i++) {
            Item item = result.items.get(i);
            if (item.kind != KIND_NORMAL || item.duplicate) {
                continue;
            }
            int s = item.coverStart > 0 ? item.coverStart : item.number;
            int e = item.coverEnd > 0 ? item.coverEnd : item.number;
            if (s <= 0 || e < s || e - s > 5000) {
                continue;
            }
            for (int n = s; n <= e; n++) {
                covered.add(Integer.valueOf(n));
            }
            min = Math.min(min, s);
            max = Math.max(max, e);
        }
        if (max < 0) {
            return;
        }
        if (min > 1) {
            result.missingFrom = min - 1;
        }
        if (max - min <= 5000) {
            for (int n = min; n <= max; n++) {
                if (!covered.contains(Integer.valueOf(n))) {
                    result.missing.add(Integer.valueOf(n));
                }
            }
        }
    }

    /** 缺章/缺段提示文案，没有缺失返回空串。连续缺失压缩成范围。 */
    public static String missingText(Result result) {
        StringBuilder sb = new StringBuilder();
        if (result.missingFrom > 0) {
            sb.append("没找到第1-").append(result.missingFrom).append("章");
        }
        if (!result.missing.isEmpty()) {
            if (sb.length() > 0) {
                sb.append("；");
            }
            sb.append("中间缺");
            // 连续号压缩成「第12-13章」一段一段列
            List<String> spans = new ArrayList<String>();
            int spanStart = result.missing.get(0);
            int prev = spanStart;
            for (int i = 1; i < result.missing.size(); i++) {
                int n = result.missing.get(i);
                if (n == prev + 1) {
                    prev = n;
                } else {
                    spans.add(spanStart == prev ? "第" + spanStart + "章"
                            : "第" + spanStart + "-" + prev + "章");
                    spanStart = prev = n;
                }
            }
            spans.add(spanStart == prev ? "第" + spanStart + "章"
                    : "第" + spanStart + "-" + prev + "章");
            int show = Math.min(spans.size(), 12);
            for (int i = 0; i < show; i++) {
                if (i > 0) {
                    sb.append("、");
                }
                sb.append(spans.get(i));
            }
            if (spans.size() > show) {
                sb.append("等共").append(result.missing.size()).append("章");
            }
        }
        if (sb.length() > 0) {
            sb.append("。可能是源站本身缺，也可能是没扫到，"
                    + "可把缺的那部分网址粘贴后点「加入扫描」补上。");
        }
        return sb.toString();
    }

    // ------------------------------------------------------------ 工具

    public static String makeId(Item item) {
        return item.url + "#" + item.number + "#" + item.title;
    }

    private static String stripLeadingTitle(String content, String title) {
        if (content == null) {
            return "";
        }
        if (title != null && title.length() > 0 && content.startsWith(title)) {
            String rest = content.substring(title.length()).trim();
            if (rest.length() > 0) {
                return rest;
            }
        }
        return content;
    }

    private static void progress(Listener listener, String msg) {
        if (listener != null) {
            listener.onProgress(msg);
        }
    }

    private static String hostOf(String url) {
        try {
            return new URL(url).getHost();
        } catch (Exception e) {
            return "";
        }
    }

    private static String normalizeUrl(String url) {
        if (url == null) {
            return "";
        }
        String u = url.trim();
        int hash = u.indexOf('#');
        if (hash >= 0) {
            u = u.substring(0, hash);
        }
        while (u.endsWith("/") && u.length() > 8) {
            u = u.substring(0, u.length() - 1);
        }
        return u.toLowerCase();
    }

    /** 书名归一化：去空格标点，只留文字数字，方便比对同名。 */
    public static String normalizeName(String s) {
        if (s == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (Character.isLetterOrDigit(c)) {
                sb.append(Character.toLowerCase(c));
            }
        }
        return sb.toString();
    }

    private static boolean coreMatches(String a, String b) {
        String na = normalizeName(a);
        String nb = normalizeName(b);
        if (na.length() < 2 || nb.length() < 2) {
            return false;
        }
        return na.equals(nb) || na.contains(nb) || nb.contains(na);
    }

    /** 已选清单的签名：选择变了签名就变，续抓状态与选择严格对应。 */
    public static String selectionSignature(List<Item> selectedInOrder) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < selectedInOrder.size(); i++) {
            sb.append(selectedInOrder.get(i).id).append('\n');
        }
        return sb.toString();
    }

    // ------------------------------------------------------------ 同名章节段扫描（v1.2）

    public static final int MAX_LISTING_PAGES = 20;

    /** 一本书的章节段分组：同核心名（同作者）的一组段链接。 */
    public static final class BookGroup {
        public String coreName = "";
        public String author = "";
        public final List<Item> items = new ArrayList<Item>();

        public String label() {
            StringBuilder sb = new StringBuilder();
            sb.append("《").append(coreName).append("》");
            if (author.length() > 0) {
                sb.append(" 作者：").append(author);
            }
            sb.append(" 共").append(items.size()).append("段");
            int min = Integer.MAX_VALUE;
            int max = -1;
            for (int i = 0; i < items.size(); i++) {
                Item it = items.get(i);
                if (it.coverStart > 0) {
                    min = Math.min(min, it.coverStart);
                    max = Math.max(max, it.coverEnd);
                }
            }
            if (max > 0) {
                sb.append("（第").append(min).append("-").append(max).append("章）");
            }
            return sb.toString();
        }
    }

    /** 从链接/标题文字解析出的章节段信息。 */
    public static final class SegmentInfo {
        public String core = "";
        public String author = "";
        public int start = -1;
        public int end = -1;
        public int orderHint = 0;      // 上1 中2 下3 续4 完5，无号段排序用
        public String orderLabel = ""; // 续/上/中/下 等原文
        public String markerText = ""; // 原文里的范围标记，如 (16-18)

        public boolean hasRange() {
            return start > 0 && end >= start;
        }
    }

    /** 站内搜索表单（通用发现，不写死某个站的搜索地址）。 */
    public static final class SearchForm {
        public String action = "";
        public String method = "get";
        public String charset = "UTF-8";
        public String keywordField = "";
        public int score = 0;             // 像搜索表单的程度，候选排序用
        public final Map<String, String> params = new LinkedHashMap<String, String>();
    }

    private static final Pattern SEG_RANGE_PAREN_RE = Pattern.compile(
            "[（(【\\[]\\s*第?\\s*(\\d{1,4})\\s*[-—~～至到]\\s*(\\d{1,4})\\s*章?\\s*[）)】\\]]");
    private static final Pattern SEG_RANGE_DI_RE = Pattern.compile(
            "第\\s*([0-9]+|[零一二三四五六七八九十百千两万]+)\\s*[-—~～至到]\\s*"
                    + "([0-9]+|[零一二三四五六七八九十百千两万]+)\\s*章");
    private static final Pattern SEG_RANGE_BARE_RE = Pattern.compile(
            "(?<![0-9])(\\d{1,4})\\s*[-—~～]\\s*(\\d{1,4})(?![0-9])");
    private static final Pattern SEG_SINGLE_PAREN_RE = Pattern.compile(
            "[（(]\\s*(\\d{1,4})\\s*[）)]");
    private static final Pattern SEG_ORDER_RE = Pattern.compile(
            "[（(]\\s*(续|完|全本|完结|上|中|下)\\s*[）)]"
                    + "|(续篇|下篇|上篇|中篇|完结篇)\\s*$");
    private static final Pattern AUTHOR_RE = Pattern.compile(
            "作者\\s*[:：]?\\s*([^\\s，。；、|/]{1,30})");
    private static final Pattern DATE_RE = Pattern.compile(
            "\\d{4}[-/]\\d{1,2}[-/]\\d{1,2}(\\s+\\d{1,2}:\\d{2}(:\\d{2})?)?");

    private static boolean validSegRange(int start, int end) {
        return start >= 1 && end >= start && end - start <= 2000 && end <= 100000;
    }

    public static String parseAuthor(String text) {
        if (text == null) {
            return "";
        }
        Matcher m = AUTHOR_RE.matcher(text);
        if (m.find()) {
            String a = m.group(1).trim();
            // 作者名后面粘着日期/章节段时截断
            a = DATE_RE.matcher(a).replaceAll("").trim();
            // 作者名后粘着 [AI辅助]、【…】、（…）等后缀时截断
            int cut = -1;
            String cutChars = "([（【";
            for (int i = 0; i < cutChars.length(); i++) {
                int idx = a.indexOf(cutChars.charAt(i));
                if (idx >= 0 && (cut < 0 || idx < cut)) {
                    cut = idx;
                }
            }
            if (cut > 0) {
                a = a.substring(0, cut).trim();
            }
            return a;
        }
        return "";
    }

    /**
     * 解析一条章节段链接文字，如「【禁忌书屋】【某书名：副标题】(16-18)」，
     * context 是链接后紧跟的文字（作者/日期常在那里）。
     * 不是章节段链接（无范围/单号/续标记，或抽不出书名）返回 null。
     */
    public static SegmentInfo parseSegmentLink(String text, String context) {
        if (text == null) {
            return null;
        }
        String t = text.trim();
        if (t.length() < 3 || t.length() > 140) {
            return null;
        }
        String author = parseAuthor(t);
        if (author.length() == 0) {
            author = parseAuthor(context);
        }
        return parseSegmentTitle(t, author);
    }

    /** 解析帖子标题/链接文字里的书名核心名与章节段范围。 */
    public static SegmentInfo parseSegmentTitle(String text, String author) {
        if (text == null) {
            return null;
        }
        String t = text.trim();
        // 帖子标题常带站名尾巴「书名（10-11） - 某站」，取含标记的那一段
        String[] parts = t.split("\\s+-\\s+|_|\\|");
        if (parts.length > 1) {
            for (int i = 0; i < parts.length; i++) {
                if (hasSegmentMarker(parts[i])) {
                    t = parts[i].trim();
                    break;
                }
            }
        }
        SegmentInfo info = new SegmentInfo();
        info.author = author == null ? "" : author.trim();
        if (info.author.length() == 0) {
            info.author = parseAuthor(t);
        }
        String rest = null;
        Matcher m = SEG_RANGE_PAREN_RE.matcher(t);
        if (m.find() && validSegRange(num(m.group(1)), num(m.group(2)))) {
            info.start = num(m.group(1));
            info.end = num(m.group(2));
            info.markerText = m.group(0);
            rest = t.substring(0, m.start()) + " " + t.substring(m.end());
        } else if ((m = SEG_RANGE_DI_RE.matcher(t)).find()
                && validSegRange(NovelParser.parseNumberToken(m.group(1)),
                        NovelParser.parseNumberToken(m.group(2)))) {
            info.start = NovelParser.parseNumberToken(m.group(1));
            info.end = NovelParser.parseNumberToken(m.group(2));
            info.markerText = m.group(0);
            rest = t.substring(0, m.start()) + " " + t.substring(m.end());
        } else if ((m = SEG_RANGE_BARE_RE.matcher(t)).find()
                && validSegRange(num(m.group(1)), num(m.group(2)))
                && num(m.group(2)) > num(m.group(1))) {
            info.start = num(m.group(1));
            info.end = num(m.group(2));
            info.markerText = m.group(0);
            rest = t.substring(0, m.start()) + " " + t.substring(m.end());
        } else if ((m = Pattern.compile(
                "[（(]\\s*(\\d{1,4})\\s*(上|中|下)\\s*[）)]")
                .matcher(t)).find()) {
            info.start = info.end = num(m.group(1));
            info.orderLabel = m.group(2);
            info.orderHint = orderHintOf(m.group(2));
            info.markerText = m.group(0);
            rest = t.substring(0, m.start()) + " " + t.substring(m.end());
        } else if ((m = SEG_SINGLE_PAREN_RE.matcher(t)).find()
                && num(m.group(1)) >= 1 && num(m.group(1)) <= 100000) {
            info.start = info.end = num(m.group(1));
            info.markerText = m.group(0);
            rest = t.substring(0, m.start()) + " " + t.substring(m.end());
        } else if ((m = SEG_ORDER_RE.matcher(t)).find()) {
            String word = m.group(1) != null ? m.group(1) : m.group(2);
            info.orderLabel = word;
            info.orderHint = orderHintOf(word);
            info.markerText = m.group(0);
            rest = t.substring(0, m.start()) + " " + t.substring(m.end());
        } else {
            return null;
        }
        String core = extractCoreName(rest);
        if (core.length() < 2) {
            return null;
        }
        String compact = core.replaceAll("\\s+", "");
        if (compact.equals("目录") || compact.equals("最新章节")
                || compact.equals("下一页") || compact.equals("上一页")
                || compact.equals("首页") || compact.equals("搜索")
                || compact.equals("章节目录")) {
            return null;
        }
        // 「第一章 开始（1）」这类是单章标题，不是书名分段
        if (compact.startsWith("第") && NovelParser.chapterNumber(compact) > 0) {
            return null;
        }
        info.core = core;
        return info;
    }

    private static int num(String s) {
        try {
            return Integer.parseInt(s);
        } catch (Exception e) {
            return -1;
        }
    }

    private static int orderHintOf(String word) {
        if (word.startsWith("上")) {
            return 1;
        }
        if (word.startsWith("中")) {
            return 2;
        }
        if (word.startsWith("下")) {
            return 3;
        }
        if (word.startsWith("续")) {
            return 4;
        }
        return 5; // 完/全本/完结
    }

    private static boolean hasSegmentMarker(String t) {
        return SEG_RANGE_PAREN_RE.matcher(t).find()
                || SEG_RANGE_DI_RE.matcher(t).find()
                || SEG_SINGLE_PAREN_RE.matcher(t).find()
                || SEG_ORDER_RE.matcher(t).find();
    }

    private static boolean isCategoryName(String s) {
        return s.contains("书屋") || s.contains("论坛") || s.contains("小说")
                || s.contains("文学") || s.contains("书库") || s.contains("版区")
                || s.contains("专区") || s.contains("分类") || s.contains("频道")
                || s.contains("书院") || s.contains("阅读网") || s.endsWith("网");
    }

    /**
     * 从去掉范围标记的标题里抽书名核心名：
     * 【禁忌书屋】【书名】→书名；【禁忌书屋】书名→书名；【书名】→书名；
     * 作者/日期尾巴剥掉。
     */
    public static String extractCoreName(String rest) {
        if (rest == null) {
            return "";
        }
        String s = rest;
        s = AUTHOR_RE.matcher(s).replaceAll(" ");
        s = DATE_RE.matcher(s).replaceAll(" ");
        s = s.replace("《", "").replace("》", "").trim();
        s = s.replaceAll("^[\\s\\-_|：:·、]+|[\\s\\-_|：:·、]+$", "").trim();
        // 收集开头的【…】/[…] 组
        List<String> groups = new ArrayList<String>();
        String tail = s;
        Pattern leadRe = Pattern.compile("^【([^】]{1,40})】\\s*|^\\[([^\\]]{1,40})\\]\\s*");
        Matcher lm;
        while ((lm = leadRe.matcher(tail)).find()) {
            groups.add(lm.group(1) != null ? lm.group(1).trim() : lm.group(2).trim());
            tail = tail.substring(lm.end()).trim();
        }
        String core;
        if (groups.size() >= 2) {
            // 【分类】【书名】：第一组是分类，第二组是书名，尾巴是副标题等
            core = groups.get(1) + (tail.length() > 0 ? tail : "");
        } else if (groups.size() == 1) {
            if (tail.length() == 0) {
                core = groups.get(0);
            } else if (isCategoryName(groups.get(0))) {
                core = tail;
            } else {
                core = groups.get(0) + tail;
            }
        } else {
            core = s;
            // 「禁忌书屋【书名】」：分类名没带括号、书名在【】里
            Matcher cm = Pattern.compile("^([^【]{1,12})【([^】]{1,60})】(.*)$")
                    .matcher(core);
            if (cm.find() && isCategoryName(cm.group(1).trim())) {
                core = cm.group(2).trim() + cm.group(3).trim();
            } else {
                // 尾巴上的【分类】去掉
                core = core.replaceAll("【[^】]{1,16}】\\s*$", "").trim();
            }
        }
        // 尾巴上的 [AI辅助] 这类方括号后缀去掉
        core = core.replaceAll("\\[[^\\]]{1,20}\\]\\s*$", "").trim();
        core = NovelParser.stripPartSuffix(core);
        core = core.replaceAll("\\s+", " ").trim();
        core = core.replaceAll("^[\\s\\-_|：:·、]+|[\\s\\-_|：:·、]+$", "").trim();
        return core;
    }

    /** 段清单项的显示标题：书名 + 范围标记（保留原标题的样子）。 */
    public static String segmentLabel(SegmentInfo info) {
        if (info.hasRange()) {
            if (info.start == info.end) {
                return info.core + "（" + info.start + "）";
            }
            return info.core + "（" + info.start + "-" + info.end + "）";
        }
        if (info.orderLabel.length() > 0) {
            return info.core + "（" + info.orderLabel + "）";
        }
        return info.core;
    }

    private static Item makeSegmentItem(SegmentInfo info, String url, int discovery) {
        Item item = new Item();
        item.segment = true;
        item.title = segmentLabel(info);
        item.url = url;
        item.coreName = info.core;
        item.author = info.author;
        item.orderHint = info.orderHint;
        item.orderLabel = info.orderLabel;
        if (info.hasRange()) {
            item.number = info.start;
            item.coverStart = info.start;
            item.coverEnd = info.end;
        } else {
            item.number = -1;
            item.coverStart = -1;
            item.coverEnd = -1;
        }
        item.kind = KIND_NORMAL;
        item.sourceLabel = info.author.length() > 0 ? "作者：" + info.author : "";
        item.discovery = discovery;
        item.id = makeId(item);
        return item;
    }

    /** 同一帖子的不同网址写法归一：tid 参数 / thread-123- / /thread/123。 */
    public static String canonicalKey(String url) {
        if (url == null) {
            return "";
        }
        String host = hostOf(url).toLowerCase();
        Matcher m = Pattern.compile("[?&]tid=(\\d+)").matcher(url);
        if (m.find()) {
            return host + "#tid=" + m.group(1);
        }
        m = Pattern.compile("thread-(\\d+)-").matcher(url);
        if (m.find()) {
            return host + "#tid=" + m.group(1);
        }
        m = Pattern.compile("/thread/(\\d+)(?:[/?#]|$)").matcher(url);
        if (m.find()) {
            return host + "#tid=" + m.group(1);
        }
        return normalizeUrl(url);
    }

    /**
     * 把一页（搜索结果/列表页）里的章节段链接按书名核心名+作者分组。
     * 同组内同一帖子去重；不同作者的同名书分开成组，不串书。
     */
    public static List<BookGroup> groupListing(String html, String baseUrl) {
        List<BookGroup> groups = new ArrayList<BookGroup>();
        String host = hostOf(baseUrl);
        List<NovelParser.Link> links = NovelParser.extractLinks(html, baseUrl);
        int discovery = 0;
        for (int i = 0; i < links.size(); i++) {
            NovelParser.Link l = links.get(i);
            if (!hostOf(l.url).equalsIgnoreCase(host)) {
                continue;
            }
            SegmentInfo info = parseSegmentLink(l.text, l.context);
            if (info == null) {
                continue;
            }
            addSegmentToGroups(groups, info, l.url, discovery);
            discovery++;
        }
        return groups;
    }

    /** 把一条段链接并入分组（同核心名+同作者一组，同帖去重）。 */
    private static void addSegmentToGroups(List<BookGroup> groups,
                                           SegmentInfo info, String url,
                                           int discovery) {
        BookGroup group = null;
        for (int g = 0; g < groups.size(); g++) {
            BookGroup cand = groups.get(g);
            if (normalizeName(cand.coreName).equals(normalizeName(info.core))
                    && normalizeName(cand.author).equals(normalizeName(info.author))) {
                group = cand;
                break;
            }
        }
        if (group == null) {
            group = new BookGroup();
            group.coreName = info.core;
            group.author = info.author;
            groups.add(group);
        }
        String key = canonicalKey(url);
        for (int k = 0; k < group.items.size(); k++) {
            if (canonicalKey(group.items.get(k).url).equals(key)) {
                return;
            }
        }
        group.items.add(makeSegmentItem(info, url, discovery));
    }

    private static final Pattern COOL18_RESULT_LINK_RE = Pattern.compile(
            "(?is)<a\\b[^>]*href\\s*=\\s*(?:\"([^\"]*threadview[^\"]*)\""
                    + "|'([^']*threadview[^']*)'|([^\\s>]*threadview[^\\s>]*))"
                    + "[^>]*>(.*?)</a>");
    private static final Pattern COOL18_LF_RE = Pattern.compile(
            "(?is)<p\\b[^>]*class\\s*=\\s*(?:\"[^\"]*\\blf\\b[^\"]*\""
                    + "|'[^']*\\blf\\b[^']*')[^>]*>(.*?)</p>");

    /**
     * 解析 cool18 /search.php 结果结构：li 里 a[href 含 threadview]，
     * 内含多个 p.lf（第一个是版块名、最长的是标题）、p.lr 是日期；
     * 标题尾部可能带「作者：XXX」与日期。取最长 p.lf 为标题再走
     * 段链接解析分组。没有 p.lf 的链接跳过（通用 groupListing 兜底）。
     */
    public static List<BookGroup> parseCool18SearchResults(String html,
                                                           String baseUrl) {
        List<BookGroup> groups = new ArrayList<BookGroup>();
        if (html == null) {
            return groups;
        }
        String host = hostOf(baseUrl);
        int discovery = 0;
        Matcher m = COOL18_RESULT_LINK_RE.matcher(html);
        while (m.find()) {
            String href = m.group(1) != null ? m.group(1)
                    : (m.group(2) != null ? m.group(2) : m.group(3));
            if (href == null) {
                continue;
            }
            String abs;
            try {
                URL u = new URL(new URL(baseUrl), NovelParser.unescape(href.trim()));
                abs = new URL(u.getProtocol(), u.getHost(), u.getPort(),
                        u.getFile()).toExternalForm();
            } catch (Exception e) {
                continue;
            }
            if (!hostOf(abs).equalsIgnoreCase(host)) {
                continue;
            }
            String inner = m.group(4) == null ? "" : m.group(4);
            String title = "";
            Matcher lf = COOL18_LF_RE.matcher(inner);
            while (lf.find()) {
                String t = NovelParser.stripInline(lf.group(1));
                if (t.length() > title.length()) {
                    title = t;
                }
            }
            if (title.length() == 0) {
                continue;
            }
            // 标题尾部的日期剥掉（作者由段解析处理）
            title = DATE_RE.matcher(title).replaceAll(" ").trim();
            SegmentInfo info = parseSegmentLink(title, "");
            if (info == null) {
                continue;
            }
            addSegmentToGroups(groups, info, abs, discovery++);
        }
        return groups;
    }

    private static int totalSegments(List<BookGroup> groups) {
        int n = 0;
        for (int i = 0; i < groups.size(); i++) {
            n += groups.get(i).items.size();
        }
        return n;
    }

    /** 把新一页的分组并入已有分组（同核心名+同作者合并，段按帖子去重）。 */
    private static void mergeGroupsInto(List<BookGroup> into, List<BookGroup> more) {
        int maxDiscovery = -1;
        for (int i = 0; i < into.size(); i++) {
            for (int k = 0; k < into.get(i).items.size(); k++) {
                maxDiscovery = Math.max(maxDiscovery,
                        into.get(i).items.get(k).discovery);
            }
        }
        for (int i = 0; i < more.size(); i++) {
            BookGroup src = more.get(i);
            BookGroup dst = null;
            for (int g = 0; g < into.size(); g++) {
                BookGroup cand = into.get(g);
                if (normalizeName(cand.coreName).equals(normalizeName(src.coreName))
                        && normalizeName(cand.author).equals(normalizeName(src.author))) {
                    dst = cand;
                    break;
                }
            }
            if (dst == null) {
                dst = new BookGroup();
                dst.coreName = src.coreName;
                dst.author = src.author;
                into.add(dst);
            }
            Set<String> keys = new HashSet<String>();
            for (int k = 0; k < dst.items.size(); k++) {
                keys.add(canonicalKey(dst.items.get(k).url));
            }
            for (int k = 0; k < src.items.size(); k++) {
                Item item = src.items.get(k);
                if (keys.add(canonicalKey(item.url))) {
                    item.discovery = ++maxDiscovery;
                    dst.items.add(item);
                }
            }
        }
    }

    /**
     * 作者没解析到的段并入同核心名唯一作者组；同名多作者时保持独立，
     * 免得把别人的段串进来。
     */
    private static List<BookGroup> normalizeGroups(List<BookGroup> groups) {
        List<BookGroup> out = new ArrayList<BookGroup>();
        for (int i = 0; i < groups.size(); i++) {
            BookGroup g = groups.get(i);
            if (g.author.length() > 0) {
                out.add(g);
            }
        }
        for (int i = 0; i < groups.size(); i++) {
            BookGroup g = groups.get(i);
            if (g.author.length() > 0) {
                continue;
            }
            BookGroup only = null;
            int authored = 0;
            for (int k = 0; k < out.size(); k++) {
                if (normalizeName(out.get(k).coreName)
                        .equals(normalizeName(g.coreName))) {
                    authored++;
                    only = out.get(k);
                }
            }
            if (authored == 1 && only != null) {
                List<BookGroup> wrap = new ArrayList<BookGroup>();
                BookGroup copy = new BookGroup();
                copy.coreName = only.coreName;
                copy.author = only.author;
                copy.items.addAll(g.items);
                wrap.add(copy);
                mergeGroupsInto(out, wrap);
            } else {
                out.add(g);
            }
        }
        return out;
    }

    /** 找列表页/搜索结果页的「下一页」链接，没有返回 null。 */
    public static NovelParser.Link findNextListingPage(String html, String baseUrl) {
        String host = hostOf(baseUrl);
        List<NovelParser.Link> links = NovelParser.extractLinks(html, baseUrl);
        for (int i = 0; i < links.size(); i++) {
            NovelParser.Link l = links.get(i);
            if (!hostOf(l.url).equalsIgnoreCase(host)) {
                continue;
            }
            if (normalizeUrl(l.url).equals(normalizeUrl(baseUrl))) {
                continue;
            }
            String t = l.text.replaceAll("\\s+", "");
            if (t.equals("下一页") || t.equals("下一页>") || t.equals("下一页»")
                    || t.equals("下一页›") || t.equalsIgnoreCase("next")
                    || t.equals("»") || t.equals("›")
                    || (t.contains("下一页") && t.length() <= 6)) {
                return l;
            }
        }
        return null;
    }

    /** 顺着分页收集同组段（上限 MAX_LISTING_PAGES 页），防漏段。 */
    private static void collectListingPages(List<BookGroup> groups, String firstHtml,
                                            String firstUrl, PageSource source,
                                            Listener listener, Result result) {
        Set<String> visited = new HashSet<String>();
        visited.add(normalizeUrl(firstUrl));
        String html = firstHtml;
        String url = firstUrl;
        for (int page = 2; page <= MAX_LISTING_PAGES; page++) {
            NovelParser.Link next = findNextListingPage(html, url);
            if (next == null || visited.contains(normalizeUrl(next.url))) {
                break;
            }
            if (listener != null && listener.isStopped()) {
                result.stopped = true;
                result.notes.add("扫描已停止，下面是已找到的部分。");
                break;
            }
            Fetcher.Result resp;
            try {
                resp = source.fetch(next.url);
            } catch (IOException e) {
                result.notes.add("列表第" + page + "页打开失败，可能漏段："
                        + e.getMessage());
                break;
            }
            result.pagesFetched++;
            visited.add(normalizeUrl(resp.finalUrl));
            List<BookGroup> more = groupListing(resp.html, resp.finalUrl);
            if (totalSegments(more) == 0) {
                break;
            }
            int before = totalSegments(groups);
            mergeGroupsInto(groups, more);
            if (totalSegments(groups) <= before) {
                break;
            }
            progress(listener, "已翻到列表第" + page + "页，累计找到 "
                    + totalSegments(groups) + " 段……");
            html = resp.html;
            url = resp.finalUrl;
            if (page == MAX_LISTING_PAGES) {
                result.notes.add("列表已翻满 " + MAX_LISTING_PAGES
                        + " 页上限，更后面的段可能没扫到，可用「加入扫描」补。");
            }
        }
    }

    /**
     * 决定用哪一组：一组直接用；一组明显占多数直接用并说明；
     * 多组拿不准时置 needsGroupChoice，等用户在界面里选（chooseGroup）。
     * knownCore 非空（加入扫描）时只在同名组里选。
     */
    private static void decideGroup(Result result, List<BookGroup> rawGroups,
                                    String knownCore) {
        List<BookGroup> groups = normalizeGroups(rawGroups);
        result.mode = "segments";
        List<BookGroup> candidates = groups;
        if (knownCore != null && knownCore.trim().length() >= 2) {
            List<BookGroup> matching = new ArrayList<BookGroup>();
            for (int i = 0; i < groups.size(); i++) {
                if (coreMatches(groups.get(i).coreName, knownCore)) {
                    matching.add(groups.get(i));
                }
            }
            if (!matching.isEmpty()) {
                candidates = matching;
            } else {
                result.notes.add("这一页没找到与《" + knownCore
                        + "》同名的章节段，下面列的是这一页的其他书，选之前看清书名。");
            }
        }
        if (candidates.size() == 1) {
            applyGroup(result, candidates.get(0));
            return;
        }
        // 按段数从多到少排，方便界面选择时最像的排前面
        Collections.sort(candidates, new Comparator<BookGroup>() {
            @Override
            public int compare(BookGroup a, BookGroup b) {
                return b.items.size() - a.items.size();
            }
        });
        int total = totalSegments(candidates);
        BookGroup largest = candidates.get(0);
        BookGroup second = candidates.get(1);
        if (knownCore == null && largest.items.size() >= 3
                && largest.items.size() * 10 >= total * 7
                && largest.items.size() >= second.items.size() * 3) {
            result.notes.add("这一页还有其他书的段，已按占多数的《"
                    + largest.coreName + "》列清单；不是这本就换个网址重扫。");
            applyGroup(result, largest);
            return;
        }
        result.groups.clear();
        result.groups.addAll(candidates);
        result.needsGroupChoice = true;
        result.coreName = largest.coreName;
        result.bookName = NovelParser.cleanFileName(largest.coreName);
        result.notes.add("这一页有 " + candidates.size()
                + " 本书的章节段，请先选要下载哪一本。");
    }

    private static void applyGroup(Result result, BookGroup group) {
        result.items.clear();
        result.items.addAll(group.items);
        if (result.pendingEntryItem != null) {
            String key = canonicalKey(result.pendingEntryItem.url);
            boolean present = false;
            for (int i = 0; i < result.items.size(); i++) {
                if (canonicalKey(result.items.get(i).url).equals(key)) {
                    present = true;
                    break;
                }
            }
            if (!present) {
                result.items.add(result.pendingEntryItem);
            }
            result.pendingEntryItem = null;
        }
        result.coreName = group.coreName;
        result.author = group.author;
        result.bookName = NovelParser.cleanFileName(group.coreName);
        if (result.bookName.length() == 0) {
            result.bookName = "小说";
        }
        result.groups.clear();
        result.needsGroupChoice = false;
        finish(result);
    }

    /** 用户在界面里选定哪本书后调用：列该组段清单并排序标重复算缺段。 */
    public static void chooseGroup(Result result, int groupIndex) {
        if (groupIndex < 0 || groupIndex >= result.groups.size()) {
            return;
        }
        applyGroup(result, result.groups.get(groupIndex));
    }

    // ------------------------------------------------------------ 站内搜索（入口B）

    private static String attrValue(String attrs, String name) {
        if (attrs == null) {
            return null;
        }
        Matcher m = Pattern.compile("(?is)\\b" + Pattern.quote(name)
                + "\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s>]+))").matcher(attrs);
        if (!m.find()) {
            return null;
        }
        String v = m.group(1) != null ? m.group(1)
                : (m.group(2) != null ? m.group(2) : m.group(3));
        return v == null ? null : NovelParser.unescape(v.trim());
    }

    private static String normalizeFormCharset(String cs) {
        if (cs == null) {
            return "UTF-8";
        }
        String c = cs.trim().toLowerCase();
        if (c.startsWith("gb") || c.equals("x-gbk")) {
            return "GBK";
        }
        if (c.startsWith("big5")) {
            return "Big5";
        }
        if (c.equals("utf8") || c.equals("utf-8")) {
            return "UTF-8";
        }
        return cs.trim();
    }

    /**
     * 在页面里找站内搜索表单：认 action/id/class 带 search、关键词输入框
     * 名字像 keyword/q/wd 等、提交按钮写「搜索」的表单；登录表单排除。
     * 隐藏字段与默认参数保留，提交时只替换关键词字段。
     */
    public static SearchForm findSearchForm(String html, String baseUrl,
                                            String pageCharset) {
        List<SearchForm> forms = findSearchForms(html, baseUrl, pageCharset);
        return forms.isEmpty() ? null : forms.get(0);
    }

    /**
     * 找站内搜索表单候选（得分从高到低，最多 3 个）：帖子页上常有多个
     * 表单（回复/站内搜索/全站搜索），只取最高分一个选错就搜不到，
     * 入口B 依次尝试这些候选。登录表单排除。
     */
    public static List<SearchForm> findSearchForms(String html, String baseUrl,
                                                   String pageCharset) {
        List<SearchForm> found = new ArrayList<SearchForm>();
        if (html == null) {
            return found;
        }
        Matcher formRe = Pattern.compile("(?is)<form\\b([^>]*)>(.*?)</form>")
                .matcher(html);
        while (formRe.find()) {
            String attrs = formRe.group(1);
            String inner = formRe.group(2);
            String method = attrValue(attrs, "method");
            method = method == null ? "get" : method.toLowerCase();
            if (!method.equals("get") && !method.equals("post")) {
                continue;
            }
            // 登录表单（有密码框）不是搜索
            if (Pattern.compile("(?is)type\\s*=\\s*[\"']?password").matcher(inner).find()) {
                continue;
            }
            SearchForm form = new SearchForm();
            form.method = method;
            String action = attrValue(attrs, "action");
            try {
                form.action = new URL(new URL(baseUrl),
                        action == null ? "" : action).toExternalForm();
            } catch (Exception e) {
                continue;
            }
            String acceptCharset = attrValue(attrs, "accept-charset");
            if (acceptCharset != null && acceptCharset.trim().length() > 0) {
                form.charset = normalizeFormCharset(
                        acceptCharset.trim().split("\\s+")[0]);
            } else if (pageCharset != null && pageCharset.length() > 0) {
                form.charset = normalizeFormCharset(pageCharset);
            } else {
                Matcher cm = Pattern.compile("(?i)charset\\s*=\\s*[\"']?([A-Za-z0-9_\\-]+)")
                        .matcher(html);
                form.charset = normalizeFormCharset(cm.find() ? cm.group(1) : "UTF-8");
            }
            int score = 0;
            String formHint = ((action == null ? "" : action) + " "
                    + nullToEmpty(attrValue(attrs, "id")) + " "
                    + nullToEmpty(attrValue(attrs, "name")) + " "
                    + nullToEmpty(attrValue(attrs, "class"))).toLowerCase();
            if (formHint.contains("search")) {
                score += 40;
            }
            String keywordField = null;
            int keywordScore = 0;
            Matcher inputRe = Pattern.compile("(?is)<input\\b([^>]*)>").matcher(inner);
            while (inputRe.find()) {
                String ia = inputRe.group(1);
                String type = attrValue(ia, "type");
                type = type == null ? "text" : type.toLowerCase();
                String name = attrValue(ia, "name");
                String value = attrValue(ia, "value");
                if (type.equals("submit") || type.equals("image")
                        || type.equals("button")) {
                    if (value != null && value.contains("搜索")) {
                        score += 30;
                    }
                    if (name != null && name.length() > 0
                            && !form.params.containsKey(name)) {
                        form.params.put(name, value == null ? "" : value);
                    }
                    continue;
                }
                if (name == null || name.length() == 0) {
                    continue;
                }
                if (type.equals("hidden")) {
                    form.params.put(name, value == null ? "" : value);
                } else if (type.equals("checkbox") || type.equals("radio")) {
                    if (Pattern.compile("(?is)\\bchecked\\b").matcher(ia).find()) {
                        form.params.put(name, value == null ? "on" : value);
                    }
                } else if (type.equals("text") || type.equals("search")
                        || type.equals("")) {
                    String hint = (name + " " + nullToEmpty(attrValue(ia, "id"))
                            + " " + nullToEmpty(attrValue(ia, "placeholder"))
                            + " " + nullToEmpty(attrValue(ia, "class")))
                            .toLowerCase();
                    int ks = keywordFieldScore(name.toLowerCase(), hint);
                    if (ks > keywordScore) {
                        keywordScore = ks;
                        keywordField = name;
                    }
                    if (value != null && value.length() > 0) {
                        form.params.put(name, value);
                    }
                }
            }
            Matcher selectRe = Pattern.compile("(?is)<select\\b([^>]*)>(.*?)</select>")
                    .matcher(inner);
            while (selectRe.find()) {
                String name = attrValue(selectRe.group(1), "name");
                if (name == null || name.length() == 0) {
                    continue;
                }
                Matcher optRe = Pattern.compile("(?is)<option\\b([^>]*)>")
                        .matcher(selectRe.group(2));
                String firstVal = null;
                String selectedVal = null;
                while (optRe.find()) {
                    String v = attrValue(optRe.group(1), "value");
                    if (firstVal == null) {
                        firstVal = v;
                    }
                    if (Pattern.compile("(?is)\\bselected\\b")
                            .matcher(optRe.group(1)).find()) {
                        selectedVal = v;
                    }
                }
                String v = selectedVal != null ? selectedVal : firstVal;
                if (v != null) {
                    form.params.put(name, v);
                }
            }
            if (keywordField == null) {
                continue;
            }
            score += keywordScore;
            // 至少要有点搜索的样子，避免把随便一个表单当搜索提交
            if (score < 25) {
                continue;
            }
            form.keywordField = keywordField;
            form.params.remove(keywordField);
            form.score = score;
            found.add(form);
        }
        Collections.sort(found, new Comparator<SearchForm>() {
            @Override
            public int compare(SearchForm a, SearchForm b) {
                return b.score - a.score;
            }
        });
        // 同 action+method+关键词字段的重复表单只留一个，最多 3 个候选
        List<SearchForm> out = new ArrayList<SearchForm>();
        Set<String> seen = new HashSet<String>();
        for (int i = 0; i < found.size() && out.size() < 3; i++) {
            SearchForm f = found.get(i);
            String key = f.method + " " + f.action + " " + f.keywordField;
            if (seen.add(key)) {
                out.add(f);
            }
        }
        return out;
    }

    private static String nullToEmpty(String s) {
        return s == null ? "" : s;
    }

    private static int keywordFieldScore(String name, String hint) {
        if (name.contains("keyword") || name.contains("search")
                || name.contains("query")) {
            return 50;
        }
        if (name.equals("kw") || name.equals("wd") || name.equals("q")
                || name.equals("s") || name.equals("key") || name.equals("word")
                || name.equals("title") || name.equals("bookname")) {
            return 45;
        }
        if (hint.contains("搜索") || hint.contains("书名") || hint.contains("关键词")) {
            return 40;
        }
        if (name.contains("name") || name.contains("text")) {
            return 20;
        }
        return 5;
    }

    /** 书名按冒号拆主书名/副标题（「主书名：副标题」）。 */
    private static List<String> coreParts(String core) {
        List<String> parts = new ArrayList<String>();
        if (core == null) {
            return parts;
        }
        String[] split = core.split("[：:]");
        for (int i = 0; i < split.length; i++) {
            String p = split[i].trim();
            if (p.length() > 0) {
                parts.add(p);
            }
        }
        return parts;
    }

    /**
     * 站内搜索关键词变体（依次尝试、去重、最多 5 个）：完整核心名、
     * 冒号前主书名、冒号后副标题、去掉标点空格的核心名、作者+主书名。
     * 站内搜索常对长关键词/标点敏感，只搜全名容易只搜到入口段本身。
     */
    public static List<String> searchKeywords(SegmentInfo entryInfo) {
        List<String> out = new ArrayList<String>();
        if (entryInfo == null) {
            return out;
        }
        List<String> parts = coreParts(entryInfo.core);
        String main = parts.isEmpty() ? entryInfo.core : parts.get(0);
        addKeyword(out, entryInfo.core);
        addKeyword(out, main);
        if (parts.size() > 1) {
            addKeyword(out, parts.get(1));
        }
        StringBuilder stripped = new StringBuilder();
        for (int i = 0; i < entryInfo.core.length(); i++) {
            char c = entryInfo.core.charAt(i);
            if (Character.isLetterOrDigit(c)) {
                stripped.append(c);
            }
        }
        addKeyword(out, stripped.toString());
        if (entryInfo.author != null && entryInfo.author.trim().length() >= 2) {
            addKeyword(out, entryInfo.author.trim() + " " + main);
        }
        return out;
    }

    private static void addKeyword(List<String> out, String keyword) {
        if (keyword == null) {
            return;
        }
        String k = keyword.trim();
        if (k.length() < 2 || out.size() >= 5) {
            return;
        }
        for (int i = 0; i < out.size(); i++) {
            if (out.get(i).equals(k)) {
                return;
            }
        }
        out.add(k);
    }

    /** 编码重试顺序：先表单/页面编码，再换一种（GBK↔UTF-8，Big5→UTF-8）。 */
    private static List<String> charsetVariants(String formCharset) {
        List<String> out = new ArrayList<String>();
        String primary = normalizeFormCharset(
                formCharset == null ? "UTF-8" : formCharset);
        out.add(primary);
        out.add(primary.equalsIgnoreCase("UTF-8") ? "GBK" : "UTF-8");
        return out;
    }

    /**
     * 搜索结果组是否与入口同书（放宽匹配）：归一化标题包含完整核心名、
     * 主书名或副标题任一，且组里是带章节范围的段链接（groupListing
     * 已保证），就进候选组，不因标点/副标题差异被严格相等挡掉。
     * 入口A 的分组不走这里，不受影响。
     */
    private static boolean segmentCoreMatches(String groupCore,
                                              SegmentInfo entryInfo) {
        String ng = normalizeName(groupCore);
        if (ng.length() < 2) {
            return false;
        }
        if (coreMatches(groupCore, entryInfo.core)) {
            return true;
        }
        List<String> parts = coreParts(entryInfo.core);
        for (int i = 0; i < parts.size(); i++) {
            String np = normalizeName(parts.get(i));
            if (np.length() >= 2 && (ng.contains(np) || np.contains(ng))) {
                return true;
            }
        }
        return false;
    }

    /**
     * 把多次搜索尝试找到的候选组并入累计组：核心名互含且作者不冲突
     * （相等或一方没解析到作者）才合并，段按帖子（tid 归一）去重。
     * 同名不同作者保持分开，不串书。
     */
    private static void mergeCandidateGroups(List<BookGroup> into,
                                             List<BookGroup> more) {
        int maxDiscovery = -1;
        for (int i = 0; i < into.size(); i++) {
            for (int k = 0; k < into.get(i).items.size(); k++) {
                maxDiscovery = Math.max(maxDiscovery,
                        into.get(i).items.get(k).discovery);
            }
        }
        for (int i = 0; i < more.size(); i++) {
            BookGroup src = more.get(i);
            BookGroup dst = null;
            for (int g = 0; g < into.size(); g++) {
                BookGroup cand = into.get(g);
                boolean authorOk = cand.author.length() == 0
                        || src.author.length() == 0
                        || normalizeName(cand.author)
                                .equals(normalizeName(src.author));
                if (authorOk && coreMatches(cand.coreName, src.coreName)) {
                    dst = cand;
                    break;
                }
            }
            if (dst == null) {
                dst = new BookGroup();
                dst.coreName = src.coreName;
                dst.author = src.author;
                into.add(dst);
            }
            if (dst.author.length() == 0 && src.author.length() > 0) {
                dst.author = src.author;
            }
            if (src.coreName.length() > dst.coreName.length()
                    && normalizeName(src.coreName)
                            .contains(normalizeName(dst.coreName))) {
                dst.coreName = src.coreName;
            }
            Set<String> keys = new HashSet<String>();
            for (int k = 0; k < dst.items.size(); k++) {
                keys.add(canonicalKey(dst.items.get(k).url));
            }
            for (int k = 0; k < src.items.size(); k++) {
                Item item = src.items.get(k);
                if (keys.add(canonicalKey(item.url))) {
                    item.discovery = ++maxDiscovery;
                    dst.items.add(item);
                }
            }
        }
    }

    /** 组里入口段之外的段数（入口帖本身不算找到其他段）。 */
    private static int otherSegmentCount(BookGroup group, String entryKey) {
        int n = 0;
        for (int i = 0; i < group.items.size(); i++) {
            if (!canonicalKey(group.items.get(i).url).equals(entryKey)) {
                n++;
            }
        }
        return n;
    }

    private static boolean groupContainsEntry(BookGroup group, String entryKey) {
        for (int i = 0; i < group.items.size(); i++) {
            if (canonicalKey(group.items.get(i).url).equals(entryKey)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 从累计候选组里定组：必须含入口之外的段才算找到。唯一候选组直接用
     * （作者对不上也不过滤没）；多组时优先含入口帖的、其次同作者的；
     * 还分不清置 needsChoice[0]=true 让用户选，不擅自混书。
     */
    private static BookGroup decideSearchGroup(List<BookGroup> groups,
                                               SegmentInfo entryInfo,
                                               String entryKey,
                                               boolean[] needsChoice) {
        needsChoice[0] = false;
        List<BookGroup> viable = new ArrayList<BookGroup>();
        for (int i = 0; i < groups.size(); i++) {
            if (otherSegmentCount(groups.get(i), entryKey) > 0) {
                viable.add(groups.get(i));
            }
        }
        if (viable.isEmpty()) {
            return null;
        }
        if (viable.size() == 1) {
            return viable.get(0);
        }
        List<BookGroup> withEntry = new ArrayList<BookGroup>();
        for (int i = 0; i < viable.size(); i++) {
            if (groupContainsEntry(viable.get(i), entryKey)) {
                withEntry.add(viable.get(i));
            }
        }
        if (withEntry.size() == 1) {
            return withEntry.get(0);
        }
        List<BookGroup> pool = withEntry.isEmpty() ? viable : withEntry;
        if (entryInfo.author.length() > 0) {
            List<BookGroup> sameAuthor = new ArrayList<BookGroup>();
            for (int i = 0; i < pool.size(); i++) {
                if (normalizeName(pool.get(i).author)
                        .equals(normalizeName(entryInfo.author))) {
                    sameAuthor.add(pool.get(i));
                }
            }
            if (sameAuthor.size() == 1) {
                return sameAuthor.get(0);
            }
            if (!sameAuthor.isEmpty()) {
                pool = sameAuthor;
            }
        }
        if (pool.size() == 1) {
            return pool.get(0);
        }
        needsChoice[0] = true;
        return null;
    }

    private static String actionPath(String action) {
        try {
            URL u = new URL(action);
            String p = u.getPath();
            return p == null || p.length() == 0 ? "/" : p;
        } catch (Exception e) {
            return action == null ? "" : action;
        }
    }

    private static String shortTitle(String html) {
        String t = NovelParser.rawTitle(html).trim();
        if (t.length() == 0) {
            t = "（无标题）";
        }
        return t.length() > 40 ? t.substring(0, 40) + "…" : t;
    }

    // ------------------------------------------------------------ cool18 站内搜索（入口B，v1.4）

    public static boolean isCool18Host(String url) {
        String host = hostOf(url).toLowerCase();
        return host.equals("cool18.com") || host.endsWith(".cool18.com");
    }

    private static String originOf(String url) {
        try {
            URL u = new URL(url);
            StringBuilder sb = new StringBuilder();
            sb.append(u.getProtocol()).append("://").append(u.getHost());
            if (u.getPort() > 0) {
                sb.append(":").append(u.getPort());
            }
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }

    private static String urlEncodeUtf8(String s) {
        try {
            return java.net.URLEncoder.encode(s, "UTF-8");
        } catch (Exception e) {
            return s;
        }
    }

    /**
     * cool18 真实搜索接口（据公开阅读增强 userscript 源码核到的格式）：
     * 全成人区搜索 GET /search.php?keyword=&lt;UTF-8&gt;&amp;sa=&lt;UTF-8「全成人区搜索」&gt;
     * 旧 bbs4 搜索 GET /bbs4/index.php?action=search&amp;bbsdr=bbs4
     * &amp;act=threadsearch&amp;app=forum&amp;keywords=&lt;UTF-8&gt;&amp;submit=&lt;UTF-8「查询」&gt;
     * 分页都加 &amp;p=页码（第 1 页不加）。
     */
    public static String cool18SearchUrl(String baseUrl, String keyword,
                                         int page, boolean legacy) {
        String origin = originOf(baseUrl);
        StringBuilder sb = new StringBuilder(origin);
        if (legacy) {
            sb.append("/bbs4/index.php?action=search&bbsdr=bbs4")
                    .append("&act=threadsearch&app=forum&keywords=")
                    .append(urlEncodeUtf8(keyword))
                    .append("&submit=").append(urlEncodeUtf8("查询"));
        } else {
            sb.append("/search.php?keyword=").append(urlEncodeUtf8(keyword))
                    .append("&sa=").append(urlEncodeUtf8("全成人区搜索"));
        }
        if (page > 1) {
            sb.append("&p=").append(page);
        }
        return sb.toString();
    }

    /** cool18 搜索关键词：完整书名（去空白）、主书名、副标题，依次尝试。 */
    public static List<String> cool18Keywords(SegmentInfo entryInfo) {
        List<String> out = new ArrayList<String>();
        if (entryInfo == null) {
            return out;
        }
        String core = entryInfo.core == null ? "" : entryInfo.core;
        // 防御性剥离：万一核心名还粘着【】/作者/[AI辅助] 尾巴
        core = AUTHOR_RE.matcher(core).replaceAll(" ");
        core = core.replaceAll("\\[[^\\]]{1,20}\\]\\s*$", "").trim();
        core = extractCoreName(core);
        List<String> parts = coreParts(core);
        addKeyword(out, core.replaceAll("\\s+", ""));
        if (!parts.isEmpty()) {
            addKeyword(out, parts.get(0).replaceAll("\\s+", ""));
        }
        if (parts.size() > 1) {
            addKeyword(out, parts.get(1).replaceAll("\\s+", ""));
        }
        return out;
    }

    private static final int MAX_COOL18_SEARCH_PAGES = 6;

    /**
     * 入口B（cool18）：直接走该站真实搜索接口找同名其他段，完全绕开
     * 表单发现（真机日志：帖子页上通用表单发现一个搜索框都认不出）。
     * 先 /search.php、后旧 bbs4 接口兜底；关键词 UTF-8 编码；分页
     * 直到结果不再增加或上限。每次尝试写诊断日志。找到入口之外的
     * 同名段（或需选组）返回 true；始终没找到返回 false，清单只剩
     * 入口段一项并明确提示不是全本。
     */
    private static boolean tryCool18Search(Result result, Fetcher.Result first,
                                           SegmentInfo entryInfo,
                                           PageSource source,
                                           Listener listener) {
        if (entryInfo.author.length() == 0) {
            entryInfo.author = parseAuthor(NovelParser.rawTitle(first.html));
        }
        Item entryItem = makeSegmentItem(entryInfo, first.finalUrl, -1);
        String entryContent = NovelParser.extractContent(first.html);
        if (entryContent.trim().length() >= 20) {
            entryItem.cachedContent = entryContent;
        }
        String entryKey = canonicalKey(first.finalUrl);
        List<String> keywords = cool18Keywords(entryInfo);
        List<BookGroup> accumulated = new ArrayList<BookGroup>();
        int attempts = 0;
        String lastError = "";
        boolean[] needsChoice = new boolean[1];
        BookGroup chosen = null;
        boolean done = false;

        for (int legacy = 0; legacy <= 1 && !done; legacy++) {
            for (int ki = 0; ki < keywords.size() && !done; ki++) {
                String keyword = keywords.get(ki);
                int prevMatchingOthers = -1;
                for (int page = 1; page <= MAX_COOL18_SEARCH_PAGES; page++) {
                    if (listener != null && listener.isStopped()) {
                        result.stopped = true;
                        result.notes.add("站内搜索已停止（共尝试 " + attempts
                                + " 次），下面是已找到的部分，可能不全。");
                        return false;
                    }
                    String url = cool18SearchUrl(first.finalUrl, keyword,
                            page, legacy == 1);
                    attempts++;
                    progress(listener, "正在用 cool18 站内搜索找同名章节段（第 "
                            + attempts + " 次尝试）：搜「" + keyword + "」……");
                    String diag = "cool18站内搜索尝试" + attempts + "：接口 "
                            + (legacy == 1 ? "/bbs4/index.php（旧搜索）"
                                    : "/search.php（全成人区搜索）")
                            + "，关键词「" + keyword + "」（UTF-8 编码），第 "
                            + page + " 页";
                    Fetcher.Result resp;
                    try {
                        resp = source.fetch(url);
                    } catch (IOException e) {
                        lastError = e.getMessage() == null ? "" : e.getMessage();
                        result.notes.add(diag + "，请求失败：" + lastError
                                + "；继续换关键词/接口重试。");
                        break;
                    }
                    result.pagesFetched++;
                    List<BookGroup> groups =
                            parseCool18SearchResults(resp.html, resp.finalUrl);
                    mergeGroupsInto(groups,
                            groupListing(resp.html, resp.finalUrl));
                    int segLinks = totalSegments(groups);
                    groups = normalizeGroups(groups);
                    List<BookGroup> matching = new ArrayList<BookGroup>();
                    int matchingSegs = 0;
                    int matchingOthers = 0;
                    for (int i = 0; i < groups.size(); i++) {
                        if (segmentCoreMatches(groups.get(i).coreName,
                                entryInfo)) {
                            matching.add(groups.get(i));
                            matchingSegs += groups.get(i).items.size();
                            matchingOthers += otherSegmentCount(
                                    groups.get(i), entryKey);
                        }
                    }
                    int beforeOthers = 0;
                    for (int i = 0; i < accumulated.size(); i++) {
                        beforeOthers += otherSegmentCount(
                                accumulated.get(i), entryKey);
                    }
                    mergeCandidateGroups(accumulated, matching);
                    chosen = decideSearchGroup(accumulated, entryInfo,
                            entryKey, needsChoice);
                    int chosenOthers = chosen == null ? 0
                            : otherSegmentCount(chosen, entryKey);
                    int totalOthers = 0;
                    for (int i = 0; i < accumulated.size(); i++) {
                        totalOthers += otherSegmentCount(
                                accumulated.get(i), entryKey);
                    }
                    // 还有下一页迹象（结果很多/有下一页链接）时先翻完
                    // 这一关键词的分页再判定，免得漏掉后面页的段
                    boolean mayHaveMore = segLinks >= 50
                            || resp.html.contains("下一页")
                            || resp.html.contains("p=" + (page + 1));
                    String reason;
                    if (chosen != null && chosenOthers >= 2 && !mayHaveMore) {
                        reason = "已找到入口之外的同名段，判定成功。";
                        done = true;
                    } else if (needsChoice[0] && totalOthers >= 2
                            && !mayHaveMore) {
                        reason = "找到同名多组需选书，停止重试。";
                        done = true;
                    } else if (chosen != null && chosenOthers >= 2) {
                        reason = "已找到入口之外的同名段，继续翻页补全。";
                    } else if (segLinks == 0) {
                        reason = "这一页没识别到段链接，换关键词/接口重试。";
                    } else if (matching.isEmpty()) {
                        reason = "没有同名组，换关键词/接口重试。";
                    } else if (matchingOthers == 0) {
                        reason = "同名组只有入口段本身，不算找到，继续重试。";
                    } else {
                        reason = "已找到入口外同名段，继续翻页/重试补全。";
                    }
                    result.notes.add(diag + "，响应页标题「"
                            + shortTitle(resp.html) + "」，识别段链接 "
                            + segLinks + " 个，同名候选 " + matching.size()
                            + " 组共 " + matchingSegs + " 段（入口外 "
                            + matchingOthers + " 段）；" + reason);
                    if (done) {
                        break;
                    }
                    // 分页：这一页没带来新的同名段就不再翻
                    if (page == 1) {
                        prevMatchingOthers = totalOthers;
                        if (matchingOthers == 0) {
                            break;
                        }
                    } else {
                        if (totalOthers <= prevMatchingOthers
                                || totalOthers <= beforeOthers) {
                            break;
                        }
                        prevMatchingOthers = totalOthers;
                    }
                }
                if (!done) {
                    BookGroup c = decideSearchGroup(accumulated, entryInfo,
                            entryKey, needsChoice);
                    int others = 0;
                    for (int i = 0; i < accumulated.size(); i++) {
                        others += otherSegmentCount(accumulated.get(i),
                                entryKey);
                    }
                    if ((c != null
                            && otherSegmentCount(c, entryKey) >= 2)
                            || (needsChoice[0] && others >= 2)) {
                        done = true;
                    }
                }
            }
        }

        chosen = decideSearchGroup(accumulated, entryInfo, entryKey,
                needsChoice);
        if (chosen != null) {
            result.mode = "segments";
            result.pendingEntryItem = entryItem;
            if (chosen.author.length() == 0
                    && entryInfo.author.length() > 0) {
                chosen.author = entryInfo.author;
            }
            chosen.coreName = entryInfo.core;
            applyGroup(result, chosen);
            result.notes.add("cool18站内搜索共尝试 " + attempts
                    + " 次，找到同名共 " + result.items.size()
                    + " 段，已按章节顺序排好（每段一项，不拆章）。");
            return true;
        }
        if (needsChoice[0]) {
            List<BookGroup> viable = new ArrayList<BookGroup>();
            for (int i = 0; i < accumulated.size(); i++) {
                if (otherSegmentCount(accumulated.get(i), entryKey) > 0) {
                    viable.add(accumulated.get(i));
                }
            }
            Collections.sort(viable, new Comparator<BookGroup>() {
                @Override
                public int compare(BookGroup a, BookGroup b) {
                    return b.items.size() - a.items.size();
                }
            });
            result.mode = "segments";
            result.pendingEntryItem = entryItem;
            result.groups.clear();
            result.groups.addAll(viable);
            result.needsGroupChoice = true;
            result.coreName = entryInfo.core;
            result.bookName = NovelParser.cleanFileName(entryInfo.core);
            result.notes.add("cool18站内搜索共尝试 " + attempts
                    + " 次，找到同名书 " + viable.size()
                    + " 本（作者不同），请先选要下载哪一本。");
            return true;
        }
        result.notes.add("cool18站内搜索没找到其他段：共尝试 " + attempts
                + " 次（/search.php 与旧 bbs4 接口、完整书名/主书名/副标题"
                + "关键词都试过"
                + (lastError.length() > 0 ? "，最后一次错误：" + lastError : "")
                + "），清单里只有粘贴的这一段，不是全本。"
                + "请改粘贴搜索结果页网址（在站内搜书名后那一页的网址），"
                + "或用「加入扫描」手动补其他段。");
        return false;
    }

    /**
     * 入口B：单段帖子 → 用站内搜索找同名其他段（v1.3 系统重试）。
     * 候选表单（≤3）× 关键词变体（≤5）× 编码（页面编码/换一种）依次
     * 尝试，多次找到的段合并去重；匹配组只有入口段本身不算成功，
     * 继续重试。每次尝试写诊断日志。最终找到入口之外的同名段（或需
     * 选组）返回 true；始终没找到返回 false 并明确提示改粘贴搜索
     * 结果页网址，调用方回退旧逻辑但不装作全本。
     */
    private static boolean trySiteSearch(Result result, Fetcher.Result first,
                                         SegmentInfo entryInfo, PageSource source,
                                         Listener listener) {
        if (isCool18Host(first.finalUrl)) {
            return tryCool18Search(result, first, entryInfo, source, listener);
        }
        List<SearchForm> forms =
                findSearchForms(first.html, first.finalUrl, first.charset);
        if (forms.isEmpty() || !(source instanceof FormPageSource)) {
            result.notes.add("这一段的页面里没找到站内搜索框，没法自动找同名其他段，"
                    + "清单里只有粘贴的这一段，不是全本。"
                    + "可以改粘贴站内搜索结果页的网址（搜书名后那一页），"
                    + "或用「加入扫描」手动补其他段。");
            return false;
        }
        if (entryInfo.author.length() == 0) {
            entryInfo.author = parseAuthor(NovelParser.rawTitle(first.html));
        }
        Item entryItem = makeSegmentItem(entryInfo, first.finalUrl, -1);
        String entryContent = NovelParser.extractContent(first.html);
        if (entryContent.trim().length() >= 20) {
            entryItem.cachedContent = entryContent;
        }
        String entryKey = canonicalKey(first.finalUrl);
        List<String> keywords = searchKeywords(entryInfo);
        List<BookGroup> accumulated = new ArrayList<BookGroup>();
        int attempts = 0;
        String lastError = "";
        boolean[] needsChoice = new boolean[1];
        BookGroup chosen = null;

        outer:
        for (int fi = 0; fi < forms.size(); fi++) {
            SearchForm form = forms.get(fi);
            List<String> charsets = charsetVariants(form.charset);
            for (int ki = 0; ki < keywords.size(); ki++) {
                String keyword = keywords.get(ki);
                for (int ci = 0; ci < charsets.size(); ci++) {
                    if (listener != null && listener.isStopped()) {
                        result.stopped = true;
                        result.notes.add("站内搜索已停止（共尝试 " + attempts
                                + " 次），下面是已找到的部分，可能不全。");
                        return false;
                    }
                    String charset = charsets.get(ci);
                    attempts++;
                    Map<String, String> params =
                            new LinkedHashMap<String, String>(form.params);
                    params.put(form.keywordField, keyword);
                    progress(listener, "正在用站内搜索找同名章节段（第 "
                            + attempts + " 次尝试）：搜「" + keyword + "」……");
                    String diag = "站内搜索尝试" + attempts + "：关键词「"
                            + keyword + "」，表单 " + form.method.toUpperCase()
                            + " " + actionPath(form.action) + "（字段 "
                            + form.keywordField + "，编码 " + charset + "）";
                    Fetcher.Result resp;
                    try {
                        resp = ((FormPageSource) source).fetchForm(
                                form.action, form.method, params, charset);
                    } catch (IOException e) {
                        lastError = e.getMessage() == null ? "" : e.getMessage();
                        result.notes.add(diag + "，提交失败：" + lastError
                                + "；继续换关键词/表单重试。");
                        continue;
                    }
                    result.pagesFetched++;
                    List<BookGroup> groups =
                            groupListing(resp.html, resp.finalUrl);
                    int segLinks = totalSegments(groups);
                    if (segLinks > 0) {
                        collectListingPages(groups, resp.html, resp.finalUrl,
                                source, listener, result);
                        segLinks = totalSegments(groups);
                    }
                    groups = normalizeGroups(groups);
                    List<BookGroup> matching = new ArrayList<BookGroup>();
                    int matchingSegs = 0;
                    int matchingOthers = 0;
                    for (int i = 0; i < groups.size(); i++) {
                        if (segmentCoreMatches(groups.get(i).coreName,
                                entryInfo)) {
                            matching.add(groups.get(i));
                            matchingSegs += groups.get(i).items.size();
                            matchingOthers += otherSegmentCount(
                                    groups.get(i), entryKey);
                        }
                    }
                    mergeCandidateGroups(accumulated, matching);
                    chosen = decideSearchGroup(accumulated, entryInfo,
                            entryKey, needsChoice);
                    int chosenOthers = chosen == null ? 0
                            : otherSegmentCount(chosen, entryKey);
                    String reason;
                    boolean done = false;
                    if (chosen != null && chosenOthers >= 2) {
                        reason = "已找到入口之外的同名段，判定成功。";
                        done = true;
                    } else if (needsChoice[0]) {
                        int viableOthers = 0;
                        for (int i = 0; i < accumulated.size(); i++) {
                            viableOthers += otherSegmentCount(
                                    accumulated.get(i), entryKey);
                        }
                        if (viableOthers >= 2) {
                            reason = "找到同名多组需选书，停止重试。";
                            done = true;
                        } else {
                            reason = "同名多组但段还太少，继续重试补全。";
                        }
                    } else if (chosen != null) {
                        reason = "已找到入口外 1 段，继续重试补全其他段。";
                    } else if (!matching.isEmpty() && matchingOthers == 0) {
                        reason = "同名组只有入口段本身，不算找到，继续重试。";
                    } else if (matching.isEmpty()) {
                        reason = "没有同名组，继续重试。";
                    } else {
                        reason = "继续重试。";
                    }
                    result.notes.add(diag + "，响应页标题「"
                            + shortTitle(resp.html) + "」，识别段链接 "
                            + segLinks + " 个，同名候选 " + matching.size()
                            + " 组共 " + matchingSegs + " 段（入口外 "
                            + matchingOthers + " 段）；" + reason);
                    if (done) {
                        break outer;
                    }
                }
            }
        }

        chosen = decideSearchGroup(accumulated, entryInfo, entryKey,
                needsChoice);
        if (chosen != null) {
            result.mode = "segments";
            result.pendingEntryItem = entryItem;
            if (chosen.author.length() == 0
                    && entryInfo.author.length() > 0) {
                chosen.author = entryInfo.author;
            }
            // 书名以入口帖标题为准，结果页标题变体不要把书名改掉
            chosen.coreName = entryInfo.core;
            applyGroup(result, chosen);
            result.notes.add("站内搜索共尝试 " + attempts + " 次，找到同名共 "
                    + result.items.size() + " 段，已按章节顺序排好。");
            return true;
        }
        if (needsChoice[0]) {
            List<BookGroup> viable = new ArrayList<BookGroup>();
            for (int i = 0; i < accumulated.size(); i++) {
                if (otherSegmentCount(accumulated.get(i), entryKey) > 0) {
                    viable.add(accumulated.get(i));
                }
            }
            Collections.sort(viable, new Comparator<BookGroup>() {
                @Override
                public int compare(BookGroup a, BookGroup b) {
                    return b.items.size() - a.items.size();
                }
            });
            result.mode = "segments";
            result.pendingEntryItem = entryItem;
            result.groups.clear();
            result.groups.addAll(viable);
            result.needsGroupChoice = true;
            result.coreName = entryInfo.core;
            result.bookName = NovelParser.cleanFileName(entryInfo.core);
            result.notes.add("站内搜索共尝试 " + attempts + " 次，找到同名书 "
                    + viable.size() + " 本（作者不同），请先选要下载哪一本。");
            return true;
        }
        result.notes.add("站内搜索没找到其他段：共尝试 " + attempts
                + " 次（换过关键词、表单和编码"
                + (lastError.length() > 0 ? "，最后一次错误：" + lastError : "")
                + "），清单里只有粘贴的这一段，不是全本。"
                + "请改粘贴搜索结果页网址（在站内搜书名后那一页的网址），"
                + "或用「加入扫描」手动补其他段。"
                + "下面只按这一页能找到的列清单，可能不全。");
        return false;
    }

    /**
     * 下载一段时把段正文排版成合并文本（v1.4：整段写入，不拆章）：
     * 段标题行 + 整段正文，段内原有章节标题作为正文文字保留，
     * 段落排版（一段一行、段间空行）保持正文提取时的样子。
     */
    public static String renderSegmentText(Item item, String rawContent) {
        if (rawContent == null) {
            return "";
        }
        String raw = rawContent.trim();
        // 正文开头若就是段标题本身，不重复写一遍
        raw = stripLeadingTitle(raw, item.title);
        if (raw.length() == 0) {
            return item.title;
        }
        return item.title + "\n\n" + raw;
    }

}
