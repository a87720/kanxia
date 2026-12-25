import com.dali.noveldownloader.ButtonColors;
import com.dali.noveldownloader.CoverColors;
import com.dali.noveldownloader.ReaderParser;
import com.dali.noveldownloader.Shelf;

import java.util.ArrayList;
import java.util.List;

/** v1.9 书架 + 阅读器拆章离线自测。 */
public class TestShelfReader {

    private static int passed = 0;

    private static void check(boolean cond, String name) {
        if (!cond) {
            throw new AssertionError("失败：" + name);
        }
        passed++;
        System.out.println("ok - " + name);
    }

    private static Shelf.Book book(String uri, String title,
                                   long added, long read) {
        Shelf.Book b = new Shelf.Book();
        b.uri = uri;
        b.title = title;
        b.addedAt = added;
        b.lastReadAt = read;
        return b;
    }

    public static void main(String[] args) {
        // ---- 拆章：有章节标题 ----
        String txt = "某本书\n\n"
                + "第一章 开始\n这是第一章正文。\n第二段。\n\n\n"
                + "第二章 继续\n第二章正文。\n\n\n"
                + "第十六章 标题在这里\n第十六章正文。\n";
        List<ReaderParser.Chapter> chs = ReaderParser.split(txt, "某本书");
        check(chs.size() == 3, "按第X章拆成3章，实际" + chs.size());
        check(chs.get(0).title.equals("第一章 开始"), "第一章标题");
        check(chs.get(0).body.contains("第一章正文")
                && !chs.get(0).body.contains("第二章正文"), "第一章正文不串章");
        check(chs.get(2).title.startsWith("第十六章"), "中文数字章号标题");

        // 段标题 + 段内章标题（下载合并的 txt 形态）
        String seg = "某书：副标题\n\n"
                + "某书：副标题（1-3）\n第一章 甲\n正文甲。\n\n第二章 乙\n正文乙。\n\n\n"
                + "某书：副标题（4-5）\n第四章 丁\n正文丁。\n";
        List<ReaderParser.Chapter> segChs =
                ReaderParser.split(seg, "某书：副标题");
        check(segChs.size() >= 3, "段标题+章标题能拆，实际" + segChs.size());
        boolean hasCh4 = false;
        for (ReaderParser.Chapter c : segChs) {
            if (c.title.startsWith("第四章")) {
                hasCh4 = true;
            }
        }
        check(hasCh4, "目录含第四章");

        // ---- 拆章：无标题切段 ----
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 40; i++) {
            sb.append("这是没有章节标题的一段文字，编号").append(i)
                    .append("。").append("内容内容内容。".repeat(30))
                    .append("\n\n");
        }
        List<ReaderParser.Chapter> parts =
                ReaderParser.split(sb.toString(), "无题书");
        check(parts.size() >= 2, "无标题按字数切多段，实际" + parts.size());
        check(parts.get(0).title.contains("部分"), "切段标题为第N部分");
        check(parts.get(0).body.length() <= 13000, "单段不太长");

        // 空文本不崩
        check(ReaderParser.split("", "x").size() == 1, "空文本一章兜底");
        check(!ReaderParser.isHeadingLine("他说第一章的故事很长很长，"
                + "然后继续讲下去没有停下来的意思了。"), "正文句子不误认标题");

        // ---- 书架去重/排序/进度 ----
        List<Shelf.Book> books = new ArrayList<Shelf.Book>();
        Shelf.Book a = book("content://x/1", "甲书", 1000, 0);
        a.percent = 40;
        a.chapterIndex = 3;
        Shelf.upsert(books, a);
        Shelf.Book a2 = book("content://x/1", "甲书", 2000, 0);
        a2.fileSize = 12345;
        a2.segmentCount = 8;
        Shelf.Book merged = Shelf.upsert(books, a2);
        check(books.size() == 1, "同文件去重不重复建条目");
        check(merged.percent == 40 && merged.chapterIndex == 3,
                "更新时保留阅读进度");
        check(merged.fileSize == 12345 && merged.segmentCount == 8,
                "更新时刷新大小与段数");
        check(merged.addedAt == 1000, "更新时保留原加入时间");

        Shelf.upsert(books, book("content://x/2", "乙书", 3000, 0));
        Shelf.upsert(books, book("content://x/3", "丙书", 500, 9000));
        Shelf.sort(books);
        check(books.get(0).title.equals("丙书"), "最近阅读靠前");
        check(books.get(1).title.equals("乙书"), "未读按加入时间新靠前");

        check(Shelf.percentOf(0, 10, 0) == 0, "进度0%");
        check(Shelf.percentOf(4, 10, 0.5) == 45, "进度45%");
        check(Shelf.percentOf(9, 10, 1) == 100, "进度100%");
        check(Shelf.percentOf(99, 10, 0) == 100, "越界章号钳制");

        // 序列化往返（书名带空格/制表符也不坏）
        books.get(0).title = "丙 书\t特别版";
        books.get(0).scrollY = 777;
        books.get(0).charOffset = 12345;
        String encoded = Shelf.encode(books);
        List<Shelf.Book> back = Shelf.decode(encoded);
        check(back.size() == 3, "序列化往返条数");
        boolean found = false;
        for (Shelf.Book b : back) {
            if (b.title.equals("丙 书\t特别版") && b.scrollY == 777 && b.charOffset == 12345
                    && b.lastReadAt == 9000) {
                found = true;
            }
        }
        check(found, "序列化往返字段完整");
        check(Shelf.decode("").isEmpty(), "空记录解码为空架");
        // 旧版记录（无 charOffset 字段）仍能解码
        String legacy = "content%3A%2F%2Fx%2F9\t\t"
                + "%E6%97%A7%E4%B9%A6\t1000\t2000\t1\t555\t10\t8"
                + "\t0\t0\t999\n";
        java.util.List<Shelf.Book> legacyBack = Shelf.decode(legacy);
        check(legacyBack.size() == 1 && legacyBack.get(0).scrollY == 555
                && legacyBack.get(0).charOffset == 0,
                "旧版书架记录兼容解码");
        check(Shelf.remove(back, back.get(0)) && back.size() == 2,
                "移出书架");

        // ---- 封面撞色：8 种海报组合、同名同组合、相邻不重复 ----
        check(CoverColors.comboCount() == 8, "封面共 8 种撞色组合");
        check(CoverColors.comboFor("某本书")
                == CoverColors.comboFor(" 某本书 "),
                "封面同名同组合（忽略首尾空白）");
        check(CoverColors.comboFor("某本书")
                == CoverColors.comboFor("某本书"), "封面组合稳定");
        // 7 种海报组合色号逐一核对（上底色/下圆弧色）
        int[][] poster = {
                {0xFFBEF705, 0xFF754AFE}, {0xFFE7F1F9, 0xFFFEC600},
                {0xFFFFE101, 0xFFFEA832}, {0xFFFF5200, 0xFF0930E7},
                {0xFF00FFF9, 0xFFFFE024}, {0xFF5E32FE, 0xFFCEF846},
                {0xFF0004FF, 0xFFFFE101}};
        boolean posterOk = true;
        for (int i = 0; i < poster.length; i++) {
            if (CoverColors.topColor(i) != poster[i][0]
                    || CoverColors.arcColor(i) != poster[i][1]) {
                posterOk = false;
            }
        }
        check(posterOk, "前 7 种组合与海报色号一致");
        check(CoverColors.topColor(7) == 0xFFFF2079
                && CoverColors.arcColor(7) == 0xFF00E65C,
                "第 8 种补玫红底/亮绿圆弧");
        // 书名文字色：浅底黑字、深底（紫/蓝/玫红）白字
        boolean textOk = true;
        for (int i = 0; i < 8; i++) {
            int expect = i >= 5 ? 0xFFFFFFFF : 0xFF1A1A1A;
            if (CoverColors.textColor(i) != expect) {
                textOk = false;
            }
        }
        check(textOk, "封面书名文字色浅底黑/深底白");
        String[] names = {"甲书", "乙书", "丙书", "丁书", "戊书",
                "己书", "庚书", "辛书", "壬书", "癸书",
                "藏地密码", "别样江湖", "女绿的路途", "合租生活",
                "隐秘的共鸣", "我的丝袜", "和女友闺蜜合租", "斗破苍穹",
                "凡人修仙传", "诡秘之主"};
        java.util.Set<Integer> used = new java.util.HashSet<Integer>();
        boolean inRange = true;
        for (int i = 0; i < names.length; i++) {
            int c = CoverColors.comboFor(names[i]);
            if (c < 0 || c >= 8) {
                inRange = false;
            }
            used.add(c);
        }
        check(inRange, "封面组合下标在 0-7");
        check(used.size() >= 6,
                "不同书名组合分布广，实际用到" + used.size() + "/8 种");
        int own = CoverColors.comboFor("甲书");
        check(CoverColors.adjustedCombo("甲书", own) == (own + 1) % 8,
                "相邻同一组合顺延下一种");
        check(CoverColors.adjustedCombo("甲书", -1) == own,
                "无前一本时不顺延");
        check(CoverColors.adjustedCombo("甲书", (own + 1) % 8) == own,
                "相邻不同组合不顺延");

        // ---- 按钮统一色：全部图标黄 #FFD800 + 黑字 ----
        check(ButtonColors.count() == 1, "按钮只有一种统一色");
        check(ButtonColors.BLOCK == 0xFFFFD800,
                "按钮色块统一图标背景黄 #FFD800");
        check(ButtonColors.TEXT == 0xFF1A1A1A, "按钮文字统一黑");
        boolean allSame = true;
        for (int i = -20; i < 40; i++) {
            if (ButtonColors.colorAt(i) != 0xFFFFD800) {
                allSame = false;
            }
        }
        check(allSame, "任意序号按钮都是图标黄（相邻同色不凌乱）");
        // 黑字对比：黄底相对亮度足够高
        int c = ButtonColors.BLOCK;
        double lum = 0.2126 * Math.pow(((c >> 16) & 0xFF) / 255.0, 2.2)
                + 0.7152 * Math.pow(((c >> 8) & 0xFF) / 255.0, 2.2)
                + 0.0722 * Math.pow((c & 0xFF) / 255.0, 2.2);
        check(lum > 0.5, "图标黄底黑字对比充足");
        check(ButtonColors.pressedColor(ButtonColors.BLOCK)
                == 0xFFE6C200,
                "按钮按下态图标黄压暗 #E6C200");
        check(ButtonColors.disabledBg(false)
                != ButtonColors.disabledBg(true),
                "禁用态浅/深灰区分");

        System.out.println("TestShelfReader: " + passed + "/" + passed + " 通过");
    }
}
