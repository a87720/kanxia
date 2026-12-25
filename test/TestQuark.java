import com.dali.noveldownloader.QuarkSync;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 夸克同步纯逻辑自测：假数据跑协议构造/解析/跳过判断/完整上传流程。 */
public class TestQuark {
    static int pass = 0;
    static int fail = 0;

    static void check(String name, boolean ok) {
        if (ok) {
            pass++;
        } else {
            fail++;
            System.out.println("FAIL: " + name);
        }
    }

    static QuarkSync.Entry entry(String name, boolean dir, long size) {
        QuarkSync.Entry e = new QuarkSync.Entry();
        e.name = name;
        e.dir = dir;
        e.size = size;
        e.fid = "fid-" + name;
        return e;
    }

    /** 记录请求的假传输层，按 URL 返回预置响应。 */
    static class FakeTransport implements QuarkSync.Transport {
        List<String> calls = new ArrayList<String>();
        Map<String, String> bodies = new HashMap<String, String>();
        boolean hashFinish = false;

        public QuarkSync.Resp request(String method, String url,
                Map<String, String> headers, byte[] body) {
            calls.add(method + " " + url);
            bodies.put(method + " " + url,
                    body == null ? "" : new String(body,
                            java.nio.charset.Charset.forName("UTF-8")));
            QuarkSync.Resp r = new QuarkSync.Resp();
            r.status = 200;
            if (url.contains("/file/upload/pre")) {
                r.body = "{\"code\":0,\"data\":{\"task_id\":\"t1\","
                        + "\"finish\":false,\"upload_id\":\"up1\","
                        + "\"obj_key\":\"obj/key.txt\","
                        + "\"upload_url\":\"https://oss-cn.example.com\","
                        + "\"bucket\":\"bk\",\"auth_info\":\"ai\","
                        + "\"callback\":{\"callbackUrl\":\"https://cb\","
                        + "\"callbackBody\":\"a=b\"}},"
                        + "\"metadata\":{\"part_size\":262144}}";
            } else if (url.contains("/file/update/hash")) {
                r.body = "{\"code\":0,\"data\":{\"finish\":"
                        + hashFinish + "}}";
            } else if (url.contains("/file/upload/auth")) {
                r.body = "{\"code\":0,\"data\":{\"auth_key\":\"OSS sig\"}}";
            } else if (url.contains("partNumber=")) {
                r.headers.put("ETag", Arrays.asList("\"etag1\""));
                r.body = "";
            } else if (url.contains("uploadId=")) {
                r.body = "";
            } else if (url.contains("/file/upload/finish")) {
                r.body = "{\"code\":0,\"data\":{}}";
            } else if (url.contains("/file/sort")) {
                r.body = "{\"code\":0,\"data\":{\"list\":["
                        + "{\"fid\":\"d1\",\"file_name\":\"小说\","
                        + "\"dir\":true,\"size\":0},"
                        + "{\"fid\":\"f1\",\"file_name\":\"旧书.txt\","
                        + "\"dir\":false,\"size\":123}]},"
                        + "\"metadata\":{\"_total\":2}}";
            } else if (url.contains("/account/info")) {
                r.body = "{\"code\":0,\"data\":{\"nickname\":\"用户\"}}";
            } else if (url.endsWith("/file?pr=ucpro&fr=pc")) {
                r.body = "{\"code\":0,\"data\":{\"fid\":\"newdir\"}}";
            } else {
                r.body = "{\"code\":0,\"data\":{}}";
            }
            return r;
        }
    }

    public static void main(String[] args) throws Exception {
        // 路径拼接
        check("joinPath root", QuarkSync.joinPath(null).equals("夸克网盘"));
        check("joinPath nested", QuarkSync.joinPath(
                Arrays.asList("小说", "18禁书"))
                .equals("夸克网盘 / 小说 / 18禁书"));

        // 跳过判断
        List<QuarkSync.Entry> existing = Arrays.asList(
                entry("书.txt", false, 100), entry("目录", true, 0));
        check("decide skip same size", QuarkSync.decide(existing,
                "书.txt", 100) == QuarkSync.DECIDE_SKIP);
        check("decide rename diff size", QuarkSync.decide(existing,
                "书.txt", 101) == QuarkSync.DECIDE_RENAME);
        check("decide upload new", QuarkSync.decide(existing,
                "新书.txt", 5) == QuarkSync.DECIDE_UPLOAD);
        check("renamedName", QuarkSync.renamedName(existing, "书.txt")
                .equals("书 (1).txt"));
        List<QuarkSync.Entry> clash = Arrays.asList(
                entry("书.txt", false, 1), entry("书 (1).txt", false, 1));
        check("renamedName increments",
                QuarkSync.renamedName(clash, "书.txt").equals("书 (2).txt"));

        // 分片
        QuarkSync.Session s = new QuarkSync.Session();
        s.bucket = "bk";
        s.objKey = "obj/key.txt";
        s.uploadId = "up1";
        s.uploadUrl = "https://oss-cn.example.com/";
        check("ossUrl", QuarkSync.ossUrl(s)
                .equals("https://bk.oss-cn.example.com/obj/key.txt"));
        check("partSize default", QuarkSync.partSizeOf(s)
                == 4L * 1024 * 1024);
        s.partSize = 100;
        check("partSize floor", QuarkSync.partSizeOf(s) == 256L * 1024);
        check("partCount", QuarkSync.partCount(10, 4) == 3
                && QuarkSync.partCount(0, 4) == 1);
        String meta = QuarkSync.partAuthMeta(s, 2, "text/plain",
                "Wed, 25 Dec 2026 10:00:00 GMT");
        check("partAuthMeta shape", meta.startsWith("PUT\n\ntext/plain\n")
                && meta.endsWith("/bk/obj/key.txt?partNumber=2"
                        + "&uploadId=up1"));
        String xml = QuarkSync.commitXml(Arrays.asList("e1", "e2"));
        check("commitXml", xml.contains("<PartNumber>2</PartNumber>")
                && xml.contains("<ETag>\"e1\"</ETag>"));
        check("httpDate", QuarkSync.httpDate(0)
                .equals("Thu, 01 Jan 1970 00:00:00 GMT"));

        // Cookie 合并
        check("hasLoginCookie", QuarkSync.hasLoginCookie("__pus=x; a=b")
                && !QuarkSync.hasLoginCookie("a=b"));
        String merged = QuarkSync.mergeSetCookies("__pus=old; a=1",
                Arrays.asList("__puus=new; Path=/; HttpOnly",
                        "a=2; Path=/"));
        check("mergeSetCookies", merged.contains("__pus=old")
                && merged.contains("__puus=new") && merged.contains("a=2")
                && !merged.contains("a=1"));
        check("removeCookieKey", !QuarkSync.removeCookieKey(
                "__pus=x; __puus=y", "__puus").contains("__puus"));

        // JSON 往返与响应解析
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("file_name", "书\"名.txt");
        m.put("size", 123L);
        m.put("dir_init_lock", Boolean.FALSE);
        String json = QuarkSync.toJson(m);
        Map<String, Object> back = QuarkSync.parseObject(json);
        check("json roundtrip", "书\"名.txt".equals(back.get("file_name"))
                && ((Number) back.get("size")).longValue() == 123
                && Boolean.FALSE.equals(back.get("dir_init_lock")));
        Map<String, Object> pre = QuarkSync.parseObject(
                "{\"code\":0,\"data\":{\"task_id\":\"t\","
                        + "\"callback\":{\"callbackUrl\":\"u\","
                        + "\"callbackBody\":\"b\"}},"
                        + "\"metadata\":{\"part_size\":1048576}}");
        QuarkSync.Session ps = QuarkSync.sessionFromJson(pre);
        check("session parse", ps.taskId.equals("t")
                && ps.callbackUrl.equals("u") && ps.partSize == 1048576);

        // 完整上传流程（假传输）：pre -> hash -> auth+PUT -> commit -> finish
        FakeTransport ft = new FakeTransport();
        QuarkSync.Client client = new QuarkSync.Client(ft, "__pus=x");
        byte[] data = "hello quark".getBytes("UTF-8");
        final long[] prog = {-1};
        client.upload("dirfid", "书.txt", data,
                new QuarkSync.Progress() {
                    public void onProgress(long sent, long total) {
                        prog[0] = sent;
                    }
                });
        check("upload progress full", prog[0] == data.length);
        String calls = ft.calls.toString();
        check("upload flow order",
                calls.indexOf("upload/pre") < calls.indexOf("update/hash")
                        && calls.indexOf("update/hash")
                                < calls.indexOf("partNumber=")
                        && calls.indexOf("partNumber=")
                                < calls.indexOf("upload/finish"));
        String preBody = "";
        for (Map.Entry<String, String> e : ft.bodies.entrySet()) {
            if (e.getKey().contains("upload/pre")) {
                preBody = e.getValue();
            }
        }
        check("pre body params", preBody.contains("\"pdir_fid\":\"dirfid\"")
                && preBody.contains("\"file_name\":\"书.txt\"")
                && preBody.contains("\"size\":11"));

        // 秒传命中：hash finish 后不再 PUT
        FakeTransport ft2 = new FakeTransport();
        ft2.hashFinish = true;
        new QuarkSync.Client(ft2, "__pus=x")
                .upload("d", "书.txt", data, null);
        check("hash finish skips PUT",
                !ft2.calls.toString().contains("partNumber="));

        // 列目录/建目录/用户信息
        FakeTransport ft3 = new FakeTransport();
        QuarkSync.Client c3 = new QuarkSync.Client(ft3, "__pus=x");
        List<QuarkSync.Entry> list = c3.listFiles("0");
        check("listFiles parse", list.size() == 2 && list.get(0).dir
                && list.get(1).size == 123);
        check("createFolder", c3.createFolder("0", "小说")
                .equals("newdir"));
        check("userName", c3.userName().equals("用户"));

        // v2.7 登录页：桌面 UA 与下载落地页拦截
        check("desktop UA", QuarkSync.isDesktopUserAgent(
                QuarkSync.DESKTOP_UA));
        check("mobile UA not desktop", !QuarkSync.isDesktopUserAgent(
                "Mozilla/5.0 (Linux; Android 13) Mobile Safari/537.36"));
        check("allow pan root", !QuarkSync.shouldBlockLoginNavigation(
                "https://pan.quark.cn/"));
        check("allow pan list", !QuarkSync.shouldBlockLoginNavigation(
                "https://pan.quark.cn/list#/list/all/0"));
        check("allow account login",
                !QuarkSync.shouldBlockLoginNavigation(
                        "https://account.quark.cn/login"));
        check("block download landing",
                QuarkSync.shouldBlockLoginNavigation(
                        "https://www.quark.cn/download"));
        check("block apk", QuarkSync.shouldBlockLoginNavigation(
                "https://example.com/quark.apk"));
        check("block play store", QuarkSync.shouldBlockLoginNavigation(
                "https://play.google.com/store/apps/details?id=x"));
        check("block market intent",
                QuarkSync.shouldBlockLoginNavigation(
                        "market://details?id=com.quark.browser"));
        check("block app intent", QuarkSync.shouldBlockLoginNavigation(
                "intent://open#Intent;scheme=quark;end"));
        check("allow about blank", !QuarkSync.shouldBlockLoginNavigation(
                "about:blank"));
        check("allow null url", !QuarkSync.shouldBlockLoginNavigation(null));

        System.out.println("TestQuark " + pass + "/" + (pass + fail));
        if (fail > 0) {
            System.exit(1);
        }
    }
}
