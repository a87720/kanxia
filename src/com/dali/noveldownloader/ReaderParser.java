package com.dali.noveldownloader;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * 阅读器拆章（纯逻辑，可离线自测）：按章节标题行
 * （第X章/节/回、序章、番外、Chapter N、段标题「书名（1-3）」等）
 * 把 txt 拆成一章一页；没有标题的按固定字数在段落边界切段。
 * 只渲染当前章，大文件不把全书塞进一个 TextView。
 */
public final class ReaderParser {

    private ReaderParser() {
    }

    public static final class Chapter {
        public String title = "";
        public String body = "";

        public Chapter(String title, String body) {
            this.title = title;
            this.body = body;
        }
    }

    private static final int CHUNK_CHARS = 6000;

    private static final Pattern HEADING = Pattern.compile(
            "^(序章|楔子|引子|尾声|后记|番外.*"
                    + "|第\\s*[0-9零一二三四五六七八九十百千两万]+\\s*[章节回卷集部篇].*"
                    + "|[Cc]hapter\\s+\\d+.*)$");

    // 段标题行，如「某书名（16-18）」「某书名 (1-3) 作者：FL」
    private static final Pattern SEGMENT_HEADING = Pattern.compile(
            "^[^。！？]{2,60}[（(]\\s*\\d+\\s*[-—~～]\\s*\\d+\\s*[）)].{0,20}$");

    public static boolean isHeadingLine(String line) {
        if (line == null) {
            return false;
        }
        String t = line.trim();
        if (t.length() < 2 || t.length() > 70) {
            return false;
        }
        // 正文句子不算标题：「第二章正文。」这类以句号结尾的行排除
        if (t.contains("。") || t.contains("！") || t.contains("？")) {
            return false;
        }
        return HEADING.matcher(t).matches()
                || SEGMENT_HEADING.matcher(t).matches();
    }

    /**
     * 拆章。bookTitle 是书名（txt 第一行常是书名），
     * 开头与书名相同的一行不算正文。
     */
    public static List<Chapter> split(String text, String bookTitle) {
        List<Chapter> out = new ArrayList<Chapter>();
        String body = text == null ? "" : text;
        if (body.startsWith("\uFEFF")) {
            body = body.substring(1);
        }
        body = body.replace("\r\n", "\n").replace('\r', '\n');

        String[] lines = body.split("\n", -1);
        List<Integer> headingAt = new ArrayList<Integer>();
        for (int i = 0; i < lines.length; i++) {
            if (isHeadingLine(lines[i])) {
                headingAt.add(i);
            }
        }

        if (headingAt.size() >= 2
                || (headingAt.size() == 1 && body.length() > CHUNK_CHARS)) {
            int first = headingAt.get(0);
            String preamble = joinLines(lines, 0, first).trim();
            preamble = stripBookTitleLine(preamble, bookTitle);
            if (preamble.length() >= 100) {
                out.add(new Chapter("开头", preamble));
            }
            for (int h = 0; h < headingAt.size(); h++) {
                int start = headingAt.get(h);
                int end = h + 1 < headingAt.size()
                        ? headingAt.get(h + 1) : lines.length;
                String title = lines[start].trim();
                String chapterBody = joinLines(lines, start + 1, end).trim();
                out.add(new Chapter(title, chapterBody));
            }
            return out;
        }

        // 没有（足够）章节标题：按段落累积固定字数切段
        String cleaned = stripBookTitleLine(body.trim(), bookTitle);
        if (cleaned.length() == 0) {
            out.add(new Chapter("正文", ""));
            return out;
        }
        String[] paras = cleaned.split("\n\\s*\n");
        StringBuilder cur = new StringBuilder();
        int part = 1;
        for (int i = 0; i < paras.length; i++) {
            String p = paras[i].trim();
            if (p.length() == 0) {
                continue;
            }
            if (cur.length() > 0 && cur.length() + p.length() > CHUNK_CHARS) {
                out.add(new Chapter("第" + part + "部分", cur.toString().trim()));
                part++;
                cur.setLength(0);
            }
            if (cur.length() > 0) {
                cur.append("\n\n");
            }
            cur.append(p);
            // 单段超长（整段没空行）时硬切，避免一页塞几十万字
            while (cur.length() > CHUNK_CHARS * 2) {
                String all = cur.toString();
                int cut = all.lastIndexOf('\n', CHUNK_CHARS);
                if (cut < CHUNK_CHARS / 2) {
                    cut = CHUNK_CHARS;
                }
                out.add(new Chapter("第" + part + "部分",
                        all.substring(0, cut).trim()));
                part++;
                cur.setLength(0);
                cur.append(all.substring(cut).trim());
            }
        }
        if (cur.length() > 0 || out.isEmpty()) {
            out.add(new Chapter(out.isEmpty() && part == 1
                    ? "正文" : "第" + part + "部分", cur.toString().trim()));
        }
        return out;
    }

    private static String joinLines(String[] lines, int from, int to) {
        StringBuilder sb = new StringBuilder();
        for (int i = from; i < to && i < lines.length; i++) {
            if (sb.length() > 0) {
                sb.append('\n');
            }
            sb.append(lines[i]);
        }
        return sb.toString();
    }

    private static String stripBookTitleLine(String text, String bookTitle) {
        if (text == null || bookTitle == null || bookTitle.trim().length() == 0) {
            return text == null ? "" : text;
        }
        String t = text.trim();
        String title = bookTitle.trim();
        if (t.equals(title)) {
            return "";
        }
        if (t.startsWith(title)) {
            String rest = t.substring(title.length());
            if (rest.startsWith("\n") || rest.startsWith(" ")) {
                return rest.trim();
            }
        }
        return t;
    }
}
