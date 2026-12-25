package com.dali.noveldownloader;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UnsupportedEncodingException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;

/**
 * 纯 Java 网络抓取：HttpURLConnection、手动跟随重定向（含 http/https 跨协议）、
 * 简单 Cookie 保存、gzip、重试。桌面 JVM 与 Android 通用。
 */
public final class Fetcher {

    public static final class Result {
        public final String html;
        public final String finalUrl;
        /** 页面声明的编码（响应头或 meta），站内搜索提交参数时按它编码。 */
        public final String charset;

        public Result(String html, String finalUrl) {
            this(html, finalUrl, "UTF-8");
        }

        public Result(String html, String finalUrl, String charset) {
            this.html = html;
            this.finalUrl = finalUrl;
            this.charset = charset == null || charset.length() == 0 ? "UTF-8" : charset;
        }
    }

    public static final class HttpException extends IOException {
        public final int code;

        public HttpException(int code, String url) {
            super("网站返回 " + code + "：" + url);
            this.code = code;
        }
    }

    private static final String UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
                    + "(KHTML, like Gecko) Chrome/124.0 Safari/537.36";
    private static final int MAX_BYTES = 12 * 1024 * 1024;

    /** 403/503 人机验证时回调：返回验证后的 Cookie，null=放弃。 */
    public interface ChallengeHandler {
        String solve(String url);
    }

    public volatile boolean cancelled = false;
    public ChallengeHandler challengeHandler;
    private boolean challengeTried = false;

    public void setCookie(String host, String cookie) {
        if (host != null && cookie != null && cookie.length() > 0) {
            cookies.put(host, cookie);
        }
    }

    public static String userAgent() {
        return UA;
    }
    private String referer = null;
    private final Map<String, String> cookies = new HashMap<String, String>();

    public void setReferer(String referer) {
        this.referer = referer;
    }

    /** 抓取并解码，失败重试共 3 次。 */
    public Result fetch(String url) throws IOException {
        return fetchWithRetry(url, "GET", null, null);
    }

    /**
     * 提交站内搜索表单（GET 或 POST）。params 按 charset 编码——
     * GBK 系站点必须用 GBK 编中文关键词，用 UTF-8 提交会搜不到。
     */
    public Result fetchForm(String actionUrl, String method,
                            Map<String, String> params, String charset)
            throws IOException {
        String enc = charset == null || charset.length() == 0 ? "UTF-8" : charset;
        String encoded = encodeParams(params, enc);
        if (method != null && method.equalsIgnoreCase("post")) {
            byte[] body;
            try {
                body = encoded.getBytes("ISO-8859-1");
            } catch (UnsupportedEncodingException e) {
                body = encoded.getBytes();
            }
            return fetchWithRetry(actionUrl, "POST", body,
                    "application/x-www-form-urlencoded");
        }
        String url = actionUrl;
        if (encoded.length() > 0) {
            url += (url.indexOf('?') >= 0
                    ? (url.endsWith("?") || url.endsWith("&") ? "" : "&") : "?")
                    + encoded;
        }
        return fetchWithRetry(url, "GET", null, null);
    }

    /** 表单参数按指定编码做 percent-encoding（空格用 +，与浏览器一致）。 */
    public static String encodeParams(Map<String, String> params, String charset)
            throws IOException {
        if (params == null || params.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : params.entrySet()) {
            if (sb.length() > 0) {
                sb.append('&');
            }
            sb.append(URLEncoder.encode(e.getKey(), charset));
            sb.append('=');
            sb.append(URLEncoder.encode(
                    e.getValue() == null ? "" : e.getValue(), charset));
        }
        return sb.toString();
    }

    private Result fetchWithRetry(String url, String method, byte[] body,
                                  String contentType) throws IOException {
        IOException last = null;
        for (int attempt = 1; attempt <= 3; attempt++) {
            if (cancelled) {
                throw new IOException("已停止");
            }
            try {
                return fetchOnce(url, method, body, contentType);
            } catch (HttpException e) {
                last = e;
                if (e.code == 404 || e.code == 410) {
                    throw e;
                }
                if ((e.code == 403 || e.code == 503) && challengeHandler != null) {
                    String cookie = challengeHandler.solve(url);
                    if (cookie != null && cookie.trim().startsWith("<")) {
                        return new Result(cookie, url);
                    }
                    if (cookie != null && cookie.length() > 0) {
                        try {
                            setCookie(new URL(url).getHost(), cookie);
                        } catch (Exception ignored) {
                        }
                        attempt = 0; // 验证后重新计数重试
                        continue;
                    }
                    throw e;
                }
            } catch (IOException e) {
                last = e;
            } catch (RuntimeException e) {
                // 某些网络栈异常以 RuntimeException 抛出，同样按失败重试
                last = new IOException("网络异常：" + e.getMessage());
            }
            if (attempt < 3) {
                sleepInterruptible(1500L * attempt);
            }
        }
        throw last == null ? new IOException("抓取失败：" + url) : last;
    }

    private Result fetchOnce(String startUrl, String method, byte[] body,
                             String contentType) throws IOException {
        String url = startUrl;
        String curMethod = method;
        byte[] curBody = body;
        for (int hop = 0; hop <= 6; hop++) {
            HttpURLConnection conn = null;
            try {
                conn = (HttpURLConnection) new URL(url).openConnection();
                conn.setInstanceFollowRedirects(false);
                conn.setConnectTimeout(15000);
                conn.setReadTimeout(20000);
                conn.setRequestProperty("User-Agent", UA);
                conn.setRequestProperty("Accept",
                        "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8");
                conn.setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9");
                conn.setRequestProperty("Accept-Encoding", "gzip");
                if (referer != null) {
                    conn.setRequestProperty("Referer", referer);
                }
                String host = new URL(url).getHost();
                String cookie = cookies.get(host);
                if (cookie != null) {
                    conn.setRequestProperty("Cookie", cookie);
                }
                if ("POST".equals(curMethod) && curBody != null) {
                    conn.setRequestMethod("POST");
                    conn.setDoOutput(true);
                    if (contentType != null) {
                        conn.setRequestProperty("Content-Type", contentType);
                    }
                    conn.setRequestProperty("Content-Length",
                            String.valueOf(curBody.length));
                    OutputStream os = conn.getOutputStream();
                    os.write(curBody);
                    os.flush();
                    os.close();
                }
                int code = conn.getResponseCode();
                saveCookies(host, conn);
                if (code >= 300 && code < 400) {
                    String loc = conn.getHeaderField("Location");
                    if (loc == null || loc.trim().length() == 0) {
                        throw new HttpException(code, url);
                    }
                    url = new URL(new URL(url), loc.trim()).toExternalForm();
                    // 301/302/303 后浏览器改用 GET；307/308 保持原方法与 body
                    if (code != 307 && code != 308) {
                        curMethod = "GET";
                        curBody = null;
                    }
                    continue;
                }
                if (code != 200) {
                    throw new HttpException(code, url);
                }
                String charset = charsetOf(conn.getContentType());
                InputStream in = conn.getInputStream();
                String enc = conn.getContentEncoding();
                if (enc != null && enc.toLowerCase().contains("gzip")) {
                    in = new GZIPInputStream(in);
                }
                byte[] raw = readAll(in);
                in.close();
                String declared = charset != null ? charset
                        : NovelParser.sniffMetaCharset(raw);
                return new Result(NovelParser.decode(raw, charset), url,
                        declared == null ? "UTF-8" : declared);
            } finally {
                if (conn != null) {
                    conn.disconnect();
                }
            }
        }
        throw new IOException("重定向次数太多：" + startUrl);
    }

    private void saveCookies(String host, HttpURLConnection conn) {
        Map<String, List<String>> headers = conn.getHeaderFields();
        if (headers == null) {
            return;
        }
        for (Map.Entry<String, List<String>> e : headers.entrySet()) {
            if (e.getKey() != null && e.getKey().equalsIgnoreCase("Set-Cookie")
                    && e.getValue() != null) {
                StringBuilder sb = new StringBuilder();
                String old = cookies.get(host);
                if (old != null) {
                    sb.append(old);
                }
                for (int i = 0; i < e.getValue().size(); i++) {
                    String v = e.getValue().get(i);
                    if (v == null) {
                        continue;
                    }
                    int semi = v.indexOf(';');
                    String pair = (semi >= 0 ? v.substring(0, semi) : v).trim();
                    if (pair.length() == 0 || pair.indexOf('=') < 0) {
                        continue;
                    }
                    if (sb.length() > 0) {
                        sb.append("; ");
                    }
                    sb.append(pair);
                }
                if (sb.length() > 0) {
                    cookies.put(host, sb.toString());
                }
            }
        }
    }

    private static String charsetOf(String contentType) {
        if (contentType == null) {
            return null;
        }
        String[] parts = contentType.split(";");
        for (int i = 0; i < parts.length; i++) {
            String p = parts[i].trim();
            if (p.toLowerCase().startsWith("charset=")) {
                return p.substring("charset=".length()).replace("\"", "").trim();
            }
        }
        return null;
    }

    private byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        int n;
        while ((n = in.read(buf)) > 0) {
            out.write(buf, 0, n);
            if (out.size() > MAX_BYTES) {
                throw new IOException("页面太大，已放弃");
            }
            if (cancelled) {
                throw new IOException("已停止");
            }
        }
        return out.toByteArray();
    }

    public void sleepInterruptible(long ms) throws IOException {
        long end = System.currentTimeMillis() + ms;
        while (System.currentTimeMillis() < end) {
            if (cancelled) {
                throw new IOException("已停止");
            }
            try {
                Thread.sleep(Math.min(200L, end - System.currentTimeMillis()));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException("已停止");
            }
        }
    }
}
