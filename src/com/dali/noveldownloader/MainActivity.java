package com.dali.noveldownloader;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.content.UriPermission;
import android.database.Cursor;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import android.os.PowerManager;
import android.provider.DocumentsContract;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.text.Editable;
import android.text.InputType;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextWatcher;
import android.text.Spannable;
import android.text.SpannableStringBuilder;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.AdapterView;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import android.webkit.CookieManager;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.URLDecoder;
import java.security.MessageDigest;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Locale;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.HashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 小说下载 v2.2：日志全屏页整屏滑动；阅读沉浸式满屏变色、
 * 点中间呼出顶/底栏；翻页按 StaticLayout 真实度量切页不切字；
 * 图标换高饱和多巴胺渐变书+下载箭头。
 * 此前 v2.1：多巴胺扁平界面，底部图标导航（下载/书架），
 * 书架顶部最近阅读大封面 + 全部书籍三列彩色封面网格。
 * 主题三档（跟随系统/浅色/深色，
 * 标题行右侧可手动选、选择记住，默认跟随系统），
 * 退出重进网址栏空白（不记忆上次网址；
 * 保存文件夹选择仍记住）。手动流程——输入网址点「扫描章节」只列清单不下载
 * （可粘贴站内搜索结果页网址，或任意一段帖子网址自动用站内搜索找同名
 * 其他段，或普通目录页）；勾选章节段（同书名不同段按章节顺序排好、
 * 缺段提示、多本书先选书）；选保存文件夹（默认 Download），
 * 点「开始下载」才按序合并下载成一个 txt。
 * 下载先写应用内部临时文件，完成/停止时复制到所选位置；断点续抓与
 * 所选章节集合绑定，选择变了就另起一份，不混章、不乱序。
 * v1.9 加书架与阅读器：下载完成自动入架，书架可导入保存文件夹
 * 里的旧 txt 或手动选文件；点书在 app 内按章阅读，进度自动保存。
 */
public class MainActivity extends Activity {

    // 扁平化配色两套，主题三档：跟随系统（按 uiMode 自动切换）/
    // 固定浅色 / 固定深色，手动选择持久化，默认跟随系统。
    // 换色原地进行，不重建 Activity，网址/清单/勾选/日志状态不丢。
    // 浅色：纯白底、墨绿主色、浅灰填充、细分隔线，无卡片/阴影/描边。
    // 深色：近黑底、浅色文字、深灰填充与分隔线，主按钮墨绿填充白字。
    private static final class Palette {
        final boolean dark;
        final int bg;
        final int accent;        // 文字按钮/勾选框用的主色
        final int accentFill;    // 主按钮填充
        final int accentPressed; // 主按钮按下
        final int text;
        final int gray;
        final int fill;
        final int fillPressed;
        final int hairline;
        final int disabledBg;
        final int disabledText;
        final int accentFill2;   // 主按钮渐变另一端（多巴胺珊瑚粉）
        final int navBg;         // 底部导航底
        final int navSelected;   // 底部导航选中（亮橙）
        final int shelfBoard;    // 最近阅读书架横板

        Palette(boolean dark) {
            this.dark = dark;
            if (dark) {
                bg = Color.rgb(18, 18, 18);            // #121212
                accent = Color.rgb(45, 212, 191);      // 深底上清晰的青绿
                accentFill = Color.rgb(255, 122, 69);
                accentPressed = Color.rgb(234, 88, 12);
                text = Color.rgb(242, 244, 247);        // 近白
                gray = Color.rgb(182, 190, 201);        // #B6BEC9，深底够亮
                fill = Color.rgb(38, 38, 38);          // #262626
                fillPressed = Color.rgb(51, 51, 51);
                hairline = Color.rgb(51, 51, 51);      // #333333
                disabledBg = Color.rgb(38, 38, 38);
                disabledText = Color.rgb(154, 163, 175); // 深底提示字够亮
                accentFill2 = Color.rgb(244, 63, 94);   // 玫瑰粉
                navBg = Color.rgb(18, 18, 18);       // 与背景统一 #121212
                navSelected = Color.rgb(255, 159, 90);  // 亮橙
                shelfBoard = Color.rgb(74, 62, 52);
            } else {
                bg = Color.rgb(255, 251, 247);          // 暖白底
                accent = Color.rgb(13, 148, 136);
                accentFill = Color.rgb(255, 122, 69);   // 珊瑚橙
                accentPressed = Color.rgb(234, 88, 12);
                text = Color.rgb(24, 32, 45);
                gray = Color.rgb(91, 100, 114);         // 暖白底够深
                fill = Color.rgb(243, 244, 246);
                fillPressed = Color.rgb(229, 231, 235);
                hairline = Color.rgb(229, 231, 235);
                disabledBg = Color.rgb(243, 244, 246);
                disabledText = Color.rgb(122, 130, 143);
                accentFill2 = Color.rgb(255, 92, 122);  // 珊瑚粉
                navBg = Color.rgb(255, 251, 247);    // 与背景统一暖白
                navSelected = Color.rgb(255, 107, 53);  // 亮橙
                shelfBoard = Color.rgb(232, 213, 192);
            }
        }
    }

    // 换色时按 tag 识别控件角色，遍历视图树原地重绘
    private static final String TAG_BG = "pal_bg";
    private static final String TAG_TEXT = "pal_text";
    private static final String TAG_GRAY = "pal_gray";
    private static final String TAG_DIVIDER = "pal_divider";
    private static final String TAG_INPUT = "pal_input";
    private static final String TAG_BTN_PRIMARY = "pal_btn_primary";
    private static final String TAG_BTN_TEXT = "pal_btn_text";
    private static final String TAG_BTN_CHIP = "pal_btn_chip";

    // 主题三档：跟随系统 / 固定浅色 / 固定深色（持久化，默认跟随系统）
    private static final int THEME_SYSTEM = 0;
    private static final int THEME_LIGHT = 1;
    private static final int THEME_DARK = 2;
    private static final String[] THEME_NAMES = {"跟随系统", "浅色", "深色"};

    private Palette pal = new Palette(false);
    private int buttonColorSeq = 0; // 按钮序号（颜色已统一图标黄）
    private int themeMode = THEME_SYSTEM;
    private boolean systemDarkMode = false; // 系统当前是否深色
    private boolean darkMode = false;       // 实际生效是否深色
    private Button themeBtn;
    private View rootView;
    private static final int REQUEST_TREE = 1001;
    private static final int REQUEST_IMPORT_FILE = 1002;
    private static final int PAGE_DOWNLOAD = 0;
    private static final int PAGE_SHELF = 1;
    private static final int PAGE_READER = 2;

    private EditText urlInput;
    private EditText fileNameInput;
    private EditText rangeFromInput;
    private EditText rangeToInput;
    private Button scanBtn;
    private String customScanCore = "";
    private Button joinBtn;
    private Button downloadBtn;
    private Button stopBtn;
    private Button folderBtn;
    private Button defaultFolderBtn;
    private TextView statusText;
    private TextView summaryText;
    private TextView folderText;
    private TextView logText;
    private ScrollView logScroll;
    private Button logToggle;
    private Button copyLogBtn;
    private LinearLayout logPage;      // 全屏日志页（覆盖层，整屏滑动）
    private boolean logPageOpen = false;
    private boolean logStickBottom = true; // 用户上滑看旧日志时不拽回底部
    private ListView itemList;
    private final java.util.Set<String> downloadedIds = new java.util.HashSet<String>();
    private ItemAdapter adapter;
    private final Handler ui = new Handler(Looper.getMainLooper());

    private volatile boolean running = false;
    private volatile boolean stopRequested = false;
    private Fetcher fetcher;
    private ScanEngine.Result scanResult;

    // 书架 / 阅读器
    private FrameLayout rootFrame;
    private LinearLayout mainColumn;
    private LinearLayout downloadPage;
    private ScrollView downloadScroll;
    private LinearLayout selectRow;
    private View navDivider;
    private boolean keyboardOpen = false;
    private LinearLayout shelfPage;
    private FrameLayout readerPage;    // 全屏沉浸式阅读层（覆盖层）
    private LinearLayout bottomNav;
    private LinearLayout headerBlock;
    private LinearLayout navDownloadItem;
    private LinearLayout navShelfItem;
    private ImageView navDownloadIcon;
    private ImageView navShelfIcon;
    private TextView navDownloadLabel;
    private TextView navShelfLabel;
    private Button goShelfBtn;
    private int currentPage = PAGE_DOWNLOAD;
    private final List<Shelf.Book> shelfBooks = new ArrayList<Shelf.Book>();
    private ScrollView shelfScroll;
    private LinearLayout shelfContent;
    private TextView shelfEmptyText;
    private TextView shelfStatusText;
    private TextView readerBookTitle;
    private TextView readerChapterTitle;
    private TextView readerBody;
    private TextView readerProgressText;
    private ScrollView readerScroll;
    private Button readerPrevBtn;
    private Button readerNextBtn;
    private Shelf.Book readingBook;
    private List<ReaderParser.Chapter> readingChapters;
    private int readingChapter = 0;
    private ReaderPaging.Settings readerSettings =
            new ReaderPaging.Settings();
    private FrameLayout readerContainer;
    private TextView readerPageText;
    private List<ReaderPaging.Page> readingPages;
    private int readingPage = 0;
    private int readingCharOffset = 0;
    private int pendingScrollY = -1;
    private Button readerSettingsBtn;
    private Button readerBackBtn;
    private Button readerTocBtn;
    private LinearLayout readerTopBar;    // 沉浸式呼出顶栏
    private LinearLayout readerBottomBar; // 沉浸式呼出底栏
    private View readerTopDivider;
    private View readerBottomDivider;
    private TextView readerProgressOverlay; // 右下角小进度（常显）
    private boolean readerBarsVisible = false;

    // 夸克网盘同步
    private LinearLayout quarkPage;      // 全屏覆盖层
    private boolean quarkPageOpen = false;
    private TextView quarkStatusText;
    private TextView quarkDirText;
    private LinearLayout quarkFolderBox;
    private TextView quarkCrumbText;
    private Button quarkLoginBtn;
    private Button quarkLogoutBtn;
    private CheckBox quarkAutoCheck;
    private FrameLayout quarkWebLayer;
    private WebView quarkWebView;
    private TextView quarkLoginTip;
    private boolean quarkLoginReloadedAfterBlock = false;
    private long quarkBlockToastAt = 0;
    private final List<String[]> quarkCrumb = new ArrayList<String[]>();
    private final Map<String, String> quarkSyncState =
            new HashMap<String, String>();
    private final ExecutorService quarkExec =
            Executors.newSingleThreadExecutor();
    private volatile boolean quarkSyncing = false;
    private final Runnable hideReaderBarsRunnable = new Runnable() {
        @Override
        public void run() {
            setReaderBarsVisible(false, false);
        }
    };

    // ------------------------------------------------------------ 界面

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // 冷启动按主题档位定配色：默认跟随系统（覆盖安装保持原体验），
        // 手动选过浅/深则按固定档；使用中切换走原地换色
        // （manifest 已声明 uiMode，Activity 不重建，当前状态不丢）
        themeMode = getSharedPreferences("novel", MODE_PRIVATE)
                .getInt("theme_mode", THEME_SYSTEM);
        if (themeMode < THEME_SYSTEM || themeMode > THEME_DARK) {
            themeMode = THEME_SYSTEM;
        }
        systemDarkMode = isNightMode(getResources().getConfiguration());
        darkMode = effectiveDark();
        pal = new Palette(darkMode);
        applyWindowColors();

        // 根布局是覆盖层结构：主列（下载/书架+底部导航）在下，
        // 阅读页与日志页是全屏覆盖层，背景铺满整个屏幕不留边框
        rootFrame = new FrameLayout(this);
        rootFrame.setBackgroundColor(pal.bg);
        rootFrame.setTag(TAG_BG);
        rootView = rootFrame;
        mainColumn = new LinearLayout(this);
        mainColumn.setOrientation(LinearLayout.VERTICAL);
        mainColumn.setBackgroundColor(pal.bg);
        mainColumn.setTag(TAG_BG);
        rootFrame.addView(mainColumn, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setBackgroundColor(pal.bg);
        content.setTag(TAG_BG);
        content.setPadding(dp(20), dp(14), dp(20), dp(6));
        mainColumn.addView(content, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        // 标题行：左侧书名，右侧主题入口（显示当前档，点开三档单选）
        headerBlock = new LinearLayout(this);
        headerBlock.setOrientation(LinearLayout.VERTICAL);
        headerBlock.setBackgroundColor(pal.bg);
        headerBlock.setTag(TAG_BG);
        content.addView(headerBlock);
        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(android.view.Gravity.CENTER_VERTICAL);
        TextView title = new TextView(this);
        title.setText("看下");
        title.setTextSize(20);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(pal.text);
        title.setTag(TAG_TEXT);
        titleRow.addView(title, weightParams(1));
        Button updateBtn = makeButton("更新", false, true);
        updateBtn.setTextSize(13);
        updateBtn.setMinHeight(dp(40));
        updateBtn.setMinimumHeight(dp(40));
        updateBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                checkUpdate(true);
            }
        });
        LinearLayout.LayoutParams updateParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        updateParams.rightMargin = dp(8);
        titleRow.addView(updateBtn, updateParams);
        themeBtn = makeButton("", false, true);
        themeBtn.setTextSize(13);
        themeBtn.setMinHeight(dp(40));
        themeBtn.setMinimumHeight(dp(40));
        themeBtn.setPadding(dp(6), dp(6), dp(2), dp(6));
        updateThemeBtnLabel();
        themeBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showThemeDialog();
            }
        });
        titleRow.addView(themeBtn, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));
        headerBlock.addView(titleRow);

        titleRow.setPadding(0, 0, 0, dp(8));
        FrameLayout pageFrame = new FrameLayout(this);
        pageFrame.setBackgroundColor(pal.bg);
        pageFrame.setTag(TAG_BG);
        content.addView(pageFrame, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        // 下载页整体可上下滚动：控件一屏放不下（大字体/键盘弹出/清单长）
        // 时靠滚动看全，不再把清单或日志入口压扁切掉。
        // 底部导航在 mainColumn 里固定，不随页面滚动。
        downloadScroll = new ScrollView(this);
        downloadScroll.setBackgroundColor(pal.bg);
        downloadScroll.setTag(TAG_BG);
        downloadScroll.setFillViewport(true);
        downloadScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        downloadScroll.setScrollbarFadingEnabled(false);
        pageFrame.addView(downloadScroll, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));
        downloadPage = new LinearLayout(this);
        downloadPage.setOrientation(LinearLayout.VERTICAL);
        downloadPage.setBackgroundColor(pal.bg);
        downloadPage.setTag(TAG_BG);
        downloadPage.setPadding(0, 0, 0, dp(14));
        downloadScroll.addView(downloadPage, new ScrollView.LayoutParams(
                ScrollView.LayoutParams.MATCH_PARENT,
                ScrollView.LayoutParams.WRAP_CONTENT));
        shelfPage = new LinearLayout(this);
        shelfPage.setOrientation(LinearLayout.VERTICAL);
        shelfPage.setBackgroundColor(pal.bg);
        shelfPage.setTag(TAG_BG);
        shelfPage.setVisibility(View.GONE);
        pageFrame.addView(shelfPage, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));

        urlInput = makeInput("粘贴网址", 15);
        urlInput.setMaxLines(2);
        urlInput.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_URI
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        // 网址栏右侧一键清空（×）：有内容才出现，换一本书时顺手清掉，
        // 不用长按全选删除；样式扁平不抢眼
        final TextView clearUrlBtn = new TextView(this);
        clearUrlBtn.setText("×");
        clearUrlBtn.setTextSize(20);
        clearUrlBtn.setTextColor(ButtonColors.TEXT);
        clearUrlBtn.setTypeface(Typeface.DEFAULT_BOLD);
        clearUrlBtn.setBackground(flatBg(ButtonColors.BLOCK));
        clearUrlBtn.setGravity(android.view.Gravity.CENTER);
        clearUrlBtn.setMinWidth(dp(44));
        clearUrlBtn.setMinHeight(dp(44));
        clearUrlBtn.setContentDescription("清空网址");
        clearUrlBtn.setVisibility(View.GONE);
        clearUrlBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                urlInput.setText("");
                urlInput.requestFocus();
            }
        });
        urlInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start,
                                          int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start,
                                      int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                clearUrlBtn.setVisibility(
                        s.length() > 0 ? View.VISIBLE : View.GONE);
            }
        });
        LinearLayout urlRow = new LinearLayout(this);
        urlRow.setOrientation(LinearLayout.HORIZONTAL);
        urlRow.setGravity(android.view.Gravity.CENTER_VERTICAL);
        urlRow.addView(urlInput, weightParams(1));
        urlRow.addView(clearUrlBtn, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));
        downloadPage.addView(urlRow, matchWrap());

        LinearLayout scanRow = makeRow();
        Button pasteBtn = makeButton("粘贴", false, true);
        pasteBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pasteFromClipboard();
            }
        });
        scanBtn = makeButton("扫描章节", true);
        scanBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startScan(false);
            }
        });
        joinBtn = makeButton("加入扫描", false, true);
        joinBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startScan(true);
            }
        });
        scanRow.addView(pasteBtn, weightParams(1));
        scanBtn.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                final EditText input = new EditText(MainActivity.this);
                input.setHint("如：和基友老婆交换身体后");
                input.setText(customScanCore);
                input.setSelection(input.getText().length());
                new AlertDialog.Builder(MainActivity.this)
                        .setTitle("自定义扫描书名")
                        .setView(input)
                        .setPositiveButton("按这个扫",
                                new DialogInterface.OnClickListener() {
                                    @Override
                                    public void onClick(DialogInterface d, int w) {
                                        customScanCore = input.getText()
                                                .toString().trim();
                                        startScan(false);
                                    }
                                })
                        .setNegativeButton("取消", null)
                        .show();
                return true;
            }
        });
        scanRow.addView(scanBtn, weightParams(1.4f));
        scanRow.addView(joinBtn, weightParams(1));
        downloadPage.addView(scanRow);

        LinearLayout searchRow = makeRow();
        siteBtn = makeButton("站点 ▾", false, true);
        siteBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showSiteMenu();
            }
        });
        keywordInput = makeInput("输入书名搜索", 15);
        Button searchBtn = makeButton("搜索", true);
        searchBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startSiteSearch();
            }
        });
        searchRow.addView(siteBtn, weightParams(1));
        searchRow.addView(keywordInput, weightParams(1.6f));
        searchRow.addView(searchBtn, weightParams(0.8f));
        downloadPage.addView(searchRow);
        loadSites();

        downloadPage.addView(makeDivider(dp(8), dp(8)));

        statusText = new TextView(this);
        statusText.setText("还没扫描");
        statusText.setTextSize(15);
        statusText.setTypeface(Typeface.DEFAULT_BOLD);
        statusText.setTextColor(pal.text);
        statusText.setTag(TAG_TEXT);
        statusText.setMaxLines(2);
        statusText.setEllipsize(TextUtils.TruncateAt.END);
        downloadPage.addView(statusText);

        summaryText = new TextView(this);
        summaryText.setText("");
        summaryText.setVisibility(View.GONE);
        summaryText.setTextSize(13);
        summaryText.setTextColor(pal.gray);
        summaryText.setTag(TAG_GRAY);
        summaryText.setLineSpacing(0, 1.25f);
        summaryText.setPadding(0, dp(3), 0, dp(4));
        downloadPage.addView(summaryText);

        selectRow = makeRow();
        selectRow.setVisibility(View.GONE); // 扫描出清单后再出现，省一屏高度
        Button allBtn = makeChipButton("全选");
        allBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                setAllSelected(true);
            }
        });
        Button noneBtn = makeChipButton("全不选");
        noneBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                setAllSelected(false);
            }
        });
        rangeFromInput = makeInput("从第", 13);
        rangeFromInput.setInputType(InputType.TYPE_CLASS_NUMBER);
        rangeFromInput.setGravity(android.view.Gravity.CENTER);
        rangeToInput = makeInput("到第", 13);
        rangeToInput.setInputType(InputType.TYPE_CLASS_NUMBER);
        rangeToInput.setGravity(android.view.Gravity.CENTER);
        Button rangeBtn = makeChipButton("按范围选");
        rangeBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                selectRange();
            }
        });
        selectRow.addView(allBtn, weightParams(0.8f));
        selectRow.addView(noneBtn, weightParams(0.9f));
        selectRow.addView(rangeFromInput, weightParams(0.8f));
        selectRow.addView(rangeToInput, weightParams(0.8f));
        selectRow.addView(rangeBtn, weightParams(1.1f));
        downloadPage.addView(selectRow);

        adapter = new ItemAdapter();
        itemList = new ListView(this);
        itemList.setAdapter(adapter);
        // 扁平列表：白底、无外框，行间细分隔线
        itemList.setBackgroundColor(pal.bg);
        itemList.setDivider(new android.graphics.drawable.ColorDrawable(pal.hairline));
        itemList.setDividerHeight(1);
        itemList.setSelector(android.R.color.transparent);
        itemList.setCacheColorHint(pal.bg);
        itemList.setOverScrollMode(View.OVER_SCROLL_NEVER);
        itemList.setNestedScrollingEnabled(true);
        // 清单高度由 updateItemListHeight 按行实测：段数少时整表展开
        // 进页面滚动流（9 段就 9 行全露），段数多时封顶独立滚动，
        // 每行完整显示不切字。
        itemList.setVisibility(View.GONE);
        // 段数多封顶独立滚动时，清单内滑动不被页面 ScrollView 抢走
        itemList.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, android.view.MotionEvent e) {
                if (adapter != null && adapter.getCount() > 6
                        && v.getParent() != null) {
                    v.getParent().requestDisallowInterceptTouchEvent(true);
                }
                return false;
            }
        });
        LinearLayout.LayoutParams listParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(240));
        listParams.setMargins(0, dp(6), 0, 0);
        downloadPage.addView(itemList, listParams);

        downloadPage.addView(makeDivider(dp(2), dp(8)));

        LinearLayout nameRow = makeRow();
        TextView nameLabel = new TextView(this);
        nameLabel.setText("文件名");
        nameLabel.setTextSize(13);
        nameLabel.setTextColor(pal.gray);
        nameLabel.setTag(TAG_GRAY);
        nameLabel.setPadding(0, 0, dp(10), 0);
        fileNameInput = makeInput("书名", 14);
        fileNameInput.setSingleLine(true);
        TextView extLabel = new TextView(this);
        extLabel.setText(".txt");
        extLabel.setTextSize(13);
        extLabel.setTextColor(pal.gray);
        extLabel.setTag(TAG_GRAY);
        extLabel.setPadding(dp(6), 0, 0, 0);
        nameRow.addView(nameLabel);
        nameRow.addView(fileNameInput, weightParams(1));
        nameRow.addView(extLabel);
        downloadPage.addView(nameRow);

        LinearLayout folderRow = makeRow();
        folderText = new TextView(this);
        folderText.setTextSize(13);
        folderText.setTextColor(pal.gray);
        folderText.setTag(TAG_GRAY);
        folderText.setSingleLine(true);
        folderText.setEllipsize(TextUtils.TruncateAt.END);
        folderBtn = makeButton("选文件夹", false, true);
        folderBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                chooseFolder();
            }
        });
        defaultFolderBtn = makeButton("默认Download", false, true);
        defaultFolderBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                useDefaultFolder();
            }
        });
        folderRow.addView(folderText, weightParams(1.6f));
        folderRow.addView(folderBtn, weightParams(1));
        folderRow.addView(defaultFolderBtn, weightParams(1.2f));
        downloadPage.addView(folderRow);

        LinearLayout downloadRow = makeRow();
        downloadBtn = makeButton("开始下载", true);
        downloadBtn.setEnabled(false);
        downloadBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startDownload();
            }
        });
        stopBtn = makeButton("停止", false, true);
        stopBtn.setEnabled(false);
        stopBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                stopRequested = true;
                if (fetcher != null) {
                    fetcher.cancelled = true;
                }
                log("正在停止，当前这一页处理完就停，已完成的部分会保存……");
                stopBtn.setEnabled(false);
            }
        });
        downloadRow.addView(downloadBtn, weightParams(2));
        downloadRow.addView(stopBtn, weightParams(1));
        downloadPage.addView(downloadRow);

        // 下载完成后出现，一键去书架看刚下好的书
        goShelfBtn = makeButton("去书架", false, true);
        goShelfBtn.setVisibility(View.GONE);
        goShelfBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showPage(PAGE_SHELF);
            }
        });
        downloadPage.addView(goShelfBtn, matchWrap());

        // 日志入口：底部一条细栏，点开是全屏日志页整屏滑动看；
        // 出错/没搜全时自动打开全屏日志（见 expandLog 调用处）
        downloadPage.addView(makeDivider(dp(10), 0));
        LinearLayout logRow = makeRow();
        logRow.setPadding(0, dp(2), 0, dp(2));
        logToggle = makeButton("日志  ▸", false, true);
        logToggle.setGravity(android.view.Gravity.CENTER);
        logToggle.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openLogPage();
            }
        });
        logToggle.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                copyLog();
                return true;
            }
        });
        logRow.addView(logToggle, weightParams(1));
        downloadPage.addView(logRow, matchWrap());

        // 点输入框时把页面滚到输入框在键盘上方完整可见
        // （文件名栏在页面下部，键盘弹出最容易被挡）。
        attachFocusScroll(urlInput);
        attachFocusScroll(fileNameInput);
        attachFocusScroll(rangeFromInput);
        attachFocusScroll(rangeToInput);
        watchKeyboard();

        SharedPreferences prefs =
                getSharedPreferences("novel", MODE_PRIVATE);
        readerSettings = ReaderPaging.Settings.decode(
                prefs.getString("reader_settings", null),
                prefs.getInt("reader_font_sp", 18));
        loadShelf();
        buildShelfPage();
        buildReaderPage();
        buildLogPage();
        buildQuarkPage();
        buildBottomNav(mainColumn);
        showPage(PAGE_DOWNLOAD);

        setContentView(rootFrame);
        try {
            java.io.File upd = new java.io.File(getCacheDir(), "update");
            java.io.File[] olds = upd.listFiles();
            if (olds != null) {
                for (java.io.File f : olds) f.delete();
            }
        } catch (Exception ignored) {
        }
        checkUpdate(false);
        if (savedInstanceState == null) {
            showSplashCover();
        }

        // 网址栏不记忆（用户要求）：冷启动一律空白。旧版本存下的
        // last_url 直接清掉、不再读取，覆盖安装后第一次打开也是空白；
        // 同一会话内扫描/加入扫描/下载不清空。保存文件夹选择仍记住。
        getSharedPreferences("novel", MODE_PRIVATE).edit()
                .remove("last_url").apply();
        urlInput.setText("");
        updateFolderLabel();
        log("准备好了。");
    }

    /**
     * 启动封面：与图标同色黄底 #FFD800，毛笔「看下」两字等大水平
     * 排在图标剪影上方（前景图 tools/make_splash.py 生成）。
     * 冷启动盖一层约 0.9 秒后淡出；系统启动屏（主题 windowBackground
     * / 安卓12 windowSplashScreenBackground）同为黄底，前后不跳色。
     */
    private void showSplashCover() {
        final FrameLayout cover = new FrameLayout(this);
        cover.setBackgroundColor(Color.rgb(255, 216, 0)); // #FFD800
        cover.setClickable(true);
        ImageView img = new ImageView(this);
        int id = getResources().getIdentifier(
                "splash_foreground", "drawable", getPackageName());
        if (id != 0) {
            img.setImageResource(id);
        }
        img.setScaleType(ImageView.ScaleType.FIT_CENTER);
        img.setPadding(dp(30), dp(30), dp(30), dp(30));
        cover.addView(img, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));
        rootFrame.addView(cover, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));
        android.view.Window win = getWindow();
        win.setStatusBarColor(Color.rgb(255, 216, 0));
        win.setNavigationBarColor(Color.rgb(255, 216, 0));
        win.getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                        | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        ui.postDelayed(new Runnable() {
            @Override
            public void run() {
                cover.animate().alpha(0f).setDuration(250)
                        .withEndAction(new Runnable() {
                            @Override
                            public void run() {
                                rootFrame.removeView(cover);
                                applyWindowColors();
                            }
                        }).start();
            }
        }, 900);
    }

    private LinearLayout makeRow() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(6), 0, 0);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        return row;
    }

    /** 区块间细分隔线（hairline），扁平界面靠它和留白分区，不用卡片框。 */
    private View makeDivider(int marginTop, int marginBottom) {
        View v = new View(this);
        v.setBackgroundColor(pal.hairline);
        v.setTag(TAG_DIVIDER);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 1);
        p.setMargins(0, dp(marginTop), 0, dp(marginBottom));
        v.setLayoutParams(p);
        return v;
    }

    private EditText makeInput(String hint, int textSize) {
        EditText input = new EditText(this);
        input.setHint(hint);
        input.setTextSize(textSize);
        input.setTag(TAG_INPUT);
        styleInput(input);
        input.setPadding(dp(12), dp(8), dp(12), dp(8));
        input.setMinHeight(dp(44));
        return input;
    }

    /** 扁平输入框配色：浅灰/深灰底、小圆角、无描边。 */
    private void styleInput(EditText input) {
        input.setHintTextColor(pal.disabledText);
        input.setTextColor(pal.text);
        input.setBackground(flatBg(pal.fill));
    }

    private LinearLayout.LayoutParams matchWrap() {
        return new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
    }

    private LinearLayout.LayoutParams weightParams(float weight) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, weight);
        p.setMargins(dp(4), 0, dp(4), 0);
        return p;
    }

    private Button makeButton(String text, boolean primary) {
        return makeButton(text, primary, false);
    }

    /**
     * 统一按钮：全部按键色块统一成图标背景黄 #FFD800，
     * 小圆角、扁平无渐变无阴影，色块内文字统一黑色粗体，
     * 与图标黄底黑剪影同一套风格。序号写进 tag 只为兼容旧
     * 重绘路径，深浅切换原地重绘颜色不变。
     * 禁用时色块变灰、黑字变淡。触摸高度不小于 44dp。
     */
    private Button makeButton(String text, boolean primary, boolean small) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextSize(primary ? 16 : 14);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setAllCaps(false);
        b.setElevation(0);
        b.setStateListAnimator(null);
        int idx = buttonColorSeq++;
        b.setTag((primary ? TAG_BTN_PRIMARY : TAG_BTN_TEXT) + ":" + idx);
        styleButton(b, primary);
        b.setPadding(dp(8), dp(primary ? 10 : 8), dp(8), dp(primary ? 10 : 8));
        b.setMinHeight(dp(primary ? 50 : 44));
        b.setMinimumHeight(dp(primary ? 50 : 44));
        return b;
    }

    /** 从 tag 里读按钮序号（无序号时按 0，颜色已统一）。 */
    private int buttonColorIndex(Button b) {
        Object tag = b.getTag();
        if (tag instanceof String) {
            int colon = ((String) tag).lastIndexOf(':');
            if (colon >= 0) {
                try {
                    return Integer.parseInt(
                            ((String) tag).substring(colon + 1));
                } catch (NumberFormatException ignored) {
                }
            }
        }
        return 0;
    }

    /** 给按钮指定序号并立即重绘（动态行/弹框按钮用）。 */
    private void setButtonColorIndex(Button b, int idx) {
        Object tag = b.getTag();
        String role = TAG_BTN_TEXT;
        if (tag instanceof String) {
            String t = (String) tag;
            int colon = t.lastIndexOf(':');
            role = colon >= 0 ? t.substring(0, colon) : t;
        }
        b.setTag(role + ":" + idx);
        styleButton(b, TAG_BTN_PRIMARY.equals(role));
    }

    /** 按钮配色（创建与深浅切换时共用）：图标黄色块 + 黑字。 */
    private void styleButton(Button b, boolean primary) {
        int block = ButtonColors.colorAt(buttonColorIndex(b));
        b.setTextColor(new ColorStateList(
                new int[][]{{-android.R.attr.state_enabled}, {}},
                new int[]{ButtonColors.TEXT_DISABLED,
                        ButtonColors.TEXT}));
        StateListDrawable bg = new StateListDrawable();
        bg.addState(new int[]{-android.R.attr.state_enabled},
                flatBg(ButtonColors.disabledBg(darkMode)));
        bg.addState(new int[]{android.R.attr.state_pressed},
                flatBg(ButtonColors.pressedColor(block)));
        bg.addState(new int[]{}, flatBg(block));
        b.setBackground(bg);
    }

    /** 填充小按钮（全选/范围选/阅读设置选项），同样图标黄色块黑字。 */
    private Button makeChipButton(String text) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextSize(13);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setAllCaps(false);
        b.setElevation(0);
        b.setStateListAnimator(null);
        int idx = buttonColorSeq++;
        b.setTag(TAG_BTN_CHIP + ":" + idx);
        styleChip(b);
        b.setPadding(dp(6), dp(8), dp(6), dp(8));
        b.setMinHeight(dp(44));
        b.setMinimumHeight(dp(44));
        return b;
    }

    /** 扁平底：纯色填充、10dp 圆角、无描边。 */
    private GradientDrawable flatBg(int fill) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(10));
        return d;
    }

    /** 封面纯色填充（高饱和，无渐变）。 */




    private void styleChip(Button b) {
        int block = ButtonColors.colorAt(buttonColorIndex(b));
        b.setTextColor(new ColorStateList(
                new int[][]{{-android.R.attr.state_enabled}, {}},
                new int[]{ButtonColors.TEXT_DISABLED,
                        ButtonColors.TEXT}));
        StateListDrawable bg = new StateListDrawable();
        bg.addState(new int[]{-android.R.attr.state_enabled},
                flatBg(ButtonColors.disabledBg(darkMode)));
        bg.addState(new int[]{android.R.attr.state_pressed},
                flatBg(ButtonColors.pressedColor(block)));
        bg.addState(new int[]{}, flatBg(block));
        b.setBackground(bg);
    }

    /**
     * 弹框按钮与全 app 一样统一图标黄 #FFD800、黑字粗体。
     * AlertDialog 显示后调用。
     */
    private void styleDialogButtons(AlertDialog dialog) {
        if (dialog == null) {
            return;
        }
        int[] kinds = {DialogInterface.BUTTON_POSITIVE,
                DialogInterface.BUTTON_NEGATIVE,
                DialogInterface.BUTTON_NEUTRAL};
        int[] colors = {ButtonColors.BLOCK, ButtonColors.BLOCK,
                ButtonColors.BLOCK};
        for (int i = 0; i < kinds.length; i++) {
            Button b = dialog.getButton(kinds[i]);
            if (b == null) {
                continue;
            }
            b.setAllCaps(false);
            b.setTypeface(Typeface.DEFAULT_BOLD);
            b.setTextColor(ButtonColors.TEXT);
            b.setElevation(0);
            b.setStateListAnimator(null);
            StateListDrawable bg = new StateListDrawable();
            bg.addState(new int[]{android.R.attr.state_pressed},
                    flatBg(ButtonColors.pressedColor(colors[i])));
            bg.addState(new int[]{}, flatBg(colors[i]));
            b.setBackground(bg);
            b.setPadding(dp(14), dp(8), dp(14), dp(8));
            android.view.ViewGroup.LayoutParams lp =
                    b.getLayoutParams();
            if (lp instanceof android.view.ViewGroup.MarginLayoutParams) {
                android.view.ViewGroup.MarginLayoutParams mp =
                        (android.view.ViewGroup.MarginLayoutParams) lp;
                mp.setMargins(dp(4), dp(4), dp(4), dp(8));
                b.setLayoutParams(mp);
            }
        }
    }

    /** 弹框底色与页面背景统一（深色 #121212 / 浅色暖白），不残留系统灰。 */
    private void styleDialogWindow(AlertDialog dialog) {
        if (dialog != null && dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(
                    new ColorDrawable(pal.bg));
        }
    }

    /** 显示弹框并把它的按钮统一成图标黄色块。 */
    private AlertDialog showStyled(AlertDialog.Builder builder) {
        AlertDialog dialog = builder.create();
        dialog.show();
        styleDialogWindow(dialog);
        styleDialogButtons(dialog);
        return dialog;
    }

    // ------------------------------------------------------------ 深浅模式

    private static boolean isNightMode(Configuration config) {
        return (config.uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
    }

    /**
     * 状态栏/导航栏与背景同色，图标深浅随模式。
     * 阅读页沉浸式：隐藏系统状态栏和导航栏，阅读背景铺满全屏
     * （含系统栏区域），从边缘滑出系统栏是临时显示、自动再隐藏。
     */
    private void applyWindowColors() {
        android.view.Window win = getWindow();
        // 状态栏/导航栏颜色由 app 画（关掉半透明），颜色与当前背景同色
        win.addFlags(WindowManager.LayoutParams
                .FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
        win.clearFlags(WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS
                | WindowManager.LayoutParams.FLAG_TRANSLUCENT_NAVIGATION);
        if (currentPage == PAGE_READER) {
            int bg = readerBgColor();
            win.setStatusBarColor(bg);
            win.setNavigationBarColor(bg);
            win.setBackgroundDrawable(new ColorDrawable(bg));
            // 根视图和装饰视图也同色：沉浸式隐藏系统栏后，
            // 状态栏那条区域露出的就是这层底色，必须与阅读背景一致，
            // 否则浅色阅读背景顶部会剩一条黑边（真机反馈）。
            if (rootFrame != null) {
                rootFrame.setBackgroundColor(bg);
            }
            win.getDecorView().setBackgroundColor(bg);
            // 内容真正铺到系统栏下面（API 30+），旧版靠 layout 标记
            if (Build.VERSION.SDK_INT >= 30) {
                win.setDecorFitsSystemWindows(false);
            }
            int flags = View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                    | View.SYSTEM_UI_FLAG_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_LAYOUT_STABLE;
            if (isLightColor(bg)) {
                flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                        | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            }
            win.getDecorView().setSystemUiVisibility(flags);
            return;
        }
        win.setStatusBarColor(pal.bg);
        win.setNavigationBarColor(pal.bg);
        win.setBackgroundDrawable(new ColorDrawable(pal.bg));
        if (rootFrame != null) {
            rootFrame.setBackgroundColor(pal.bg);
        }
        win.getDecorView().setBackgroundColor(pal.bg);
        if (Build.VERSION.SDK_INT >= 30) {
            win.setDecorFitsSystemWindows(true);
        }
        int flags = pal.dark ? 0
                : (View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                        | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        win.getDecorView().setSystemUiVisibility(flags);
    }

    private static boolean isLightColor(int color) {
        double lum = 0.299 * Color.red(color)
                + 0.587 * Color.green(color)
                + 0.114 * Color.blue(color);
        return lum > 160;
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus && currentPage == PAGE_READER) {
            applyWindowColors(); // 弹框/切后台回来后恢复沉浸式
        }
    }

    /** 实际生效是否深色：固定档看档位，跟随系统看系统 uiMode。 */
    private boolean effectiveDark() {
        if (themeMode == THEME_DARK) {
            return true;
        }
        if (themeMode == THEME_LIGHT) {
            return false;
        }
        return systemDarkMode;
    }

    private void updateThemeBtnLabel() {
        if (themeBtn != null) {
            themeBtn.setText("主题：" + THEME_NAMES[themeMode] + " ▾");
        }
    }

    /** 主题三档单选弹框，当前档打勾，弹框配色随实际生效主题。 */
    private void showThemeDialog() {
        showStyled(new AlertDialog.Builder(this, darkMode
                ? android.R.style.Theme_Material_Dialog_Alert
                : android.R.style.Theme_Material_Light_Dialog_Alert)
                .setTitle("主题")
                .setSingleChoiceItems(THEME_NAMES, themeMode,
                        new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface dialog,
                                                int which) {
                                setThemeMode(which);
                                dialog.dismiss();
                            }
                        })
                );
    }

    /** 选档：持久化 + 立即原地换色，不丢网址/清单/勾选/日志。 */
    private void setThemeMode(int mode) {
        themeMode = mode;
        getSharedPreferences("novel", MODE_PRIVATE).edit()
                .putInt("theme_mode", mode).apply();
        updateThemeBtnLabel();
        boolean eff = effectiveDark();
        if (eff != darkMode) {
            darkMode = eff;
            pal = new Palette(darkMode);
            applyPalette();
        }
    }

    /**
     * 系统在使用中切换浅色/深色：manifest 声明了 uiMode，
     * Activity 不重建，这里原地换色，网址/清单/勾选/日志都不丢。
     * 固定浅/深档时系统切换不影响 app。
     */
    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        systemDarkMode = isNightMode(newConfig);
        if (themeMode != THEME_SYSTEM) {
            return;
        }
        boolean eff = effectiveDark();
        if (eff != darkMode) {
            darkMode = eff;
            pal = new Palette(darkMode);
            applyPalette();
        }
    }

    /** 按当前配色遍历视图树重绘（控件角色由 tag 标识）。 */
    private void applyPalette() {
        applyWindowColors();
        if (rootView != null) {
            applyPaletteTo(rootView);
        }
        if (itemList != null) {
            itemList.setBackgroundColor(pal.bg);
            itemList.setDivider(
                    new android.graphics.drawable.ColorDrawable(pal.hairline));
            itemList.setCacheColorHint(pal.bg);
        }
        if (logScroll != null) {
            logScroll.setBackgroundColor(pal.bg);
        }
        if (shelfPage != null) {
            shelfPage.setBackgroundColor(pal.bg);
        }
        if (shelfScroll != null) {
            shelfScroll.setBackgroundColor(pal.bg);
        }
        if (shelfContent != null) {
            shelfContent.setBackgroundColor(pal.bg);
        }
        if (downloadPage != null) {
            downloadPage.setBackgroundColor(pal.bg);
        }
        if (adapter != null) {
            adapter.notifyDataSetChanged(); // 清单行按新配色重绑
        }
        if (bottomNav != null) {
            bottomNav.setBackgroundColor(pal.navBg);
        }
        if (quarkAutoCheck != null) {
            quarkAutoCheck.setButtonTintList(
                    ColorStateList.valueOf(checkboxTint()));
        }
        if (shelfContent != null) {
            refreshShelfUi(); // 封面/横板按新深浅重绘
        }
        if (readerContainer != null) {
            applyReaderAppearance(); // 阅读背景跟随主题时随之换色
        }
        updateTabStyles();
    }

    private void applyPaletteTo(View v) {
        Object tag = v.getTag();
        if (TAG_BG.equals(tag)) {
            v.setBackgroundColor(pal.bg);
        } else if (TAG_TEXT.equals(tag) && v instanceof TextView) {
            ((TextView) v).setTextColor(pal.text);
        } else if (TAG_GRAY.equals(tag) && v instanceof TextView) {
            ((TextView) v).setTextColor(pal.gray);
        } else if (TAG_DIVIDER.equals(tag)) {
            v.setBackgroundColor(pal.hairline);
        } else if (TAG_INPUT.equals(tag) && v instanceof EditText) {
            styleInput((EditText) v);
        } else if (tag instanceof String
                && ((String) tag).startsWith(TAG_BTN_PRIMARY)
                && v instanceof Button) {
            styleButton((Button) v, true);
        } else if (tag instanceof String
                && ((String) tag).startsWith(TAG_BTN_TEXT)
                && v instanceof Button) {
            styleButton((Button) v, false);
        } else if (tag instanceof String
                && ((String) tag).startsWith(TAG_BTN_CHIP)
                && v instanceof Button) {
            styleChip((Button) v);
        }
        if (v instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) v;
            for (int i = 0; i < group.getChildCount(); i++) {
                applyPaletteTo(group.getChildAt(i));
            }
        }
    }

    /** 勾选框 tint：浅色用黑、深色用图标黄（黑框在深底看不见），不再橙红。 */
    private int checkboxTint() {
        return darkMode ? ButtonColors.BLOCK : ButtonColors.TEXT;
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    private void pasteFromClipboard() {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null && cm.hasPrimaryClip()) {
            ClipData clip = cm.getPrimaryClip();
            if (clip != null && clip.getItemCount() > 0) {
                CharSequence t = clip.getItemAt(0).coerceToText(this);
                if (t != null && t.toString().trim().length() > 0) {
                    urlInput.setText(t.toString().trim());
                    urlInput.setSelection(urlInput.getText().length());
                    return;
                }
            }
        }
        Toast.makeText(this, "剪贴板里没有网址，先去浏览器复制一下", Toast.LENGTH_LONG).show();
    }

    @Override
    protected void onDestroy() {
        if (isFinishing() && running) {
            stopRequested = true;
            if (fetcher != null) {
                fetcher.cancelled = true;
            }
        }
        super.onDestroy();
    }

    // ------------------------------------------------------------ 清单列表

    private final class ItemAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return scanResult == null ? 0 : scanResult.items.size();
        }

        @Override
        public Object getItem(int position) {
            return scanResult.items.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            LinearLayout row;
            CheckBox check;
            TextView text;
            if (convertView instanceof LinearLayout) {
                row = (LinearLayout) convertView;
                check = (CheckBox) row.getChildAt(0);
                text = (TextView) row.getChildAt(1);
            } else {
                row = new LinearLayout(MainActivity.this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(android.view.Gravity.CENTER_VERTICAL);
                row.setBackgroundColor(pal.bg);
                row.setPadding(0, dp(9), dp(4), dp(9));
                check = new CheckBox(MainActivity.this);
                check.setButtonTintList(ColorStateList.valueOf(checkboxTint()));
                text = new TextView(MainActivity.this);
                text.setTextSize(15);
                text.setLineSpacing(0, 1.2f);
                text.setTextColor(pal.text);
                row.addView(check);
                row.addView(text, new LinearLayout.LayoutParams(
                        0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            }
            row.setBackgroundColor(pal.bg);
            check.setButtonTintList(ColorStateList.valueOf(checkboxTint()));
            final ScanEngine.Item item = scanResult.items.get(position);
            check.setOnCheckedChangeListener(null);
            check.setChecked(item.selected);
            check.setEnabled(!running);
            check.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
                @Override
                public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                    item.selected = isChecked;
                    updateSummary();
                }
            });
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (!running) {
                        item.selected = !item.selected;
                        adapter.notifyDataSetChanged();
                        updateSummary();
                    }
                }
            });
            row.setOnLongClickListener(new View.OnLongClickListener() {
                @Override
                public boolean onLongClick(View v) {
                    if (running) return true;
                    final EditText input = new EditText(MainActivity.this);
                    input.setText(item.title);
                    input.setSelection(input.getText().length());
                    new AlertDialog.Builder(MainActivity.this)
                            .setTitle("改章节名")
                            .setView(input)
                            .setPositiveButton("确定",
                                    new DialogInterface.OnClickListener() {
                                        @Override
                                        public void onClick(
                                                DialogInterface d, int w) {
                                            String name = input.getText()
                                                    .toString().trim();
                                            if (name.length() > 0) {
                                                item.title = name;
                                                adapter.notifyDataSetChanged();
                                                updateSummary();
                                            }
                                        }
                                    })
                            .setNegativeButton("取消", null)
                            .show();
                    return true;
                }
            });
            String label = itemLabel(item);
            SpannableStringBuilder styled = new SpannableStringBuilder(label);
            int nl = label.indexOf('\n');
            if (nl > 0) {
                // 段标题加粗，副行小一号灰字
                styled.setSpan(new StyleSpan(Typeface.BOLD), 0, nl,
                        Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
                styled.setSpan(new RelativeSizeSpan(0.85f), nl + 1,
                        label.length(), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
                styled.setSpan(new ForegroundColorSpan(pal.gray), nl + 1,
                        label.length(), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            text.setText(styled);
            text.setTextColor(item.duplicate ? pal.gray : pal.text);
            return row;
        }
    }

    private String itemLabel(ScanEngine.Item item) {
        StringBuilder sb = new StringBuilder(item.title);
        sb.append("\n");
        if (item.kind == ScanEngine.KIND_PREFACE) {
            sb.append("序章类 · 排最前");
        } else if (item.kind == ScanEngine.KIND_EXTRA) {
            sb.append("番外类 · 排最后");
        } else if (item.segment && item.coverStart > 0) {
            if (item.coverEnd > item.coverStart) {
                sb.append("章节段 第").append(item.coverStart).append("-")
                        .append(item.coverEnd).append("章");
            } else {
                sb.append("章节段 第").append(item.coverStart).append("章");
            }
        } else if (item.coverEnd > item.coverStart && item.coverStart > 0) {
            sb.append("含第").append(item.coverStart).append("-")
                    .append(item.coverEnd).append("章");
        } else if (item.number > 0) {
            sb.append("第").append(item.number).append("章");
        } else if (item.segment && item.orderLabel.length() > 0) {
            sb.append("无章节号（").append(item.orderLabel)
                    .append("）· 排在有号段后面，请确认顺序");
        } else {
            sb.append("无章节号");
        }
        if (!item.heading) {
            sb.append(" · 续页");
        }
        if (downloadedIds.contains(item.id)) {
            sb.append(" · 已下载");
        }
        if (item.duplicate) {
            sb.append(item.overlapped ? " · 重叠/重复（默认不选）"
                    : " · 重复（默认不选）");
        }
        if (item.sourceLabel != null && item.sourceLabel.length() > 0) {
            String label = item.sourceLabel;
            if (label.length() > 34) {
                label = label.substring(0, 34) + "…";
            }
            sb.append(" · 来自：").append(label);
        }
        return sb.toString();
    }

    private void setAllSelected(boolean selected) {
        if (scanResult == null) {
            Toast.makeText(this, "先扫描章节", Toast.LENGTH_SHORT).show();
            return;
        }
        for (int i = 0; i < scanResult.items.size(); i++) {
            scanResult.items.get(i).selected = selected;
        }
        adapter.notifyDataSetChanged();
        updateSummary();
    }


    /**
     * 清单高度：按每行实测高度展开。<=12 项整表展开进页面滚动流；
     * 更多时封顶 360dp，清单内部独立滚动（几百章不撑爆页面）。
     */
    private void updateItemListHeight() {
        if (itemList == null || adapter == null) {
            return;
        }
        int count = adapter.getCount();
        if (count == 0) {
            itemList.setVisibility(View.GONE);
            return;
        }
        itemList.setVisibility(View.VISIBLE);
        int width = downloadPage.getWidth();
        if (width <= 0) {
            width = getResources().getDisplayMetrics().widthPixels - dp(40);
        }
        int widthSpec = View.MeasureSpec.makeMeasureSpec(
                width, View.MeasureSpec.AT_MOST);
        int heightSpec = View.MeasureSpec.makeMeasureSpec(
                0, View.MeasureSpec.UNSPECIFIED);
        int total = 0;
        int measureCount = Math.min(count, 12);
        for (int i = 0; i < measureCount; i++) {
            View row = adapter.getView(i, null, itemList);
            row.measure(widthSpec, heightSpec);
            total += row.getMeasuredHeight() + 1; // 行间分隔线
        }
        int height = count <= 12 ? total : Math.max(dp(240),
                Math.min(total, dp(360)));
        LinearLayout.LayoutParams lp =
                (LinearLayout.LayoutParams) itemList.getLayoutParams();
        if (lp.height != height) {
            lp.height = height;
            itemList.setLayoutParams(lp);
        }
    }

    /** 输入框获焦后，等键盘动画/布局稳定再滚到它完整可见。 */
    private void attachFocusScroll(final EditText input) {
        input.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                if (hasFocus) {
                    scrollInputIntoView(input);
                }
            }
        });
        input.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                scrollInputIntoView(input);
            }
        });
    }

    private void scrollInputIntoView(final View input) {
        // 立刻滚一次 + 键盘弹起后再滚一次，两种时序都盖住
        for (final int delay : new int[]{60, 320}) {
            ui.postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (downloadScroll == null
                            || downloadScroll.getVisibility() != View.VISIBLE) {
                        return;
                    }
                    int[] inputLoc = new int[2];
                    int[] scrollLoc = new int[2];
                    input.getLocationOnScreen(inputLoc);
                    downloadScroll.getLocationOnScreen(scrollLoc);
                    int target = downloadScroll.getScrollY()
                            + (inputLoc[1] - scrollLoc[1]) - dp(72);
                    if (target < 0) {
                        target = 0;
                    }
                    downloadScroll.smoothScrollTo(0, target);
                    input.requestRectangleOnScreen(
                            new android.graphics.Rect(0, 0,
                                    input.getWidth(), input.getHeight()),
                            false);
                }
            }, delay);
        }
    }

    /**
     * 键盘弹出时隐藏底部导航（adjustResize 已把内容区顶起，
     * 导航再占一截只会挡输入框）；键盘收起恢复。
     */
    private void watchKeyboard() {
        rootFrame.getViewTreeObserver().addOnGlobalLayoutListener(
                new android.view.ViewTreeObserver.OnGlobalLayoutListener() {
                    @Override
                    public void onGlobalLayout() {
                        android.graphics.Rect r =
                                new android.graphics.Rect();
                        rootFrame.getWindowVisibleDisplayFrame(r);
                        int screenH = rootFrame.getRootView().getHeight();
                        boolean open = screenH > 0
                                && (screenH - r.bottom) > screenH * 0.15;
                        if (open != keyboardOpen) {
                            keyboardOpen = open;
                            updateBottomNavVisibility();
                            if (open) {
                                View focus = getCurrentFocus();
                                if (focus instanceof EditText) {
                                    scrollInputIntoView(focus);
                                }
                            }
                        }
                    }
                });
    }

    private void updateBottomNavVisibility() {
        boolean show = currentPage != PAGE_READER && !keyboardOpen;
        if (bottomNav != null) {
            bottomNav.setVisibility(show ? View.VISIBLE : View.GONE);
        }
        if (navDivider != null) {
            navDivider.setVisibility(show ? View.VISIBLE : View.GONE);
        }
    }

    private void selectRange() {
        if (scanResult == null) {
            Toast.makeText(this, "先扫描章节", Toast.LENGTH_SHORT).show();
            return;
        }
        int from;
        int to;
        try {
            from = Integer.parseInt(rangeFromInput.getText().toString().trim());
            to = Integer.parseInt(rangeToInput.getText().toString().trim());
        } catch (Exception e) {
            Toast.makeText(this, "先填好从第几章到第几章", Toast.LENGTH_LONG).show();
            return;
        }
        if (from > to) {
            int t = from;
            from = to;
            to = t;
        }
        for (int i = 0; i < scanResult.items.size(); i++) {
            ScanEngine.Item item = scanResult.items.get(i);
            int cs = item.coverStart > 0 ? item.coverStart : item.number;
            int ce = item.coverEnd > 0 ? item.coverEnd : item.number;
            item.selected = item.kind == ScanEngine.KIND_NORMAL
                    && cs > 0 && cs <= to && ce >= from && !item.duplicate;
        }
        adapter.notifyDataSetChanged();
        updateSummary();
        log("已按范围勾选第" + from + "-" + to + "章（序章/番外/重复未勾，需要可手动勾）。");
    }

    private int selectedCount() {
        if (scanResult == null) {
            return 0;
        }
        int n = 0;
        for (int i = 0; i < scanResult.items.size(); i++) {
            if (scanResult.items.get(i).selected) {
                n++;
            }
        }
        return n;
    }

    private void updateSummary() {
        ui.post(new Runnable() {
            @Override
            public void run() {
                if (scanResult == null) {
                    return;
                }
                StringBuilder sb = new StringBuilder();
                String unit = "segments".equals(scanResult.mode) ? "段" : "项";
                sb.append("《").append(scanResult.bookName).append("》共找到 ")
                        .append(scanResult.items.size()).append(" ").append(unit)
                        .append("，已勾选 ").append(selectedCount())
                        .append(" ").append(unit).append("。");
                java.util.List<ScanEngine.Item> sel =
                        new java.util.ArrayList<ScanEngine.Item>();
                for (int i = 0; i < scanResult.items.size(); i++) {
                    if (scanResult.items.get(i).selected) {
                        sel.add(scanResult.items.get(i));
                    }
                }
                downloadedIds.clear();
                if (!sel.isEmpty()) {
                    DlState st = loadDlState(
                            ScanEngine.selectionSignature(sel));
                    if (st != null) {
                        downloadedIds.addAll(st.done);
                    }
                }
                if (!downloadedIds.isEmpty()) {
                    sb.append("已下载 ").append(downloadedIds.size())
                            .append(" ").append(unit).append("。");
                }
                if (adapter != null) {
                    adapter.notifyDataSetChanged();
                }
                String missing = ScanEngine.missingText(scanResult);
                if (missing.length() > 0) {
                    sb.append("\n").append(missing);
                }
                summaryText.setText(sb.toString());
                summaryText.setVisibility(View.VISIBLE);
                selectRow.setVisibility(View.VISIBLE);
                updateItemListHeight();
                downloadBtn.setEnabled(!running && selectedCount() > 0);
            }
        });
    }

    // ------------------------------------------------------------ 保存文件夹

    private String storedTreeUri() {
        return getSharedPreferences("novel", MODE_PRIVATE).getString("tree_uri", "");
    }

    private void chooseFolder() {
        try {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                    | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                    | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
            startActivityForResult(intent, REQUEST_TREE);
        } catch (Exception e) {
            Toast.makeText(this, "这台手机打不开文件夹选择器，先用默认 Download",
                    Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null) {
            return;
        }
        if (requestCode == REQUEST_IMPORT_FILE) {
            importPickedFile(data);
            return;
        }
        if (requestCode != REQUEST_TREE) {
            return;
        }
        Uri uri = data.getData();
        if (uri == null) {
            return;
        }
        try {
            int flags = data.getFlags()
                    & (Intent.FLAG_GRANT_READ_URI_PERMISSION
                            | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            getContentResolver().takePersistableUriPermission(uri, flags);
        } catch (Exception e) {
            log("这个文件夹的长期权限没拿到，重启后可能要重选。");
        }
        getSharedPreferences("novel", MODE_PRIVATE).edit()
                .putString("tree_uri", uri.toString()).apply();
        updateFolderLabel();
        log("保存位置已改为所选文件夹「" + treeDisplayName(uri.toString()) + "」。");
    }

    private void useDefaultFolder() {
        String old = storedTreeUri();
        if (old.length() > 0) {
            try {
                getContentResolver().releasePersistableUriPermission(Uri.parse(old),
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                                | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            } catch (Exception ignored) {
            }
        }
        getSharedPreferences("novel", MODE_PRIVATE).edit().remove("tree_uri").apply();
        updateFolderLabel();
        log("保存位置已改回默认 Download（下载）文件夹。");
    }

    private boolean treePermissionHeld(String treeUri) {
        try {
            List<UriPermission> perms = getContentResolver().getPersistedUriPermissions();
            for (int i = 0; i < perms.size(); i++) {
                if (perms.get(i).getUri().toString().equals(treeUri)
                        && perms.get(i).isWritePermission()) {
                    return true;
                }
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    private String treeDisplayName(String treeUri) {
        try {
            String docId = DocumentsContract.getTreeDocumentId(Uri.parse(treeUri));
            String name = docId;
            int colon = docId.lastIndexOf(':');
            if (colon >= 0 && colon + 1 < docId.length()) {
                name = docId.substring(colon + 1);
            }
            int slash = name.lastIndexOf('/');
            if (slash >= 0 && slash + 1 < name.length()) {
                name = name.substring(slash + 1);
            }
            name = URLDecoder.decode(name, "UTF-8");
            return name.length() > 0 ? name : "所选文件夹";
        } catch (Exception e) {
            return "所选文件夹";
        }
    }

    private void updateFolderLabel() {
        String treeUri = storedTreeUri();
        if (treeUri.length() == 0) {
            folderText.setText("保存到：Download");
        } else if (treePermissionHeld(treeUri)) {
            folderText.setText("保存到：" + treeDisplayName(treeUri));
        } else {
            folderText.setText("保存到：" + treeDisplayName(treeUri)
                    + "（权限可能已失效）");
        }
    }

    // ------------------------------------------------------------ 日志/状态

    /** 全屏日志页：整屏上下滑动，顶部返回/复制，打开定位到最新一行。 */
    private void buildLogPage() {
        logPage = new LinearLayout(this);
        logPage.setOrientation(LinearLayout.VERTICAL);
        logPage.setBackgroundColor(pal.bg);
        logPage.setTag(TAG_BG);
        logPage.setVisibility(View.GONE);
        LinearLayout topRow = new LinearLayout(this);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(android.view.Gravity.CENTER_VERTICAL);
        topRow.setPadding(dp(12), dp(10), dp(12), dp(6));
        Button backBtn = makeButton("返回", false, true);
        backBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                closeLogPage();
            }
        });
        TextView title = new TextView(this);
        title.setText("日志");
        title.setTextSize(16);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(pal.text);
        title.setTag(TAG_TEXT);
        title.setGravity(android.view.Gravity.CENTER);
        copyLogBtn = makeButton("复制日志", false, true);
        copyLogBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                copyLog();
            }
        });
        topRow.addView(backBtn, weightParams(0.8f));
        topRow.addView(title, weightParams(2f));
        topRow.addView(copyLogBtn, weightParams(1f));
        logPage.addView(topRow);
        logPage.addView(makeDivider(0, 0));

        logScroll = new ScrollView(this);
        logScroll.setBackgroundColor(pal.bg);
        logScroll.setTag(TAG_BG);
        logScroll.setScrollbarFadingEnabled(false);
        logScroll.setVerticalScrollBarEnabled(true);
        logScroll.setFillViewport(true);
        logScroll.setOnScrollChangeListener(
                new View.OnScrollChangeListener() {
                    @Override
                    public void onScrollChange(View v, int x, int y,
                                               int oldX, int oldY) {
                        // 滑到底才跟随新日志；上滑看旧日志时不拽走
                        int range = logText.getHeight()
                                - logScroll.getHeight();
                        logStickBottom = range <= 0 || y >= range - dp(24);
                    }
                });
        logText = new TextView(this);
        logText.setTextSize(13);
        logText.setTextColor(pal.text);
        logText.setTag(TAG_TEXT);
        logText.setLineSpacing(0, 1.3f);
        logText.setPadding(dp(16), dp(12), dp(16), dp(32));
        logScroll.addView(logText, new ScrollView.LayoutParams(
                ScrollView.LayoutParams.MATCH_PARENT,
                ScrollView.LayoutParams.WRAP_CONTENT));
        logPage.addView(logScroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        rootFrame.addView(logPage, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));
    }

    private void openLogPage() {
        if (logPage == null) {
            return;
        }
        logPageOpen = true;
        logPage.setVisibility(View.VISIBLE);
        logPage.bringToFront();
        logStickBottom = true;
        logScroll.post(new Runnable() {
            @Override
            public void run() {
                logScroll.fullScroll(View.FOCUS_DOWN);
            }
        });
    }

    private void closeLogPage() {
        logPageOpen = false;
        if (logPage != null) {
            logPage.setVisibility(View.GONE);
        }
    }

    /**
     * 出错/没搜全时自动打开全屏日志让他看见原因；成功时不打扰。
     * 只在下载页自动打开，在书架/阅读时不把人拽走。
     */
    private void expandLog() {
        ui.post(new Runnable() {
            @Override
            public void run() {
                if (!logPageOpen && currentPage == PAGE_DOWNLOAD) {
                    openLogPage();
                }
            }
        });
    }

    private void copyLog() {
        ClipboardManager cm = (ClipboardManager)
                getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText(
                    "看下日志", logText.getText()));
            Toast.makeText(this, "日志已复制，可以粘贴发出来",
                    Toast.LENGTH_SHORT).show();
        }
    }

    /** 扫描说明里有没有「没搜全/失败」类提示，有就自动展开日志。 */
    private boolean hasProblemNote(ScanEngine.Result result) {
        if (result == null) {
            return false;
        }
        // 只认结论性提示，不认单次尝试诊断，免得重试成功后还自动展开
        String[] keys = {"没找到其他段", "没搜到", "不是全本",
                "可能不全", "没法自动找", "没找到站内搜索框"};
        for (int i = 0; i < result.notes.size(); i++) {
            String note = result.notes.get(i);
            for (int k = 0; k < keys.length; k++) {
                if (note.contains(keys[k])) {
                    return true;
                }
            }
        }
        return false;
    }

    private void log(final String msg) {
        ui.post(new Runnable() {
            @Override
            public void run() {
                if (logText.getText().length() > 0) {
                    logText.append("\n");
                }
                logText.append(msg);
                // 日志累积显示不互相覆盖；太长时只截掉最旧的，
                // 最近的扫描/搜索诊断始终保留
                CharSequence all = logText.getText();
                if (all.length() > 30000) {
                    String tail = all.subSequence(all.length() - 24000,
                            all.length()).toString();
                    int nl = tail.indexOf('\n');
                    logText.setText(nl >= 0 ? tail.substring(nl + 1) : tail);
                }
                if (logPageOpen && logStickBottom) {
                    logScroll.post(new Runnable() {
                        @Override
                        public void run() {
                            logScroll.fullScroll(View.FOCUS_DOWN);
                        }
                    });
                }
            }
        });
    }

    private void setStatus(final String msg) {
        ui.post(new Runnable() {
            @Override
            public void run() {
                statusText.setText(msg);
            }
        });
    }

    private void setRunningUi(final boolean isRunning) {
        ui.post(new Runnable() {
            @Override
            public void run() {
                scanBtn.setEnabled(!isRunning);
                joinBtn.setEnabled(!isRunning);
                urlInput.setEnabled(!isRunning);
                fileNameInput.setEnabled(!isRunning);
                folderBtn.setEnabled(!isRunning);
                defaultFolderBtn.setEnabled(!isRunning);
                stopBtn.setEnabled(isRunning);
                downloadBtn.setEnabled(!isRunning && selectedCount() > 0);
                adapter.notifyDataSetChanged();
                if (isRunning) {
                    getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                } else {
                    getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                }
            }
        });
    }

    // ------------------------------------------------------------ 扫描

    private String normalizeInputUrl() {
        String url = urlInput.getText().toString().trim();
        if (url.length() == 0) {
            return "";
        }
        if (!url.toLowerCase().startsWith("http://")
                && !url.toLowerCase().startsWith("https://")) {
            url = "https://" + url;
        }
        return url;
    }

    private void startScan(final boolean join) {
        if (running) {
            return;
        }
        final String url = normalizeInputUrl();
        if (url.length() == 0) {
            Toast.makeText(this, "先粘贴网址", Toast.LENGTH_LONG).show();
            return;
        }
        if (join && scanResult == null) {
            Toast.makeText(this, "先扫一次，再用「加入扫描」补分部", Toast.LENGTH_LONG).show();
            return;
        }
        // 不保存网址：退出重进网址栏空白（见 onCreate）
        running = true;
        stopRequested = false;
        setRunningUi(true);
        setStatus(join ? "正在加入扫描……" : "正在扫描……");
        log(join ? "—— 加入扫描：把这个网址的分部并入清单 ——"
                : "—— 开始扫描，只读页面列清单，不生成文件 ——");
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                scanInBackground(url, join);
            }
        }, "novel-scan");
        t.start();
    }


    // ------------------------------------------------------------ 站点搜索
    private final java.util.List<String[]> sites =
            new java.util.ArrayList<String[]>();
    private int currentSite = 0;
    private Button siteBtn;
    private EditText keywordInput;

    private void loadSites() {
        sites.clear();
        String saved = getSharedPreferences("novel", MODE_PRIVATE)
                .getString("sites", "");
        if (saved.length() > 0) {
            for (String line : saved.split("\n")) {
                String[] p = line.split("\t", 2);
                if (p.length == 2) {
                    sites.add(p);
                }
            }
        }
        if (sites.isEmpty()) {
            sites.add(new String[]{"cool18",
                    "https://www.cool18.com/search.php?keyword={q}&sa="
                            + "%E5%85%A8%E6%88%90%E4%BA%BA%E5%8C%BA%E6%90%9C%E7%B4%A2"});
        }
        currentSite = getSharedPreferences("novel", MODE_PRIVATE)
                .getInt("site_idx", 0);
        if (currentSite < 0 || currentSite >= sites.size()) {
            currentSite = 0;
        }
        if (siteBtn != null) {
            siteBtn.setText(sites.get(currentSite)[0] + " ▾");
        }
    }

    private void saveSites() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < sites.size(); i++) {
            if (i > 0) sb.append("\n");
            sb.append(sites.get(i)[0]).append("\t").append(sites.get(i)[1]);
        }
        getSharedPreferences("novel", MODE_PRIVATE).edit()
                .putString("sites", sb.toString())
                .putInt("site_idx", currentSite).apply();
        if (siteBtn != null && !sites.isEmpty()) {
            siteBtn.setText(sites.get(currentSite)[0] + " ▾");
        }
    }

    private void showSiteMenu() {
        final String[] names = new String[sites.size()];
        for (int i = 0; i < sites.size(); i++) {
            names[i] = sites.get(i)[0];
        }
        showStyled(new AlertDialog.Builder(this, darkMode
                ? android.R.style.Theme_Material_Dialog_Alert
                : android.R.style.Theme_Material_Light_Dialog_Alert)
                .setTitle("选择站点")
                .setItems(names, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        currentSite = which;
                        saveSites();
                    }
                })
                .setPositiveButton("添加站点",
                        new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface d, int w) {
                                showAddSite();
                            }
                        })
                .setNegativeButton("删除当前",
                        new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface d, int w) {
                                if (sites.size() > 1) {
                                    sites.remove(currentSite);
                                    currentSite = 0;
                                    saveSites();
                                } else {
                                    Toast.makeText(MainActivity.this,
                                            "至少留一个站点",
                                            Toast.LENGTH_SHORT).show();
                                }
                            }
                        })
                );
    }

    // ------------------------------------------------------------ app 内更新
    private boolean checkingUpdate = false;

    private void checkUpdate(final boolean manual) {
        if (checkingUpdate) return;
        checkingUpdate = true;
        if (manual) {
            Toast.makeText(this, "正在检查更新……", Toast.LENGTH_SHORT).show();
        }
        new Thread(new Runnable() {
            @Override
            public void run() {
                String tag = "";
                String apkUrl = "";
                try {
                    Fetcher f = new Fetcher();
                    f.setLimits(2, 8000, 12000);
                    Fetcher.Result r = f.fetch(
                            "https://api.github.com/repos/a87720/kanxia"
                                    + "/releases/latest?t="
                                    + System.currentTimeMillis());
                    java.util.regex.Matcher tm = java.util.regex.Pattern
                            .compile("\"tag_name\"\\s*:\\s*\"v?([0-9.]+)\"")
                            .matcher(r.html);
                    if (tm.find()) tag = tm.group(1);
                    java.util.regex.Matcher um = java.util.regex.Pattern
                            .compile("\"browser_download_url\"\\s*:\\s*\""
                                    + "(https://[^\"]+kanxia[^\"]*\\.apk)\"")
                            .matcher(r.html);
                    if (um.find()) apkUrl = um.group(1);
                } catch (Exception e) {
                    // 备用线路：直接读 Release 页面
                    try {
                        Fetcher f2 = new Fetcher();
                        f2.setLimits(2, 8000, 12000);
                        Fetcher.Result r2 = f2.fetch(
                                "https://github.com/a87720/kanxia"
                                        + "/releases/latest");
                        java.util.regex.Matcher tm2 =
                                java.util.regex.Pattern.compile(
                                        "/releases/tag/v([0-9.]+)")
                                        .matcher(r2.finalUrl + r2.html);
                        if (tm2.find()) tag = tm2.group(1);
                        java.util.regex.Matcher um2 =
                                java.util.regex.Pattern.compile(
                                        "(/a87720/kanxia/releases/download/"
                                                + "v[0-9.]+/kanxia[^\"]*"
                                                + "\\.apk)")
                                        .matcher(r2.html);
                        if (um2.find()) {
                            apkUrl = "https://github.com" + um2.group(1);
                        } else if (tag.length() > 0) {
                            apkUrl = "https://github.com/a87720/kanxia"
                                    + "/releases/download/v" + tag
                                    + "/kanxia-" + tag + ".apk";
                        }
                    } catch (Exception ignored) {
                    }
                }
                final String fTag = tag;
                final String fUrl = apkUrl;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        checkingUpdate = false;
                        String cur;
                        try {
                            cur = getPackageManager().getPackageInfo(
                                    getPackageName(), 0).versionName;
                        } catch (Exception e) {
                            cur = "0";
                        }
                        if (fTag.length() == 0 || fUrl.length() == 0) {
                            if (manual) {
                                Toast.makeText(MainActivity.this,
                                        "检查更新失败，网络或 GitHub 不通",
                                        Toast.LENGTH_SHORT).show();
                            }
                            return;
                        }
                        if (!isNewerVersion(fTag, cur)) {
                            if (manual) {
                                Toast.makeText(MainActivity.this,
                                        "已是最新版 v" + cur,
                                        Toast.LENGTH_SHORT).show();
                            }
                            return;
                        }
                        showStyled(new AlertDialog.Builder(MainActivity.this,
                                darkMode
                                ? android.R.style.Theme_Material_Dialog_Alert
                                : android.R.style.Theme_Material_Light_Dialog_Alert)
                                .setTitle("有新版 v" + fTag)
                                .setMessage("当前 v" + cur
                                        + "。下载后直接覆盖安装，"
                                        + "不用删旧包。")
                                .setPositiveButton("立即更新",
                                        new DialogInterface.OnClickListener() {
                                            @Override
                                            public void onClick(
                                                    DialogInterface d, int w) {
                                                downloadUpdate(fUrl);
                                            }
                                        })
                                .setNegativeButton("以后再说", null));
                    }
                });
            }
        }).start();
    }

    private boolean isNewerVersion(String a, String b) {
        String[] pa = a.split("\\.");
        String[] pb = b.split("\\.");
        for (int i = 0; i < Math.max(pa.length, pb.length); i++) {
            int va = i < pa.length ? parseIntSafe(pa[i]) : 0;
            int vb = i < pb.length ? parseIntSafe(pb[i]) : 0;
            if (va != vb) return va > vb;
        }
        return false;
    }

    private int parseIntSafe(String s) {
        try {
            return Integer.parseInt(s.replaceAll("[^0-9]", ""));
        } catch (Exception e) {
            return 0;
        }
    }

    private void downloadUpdate(final String url) {
        Toast.makeText(this, "正在下载更新……", Toast.LENGTH_SHORT).show();
        new Thread(new Runnable() {
            @Override
            public void run() {
                String error = "";
                try {
                    java.io.File dir = new java.io.File(
                            getCacheDir(), "update");
                    if (!dir.exists()) dir.mkdirs();
                    java.io.File out = new java.io.File(dir, "kanxia.apk");
                    String u = url;
                    for (int hop = 0; hop <= 6; hop++) {
                        java.net.HttpURLConnection conn =
                                (java.net.HttpURLConnection)
                                        new java.net.URL(u).openConnection();
                        conn.setInstanceFollowRedirects(false);
                        conn.setConnectTimeout(10000);
                        conn.setReadTimeout(30000);
                        conn.setRequestProperty("User-Agent",
                                Fetcher.userAgent());
                        int code = conn.getResponseCode();
                        if (code >= 300 && code < 400) {
                            u = new java.net.URL(new java.net.URL(u),
                                    conn.getHeaderField("Location"))
                                    .toExternalForm();
                            conn.disconnect();
                            continue;
                        }
                        if (code != 200) {
                            throw new java.io.IOException(
                                    "网站返回 " + code);
                        }
                        java.io.InputStream in = conn.getInputStream();
                        java.io.FileOutputStream fos =
                                new java.io.FileOutputStream(out);
                        byte[] buf = new byte[65536];
                        int n;
                        while ((n = in.read(buf)) > 0) {
                            fos.write(buf, 0, n);
                        }
                        fos.close();
                        in.close();
                        conn.disconnect();
                        break;
                    }
                    if (!out.exists() || out.length() < 100000) {
                        throw new java.io.IOException("下载不完整");
                    }
                } catch (Exception e) {
                    error = e.getMessage() == null ? "下载失败" : e.getMessage();
                }
                final String fError = error;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (fError.length() > 0) {
                            Toast.makeText(MainActivity.this,
                                    "更新下载失败：" + fError,
                                    Toast.LENGTH_LONG).show();
                            return;
                        }
                        Intent intent = new Intent(Intent.ACTION_VIEW);
                        intent.setDataAndType(Uri.parse(
                                "content://com.dali.noveldownloader.update"
                                        + "/kanxia.apk"),
                                "application/vnd.android.package-archive");
                        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                                | Intent.FLAG_ACTIVITY_NEW_TASK);
                        try {
                            startActivity(intent);
                        } catch (Exception e) {
                            Toast.makeText(MainActivity.this,
                                    "打不开安装器：" + e.getMessage(),
                                    Toast.LENGTH_LONG).show();
                        }
                    }
                });
            }
        }).start();
    }

    private void showAddSite() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(8), dp(20), 0);
        final EditText urlIn = makeInput(
                "搜索网址，关键词处写 {q}", 14);
        urlIn.setHint("如 https://example.com/search?q={q}");
        final EditText nameIn = makeInput("站点名（自己填时才需要）", 15);
        final android.widget.RadioGroup naming =
                new android.widget.RadioGroup(this);
        String[] labels = {"按域名命名", "按标题命名（自动抓取）",
                "按前缀命名", "自己填名字"};
        for (int i = 0; i < labels.length; i++) {
            android.widget.RadioButton rb =
                    new android.widget.RadioButton(this);
            rb.setText(labels[i]);
            rb.setTextSize(15);
            rb.setTextColor(darkMode ? 0xFFF2F2F2 : 0xFF111111);
            rb.setId(i + 1);
            naming.addView(rb);
        }
        naming.check(1);
        nameIn.setVisibility(View.GONE);
        naming.setOnCheckedChangeListener(
                new android.widget.RadioGroup.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(
                            android.widget.RadioGroup g, int id) {
                        nameIn.setVisibility(id == 4
                                ? View.VISIBLE : View.GONE);
                    }
                });
        box.addView(urlIn);
        box.addView(naming);
        box.addView(nameIn);
        showStyled(new AlertDialog.Builder(this, darkMode
                ? android.R.style.Theme_Material_Dialog_Alert
                : android.R.style.Theme_Material_Light_Dialog_Alert)
                .setTitle("添加站点")
                .setMessage("在浏览器里搜一次，把搜索结果页网址复制过来，"
                        + "把关键词换成 {q}。名字选一种方式自动生成。")
                .setView(box)
                .setPositiveButton("保存",
                        new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface d, int w) {
                                final String tpl = urlIn.getText()
                                        .toString().trim();
                                if (tpl.length() == 0) {
                                    Toast.makeText(MainActivity.this,
                                            "搜索网址要填",
                                            Toast.LENGTH_SHORT).show();
                                    return;
                                }
                                final int mode =
                                        naming.getCheckedRadioButtonId();
                                final String manualName = nameIn.getText()
                                        .toString().trim();
                                if (mode == 4 && manualName.length() == 0) {
                                    Toast.makeText(MainActivity.this,
                                            "站点名要填",
                                            Toast.LENGTH_SHORT).show();
                                    return;
                                }
                                Toast.makeText(MainActivity.this,
                                        "正在识别搜索方式……",
                                        Toast.LENGTH_SHORT).show();
                                new Thread(new Runnable() {
                                    @Override
                                    public void run() {
                                        final String resolved =
                                                tpl.contains("{q}") ? tpl
                                                : discoverSearchTemplate(tpl);
                                        String name;
                                        if (mode == 4) {
                                            name = manualName;
                                        } else if (mode == 2) {
                                            name = fetchSiteTitle(tpl);
                                            if (name.length() == 0) {
                                                name = siteNameByHost(
                                                        tpl, false);
                                            }
                                        } else {
                                            name = siteNameByHost(
                                                    tpl, mode == 3);
                                        }
                                        final String finalName = name;
                                        runOnUiThread(new Runnable() {
                                            @Override
                                            public void run() {
                                                if (resolved.length() == 0) {
                                                    Toast.makeText(
                                                            MainActivity.this,
                                                            "没找到搜索框，"
                                                            + "请粘搜索结果页网址"
                                                            + "并把关键词换成 {q}",
                                                            Toast.LENGTH_LONG)
                                                            .show();
                                                    return;
                                                }
                                                addSite(finalName, resolved);
                                            }
                                        });
                                    }
                                }).start();
                            }
                        })
                .setNegativeButton("取消", null)
                );
    }

    /** 网址没写 {q} 时抓页面找搜索表单，拼成带 {q} 的模板。 */
    private String discoverSearchTemplate(String tpl) {
        try {
            String url = tpl.startsWith("http") ? tpl : "https://" + tpl;
            Fetcher f = new Fetcher();
            f.setLimits(2, 8000, 12000);
            Fetcher.Result page = f.fetch(url);
            ScanEngine.SearchForm form = ScanEngine.findSearchForm(
                    page.html, page.finalUrl, page.charset);
            if (form == null || !"get".equals(form.method)
                    || form.keywordField.length() == 0) {
                return "";
            }
            StringBuilder sb = new StringBuilder(form.action);
            sb.append(form.action.contains("?") ? "&" : "?");
            boolean first = true;
            java.util.Set<String> keys =
                    new java.util.LinkedHashSet<String>(form.params.keySet());
            keys.add(form.keywordField);
            for (String k : keys) {
                if (!first) sb.append("&");
                first = false;
                sb.append(java.net.URLEncoder.encode(k, "UTF-8"))
                        .append("=");
                if (k.equals(form.keywordField)) {
                    sb.append("{q}");
                } else {
                    String v = form.params.get(k);
                    sb.append(java.net.URLEncoder.encode(
                            v == null ? "" : v, "UTF-8"));
                }
            }
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }

    private void addSite(String name, String tpl) {
        for (int i = 0; i < sites.size(); i++) {
            if (sites.get(i)[1].equals(tpl)) {
                sites.get(i)[0] = name;
                currentSite = i;
                saveSites();
                Toast.makeText(this, "已更新站点：" + name,
                        Toast.LENGTH_SHORT).show();
                return;
            }
        }
        sites.add(new String[]{name, tpl});
        currentSite = sites.size() - 1;
        saveSites();
        Toast.makeText(this, "已添加站点：" + name,
                Toast.LENGTH_SHORT).show();
    }

    /** prefixOnly=true 只取域名第一段，如 cool18；否则取完整域名。 */
    private String siteNameByHost(String tpl, boolean prefixOnly) {
        try {
            String host = new java.net.URL(
                    tpl.replace("{q}", "test")).getHost();
            if (host == null || host.length() == 0) return "站点";
            if (host.startsWith("www.")) host = host.substring(4);
            if (prefixOnly) {
                int dot = host.indexOf('.');
                if (dot > 0) host = host.substring(0, dot);
            }
            return host;
        } catch (Exception e) {
            return "站点";
        }
    }

    /** 抓站点首页标题作名字，抓不到返回空串由域名兜底。 */
    private String fetchSiteTitle(String tpl) {
        try {
            java.net.URL u = new java.net.URL(tpl.replace("{q}", "test"));
            String home = u.getProtocol() + "://" + u.getHost()
                    + (u.getPort() > 0 ? ":" + u.getPort() : "") + "/";
            Fetcher.Result r = new Fetcher().fetch(home);
            java.util.regex.Matcher m = java.util.regex.Pattern
                    .compile("(?is)<title[^>]*>(.*?)</title>")
                    .matcher(r.html);
            if (!m.find()) return "";
            String title = m.group(1)
                    .replaceAll("(?is)<[^>]+>", " ")
                    .replace("&amp;", "&").replace("&nbsp;", " ")
                    .replaceAll("\\s+", " ").trim();
            String[] parts = title.split("[-_|\\u2013\\u2014]");
            if (parts.length > 0 && parts[0].trim().length() >= 2) {
                title = parts[0].trim();
            }
            if (title.length() > 16) title = title.substring(0, 16);
            return title;
        } catch (Exception e) {
            return "";
        }
    }

    private void collectSearchHits(java.util.List<NovelParser.Link> links,
                                   String host,
                                   java.util.List<NovelParser.Link> hits,
                                   java.util.Set<String> seen) {
        for (int i = 0; i < links.size() && hits.size() < 300; i++) {
            NovelParser.Link l = links.get(i);
            String text = l.text.trim();
            if (text.length() < 2 || text.length() > 90) continue;
            String linkHost;
            try {
                linkHost = new java.net.URL(l.url).getHost();
            } catch (Exception e) {
                continue;
            }
            boolean engine = host.contains("google.")
                    || host.contains("bing.") || host.contains("baidu.");
            if (engine && l.url.contains("/url?")) {
                String q = null;
                for (String pair : l.url.substring(
                        l.url.indexOf('?') + 1).split("&")) {
                    if (pair.startsWith("q=") || pair.startsWith("url=")) {
                        try {
                            q = java.net.URLDecoder.decode(
                                    pair.substring(pair.indexOf('=') + 1),
                                    "UTF-8");
                        } catch (Exception e) {
                            q = null;
                        }
                    }
                }
                if (q == null || !q.startsWith("http")) continue;
                l = new NovelParser.Link(q, l.text);
            } else if (!linkHost.equalsIgnoreCase(host)) {
                continue;
            }
            if (seen.contains(l.url)) continue;
            String compact = text.replaceAll("\\s+", "");
            if (compact.equals("首页") || compact.equals("登录")
                    || compact.equals("注册")
                    || compact.contains("下一页")) continue;
            seen.add(l.url);
            hits.add(l);
        }
    }

    private void startSiteSearch() {
        final String keyword = keywordInput.getText().toString().trim();
        if (keyword.length() == 0) {
            Toast.makeText(this, "先输入书名关键词", Toast.LENGTH_SHORT).show();
            return;
        }
        if (running) {
            Toast.makeText(this, "正在忙，等一下", Toast.LENGTH_SHORT).show();
            return;
        }
        final String tpl = sites.get(currentSite)[1];
        String enc;
        try {
            enc = java.net.URLEncoder.encode(keyword, "UTF-8");
        } catch (Exception e) {
            enc = keyword;
        }
        final String searchUrl = tpl.contains("{q}")
                ? tpl.replace("{q}", enc) : tpl + enc;
        running = true;
        setRunningUi(true);
        setStatus("正在 " + sites.get(currentSite)[0] + " 搜索《"
                + keyword + "》……");
        log("—— 站内搜索：" + searchUrl + " ——");
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    String useUrl = searchUrl;
                    if (!tpl.contains("{q}")) {
                        String discovered = discoverSearchTemplate(tpl);
                        if (discovered.length() > 0) {
                            String enc2;
                            try {
                                enc2 = java.net.URLEncoder.encode(
                                        keyword, "UTF-8");
                            } catch (Exception e) {
                                enc2 = keyword;
                            }
                            useUrl = discovered.replace("{q}", enc2);
                            final String fixed = discovered;
                            ui.post(new Runnable() {
                                @Override
                                public void run() {
                                    sites.get(currentSite)[1] = fixed;
                                    saveSites();
                                }
                            });
                            log("已自动识别搜索方式：" + discovered);
                        }
                    }
                    Fetcher f = new Fetcher();
                    f.setLimits(3, 6000, 10000);
                    long t0 = System.currentTimeMillis();
                    Fetcher.Result page = null;
                    java.util.List<String> tries =
                            new java.util.ArrayList<String>();
                    tries.add(useUrl);
                    if (useUrl.contains("cool18.com")) {
                        tries.add(ScanEngine.cool18SearchUrl(
                                useUrl, keyword, 1, true));
                        tries.add(useUrl.replace("://www.cool18.com",
                                "://cool18.com"));
                        tries.add(useUrl.replace("https://", "http://"));
                    }
                    Exception lastErr = null;
                    for (int i = 0; i < tries.size(); i++) {
                        try {
                            page = f.fetch(tries.get(i));
                            break;
                        } catch (Exception e) {
                            lastErr = e;
                            if (i + 1 < tries.size()) {
                                log("第 " + (i + 1) + " 条线路失败（"
                                        + e.getMessage() + "），换下一条……");
                            }
                        }
                    }
                    if (page == null) {
                        throw lastErr == null
                                ? new java.io.IOException("搜索失败")
                                : lastErr;
                    }
                    log("搜索页返回，用时 "
                            + ((System.currentTimeMillis() - t0) / 1000)
                            + " 秒，正在整理结果……");
                    java.util.List<NovelParser.Link> links =
                            NovelParser.extractLinks(page.html, page.finalUrl);
                    String host = new java.net.URL(page.finalUrl).getHost();
                    final java.util.List<NovelParser.Link> hits =
                            new java.util.ArrayList<NovelParser.Link>();
                    java.util.Set<String> seen =
                            new java.util.HashSet<String>();
                    collectSearchHits(links, host, hits, seen);
                    // 自动连抓后续页合并（cool18 用 &p=页码，最多 6 页）
                    if (useUrl.contains("cool18.com")) {
                        for (int pageNo = 2; pageNo <= 6; pageNo++) {
                            int before = hits.size();
                            try {
                                Fetcher.Result more = f.fetch(
                                        useUrl + "&p=" + pageNo);
                                collectSearchHits(
                                        NovelParser.extractLinks(
                                                more.html, more.finalUrl),
                                        host, hits, seen);
                            } catch (Exception e) {
                                break;
                            }
                            log("搜索第 " + pageNo + " 页，累计 "
                                    + hits.size() + " 条");
                            if (hits.size() == before) break;
                        }
                    }
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            running = false;
                            setRunningUi(false);
                            if (hits.isEmpty()) {
                                setStatus("没搜到结果，换个关键词试试");
                                log("站内搜索没找到可点的结果。");
                                return;
                            }
                            setStatus("搜到 " + hits.size() + " 条，点一条扫描");
                            final String[] labels = new String[hits.size()];
                            for (int i = 0; i < hits.size(); i++) {
                                labels[i] = hits.get(i).text.trim();
                            }
                            showStyled(new AlertDialog.Builder(
                                    MainActivity.this, darkMode
                                    ? android.R.style.Theme_Material_Dialog_Alert
                                    : android.R.style.Theme_Material_Light_Dialog_Alert)
                                    .setTitle("搜索结果，点一条扫描")
                                    .setItems(labels,
                                            new DialogInterface.OnClickListener() {
                                                @Override
                                                public void onClick(
                                                        DialogInterface d,
                                                        int which) {
                                                    urlInput.setText(
                                                            hits.get(which).url);
                                                    startScan(false);
                                                }
                                            })
                                    .setNegativeButton("取消", null)
                                    );
                        }
                    });
                } catch (final Exception e) {
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            running = false;
                            setRunningUi(false);
                            setStatus("搜索出错");
                            log("站内搜索出错：" + friendlyError(e));
                            expandLog();
                        }
                    });
                }
            }
        }, "site-search");
        t.start();
    }

    private void scanInBackground(String url, boolean join) {
        PowerManager.WakeLock wakeLock = acquireWakeLock();
        try {
            fetcher = new Fetcher();
            fetcher.setReferer(url);
            final boolean[] firstFetch = {true};
            ScanEngine.FormPageSource source = new ScanEngine.FormPageSource() {
                @Override
                public Fetcher.Result fetch(String u) throws IOException {
                    if (!firstFetch[0]) {
                        fetcher.sleepInterruptible(900);
                    }
                    firstFetch[0] = false;
                    return fetcher.fetch(u);
                }

                @Override
                public Fetcher.Result fetchForm(String actionUrl, String method,
                                                Map<String, String> params,
                                                String charset) throws IOException {
                    if (!firstFetch[0]) {
                        fetcher.sleepInterruptible(900);
                    }
                    firstFetch[0] = false;
                    return fetcher.fetchForm(actionUrl, method, params, charset);
                }
            };
            ScanEngine.Listener listener = new ScanEngine.Listener() {
                @Override
                public void onProgress(String msg) {
                    log(msg);
                    setStatus(msg);
                }

                @Override
                public boolean isStopped() {
                    return stopRequested;
                }
            };
            String knownCore = customScanCore.length() >= 2
                    ? customScanCore
                    : (join && scanResult != null ? scanResult.coreName : null);
            final ScanEngine.Result result = ScanEngine.scan(url, knownCore, source, listener);
            for (int i = 0; i < result.notes.size(); i++) {
                log(result.notes.get(i));
            }
            ui.post(new Runnable() {
                @Override
                public void run() {
                    if (result.needsGroupChoice) {
                        showGroupChoice(result, join);
                        return;
                    }
                    applyScanResult(result, join);
                }
            });
            // 等界面更新后再报状态（summary 在主线程算）
            if (result.needsGroupChoice) {
                setStatus("这一页有多本书，请先选要下载哪一本");
            } else if (result.items.isEmpty() && !join) {
                setStatus("没找到章节，换个目录页或分部网址试试");
                log("这一页没找到章节。可以换目录页网址，或先扫一个分部再用「加入扫描」补。");
                expandLog();
            } else {
                setStatus("扫描完成");
            }
        } catch (Exception e) {
            if (stopRequested) {
                setStatus("扫描已停止");
                log("扫描已停止。");
            } else {
                setStatus("扫描出错");
                log("扫描出错：" + friendlyError(e));
                expandLog();
            }
        } finally {
            releaseWakeLock(wakeLock);
            running = false;
            setRunningUi(false);
            updateSummary();
        }
    }

    /** 扫描结果落到界面：新扫描替换清单，加入扫描并入已有清单。 */
    private void applyScanResult(ScanEngine.Result result, boolean join) {
        if (join && scanResult != null) {
            int before = scanResult.items.size();
            ScanEngine.mergeInto(scanResult, result);
            log("加入扫描完成：清单从 " + before + " 项变成 "
                    + scanResult.items.size() + " 项，已重新按章节顺序排好。");
        } else {
            scanResult = result;
            fileNameInput.setText(result.bookName);
        }
        adapter.notifyDataSetChanged();
        updateSummary();
        String missing = ScanEngine.missingText(scanResult);
        if (missing.length() > 0) {
            log("缺章/缺段提示：" + missing);
        }
        if (missing.length() > 0 || hasProblemNote(result)) {
            expandLog();
        }
    }

    /** 这一页有多本书时弹选择框，选了哪本再列哪本的段清单。 */
    private void showGroupChoice(final ScanEngine.Result result, final boolean join) {
        final String[] labels = new String[result.groups.size()];
        for (int i = 0; i < result.groups.size(); i++) {
            labels[i] = result.groups.get(i).label();
        }
        showStyled(new AlertDialog.Builder(this, darkMode
                ? android.R.style.Theme_Material_Dialog_Alert
                : android.R.style.Theme_Material_Light_Dialog_Alert)
                .setTitle("这一页有多本书，选要下载哪一本")
                .setItems(labels, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        ScanEngine.chooseGroup(result, which);
                        log("已选《" + result.bookName + "》，共 "
                                + result.items.size() + " 段，已按章节顺序排好。");
                        applyScanResult(result, join);
                        setStatus("扫描完成");
                    }
                })
                .setNegativeButton("取消", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        setStatus("还没选书，重新扫描即可再选");
                        log("已取消选书，清单没有生成。重新点「扫描章节」可以再选。");
                    }
                })
                );
    }

    // ------------------------------------------------------------ 下载状态

    /** 一份选择一份状态：临时文件、已完成项、输出文件。存应用私有目录。 */
    private static final class DlState {
        String signature = "";
        String destKey = "";       // tree Uri 或 "download"
        String outputUri = "";
        String outputPath = "";
        String outputName = "";
        boolean complete = false;
        final Set<String> done = new HashSet<String>();
    }

    private File stateFile(String signature) {
        return new File(getFilesDir(), "state2_" + sha1(signature) + ".txt");
    }

    private File tempFile(String signature) {
        return new File(getFilesDir(), "dl_" + sha1(signature) + ".tmp");
    }

    private DlState loadDlState(String signature) {
        File f = stateFile(signature);
        if (!f.exists()) {
            return null;
        }
        DlState st = new DlState();
        st.signature = signature;
        BufferedReader r = null;
        try {
            r = new BufferedReader(new InputStreamReader(new FileInputStream(f), "UTF-8"));
            String line;
            while ((line = r.readLine()) != null) {
                int eq = line.indexOf('=');
                if (eq < 0) {
                    continue;
                }
                String k = line.substring(0, eq);
                String v = line.substring(eq + 1);
                if (k.equals("dest")) {
                    st.destKey = v;
                } else if (k.equals("uri")) {
                    st.outputUri = v;
                } else if (k.equals("path")) {
                    st.outputPath = v;
                } else if (k.equals("name")) {
                    st.outputName = v;
                } else if (k.equals("complete")) {
                    st.complete = v.equals("1");
                } else if (k.equals("done")) {
                    st.done.add(v);
                }
            }
            return st;
        } catch (Exception e) {
            return null;
        } finally {
            if (r != null) {
                try {
                    r.close();
                } catch (IOException ignored) {
                }
            }
        }
    }

    private void saveDlState(DlState st) {
        OutputStream out = null;
        try {
            out = new FileOutputStream(stateFile(st.signature));
            StringBuilder sb = new StringBuilder();
            sb.append("dest=").append(st.destKey).append('\n');
            sb.append("uri=").append(st.outputUri).append('\n');
            sb.append("path=").append(st.outputPath).append('\n');
            sb.append("name=").append(st.outputName).append('\n');
            sb.append("complete=").append(st.complete ? "1" : "0").append('\n');
            for (String id : st.done) {
                sb.append("done=").append(id).append('\n');
            }
            out.write(sb.toString().getBytes("UTF-8"));
            out.flush();
        } catch (Exception ignored) {
            // 状态存不上不致命，只是下次不能续抓
        } finally {
            if (out != null) {
                try {
                    out.close();
                } catch (IOException ignored) {
                }
            }
        }
    }

    private static String sha1(String s) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-1");
            byte[] d = md.digest(s.getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < d.length; i++) {
                sb.append(String.format("%02x", d[i] & 0xFF));
            }
            return sb.toString();
        } catch (Exception e) {
            return String.valueOf(s.hashCode());
        }
    }

    // ------------------------------------------------------------ 下载

    private void startDownload() {
        if (running || scanResult == null) {
            return;
        }
        final List<ScanEngine.Item> selected = new ArrayList<ScanEngine.Item>();
        for (int i = 0; i < scanResult.items.size(); i++) {
            ScanEngine.Item item = scanResult.items.get(i);
            if (item.selected) {
                selected.add(item);
            }
        }
        if (selected.isEmpty()) {
            Toast.makeText(this, "先勾选要下载的章节", Toast.LENGTH_LONG).show();
            return;
        }
        String name = NovelParser.cleanFileName(fileNameInput.getText().toString().trim());
        if (name.toLowerCase().endsWith(".txt")) {
            name = name.substring(0, name.length() - 4).trim();
        }
        if (name.length() == 0) {
            name = scanResult.bookName;
        }
        final String fileBaseName = name;
        running = true;
        stopRequested = false;
        setRunningUi(true);
        setStatus("正在下载已勾选的 " + selected.size() + " 项……");
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                downloadInBackground(selected, fileBaseName);
            }
        }, "novel-download");
        t.start();
    }

    private void downloadInBackground(List<ScanEngine.Item> selected, String fileBaseName) {
        PowerManager.WakeLock wakeLock = acquireWakeLock();
        String signature = ScanEngine.selectionSignature(selected);
        File temp = tempFile(signature);
        DlState st = loadDlState(signature);
        try {
            fetcher = new Fetcher();
            if (st != null && st.complete) {
                log("这份选择上次已下载完，这次重新下载一份新的（不覆盖旧文件）。");
                deleteQuietly(temp);
                st = null;
            }
            if (st == null) {
                st = new DlState();
                st.signature = signature;
            }
            if (st.done.size() > 0 && (!temp.exists() || temp.length() == 0)) {
                log("上次的临时文件不在了，这次从头下载这份选择。");
                st.done.clear();
                st.outputUri = "";
                st.outputPath = "";
                st.outputName = "";
            }
            String currentDest = currentDestKey();
            if ((st.outputUri.length() > 0 || st.outputPath.length() > 0)
                    && !currentDest.equals(st.destKey)) {
                log("保存位置变了，已下载部分会复制到新位置继续。");
                st.outputUri = "";
                st.outputPath = "";
                st.outputName = "";
            }
            if (st.done.size() > 0) {
                log("接着上次续下载：已完成 " + st.done.size() + " 项，跳过不重抓。"
                        + "（选择变了会另起一份，不会混章。）");
            }
            if (!temp.exists() || temp.length() == 0) {
                appendToTemp(temp, fileBaseName + "\n\n");
            }

            int total = selected.size();
            int doneCount = 0;
            String failNote = null;
            for (int i = 0; i < total; i++) {
                ScanEngine.Item item = selected.get(i);
                if (st.done.contains(item.id)) {
                    doneCount++;
                    continue;
                }
                if (stopRequested) {
                    failNote = "已停止。";
                    break;
                }
                setStatus("正在下载第 " + (i + 1) + " / " + total + " 项："
                        + item.title);
                String content;
                boolean fetched = false;
                try {
                    if (item.cachedContent != null && item.cachedContent.length() >= 20) {
                        content = item.cachedContent;
                    } else {
                        content = fetchChapterContent(item);
                        fetched = true;
                    }
                } catch (IOException e) {
                    if (stopRequested) {
                        failNote = "已停止。";
                    } else {
                        failNote = "「" + item.title + "」下载失败（"
                                + friendlyError(e) + "），先停在这里保住顺序。";
                    }
                    break;
                }
                if (content == null || content.trim().length() < 20) {
                    failNote = "「" + item.title + "」没抓到正文，可能是要登录/付费，"
                            + "或网站挡住了，先停在这里保住顺序。";
                    break;
                }
                StringBuilder sb = new StringBuilder();
                if (item.segment) {
                    // 章节段：整段写入，不拆章，段内标题保留在正文里
                    sb.append(ScanEngine.renderSegmentText(item, content));
                } else {
                    if (item.heading && item.title.length() > 0) {
                        sb.append(item.title).append("\n\n");
                    }
                    sb.append(content.trim());
                }
                sb.append("\n\n\n");
                appendToTemp(temp, sb.toString());
                st.done.add(item.id);
                doneCount++;
                saveDlState(st);
                log("[" + (i + 1) + "/" + total + "] " + item.title
                        + "（" + content.trim().length() + " 字）");
                if (doneCount % 100 == 0 && doneCount < total) {
                    // 长下载中途也复制一份到目标位置，防进程被杀时看不到成果
                    finalizeCopy(st, temp, fileBaseName, true);
                }
                if (fetched) {
                    try {
                        fetcher.sleepInterruptible(800);
                    } catch (IOException e) {
                        failNote = "已停止。";
                        break;
                    }
                }
            }

            boolean allDone = st.done.size() >= total;
            boolean copied = false;
            if (st.done.size() > 0) {
                copied = finalizeCopy(st, temp, fileBaseName, false);
                if (copied) {
                    log("已保存到：" + savedWhere(st));
                }
            }
            if (allDone) {
                st.complete = true;
                saveDlState(st);
                long outSize = temp.exists() ? temp.length() : 0;
                deleteQuietly(temp);
                if (copied) {
                    // 下载完成自动入架（续抓完成也走这里）
                    addDownloadedToShelf(st, fileBaseName, total, outSize);
                }
                log("下载完成！共 " + total + " 项，已按章节顺序合并为"
                        + savedWhere(st) + "。");
                setStatus("下载完成！共 " + total + " 项");
                if (!copied) {
                    expandLog();
                }
            } else {
                saveDlState(st);
                if (failNote != null) {
                    log(failNote);
                }
                log("已下载的 " + st.done.size() + " / " + total + " 项已保存。"
                        + "保持同样的勾选，再点「开始下载」即可续上，顺序不会乱。");
                setStatus("未下完，可续下载（" + st.done.size() + " / " + total + "）");
                expandLog();
            }
        } catch (Exception e) {
            if (st != null) {
                try {
                    if (st.done.size() > 0) {
                        finalizeCopy(st, temp, fileBaseName, false);
                    }
                } catch (Exception ignored) {
                }
                saveDlState(st);
            }
            if (stopRequested) {
                setStatus("已停止，可续下载");
                log("已停止。保持同样的勾选，再点「开始下载」即可续上。");
            } else {
                setStatus("下载出错，可续下载");
                log("下载出错：" + friendlyError(e)
                        + "。保持同样的勾选，再点「开始下载」即可续上。");
                expandLog();
            }
        } finally {
            releaseWakeLock(wakeLock);
            running = false;
            setRunningUi(false);
            updateSummary();
        }
    }

    /** 抓一章正文；分章分页（下一页）自动续接拼上。 */
    private String fetchChapterContent(ScanEngine.Item item) throws IOException {
        fetcher.setReferer(item.url);
        Fetcher.Result page;
        try {
            page = fetcher.fetch(item.url);
        } catch (IOException e) {
            // cool18 同段常有重复帖，一条被删会 404：搜同名段换链接重试
            if (!item.url.contains("cool18.com")
                    || e.getMessage() == null
                    || !e.getMessage().contains("404")) {
                throw e;
            }
            log("这段链接 404，搜同名段换一条重试……");
            String search = ScanEngine.cool18SearchUrl(
                    "https://www.cool18.com/search.php", item.title, 1, false);
            Fetcher.Result sr = fetcher.fetch(search);
            java.util.regex.Matcher rm = java.util.regex.Pattern
                    .compile("\\((\\d+)-(\\d+)\\)").matcher(item.title);
            String range = rm.find() ? rm.group(1) + "-" + rm.group(2) : "";
            page = null;
            for (NovelParser.Link l : NovelParser.extractLinks(
                    sr.html, sr.finalUrl)) {
                String compact = l.text.replaceAll("\\s+", "");
                if (!l.url.contains("tid=") || l.url.equals(item.url)) continue;
                if (range.length() > 0 && !compact.contains(range)) continue;
                try {
                    page = fetcher.fetch(l.url);
                    log("换到同名段链接：" + l.url);
                    break;
                } catch (IOException e2) {
                    // 继续试下一条
                }
            }
            if (page == null) throw e;
        }
        String title = NovelParser.chapterTitle(page.html, item.title);
        String content = stripLeadingTitle(NovelParser.extractContent(page.html), title);
        StringBuilder all = new StringBuilder(content);
        Set<String> seen = new HashSet<String>();
        seen.add(page.finalUrl);
        String html = page.html;
        String finalUrl = page.finalUrl;
        for (int hop = 0; hop < 20; hop++) {
            NovelParser.Link next = NovelParser.findNext(html, finalUrl);
            if (next == null
                    || !next.text.replaceAll("\\s+", "").contains("下一页")
                    || seen.contains(next.url)) {
                break;
            }
            seen.add(next.url);
            fetcher.sleepInterruptible(500);
            Fetcher.Result more = fetcher.fetch(next.url);
            String moreContent = stripLeadingTitle(
                    NovelParser.extractContent(more.html), title);
            if (moreContent.trim().length() >= 20) {
                if (all.length() > 0) {
                    all.append("\n\n");
                }
                all.append(moreContent.trim());
            }
            html = more.html;
            finalUrl = more.finalUrl;
        }
        return all.toString();
    }

    private String stripLeadingTitle(String content, String title) {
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

    private void appendToTemp(File temp, String text) throws IOException {
        OutputStream out = new FileOutputStream(temp, true);
        try {
            out.write(text.getBytes("UTF-8"));
            out.flush();
        } finally {
            out.close();
        }
    }

    private void deleteQuietly(File f) {
        try {
            if (f.exists()) {
                f.delete();
            }
        } catch (Exception ignored) {
        }
    }

    private String friendlyError(Exception e) {
        String msg = e.getMessage();
        if (msg == null || msg.length() == 0) {
            msg = e.getClass().getSimpleName();
        }
        return msg;
    }

    private PowerManager.WakeLock acquireWakeLock() {
        try {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            if (pm != null) {
                PowerManager.WakeLock wl = pm.newWakeLock(
                        PowerManager.PARTIAL_WAKE_LOCK, "noveldownloader:work");
                wl.setReferenceCounted(false);
                wl.acquire(6 * 60 * 60 * 1000L);
                return wl;
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private void releaseWakeLock(PowerManager.WakeLock wl) {
        try {
            if (wl != null && wl.isHeld()) {
                wl.release();
            }
        } catch (Exception ignored) {
        }
    }

    // ------------------------------------------------------------ 输出复制

    private String currentDestKey() {
        String treeUri = storedTreeUri();
        return treeUri.length() > 0 ? treeUri : "download";
    }

    private String savedWhere(DlState st) {
        if (st.outputPath.length() > 0) {
            return st.outputPath;
        }
        if ("download".equals(st.destKey)) {
            return "Download（下载）文件夹里的「" + st.outputName + "」";
        }
        return "所选文件夹「" + treeDisplayName(st.destKey) + "」里的「"
                + st.outputName + "」";
    }

    /**
     * 把内部临时文件复制到目标位置。目标文件只在第一次复制时创建，
     * 之后续下载更新同一个文件；同名已有文件不覆盖（自动加后缀）。
     * 所选文件夹写不了时回退 Download 并在日志说明。
     */
    private boolean finalizeCopy(DlState st, File temp, String fileBaseName,
                                 boolean quiet) {
        try {
            if (st.outputUri.length() == 0 && st.outputPath.length() == 0) {
                if (!createOutput(st, fileBaseName)) {
                    if (!quiet) {
                        log("创建保存文件失败，已下载部分还在应用里，"
                                + "换个保存位置再点开始下载即可续上。");
                    }
                    return false;
                }
            }
            copyTempToOutput(st, temp);
            saveDlState(st);
            return true;
        } catch (Exception e) {
            if (!quiet) {
                log("复制到保存位置失败：" + friendlyError(e)
                        + "。已下载部分还在应用里，再点开始下载可重试。");
            }
            return false;
        }
    }

    private boolean createOutput(DlState st, String fileBaseName) {
        String fileName = fileBaseName + ".txt";
        String treeUri = storedTreeUri();
        if (treeUri.length() > 0) {
            try {
                if (!treePermissionHeld(treeUri)) {
                    throw new SecurityException("文件夹权限已失效");
                }
                Uri uri = createInTree(treeUri, fileName);
                if (uri == null) {
                    throw new IOException("所选文件夹里建不了文件");
                }
                st.outputUri = uri.toString();
                st.outputPath = "";
                st.destKey = treeUri;
                st.outputName = queryDisplayName(uri, fileName);
                return true;
            } catch (Exception e) {
                log("所选文件夹写不了（" + friendlyError(e)
                        + "），这次改存到 Download（下载）文件夹。");
            }
        }
        return createInDownload(st, fileBaseName, fileName);
    }

    /** 在所选文件夹里建文件，同名自动加 (1)(2) 后缀，不覆盖。 */
    private Uri createInTree(String treeUriStr, String fileName) throws Exception {
        ContentResolver resolver = getContentResolver();
        Uri treeUri = Uri.parse(treeUriStr);
        String treeDocId = DocumentsContract.getTreeDocumentId(treeUri);
        Set<String> existing = new HashSet<String>();
        Cursor c = null;
        try {
            Uri childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(
                    treeUri, treeDocId);
            c = resolver.query(childrenUri,
                    new String[]{DocumentsContract.Document.COLUMN_DISPLAY_NAME},
                    null, null, null);
            if (c != null) {
                while (c.moveToNext()) {
                    String name = c.getString(0);
                    if (name != null) {
                        existing.add(name);
                    }
                }
            }
        } catch (Exception ignored) {
            // 查不到已有文件名就直接建，系统提供方通常也会自动改名
        } finally {
            if (c != null) {
                c.close();
            }
        }
        String candidate = fileName;
        String base = fileName.endsWith(".txt")
                ? fileName.substring(0, fileName.length() - 4) : fileName;
        int n = 1;
        while (existing.contains(candidate)) {
            candidate = base + " (" + n + ").txt";
            n++;
        }
        Uri parentDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, treeDocId);
        return DocumentsContract.createDocument(
                resolver, parentDocUri, "text/plain", candidate);
    }

    private boolean createInDownload(DlState st, String fileBaseName, String fileName) {
        if (Build.VERSION.SDK_INT >= 29) {
            try {
                ContentResolver resolver = getContentResolver();
                ContentValues values = new ContentValues();
                values.put(MediaStore.Downloads.DISPLAY_NAME, fileName);
                values.put(MediaStore.Downloads.MIME_TYPE, "text/plain");
                values.put(MediaStore.Downloads.RELATIVE_PATH,
                        Environment.DIRECTORY_DOWNLOADS);
                values.put(MediaStore.Downloads.IS_PENDING, 1);
                Uri uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
                if (uri == null) {
                    return false;
                }
                st.outputUri = uri.toString();
                st.outputPath = "";
                st.destKey = "download";
                st.outputName = queryDisplayName(uri, fileName);
                return true;
            } catch (Exception e) {
                return false;
            }
        }
        try {
            File dir = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
            if (dir == null) {
                dir = getFilesDir();
            }
            if (!dir.exists()) {
                dir.mkdirs();
            }
            File f = new File(dir, fileName);
            int n = 1;
            while (f.exists()) {
                f = new File(dir, fileBaseName + " (" + n + ").txt");
                n++;
            }
            st.outputPath = f.getAbsolutePath();
            st.outputUri = "";
            st.destKey = "download";
            st.outputName = f.getName();
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private void copyTempToOutput(DlState st, File temp) throws IOException {
        InputStream in = new FileInputStream(temp);
        OutputStream out = null;
        try {
            if (st.outputUri.length() > 0) {
                out = getContentResolver().openOutputStream(Uri.parse(st.outputUri), "wt");
                if (out == null) {
                    throw new IOException("打不开保存文件");
                }
            } else if (st.outputPath.length() > 0) {
                out = new FileOutputStream(new File(st.outputPath), false);
            } else {
                throw new IOException("还没有保存文件");
            }
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
            out.flush();
        } finally {
            try {
                in.close();
            } catch (IOException ignored) {
            }
            if (out != null) {
                try {
                    out.close();
                } catch (IOException ignored) {
                }
            }
        }
        // MediaStore 新建时带 pending 标记，复制完解除，文件才在 Download 里可见
        if (st.outputUri.length() > 0 && "download".equals(st.destKey)
                && Build.VERSION.SDK_INT >= 29) {
            try {
                ContentValues done = new ContentValues();
                done.put(MediaStore.Downloads.IS_PENDING, 0);
                getContentResolver().update(Uri.parse(st.outputUri), done, null, null);
            } catch (Exception ignored) {
            }
        }
        if (st.outputUri.length() > 0) {
            st.outputName = queryDisplayName(Uri.parse(st.outputUri), st.outputName);
        }
    }

    private String queryDisplayName(Uri uri, String fallback) {
        Cursor c = null;
        try {
            c = getContentResolver().query(uri,
                    new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null);
            if (c != null && c.moveToFirst()) {
                String name = c.getString(0);
                if (name != null && name.length() > 0) {
                    return name;
                }
            }
        } catch (Exception ignored) {
        } finally {
            if (c != null) {
                c.close();
            }
        }
        return fallback;
    }

    // ------------------------------------------------------------ 页面切换

    /** 下载/书架/阅读三页切换，状态互不丢失（同一 Activity 内显隐）。 */
    private void showPage(int page) {
        if (currentPage == PAGE_READER && page != PAGE_READER) {
            saveReaderProgress(true);
        }
        currentPage = page;
        downloadScroll.setVisibility(page == PAGE_DOWNLOAD
                ? View.VISIBLE : View.GONE);
        shelfPage.setVisibility(page == PAGE_SHELF ? View.VISIBLE : View.GONE);
        readerPage.setVisibility(page == PAGE_READER
                ? View.VISIBLE : View.GONE);
        updateBottomNavVisibility();
        if (headerBlock != null) {
            headerBlock.setVisibility(page == PAGE_READER
                    ? View.GONE : View.VISIBLE);
        }
        updateTabStyles();
        if (page == PAGE_SHELF) {
            refreshShelfUi();
        }
        applyWindowColors();
        if (page == PAGE_READER) {
            readerPage.bringToFront();
            if (logPageOpen) {
                closeLogPage();
            }
            // 进阅读先亮一下顶/底栏让人知道在哪，几秒后自动隐藏沉浸
            setReaderBarsVisible(true, true);
        } else {
            ui.removeCallbacks(hideReaderBarsRunnable);
            readerBarsVisible = false;
        }
    }

    /** 沉浸式顶/底栏显隐：点中间呼出，再点中间/翻页/超时自动隐藏。 */
    private void setReaderBarsVisible(boolean visible, boolean autoHide) {
        readerBarsVisible = visible;
        ui.removeCallbacks(hideReaderBarsRunnable);
        if (readerTopBar != null) {
            readerTopBar.setVisibility(visible ? View.VISIBLE : View.GONE);
        }
        if (readerBottomBar != null) {
            readerBottomBar.setVisibility(
                    visible ? View.VISIBLE : View.GONE);
        }
        if (visible && autoHide) {
            ui.postDelayed(hideReaderBarsRunnable, 4000);
        }
    }

    private void updateTabStyles() {
        if (navDownloadIcon == null || navShelfIcon == null) {
            return;
        }
        boolean shelfActive = currentPage == PAGE_SHELF
                || currentPage == PAGE_READER;
        // 选中项与按钮统一：图标黄 #FFD800 色块 + 黑图标黑字；未选中透明底灰字
        int dlColor = shelfActive ? pal.gray : ButtonColors.TEXT;
        int shelfColor = shelfActive ? ButtonColors.TEXT : pal.gray;
        navDownloadIcon.setColorFilter(dlColor);
        navShelfIcon.setColorFilter(shelfColor);
        navDownloadLabel.setTextColor(dlColor);
        navShelfLabel.setTextColor(shelfColor);
        if (navDownloadItem != null) {
            navDownloadItem.setBackground(shelfActive
                    ? flatBg(Color.TRANSPARENT) : flatBg(ButtonColors.BLOCK));
        }
        if (navShelfItem != null) {
            navShelfItem.setBackground(shelfActive
                    ? flatBg(ButtonColors.BLOCK) : flatBg(Color.TRANSPARENT));
        }
        navDownloadLabel.setTypeface(shelfActive
                ? Typeface.DEFAULT : Typeface.DEFAULT_BOLD);
        navShelfLabel.setTypeface(shelfActive
                ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        if (bottomNav != null) {
            bottomNav.setBackgroundColor(pal.navBg);
        }
    }

    /** 底部导航栏：图标+文字（下载/书架），选中亮橙高亮。 */
    private void buildBottomNav(LinearLayout root) {
        navDivider = new View(this);
        navDivider.setBackgroundColor(pal.hairline);
        navDivider.setTag(TAG_DIVIDER);
        root.addView(navDivider, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 1));
        bottomNav = new LinearLayout(this);
        bottomNav.setOrientation(LinearLayout.HORIZONTAL);
        bottomNav.setBackgroundColor(pal.navBg);
        bottomNav.setTag(TAG_BG);
        bottomNav.setPadding(dp(24), dp(6), dp(24), dp(8));
        LinearLayout dl = makeNavItem("ic_nav_download", "下载",
                PAGE_DOWNLOAD);
        navDownloadItem = dl;
        navDownloadIcon = (ImageView) dl.getChildAt(0);
        navDownloadLabel = (TextView) dl.getChildAt(1);
        LinearLayout shelf = makeNavItem("ic_nav_shelf", "书架",
                PAGE_SHELF);
        navShelfItem = shelf;
        navShelfIcon = (ImageView) shelf.getChildAt(0);
        navShelfLabel = (TextView) shelf.getChildAt(1);
        bottomNav.addView(dl, weightParams(1));
        bottomNav.addView(shelf, weightParams(1));
        root.addView(bottomNav, matchWrap());
        updateTabStyles();
    }

    private LinearLayout makeNavItem(String iconName, String label,
                                     final int page) {
        LinearLayout item = new LinearLayout(this);
        item.setOrientation(LinearLayout.VERTICAL);
        item.setGravity(android.view.Gravity.CENTER);
        item.setPadding(0, dp(4), 0, dp(2));
        item.setClickable(true);
        item.setContentDescription(label);
        ImageView icon = new ImageView(this);
        int resId = getResources().getIdentifier(iconName, "drawable",
                getPackageName());
        if (resId != 0) {
            icon.setImageResource(resId);
        }
        icon.setColorFilter(pal.gray);
        item.addView(icon, new LinearLayout.LayoutParams(dp(26), dp(26)));
        TextView text = new TextView(this);
        text.setText(label);
        text.setTextSize(12);
        text.setTextColor(pal.gray);
        text.setGravity(android.view.Gravity.CENTER);
        text.setPadding(0, dp(2), 0, 0);
        item.addView(text);
        item.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showPage(page);
            }
        });
        return item;
    }

    @Override
    public void onBackPressed() {
        if (quarkWebLayer != null
                && quarkWebLayer.getVisibility() == View.VISIBLE) {
            closeQuarkLogin();
        } else if (quarkPageOpen) {
            closeQuarkPage();
        } else if (logPageOpen) {
            closeLogPage();
        } else if (currentPage == PAGE_READER) {
            showPage(PAGE_SHELF);
        } else if (currentPage == PAGE_SHELF) {
            showPage(PAGE_DOWNLOAD);
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        saveReaderProgress(false);
    }

    // ------------------------------------------------------------ 书架数据

    private File shelfFile() {
        return new File(getFilesDir(), "shelf.txt");
    }

    private void loadShelf() {
        try {
            File f = shelfFile();
            if (!f.exists()) {
                return;
            }
            byte[] raw = readAllBytes(new FileInputStream(f), 4 * 1024 * 1024);
            List<Shelf.Book> loaded = Shelf.decode(new String(raw, "UTF-8"));
            synchronized (shelfBooks) {
                shelfBooks.clear();
                shelfBooks.addAll(loaded);
            }
        } catch (Exception ignored) {
            // 书架记录读不出来不致命，空架开始，文件本身还在
        }
    }

    private void saveShelf() {
        synchronized (shelfBooks) {
            Shelf.sort(shelfBooks);
            OutputStream out = null;
            try {
                out = new FileOutputStream(shelfFile(), false);
                out.write(Shelf.encode(shelfBooks).getBytes("UTF-8"));
                out.flush();
            } catch (Exception ignored) {
            } finally {
                if (out != null) {
                    try {
                        out.close();
                    } catch (IOException ignored) {
                    }
                }
            }
        }
    }

    private static byte[] readAllBytes(InputStream in, int maxBytes)
            throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        int n;
        try {
            while ((n = in.read(buf)) > 0) {
                bos.write(buf, 0, n);
                if (bos.size() > maxBytes) {
                    throw new IOException("文件太大（超过 "
                            + (maxBytes / 1024 / 1024) + " MB）");
                }
            }
        } finally {
            try {
                in.close();
            } catch (IOException ignored) {
            }
        }
        return bos.toByteArray();
    }

    /** 下载完成自动入架：同文件去重更新，不重复建条目。 */
    private void addDownloadedToShelf(DlState st, String fileBaseName,
                                      int segmentCount, long fileSize) {
        Shelf.Book book = new Shelf.Book();
        book.uri = st.outputUri;
        book.path = st.outputPath;
        String name = st.outputName.length() > 0 ? st.outputName : fileBaseName;
        if (name.toLowerCase().endsWith(".txt")) {
            name = name.substring(0, name.length() - 4);
        }
        book.title = name;
        book.addedAt = System.currentTimeMillis();
        book.segmentCount = segmentCount;
        book.fileSize = fileSize;
        Shelf.Book onShelf;
        synchronized (shelfBooks) {
            onShelf = Shelf.upsert(shelfBooks, book);
        }
        saveShelf();
        log("已自动加入书架：《" + name + "》，点底部「书架」就能看。");
        // 下载完成自动同步夸克（已登录+选了目录+开了自动同步才跑）
        if (quarkAutoEnabled() && quarkConfigured()) {
            syncBookToQuark(onShelf, false);
        }
        ui.post(new Runnable() {
            @Override
            public void run() {
                if (goShelfBtn != null) {
                    goShelfBtn.setVisibility(View.VISIBLE);
                }
                refreshShelfUi();
            }
        });
    }

    // ------------------------------------------------------------ 书架页

    private void buildShelfPage() {
        LinearLayout importRow = makeRow();
        Button scanFolderBtn = makeButton("扫描保存文件夹导入", false, true);
        scanFolderBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                importFromSaveFolder();
            }
        });
        Button pickFileBtn = makeButton("选文件导入", false, true);
        pickFileBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pickTxtFile();
            }
        });
        importRow.addView(scanFolderBtn, weightParams(1.4f));
        importRow.addView(pickFileBtn, weightParams(1));
        shelfPage.addView(importRow);

        LinearLayout quarkRow = makeRow();
        Button quarkBtn = makeButton("夸克同步", true);
        quarkBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openQuarkPage();
            }
        });
        quarkRow.addView(quarkBtn, weightParams(1));
        shelfPage.addView(quarkRow);

        shelfStatusText = new TextView(this);
        shelfStatusText.setTextSize(13);
        shelfStatusText.setTextColor(pal.gray);
        shelfStatusText.setTag(TAG_GRAY);
        shelfStatusText.setLineSpacing(0, 1.25f);
        shelfStatusText.setPadding(0, dp(6), 0, dp(2));
        shelfStatusText.setVisibility(View.GONE);
        shelfPage.addView(shelfStatusText);

        shelfEmptyText = new TextView(this);
        shelfEmptyText.setText("书架是空的");
        shelfEmptyText.setTextSize(14);
        shelfEmptyText.setTextColor(pal.gray);
        shelfEmptyText.setTag(TAG_GRAY);
        shelfEmptyText.setLineSpacing(0, 1.4f);
        shelfEmptyText.setPadding(0, dp(24), 0, 0);
        shelfPage.addView(shelfEmptyText);

        shelfScroll = new ScrollView(this);
        shelfScroll.setBackgroundColor(pal.bg);
        shelfScroll.setTag(TAG_BG);
        shelfScroll.setFillViewport(true);
        shelfScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        shelfScroll.setScrollbarFadingEnabled(false);
        shelfContent = new LinearLayout(this);
        shelfContent.setOrientation(LinearLayout.VERTICAL);
        shelfContent.setBackgroundColor(pal.bg);
        shelfContent.setTag(TAG_BG);
        shelfContent.setPadding(0, dp(4), 0, dp(16));
        shelfScroll.addView(shelfContent);
        shelfPage.addView(shelfScroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        refreshShelfUi();
    }

    private Shelf.Book shelfBookAt(int position) {
        synchronized (shelfBooks) {
            if (position < 0 || position >= shelfBooks.size()) {
                return null;
            }
            return shelfBooks.get(position);
        }
    }

    /**
     * 书架页重绘：顶部「最近阅读」大封面立在横板上，
     * 下方「全部书籍」三列彩色封面网格（封面+书名+已读%）。
     * 重绘保留滚动位置；深浅切换时也走这里换封面色。
     */
    private void refreshShelfUi() {
        if (shelfContent == null) {
            return;
        }
        final int keepScroll = shelfScroll == null
                ? 0 : shelfScroll.getScrollY();
        List<Shelf.Book> books;
        synchronized (shelfBooks) {
            Shelf.sort(shelfBooks);
            books = new ArrayList<Shelf.Book>(shelfBooks);
        }
        boolean empty = books.isEmpty();
        shelfEmptyText.setVisibility(empty ? View.VISIBLE : View.GONE);
        shelfScroll.setVisibility(empty ? View.GONE : View.VISIBLE);
        shelfContent.removeAllViews();
        if (empty) {
            return;
        }
        // ---- 最近阅读（没读过则最近加入），最多 4 本
        List<Shelf.Book> recent = recentBooks(books);
        boolean anyRead = false;
        for (int i = 0; i < books.size(); i++) {
            if (books.get(i).started()) {
                anyRead = true;
                break;
            }
        }
        shelfContent.addView(sectionHeader(anyRead ? "最近阅读" : "最近加入"));
        // 封面列宽按屏宽均分，与全部书籍网格一致：一屏完整显示 3 本
        float density = getResources().getDisplayMetrics().density;
        int availDp = (int) (getResources().getDisplayMetrics().widthPixels
                / density) - 40; // content 左右内边距各 20dp
        int cellWDp = (availDp - 24) / 3; // 列间距共 24dp
        if (cellWDp < 72) {
            cellWDp = 72;
        }
        int coverHDp = cellWDp * 4 / 3;
        // 最近阅读封面与网格同宽（约 3:4），一屏正好 3 本完整显示，
        // 第 4 本横滑可见；中间一本不再放大，免得把第 3 本挤出屏幕
        HorizontalScrollView recentScroll = new HorizontalScrollView(this);
        recentScroll.setBackgroundColor(pal.bg);
        recentScroll.setHorizontalScrollBarEnabled(false);
        recentScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        LinearLayout recentRow = new LinearLayout(this);
        recentRow.setOrientation(LinearLayout.HORIZONTAL);
        recentRow.setBackgroundColor(pal.bg);
        recentRow.setGravity(android.view.Gravity.BOTTOM);
        recentRow.setPadding(0, dp(8), 0, 0);
        int prevCombo = -1;
        for (int i = 0; i < recent.size(); i++) {
            final Shelf.Book book = recent.get(i);
            LinearLayout cell = new LinearLayout(this);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setBackgroundColor(pal.bg);
            int combo = CoverColors.adjustedCombo(book.title, prevCombo);
            prevCombo = combo;
            cell.addView(makeCover(book, cellWDp, coverHDp, combo));
            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(
                    dp(cellWDp), LinearLayout.LayoutParams.WRAP_CONTENT);
            cp.setMargins(i == 0 ? 0 : dp(12), 0, 0, 0);
            recentRow.addView(cell, cp);
        }
        recentScroll.addView(recentRow);
        shelfContent.addView(recentScroll);
        // 书架横板
        View board = new View(this);
        GradientDrawable boardBg = new GradientDrawable();
        boardBg.setColor(pal.shelfBoard);
        boardBg.setCornerRadius(dp(5));
        board.setBackground(boardBg);
        LinearLayout.LayoutParams boardParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(10));
        boardParams.setMargins(0, 0, 0, dp(18));
        shelfContent.addView(board, boardParams);

        // ---- 全部书籍：每行固定三本、格子固定大小，
        // 列宽按屏宽算，与书籍数量无关（一本也只占一格）
        shelfContent.addView(sectionHeader("全部书籍"));
        LinearLayout gridBox = new LinearLayout(this);
        gridBox.setOrientation(LinearLayout.VERTICAL);
        gridBox.setBackgroundColor(pal.bg);
        gridBox.setPadding(0, dp(8), 0, 0);
        int gridPrevCombo = -1;
        for (int r = 0; r < books.size(); r += 3) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setBackgroundColor(pal.bg);
            for (int c = 0; c < 3; c++) {
                int idx = r + c;
                LinearLayout cell = new LinearLayout(this);
                cell.setOrientation(LinearLayout.VERTICAL);
                cell.setBackgroundColor(pal.bg);
                if (idx < books.size()) {
                    final Shelf.Book book = books.get(idx);
                    int combo = CoverColors.adjustedCombo(book.title,
                            gridPrevCombo);
                    gridPrevCombo = combo;
                    cell.addView(makeCover(book, cellWDp, coverHDp, combo));
                    TextView name = new TextView(this);
                    name.setText(book.title);
                    name.setTextSize(14);
                    name.setTypeface(Typeface.DEFAULT_BOLD);
                    name.setTextColor(pal.text);
                    name.setTag(TAG_TEXT);
                    name.setMaxLines(2);
                    name.setEllipsize(TextUtils.TruncateAt.END);
                    name.setLineSpacing(0, 1.2f);
                    name.setPadding(0, dp(7), 0, 0);
                    cell.addView(name);
                    TextView pct = new TextView(this);
                    pct.setText(percentLabel(book));
                    pct.setTextSize(12);
                    pct.setTextColor(pal.gray);
                    pct.setTag(TAG_GRAY);
                    pct.setPadding(0, dp(2), 0, 0);
                    cell.addView(pct);
                }
                LinearLayout.LayoutParams cp =
                        new LinearLayout.LayoutParams(dp(cellWDp),
                                LinearLayout.LayoutParams.WRAP_CONTENT);
                cp.setMargins(c == 0 ? 0 : dp(12), 0, 0, dp(14));
                row.addView(cell, cp);
            }
            gridBox.addView(row);
        }
        shelfContent.addView(gridBox);
        if (keepScroll > 0 && shelfScroll != null) {
            shelfScroll.post(new Runnable() {
                @Override
                public void run() {
                    shelfScroll.scrollTo(0, keepScroll);
                }
            });
        }
    }

    private TextView sectionHeader(String text) {
        TextView h = new TextView(this);
        h.setText(text);
        h.setTextSize(17);
        h.setTypeface(Typeface.DEFAULT_BOLD);
        h.setTextColor(pal.text);
        h.setTag(TAG_TEXT);
        h.setPadding(dp(2), dp(6), 0, 0);
        return h;
    }

    /** 最近阅读最多 4 本；一本没读过则取最近加入的 4 本。 */
    private List<Shelf.Book> recentBooks(List<Shelf.Book> books) {
        List<Shelf.Book> read = new ArrayList<Shelf.Book>();
        for (int i = 0; i < books.size(); i++) {
            if (books.get(i).started()) {
                read.add(books.get(i));
            }
        }
        java.util.Collections.sort(read,
                new java.util.Comparator<Shelf.Book>() {
                    @Override
                    public int compare(Shelf.Book a, Shelf.Book b) {
                        if (a.lastReadAt != b.lastReadAt) {
                            return a.lastReadAt > b.lastReadAt ? -1 : 1;
                        }
                        return a.title.compareTo(b.title);
                    }
                });
        List<Shelf.Book> src = read.isEmpty() ? books : read;
        List<Shelf.Book> out = new ArrayList<Shelf.Book>();
        for (int i = 0; i < src.size() && i < 4; i++) {
            out.add(src.get(i));
        }
        return out;
    }

    private String percentLabel(Shelf.Book book) {
        String base;
        if (!book.started()) {
            base = "未读";
        } else if (book.percent >= 100) {
            base = "已读完";
        } else {
            base = "已读" + book.percent + "%";
        }
        String sync = quarkSyncState.get(book.key());
        if (sync != null && sync.length() > 0) {
            base += " · " + sync;
        }
        return base;
    }

    /**
     * 海报式撞色封面：上部底色 + 下部大圆弧撞色（8 种组合），
     * 书名粗黑体放在上部底色区。点封面进阅读，长按管理。
     */
    private View makeCover(final Shelf.Book book, int widthDp, int heightDp,
                           int combo) {
        FrameLayout cover = new FrameLayout(this);
        cover.setBackground(new CoverArcDrawable(
                CoverColors.topColor(combo),
                CoverColors.arcColor(combo), dp(8)));
        cover.setClickable(true);
        cover.setContentDescription(book.title);
        // 书名：海报大字位置（上部底色区），粗黑体、字距紧，
        // 字号随书名长度自适应，最多三行
        TextView name = new TextView(this);
        name.setText(book.title);
        int titleLen = book.title.length();
        float titleSp;
        if (titleLen <= 4) {
            titleSp = 23f;
        } else if (titleLen <= 6) {
            titleSp = 21f;
        } else if (titleLen <= 9) {
            titleSp = 19f;
        } else if (titleLen <= 12) {
            titleSp = 17f;
        } else if (titleLen <= 18) {
            titleSp = 15f;
        } else {
            titleSp = 13f;
        }
        if (widthDp < 100) {
            titleSp -= 2f;
        }
        name.setTextSize(titleSp);
        name.setTypeface(Typeface.create("sans-serif-black",
                Typeface.BOLD));
        name.setLetterSpacing(-0.02f);
        name.setTextColor(CoverColors.textColor(combo));
        name.setGravity(android.view.Gravity.CENTER);
        name.setMaxLines(3);
        name.setEllipsize(TextUtils.TruncateAt.END);
        name.setLineSpacing(0, 1.15f);
        name.setPadding(dp(8), dp(4), dp(8), 0);
        FrameLayout.LayoutParams nameParams = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, dp(heightDp * 55 / 100));
        cover.addView(name, nameParams);
        cover.setLayoutParams(new LinearLayout.LayoutParams(
                dp(widthDp), dp(heightDp)));
        cover.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openBook(book);
            }
        });
        cover.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                showBookActions(book);
                return true;
            }
        });
        return cover;
    }

    /**
     * 海报封面底图：上部底色 + 下部大圆弧撞色。
     * 圆弧是左右超出封面边缘的椭圆，弧顶约在封面 52% 高度处、
     * 两侧约 62%，像海报下半的圆弧面（无眼睛嘴巴）。
     */
    private static final class CoverArcDrawable extends Drawable {
        private final int topColor;
        private final int arcColor;
        private final float radius;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        CoverArcDrawable(int topColor, int arcColor, float radius) {
            this.topColor = topColor;
            this.arcColor = arcColor;
            this.radius = radius;
        }

        @Override
        public void draw(Canvas canvas) {
            android.graphics.Rect b = getBounds();
            float w = b.width();
            float h = b.height();
            Path clip = new Path();
            clip.addRoundRect(new RectF(b), radius, radius,
                    Path.Direction.CW);
            canvas.save();
            canvas.clipPath(clip);
            paint.setColor(topColor);
            canvas.drawRect(b, paint);
            paint.setColor(arcColor);
            canvas.drawOval(new RectF(b.left - w * 0.35f,
                    b.top + h * 0.52f, b.right + w * 0.35f,
                    b.top + h * 1.60f), paint);
            canvas.restore();
        }

        @Override
        public void setAlpha(int alpha) {
            paint.setAlpha(alpha);
        }

        @Override
        public void setColorFilter(android.graphics.ColorFilter cf) {
            paint.setColorFilter(cf);
        }

        @Override
        public int getOpacity() {
            return android.graphics.PixelFormat.OPAQUE;
        }
    }



    private String formatChars(long chars) {
        if (chars >= 10000) {
            return String.format(Locale.CHINA, "%.1f万字", chars / 10000.0);
        }
        return chars + "字";
    }

    private String formatSize(long bytes) {
        if (bytes >= 1024 * 1024) {
            return String.format(Locale.CHINA, "%.1f MB",
                    bytes / 1024.0 / 1024.0);
        }
        if (bytes >= 1024) {
            return String.format(Locale.CHINA, "%.0f KB", bytes / 1024.0);
        }
        return bytes + " B";
    }

    /** 长按一本书：打开 / 移出书架（不删文件）/ 删除文件，分开写清。 */
    private void showBookActions(final Shelf.Book book) {
        String[] items = {"打开阅读", "改书名", "同步到夸克", "移出书架（不删文件）", "删除文件…"};
        showStyled(new AlertDialog.Builder(this, darkMode
                ? android.R.style.Theme_Material_Dialog_Alert
                : android.R.style.Theme_Material_Light_Dialog_Alert)
                .setTitle(book.title)
                .setItems(items, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        if (which == 0) {
                            openBook(book);
                        } else if (which == 1) {
                            showRenameBook(book);
                        } else if (which == 2) {
                            syncBookToQuark(book, true);
                        } else if (which == 3) {
                            synchronized (shelfBooks) {
                                Shelf.remove(shelfBooks, book);
                            }
                            saveShelf();
                            refreshShelfUi();
                            Toast.makeText(MainActivity.this,
                                    "已移出书架，文件还在原处",
                                    Toast.LENGTH_SHORT).show();
                        } else {
                            confirmDeleteBookFile(book);
                        }
                    }
                })
                );
    }

    /** 改书名：只改书架显示名，不动 txt 文件名；改过后扫描不再覆盖。 */
    private void showRenameBook(final Shelf.Book book) {
        final EditText input = new EditText(this);
        input.setText(book.title);
        input.setSelection(book.title.length());
        input.setSingleLine(true);
        input.setTextColor(darkMode ? 0xFFF2F2F2 : 0xFF111111);
        input.setHintTextColor(darkMode ? 0xFF9A9A9A : 0xFF777777);
        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        input.setPadding(pad, pad, pad, pad);
        showStyled(new AlertDialog.Builder(this, darkMode
                ? android.R.style.Theme_Material_Dialog_Alert
                : android.R.style.Theme_Material_Light_Dialog_Alert)
                .setTitle("改书名")
                .setView(input)
                .setPositiveButton("保存", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        String name = input.getText().toString().trim();
                        if (name.length() == 0) {
                            Toast.makeText(MainActivity.this,
                                    "书名不能为空", Toast.LENGTH_SHORT).show();
                            return;
                        }
                        synchronized (shelfBooks) {
                            book.title = name;
                            book.renamed = true;
                        }
                        saveShelf();
                        refreshShelfUi();
                        Toast.makeText(MainActivity.this,
                                "已改名为《" + name + "》",
                                Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("取消", null)
                );
    }

    private void confirmDeleteBookFile(final Shelf.Book book) {
        showStyled(new AlertDialog.Builder(this, darkMode
                ? android.R.style.Theme_Material_Dialog_Alert
                : android.R.style.Theme_Material_Light_Dialog_Alert)
                .setTitle("删除文件？")
                .setMessage("这会把《" + book.title + "》的 txt 文件本身删掉，"
                        + "不是只移出书架。删了就找不回来了。")
                .setPositiveButton("删除文件", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        boolean ok = deleteBookFile(book);
                        synchronized (shelfBooks) {
                            Shelf.remove(shelfBooks, book);
                        }
                        saveShelf();
                        refreshShelfUi();
                        Toast.makeText(MainActivity.this,
                                ok ? "文件已删除" : "文件没删掉，已先移出书架",
                                Toast.LENGTH_LONG).show();
                    }
                })
                .setNegativeButton("取消", null)
                );
    }

    private boolean deleteBookFile(Shelf.Book book) {
        try {
            if (book.path.length() > 0) {
                File f = new File(book.path);
                return !f.exists() || f.delete();
            }
            if (book.uri.length() > 0) {
                Uri uri = Uri.parse(book.uri);
                try {
                    return DocumentsContract.deleteDocument(
                            getContentResolver(), uri);
                } catch (Exception e) {
                    return getContentResolver().delete(uri, null, null) > 0;
                }
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    // ------------------------------------------------------------ 导入旧书

    private void showShelfStatus(String msg) {
        shelfStatusText.setText(msg);
        shelfStatusText.setVisibility(
                msg.length() > 0 ? View.VISIBLE : View.GONE);
    }

    /** 扫描当前保存文件夹里的 txt，批量加入书架（去重）。 */
    private void importFromSaveFolder() {
        showShelfStatus("正在扫描……");
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                final String msg = scanSaveFolderIntoShelf();
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        showShelfStatus(msg);
                        refreshShelfUi();
                    }
                });
            }
        }, "novel-import");
        t.start();
    }

    private String scanSaveFolderIntoShelf() {
        List<Shelf.Book> found = new ArrayList<Shelf.Book>();
        String treeUri = storedTreeUri();
        try {
            if (treeUri.length() > 0) {
                if (!treePermissionHeld(treeUri)) {
                    return "保存文件夹权限已失效";
                }
                Uri tree = Uri.parse(treeUri);
                String treeDocId = DocumentsContract.getTreeDocumentId(tree);
                Uri childrenUri = DocumentsContract
                        .buildChildDocumentsUriUsingTree(tree, treeDocId);
                Cursor c = getContentResolver().query(childrenUri,
                        new String[]{
                                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                                DocumentsContract.Document.COLUMN_MIME_TYPE,
                                DocumentsContract.Document.COLUMN_SIZE,
                                DocumentsContract.Document.COLUMN_LAST_MODIFIED},
                        null, null, null);
                if (c != null) {
                    try {
                        while (c.moveToNext()) {
                            String name = c.getString(1);
                            String mime = c.getString(2);
                            if (name == null
                                    || !name.toLowerCase().endsWith(".txt")) {
                                continue;
                            }
                            if (mime != null && mime.startsWith(
                                    DocumentsContract.Document.MIME_TYPE_DIR)) {
                                continue;
                            }
                            Shelf.Book b = new Shelf.Book();
                            b.uri = DocumentsContract
                                    .buildDocumentUriUsingTree(tree, c.getString(0))
                                    .toString();
                            b.title = stripTxtSuffix(name);
                            b.fileSize = c.isNull(3) ? 0 : c.getLong(3);
                            long modified = c.isNull(4) ? 0 : c.getLong(4);
                            b.addedAt = modified > 0
                                    ? modified : System.currentTimeMillis();
                            found.add(b);
                        }
                    } finally {
                        c.close();
                    }
                }
            } else if (Build.VERSION.SDK_INT >= 29) {
                Cursor c = getContentResolver().query(
                        MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                        new String[]{MediaStore.Downloads._ID,
                                MediaStore.Downloads.DISPLAY_NAME,
                                MediaStore.Downloads.SIZE,
                                MediaStore.Downloads.DATE_MODIFIED},
                        MediaStore.Downloads.MIME_TYPE + "=?",
                        new String[]{"text/plain"},
                        MediaStore.Downloads.DATE_MODIFIED + " DESC");
                if (c != null) {
                    try {
                        while (c.moveToNext()) {
                            String name = c.getString(1);
                            if (name == null
                                    || !name.toLowerCase().endsWith(".txt")) {
                                continue;
                            }
                            Shelf.Book b = new Shelf.Book();
                            b.uri = Uri.withAppendedPath(
                                    MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                                    String.valueOf(c.getLong(0))).toString();
                            b.title = stripTxtSuffix(name);
                            b.fileSize = c.isNull(2) ? 0 : c.getLong(2);
                            long modified = c.isNull(3) ? 0 : c.getLong(3) * 1000L;
                            b.addedAt = modified > 0
                                    ? modified : System.currentTimeMillis();
                            found.add(b);
                        }
                    } finally {
                        c.close();
                    }
                }
            } else {
                File dir = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
                if (dir != null && dir.isDirectory()) {
                    File[] files = dir.listFiles();
                    if (files != null) {
                        for (int i = 0; i < files.length; i++) {
                            if (files[i].isFile() && files[i].getName()
                                    .toLowerCase().endsWith(".txt")) {
                                Shelf.Book b = new Shelf.Book();
                                b.path = files[i].getAbsolutePath();
                                b.title = stripTxtSuffix(files[i].getName());
                                b.fileSize = files[i].length();
                                b.addedAt = files[i].lastModified();
                                found.add(b);
                            }
                        }
                    }
                }
            }
        } catch (Exception e) {
            return "扫描失败：" + friendlyError(e);
        }
        if (found.isEmpty()) {
            return "保存文件夹里没找到 txt";
        }
        int before;
        synchronized (shelfBooks) {
            before = shelfBooks.size();
            for (int i = 0; i < found.size(); i++) {
                Shelf.upsert(shelfBooks, found.get(i));
            }
        }
        saveShelf();
        int added;
        synchronized (shelfBooks) {
            added = shelfBooks.size() - before;
        }
        return "新加入书架 " + added + " 本";
    }

    private String stripTxtSuffix(String name) {
        return name.toLowerCase().endsWith(".txt")
                ? name.substring(0, name.length() - 4) : name;
    }

    private void pickTxtFile() {
        try {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("text/plain");
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                    | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
            startActivityForResult(intent, REQUEST_IMPORT_FILE);
        } catch (Exception e) {
            Toast.makeText(this, "这台手机打不开文件选择器",
                    Toast.LENGTH_LONG).show();
        }
    }

    private void importPickedFile(Intent data) {
        Uri uri = data.getData();
        if (uri == null) {
            return;
        }
        try {
            int flags = data.getFlags()
                    & Intent.FLAG_GRANT_READ_URI_PERMISSION;
            getContentResolver().takePersistableUriPermission(uri, flags);
        } catch (Exception ignored) {
            // 拿不到长期权限时本次能读，重启后可能要重新导入
        }
        Shelf.Book book = new Shelf.Book();
        book.uri = uri.toString();
        book.title = stripTxtSuffix(queryDisplayName(uri, "未命名"));
        book.fileSize = querySize(uri);
        book.addedAt = System.currentTimeMillis();
        synchronized (shelfBooks) {
            Shelf.upsert(shelfBooks, book);
        }
        saveShelf();
        showShelfStatus("已加入书架：《" + book.title + "》");
        refreshShelfUi();
    }

    private long querySize(Uri uri) {
        Cursor c = null;
        try {
            c = getContentResolver().query(uri,
                    new String[]{OpenableColumns.SIZE}, null, null, null);
            if (c != null && c.moveToFirst() && !c.isNull(0)) {
                return c.getLong(0);
            }
        } catch (Exception ignored) {
        } finally {
            if (c != null) {
                c.close();
            }
        }
        return 0;
    }

    // ------------------------------------------------------------ 阅读器

    private interface IntChoice {
        void choose(int which);
    }

    /**
     * 沉浸式阅读页：全屏覆盖层，背景铺满整个屏幕（含系统栏区域）。
     * 正文列在下，顶栏（返回/书名/目录/设置）与底栏（上一章/进度/
     * 下一章）是覆盖在正文上的呼出栏，点屏幕中间显隐；右下角小进度
     * 常显，正文底部留出安全边距不被进度遮挡、最后一行不切字。
     */
    private void buildReaderPage() {
        readerPage = new FrameLayout(this);
        readerPage.setVisibility(View.GONE);

        LinearLayout contentColumn = new LinearLayout(this);
        contentColumn.setOrientation(LinearLayout.VERTICAL);
        contentColumn.setPadding(dp(20), dp(18), dp(20), dp(6));
        readerPage.addView(contentColumn, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));

        readerChapterTitle = new TextView(this);
        readerChapterTitle.setTextSize(18);
        readerChapterTitle.setTypeface(Typeface.DEFAULT_BOLD);
        readerChapterTitle.setLineSpacing(0, 1.3f);
        readerChapterTitle.setPadding(dp(2), 0, dp(2), dp(10));
        contentColumn.addView(readerChapterTitle);

        readerContainer = new FrameLayout(this);
        // 底部留白给右下角进度，正文不与进度重叠
        readerContainer.setPadding(0, 0, 0, dp(34));
        readerScroll = new ScrollView(this);
        readerScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        readerBody = new TextView(this);
        readerBody.setPadding(dp(2), 0, dp(2), dp(40));
        readerScroll.addView(readerBody);
        readerContainer.addView(readerScroll, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));
        readerPageText = new TextView(this);
        readerPageText.setPadding(dp(2), 0, dp(2), dp(6));
        readerPageText.setGravity(android.view.Gravity.TOP);
        readerContainer.addView(readerPageText, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));
        contentColumn.addView(readerContainer, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        readerScroll.setOnScrollChangeListener(
                new View.OnScrollChangeListener() {
                    @Override
                    public void onScrollChange(View v, int scrollX,
                                               int scrollY, int oldX,
                                               int oldY) {
                        updateReaderProgressLabel();
                    }
                });
        View.OnTouchListener readerTouch = new View.OnTouchListener() {
            private float downX;
            private float downY;

            @Override
            public boolean onTouch(View v, MotionEvent event) {
                int action = event.getActionMasked();
                if (action == MotionEvent.ACTION_DOWN) {
                    downX = event.getX();
                    downY = event.getY();
                } else if (action == MotionEvent.ACTION_UP) {
                    float dx = event.getX() - downX;
                    float dy = event.getY() - downY;
                    int width = v.getWidth() > 0 ? v.getWidth()
                            : getResources().getDisplayMetrics().widthPixels;
                    if (readerSettings.mode == ReaderPaging.MODE_SWIPE
                            && Math.abs(dx) > dp(56)
                            && Math.abs(dx) > Math.abs(dy)) {
                        flipPage(dx < 0 ? 1 : -1);
                        return true;
                    }
                    if (Math.abs(dx) < dp(24) && Math.abs(dy) < dp(24)) {
                        float x = event.getX();
                        if (readerSettings.mode == ReaderPaging.MODE_TAP) {
                            if (x < width * 0.35f) {
                                flipPage(-1);
                            } else if (x > width * 0.65f) {
                                flipPage(1);
                            } else {
                                setReaderBarsVisible(
                                        !readerBarsVisible, true);
                            }
                            return true;
                        }
                        if (x > width * 0.35f && x < width * 0.65f) {
                            setReaderBarsVisible(!readerBarsVisible, true);
                        }
                    }
                }
                // 翻页模式吞掉触摸；滚动模式放行给 ScrollView
                return readerSettings.mode != ReaderPaging.MODE_SCROLL;
            }
        };
        readerPageText.setOnTouchListener(readerTouch);
        readerBody.setOnTouchListener(readerTouch);
        readerContainer.addOnLayoutChangeListener(
                new View.OnLayoutChangeListener() {
                    private int lastW;
                    private int lastH;

                    @Override
                    public void onLayoutChange(View v, int left, int top,
                                               int right, int bottom,
                                               int oldLeft, int oldTop,
                                               int oldRight, int oldBottom) {
                        int w = right - left;
                        int h = bottom - top;
                        if (w <= 0 || h <= 0 || (w == lastW && h == lastH)) {
                            return;
                        }
                        lastW = w;
                        lastH = h;
                        // 首次量到真实尺寸 / 沉浸式系统栏显隐改变高度 /
                        // 旋转：按真实度量重新切页并保持位置
                        if (readerSettings.mode != ReaderPaging.MODE_SCROLL
                                && readingChapters != null
                                && !readingChapters.isEmpty()) {
                            int offset = currentCharOffset();
                            repaginateCurrent();
                            readingPage = ReaderPaging.pageIndexForOffset(
                                    readingPages, offset);
                            renderReader(0);
                        }
                    }
                });

        // 右下角小进度（常显，灰字，不挡正文：正文底部已留白）
        readerProgressOverlay = new TextView(this);
        readerProgressOverlay.setTextSize(11);
        readerProgressOverlay.setGravity(android.view.Gravity.END);
        FrameLayout.LayoutParams overlayParams = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                android.view.Gravity.BOTTOM | android.view.Gravity.END);
        overlayParams.setMargins(0, 0, dp(20), dp(12));
        readerPage.addView(readerProgressOverlay, overlayParams);

        // 呼出顶栏：返回 / 书名 / 目录 / 设置
        readerTopBar = new LinearLayout(this);
        readerTopBar.setOrientation(LinearLayout.VERTICAL);
        LinearLayout topRow = new LinearLayout(this);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(android.view.Gravity.CENTER_VERTICAL);
        topRow.setPadding(dp(12), dp(14), dp(12), dp(6));
        readerBackBtn = makeButton("返回", false, true);
        readerBackBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showPage(PAGE_SHELF);
            }
        });
        readerBookTitle = new TextView(this);
        readerBookTitle.setTextSize(15);
        readerBookTitle.setTypeface(Typeface.DEFAULT_BOLD);
        readerBookTitle.setSingleLine(true);
        readerBookTitle.setEllipsize(TextUtils.TruncateAt.END);
        readerBookTitle.setGravity(android.view.Gravity.CENTER);
        readerTocBtn = makeButton("目录", false, true);
        readerTocBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showReaderToc();
            }
        });
        readerSettingsBtn = makeButton("设置", false, true);
        readerSettingsBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showReaderSettings();
            }
        });
        topRow.addView(readerBackBtn, weightParams(0.8f));
        topRow.addView(readerBookTitle, weightParams(2f));
        topRow.addView(readerTocBtn, weightParams(0.8f));
        topRow.addView(readerSettingsBtn, weightParams(0.8f));
        readerTopBar.addView(topRow);
        readerTopDivider = new View(this);
        readerTopBar.addView(readerTopDivider,
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, 1));
        readerPage.addView(readerTopBar, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                android.view.Gravity.TOP));

        // 呼出底栏：上一章 / 进度 / 下一章
        readerBottomBar = new LinearLayout(this);
        readerBottomBar.setOrientation(LinearLayout.VERTICAL);
        readerBottomDivider = new View(this);
        readerBottomBar.addView(readerBottomDivider,
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, 1));
        LinearLayout bottomRow = new LinearLayout(this);
        bottomRow.setOrientation(LinearLayout.HORIZONTAL);
        bottomRow.setGravity(android.view.Gravity.CENTER_VERTICAL);
        bottomRow.setPadding(dp(12), dp(6), dp(12), dp(18));
        readerPrevBtn = makeButton("上一章", false, true);
        readerPrevBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                gotoChapter(readingChapter - 1, 0, -1);
                setReaderBarsVisible(true, true);
            }
        });
        readerProgressText = new TextView(this);
        readerProgressText.setTextSize(12);
        readerProgressText.setGravity(android.view.Gravity.CENTER);
        readerProgressText.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showJumpPageDialog();
            }
        });
        readerNextBtn = makeButton("下一章", false, true);
        readerNextBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                gotoChapter(readingChapter + 1, 0, 1);
                setReaderBarsVisible(true, true);
            }
        });
        bottomRow.addView(readerPrevBtn, weightParams(1));
        bottomRow.addView(readerProgressText, weightParams(1.6f));
        bottomRow.addView(readerNextBtn, weightParams(1));
        readerBottomBar.addView(bottomRow);
        readerPage.addView(readerBottomBar, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                android.view.Gravity.BOTTOM));

        rootFrame.addView(readerPage, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));
        applyReaderAppearance();
    }

    // ------------------------------------------------------------ 阅读设置

    private Typeface readerTypeface() {
        if (readerSettings.font == ReaderPaging.FONT_SANS) {
            return Typeface.create("sans-serif", Typeface.NORMAL);
        }
        if (readerSettings.font == ReaderPaging.FONT_SERIF) {
            return Typeface.create("serif", Typeface.NORMAL);
        }
        if (readerSettings.font == ReaderPaging.FONT_KAI) {
            // 系统楷体族名各 ROM 不一，cursive 是最接近的通用族
            return Typeface.create("cursive", Typeface.NORMAL);
        }
        return Typeface.DEFAULT;
    }

    private int readerBgColor() {
        if (readerSettings.bg == ReaderPaging.BG_CREAM) {
            return Color.rgb(245, 236, 215); // 米黄
        }
        if (readerSettings.bg == ReaderPaging.BG_GREEN) {
            return Color.rgb(227, 237, 205); // 护眼绿
        }
        if (readerSettings.bg == ReaderPaging.BG_BLACK) {
            return Color.BLACK;
        }
        return pal.bg;
    }

    private int readerFgColor() {
        if (readerSettings.bg == ReaderPaging.BG_CREAM) {
            return Color.rgb(59, 47, 30);
        }
        if (readerSettings.bg == ReaderPaging.BG_GREEN) {
            return Color.rgb(46, 59, 42);
        }
        if (readerSettings.bg == ReaderPaging.BG_BLACK) {
            return Color.rgb(216, 216, 216);
        }
        return pal.text;
    }

    private int readerGrayColor() {
        if (readerSettings.bg == ReaderPaging.BG_BLACK) {
            return Color.rgb(150, 150, 150);
        }
        if (readerSettings.bg == ReaderPaging.BG_THEME) {
            return pal.gray;
        }
        return Color.rgb(110, 105, 90);
    }

    /** 阅读外观：字体/字号/行距/背景/翻页方式显隐，立即生效。 */
    private void applyReaderAppearance() {
        if (readerBody == null) {
            return;
        }
        int bg = readerBgColor();
        int fg = readerFgColor();
        Typeface tf = readerTypeface();
        readerPage.setBackgroundColor(bg);
        readerContainer.setBackgroundColor(bg);
        readerScroll.setBackgroundColor(bg);
        readerPageText.setBackgroundColor(bg);
        readerBookTitle.setTextColor(fg);
        readerChapterTitle.setTextColor(fg);
        readerChapterTitle.setTypeface(tf, Typeface.BOLD);
        readerProgressText.setTextColor(readerGrayColor());
        // 呼出栏与阅读背景同色（略带透明感），不出现黑框套白边；
        // 栏内按钮/分隔线按阅读前景色，覆盖主题遍历的配色
        int barBg = Color.argb(242, Color.red(bg), Color.green(bg),
                Color.blue(bg));
        if (readerTopBar != null) {
            readerTopBar.setBackgroundColor(barBg);
            readerBottomBar.setBackgroundColor(barBg);
            int divider = Color.argb(70, Color.red(fg), Color.green(fg),
                    Color.blue(fg));
            readerTopDivider.setBackgroundColor(divider);
            readerBottomDivider.setBackgroundColor(divider);
            Button[] barBtns = {readerBackBtn, readerTocBtn,
                    readerSettingsBtn, readerPrevBtn, readerNextBtn};
            for (int i = 0; i < barBtns.length; i++) {
                if (barBtns[i] != null) {
                    // 阅读栏按钮也是撞色块 + 统一黑字，不随阅读背景变
                    styleButton(barBtns[i], false);
                }
            }
        }
        if (readerProgressOverlay != null) {
            readerProgressOverlay.setTextColor(readerGrayColor());
        }
        if (currentPage == PAGE_READER) {
            applyWindowColors(); // 系统栏区域与阅读背景同色满屏
        }
        TextView[] bodies = {readerBody, readerPageText};
        for (int i = 0; i < bodies.length; i++) {
            bodies[i].setTextColor(fg);
            bodies[i].setTypeface(tf);
            bodies[i].setTextSize(readerSettings.fontSp);
            bodies[i].setLineSpacing(0, readerSettings.lineSpacing());
        }
        boolean scrollMode =
                readerSettings.mode == ReaderPaging.MODE_SCROLL;
        readerScroll.setVisibility(scrollMode ? View.VISIBLE : View.GONE);
        readerPageText.setVisibility(scrollMode ? View.GONE : View.VISIBLE);
    }

    private void persistReaderSettings() {
        getSharedPreferences("novel", MODE_PRIVATE).edit()
                .putString("reader_settings", readerSettings.encode())
                .putInt("reader_font_sp", readerSettings.fontSp)
                .apply();
    }

    /** 设置变更：先记住当前字符偏移，换完方式/字号回到同一位置。 */
    private void onReaderSettingsChanged() {
        int offset = currentCharOffset();
        float fraction = (float) readerFraction();
        persistReaderSettings();
        applyReaderAppearance();
        if (readingChapters != null && !readingChapters.isEmpty()) {
            repaginateCurrent();
            readingPage = ReaderPaging.pageIndexForOffset(
                    readingPages, offset);
            readingCharOffset = offset;
            renderReader(0);
            if (readerSettings.mode == ReaderPaging.MODE_SCROLL) {
                final float f = fraction;
                readerScroll.post(new Runnable() {
                    @Override
                    public void run() {
                        int range = readerBody.getHeight()
                                - readerScroll.getHeight();
                        if (range > 0) {
                            readerScroll.scrollTo(0, (int) (range * f));
                        }
                        updateReaderProgressLabel();
                    }
                });
            }
        }
        updateReaderProgressLabel();
    }

    private void styleOptionChip(Button b, boolean selected) {
        // 选项都是图标黄色块黑字；选中项加一圈黑边区分，底色仍黄
        styleChip(b);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        if (selected) {
            int block = ButtonColors.colorAt(buttonColorIndex(b));
            GradientDrawable sel = new GradientDrawable();
            sel.setColor(block);
            sel.setCornerRadius(dp(10));
            sel.setStroke(dp(3), ButtonColors.TEXT);
            StateListDrawable bg = new StateListDrawable();
            bg.addState(new int[]{android.R.attr.state_pressed},
                    flatBg(ButtonColors.pressedColor(block)));
            bg.addState(new int[]{}, sel);
            b.setBackground(bg);
        }
    }

    private View makeSettingsRow(String label, String[] options,
                                 int selected, final IntChoice choice) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, dp(10), 0, 0);
        TextView title = new TextView(this);
        title.setText(label);
        title.setTextSize(14);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(pal.text);
        box.addView(title);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(6), 0, 0);
        final Button[] chips = new Button[options.length];
        for (int i = 0; i < options.length; i++) {
            final int idx = i;
            Button chip = makeChipButton(options[i]);
            chip.setTextSize(13);
            chip.setMinHeight(dp(40));
            chip.setMinimumHeight(dp(40));
            styleOptionChip(chip, i == selected);
            chip.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    for (int j = 0; j < chips.length; j++) {
                        styleOptionChip(chips[j], j == idx);
                    }
                    choice.choose(idx);
                }
            });
            chips[i] = chip;
            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            cp.setMargins(i == 0 ? 0 : dp(6), 0, 0, 0);
            row.addView(chip, cp);
        }
        box.addView(row);
        return box;
    }

    /** 阅读设置面板：翻页方式/效果/字体/行距/背景/字号，全部记住。 */
    private void showReaderSettings() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackgroundColor(pal.bg);
        box.setPadding(dp(20), dp(4), dp(20), dp(12));
        box.addView(makeSettingsRow("翻页方式", ReaderPaging.MODE_NAMES,
                readerSettings.mode, new IntChoice() {
                    @Override
                    public void choose(int which) {
                        readerSettings.mode = which;
                        onReaderSettingsChanged();
                    }
                }));
        box.addView(makeSettingsRow("翻页效果", ReaderPaging.EFFECT_NAMES,
                readerSettings.effect, new IntChoice() {
                    @Override
                    public void choose(int which) {
                        readerSettings.effect = which;
                        persistReaderSettings();
                    }
                }));
        box.addView(makeSettingsRow("字体", ReaderPaging.FONT_NAMES,
                readerSettings.font, new IntChoice() {
                    @Override
                    public void choose(int which) {
                        readerSettings.font = which;
                        onReaderSettingsChanged();
                    }
                }));
        box.addView(makeSettingsRow("行距", ReaderPaging.LINE_NAMES,
                readerSettings.line, new IntChoice() {
                    @Override
                    public void choose(int which) {
                        readerSettings.line = which;
                        onReaderSettingsChanged();
                    }
                }));
        box.addView(makeSettingsRow("背景", ReaderPaging.BG_NAMES,
                readerSettings.bg, new IntChoice() {
                    @Override
                    public void choose(int which) {
                        readerSettings.bg = which;
                        onReaderSettingsChanged();
                    }
                }));
        // 字号 A- / 当前值 / A+
        LinearLayout fontBox = new LinearLayout(this);
        fontBox.setOrientation(LinearLayout.VERTICAL);
        fontBox.setPadding(0, dp(10), 0, 0);
        TextView fontTitle = new TextView(this);
        fontTitle.setText("字号");
        fontTitle.setTextSize(14);
        fontTitle.setTypeface(Typeface.DEFAULT_BOLD);
        fontTitle.setTextColor(pal.text);
        fontBox.addView(fontTitle);
        LinearLayout fontRow = new LinearLayout(this);
        fontRow.setOrientation(LinearLayout.HORIZONTAL);
        fontRow.setGravity(android.view.Gravity.CENTER_VERTICAL);
        fontRow.setPadding(0, dp(6), 0, 0);
        final TextView fontValue = new TextView(this);
        fontValue.setText(String.valueOf(readerSettings.fontSp));
        fontValue.setTextSize(16);
        fontValue.setTypeface(Typeface.DEFAULT_BOLD);
        fontValue.setTextColor(pal.text);
        fontValue.setGravity(android.view.Gravity.CENTER);
        Button smaller = makeChipButton("A-");
        smaller.setMinHeight(dp(40));
        smaller.setMinimumHeight(dp(40));
        smaller.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                changeReaderFont(-1);
                fontValue.setText(String.valueOf(readerSettings.fontSp));
            }
        });
        Button bigger = makeChipButton("A+");
        bigger.setMinHeight(dp(40));
        bigger.setMinimumHeight(dp(40));
        bigger.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                changeReaderFont(1);
                fontValue.setText(String.valueOf(readerSettings.fontSp));
            }
        });
        fontRow.addView(smaller, weightParams(1));
        fontRow.addView(fontValue, weightParams(1));
        fontRow.addView(bigger, weightParams(1));
        fontBox.addView(fontRow);
        box.addView(fontBox);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(pal.bg);
        scroll.addView(box);
        AlertDialog dialog = new AlertDialog.Builder(this, darkMode
                ? android.R.style.Theme_Material_Dialog_Alert
                : android.R.style.Theme_Material_Light_Dialog_Alert)
                .setTitle("阅读设置")
                .setView(scroll)
                .setPositiveButton("完成", null)
                .create();
        dialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(DialogInterface d) {
                applyWindowColors(); // 关弹框恢复沉浸式
                setReaderBarsVisible(true, true);
            }
        });
        dialog.show();
        styleDialogWindow(dialog);
        styleDialogButtons(dialog);
    }

    private void changeReaderFont(int delta) {
        int next = readerSettings.fontSp + delta;
        if (next < 14) {
            next = 14;
        }
        if (next > 26) {
            next = 26;
        }
        if (next == readerSettings.fontSp) {
            return;
        }
        readerSettings.fontSp = next;
        onReaderSettingsChanged();
    }

    // ------------------------------------------------------------ 打开/翻页

    /** 点书打开阅读：后台读文件拆章，只渲染当前章。 */
    private void openBook(final Shelf.Book book) {
        readingBook = book;
        readingChapters = null;
        readingPages = null;
        showPage(PAGE_READER);
        readerBookTitle.setText(book.title);
        readerChapterTitle.setText("正在打开……");
        readerBody.setText("");
        readerPageText.setText("");
        readerProgressText.setText("");
        readerPrevBtn.setEnabled(false);
        readerNextBtn.setEnabled(false);
        applyReaderAppearance();
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    byte[] raw;
                    if (book.path.length() > 0) {
                        raw = readAllBytes(new FileInputStream(
                                new File(book.path)), 40 * 1024 * 1024);
                    } else {
                        InputStream in = getContentResolver()
                                .openInputStream(Uri.parse(book.uri));
                        if (in == null) {
                            throw new IOException("打不开这个文件");
                        }
                        raw = readAllBytes(in, 40 * 1024 * 1024);
                    }
                    String text = NovelParser.decode(raw, null);
                    final List<ReaderParser.Chapter> chapters =
                            ReaderParser.split(text, book.title);
                    final long size = raw.length;
                    final long chars = text.length();
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            if (readingBook != book) {
                                return;
                            }
                            readingChapters = chapters;
                            book.chapterCount = chapters.size();
                            book.charCount = chars;
                            if (size > 0) {
                                book.fileSize = size;
                            }
                            int idx = book.chapterIndex;
                            if (idx < 0) {
                                idx = 0;
                            }
                            if (idx >= chapters.size()) {
                                idx = chapters.size() - 1;
                            }
                            int offset = book.charOffset;
                            pendingScrollY = -1;
                            if (offset <= 0 && book.scrollY > 0) {
                                // 旧版只有滚动位置：滚动模式精确恢复，
                                // 翻页模式按百分比估算章内偏移
                                pendingScrollY = book.scrollY;
                                double frac = book.percent / 100.0
                                        * chapters.size() - idx;
                                if (frac < 0) {
                                    frac = 0;
                                }
                                if (frac > 1) {
                                    frac = 1;
                                }
                                offset = (int) (frac
                                        * chapters.get(idx).body.length());
                            }
                            gotoChapter(idx, offset, 0);
                            saveShelf();
                            refreshShelfUi();
                        }
                    });
                } catch (final Exception e) {
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            if (readingBook != book) {
                                return;
                            }
                            showBookOpenFailed(book, e);
                        }
                    });
                }
            }
        }, "novel-reader");
        t.start();
    }

    /** 文件被外部删了/权限失效：明确提示，可移除条目，不闪退。 */
    private void showBookOpenFailed(final Shelf.Book book, Exception e) {
        readerChapterTitle.setText("打不开");
        String msg = "打不开：" + friendlyError(e);
        readerBody.setText(msg);
        readerPageText.setText(msg);
        showStyled(new AlertDialog.Builder(this, darkMode
                ? android.R.style.Theme_Material_Dialog_Alert
                : android.R.style.Theme_Material_Light_Dialog_Alert)
                .setTitle("打不开《" + book.title + "》")
                .setMessage("文件可能被删了，或权限失效了。要移出书架吗？"
                        + "（只移出列表，不删文件）")
                .setPositiveButton("移出书架", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        synchronized (shelfBooks) {
                            Shelf.remove(shelfBooks, book);
                        }
                        saveShelf();
                        showPage(PAGE_SHELF);
                    }
                })
                .setNegativeButton("先留着", null)
                );
    }

    private String currentChapterBody() {
        if (readingChapters == null || readingChapters.isEmpty()) {
            return "";
        }
        int idx = readingChapter;
        if (idx < 0) {
            idx = 0;
        }
        if (idx >= readingChapters.size()) {
            idx = readingChapters.size() - 1;
        }
        return readingChapters.get(idx).body;
    }

    /**
     * 按真实文字度量把当前章切页（v2.2）：StaticLayout 按当前字体/
     * 字号/行距/页宽算每行高度，只装整行，页高不超过可视高度并留
     * 安全边距，最后一行完整显示不切字。字号/字体/行距/尺寸变化后
     * 调用方重新切页并按字符偏移保持位置。
     */
    private void repaginateCurrent() {
        String body = currentChapterBody();
        int width = readerPageText == null ? 0
                : readerPageText.getWidth()
                        - readerPageText.getPaddingLeft()
                        - readerPageText.getPaddingRight();
        int height = readerPageText == null ? 0
                : readerPageText.getHeight()
                        - readerPageText.getPaddingTop()
                        - readerPageText.getPaddingBottom();
        if (width <= 0 || height <= 0) {
            // 还没量到真实尺寸时按屏幕估算，布局完成后会重新切页修正
            width = getResources().getDisplayMetrics().widthPixels
                    - dp(44);
            height = getResources().getDisplayMetrics().heightPixels
                    - dp(160);
        }
        if (width < dp(80)) {
            width = dp(80);
        }
        if (height < dp(80)) {
            height = dp(80);
        }
        TextPaint paint = new TextPaint();
        paint.setTypeface(readerTypeface());
        paint.setTextSize(readerSettings.fontSp
                * getResources().getDisplayMetrics().scaledDensity);
        paint.setAntiAlias(true);
        StaticLayout layout = StaticLayout.Builder
                .obtain(body, 0, body.length(), paint, width)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setLineSpacing(0, readerSettings.lineSpacing())
                .setIncludePad(true)
                .build();
        int lineCount = layout.getLineCount();
        int[] starts = new int[lineCount];
        int[] tops = new int[lineCount];
        int[] bottoms = new int[lineCount];
        for (int i = 0; i < lineCount; i++) {
            starts[i] = layout.getLineStart(i);
            tops[i] = layout.getLineTop(i);
            bottoms[i] = layout.getLineBottom(i);
        }
        // 底部再留几 dp 安全边距，整页落在可视区内
        readingPages = ReaderPaging.paginateByLines(body, starts, tops,
                bottoms, height - dp(6));
    }

    private void gotoChapter(int index, int charOffset, int animateDir) {
        if (readingChapters == null || readingChapters.isEmpty()) {
            return;
        }
        // 切章前先存旧章进度；刚打开书时正文为空，不存，
        // 免得把恢复位置覆盖掉
        if (readerBody.getText().length() > 0 && index != readingChapter) {
            saveReaderProgress(false);
        }
        int idx = index;
        if (idx < 0) {
            idx = 0;
        }
        if (idx >= readingChapters.size()) {
            idx = readingChapters.size() - 1;
        }
        readingChapter = idx;
        ReaderParser.Chapter chapter = readingChapters.get(idx);
        readerChapterTitle.setText(chapter.title);
        readerBody.setText(chapter.body);
        int offset = charOffset;
        if (offset < 0) {
            offset = 0;
        }
        if (offset > chapter.body.length()) {
            offset = chapter.body.length();
        }
        readingCharOffset = offset;
        repaginateCurrent();
        readingPage = ReaderPaging.pageIndexForOffset(readingPages, offset);
        readerPrevBtn.setEnabled(idx > 0);
        readerNextBtn.setEnabled(idx < readingChapters.size() - 1);
        renderReader(animateDir);
        if (readerSettings.mode == ReaderPaging.MODE_SCROLL) {
            final int restoreY = pendingScrollY;
            final float fraction = chapter.body.length() == 0 ? 0
                    : (float) offset / chapter.body.length();
            readerScroll.post(new Runnable() {
                @Override
                public void run() {
                    if (restoreY >= 0) {
                        readerScroll.scrollTo(0, restoreY);
                    } else {
                        int range = readerBody.getHeight()
                                - readerScroll.getHeight();
                        readerScroll.scrollTo(0,
                                range > 0 ? (int) (range * fraction) : 0);
                    }
                    pendingScrollY = -1;
                    updateReaderProgressLabel();
                    saveReaderProgress(true);
                }
            });
        } else {
            pendingScrollY = -1;
            saveReaderProgress(true);
        }
        updateReaderProgressLabel();
    }

    /** 渲染当前章/页，并按翻页效果做过渡动画。 */
    private void renderReader(int animateDir) {
        applyReaderAppearance();
        if (readerSettings.mode != ReaderPaging.MODE_SCROLL
                && readingPages != null && !readingPages.isEmpty()) {
            if (readingPage < 0) {
                readingPage = 0;
            }
            if (readingPage >= readingPages.size()) {
                readingPage = readingPages.size() - 1;
            }
            ReaderPaging.Page page = readingPages.get(readingPage);
            readerPageText.setText(page.text);
            readingCharOffset = page.start;
        }
        View target = readerSettings.mode == ReaderPaging.MODE_SCROLL
                ? readerScroll : readerPageText;
        target.animate().cancel();
        target.setTranslationX(0);
        target.setAlpha(1f);
        if (animateDir != 0
                && readerSettings.effect != ReaderPaging.EFFECT_NONE) {
            int width = readerContainer.getWidth() > 0
                    ? readerContainer.getWidth()
                    : getResources().getDisplayMetrics().widthPixels;
            if (readerSettings.effect == ReaderPaging.EFFECT_FADE) {
                target.setAlpha(0f);
                target.animate().alpha(1f).setDuration(220).start();
            } else if (readerSettings.effect == ReaderPaging.EFFECT_COVER) {
                target.setTranslationX(animateDir > 0 ? width : -width);
                target.animate().translationX(0).setDuration(260).start();
            } else { // 滑动
                target.setTranslationX(animateDir * width * 0.35f);
                target.setAlpha(0.4f);
                target.animate().translationX(0).alpha(1f)
                        .setDuration(200).start();
            }
        }
        updateReaderProgressLabel();
    }

    /** 翻一页：翻完一章自动进下一章，往回翻进上一章末页。 */
    private void flipPage(int delta) {
        if (readingChapters == null || readingChapters.isEmpty()
                || readingPages == null) {
            return;
        }
        setReaderBarsVisible(false, false); // 翻页后自动隐藏呼出栏
        int next = readingPage + delta;
        if (next >= 0 && next < readingPages.size()) {
            readingPage = next;
            renderReader(delta);
            saveReaderProgress(true);
            return;
        }
        if (delta > 0 && readingChapter < readingChapters.size() - 1) {
            gotoChapter(readingChapter + 1, 0, 1);
        } else if (delta < 0 && readingChapter > 0) {
            int prevLen = readingChapters.get(readingChapter - 1)
                    .body.length();
            gotoChapter(readingChapter - 1,
                    prevLen > 0 ? prevLen - 1 : 0, -1);
        }
    }

    /** 当前章内字符偏移（进度定位，切换翻页方式不丢）。 */
    private int currentCharOffset() {
        if (readingChapters == null || readingChapters.isEmpty()) {
            return readingCharOffset;
        }
        if (readerSettings.mode != ReaderPaging.MODE_SCROLL
                && readingPages != null && !readingPages.isEmpty()) {
            int pg = readingPage;
            if (pg < 0) {
                pg = 0;
            }
            if (pg >= readingPages.size()) {
                pg = readingPages.size() - 1;
            }
            return readingPages.get(pg).start;
        }
        int len = currentChapterBody().length();
        return (int) Math.round(readerScrollFraction() * len);
    }

    /** 当前章内阅读比例 0-1（百分比用，翻页模式按页末算）。 */
    private double readerFraction() {
        int len = currentChapterBody().length();
        if (len <= 0) {
            return 1;
        }
        if (readerSettings.mode != ReaderPaging.MODE_SCROLL
                && readingPages != null && !readingPages.isEmpty()) {
            int pg = readingPage;
            if (pg < 0) {
                pg = 0;
            }
            if (pg >= readingPages.size()) {
                pg = readingPages.size() - 1;
            }
            double f = (double) readingPages.get(pg).end / len;
            return f > 1 ? 1 : f;
        }
        return readerScrollFraction();
    }

    private double readerScrollFraction() {
        if (readerScroll == null || readerBody == null) {
            return 0;
        }
        int range = readerBody.getHeight() - readerScroll.getHeight();
        if (range <= 0) {
            return readerBody.getText().length() > 0 ? 1 : 0;
        }
        double f = (double) readerScroll.getScrollY() / range;
        if (f < 0) {
            return 0;
        }
        return f > 1 ? 1 : f;
    }

    private void updateReaderProgressLabel() {
        if (readingChapters == null || readingChapters.isEmpty()
                || readerProgressText == null) {
            return;
        }
        int pct = Shelf.percentOf(readingChapter, readingChapters.size(),
                readerFraction());
        StringBuilder sb = new StringBuilder();
        sb.append("第").append(readingChapter + 1).append("/")
                .append(readingChapters.size()).append("章");
        if (readerSettings.mode != ReaderPaging.MODE_SCROLL
                && readingPages != null && !readingPages.isEmpty()) {
            sb.append(" · 第").append(readingPage + 1).append("/")
                    .append(readingPages.size()).append("页");
        }
        sb.append(" · ").append(pct).append("%");
        readerProgressText.setText(sb.toString());
        if (readerProgressOverlay != null) {
            readerProgressOverlay.setText(pct + "%");
        }
    }

    /** 保存阅读进度：哪一章、章内偏移/滚动、百分比、最近阅读时间。 */
    private void saveReaderProgress(boolean touchLastRead) {
        if (readingBook == null || readingChapters == null
                || readingChapters.isEmpty()) {
            return;
        }
        readingBook.chapterIndex = readingChapter;
        readingBook.charOffset = currentCharOffset();
        if (readerScroll != null) {
            readingBook.scrollY = readerScroll.getScrollY();
        }
        readingBook.percent = Shelf.percentOf(readingChapter,
                readingChapters.size(), readerFraction());
        readingBook.chapterCount = readingChapters.size();
        if (touchLastRead) {
            readingBook.lastReadAt = System.currentTimeMillis();
        }
        saveShelf();
    }

    /** 输入页数跳转（本章内）。 */
    private void showJumpPageDialog() {
        if (readingChapters == null || readingChapters.isEmpty()) {
            return;
        }
        if (readerSettings.mode == ReaderPaging.MODE_SCROLL
                || readingPages == null || readingPages.isEmpty()) {
            Toast.makeText(this, "上下滚动模式没有页数，切到翻页模式再跳",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        final EditText input = new EditText(this);
        input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        input.setHint("1 - " + readingPages.size());
        input.setText(String.valueOf(readingPage + 1));
        input.setSelection(input.getText().length());
        new AlertDialog.Builder(this)
                .setTitle("跳到第几页（共 " + readingPages.size() + " 页）")
                .setView(input)
                .setPositiveButton("跳转", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        try {
                            int page = Integer.parseInt(
                                    input.getText().toString().trim());
                            if (page < 1) page = 1;
                            if (page > readingPages.size()) {
                                page = readingPages.size();
                            }
                            readingPage = page - 1;
                            renderReader(0);
                            saveReaderProgress(true);
                            setReaderBarsVisible(true, true);
                        } catch (Exception e) {
                            Toast.makeText(MainActivity.this,
                                    "页数不对", Toast.LENGTH_SHORT).show();
                        }
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void showReaderToc() {
        if (readingChapters == null || readingChapters.isEmpty()) {
            Toast.makeText(this, "等这本书打开完再看目录",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        final String[] titles = new String[readingChapters.size()];
        for (int i = 0; i < readingChapters.size(); i++) {
            titles[i] = readingChapters.get(i).title;
        }
        AlertDialog dialog = new AlertDialog.Builder(this, darkMode
                ? android.R.style.Theme_Material_Dialog_Alert
                : android.R.style.Theme_Material_Light_Dialog_Alert)
                .setTitle("目录（共" + titles.length + "章）")
                .setSingleChoiceItems(titles, readingChapter,
                        new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface dialog,
                                                int which) {
                                dialog.dismiss();
                                gotoChapter(which, 0, 0);
                            }
                        })
                .setNegativeButton("取消", null)
                .create();
        dialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(DialogInterface d) {
                applyWindowColors();
                setReaderBarsVisible(true, true);
            }
        });
        dialog.show();
        styleDialogWindow(dialog);
        styleDialogButtons(dialog);
    }

    // ------------------------------------------------------------ 夸克同步

    private SharedPreferences quarkPrefs() {
        return getSharedPreferences("novel", MODE_PRIVATE);
    }

    private String quarkCookie() {
        return quarkPrefs().getString("quark_cookie", "");
    }

    private boolean quarkLoggedIn() {
        return QuarkSync.hasLoginCookie(quarkCookie());
    }

    private String quarkDirFid() {
        return quarkPrefs().getString("quark_dir_fid", "");
    }

    private String quarkDirPath() {
        return quarkPrefs().getString("quark_dir_path", "");
    }

    private boolean quarkConfigured() {
        return quarkLoggedIn() && quarkDirFid().length() > 0;
    }

    private boolean quarkAutoEnabled() {
        return quarkPrefs().getBoolean("quark_auto", true);
    }

    private QuarkSync.Client newQuarkClient() {
        QuarkSync.Client c = new QuarkSync.Client(
                new QuarkSync.Transport() {
                    @Override
                    public QuarkSync.Resp request(String method, String url,
                            Map<String, String> headers, byte[] body)
                            throws Exception {
                        return quarkHttp(method, url, headers, body);
                    }
                }, quarkCookie());
        c.setCookieSink(new QuarkSync.CookieSink() {
            @Override
            public void onCookieUpdated(String cookie) {
                // 只存本机私有存储，不打日志、不显示
                quarkPrefs().edit().putString("quark_cookie", cookie)
                        .apply();
            }
        });
        return c;
    }

    private QuarkSync.Resp quarkHttp(String method, String url,
            Map<String, String> headers, byte[] body) throws Exception {
        java.net.HttpURLConnection conn = (java.net.HttpURLConnection)
                new java.net.URL(url).openConnection();
        conn.setConnectTimeout(20000);
        conn.setReadTimeout(120000);
        conn.setRequestMethod(method);
        conn.setInstanceFollowRedirects(false);
        for (Map.Entry<String, String> e : headers.entrySet()) {
            conn.setRequestProperty(e.getKey(), e.getValue());
        }
        if (body != null) {
            conn.setDoOutput(true);
            conn.setFixedLengthStreamingMode(body.length);
            OutputStream out = conn.getOutputStream();
            out.write(body);
            out.flush();
            out.close();
        }
        QuarkSync.Resp r = new QuarkSync.Resp();
        r.status = conn.getResponseCode();
        Map<String, List<String>> hf = conn.getHeaderFields();
        for (Map.Entry<String, List<String>> e : hf.entrySet()) {
            if (e.getKey() != null) {
                r.headers.put(e.getKey(),
                        new ArrayList<String>(e.getValue()));
            }
        }
        InputStream in = r.status >= 400 ? conn.getErrorStream()
                : conn.getInputStream();
        if (in != null) {
            byte[] raw = readAllBytes(in, 8 * 1024 * 1024);
            r.body = new String(raw, "UTF-8");
        }
        conn.disconnect();
        return r;
    }

    /** 夸克同步全屏页：登录状态、同步目录、文件夹浏览、同步全部。 */
    private void buildQuarkPage() {
        quarkPage = new LinearLayout(this);
        quarkPage.setOrientation(LinearLayout.VERTICAL);
        quarkPage.setBackgroundColor(pal.bg);
        quarkPage.setTag(TAG_BG);
        quarkPage.setPadding(dp(20), dp(14), dp(20), dp(14));
        quarkPage.setVisibility(View.GONE);

        LinearLayout head = makeRow();
        Button back = makeButton("返回", false, true);
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                closeQuarkPage();
            }
        });
        head.addView(back, weightParams(0.7f));
        TextView title = new TextView(this);
        title.setText("夸克同步");
        title.setTextSize(18);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(pal.text);
        title.setTag(TAG_TEXT);
        title.setGravity(android.view.Gravity.CENTER);
        head.addView(title, weightParams(1.4f));
        quarkLogoutBtn = makeButton("退出登录", false, true);
        quarkLogoutBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                quarkLogout();
            }
        });
        head.addView(quarkLogoutBtn, weightParams(0.9f));
        quarkPage.addView(head);

        quarkStatusText = new TextView(this);
        quarkStatusText.setTextSize(14);
        quarkStatusText.setTextColor(pal.text);
        quarkStatusText.setTag(TAG_TEXT);
        quarkStatusText.setLineSpacing(0, 1.35f);
        quarkStatusText.setPadding(0, dp(10), 0, 0);
        quarkPage.addView(quarkStatusText);

        quarkDirText = new TextView(this);
        quarkDirText.setTextSize(14);
        quarkDirText.setTextColor(pal.gray);
        quarkDirText.setTag(TAG_GRAY);
        quarkDirText.setLineSpacing(0, 1.35f);
        quarkDirText.setPadding(0, dp(4), 0, dp(6));
        quarkPage.addView(quarkDirText);

        LinearLayout actRow = makeRow();
        quarkLoginBtn = makeButton("登录夸克", true);
        quarkLoginBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openQuarkLogin();
            }
        });
        actRow.addView(quarkLoginBtn, weightParams(1));
        Button syncAllBtn = makeButton("同步全部", true);
        syncAllBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                syncAllToQuark();
            }
        });
        actRow.addView(syncAllBtn, weightParams(1));
        quarkPage.addView(actRow);

        quarkAutoCheck = new CheckBox(this);
        quarkAutoCheck.setText("下载完成自动同步");
        quarkAutoCheck.setTextSize(14);
        quarkAutoCheck.setTextColor(pal.text);
        quarkAutoCheck.setTag(TAG_TEXT);
        quarkAutoCheck.setButtonTintList(
                ColorStateList.valueOf(checkboxTint()));
        quarkAutoCheck.setChecked(quarkAutoEnabled());
        quarkAutoCheck.setOnCheckedChangeListener(
                new CompoundButton.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(CompoundButton b,
                                                 boolean checked) {
                        quarkPrefs().edit()
                                .putBoolean("quark_auto", checked).apply();
                    }
                });
        quarkPage.addView(quarkAutoCheck);

        quarkPage.addView(makeDivider(dp(8), dp(4)));
        quarkCrumbText = new TextView(this);
        quarkCrumbText.setTextSize(14);
        quarkCrumbText.setTypeface(Typeface.DEFAULT_BOLD);
        quarkCrumbText.setTextColor(pal.text);
        quarkCrumbText.setTag(TAG_TEXT);
        quarkCrumbText.setPadding(0, dp(4), 0, dp(2));
        quarkPage.addView(quarkCrumbText);

        ScrollView folderScroll = new ScrollView(this);
        folderScroll.setBackgroundColor(pal.bg);
        folderScroll.setTag(TAG_BG);
        folderScroll.setFillViewport(true);
        folderScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        quarkFolderBox = new LinearLayout(this);
        quarkFolderBox.setOrientation(LinearLayout.VERTICAL);
        quarkFolderBox.setBackgroundColor(pal.bg);
        quarkFolderBox.setTag(TAG_BG);
        folderScroll.addView(quarkFolderBox);
        quarkPage.addView(folderScroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout dirRow = makeRow();
        Button upBtn = makeButton("上一级", false, true);
        upBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (quarkCrumb.size() > 1) {
                    quarkCrumb.remove(quarkCrumb.size() - 1);
                    loadQuarkFolder();
                }
            }
        });
        dirRow.addView(upBtn, weightParams(0.8f));
        Button newFolderBtn = makeButton("新建文件夹", false, true);
        newFolderBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                promptNewQuarkFolder();
            }
        });
        dirRow.addView(newFolderBtn, weightParams(1));
        Button chooseBtn = makeButton("选定此目录", true);
        chooseBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                chooseQuarkDir();
            }
        });
        dirRow.addView(chooseBtn, weightParams(1.1f));
        quarkPage.addView(dirRow);

        rootFrame.addView(quarkPage, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));
        buildQuarkWebLayer();
    }

    private void buildQuarkWebLayer() {
        quarkWebLayer = new FrameLayout(this);
        quarkWebLayer.setBackgroundColor(pal.bg);
        quarkWebLayer.setTag(TAG_BG);
        quarkWebLayer.setVisibility(View.GONE);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setBackgroundColor(pal.bg);
        col.setTag(TAG_BG);
        LinearLayout head = makeRow();
        head.setPadding(dp(12), dp(8), dp(12), dp(4));
        Button back = makeButton("返回", false, true);
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                closeQuarkLogin();
            }
        });
        head.addView(back, weightParams(0.7f));
        quarkLoginTip = new TextView(this);
        quarkLoginTip.setText("桌面版登录，登好点右边");
        quarkLoginTip.setTextSize(14);
        quarkLoginTip.setTextColor(pal.text);
        quarkLoginTip.setTag(TAG_TEXT);
        quarkLoginTip.setGravity(android.view.Gravity.CENTER);
        head.addView(quarkLoginTip, weightParams(1.6f));
        Button done = makeButton("完成登录", true);
        done.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finishQuarkLogin();
            }
        });
        head.addView(done, weightParams(1));
        col.addView(head);

        // 桌面页在手机上偏宽：给显式缩放按钮；扫码登录时可把当前
        // 二维码页面存成图片，再用夸克 app 从相册扫码。
        LinearLayout tools = makeRow();
        tools.setPadding(dp(12), 0, dp(12), dp(4));
        Button zoomOut = makeButton("缩小", false, true);
        zoomOut.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (quarkWebView != null) {
                    quarkWebView.zoomOut();
                }
            }
        });
        tools.addView(zoomOut, weightParams(0.8f));
        Button zoomIn = makeButton("放大", false, true);
        zoomIn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (quarkWebView != null) {
                    quarkWebView.zoomIn();
                }
            }
        });
        tools.addView(zoomIn, weightParams(0.8f));
        Button refresh = makeButton("刷新", false, true);
        refresh.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                loadQuarkDesktopLogin();
            }
        });
        tools.addView(refresh, weightParams(0.8f));
        Button saveQr = makeButton("保存二维码图", false, true);
        saveQr.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                saveQuarkLoginScreenshot();
            }
        });
        tools.addView(saveQr, weightParams(1.4f));
        col.addView(tools);

        quarkWebView = new WebView(this);
        WebSettings ws = quarkWebView.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(true);
        // 关键修复：伪装 Windows 桌面 Chrome。旧版 Android Mobile UA
        // 会被 pan.quark.cn 识别为手机并跳「立即下载」落地页。
        ws.setUserAgentString(QuarkSync.DESKTOP_UA);
        ws.setUseWideViewPort(true);
        ws.setLoadWithOverviewMode(true);
        ws.setSupportZoom(true);
        ws.setBuiltInZoomControls(true);
        ws.setDisplayZoomControls(false);
        ws.setLoadsImagesAutomatically(true);
        ws.setJavaScriptCanOpenWindowsAutomatically(true);
        ws.setSupportMultipleWindows(true);
        ws.setMixedContentMode(
                WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        quarkWebView.setFocusable(true);
        quarkWebView.setFocusableInTouchMode(true);
        quarkWebView.setDescendantFocusability(
                ViewGroup.FOCUS_AFTER_DESCENDANTS);
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance()
                .setAcceptThirdPartyCookies(quarkWebView, true);
        quarkWebView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view,
                                                    String url) {
                return handleQuarkLoginNavigation(url, true);
            }

            @Override
            public boolean shouldOverrideUrlLoading(
                    WebView view, WebResourceRequest request) {
                String url = request == null || request.getUrl() == null
                        ? "" : request.getUrl().toString();
                boolean gesture = request != null && request.hasGesture();
                return handleQuarkLoginNavigation(url, gesture);
            }

            @Override
            public void onPageStarted(WebView view, String url,
                                      Bitmap favicon) {
                spoofQuarkDesktopNavigator(view);
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                spoofQuarkDesktopNavigator(view);
                CookieManager.getInstance().flush();
                if (quarkWebLayer.getVisibility() == View.VISIBLE
                        && QuarkSync.hasLoginCookie(
                                collectQuarkCookies())) {
                    quarkLoginTip.setText("已检测到登录，点右边完成");
                }
            }
        });
        quarkWebView.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onCreateWindow(WebView view, boolean isDialog,
                                          boolean isUserGesture,
                                          Message resultMsg) {
                // 登录弹窗/新窗口仍在本 WebView 打开，避免丢登录态。
                WebView popup = new WebView(MainActivity.this);
                popup.getSettings().setJavaScriptEnabled(true);
                popup.getSettings().setDomStorageEnabled(true);
                popup.getSettings().setUserAgentString(
                        QuarkSync.DESKTOP_UA);
                popup.setWebViewClient(new WebViewClient() {
                    @Override
                    public boolean shouldOverrideUrlLoading(
                            WebView v, WebResourceRequest request) {
                        String url = request == null
                                || request.getUrl() == null ? ""
                                : request.getUrl().toString();
                        if (handleQuarkLoginNavigation(url,
                                request != null && request.hasGesture())) {
                            return true;
                        }
                        quarkWebView.loadUrl(url);
                        return true;
                    }
                });
                WebView.WebViewTransport transport =
                        (WebView.WebViewTransport) resultMsg.obj;
                transport.setWebView(popup);
                resultMsg.sendToTarget();
                return true;
            }
        });
        col.addView(quarkWebView, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        quarkWebLayer.addView(col, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));
        rootFrame.addView(quarkWebLayer, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));
    }

    /** 拦截下载落地页/商店/app 意图；自动跳转被拦时回桌面登录入口一次。 */
    private boolean handleQuarkLoginNavigation(String url,
                                               boolean hasGesture) {
        if (!QuarkSync.shouldBlockLoginNavigation(url)) {
            return false;
        }
        long now = System.currentTimeMillis();
        if (now - quarkBlockToastAt > 2500) {
            quarkBlockToastAt = now;
            Toast.makeText(this, "已拦截下载页，请在页面里登录",
                    Toast.LENGTH_LONG).show();
        }
        if (!hasGesture && !quarkLoginReloadedAfterBlock
                && quarkWebLayer.getVisibility() == View.VISIBLE) {
            quarkLoginReloadedAfterBlock = true;
            quarkWebView.post(new Runnable() {
                @Override
                public void run() {
                    loadQuarkDesktopLogin();
                }
            });
        }
        return true;
    }

    /** 补一层桌面环境信号，防页面脚本按触摸/平台切手机版。 */
    private void spoofQuarkDesktopNavigator(WebView view) {
        if (view == null) {
            return;
        }
        view.evaluateJavascript(
                "(function(){try{"
                        + "Object.defineProperty(navigator,'platform',"
                        + "{get:function(){return 'Win32';}});"
                        + "Object.defineProperty(navigator,"
                        + "'maxTouchPoints',"
                        + "{get:function(){return 0;}});"
                        + "}catch(e){}})();", null);
    }

    private void loadQuarkDesktopLogin() {
        if (quarkWebView == null) {
            return;
        }
        // 清掉旧手机落地页缓存（不清 Cookie），带桌面 UA 重新进站。
        quarkWebView.clearCache(true);
        java.util.Map<String, String> headers =
                new java.util.HashMap<String, String>();
        headers.put("User-Agent", QuarkSync.DESKTOP_UA);
        quarkWebView.loadUrl(QuarkSync.LOGIN_URL, headers);
        quarkWebView.requestFocus();
    }

    /** 把当前登录页（含二维码）存到相册，供夸克 app 从相册扫码。 */
    private void saveQuarkLoginScreenshot() {
        if (quarkWebView == null || quarkWebView.getWidth() <= 0
                || quarkWebView.getHeight() <= 0) {
            Toast.makeText(this, "页面还没加载好", Toast.LENGTH_SHORT)
                    .show();
            return;
        }
        Bitmap bmp = null;
        try {
            bmp = Bitmap.createBitmap(quarkWebView.getWidth(),
                    quarkWebView.getHeight(), Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(bmp);
            quarkWebView.draw(canvas);
            String name = "看下-夸克登录二维码-"
                    + System.currentTimeMillis() + ".png";
            ContentValues values = new ContentValues();
            values.put(MediaStore.Images.Media.DISPLAY_NAME, name);
            values.put(MediaStore.Images.Media.MIME_TYPE, "image/png");
            if (Build.VERSION.SDK_INT >= 29) {
                values.put(MediaStore.Images.Media.RELATIVE_PATH,
                        Environment.DIRECTORY_PICTURES + "/看下");
                values.put(MediaStore.Images.Media.IS_PENDING, 1);
            }
            Uri uri = getContentResolver().insert(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
            if (uri == null) {
                throw new IOException("相册写入失败");
            }
            OutputStream out = getContentResolver().openOutputStream(uri);
            if (out == null) {
                throw new IOException("相册写入失败");
            }
            try {
                if (!bmp.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                    throw new IOException("图片保存失败");
                }
            } finally {
                out.close();
            }
            if (Build.VERSION.SDK_INT >= 29) {
                values.clear();
                values.put(MediaStore.Images.Media.IS_PENDING, 0);
                getContentResolver().update(uri, values, null, null);
            }
            Toast.makeText(this,
                    "已存到相册，用夸克扫一扫从相册选这张图",
                    Toast.LENGTH_LONG).show();
        } catch (Exception e) {
            Toast.makeText(this,
                    "保存失败，可截图后用夸克从相册扫码",
                    Toast.LENGTH_LONG).show();
        } finally {
            if (bmp != null) {
                bmp.recycle();
            }
        }
    }

    private String collectQuarkCookies() {
        CookieManager cm = CookieManager.getInstance();
        String merged = "";
        String[] urls = {"https://pan.quark.cn", "https://drive.quark.cn",
                "https://drive-pc.quark.cn", "https://quark.cn"};
        for (int i = 0; i < urls.length; i++) {
            String c = cm.getCookie(urls[i]);
            if (c != null && c.length() > 0) {
                merged = QuarkSync.mergeCookies(merged, c);
            }
        }
        return merged;
    }

    private void openQuarkPage() {
        quarkPageOpen = true;
        quarkPage.setVisibility(View.VISIBLE);
        quarkPage.bringToFront();
        refreshQuarkHeader();
        if (quarkLoggedIn()) {
            if (quarkCrumb.isEmpty()) {
                quarkCrumb.add(new String[]{"0", "夸克网盘"});
            }
            loadQuarkFolder();
            verifyQuarkLogin(false);
        } else {
            quarkFolderBox.removeAllViews();
            quarkCrumbText.setText("");
        }
    }

    private void closeQuarkPage() {
        quarkPageOpen = false;
        quarkPage.setVisibility(View.GONE);
    }

    private void refreshQuarkHeader() {
        boolean logged = quarkLoggedIn();
        String user = quarkPrefs().getString("quark_user", "");
        quarkStatusText.setText(logged
                ? "已登录夸克" + (user.length() > 0 ? "：" + user : "")
                : "还没登录夸克");
        quarkDirText.setText(quarkDirFid().length() > 0
                ? "同步到：" + quarkDirPath()
                : "同步目录：还没选（登录后在下面选）");
        quarkLoginBtn.setText(logged ? "重新登录" : "登录夸克");
        quarkLogoutBtn.setVisibility(logged ? View.VISIBLE : View.GONE);
    }

    private void openQuarkLogin() {
        quarkLoginReloadedAfterBlock = false;
        quarkLoginTip.setText("桌面版登录，登好点右边");
        quarkWebLayer.setVisibility(View.VISIBLE);
        quarkWebLayer.bringToFront();
        loadQuarkDesktopLogin();
    }

    private void closeQuarkLogin() {
        quarkWebLayer.setVisibility(View.GONE);
        quarkWebView.stopLoading();
    }

    /** 从 WebView 取夸克域 Cookie（密码不经我们手，只存登录态）。 */
    private void finishQuarkLogin() {
        CookieManager.getInstance().flush();
        String merged = collectQuarkCookies();
        if (!QuarkSync.hasLoginCookie(merged)) {
            Toast.makeText(this,
                    "还没检测到登录成功，先在页面里登好再点完成登录",
                    Toast.LENGTH_LONG).show();
            return;
        }
        quarkPrefs().edit().putString("quark_cookie", merged).apply();
        closeQuarkLogin();
        refreshQuarkHeader();
        if (quarkCrumb.isEmpty()) {
            quarkCrumb.add(new String[]{"0", "夸克网盘"});
        }
        verifyQuarkLogin(true);
        loadQuarkFolder();
    }

    private void verifyQuarkLogin(final boolean announce) {
        quarkExec.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    QuarkSync.Client c = newQuarkClient();
                    c.refreshSession();
                    final String name = c.userName();
                    quarkPrefs().edit().putString("quark_user", name)
                            .apply();
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            refreshQuarkHeader();
                            if (announce) {
                                Toast.makeText(MainActivity.this,
                                        "夸克登录成功：" + name,
                                        Toast.LENGTH_SHORT).show();
                                log("夸克登录成功：" + name
                                        + "。在下面选同步目录。");
                            }
                        }
                    });
                } catch (final Exception e) {
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            quarkStatusText.setText("夸克登录已失效，"
                                    + "请重新登录");
                            log("夸克登录校验失败：" + friendlyError(e));
                            if (announce) {
                                Toast.makeText(MainActivity.this,
                                        "登录校验失败，请重新登录",
                                        Toast.LENGTH_LONG).show();
                            }
                        }
                    });
                }
            }
        });
    }

    private void quarkLogout() {
        quarkPrefs().edit().remove("quark_cookie").remove("quark_user")
                .apply();
        CookieManager cm = CookieManager.getInstance();
        cm.removeAllCookies(null);
        cm.flush();
        quarkCrumb.clear();
        quarkFolderBox.removeAllViews();
        quarkCrumbText.setText("");
        refreshQuarkHeader();
        log("已退出夸克登录（本机保存的登录态已清除，同步目录选择保留）。");
    }

    private String quarkCurrentFid() {
        return quarkCrumb.isEmpty() ? "0"
                : quarkCrumb.get(quarkCrumb.size() - 1)[0];
    }

    private String quarkCurrentPath() {
        List<String> names = new ArrayList<String>();
        for (int i = 1; i < quarkCrumb.size(); i++) {
            names.add(quarkCrumb.get(i)[1]);
        }
        return QuarkSync.joinPath(names);
    }

    private void loadQuarkFolder() {
        if (!quarkLoggedIn()) {
            return;
        }
        final String fid = quarkCurrentFid();
        quarkCrumbText.setText(quarkCurrentPath());
        quarkFolderBox.removeAllViews();
        TextView loading = new TextView(this);
        loading.setText("正在读取夸克目录……");
        loading.setTextSize(14);
        loading.setTextColor(pal.gray);
        loading.setTag(TAG_GRAY);
        loading.setPadding(0, dp(10), 0, 0);
        quarkFolderBox.addView(loading);
        quarkExec.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    QuarkSync.Client c = newQuarkClient();
                    final List<QuarkSync.Entry> entries =
                            c.listFiles(fid);
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            if (quarkPageOpen
                                    && fid.equals(quarkCurrentFid())) {
                                renderQuarkFolder(entries);
                            }
                        }
                    });
                } catch (final Exception e) {
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            quarkFolderBox.removeAllViews();
                            TextView err = new TextView(MainActivity.this);
                            err.setText("读取失败：" + friendlyError(e)
                                    + "\n登录过期就点「重新登录」。");
                            err.setTextSize(14);
                            err.setTextColor(pal.text);
                            err.setTag(TAG_TEXT);
                            err.setPadding(0, dp(10), 0, 0);
                            quarkFolderBox.addView(err);
                            log("夸克列目录失败：" + friendlyError(e));
                        }
                    });
                }
            }
        });
    }

    private void renderQuarkFolder(List<QuarkSync.Entry> entries) {
        quarkFolderBox.removeAllViews();
        int dirs = 0;
        for (int i = 0; i < entries.size(); i++) {
            final QuarkSync.Entry e = entries.get(i);
            if (!e.dir) {
                continue;
            }
            dirs++;
            Button row = makeButton(e.name + "  ›", false, true);
            setButtonColorIndex(row, dirs - 1);
            row.setTextSize(15);
            row.setGravity(android.view.Gravity.START
                    | android.view.Gravity.CENTER_VERTICAL);
            row.setPadding(dp(14), dp(10), dp(14), dp(10));
            LinearLayout.LayoutParams rowParams =
                    new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT);
            rowParams.setMargins(0, dp(4), 0, dp(4));
            row.setLayoutParams(rowParams);
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    quarkCrumb.add(new String[]{e.fid, e.name});
                    loadQuarkFolder();
                }
            });
            quarkFolderBox.addView(row);
        }
        if (dirs == 0) {
            TextView empty = new TextView(this);
            empty.setText("这一层没有文件夹，可新建，或直接选定此目录");
            empty.setTextSize(14);
            empty.setTextColor(pal.gray);
            empty.setTag(TAG_GRAY);
            empty.setPadding(0, dp(10), 0, 0);
            quarkFolderBox.addView(empty);
        }
    }

    private void promptNewQuarkFolder() {
        if (!quarkLoggedIn()) {
            Toast.makeText(this, "先登录夸克", Toast.LENGTH_SHORT).show();
            return;
        }
        final EditText input = makeInput("文件夹名", 15);
        showStyled(new AlertDialog.Builder(this, darkMode
                ? android.R.style.Theme_Material_Dialog_Alert
                : android.R.style.Theme_Material_Light_Dialog_Alert)
                .setTitle("新建文件夹")
                .setView(input)
                .setPositiveButton("新建", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        final String name = input.getText().toString()
                                .trim();
                        if (name.length() == 0) {
                            return;
                        }
                        final String parent = quarkCurrentFid();
                        quarkExec.execute(new Runnable() {
                            @Override
                            public void run() {
                                try {
                                    newQuarkClient()
                                            .createFolder(parent, name);
                                    ui.post(new Runnable() {
                                        @Override
                                        public void run() {
                                            log("夸克已建文件夹：" + name);
                                            loadQuarkFolder();
                                        }
                                    });
                                } catch (final Exception e) {
                                    ui.post(new Runnable() {
                                        @Override
                                        public void run() {
                                            Toast.makeText(
                                                    MainActivity.this,
                                                    "新建失败："
                                                            + friendlyError(e),
                                                    Toast.LENGTH_LONG).show();
                                            log("夸克新建文件夹失败："
                                                    + friendlyError(e));
                                        }
                                    });
                                }
                            }
                        });
                    }
                })
                .setNegativeButton("取消", null)
                );
    }

    private void chooseQuarkDir() {
        if (!quarkLoggedIn()) {
            Toast.makeText(this, "先登录夸克", Toast.LENGTH_SHORT).show();
            return;
        }
        quarkPrefs().edit()
                .putString("quark_dir_fid", quarkCurrentFid())
                .putString("quark_dir_path", quarkCurrentPath())
                .apply();
        refreshQuarkHeader();
        Toast.makeText(this, "同步目录已定：" + quarkCurrentPath(),
                Toast.LENGTH_LONG).show();
        log("夸克同步目录已定：" + quarkCurrentPath()
                + "。下载完成会自动同步，书架里也能手动同步全部。");
    }

    private void setQuarkSyncState(final Shelf.Book book, String state) {
        quarkSyncState.put(book.key(), state);
        ui.post(new Runnable() {
            @Override
            public void run() {
                if (currentPage == PAGE_SHELF) {
                    refreshShelfUi();
                }
            }
        });
    }

    private void syncAllToQuark() {
        if (!quarkConfigured()) {
            Toast.makeText(this,
                    quarkLoggedIn() ? "先在上面选定同步目录"
                            : "先登录夸克并选同步目录",
                    Toast.LENGTH_LONG).show();
            return;
        }
        List<Shelf.Book> books;
        synchronized (shelfBooks) {
            books = new ArrayList<Shelf.Book>(shelfBooks);
        }
        if (books.isEmpty()) {
            Toast.makeText(this, "书架是空的", Toast.LENGTH_SHORT).show();
            return;
        }
        log("开始同步全部到夸克（" + books.size() + " 本）……");
        for (int i = 0; i < books.size(); i++) {
            syncBookToQuark(books.get(i), false);
        }
    }

    /** 同步一本书到夸克选定目录（后台串行队列，进度进书架标签+日志）。 */
    private void syncBookToQuark(final Shelf.Book book,
                                 final boolean manual) {
        if (!quarkConfigured()) {
            if (manual) {
                Toast.makeText(this,
                        quarkLoggedIn() ? "先到书架「夸克同步」选同步目录"
                                : "先到书架「夸克同步」登录夸克",
                        Toast.LENGTH_LONG).show();
                openQuarkPage();
            }
            return;
        }
        setQuarkSyncState(book, "等待同步");
        quarkExec.execute(new Runnable() {
            @Override
            public void run() {
                quarkSyncing = true;
                try {
                    byte[] data = readBookBytes(book);
                    String fileName = book.title + ".txt";
                    QuarkSync.Client c = newQuarkClient();
                    c.refreshSession();
                    List<QuarkSync.Entry> existing =
                            c.listFiles(quarkDirFid());
                    int decide = QuarkSync.decide(existing, fileName,
                            data.length);
                    if (decide == QuarkSync.DECIDE_SKIP) {
                        setQuarkSyncState(book, "已同步");
                        log("夸克已有同名同大小，跳过：《" + book.title
                                + "》");
                        return;
                    }
                    String uploadName = fileName;
                    if (decide == QuarkSync.DECIDE_RENAME) {
                        uploadName = QuarkSync.renamedName(existing,
                                fileName);
                        log("夸克已有同名不同大小，不覆盖旧文件，"
                                + "改名上传：" + uploadName);
                    }
                    setQuarkSyncState(book, "同步中 0%");
                    log("正在同步到夸克：《" + book.title + "》（"
                            + formatSize(data.length) + "）→ "
                            + quarkDirPath());
                    final long[] lastPct = {-1};
                    c.upload(quarkDirFid(), uploadName, data,
                            new QuarkSync.Progress() {
                                @Override
                                public void onProgress(long sent,
                                                       long total) {
                                    long pct = total <= 0 ? 100
                                            : sent * 100 / total;
                                    if (pct != lastPct[0]
                                            && pct % 5 == 0) {
                                        lastPct[0] = pct;
                                        setQuarkSyncState(book,
                                                "同步中 " + pct + "%");
                                    }
                                }
                            });
                    setQuarkSyncState(book, "已同步");
                    log("已同步到夸克：《" + book.title + "》→ "
                            + quarkDirPath() + " / " + uploadName);
                } catch (final Exception e) {
                    setQuarkSyncState(book, "同步失败");
                    String hint = e instanceof QuarkSync.QuarkException
                            && ((QuarkSync.QuarkException) e)
                                    .looksLikeAuth()
                            ? "（登录可能过期，到「夸克同步」重新登录，"
                                    + "再长按这本书重试）"
                            : "（长按这本书可重试）";
                    log("同步到夸克失败：《" + book.title + "》"
                            + friendlyError(e) + hint);
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            Toast.makeText(MainActivity.this,
                                    "同步失败：《" + book.title + "》",
                                    Toast.LENGTH_LONG).show();
                        }
                    });
                } finally {
                    quarkSyncing = false;
                }
            }
        });
    }

    private byte[] readBookBytes(Shelf.Book book) throws Exception {
        if (book.path.length() > 0) {
            return readAllBytes(new FileInputStream(new File(book.path)),
                    200 * 1024 * 1024);
        }
        InputStream in = getContentResolver()
                .openInputStream(Uri.parse(book.uri));
        if (in == null) {
            throw new IOException("打不开这本书的文件");
        }
        return readAllBytes(in, 200 * 1024 * 1024);
    }

}
