package local.salt.netease;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import de.robv.android.xposed.XposedBridge;
import local.salt.netease.host.HostSidebarNativeExperiment;
import local.salt.netease.model.Account;
import local.salt.netease.model.PlaylistBrief;
import local.salt.netease.model.Song;
import local.salt.netease.net.NeteaseApi;

/** Native Android UI injected without replacing Salt Player's Compose hierarchy. */
public final class HostUi {
    private int RED;
    private int TEXT;
    private int MUTED;
    private int STROKE;
    private int ON_HIGHLIGHT;
    private SaltUi.Theme saltTheme;
    private static HostUi instance;

    static void attach(Activity activity) {
        if (instance == null) {
            instance = new HostUi();
        }
        instance.attachUi(activity);
    }

    static void detach(Activity activity) {
        if (instance != null) {
            instance.detachUi(activity);
        }
    }

    public static void refreshFloatingEntry(Activity activity) {
        if (instance == null || instance.activity != activity || instance.entry == null) return;
        boolean hidden = HostSidebarNativeExperiment.hasConfirmedEntry(activity);
        int visibility = hidden ? View.GONE : View.VISIBLE;
        if (instance.entry.getVisibility() != visibility) {
            instance.entry.setVisibility(visibility);
            XposedBridge.log("SaltNeteaseHook: SIDEBAR_NATIVE state="
                    + (hidden ? "FLOATING_HIDDEN_CONFIRMED" : "FLOATING_RESTORED"));
        }
    }

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newFixedThreadPool(3);
    private final List<Song> songs = new ArrayList<>();
    private final List<PlaylistBrief> playlists = new ArrayList<>();
    private final SongAdapter songAdapter = new SongAdapter();
    private final PlaylistAdapter playlistAdapter = new PlaylistAdapter();
    private final List<Button> tabButtons = new ArrayList<>();
    private String selectedTab = "搜索";

    private Activity activity;
    private TextView entry;
    private Dialog dialog;
    private FrameLayout page;
    private TextView status;
    private TextView currentTrack;
    private TextView playbackState;
    private TextView qualityStatus;
    private Button toggleButton;
    private Button modeButton;
    private Button qualityButton;
    private TextView accountSummary;
    private ImageView qrImage;
    private TextView qrStatus;
    private NeteaseApi api;
    private PlayerController player;
    private long loadGeneration;
    private String qrKey;
    private boolean qrPolling;

    private final PlayerController.Listener playerListener = new PlayerController.Listener() {
        @Override
        public void onTrackChanged(Song song) {
            if (currentTrack != null) {
                currentTrack.setText(song == null ? "尚未选择在线歌曲"
                        : song.getName() + " — " + song.getArtists());
            }
            updateQualityStatus();
        }

        @Override
        public void onPlaybackState(String state, boolean playing) {
            if (playbackState != null) {
                playbackState.setText(state);
            }
            if (toggleButton != null) {
                toggleButton.setText(playing ? "暂停" : "播放");
            }
            updateQualityStatus();
        }
    };

    private final Runnable qrPollRunnable = new Runnable() {
        @Override
        public void run() {
            pollQr();
        }
    };

    private void attachUi(Activity newActivity) {
        if (activity == newActivity && entry != null && entry.getParent() != null) {
            refreshFloatingEntry(newActivity);
            entry.bringToFront();
            return;
        }
        if (activity != null) {
            detachUi(activity);
        }
        activity = newActivity;
        applySaltTheme();
        api = NeteaseApi.get(activity.getApplicationContext());
        player = PlayerController.get(activity.getApplicationContext());

        View content = activity.findViewById(android.R.id.content);
        if (!(content instanceof FrameLayout)) {
            XposedBridge.log("SaltNeteaseHook: android.R.id.content is not a FrameLayout");
            return;
        }
        entry = new TextView(activity);
        entry.setText("☁ 网易云");
        entry.setTextColor(Color.WHITE);
        entry.setTextSize(14);
        entry.setTypeface(Typeface.DEFAULT_BOLD);
        entry.setGravity(Gravity.CENTER);
        entry.setPadding(dp(14), 0, dp(14), 0);
        entry.setElevation(dp(8));
        GradientDrawable background = new GradientDrawable();
        background.setColor(RED);
        background.setCornerRadius(dp(22));
        entry.setBackground(background);
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(44), Gravity.END | Gravity.BOTTOM);
        params.setMargins(dp(12), dp(12), dp(16), dp(104));
        entry.setLayoutParams(params);
        entry.setOnClickListener(view -> showDialog());
        entry.setOnLongClickListener(view -> {
            entry.setVisibility(View.GONE);
            Toast.makeText(activity, "入口已隐藏，重新打开椒盐音乐可恢复", Toast.LENGTH_LONG).show();
            return true;
        });
        entry.setOnTouchListener(new View.OnTouchListener() {
            private float downX;
            private float downY;
            private int startLeft;
            private int startTop;
            private boolean dragging;

            @Override
            public boolean onTouch(View view, MotionEvent event) {
                if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                    downX = event.getRawX();
                    downY = event.getRawY();
                    startLeft = view.getLeft();
                    startTop = view.getTop();
                    dragging = false;
                    return false;
                }
                if (event.getActionMasked() == MotionEvent.ACTION_MOVE) {
                    float dx = event.getRawX() - downX;
                    float dy = event.getRawY() - downY;
                    if (!dragging && Math.abs(dx) + Math.abs(dy) > dp(8)) {
                        dragging = true;
                    }
                    if (dragging) {
                        ViewGroup parent = (ViewGroup) view.getParent();
                        FrameLayout.LayoutParams layout =
                                (FrameLayout.LayoutParams) view.getLayoutParams();
                        layout.gravity = Gravity.TOP | Gravity.START;
                        layout.leftMargin = clamp(startLeft + Math.round(dx), 0,
                                Math.max(0, parent.getWidth() - view.getWidth()));
                        layout.topMargin = clamp(startTop + Math.round(dy), 0,
                                Math.max(0, parent.getHeight() - view.getHeight()));
                        view.setLayoutParams(layout);
                    }
                    return dragging;
                }
                if (event.getActionMasked() == MotionEvent.ACTION_UP && !dragging) {
                    return view.performClick();
                }
                if (event.getActionMasked() == MotionEvent.ACTION_UP && dragging) {
                    dragging = false;
                    return true;
                }
                if (event.getActionMasked() == MotionEvent.ACTION_CANCEL) {
                    dragging = false;
                }
                return false;
            }
        });
        ((FrameLayout) content).addView(entry);
        refreshFloatingEntry(newActivity);
        entry.bringToFront();
    }

    private void applySaltTheme() {
        saltTheme = SaltUi.Theme.from(activity);
        RED = saltTheme.highlight;
        TEXT = saltTheme.text;
        MUTED = saltTheme.subText;
        STROKE = saltTheme.stroke;
        ON_HIGHLIGHT = saltTheme.onHighlight;
    }

    private void detachUi(Activity oldActivity) {
        if (activity != oldActivity) {
            return;
        }
        stopQrPolling();
        if (dialog != null) {
            dialog.dismiss();
            dialog = null;
        }
        if (entry != null && entry.getParent() instanceof ViewGroup) {
            ((ViewGroup) entry.getParent()).removeView(entry);
        }
        entry = null;
        activity = null;
        if (player != null) {
            player.setListener(null);
        }
    }

    private void showDialog() {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) {
            return;
        }
        try {
            Intent intent = new Intent().setClassName("local.salt.netease",
                    local.salt.netease.ui.BridgeActivity.class.getName());
            activity.startActivity(intent);
        } catch (Exception error) {
            XposedBridge.log("SaltNeteaseHook: unable to open BridgeActivity");
            XposedBridge.log(error);
            Toast.makeText(activity, "无法打开网易云桥界面", Toast.LENGTH_SHORT).show();
        }
    }

    static void runLocalProbe(Activity probeActivity, int kind) {
        attach(probeActivity);
        if (instance != null) {
            instance.playLocalProbe(kind);
        }
    }

    static void runControl(Activity controlActivity, String action) {
        attach(controlActivity);
        if (instance == null || instance.player == null) {
            return;
        }
        XposedBridge.log("SaltNeteaseHook: local host control=" + action);
        switch (action) {
            case "next":
                instance.player.next();
                break;
            case "previous":
                instance.player.previous();
                break;
            case "toggle":
                instance.player.toggle();
                break;
            default:
                XposedBridge.log("SaltNeteaseHook: unknown local host control");
                break;
        }
    }

    private void showLegacyDialog() {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) {
            return;
        }
        if (dialog != null && dialog.isShowing()) {
            return;
        }
        dialog = new Dialog(activity, android.R.style.Theme_Material_Light_NoActionBar);
        LinearLayout root = vertical();

        View handle = new View(activity);
        GradientDrawable handleBackground = new GradientDrawable();
        handleBackground.setColor(SaltUi.withAlpha(MUTED, 0.35f));
        handleBackground.setCornerRadius(dp(4));
        handle.setBackground(handleBackground);
        LinearLayout.LayoutParams handleParams = new LinearLayout.LayoutParams(dp(40), dp(4));
        handleParams.gravity = Gravity.CENTER_HORIZONTAL;
        handleParams.setMargins(0, dp(4), 0, dp(4));
        root.addView(handle, handleParams);

        LinearLayout header = horizontal();
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = text("网易云音乐", 24, TEXT);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        header.addView(title, new LinearLayout.LayoutParams(0, dp(56), 1));
        Button close = button("×");
        close.setTextSize(24);
        close.setTextColor(MUTED);
        close.setBackground(SaltUi.plain(saltTheme, dp(22)));
        close.setOnClickListener(view -> dialog.dismiss());
        header.addView(close, new LinearLayout.LayoutParams(dp(44), dp(44)));
        root.addView(header, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        tabButtons.clear();
        LinearLayout tabs = horizontal();
        addTab(tabs, "搜索", this::showSearch);
        addTab(tabs, "推荐", this::showDailySongs);
        addTab(tabs, "我的歌单", this::showPlaylists);
        addTab(tabs, "账号", this::showAccount);
        root.addView(tabs, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        status = text("就绪", 12, MUTED);
        status.setPadding(dp(4), dp(4), dp(4), dp(4));
        root.addView(status);

        page = new FrameLayout(activity);
        root.addView(page, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        View playbackBar = createPlaybackBar();
        LinearLayout.LayoutParams playbackParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        playbackParams.setMargins(dp(8), dp(4), dp(8), dp(8));
        root.addView(playbackBar, playbackParams);

        dialog.setContentView(root);
        dialog.setOnDismissListener(ignored -> {
            stopQrPolling();
            if (player != null) {
                player.setListener(null);
            }
        });
        presentSheet(dialog, root, false);
        player.setListener(playerListener);
        showSearch();
    }

    private void presentSheet(Dialog target, View content, boolean wrapHeight) {
        int widthPixels = activity.getResources().getDisplayMetrics().widthPixels;
        int heightPixels = activity.getResources().getDisplayMetrics().heightPixels;
        boolean floating = widthPixels >= dp(600) && heightPixels >= dp(480);
        content.setBackground(SaltUi.sheet(saltTheme, dp(24), !floating));
        content.setClipToOutline(true);
        target.setContentView(content);
        target.show();
        Window window = target.getWindow();
        if (window == null) {
            return;
        }
        int width = floating ? Math.min(dp(720), widthPixels - dp(64))
                : WindowManager.LayoutParams.MATCH_PARENT;
        int height;
        if (wrapHeight) {
            height = WindowManager.LayoutParams.WRAP_CONTENT;
        } else if (floating) {
            height = Math.min(dp(900), heightPixels - dp(64));
        } else {
            height = Math.round(heightPixels * 0.94f);
        }
        window.setLayout(width, height);
        window.setGravity(floating ? Gravity.CENTER : Gravity.BOTTOM);
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.setDimAmount(0.35f);
        window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
    }

    private View createPlaybackBar() {
        LinearLayout bar = vertical();
        bar.setPadding(dp(16), dp(12), dp(16), dp(12));
        bar.setBackground(SaltUi.card(saltTheme, dp(24)));
        bar.setClipToOutline(true);
        currentTrack = text("尚未选择在线歌曲", 15, TEXT);
        currentTrack.setSingleLine(true);
        currentTrack.setTypeface(Typeface.DEFAULT_BOLD);
        bar.addView(currentTrack);
        playbackState = text("未播放", 12, MUTED);
        bar.addView(playbackState);
        qualityStatus = text("请求音质：" + player.getQualityLabel(), 12, MUTED);
        bar.addView(qualityStatus);

        LinearLayout controls = horizontal();
        addControl(controls, "上一首", () -> player.previous());
        toggleButton = addControl(controls, "播放", () -> player.toggle());
        addControl(controls, "下一首", () -> player.next());
        addControl(controls, "停止", () -> player.stop());
        bar.addView(controls);

        LinearLayout outputControls = horizontal();
        modeButton = addControl(outputControls, "模式：" + player.getModeLabel(), () -> {
            String label = player.cycleMode();
            modeButton.setText("模式：" + label);
        });
        qualityButton = addControl(outputControls, "音质：" + player.getQualityLabel(), () -> {
            showQualityChooser();
        });
        Button clearCache = addControl(outputControls, "清理缓存", () -> player.clearCache());
        modeButton.setTextSize(12);
        qualityButton.setTextSize(12);
        clearCache.setTextSize(12);
        bar.addView(outputControls);
        if (LocalQueueProbe.isEnabled()) {
            LinearLayout probeControls = horizontal();
            addControl(probeControls, "E1 三曲", () -> playLocalProbe(0));
            addControl(probeControls, "E1 重复", () -> playLocalProbe(1));
            addControl(probeControls, "E1 快切", () -> playLocalProbe(2));
            bar.addView(probeControls);
        }
        return bar;
    }

    private void playLocalProbe(int kind) {
        if (activity == null) {
            return;
        }
        final android.content.Context context = activity.getApplicationContext();
        XposedBridge.log("SaltNeteaseHook: local queue probe requested kind=" + kind);
        if (status != null) {
            status.setText("正在检查本地测试音频…");
        }
        io.execute(() -> {
            try {
                final local.salt.netease.playback.PlaybackRequest first =
                        LocalQueueProbe.create(context, kind);
                final local.salt.netease.playback.PlaybackRequest second = kind == 2
                        ? LocalQueueProbe.create(context, 3) : null;
                XposedBridge.log("SaltNeteaseHook: local queue probe created request="
                        + first.getRequestId());
                main.post(() -> {
                    player.playResolvedQueue(first);
                    if (second != null) {
                        player.playResolvedQueue(second);
                    }
                });
            } catch (Exception error) {
                main.post(() -> {
                    if (status != null) {
                        status.setText("本地队列实验失败：" + safeMessage(error));
                    }
                    XposedBridge.log("SaltNeteaseHook: local queue probe failed");
                    XposedBridge.log(error);
                });
            }
        });
    }

    private void updateQualityStatus() {
        if (qualityStatus != null && player != null) {
            qualityStatus.setText(player.getQualityStatus());
        }
    }

    private void showQualityChooser() {
        if (activity == null) {
            return;
        }
        Dialog chooser = new Dialog(activity, android.R.style.Theme_Material_Light_NoActionBar);
        LinearLayout content = vertical();
        TextView title = text("选择请求音质", 24, TEXT);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setPadding(dp(16), dp(16), dp(16), dp(12));
        content.addView(title);
        String[] levels = player.getQualityOptions();
        for (int i = 0; i < levels.length; i++) {
            String level = levels[i];
            boolean selected = level.equals(player.getQuality());
            Button item = button(player.getQualityLabelFor(level) + (selected ? "  ✓" : ""));
            item.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            item.setBackground(SaltUi.popupItem(saltTheme, dp(16)));
            item.setTextColor(selected ? RED : TEXT);
            item.setOnClickListener(view -> {
                player.setQuality(level);
                qualityButton.setText("音质：" + player.getQualityLabel());
                updateQualityStatus();
                chooser.dismiss();
            });
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(56));
            params.setMargins(dp(4), dp(2), dp(4), dp(2));
            content.addView(item, params);
        }
        presentSheet(chooser, content, true);
    }

    private void addTab(LinearLayout parent, String label, Runnable action) {
        Button button = button(label);
        button.setOnClickListener(view -> {
            selectedTab = label;
            action.run();
            updateTabStyles();
        });
        tabButtons.add(button);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, dp(46), 1);
        params.setMargins(dp(2), 0, dp(2), 0);
        parent.addView(button, params);
    }

    private void updateTabStyles() {
        for (Button button : tabButtons) {
            boolean selected = button.getText().toString().equals(selectedTab);
            button.setBackground(selected ? SaltUi.filled(saltTheme, dp(23))
                    : SaltUi.plain(saltTheme, dp(23)));
            button.setTextColor(selected ? ON_HIGHLIGHT : MUTED);
        }
    }

    private Button addControl(LinearLayout parent, String label, Runnable action) {
        Button button = button(label);
        button.setOnClickListener(view -> action.run());
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, dp(44), 1);
        params.setMargins(dp(2), dp(4), dp(2), 0);
        parent.addView(button, params);
        return button;
    }

    private void showSearch() {
        if (!ready()) {
            return;
        }
        selectedTab = "搜索";
        updateTabStyles();
        LinearLayout content = vertical();
        LinearLayout searchRow = horizontal();
        styleCard(searchRow, true);
        searchRow.setGravity(Gravity.CENTER_VERTICAL);
        EditText keyword = new EditText(activity);
        keyword.setHint("歌曲、歌手或专辑");
        keyword.setSingleLine(true);
        keyword.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        keyword.setTextSize(16);
        searchRow.addView(keyword, new LinearLayout.LayoutParams(0, dp(54), 1));
        Button search = button("搜索");
        primary(search);
        searchRow.addView(search, new LinearLayout.LayoutParams(dp(86), dp(48)));
        content.addView(searchRow);

        ListView list = songList();
        content.addView(list, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        Runnable run = () -> search(keyword.getText().toString());
        search.setOnClickListener(view -> run.run());
        keyword.setOnEditorActionListener((view, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                run.run();
                return true;
            }
            return false;
        });
        setPage(content);
        status.setText(songs.isEmpty() ? "输入关键词开始搜索" : "已保留上次搜索结果");
    }

    private void search(String keyword) {
        String query = keyword == null ? "" : keyword.trim();
        if (query.isEmpty()) {
            status.setText("请输入搜索关键词");
            return;
        }
        load("正在搜索…", () -> api.search(query, 50), result -> {
            songs.clear();
            songs.addAll(result);
            songAdapter.notifyDataSetChanged();
            status.setText(result.isEmpty() ? "没有找到歌曲" : "找到 " + result.size() + " 首歌曲，点击播放");
        });
    }

    private ListView songList() {
        ListView list = new ListView(activity);
        styleCard(list, false);
        list.setAdapter(songAdapter);
        list.setDivider(new ColorDrawable(STROKE));
        list.setDividerHeight(1);
        list.setOnItemClickListener((parent, view, position, id) -> {
            if (position >= 0 && position < songs.size()) {
                player.play(songs, position);
            }
        });
        return list;
    }

    private void showDailySongs() {
        if (!ready()) {
            return;
        }
        selectedTab = "推荐";
        updateTabStyles();
        LinearLayout content = vertical();
        LinearLayout header = horizontal();
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = text("每日推荐歌曲", 18, TEXT);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        header.addView(title, new LinearLayout.LayoutParams(0, dp(54), 1));
        Button fm = button("私人 FM");
        fm.setOnClickListener(view -> showPersonalFm());
        header.addView(fm, new LinearLayout.LayoutParams(dp(108), dp(46)));
        Button more = button("推荐歌单");
        more.setOnClickListener(view -> showRecommendedPlaylists());
        header.addView(more, new LinearLayout.LayoutParams(dp(116), dp(46)));
        content.addView(header);
        content.addView(songList(), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        setPage(content);
        if (!api.isLoggedIn()) {
            status.setText("每日推荐需要先在“账号”页登录");
            return;
        }
        load("正在获取每日推荐…", () -> api.dailySongs(), result -> {
            songs.clear();
            songs.addAll(result);
            songAdapter.notifyDataSetChanged();
            status.setText(result.isEmpty() ? "今日暂无推荐歌曲" : "每日推荐 " + result.size() + " 首");
        });
    }

    private void showPersonalFm() {
        if (!ready()) {
            return;
        }
        selectedTab = "推荐";
        updateTabStyles();
        LinearLayout content = vertical();
        LinearLayout header = horizontal();
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = text("私人 FM / 漫游", 18, TEXT);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        header.addView(title, new LinearLayout.LayoutParams(0, dp(54), 1));
        Button play = button("播放");
        primary(play);
        play.setOnClickListener(view -> player.playFm(songs));
        header.addView(play, new LinearLayout.LayoutParams(dp(86), dp(46)));
        Button daily = button("每日推荐");
        daily.setOnClickListener(view -> showDailySongs());
        header.addView(daily, new LinearLayout.LayoutParams(dp(116), dp(46)));
        content.addView(header);
        content.addView(songList(), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        setPage(content);
        if (!api.isLoggedIn()) {
            status.setText("私人 FM 需要先在“账号”页登录");
            return;
        }
        load("正在获取私人 FM…", () -> api.personalFm(), result -> {
            songs.clear();
            songs.addAll(result);
            songAdapter.notifyDataSetChanged();
            status.setText(result.isEmpty() ? "暂无可播放的 FM 曲目"
                    : "本批 " + result.size() + " 首，点击播放进入漫游模式");
        });
    }

    private void showRecommendedPlaylists() {
        if (!ready()) {
            return;
        }
        selectedTab = "推荐";
        updateTabStyles();
        LinearLayout content = vertical();
        LinearLayout header = horizontal();
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = text("推荐歌单", 18, TEXT);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        header.addView(title, new LinearLayout.LayoutParams(0, dp(54), 1));
        Button daily = button("每日歌曲");
        daily.setOnClickListener(view -> showDailySongs());
        header.addView(daily, new LinearLayout.LayoutParams(dp(116), dp(46)));
        content.addView(header);
        ListView list = new ListView(activity);
        styleCard(list, false);
        list.setAdapter(playlistAdapter);
        list.setOnItemClickListener((parent, view, position, id) ->
                openPlaylist(playlists.get(position), this::showRecommendedPlaylists));
        content.addView(list, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        setPage(content);
        if (!api.isLoggedIn()) {
            status.setText("推荐歌单需要先在“账号”页登录");
            return;
        }
        load("正在获取推荐歌单…", () -> api.recommendedPlaylists(), result -> {
            playlists.clear();
            playlists.addAll(result);
            playlistAdapter.notifyDataSetChanged();
            status.setText(result.isEmpty() ? "暂无推荐歌单" : "推荐 " + result.size() + " 个歌单");
        });
    }

    private void showPlaylists() {
        if (!ready()) {
            return;
        }
        selectedTab = "我的歌单";
        updateTabStyles();
        LinearLayout content = vertical();
        TextView heading = text("我的网易云歌单", 18, TEXT);
        heading.setTypeface(Typeface.DEFAULT_BOLD);
        content.addView(heading);
        ListView list = new ListView(activity);
        styleCard(list, false);
        list.setAdapter(playlistAdapter);
        list.setOnItemClickListener((parent, view, position, id) -> {
            PlaylistBrief playlist = playlists.get(position);
            openPlaylist(playlist);
        });
        content.addView(list, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        setPage(content);
        loadPlaylists();
    }

    private void loadPlaylists() {
        if (!api.isLoggedIn()) {
            status.setText("请先在“账号”页登录网易云音乐");
            return;
        }
        load("正在读取歌单…", () -> api.userPlaylists(), result -> {
            playlists.clear();
            playlists.addAll(result);
            playlistAdapter.notifyDataSetChanged();
            status.setText(result.isEmpty() ? "没有可用歌单" : "共 " + result.size() + " 个歌单");
        });
    }

    private void openPlaylist(PlaylistBrief playlist) {
        openPlaylist(playlist, this::showPlaylists);
    }

    private void openPlaylist(PlaylistBrief playlist, Runnable backAction) {
        load("正在读取“" + playlist.getName() + "”…", () -> api.playlist(playlist.getId()), result -> {
            songs.clear();
            songs.addAll(result);
            songAdapter.notifyDataSetChanged();
            showPlaylistSongs(playlist.getName(), backAction);
        });
    }

    private void showPlaylistSongs(String name, Runnable backAction) {
        LinearLayout content = vertical();
        LinearLayout header = horizontal();
        header.setGravity(Gravity.CENTER_VERTICAL);
        Button back = button("返回");
        back.setOnClickListener(view -> backAction.run());
        header.addView(back, new LinearLayout.LayoutParams(dp(76), dp(46)));
        TextView title = text(name, 17, TEXT);
        title.setSingleLine(true);
        header.addView(title, new LinearLayout.LayoutParams(0, dp(54), 1));
        Button playAll = button("播放全部");
        primary(playAll);
        playAll.setOnClickListener(view -> player.play(songs, 0));
        header.addView(playAll, new LinearLayout.LayoutParams(dp(106), dp(46)));
        content.addView(header);
        content.addView(songList(), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        setPage(content);
        status.setText("歌单已加载 " + songs.size() + " 首（最多 1000 首）");
    }

    private void showAccount() {
        if (!ready()) {
            return;
        }
        selectedTab = "账号";
        updateTabStyles();
        ScrollView scroll = new ScrollView(activity);
        LinearLayout content = vertical();
        styleCard(content, true);
        accountSummary = text(api.isLoggedIn() ? "正在检查登录状态…" : "未登录（搜索仍可匿名使用）", 16, TEXT);
        content.addView(accountSummary);

        LinearLayout accountButtons = horizontal();
        Button refresh = button("刷新账号");
        refresh.setOnClickListener(view -> refreshAccount());
        accountButtons.addView(refresh, new LinearLayout.LayoutParams(0, dp(48), 1));
        Button logout = button("退出登录");
        logout.setOnClickListener(view -> {
            api.logout();
            player.stop();
            playlists.clear();
            accountSummary.setText("已退出登录");
            status.setText("登录信息已清除");
        });
        accountButtons.addView(logout, new LinearLayout.LayoutParams(0, dp(48), 1));
        content.addView(accountButtons);

        TextView passwordTitle = text("账号密码登录", 18, TEXT);
        passwordTitle.setTypeface(Typeface.DEFAULT_BOLD);
        passwordTitle.setPadding(0, dp(18), 0, dp(4));
        content.addView(passwordTitle);
        EditText accountInput = new EditText(activity);
        accountInput.setHint("中国大陆手机号或网易邮箱");
        accountInput.setSingleLine(true);
        accountInput.setInputType(InputType.TYPE_CLASS_TEXT);
        content.addView(accountInput);
        EditText passwordInput = new EditText(activity);
        passwordInput.setHint("密码");
        passwordInput.setSingleLine(true);
        passwordInput.setSaveEnabled(false);
        passwordInput.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        passwordInput.setImeOptions(EditorInfo.IME_ACTION_DONE);
        content.addView(passwordInput);
        Button passwordLogin = button("使用账号密码登录");
        primary(passwordLogin);
        Runnable passwordLoginAction = () -> loginWithPassword(
                accountInput, passwordInput, passwordLogin);
        passwordLogin.setOnClickListener(view -> passwordLoginAction.run());
        passwordInput.setOnEditorActionListener((view, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                passwordLoginAction.run();
                return true;
            }
            return false;
        });
        content.addView(passwordLogin, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(48)));
        TextView passwordPrivacy = text("密码仅在本次登录中计算 MD5，不保存明文；手机号使用国家码 +86。登录成功后仅保存加密会话 Cookie。", 12, MUTED);
        passwordPrivacy.setPadding(0, dp(6), 0, dp(8));
        content.addView(passwordPrivacy);

        TextView qrTitle = text("扫码登录", 18, TEXT);
        qrTitle.setTypeface(Typeface.DEFAULT_BOLD);
        qrTitle.setPadding(0, dp(18), 0, dp(4));
        content.addView(qrTitle);
        Button createQr = button("生成登录二维码");
        primary(createQr);
        createQr.setOnClickListener(view -> createQr());
        content.addView(createQr, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(48)));
        qrImage = new ImageView(activity);
        qrImage.setBackgroundColor(Color.WHITE);
        qrImage.setScaleType(ImageView.ScaleType.FIT_CENTER);
        qrImage.setVisibility(View.GONE);
        LinearLayout.LayoutParams qrParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(300));
        qrParams.setMargins(0, dp(8), 0, dp(8));
        content.addView(qrImage, qrParams);
        qrStatus = text("使用网易云音乐 App 扫码，二维码有效期较短", 13, MUTED);
        content.addView(qrStatus);

        TextView cookieTitle = text("Cookie 登录（扫码不可用时）", 18, TEXT);
        cookieTitle.setTypeface(Typeface.DEFAULT_BOLD);
        cookieTitle.setPadding(0, dp(18), 0, dp(4));
        content.addView(cookieTitle);
        EditText cookie = new EditText(activity);
        cookie.setHint("完整 Cookie 或 MUSIC_U 值");
        cookie.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        cookie.setSaveEnabled(false);
        cookie.setSingleLine(false);
        cookie.setMinLines(2);
        cookie.setMaxLines(4);
        content.addView(cookie);
        Button login = button("使用 Cookie 登录");
        primary(login);
        login.setOnClickListener(view -> loginWithCookie(cookie.getText().toString()));
        content.addView(login, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(48)));
        TextView privacy = text("Cookie 仅用于你的网易云请求，使用 Android Keystore 加密后保存在椒盐音乐的私有目录；退出登录会将其清除。", 12, MUTED);
        privacy.setPadding(0, dp(8), 0, dp(12));
        content.addView(privacy);
        scroll.addView(content);
        setPage(scroll);
        refreshAccount();
    }

    private void refreshAccount() {
        if (!api.isLoggedIn()) {
            if (accountSummary != null) {
                accountSummary.setText("未登录（搜索仍可匿名使用）");
            }
            return;
        }
        load("正在验证账号…", () -> api.account(), account -> updateAccount(account));
    }

    private void updateAccount(Account account) {
        if (accountSummary != null) {
            accountSummary.setText("已登录：" + account.getNickname()
                    + (account.isVip() ? " · 会员" : ""));
        }
        status.setText("账号验证成功");
    }

    private void loginWithCookie(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            status.setText("请先粘贴 Cookie");
            return;
        }
        load("正在验证 Cookie…", () -> {
            api.loginWithCookie(raw);
            return api.account();
        }, account -> {
            updateAccount(account);
            playlists.clear();
        });
    }

    private void loginWithPassword(EditText accountInput, EditText passwordInput, Button loginButton) {
        if (!loginButton.isEnabled()) {
            status.setText("正在登录，请勿重复提交");
            return;
        }
        String identifier = accountInput.getText().toString().trim();
        String password = passwordInput.getText().toString();
        passwordInput.setText("");
        if (identifier.isEmpty() || password.isEmpty()) {
            status.setText("请输入账号和密码");
            return;
        }
        if (api.isLoggedIn()) {
            status.setText("当前已有登录状态，请先退出登录再切换账号");
            return;
        }
        stopQrPolling();
        loginButton.setEnabled(false);
        load("正在使用账号密码登录…", () -> {
            api.loginWithPassword(identifier, password);
            return api.account();
        }, account -> {
            loginButton.setEnabled(true);
            updateAccount(account);
            playlists.clear();
        }, () -> loginButton.setEnabled(true));
    }

    private void createQr() {
        stopQrPolling();
        load("正在生成二维码…", () -> api.qrCreate(), key -> {
            qrKey = key;
            Bitmap bitmap = createQrBitmap("https://music.163.com/login?codekey=" + key);
            if (qrImage != null) {
                qrImage.setImageBitmap(bitmap);
                qrImage.setVisibility(View.VISIBLE);
            }
            if (qrStatus != null) {
                qrStatus.setText("请扫码，等待确认…");
            }
            qrPolling = true;
            main.postDelayed(qrPollRunnable, 1000);
        });
    }

    private void pollQr() {
        if (!qrPolling || qrKey == null || !ready()) {
            return;
        }
        String key = qrKey;
        io.execute(() -> {
            try {
                NeteaseApi.QrPoll result = api.qrPoll(key);
                main.post(() -> {
                    if (!qrPolling || !key.equals(qrKey)) {
                        return;
                    }
                    int code = result.getCode();
                    if (qrStatus != null) {
                        qrStatus.setText(qrText(code, result.getMessage()));
                    }
                    if (code == 803) {
                        stopQrPolling();
                        if (qrImage != null) {
                            qrImage.setVisibility(View.GONE);
                        }
                        refreshAccount();
                    } else if (code == 800) {
                        stopQrPolling();
                    } else {
                        main.postDelayed(qrPollRunnable, 2000);
                    }
                });
            } catch (Exception error) {
                main.post(() -> {
                    if (qrStatus != null) {
                        qrStatus.setText("轮询失败：" + safeMessage(error));
                    }
                    if (qrPolling) {
                        main.postDelayed(qrPollRunnable, 4000);
                    }
                });
            }
        });
    }

    private void stopQrPolling() {
        qrPolling = false;
        qrKey = null;
        main.removeCallbacks(qrPollRunnable);
    }

    private <T> void load(String loading, Task<T> task, Success<T> success) {
        load(loading, task, success, null);
    }

    private <T> void load(String loading, Task<T> task, Success<T> success, Runnable failure) {
        if (!ready()) {
            return;
        }
        long generation = ++loadGeneration;
        status.setText(loading);
        io.execute(() -> {
            try {
                T result = task.run();
                main.post(() -> {
                    if (generation == loadGeneration && ready()) {
                        success.run(result);
                    }
                });
            } catch (Exception error) {
                main.post(() -> {
                    if (generation == loadGeneration && ready()) {
                        if (failure != null) {
                            failure.run();
                        }
                        status.setText("操作失败：" + safeMessage(error));
                    }
                });
            }
        });
    }

    private boolean ready() {
        return activity != null && dialog != null && dialog.isShowing()
                && status != null && page != null;
    }

    private void setPage(View view) {
        loadGeneration++;
        page.removeAllViews();
        page.addView(view, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private Bitmap createQrBitmap(String value) {
        try {
            Map<EncodeHintType, Object> hints = new EnumMap<>(EncodeHintType.class);
            hints.put(EncodeHintType.MARGIN, 1);
            hints.put(EncodeHintType.CHARACTER_SET, "UTF-8");
            BitMatrix matrix = new QRCodeWriter().encode(value, BarcodeFormat.QR_CODE, 512, 512, hints);
            int width = matrix.getWidth();
            int height = matrix.getHeight();
            int[] pixels = new int[width * height];
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    pixels[y * width + x] = matrix.get(x, y) ? Color.BLACK : Color.WHITE;
                }
            }
            return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888);
        } catch (Exception error) {
            throw new IllegalStateException("二维码生成失败", error);
        }
    }

    private LinearLayout vertical() {
        LinearLayout layout = new LinearLayout(activity);
        layout.setOrientation(LinearLayout.VERTICAL);
        int padding = dp(8);
        layout.setPadding(padding, padding, padding, padding);
        return layout;
    }

    private LinearLayout horizontal() {
        LinearLayout layout = new LinearLayout(activity);
        layout.setOrientation(LinearLayout.HORIZONTAL);
        return layout;
    }

    private TextView text(String value, int size, int color) {
        TextView view = new TextView(activity);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setGravity(Gravity.CENTER_VERTICAL);
        view.setPadding(dp(4), dp(4), dp(4), dp(4));
        return view;
    }

    private Button button(String label) {
        Button button = new Button(activity);
        button.setText(label);
        button.setTextSize(14);
        button.setAllCaps(false);
        button.setTextColor(TEXT);
        button.setMinWidth(0);
        button.setMinHeight(dp(48));
        button.setPadding(dp(16), 0, dp(16), 0);
        button.setBackground(SaltUi.subtle(saltTheme, dp(24)));
        return button;
    }

    private void primary(Button button) {
        button.setBackground(SaltUi.filled(saltTheme, dp(24)));
        button.setTextColor(ON_HIGHLIGHT);
    }

    private void styleCard(View view, boolean contentPadding) {
        view.setBackground(SaltUi.card(saltTheme, dp(16)));
        view.setClipToOutline(true);
        if (contentPadding) {
            view.setPadding(dp(16), dp(12), dp(16), dp(12));
        } else {
            view.setPadding(dp(4), dp(4), dp(4), dp(4));
        }
    }

    private static int clamp(int value, int minimum, int maximum) {
        return Math.max(minimum, Math.min(value, maximum));
    }

    private int dp(int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }

    private static String duration(long milliseconds) {
        if (milliseconds <= 0) {
            return "";
        }
        long seconds = milliseconds / 1000;
        return String.format(Locale.ROOT, " · %d:%02d", seconds / 60, seconds % 60);
    }

    private static String safeMessage(Exception error) {
        String message = error.getMessage();
        if (message == null || message.trim().isEmpty()) {
            return error.getClass().getSimpleName();
        }
        String clean = message.replaceAll("(?i)(MUSIC_U|__csrf)=[^;\\s]+", "$1=***");
        return clean.length() > 240 ? clean.substring(0, 240) + "…" : clean;
    }

    private static String qrText(int code, String serverMessage) {
        switch (code) {
            case 800:
                return "二维码已过期，请重新生成";
            case 801:
                return "等待扫码…";
            case 802:
                return "已扫码，请在网易云音乐 App 中确认登录";
            case 803:
                return "登录成功";
            default:
                return "登录状态 " + code + (serverMessage == null || serverMessage.isEmpty()
                        ? "，请稍后重试" : "：" + serverMessage);
        }
    }

    private interface Task<T> {
        T run() throws Exception;
    }

    private interface Success<T> {
        void run(T value);
    }

    private final class SongAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return songs.size();
        }

        @Override
        public Song getItem(int position) {
            return songs.get(position);
        }

        @Override
        public long getItemId(int position) {
            return getItem(position).getId();
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            LinearLayout row;
            if (convertView instanceof LinearLayout
                    && ((LinearLayout) convertView).getChildCount() == 3) {
                row = (LinearLayout) convertView;
            } else {
                row = vertical();
                row.setMinimumHeight(dp(56));
                row.setPadding(dp(16), dp(12), dp(16), dp(12));
                row.setBackground(SaltUi.plain(saltTheme, dp(12)));
                row.addView(text("", 16, TEXT));
                row.addView(text("", 12, MUTED));
                row.addView(text("", 11, RED));
            }
            Song song = getItem(position);
            TextView title = (TextView) row.getChildAt(0);
            TextView detail = (TextView) row.getChildAt(1);
            title.setText((position + 1) + ". " + song.getName() + (song.getFee() == 1 ? "  [VIP]" : ""));
            title.setSingleLine(true);
            title.setEllipsize(android.text.TextUtils.TruncateAt.END);
            detail.setText(song.getArtists() + " · " + song.getAlbum() + duration(song.getDurationMs())
                    + (song.isPlayable() ? "" : " · 当前不可播放"));
            detail.setSingleLine(true);
            detail.setEllipsize(android.text.TextUtils.TruncateAt.END);
            TextView reason = (TextView) row.getChildAt(2);
            reason.setText(song.getRecommendReason());
            reason.setSingleLine(true);
            reason.setEllipsize(android.text.TextUtils.TruncateAt.END);
            reason.setVisibility(song.getRecommendReason().isEmpty() ? View.GONE : View.VISIBLE);
            return row;
        }
    }

    private final class PlaylistAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return playlists.size();
        }

        @Override
        public PlaylistBrief getItem(int position) {
            return playlists.get(position);
        }

        @Override
        public long getItemId(int position) {
            return getItem(position).getId();
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            LinearLayout row;
            if (convertView instanceof LinearLayout
                    && ((LinearLayout) convertView).getChildCount() == 2) {
                row = (LinearLayout) convertView;
            } else {
                row = vertical();
                row.setMinimumHeight(dp(56));
                row.setPadding(dp(16), dp(12), dp(16), dp(12));
                row.setBackground(SaltUi.plain(saltTheme, dp(12)));
                row.addView(text("", 16, TEXT));
                row.addView(text("", 12, MUTED));
            }
            PlaylistBrief playlist = getItem(position);
            ((TextView) row.getChildAt(0)).setText(playlist.getName());
            ((TextView) row.getChildAt(1)).setText(playlist.getTrackCount() + " 首 · "
                    + playlist.getCreator());
            return row;
        }
    }
}
