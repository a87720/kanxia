package com.dali.noveldownloader;

import java.io.UnsupportedEncodingException;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * 书架记录的纯逻辑（无 Android 依赖，可离线自测）：
 * 一本书一条记录，按文件 Uri/路径去重，最近阅读靠前，
 * 阅读进度（第几章 + 章内滚动 + 百分比）随记录保存。
 * 序列化为一行一本、字段 URL 编码后制表符分隔，存应用内部文件，
 * 覆盖安装不丢。
 */
public final class Shelf {

    private Shelf() {
    }

    public static final class Book {
        public String uri = "";        // SAF/MediaStore Uri（优先）
        public String path = "";       // 普通文件路径（低版本回退）
        public String title = "";
        public long addedAt = 0;       // 加入书架时间
        public long lastReadAt = 0;    // 最近阅读时间，0=未读
        public int chapterIndex = 0;   // 读到第几章（0 起）
        public int scrollY = 0;        // 章内滚动位置
        public int charOffset = 0;     // 章内字符偏移（翻页/滚动通用进度）
        public int percent = 0;        // 阅读进度百分比 0-100
        public int chapterCount = 0;   // 打开过后才知道
        public int segmentCount = 0;   // 下载时的段/项数，导入的为 0
        public long charCount = 0;
        public long fileSize = 0;
        public boolean renamed = false; // 用户手动改过书名，扫描/下载不再覆盖

        /** 去重键：同一文件只建一条记录。 */
        public String key() {
            return uri.length() > 0 ? "u:" + uri : "p:" + path;
        }

        public boolean started() {
            return lastReadAt > 0;
        }
    }

    /**
     * 加入或更新一本书：同文件已在架上时更新书名/大小/段数，
     * 保留原加入时间和阅读进度，不重复建条目。返回架上的那条记录。
     */
    public static Book upsert(List<Book> books, Book incoming) {
        for (int i = 0; i < books.size(); i++) {
            Book old = books.get(i);
            if (old.key().equals(incoming.key())) {
                if (!old.renamed && incoming.title.length() > 0) {
                    old.title = incoming.title;
                }
                if (incoming.fileSize > 0) {
                    old.fileSize = incoming.fileSize;
                }
                if (incoming.segmentCount > 0) {
                    old.segmentCount = incoming.segmentCount;
                }
                if (incoming.charCount > 0) {
                    old.charCount = incoming.charCount;
                }
                if (incoming.chapterCount > 0) {
                    old.chapterCount = incoming.chapterCount;
                }
                if (old.addedAt == 0) {
                    old.addedAt = incoming.addedAt;
                }
                return old;
            }
        }
        books.add(incoming);
        return incoming;
    }

    public static boolean remove(List<Book> books, Book target) {
        for (int i = 0; i < books.size(); i++) {
            if (books.get(i).key().equals(target.key())) {
                books.remove(i);
                return true;
            }
        }
        return false;
    }

    /** 最近阅读靠前；没读过的按加入时间，新的靠前。 */
    public static void sort(List<Book> books) {
        Collections.sort(books, new Comparator<Book>() {
            @Override
            public int compare(Book a, Book b) {
                long ra = a.lastReadAt > 0 ? a.lastReadAt : a.addedAt;
                long rb = b.lastReadAt > 0 ? b.lastReadAt : b.addedAt;
                if (ra != rb) {
                    return ra > rb ? -1 : 1;
                }
                return a.title.compareTo(b.title);
            }
        });
    }

    /** 进度百分比：第几章 + 章内滚动比例，折算到全书。 */
    public static int percentOf(int chapterIndex, int chapterCount,
                                double scrollFraction) {
        if (chapterCount <= 0) {
            return 0;
        }
        double f = scrollFraction;
        if (f < 0) {
            f = 0;
        }
        if (f > 1) {
            f = 1;
        }
        int idx = chapterIndex;
        if (idx < 0) {
            idx = 0;
        }
        if (idx >= chapterCount) {
            idx = chapterCount - 1;
            f = 1;
        }
        int pct = (int) Math.round((idx + f) * 100.0 / chapterCount);
        if (pct < 0) {
            pct = 0;
        }
        if (pct > 100) {
            pct = 100;
        }
        return pct;
    }

    // ------------------------------------------------------------ 序列化

    public static String encode(List<Book> books) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < books.size(); i++) {
            Book b = books.get(i);
            sb.append(enc(b.uri)).append('\t')
                    .append(enc(b.path)).append('\t')
                    .append(enc(b.title)).append('\t')
                    .append(b.addedAt).append('\t')
                    .append(b.lastReadAt).append('\t')
                    .append(b.chapterIndex).append('\t')
                    .append(b.scrollY).append('\t')
                    .append(b.percent).append('\t')
                    .append(b.chapterCount).append('\t')
                    .append(b.segmentCount).append('\t')
                    .append(b.charCount).append('\t')
                    .append(b.fileSize).append('\t')
                    .append(b.charOffset).append('\t')
                    .append(b.renamed ? 1 : 0).append('\n');
        }
        return sb.toString();
    }

    public static List<Book> decode(String text) {
        List<Book> out = new ArrayList<Book>();
        if (text == null) {
            return out;
        }
        String[] lines = text.split("\n");
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].trim();
            if (line.length() == 0) {
                continue;
            }
            String[] f = line.split("\t", -1);
            if (f.length < 3) {
                continue;
            }
            Book b = new Book();
            b.uri = dec(f[0]);
            b.path = dec(f[1]);
            b.title = dec(f[2]);
            b.addedAt = parseLong(f, 3);
            b.lastReadAt = parseLong(f, 4);
            b.chapterIndex = (int) parseLong(f, 5);
            b.scrollY = (int) parseLong(f, 6);
            b.percent = (int) parseLong(f, 7);
            b.chapterCount = (int) parseLong(f, 8);
            b.segmentCount = (int) parseLong(f, 9);
            b.charCount = parseLong(f, 10);
            b.fileSize = parseLong(f, 11);
            b.charOffset = (int) parseLong(f, 12); // 旧记录无此字段=0
            b.renamed = parseLong(f, 13) != 0;
            if (b.uri.length() == 0 && b.path.length() == 0) {
                continue;
            }
            upsert(out, b);
        }
        sort(out);
        return out;
    }

    private static long parseLong(String[] f, int i) {
        if (i >= f.length) {
            return 0;
        }
        try {
            return Long.parseLong(f[i].trim());
        } catch (Exception e) {
            return 0;
        }
    }

    private static String enc(String s) {
        try {
            return URLEncoder.encode(s == null ? "" : s, "UTF-8");
        } catch (UnsupportedEncodingException e) {
            return "";
        }
    }

    private static String dec(String s) {
        try {
            return URLDecoder.decode(s == null ? "" : s, "UTF-8");
        } catch (Exception e) {
            return s == null ? "" : s;
        }
    }
}
