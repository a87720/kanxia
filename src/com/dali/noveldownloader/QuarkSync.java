package com.dali.noveldownloader;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.security.MessageDigest;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;

/**
 * 夸克网盘同步（网页版私有 API，社区逆向协议，自己实现的 Java 客户端）。
 *
 * 协议事实来源：公开开源实现（quarklite / AList quark_uc 驱动等）
 * 核对的接口格式——
 *   列目录  GET  drive.quark.cn/1/clouddrive/file/sort
 *   建目录  POST drive.quark.cn/1/clouddrive/file
 *   预上传  POST .../file/upload/pre
 *   秒传    POST .../file/update/hash（md5+sha1 命中则 finish）
 *   取签名  POST .../file/upload/auth（auth_meta 为 OSS V1 签名串）
 *   分片    PUT  {bucket}.{upload_url}/{obj_key}?partNumber&uploadId
 *   合并    POST 同址 ?uploadId（CompleteMultipartUpload + callback）
 *   完成    POST .../file/upload/finish
 * 登录态走网页版 Cookie（__pus/__puus 等），只发给夸克域名。
 * 私有 API 可能随官方更新失效，调用方要把失败原因如实告诉用户。
 *
 * 本类不依赖 Android（传输层由调用方注入），纯逻辑可离线自测。
 */
public final class QuarkSync {

    private QuarkSync() {
    }

    public static final String DRIVE_API =
            "https://drive.quark.cn/1/clouddrive";
    public static final String PAN_API = "https://pan.quark.cn";
    public static final String LOGIN_URL = "https://pan.quark.cn/";
    static final String UA_PC = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) "
            + "AppleWebKit/537.36 (KHTML, like Gecko) "
            + "Chrome/126.0.0.0 Safari/537.36";
    /** 登录 WebView 专用桌面 UA：避免 pan.quark.cn 按手机端跳下载落地页。 */
    public static final String DESKTOP_UA = UA_PC;

    /**
     * 登录页导航拦截判断（纯逻辑，可离线自测）。
     * 只拦会把用户带离登录流程的跳转：非 http(s) 的 app/商店意图，
     * 以及明显的应用下载落地页。夸克账号、短信、扫码等 https 登录
     * 域名不拦；pan.quark.cn 正常路径不拦。
     */
    public static boolean shouldBlockLoginNavigation(String url) {
        if (url == null) {
            return false;
        }
        String u = url.trim().toLowerCase(Locale.ROOT);
        if (u.length() == 0 || u.startsWith("about:")
                || u.startsWith("data:") || u.startsWith("blob:")
                || u.startsWith("javascript:")) {
            return false;
        }
        if (!u.startsWith("http://") && !u.startsWith("https://")) {
            return true;
        }
        String rest = u.substring(u.indexOf("://") + 3);
        int slash = rest.indexOf('/');
        String host = slash >= 0 ? rest.substring(0, slash) : rest;
        String path = slash >= 0 ? rest.substring(slash) : "/";
        int at = host.lastIndexOf('@');
        if (at >= 0) {
            host = host.substring(at + 1);
        }
        int colon = host.indexOf(':');
        if (colon >= 0) {
            host = host.substring(0, colon);
        }
        if (host.equals("play.google.com")
                || host.equals("market.android.com")
                || host.equals("apps.apple.com")
                || host.equals("itunes.apple.com")
                || host.startsWith("download.")
                || host.contains("appstore")
                || host.contains("appgallery")) {
            return true;
        }
        return path.contains("/download")
                || path.contains("download-app")
                || path.contains("app-download")
                || path.contains("/appstore")
                || path.contains(".apk")
                || path.contains("from=app_download")
                || path.contains("channel=app_download");
    }

    /** UA 是否为桌面版（不含 Android/Mobile 标识）。 */
    public static boolean isDesktopUserAgent(String ua) {
        if (ua == null) {
            return false;
        }
        String u = ua.toLowerCase(Locale.ROOT);
        return u.contains("windows nt") && !u.contains("android")
                && !u.contains("mobile");
    }
    static final String OSS_UA =
            "aliyun-sdk-js/6.6.1 Chrome 98.0.4758.80 on Windows 10 64-bit";
    static final String MIME_TXT = "text/plain";

    // ------------------------------------------------------------ 传输层

    public static final class Resp {
        public int status;
        public Map<String, List<String>> headers =
                new LinkedHashMap<String, List<String>>();
        public String body = "";

        public String header(String name) {
            for (Map.Entry<String, List<String>> e : headers.entrySet()) {
                if (e.getKey() != null
                        && e.getKey().equalsIgnoreCase(name)
                        && !e.getValue().isEmpty()) {
                    return e.getValue().get(0);
                }
            }
            return null;
        }

        public List<String> headersAll(String name) {
            for (Map.Entry<String, List<String>> e : headers.entrySet()) {
                if (e.getKey() != null
                        && e.getKey().equalsIgnoreCase(name)) {
                    return e.getValue();
                }
            }
            return new ArrayList<String>();
        }
    }

    public interface Transport {
        Resp request(String method, String url,
                     Map<String, String> headers, byte[] body)
                throws Exception;
    }

    public interface Progress {
        void onProgress(long sent, long total);
    }

    /** Cookie 被服务端刷新时回调，调用方持久化（不打日志、不显示）。 */
    public interface CookieSink {
        void onCookieUpdated(String cookie);
    }

    public static final class QuarkException extends Exception {
        public final int code;

        public QuarkException(int code, String message) {
            super(message);
            this.code = code;
        }

        /** 是否像登录失效（提示重新登录）。 */
        public boolean looksLikeAuth() {
            String m = getMessage() == null ? "" : getMessage();
            return code == 401 || code == 403
                    || m.contains("登录") || m.contains("未登录")
                    || m.contains("cookie") || m.contains("Cookie");
        }
    }

    // ------------------------------------------------------------ 模型

    public static final class Entry {
        public String fid = "";
        public String name = "";
        public boolean dir = false;
        public long size = 0;
    }

    public static final class Session {
        public String taskId = "";
        public boolean finish = false;
        public String uploadId = "";
        public String objKey = "";
        public String uploadUrl = "";
        public String bucket = "";
        public String authInfo = "";
        public String callbackUrl = "";
        public String callbackBody = "";
        public long partSize = 0;
        public String fid = "";
    }

    // ------------------------------------------------------------ 纯逻辑

    /** 同步目录显示路径拼接：「夸克网盘 / 小说 / 18禁书」。 */
    public static String joinPath(List<String> names) {
        StringBuilder sb = new StringBuilder("夸克网盘");
        if (names != null) {
            for (int i = 0; i < names.size(); i++) {
                String n = names.get(i);
                if (n != null && n.trim().length() > 0) {
                    sb.append(" / ").append(n.trim());
                }
            }
        }
        return sb.toString();
    }

    public static final int DECIDE_UPLOAD = 0;
    public static final int DECIDE_SKIP = 1;
    public static final int DECIDE_RENAME = 2;

    /**
     * 同名处理：同名同大小跳过；同名不同大小改名上传（不覆盖云端旧文件，
     * 安全优先）；无同名直接传。返回决定，改名后的名字用 renamedName 算。
     */
    public static int decide(List<Entry> existing, String fileName,
                             long size) {
        if (existing != null) {
            for (int i = 0; i < existing.size(); i++) {
                Entry e = existing.get(i);
                if (!e.dir && e.name.equals(fileName)) {
                    return e.size == size ? DECIDE_SKIP : DECIDE_RENAME;
                }
            }
        }
        return DECIDE_UPLOAD;
    }

    /** 改名：书名.txt -> 书名 (1).txt，避开已有名字依次递增。 */
    public static String renamedName(List<Entry> existing, String fileName) {
        String base = fileName;
        String ext = "";
        int dot = fileName.lastIndexOf('.');
        if (dot > 0) {
            base = fileName.substring(0, dot);
            ext = fileName.substring(dot);
        }
        for (int n = 1; n < 1000; n++) {
            String cand = base + " (" + n + ")" + ext;
            boolean clash = false;
            if (existing != null) {
                for (int i = 0; i < existing.size(); i++) {
                    if (existing.get(i).name.equals(cand)) {
                        clash = true;
                        break;
                    }
                }
            }
            if (!clash) {
                return cand;
            }
        }
        return base + " (" + System.currentTimeMillis() + ")" + ext;
    }

    /** 分片大小：用服务端建议，夹在 256KB..16MB，缺省 4MB。 */
    public static long partSizeOf(Session s) {
        long p = s == null ? 0 : s.partSize;
        if (p <= 0) {
            p = 4L * 1024 * 1024;
        }
        if (p < 256L * 1024) {
            p = 256L * 1024;
        }
        if (p > 16L * 1024 * 1024) {
            p = 16L * 1024 * 1024;
        }
        return p;
    }

    public static int partCount(long size, long partSize) {
        if (size <= 0) {
            return 1;
        }
        return (int) ((size + partSize - 1) / partSize);
    }

    /** OSS 直传地址：https://{bucket}.{upload_url 去协议}/{obj_key}。 */
    public static String ossUrl(Session s) {
        String host = s.uploadUrl == null ? "" : s.uploadUrl.trim();
        if (host.startsWith("https://")) {
            host = host.substring(8);
        } else if (host.startsWith("http://")) {
            host = host.substring(7);
        }
        while (host.endsWith("/")) {
            host = host.substring(0, host.length() - 1);
        }
        return "https://" + s.bucket + "." + host + "/" + s.objKey;
    }

    /** 分片 PUT 的 OSS V1 签名串（须与直传请求头逐字一致）。 */
    public static String partAuthMeta(Session s, int partNumber,
                                      String mime, String timeStr) {
        return "PUT\n\n" + mime + "\n" + timeStr + "\n"
                + "x-oss-date:" + timeStr + "\n"
                + "x-oss-user-agent:" + OSS_UA + "\n"
                + "/" + s.bucket + "/" + s.objKey
                + "?partNumber=" + partNumber
                + "&uploadId=" + s.uploadId;
    }

    /** 合并分片的 XML 体。 */
    public static String commitXml(List<String> etags) {
        StringBuilder sb = new StringBuilder();
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n");
        sb.append("<CompleteMultipartUpload>\n");
        for (int i = 0; i < etags.size(); i++) {
            sb.append("<Part>\n<PartNumber>").append(i + 1)
                    .append("</PartNumber>\n<ETag>\"")
                    .append(etags.get(i)).append("\"</ETag>\n</Part>\n");
        }
        sb.append("</CompleteMultipartUpload>\n");
        return sb.toString();
    }

    /** 合并 POST 的 OSS V1 签名串。 */
    public static String commitAuthMeta(Session s, String contentMd5,
                                        String callbackB64, String timeStr) {
        return "POST\n" + contentMd5 + "\napplication/xml\n" + timeStr + "\n"
                + "x-oss-callback:" + callbackB64 + "\n"
                + "x-oss-date:" + timeStr + "\n"
                + "x-oss-user-agent:" + OSS_UA + "\n"
                + "/" + s.bucket + "/" + s.objKey
                + "?uploadId=" + s.uploadId;
    }

    /** callback JSON 的 base64（无 callback 时为 {} 的 base64）。 */
    public static String callbackBase64(Session s) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        if (s.callbackUrl != null && s.callbackUrl.length() > 0) {
            m.put("callbackUrl", s.callbackUrl);
        }
        if (s.callbackBody != null && s.callbackBody.length() > 0) {
            m.put("callbackBody", s.callbackBody);
        }
        return base64(toJson(m).getBytes(java.nio.charset.Charset
                .forName("UTF-8")));
    }

    /** RFC1123 GMT 时间（签名串与请求头必须同秒一致）。 */
    public static String httpDate(long millis) {
        SimpleDateFormat f = new SimpleDateFormat(
                "EEE, dd MMM yyyy HH:mm:ss 'GMT'", Locale.US);
        f.setTimeZone(TimeZone.getTimeZone("GMT"));
        return f.format(new Date(millis));
    }

    public static String hexDigest(String algo, byte[] data) {
        try {
            MessageDigest md = MessageDigest.getInstance(algo);
            byte[] d = md.digest(data);
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < d.length; i++) {
                sb.append(String.format(Locale.US, "%02x", d[i] & 0xff));
            }
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }

    static String base64(byte[] data) {
        // java.util.Base64 在 Android API 26+ 与桌面 JDK 都有
        return java.util.Base64.getEncoder().encodeToString(data);
    }

    /** Cookie 里有没有夸克登录态关键项。 */
    public static boolean hasLoginCookie(String cookie) {
        if (cookie == null) {
            return false;
        }
        return cookie.contains("__pus=") || cookie.contains("__puus=");
    }

    /** 把 Set-Cookie 合并进现有 Cookie 串（同名覆盖）。 */
    public static String mergeSetCookies(String cookie,
                                         List<String> setCookies) {
        Map<String, String> map = new LinkedHashMap<String, String>();
        putCookiePairs(map, cookie);
        if (setCookies != null) {
            for (int i = 0; i < setCookies.size(); i++) {
                String raw = setCookies.get(i);
                if (raw == null) {
                    continue;
                }
                String first = raw.split(";", 2)[0].trim();
                int eq = first.indexOf('=');
                if (eq > 0) {
                    map.put(first.substring(0, eq).trim(),
                            first.substring(eq + 1).trim());
                }
            }
        }
        return joinCookiePairs(map);
    }

    /** 合并两串 Cookie（后者覆盖前者同名项）。 */
    public static String mergeCookies(String a, String b) {
        Map<String, String> map = new LinkedHashMap<String, String>();
        putCookiePairs(map, a);
        putCookiePairs(map, b);
        return joinCookiePairs(map);
    }

    /** 去掉某个 Cookie 项（刷新 __puus 时用）。 */
    public static String removeCookieKey(String cookie, String key) {
        Map<String, String> map = new LinkedHashMap<String, String>();
        putCookiePairs(map, cookie);
        map.remove(key);
        return joinCookiePairs(map);
    }

    private static void putCookiePairs(Map<String, String> map,
                                       String cookie) {
        if (cookie == null) {
            return;
        }
        String[] parts = cookie.split(";");
        for (int i = 0; i < parts.length; i++) {
            String t = parts[i].trim();
            int eq = t.indexOf('=');
            if (eq > 0) {
                map.put(t.substring(0, eq).trim(),
                        t.substring(eq + 1).trim());
            }
        }
    }

    private static String joinCookiePairs(Map<String, String> map) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : map.entrySet()) {
            if (sb.length() > 0) {
                sb.append("; ");
            }
            sb.append(e.getKey()).append('=').append(e.getValue());
        }
        return sb.toString();
    }

    // ------------------------------------------------------------ 客户端

    public static final class Client {
        private final Transport transport;
        private String cookie;
        private CookieSink sink;

        public Client(Transport transport, String cookie) {
            this.transport = transport;
            this.cookie = cookie == null ? "" : cookie;
        }

        public void setCookieSink(CookieSink sink) {
            this.sink = sink;
        }

        public String cookie() {
            return cookie;
        }

        private Map<String, String> baseHeaders() {
            Map<String, String> h = new LinkedHashMap<String, String>();
            h.put("Accept", "application/json, text/plain, */*");
            h.put("Content-Type", "application/json");
            h.put("Referer", "https://pan.quark.cn/");
            h.put("User-Agent", UA_PC);
            if (cookie.length() > 0) {
                h.put("Cookie", cookie);
            }
            return h;
        }

        private Resp raw(String method, String url,
                         Map<String, String> headers, byte[] body)
                throws Exception {
            Resp r = transport.request(method, url, headers, body);
            List<String> sc = r.headersAll("Set-Cookie");
            if (!sc.isEmpty()) {
                String merged = mergeSetCookies(cookie, sc);
                if (!merged.equals(cookie)) {
                    cookie = merged;
                    if (sink != null) {
                        sink.onCookieUpdated(cookie);
                    }
                }
            }
            return r;
        }

        /** 发 JSON 请求并校验 code==0，返回 data。 */
        private Object api(String method, String url, Object jsonBody)
                throws Exception {
            byte[] body = jsonBody == null ? null
                    : toJson(jsonBody).getBytes("UTF-8");
            Resp r = raw(method, url, baseHeaders(), body);
            Map<String, Object> parsed = parseObject(r.body);
            long code = asLong(parsed.get("code"), -1);
            if (r.status == 401 || r.status == 403) {
                throw new QuarkException(r.status,
                        "夸克登录已失效，请重新登录");
            }
            if (code != 0) {
                String msg = asString(parsed.get("message"));
                throw new QuarkException((int) code,
                        msg.length() > 0 ? msg
                                : "夸克请求失败（HTTP " + r.status + "）");
            }
            return parsed.get("data");
        }

        private static String uc(String path) {
            return DRIVE_API + path + "?pr=ucpro&fr=pc";
        }

        /**
         * 刷新 __puus 会话（服务端只在请求缺失 __puus 时重新下发，
         * 社区实现的做法）；失败不致命，保持旧 Cookie。
         */
        public void refreshSession() {
            if (cookie.length() == 0) {
                return;
            }
            try {
                Map<String, String> h = baseHeaders();
                String stripped = removeCookieKey(cookie, "__puus");
                if (stripped.length() > 0) {
                    h.put("Cookie", stripped);
                } else {
                    h.remove("Cookie");
                }
                raw("GET", DRIVE_API + "/config", h, null);
            } catch (Exception ignored) {
            }
        }

        /** 当前登录账号昵称；登录失效抛 QuarkException。 */
        public String userName() throws Exception {
            Resp r = raw("GET",
                    PAN_API + "/account/info?fr=pc&platform=pc",
                    baseHeaders(), null);
            Map<String, Object> parsed = parseObject(r.body);
            Object data = parsed.get("data");
            if (!(data instanceof Map)) {
                throw new QuarkException(
                        (int) asLong(parsed.get("code"), -1),
                        "夸克登录已失效，请重新登录");
            }
            Map<String, Object> d = castMap(data);
            String name = asString(d.get("nickname"));
            if (name.length() == 0) {
                name = asString(d.get("name"));
            }
            if (name.length() == 0) {
                name = asString(d.get("user_name"));
            }
            return name.length() > 0 ? name : "已登录";
        }

        /** 列目录（自动翻页），根目录 fid 为 "0"。 */
        public List<Entry> listFiles(String pdirFid) throws Exception {
            List<Entry> out = new ArrayList<Entry>();
            int page = 1;
            long total = -1;
            while (total < 0 || out.size() < total) {
                String url = DRIVE_API + "/file/sort?pr=ucpro&fr=pc"
                        + "&uc_param_str=&pdir_fid=" + enc(pdirFid)
                        + "&_page=" + page + "&_size=100&_fetch_total=1"
                        + "&_fetch_sub_dirs=0"
                        + "&_sort=" + enc("file_type:asc,updated_at:desc")
                        + "&fetch_all_file=1&fetch_risk_file_name=1";
                Resp r = raw("GET", url, baseHeaders(), null);
                Map<String, Object> parsed = parseObject(r.body);
                long code = asLong(parsed.get("code"), -1);
                if (r.status == 401 || r.status == 403) {
                    throw new QuarkException(r.status,
                            "夸克登录已失效，请重新登录");
                }
                if (code != 0) {
                    String msg = asString(parsed.get("message"));
                    throw new QuarkException((int) code,
                            msg.length() > 0 ? msg : "列夸克目录失败");
                }
                Object data = parsed.get("data");
                if (!(data instanceof Map)) {
                    break;
                }
                Object list = castMap(data).get("list");
                if (!(list instanceof List)) {
                    break;
                }
                List<Object> items = castList(list);
                for (int i = 0; i < items.size(); i++) {
                    if (items.get(i) instanceof Map) {
                        out.add(entryFromJson(castMap(items.get(i))));
                    }
                }
                Object meta = parsed.get("metadata");
                if (meta instanceof Map) {
                    total = asLong(castMap(meta).get("_total"), total);
                }
                if (items.isEmpty()) {
                    break;
                }
                if (total < 0 && items.size() < 100) {
                    break;
                }
                page++;
                if (page > 100) {
                    break;
                }
            }
            return out;
        }

        /** 建文件夹，返回 fid；同名已存在则复用已有文件夹。 */
        public String createFolder(String pdirFid, String name)
                throws Exception {
            try {
                Map<String, Object> body =
                        new LinkedHashMap<String, Object>();
                body.put("dir_init_lock", Boolean.FALSE);
                body.put("dir_path", "");
                body.put("file_name", name);
                body.put("pdir_fid", pdirFid);
                Object data = api("POST", uc("/file"), body);
                if (data instanceof Map) {
                    String fid = asString(castMap(data).get("fid"));
                    if (fid.length() > 0) {
                        return fid;
                    }
                }
            } catch (QuarkException e) {
                if (e.looksLikeAuth()) {
                    throw e;
                }
                // 同名冲突等：下面回退查找复用
            }
            List<Entry> files = listFiles(pdirFid);
            for (int i = 0; i < files.size(); i++) {
                Entry e = files.get(i);
                if (e.dir && e.name.equals(name)) {
                    return e.fid;
                }
            }
            throw new QuarkException(-1, "创建夸克文件夹失败：" + name);
        }

        /**
         * 上传一个文件到目录。返回实际落云端的文件名（可能改名避冲突，
         * 由调用方决定传什么名，这里原样使用）。
         * 秒传命中直接完成；否则 OSS 分片直传 + 合并 + finish。
         */
        public void upload(String pdirFid, String fileName, byte[] data,
                           Progress progress) throws Exception {
            long now = System.currentTimeMillis();
            Map<String, Object> pre = new LinkedHashMap<String, Object>();
            pre.put("ccp_hash_update", Boolean.TRUE);
            pre.put("dir_name", "");
            pre.put("file_name", fileName);
            pre.put("format_type", MIME_TXT);
            pre.put("l_created_at", now);
            pre.put("l_updated_at", now);
            pre.put("pdir_fid", pdirFid);
            pre.put("size", (long) data.length);
            Resp r = raw("POST", uc("/file/upload/pre"), baseHeaders(),
                    toJson(pre).getBytes("UTF-8"));
            Map<String, Object> parsed = parseObject(r.body);
            long code = asLong(parsed.get("code"), -1);
            if (r.status == 401 || r.status == 403) {
                throw new QuarkException(r.status,
                        "夸克登录已失效，请重新登录");
            }
            if (code != 0) {
                String msg = asString(parsed.get("message"));
                throw new QuarkException((int) code,
                        msg.length() > 0 ? msg : "夸克预上传失败");
            }
            Session s = sessionFromJson(parsed);
            if (s.finish) {
                if (progress != null) {
                    progress.onProgress(data.length, data.length);
                }
                return;
            }
            // 秒传校验
            Map<String, Object> hash = new LinkedHashMap<String, Object>();
            hash.put("md5", hexDigest("MD5", data));
            hash.put("sha1", hexDigest("SHA-1", data));
            hash.put("task_id", s.taskId);
            Object hd = api("POST", uc("/file/update/hash"), hash);
            if (hd instanceof Map
                    && Boolean.TRUE.equals(castMap(hd).get("finish"))) {
                if (progress != null) {
                    progress.onProgress(data.length, data.length);
                }
                return;
            }
            if (s.uploadId.length() == 0 || s.bucket.length() == 0
                    || s.objKey.length() == 0) {
                throw new QuarkException(-1,
                        "夸克预上传没返回分片参数，协议可能已变更");
            }
            long partSize = partSizeOf(s);
            int count = partCount(data.length, partSize);
            List<String> etags = new ArrayList<String>();
            long sent = 0;
            for (int p = 1; p <= count; p++) {
                int from = (int) ((p - 1) * partSize);
                int to = (int) Math.min(data.length, p * partSize);
                byte[] chunk = new byte[Math.max(0, to - from)];
                System.arraycopy(data, from, chunk, 0, chunk.length);
                String etag = uploadPart(s, p, chunk);
                etags.add(etag);
                sent = to;
                if (progress != null) {
                    progress.onProgress(sent, data.length);
                }
            }
            commit(s, etags);
            Map<String, Object> fin = new LinkedHashMap<String, Object>();
            fin.put("obj_key", s.objKey);
            fin.put("task_id", s.taskId);
            api("POST", uc("/file/upload/finish"), fin);
        }

        private String uploadAuth(Session s, String authMeta)
                throws Exception {
            Map<String, Object> body = new LinkedHashMap<String, Object>();
            body.put("auth_info", s.authInfo);
            body.put("auth_meta", authMeta);
            body.put("task_id", s.taskId);
            Object data = api("POST", uc("/file/upload/auth"), body);
            String key = data instanceof Map
                    ? asString(castMap(data).get("auth_key")) : "";
            if (key.length() == 0) {
                throw new QuarkException(-1, "获取夸克上传授权失败");
            }
            return key;
        }

        private String uploadPart(Session s, int partNumber, byte[] chunk)
                throws Exception {
            String timeStr = httpDate(System.currentTimeMillis());
            String authKey = uploadAuth(s,
                    partAuthMeta(s, partNumber, MIME_TXT, timeStr));
            Map<String, String> h = new LinkedHashMap<String, String>();
            h.put("Authorization", authKey);
            h.put("Content-Type", MIME_TXT);
            h.put("Referer", "https://pan.quark.cn/");
            h.put("x-oss-date", timeStr);
            h.put("x-oss-user-agent", OSS_UA);
            String url = ossUrl(s) + "?partNumber=" + partNumber
                    + "&uploadId=" + enc(s.uploadId);
            Resp r = transport.request("PUT", url, h, chunk);
            if (r.status != 200) {
                throw new QuarkException(r.status,
                        "上传分片 " + partNumber + " 失败（HTTP "
                                + r.status + "）");
            }
            String etag = r.header("ETag");
            if (etag == null) {
                etag = "";
            }
            etag = etag.replace("\"", "").trim();
            if (etag.length() == 0) {
                throw new QuarkException(-1,
                        "上传分片 " + partNumber + " 未返回 ETag");
            }
            return etag;
        }

        private void commit(Session s, List<String> etags)
                throws Exception {
            String xml = commitXml(etags);
            byte[] xmlBytes = xml.getBytes("UTF-8");
            String contentMd5 = base64(
                    MessageDigest.getInstance("MD5").digest(xmlBytes));
            String callbackB64 = callbackBase64(s);
            String timeStr = httpDate(System.currentTimeMillis());
            String authKey = uploadAuth(s,
                    commitAuthMeta(s, contentMd5, callbackB64, timeStr));
            Map<String, String> h = new LinkedHashMap<String, String>();
            h.put("Authorization", authKey);
            h.put("Content-MD5", contentMd5);
            h.put("Content-Type", "application/xml");
            h.put("Referer", "https://pan.quark.cn/");
            h.put("x-oss-callback", callbackB64);
            h.put("x-oss-date", timeStr);
            h.put("x-oss-user-agent", OSS_UA);
            String url = ossUrl(s) + "?uploadId=" + enc(s.uploadId);
            Resp r = transport.request("POST", url, h, xmlBytes);
            // 203：回调失败但文件已上传成功，社区实现视为成功
            if (r.status != 200 && r.status != 203) {
                throw new QuarkException(r.status,
                        "合并分片失败（HTTP " + r.status + "）");
            }
        }
    }

    // ------------------------------------------------------------ 解析

    public static Entry entryFromJson(Map<String, Object> m) {
        Entry e = new Entry();
        e.fid = asString(m.get("fid"));
        e.name = asString(m.get("file_name"));
        String type = asString(m.get("file_type"));
        e.dir = Boolean.TRUE.equals(m.get("dir"))
                || "folder".equals(type);
        e.size = asLong(m.get("size"), 0);
        return e;
    }

    public static Session sessionFromJson(Map<String, Object> root) {
        Session s = new Session();
        Object data = root.get("data");
        Map<String, Object> d = data instanceof Map
                ? castMap(data) : new LinkedHashMap<String, Object>();
        s.taskId = asString(d.get("task_id"));
        s.finish = Boolean.TRUE.equals(d.get("finish"));
        s.uploadId = asString(d.get("upload_id"));
        s.objKey = asString(d.get("obj_key"));
        s.uploadUrl = asString(d.get("upload_url"));
        s.bucket = asString(d.get("bucket"));
        s.authInfo = asString(d.get("auth_info"));
        s.fid = asString(d.get("fid"));
        Object cb = d.get("callback");
        if (cb instanceof Map) {
            s.callbackUrl = asString(castMap(cb).get("callbackUrl"));
            s.callbackBody = asString(castMap(cb).get("callbackBody"));
        }
        Object meta = root.get("metadata");
        if (meta instanceof Map) {
            s.partSize = asLong(castMap(meta).get("part_size"), 0);
        }
        return s;
    }

    private static String enc(String s) {
        try {
            return URLEncoder.encode(s == null ? "" : s, "UTF-8");
        } catch (UnsupportedEncodingException e) {
            return "";
        }
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> castMap(Object o) {
        return (Map<String, Object>) o;
    }

    @SuppressWarnings("unchecked")
    static List<Object> castList(Object o) {
        return (List<Object>) o;
    }

    static String asString(Object o) {
        return o == null ? "" : o.toString();
    }

    static long asLong(Object o, long fallback) {
        if (o instanceof Number) {
            return ((Number) o).longValue();
        }
        if (o != null) {
            try {
                return Long.parseLong(o.toString().trim());
            } catch (Exception ignored) {
            }
        }
        return fallback;
    }

    // ------------------------------------------------------------ JSON

    /** 极简 JSON 写（Map/List/String/Number/Boolean/null）。 */
    public static String toJson(Object v) {
        StringBuilder sb = new StringBuilder();
        writeJson(sb, v);
        return sb.toString();
    }

    private static void writeJson(StringBuilder sb, Object v) {
        if (v == null) {
            sb.append("null");
        } else if (v instanceof String) {
            writeJsonString(sb, (String) v);
        } else if (v instanceof Number || v instanceof Boolean) {
            sb.append(v.toString());
        } else if (v instanceof Map) {
            sb.append('{');
            boolean first = true;
            for (Map.Entry<?, ?> e : ((Map<?, ?>) v).entrySet()) {
                if (!first) {
                    sb.append(',');
                }
                first = false;
                writeJsonString(sb, String.valueOf(e.getKey()));
                sb.append(':');
                writeJson(sb, e.getValue());
            }
            sb.append('}');
        } else if (v instanceof List) {
            sb.append('[');
            List<?> list = (List<?>) v;
            for (int i = 0; i < list.size(); i++) {
                if (i > 0) {
                    sb.append(',');
                }
                writeJson(sb, list.get(i));
            }
            sb.append(']');
        } else {
            writeJsonString(sb, v.toString());
        }
    }

    private static void writeJsonString(StringBuilder sb, String s) {
        sb.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"':
                    sb.append("\\\"");
                    break;
                case '\\':
                    sb.append("\\\\");
                    break;
                case '\n':
                    sb.append("\\n");
                    break;
                case '\r':
                    sb.append("\\r");
                    break;
                case '\t':
                    sb.append("\\t");
                    break;
                default:
                    if (c < 0x20) {
                        sb.append(String.format(Locale.US,
                                "\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
            }
        }
        sb.append('"');
    }

    /** 极简 JSON 读：解析成 Map/List/String/Long/Double/Boolean/null。 */
    public static Map<String, Object> parseObject(String text) {
        Object v = new JsonParser(text == null ? "" : text).parse();
        if (v instanceof Map) {
            return castMap(v);
        }
        return new LinkedHashMap<String, Object>();
    }

    static final class JsonParser {
        private final String s;
        private int pos;

        JsonParser(String s) {
            this.s = s;
        }

        Object parse() {
            skipWs();
            Object v = value();
            return v;
        }

        private void skipWs() {
            while (pos < s.length()) {
                char c = s.charAt(pos);
                if (c == ' ' || c == '\n' || c == '\r' || c == '\t') {
                    pos++;
                } else {
                    break;
                }
            }
        }

        private Object value() {
            skipWs();
            if (pos >= s.length()) {
                return null;
            }
            char c = s.charAt(pos);
            if (c == '{') {
                return object();
            }
            if (c == '[') {
                return array();
            }
            if (c == '"') {
                return string();
            }
            if (s.startsWith("true", pos)) {
                pos += 4;
                return Boolean.TRUE;
            }
            if (s.startsWith("false", pos)) {
                pos += 5;
                return Boolean.FALSE;
            }
            if (s.startsWith("null", pos)) {
                pos += 4;
                return null;
            }
            return number();
        }

        private Map<String, Object> object() {
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            pos++; // {
            skipWs();
            if (pos < s.length() && s.charAt(pos) == '}') {
                pos++;
                return m;
            }
            while (pos < s.length()) {
                skipWs();
                String key = string();
                skipWs();
                if (pos < s.length() && s.charAt(pos) == ':') {
                    pos++;
                }
                m.put(key, value());
                skipWs();
                if (pos < s.length() && s.charAt(pos) == ',') {
                    pos++;
                } else {
                    break;
                }
            }
            if (pos < s.length() && s.charAt(pos) == '}') {
                pos++;
            }
            return m;
        }

        private List<Object> array() {
            List<Object> list = new ArrayList<Object>();
            pos++; // [
            skipWs();
            if (pos < s.length() && s.charAt(pos) == ']') {
                pos++;
                return list;
            }
            while (pos < s.length()) {
                list.add(value());
                skipWs();
                if (pos < s.length() && s.charAt(pos) == ',') {
                    pos++;
                } else {
                    break;
                }
            }
            if (pos < s.length() && s.charAt(pos) == ']') {
                pos++;
            }
            return list;
        }

        private String string() {
            StringBuilder sb = new StringBuilder();
            if (pos < s.length() && s.charAt(pos) == '"') {
                pos++;
            }
            while (pos < s.length()) {
                char c = s.charAt(pos++);
                if (c == '"') {
                    break;
                }
                if (c == '\\' && pos < s.length()) {
                    char e = s.charAt(pos++);
                    switch (e) {
                        case 'n':
                            sb.append('\n');
                            break;
                        case 'r':
                            sb.append('\r');
                            break;
                        case 't':
                            sb.append('\t');
                            break;
                        case 'b':
                            sb.append('\b');
                            break;
                            case 'f':
                            sb.append('\f');
                            break;
                        case 'u':
                            if (pos + 4 <= s.length()) {
                                try {
                                    sb.append((char) Integer.parseInt(
                                            s.substring(pos, pos + 4), 16));
                                } catch (Exception ignored) {
                                }
                                pos += 4;
                            }
                            break;
                        default:
                            sb.append(e);
                    }
                } else {
                    sb.append(c);
                }
            }
            return sb.toString();
        }

        private Object number() {
            int start = pos;
            while (pos < s.length()
                    && "-+0123456789.eE".indexOf(s.charAt(pos)) >= 0) {
                pos++;
            }
            String n = s.substring(start, pos);
            try {
                if (n.indexOf('.') >= 0 || n.indexOf('e') >= 0
                        || n.indexOf('E') >= 0) {
                    return Double.valueOf(n);
                }
                return Long.valueOf(n);
            } catch (Exception e) {
                return null;
            }
        }
    }
}
