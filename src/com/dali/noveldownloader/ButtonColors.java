package com.dali.noveldownloader;

/**
 * 全 app 按钮统一色（纯逻辑，无 Android 依赖，可离线自测）：
 * 全部按键色块统一成图标背景色 #FFD800（黄底）+ 黑色粗体字，
 * 与图标黄底黑剪影同一套风格；书架海报撞色封面不受影响。
 * 深浅模式下色块与黑字不变，禁用态变灰、文字变淡。
 */
public final class ButtonColors {

    private ButtonColors() {
    }

    /** 全部按钮统一色块：图标背景黄。 */
    public static final int BLOCK = 0xFFFFD800;
    /** 按下态：同色压暗。 */
    public static final int PRESSED = 0xFFE6C200;
    /** 色块内统一文字色：黑（与图标剪影同色）。 */
    public static final int TEXT = 0xFF1A1A1A;
    /** 禁用态文字：黑字变淡。 */
    public static final int TEXT_DISABLED = 0xFF777777;
    /** 禁用态色块（浅色模式）：灰。 */
    public static final int BG_DISABLED_LIGHT = 0xFFD8DCE2;
    /** 禁用态色块（深色模式）：深灰。 */
    public static final int BG_DISABLED_DARK = 0xFF3A3A3A;

    public static int count() {
        return 1;
    }

    /** 全部按钮同一色，序号只为兼容旧调用保留。 */
    public static int colorAt(int index) {
        return BLOCK;
    }

    /** 按下态：图标黄压暗，仍是纯色扁平。 */
    public static int pressedColor(int color) {
        return PRESSED;
    }

    public static int disabledBg(boolean dark) {
        return dark ? BG_DISABLED_DARK : BG_DISABLED_LIGHT;
    }
}
