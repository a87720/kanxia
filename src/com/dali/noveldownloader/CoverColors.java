package com.dali.noveldownloader;

/**
 * 书架封面配色（纯逻辑，无 Android 依赖，可离线自测）：
 * 「高饱和撞色」海报样式，固定 8 种组合（上底色 / 下圆弧色），
 * 前 7 种取自用户发的海报图，第 8 种同风格补齐
 * （玫红底 #FF2079 / 亮绿圆弧 #00E65C）。
 * 每本书按书名稳定哈希选一种组合，同书同组合；
 * 相邻书撞同一组合时顺延下一种。书名文字色随组合固定：
 * 浅底黑字、深底（紫/蓝/玫红底）白字。
 * 深色模式下封面配色不变（海报色本身够亮）。
 */
public final class CoverColors {

    private CoverColors() {
    }

    /** 8 种撞色组合：{上底色, 下圆弧色, 书名文字色}，ARGB。 */
    private static final int[][] COMBOS = {
            {0xFFBEF705, 0xFF754AFE, 0xFF1A1A1A}, // 荧光绿 / 紫，黑字
            {0xFFE7F1F9, 0xFFFEC600, 0xFF1A1A1A}, // 浅蓝白 / 金黄，黑字
            {0xFFFFE101, 0xFFFEA832, 0xFF1A1A1A}, // 亮黄 / 橙，黑字
            {0xFFFF5200, 0xFF0930E7, 0xFF1A1A1A}, // 橙红 / 宝蓝，黑字
            {0xFF00FFF9, 0xFFFFE024, 0xFF1A1A1A}, // 青 / 亮黄，黑字
            {0xFF5E32FE, 0xFFCEF846, 0xFFFFFFFF}, // 紫 / 黄绿，白字
            {0xFF0004FF, 0xFFFFE101, 0xFFFFFFFF}, // 纯蓝 / 亮黄，白字
            {0xFFFF2079, 0xFF00E65C, 0xFFFFFFFF}, // 补：玫红 / 亮绿，白字
    };

    public static int comboCount() {
        return COMBOS.length;
    }

    private static int hash(String title) {
        String s = title == null ? "" : title.trim().toLowerCase();
        int h = 0x811c9dc5;
        for (int i = 0; i < s.length(); i++) {
            h ^= s.charAt(i);
            h *= 0x01000193;
        }
        // 混洗，避免相近书名哈希扎堆、组合分布不均
        h ^= h >>> 16;
        h *= 0x7feb352d;
        h ^= h >>> 15;
        h *= 0x846ca68b;
        h ^= h >>> 16;
        return h;
    }

    /** 书名 -> 组合下标 0-7（稳定，忽略首尾空白与大小写）。 */
    public static int comboFor(String title) {
        int h = hash(title) % COMBOS.length;
        return h < 0 ? h + COMBOS.length : h;
    }

    /**
     * 相邻避撞：与前一本同一组合时顺延下一种，
     * prevCombo 传 -1 表示没有前一本。
     */
    public static int adjustedCombo(String title, int prevCombo) {
        int combo = comboFor(title);
        if (combo == prevCombo) {
            combo = (combo + 1) % COMBOS.length;
        }
        return combo;
    }

    /** 上部底色。 */
    public static int topColor(int combo) {
        return COMBOS[normalize(combo)][0];
    }

    /** 下部圆弧撞色。 */
    public static int arcColor(int combo) {
        return COMBOS[normalize(combo)][1];
    }

    /** 书名文字色：浅底近黑、深底白。 */
    public static int textColor(int combo) {
        return COMBOS[normalize(combo)][2];
    }

    private static int normalize(int combo) {
        int c = combo % COMBOS.length;
        return c < 0 ? c + COMBOS.length : c;
    }
}
