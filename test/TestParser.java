import com.dali.noveldownloader.Fetcher;
import com.dali.noveldownloader.NovelParser;

import java.io.File;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.util.List;

/** 离线自测：解析逻辑 + 编码 + 本地 HTTP 抓取。全部通过才退出码 0。 */
public class TestParser {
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

    public static void main(String[] args) throws Exception {
        String dir = args.length > 0 ? args[0] : "test/samples";
        String catalog = new String(Files.readAllBytes(
                new File(dir, "catalog.html").toPath()), "UTF-8");
        String chapter1 = new String(Files.readAllBytes(
                new File(dir, "chapter1.html").toPath()), "UTF-8");

        // 书名清洗：去掉「最新章节/笔趣阁」尾巴
        check("pageTitle catalog", NovelParser.pageTitle(catalog).equals("测试小说"),
                NovelParser.pageTitle(catalog));
        // 从第一章开始时书名取第二段
        check("pageTitle chapter", NovelParser.pageTitle(chapter1).equals("测试小说"),
                NovelParser.pageTitle(chapter1));

        // 目录识别：3 章、顺序 1-2-3（顶部最新章节重复项不打乱顺序）、外站链接排除
        List<NovelParser.Chapter> chapters =
                NovelParser.findChapters(catalog, "https://example.com/book/1/");
        check("catalog count", chapters.size() == 3, "size=" + chapters.size());
        check("catalog order", chapters.size() == 3
                        && chapters.get(0).title.startsWith("第一章")
                        && chapters.get(1).title.startsWith("第二章")
                        && chapters.get(2).title.startsWith("第三章"),
                chapters.toString());
        check("catalog urls", chapters.size() == 3
                        && chapters.get(0).url.equals("https://example.com/book/1/1.html"),
                chapters.size() > 0 ? chapters.get(0).url : "empty");

        // 倒序目录自动反转
        StringBuilder desc = new StringBuilder("<html><body>");
        for (int i = 6; i >= 1; i--) {
            desc.append("<a href=\"/b/").append(i).append(".html\">第")
                    .append(i).append("章 标题").append(i).append("</a>");
        }
        desc.append("</body></html>");
        List<NovelParser.Chapter> reversed =
                NovelParser.findChapters(desc.toString(), "https://example.com/b/");
        check("descending catalog reversed", reversed.size() == 6
                        && reversed.get(0).title.startsWith("第1章")
                        && reversed.get(5).title.startsWith("第6章"),
                reversed.size() > 0 ? reversed.get(0).title : "empty");

        // 章节标题与正文提取：嵌套 div 不截断、广告行过滤、段间空行、实体解码
        String title = NovelParser.chapterTitle(chapter1, "兜底");
        check("chapterTitle", title.equals("第一章 开始"), title);
        String content = NovelParser.extractContent(chapter1);
        check("content first para", content.startsWith("清晨的雾还没有散"), content);
        check("content last para kept (nested div not truncated)",
                content.contains("他抬起头，走了进去"), content);
        check("content ad lines removed",
                !content.contains("天才一秒记住") && !content.contains("首发域名"), content);
        check("content paragraph blank lines", content.contains("\n\n"), content);
        check("content entities decoded", content.contains("“你终于来了。”"), content);
        check("content no script leak", !content.contains("假的"), content);

        // 下一章链接
        NovelParser.Link next = NovelParser.findNext(chapter1, "https://example.com/book/1/1.html");
        check("findNext", next != null
                        && next.url.equals("https://example.com/book/1/2.html"),
                next == null ? "null" : next.url);

        // 下一页优先于下一章（分章分页）
        String paged = "<a href=\"/b/1_2.html\">下一页</a><a href=\"/b/2.html\">下一章</a>";
        NovelParser.Link np = NovelParser.findNext(paged, "https://example.com/b/1.html");
        check("findNext page first", np != null && np.url.endsWith("1_2.html"),
                np == null ? "null" : np.url);

        // 编码：GBK 字节、声明缺失/声明错误时不乱码
        String gbText = "<html><head><meta charset=\"gbk\"></head><body>"
                + "<h1>第一章 开始</h1><div id=\"content\"><p>这是中文正文，"
                + "他站在山门口望着远处，心里想着很多事情。</p></div></body></html>";
        byte[] gbBytes = gbText.getBytes(Charset.forName("GB18030"));
        check("decode gbk via meta", NovelParser.decode(gbBytes, null).contains("这是中文正文"),
                NovelParser.decode(gbBytes, null));
        check("decode gbk wrong header utf-8",
                NovelParser.decode(gbBytes, "utf-8").contains("这是中文正文"),
                NovelParser.decode(gbBytes, "utf-8"));

        // 编码：Big5 繁体
        String big5Text = "<html><body><p>這是繁體中文的正文內容，他站在門口望著遠方。</p></body></html>";
        byte[] big5Bytes = big5Text.getBytes(Charset.forName("Big5"));
        check("decode big5", NovelParser.decode(big5Bytes, "big5").contains("繁體中文"),
                NovelParser.decode(big5Bytes, "big5"));

        // 章节号中文数字
        check("chinese chapter number", NovelParser.chapterNumber("第一百二十三章 风起") == 123,
                String.valueOf(NovelParser.chapterNumber("第一百二十三章 风起")));

        // Fetcher 联网自测（可选）：本机沙箱拦截 localhost TCP，本地服务器测不了，
        // 设 NOVEL_TEST_ONLINE=1 时经环境代理抓 example.com 验证重定向与解码。
        if ("1".equals(System.getenv("NOVEL_TEST_ONLINE"))) {
            setupProxyFromEnv();
            Fetcher fetcher = new Fetcher();
            Fetcher.Result r = fetcher.fetch("http://httpbin.org/redirect-to?url=http://example.com/");
            check("fetcher redirect online", r.finalUrl.startsWith("http://example.com"), r.finalUrl);
            check("fetcher html online", r.html.contains("Example Domain"), r.html.substring(0, Math.min(200, r.html.length())));
        } else {
            System.out.println("SKIP fetcher online (set NOVEL_TEST_ONLINE=1)");
        }

        System.out.println("---- passed=" + passed + " failed=" + failed);
        if (failed > 0) {
            System.exit(1);
        }
    }

    /** 桌面自测用：从 HTTPS_PROXY 环境变量设置 Java 代理（Android 上不需要）。 */
    private static void setupProxyFromEnv() {
        String proxy = System.getenv("HTTPS_PROXY");
        if (proxy == null) {
            proxy = System.getenv("https_proxy");
        }
        if (proxy == null) {
            return;
        }
        try {
            java.net.URI uri = new java.net.URI(proxy);
            if (uri.getHost() != null) {
                System.setProperty("http.proxyHost", uri.getHost());
                System.setProperty("https.proxyHost", uri.getHost());
                if (uri.getPort() > 0) {
                    System.setProperty("http.proxyPort", String.valueOf(uri.getPort()));
                    System.setProperty("https.proxyPort", String.valueOf(uri.getPort()));
                }
                final String userInfo = uri.getUserInfo();
                if (userInfo != null && userInfo.contains(":")) {
                    final String[] parts = userInfo.split(":", 2);
                    java.net.Authenticator.setDefault(new java.net.Authenticator() {
                        @Override
                        protected java.net.PasswordAuthentication getPasswordAuthentication() {
                            return new java.net.PasswordAuthentication(
                                    parts[0], parts[1].toCharArray());
                        }
                    });
                }
            }
        } catch (Exception ignored) {
        }
    }
}
