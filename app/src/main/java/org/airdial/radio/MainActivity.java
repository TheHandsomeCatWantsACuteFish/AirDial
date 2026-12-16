package org.airdial.radio;

import static android.view.ViewGroup.LayoutParams.*;

import static org.airdial.radio.Art.*;
import static org.airdial.radio.Art.Glyph.*;

import android.app.*;
import android.content.*;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.*;
import android.text.*;
import android.view.*;
import android.view.inputmethod.*;
import android.widget.*;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;

@androidx.media3.common.util.UnstableApi
public final class MainActivity extends Activity {
    private static final int OPEN_LIST = 7;
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final ExecutorService network = Executors.newSingleThreadExecutor();
    private CatalogUpdates updates;
    private boolean checking;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final List<Station> rows = new ArrayList<>();
    private final String[] tabs = {"发现", "收藏", "最近", "自建"};
    private final Icon[] tabIcons = new Icon[4];
    private final TextView[] tabTitles = new TextView[4];
    private final String[] genres = {"全部", "音乐", "新闻", "交通", "谈话", "爵士", "古典", "体育", "综合"};
    private final List<TextView> chips = new ArrayList<>();
    private final StationAdapter adapter = new StationAdapter();
    private Catalog catalog;
    private Library library;
    private RadioService service;
    private Station selected, fallback;
    private boolean ready, bound, pendingPlay, searching, hasMore, loading, compact, closed;
    private int tab, generation;
    private String region = "", province = "", genre = "", query = "";
    private LinearLayout root, toolbar, searchBar, heroContent, compactBar, nav;
    private FrameLayout hero;
    private HorizontalScrollView filters;
    private ListView list;
    private EditText search;
    private TextView title,
            subtitle,
            status,
            heading,
            count,
            actionText,
            empty,
            regionTitle,
            compactTitle,
            timerLabel;
    private Icon toggle, heart, compactToggle, actionIcon, timerIcon;
    private View action, dot;
    private final Runnable delayedRefresh = this::refresh;

    private final ServiceConnection connection =
            new ServiceConnection() {
                @Override
                public void onServiceConnected(ComponentName component, IBinder binder) {
                    if (!(binder instanceof RadioService.LocalBinder local) || closed) return;
                    service = local.get();
                    if (service.station != null && !pendingPlay) selected = service.station;
                    service.observer = MainActivity.this::updatePlayer;
                    if (pendingPlay) play(selected, 0);
                    updatePlayer();
                }

                @Override
                public void onServiceDisconnected(ComponentName component) {
                    service = null;
                    updatePlayer();
                }
            };

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        library = new Library(this);
        updates = new CatalogUpdates(getApplicationContext());
        catalog = new Catalog(this);
        if (!library.recent.isEmpty()) selected = library.recent.get(0);
        if (state != null) {
            tab = state.getInt("tab");
            region = state.getString("region", "");
            province = state.getString("province", "");
            genre = state.getString("genre", "");
            query = state.getString("query", "");
        }
        buildUi();
        if (!query.isEmpty()) {
            showSearch(true);
            search.setText(query);
        }
        if (Build.VERSION.SDK_INT >= 33) {
            getOnBackInvokedDispatcher()
                    .registerOnBackInvokedCallback(
                            android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, this::goBack);
        }
        refresh();
        openCatalog();
    }

    private void openCatalog() {
        openCatalog(false);
    }

    private void openCatalog(boolean updating) {
        Catalog fresh = new Catalog(getApplicationContext());
        List<Station> saved = new ArrayList<>(library.stars);
        saved.addAll(library.recent);
        if (selected != null) saved.add(selected);
        io.execute(
                () -> {
                    try {
                        fresh.open(getApplicationContext());
                        Station first = fresh.page("", "", "", "", 0).get(0);
                        Map<String, Station> replacements = fresh.replacements(saved);
                        main.post(
                                () -> {
                                    if (closed) {
                                        fresh.close();
                                        return;
                                    }
                                    Catalog old = catalog;
                                    catalog = fresh;
                                    io.execute(old::close);
                                    if (!region.isEmpty() && !fresh.regions.containsKey(region)) region = "";
                                    if (!province.isEmpty() && !fresh.provinces.containsKey(province)) province = "";
                                    ready = true;
                                    fallback = first;
                                    library.refreshCatalog(replacements);
                                    if (selected != null && !selected.code.isEmpty()) {
                                        selected = replacements.getOrDefault(selected.catalogKey(), selected);
                                    }
                                    if (selected == null) selected = first;
                                    refresh();
                                    if (updating) {
                                        checking = false;
                                        toast("电台列表已更新，共 " + fresh.count + " 个电台");
                                    } else checkCatalog(false);
                                });
                    } catch (Exception e) {
                        fresh.close();
                        main.post(
                                () -> {
                                    if (closed) return;
                                    if (updating) {
                                        checking = false;
                                        toast("新列表暂时无法打开，已保留当前列表");
                                        return;
                                    }
                                    empty.setText("电台目录加载失败，请检查剩余空间后点此重试");
                                    empty.setOnClickListener(
                                            v -> {
                                                empty.setOnClickListener(null);
                                                empty.setText("正在准备电台…");
                                                openCatalog();
                                            });
                                });
                    }
                });
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putInt("tab", tab);
        out.putString("region", region);
        out.putString("province", province);
        out.putString("genre", genre);
        out.putString("query", query);
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (ready) checkCatalog(false);
        bound =
                bindService(
                        new Intent(this, RadioService.class).setAction(RadioService.LOCAL),
                        connection,
                        BIND_AUTO_CREATE);
        main.post(timerTick);
    }

    @Override
    protected void onStop() {
        main.removeCallbacks(timerTick);
        if (service != null) service.observer = null;
        if (bound) unbindService(connection);
        bound = false;
        service = null;
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        closed = true;
        network.shutdownNow();
        main.removeCallbacksAndMessages(null);
        io.execute(catalog::close);
        io.shutdown();
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        goBack();
    }

    private void goBack() {
        if (searching) showSearch(false);
        else if (tab != 0) switchTab(0);
        else if (!genre.isEmpty() || !region.isEmpty()) {
            genre = region = province = "";
            refresh();
        } else finish();
    }

    // Layout helpers keep icon drawing, screen density and accessible labels consistent.
    private int dp(float n) {
        return Math.round(n * getResources().getDisplayMetrics().density);
    }

    private LinearLayout line(boolean vertical) {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(vertical ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        l.setGravity(vertical ? Gravity.START : Gravity.CENTER_VERTICAL);
        return l;
    }

    private LinearLayout.LayoutParams lp(int w, int h, float weight) {
        return new LinearLayout.LayoutParams(w > 0 ? dp(w) : w, h > 0 ? dp(h) : h, weight);
    }

    private void add(LinearLayout l, View v, int w, int h) {
        l.addView(v, lp(w, h, 0));
    }

    private void flex(LinearLayout l, View v) {
        l.addView(v, lp(0, MATCH_PARENT, 1));
    }

    private void space(LinearLayout l, int width) {
        add(l, new Space(this), width, 1);
    }

    private TextView label(String s, float size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextColor(color);
        t.setTextSize(size);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setIncludeFontPadding(false);
        t.setGravity(Gravity.CENTER_VERTICAL);
        if (bold) t.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return t;
    }

    private GradientDrawable shape(int color, int radius) {
        GradientDrawable gd = new GradientDrawable();
        gd.setCornerRadius(dp(radius));
        gd.setColor(color);
        return gd;
    }

    private void touch(View v, String description, Runnable click) {
        v.setClickable(true);
        v.setFocusable(true);
        if (description != null) v.setContentDescription(description);
        v.setForeground(
                new RippleDrawable(
                        ColorStateList.valueOf(0x24296668), null, shape(Color.WHITE, 22)));
        v.setOnClickListener(x -> click.run());
    }

    private Icon button(Glyph glyph, int tint, int size, String description, Runnable click) {
        Icon icon = new Icon(this, glyph, tint, size);
        touch(icon, description, click);
        return icon;
    }

    private void buildUi() {
        root = line(true);
        root.setBackgroundColor(PAPER);
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            root.setOnApplyWindowInsetsListener(
                    (v, insets) -> {
                        Insets bars =
                                insets.getInsets(
                                        WindowInsets.Type.systemBars()
                                                | WindowInsets.Type.displayCutout()
                                                | WindowInsets.Type.ime());
                        int side = Math.max(0, (v.getWidth() - dp(720)) / 2);
                        v.setPadding(
                                Math.max(bars.left, side),
                                bars.top,
                                Math.max(bars.right, side),
                                bars.bottom);
                        return insets;
                    });
        }
        compact = getResources().getConfiguration().screenHeightDp < 585;
        setContentView(root);
        buildHeader();
        buildPlayer();
        buildFilters();
        LinearLayout head = line(false);
        head.setPadding(dp(21), 0, dp(14), 0);
        heading = label("发现电台", 19, INK, true);
        add(head, heading, WRAP_CONTENT, MATCH_PARENT);
        space(head, 9);
        count = label("", 12, MUTED, false);
        flex(head, count);
        LinearLayout right = line(false);
        actionIcon = new Icon(this, SHUFFLE, ACCENT, 16);
        add(right, actionIcon, 21, MATCH_PARENT);
        space(right, 3);
        actionText = label("随机听", 13, ACCENT, true);
        add(right, actionText, WRAP_CONTENT, MATCH_PARENT);
        right.setPadding(dp(5), 0, dp(6), 0);
        action = right;
        touch(right, null, this::sectionAction);
        add(head, right, WRAP_CONTENT, 43);
        add(root, head, MATCH_PARENT, 43);

        FrameLayout body = new FrameLayout(this);
        list = new ListView(this);
        list.setDivider(null);
        list.setSelector(new ColorDrawable(0x0c0b3737));
        list.setVerticalScrollBarEnabled(false);
        list.setAdapter(adapter);
        list.setOnItemClickListener((parent, view, pos, id) -> play(((Row) view).station, 0));
        list.setOnItemLongClickListener(
                (parent, view, pos, id) -> {
                    details(((Row) view).station);
                    return true;
                });
        list.setOnScrollListener(
                new AbsListView.OnScrollListener() {
                    public void onScrollStateChanged(AbsListView view, int state) {
                        if (state == SCROLL_STATE_TOUCH_SCROLL && searching) keyboard(false);
                    }

                    public void onScroll(AbsListView v, int first, int visible, int total) {
                        if (tab == 0
                                && hasMore
                                && !loading
                                && total > 0
                                && first + visible + 10 >= total)
                            main.post(
                                    () -> {
                                        if (tab == 0 && hasMore && !loading) loadPage(false);
                                    });
                    }
                });
        empty = label("", 15, MUTED, false);
        empty.setSingleLine(false);
        empty.setGravity(Gravity.CENTER);
        empty.setLineSpacing(dp(5), 1f);
        empty.setPadding(dp(24), 0, dp(24), 0);
        body.addView(list);
        body.addView(empty);
        list.setEmptyView(empty);
        root.addView(body, lp(MATCH_PARENT, 0, 1));
        View rule = new View(this);
        rule.setBackgroundColor(0xffe4e7df);
        root.addView(rule, new LinearLayout.LayoutParams(MATCH_PARENT, 1));
        nav = line(false);
        Glyph[] icons = {GLOBE, LIKE, HISTORY, RADIO};
        for (int i = 0; i < 4; i++) {
            LinearLayout slot = line(true);
            slot.setGravity(Gravity.CENTER);
            tabIcons[i] = new Icon(this, icons[i], MUTED, 22);
            add(slot, tabIcons[i], 38, 29);
            tabTitles[i] = label(tabs[i], 11.5f, MUTED, true);
            add(slot, tabTitles[i], WRAP_CONTENT, 19);
            int index = i;
            touch(slot, tabs[i], () -> switchTab(index));
            flex(nav, slot);
        }
        add(root, nav, MATCH_PARENT, compact ? 56 : 66);
    }

    private void buildHeader() {
        toolbar = line(false);
        toolbar.setPadding(dp(19), 0, dp(8), 0);
        Icon brand = button(BRAND, INK, 28, "关于波间", this::about);
        add(toolbar, brand, 32, MATCH_PARENT);
        space(toolbar, 8);
        TextView logo = label("波间", 23, INK, true);
        touch(logo, "关于波间", this::about);
        add(toolbar, logo, WRAP_CONTENT, MATCH_PARENT);
        space(toolbar, 9);
        TextView english = label("AIR DIAL", 10, 0xff4f706d, true);
        english.setLetterSpacing(.15f);
        flex(toolbar, english);
        add(toolbar, button(SEARCH, INK, 23, "搜索电台", () -> showSearch(true)), 46, 46);
        FrameLayout timerContainer = new FrameLayout(this);
        timerIcon = new Icon(this, TIMER, INK, 23);
        timerContainer.addView(timerIcon);
        timerLabel = label("", 10, ACCENT, true);
        timerLabel.setGravity(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        timerContainer.addView(timerLabel);
        touch(timerContainer, "睡眠定时", this::timerDialog);
        add(toolbar, timerContainer, 46, 54);
        add(toolbar, button(PLUS, INK, 24, "添加电台", this::addMenu), 46, 46);
        add(root, toolbar, MATCH_PARENT, compact ? 50 : 64);

        searchBar = line(false);
        searchBar.setPadding(dp(4), 0, dp(10), 0);
        add(searchBar, button(BACK, INK, 24, "退出搜索", () -> showSearch(false)), 45, 48);
        search = new EditText(this);
        search.setTextSize(16);
        search.setTextColor(INK);
        search.setHintTextColor(MUTED);
        search.setHint("搜索台名、地区、类型");
        search.setSingleLine(true);
        search.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        search.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        search.setPadding(dp(16), 0, dp(12), 0);
        search.setBackground(shape(0xffebeee8, 22));
        search.setOnEditorActionListener(
                (v, a, e) -> {
                    keyboard(false);
                    return true;
                });
        search.addTextChangedListener(
                new TextWatcher() {
                    public void beforeTextChanged(
                            CharSequence s, int start, int count, int after) {}

                    public void onTextChanged(CharSequence s, int start, int before, int count) {}

                    public void afterTextChanged(Editable s) {
                        query = s.toString().trim().toLowerCase(Locale.ROOT);
                        main.removeCallbacks(delayedRefresh);
                        main.postDelayed(delayedRefresh, 220);
                    }
                });
        searchBar.addView(search, lp(0, 43, 1));
        add(searchBar, button(CLOSE, MUTED, 20, "清空搜索", () -> search.setText("")), 44, 46);
        add(root, searchBar, MATCH_PARENT, 60);
        searchBar.setVisibility(View.GONE);
    }

    private void buildPlayer() {
        hero = new FrameLayout(this);
        hero.addView(new Landscape(this));
        heroContent = line(true);
        heroContent.setPadding(dp(19), dp(14), dp(12), dp(13));
        LinearLayout top = line(false);
        dot = new View(this);
        dot.setBackground(shape(ORANGE, 5));
        add(top, dot, 7, 7);
        space(top, 7);
        status = label("待播放", 12, CREAM, true);
        flex(top, status);
        add(heroContent, top, MATCH_PARENT, 22);
        title = label("波间", 26, CREAM, true);
        title.setAutoSizeTextTypeUniformWithConfiguration(
                16, 26, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
        add(heroContent, title, MATCH_PARENT, 42);
        title.setPadding(0, 0, dp(76), 0);
        subtitle = label("", 13, 0xffd0e1d8, false);
        subtitle.setPadding(0, 0, dp(43), 0);
        add(heroContent, subtitle, MATCH_PARENT, 24);
        touch(title, "电台详情", () -> details(selected));
        heroContent.addView(new Space(this), lp(1, 0, 1));
        LinearLayout controls = line(false);
        add(controls, button(PREV, CREAM, 22, "上一台", () -> step(-1)), 39, 48);
        space(controls, 10);
        toggle = button(PLAY, INK, 26, "播放", this::togglePlay);
        toggle.setBackground(shape(ORANGE, 30));
        add(controls, toggle, 56, 56);
        space(controls, 10);
        add(controls, button(NEXT, CREAM, 22, "下一台", () -> step(1)), 39, 48);
        flex(controls, new Space(this));
        heart = button(LIKE, CREAM, 23, "收藏电台", () -> like(selected));
        add(controls, heart, 45, 48);
        add(controls, button(MORE, CREAM, 21, "电台详情和切换线路", () -> details(selected)), 42, 48);
        add(heroContent, controls, MATCH_PARENT, 58);
        hero.addView(heroContent);
        LinearLayout.LayoutParams card = lp(MATCH_PARENT, 185, 0);
        card.setMargins(dp(16), 0, dp(16), dp(6));
        root.addView(hero, card);

        compactBar = line(false);
        compactBar.setPadding(dp(12), 0, dp(5), 0);
        compactBar.setBackground(shape(INK, 16));
        compactTitle = label("", 15, CREAM, true);
        flex(compactBar, compactTitle);
        touch(compactTitle, null, () -> details(selected));
        compactToggle = button(PLAY, ORANGE, 21, "播放", this::togglePlay);
        add(compactBar, compactToggle, 48, 48);
        add(compactBar, button(NEXT, CREAM, 19, "下一台", () -> step(1)), 42, 48);
        LinearLayout.LayoutParams mini = lp(MATCH_PARENT, 52, 0);
        mini.setMargins(dp(15), 0, dp(15), dp(2));
        root.addView(compactBar, mini);
        hero.setVisibility(compact ? View.GONE : View.VISIBLE);
        compactBar.setVisibility(compact ? View.VISIBLE : View.GONE);
    }

    private void buildFilters() {
        filters = new HorizontalScrollView(this);
        filters.setHorizontalScrollBarEnabled(false);
        LinearLayout row = line(false);
        row.setPadding(dp(17), 0, dp(10), 0);
        LinearLayout picker = line(false);
        picker.setBackground(shape(0xffe8ebe4, 19));
        space(picker, 12);
        regionTitle = label("全球", 13, INK, true);
        regionTitle.setMaxWidth(dp(115));
        add(picker, regionTitle, WRAP_CONTENT, 35);
        space(picker, 4);
        add(picker, new Icon(this, DOWN, INK, 15), 16, 34);
        space(picker, 9);
        touch(picker, null, this::regions);
        add(row, picker, WRAP_CONTENT, 35);
        for (String s : genres) {
            space(row, 8);
            TextView chip = label(s, 13, INK, false);
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(dp(15), 0, dp(15), 0);
            touch(
                    chip,
                    null,
                    () -> {
                        genre = s.equals("全部") ? "" : s;
                        refresh();
                    });
            chips.add(chip);
            add(row, chip, WRAP_CONTENT, 35);
        }
        filters.addView(row, new FrameLayout.LayoutParams(WRAP_CONTENT, MATCH_PARENT));
        add(root, filters, MATCH_PARENT, 55);
    }

    private void keyboard(boolean show) {
        InputMethodManager im = getSystemService(InputMethodManager.class);
        if (show) {
            search.requestFocus();
            search.post(() -> im.showSoftInput(search, InputMethodManager.SHOW_IMPLICIT));
        } else im.hideSoftInputFromWindow(search.getWindowToken(), 0);
    }

    private void showSearch(boolean show) {
        searching = show;
        toolbar.setVisibility(show ? View.GONE : View.VISIBLE);
        searchBar.setVisibility(show ? View.VISIBLE : View.GONE);
        boolean small = compact || show;
        hero.setVisibility(small ? View.GONE : View.VISIBLE);
        compactBar.setVisibility(small ? View.VISIBLE : View.GONE);
        nav.setVisibility(show ? View.GONE : View.VISIBLE);
        if (!show) search.setText("");
        keyboard(show);
        refresh();
    }

    private void switchTab(int index) {
        tab = index;
        if (searching) showSearch(false);
        else refresh();
    }

    private void refresh() {
        main.removeCallbacks(delayedRefresh);
        generation++;
        hasMore = false;
        loading = false;
        rows.clear();
        for (int i = 0; i < tabs.length; i++) {
            int tint = tab == i ? ACCENT : MUTED;
            tabIcons[i].set(tabIcons[i].glyph, tint);
            tabTitles[i].setTextColor(tint);
            ((View) tabIcons[i].getParent()).setSelected(tab == i);
        }
        filters.setVisibility(tab == 0 ? View.VISIBLE : View.GONE);
        regionTitle.setText(
                !province.isEmpty() ? province : region.isEmpty() ? "全球" : Station.country(region));
        for (int i = 0; i < chips.size(); i++) {
            boolean on = i == 0 ? genre.isEmpty() : genre.equals(genres[i]);
            TextView t = chips.get(i);
            t.setSelected(on);
            t.setTextColor(on ? CREAM : INK);
            t.setBackground(shape(on ? INK : 0xffebece6, 20));
        }
        heading.setText(searching ? "搜索结果" : new String[] {"发现电台", "我的收藏", "最近收听", "自建电台"}[tab]);
        count.setText("");
        actionIcon.set(new Glyph[] {SHUFFLE, SHUFFLE, CLOSE, PLUS}[tab], ACCENT);
        actionText.setText(new String[] {"随机听", "随机听", "清空", "添加"}[tab]);
        action.setVisibility(searching && tab == 2 ? View.GONE : View.VISIBLE);
        empty.setText("正在准备电台…");
        if (tab == 0) {
            if (ready) {
                if (genre.isEmpty() && query.isEmpty()) {
                    Integer n =
                            !province.isEmpty()
                                    ? catalog.provinces.get(province)
                                    : !region.isEmpty()
                                            ? catalog.regions.get(region)
                                            : Integer.valueOf(catalog.count);
                    if (n != null) count.setText(String.format(Locale.US, "%,d", n));
                }
                loadPage(false);
            }
        } else {
            List<Station> source =
                    tab == 1 ? library.stars : tab == 2 ? library.recent : library.added;
            for (Station s : source) if (s.matches(query)) rows.add(s);
            count.setText(String.valueOf(rows.size()));
            empty.setText(
                    !query.isEmpty()
                            ? "没有找到相关电台"
                            : tab == 1
                                    ? "轻点电台旁的爱心，就能在这里找到它"
                                    : tab == 2 ? "听过的电台会出现在这里" : "点右上角的加号，添加直播地址或导入 M3U 列表");
        }
        updatePlayer();
        list.setSelection(0);
    }

    private void loadPage(boolean random) {
        loading = true;
        int token = generation, offset = rows.size();
        String cc = region, area = province, type = genre, term = query;
        io.execute(
                () -> {
                    try {
                        List<Station> result =
                                catalog.page(cc, area, type, term, random ? -1 : offset);
                        main.post(
                                () -> {
                                    if (closed || token != generation) return;
                                    loading = false;
                                    if (random) {
                                        if (!result.isEmpty()) play(result.get(0), 0);
                                        else toast("当前筛选没有可播放的电台");
                                        return;
                                    }
                                    hasMore = result.size() > Catalog.PAGE;
                                    rows.addAll(
                                            result.subList(
                                                    0, Math.min(result.size(), Catalog.PAGE)));
                                    empty.setText("没有匹配的电台，试试其他关键词或地区");
                                    adapter.notifyDataSetChanged();
                                });
                    } catch (Exception e) {
                        main.post(
                                () -> {
                                    if (closed || token != generation) return;
                                    loading = false;
                                    hasMore = false;
                                    empty.setText("无法读取目录，请重新选择分类");
                                    toast("目录加载失败");
                                });
                    }
                });
    }

    private void sectionAction() {
        if (tab == 3) addMenu();
        else if (tab == 2) {
            if (library.recent.isEmpty()) return;
            new AlertDialog.Builder(this)
                    .setTitle("清空收听记录？")
                    .setMessage("收藏与自建电台会保留。")
                    .setNegativeButton("取消", null)
                    .setPositiveButton(
                            "清空",
                            (d, w) -> {
                                library.clearRecent();
                                refresh();
                            })
                    .show();
        } else if (tab == 0) {
            if (ready && !loading) loadPage(true);
        } else if (!rows.isEmpty()) play(rows.get(new Random().nextInt(rows.size())), 0);
        else toast("先收藏一些喜欢的电台");
    }

    private void updatePlayer() {
        if (closed) return;
        boolean has = service != null && service.station != null;
        if (has) selected = service.station;
        if (selected != null) {
            boolean on = has && service.active();
            int which = has ? service.source : 0;
            String name = selected.name;
            int split = name.indexOf(' ');
            String prefix = "";
            if (name.startsWith("CNR-") && split > 0) {
                prefix = name.substring(0, split) + "  ·  ";
                name = name.substring(split + 1);
            }
            title.setText(name);
            title.setContentDescription(selected.name + "，查看详情");
            compactTitle.setText(
                    has && service.error != null
                            ? getString(R.string.failed_station, selected.name)
                            : selected.name);
            status.setText(
                    getString(
                            R.string.stream_status,
                            has ? service.status() : "待播放",
                            selected.quality(which)
                                    + (selected.sources.length() > 1
                                            ? "  ·  " + (which == 0 ? "主线路" : "备用 " + which)
                                            : "")));
            dot.setBackground(shape(has && service.playing() ? 0xff7be2ad : ORANGE, 5));
            subtitle.setText(
                    has && service.error != null
                            ? service.error
                            : prefix + selected.region() + "  ·  " + selected.genre);
            toggle.set(on ? PAUSE : PLAY, INK);
            compactToggle.set(on ? PAUSE : PLAY, ORANGE);
            toggle.setContentDescription(on ? "暂停" : "播放");
            compactToggle.setContentDescription(on ? "暂停" : "播放");
            boolean star = library.liked(selected);
            heart.set(star ? STARRED : LIKE, star ? ORANGE : CREAM);
            heart.setContentDescription(star ? "取消收藏" : "收藏电台");
        }
        updateTimer();
        adapter.notifyDataSetChanged();
    }

    private void play(Station station, int source) {
        if (station == null) return;
        selected = station;
        if (service == null) {
            pendingPlay = true;
            if (!bound) toast("播放服务未连接，请重新打开应用");
            return;
        }
        pendingPlay = false;
        library.played(station);
        service.tune(station, source);
        // Keep the displayed history stable while stepping through it.
        updatePlayer();
    }

    private void togglePlay() {
        if (service != null && service.active()) service.pause();
        else if (selected != null)
            play(
                    selected,
                    service != null && service.station != null && service.error == null
                            ? service.source
                            : 0);
    }

    private void step(int direction) {
        List<Station> queue = rows;
        if (queue.isEmpty()) {
            toast("当前列表为空");
            return;
        }
        int index = -1;
        for (int i = 0; i < queue.size(); i++)
            if (selected != null && selected.id().equals(queue.get(i).id())) {
                index = i;
                break;
            }
        int next =
                index < 0
                        ? (direction > 0 ? 0 : queue.size() - 1)
                        : Math.floorMod(index + direction, queue.size());
        play(queue.get(next), 0);
        list.smoothScrollToPosition(next);
    }

    private void like(Station station) {
        if (station == null) return;
        library.like(station);
        if (tab == 1) refresh();
        else updatePlayer();
    }

    private final Runnable timerTick =
            new Runnable() {
                @Override
                public void run() {
                    updateTimer();
                    main.postDelayed(this, 1000);
                }
            };

    private void updateTimer() {
        long remaining = service == null ? 0 : service.deadline - SystemClock.elapsedRealtime();
        timerIcon.set(TIMER, remaining > 0 ? ACCENT : INK);
        String text = remaining > 0 ? (remaining + 59999) / 60000 + " 分钟" : "";
        if (!text.contentEquals(timerLabel.getText())) timerLabel.setText(text);
    }

    private void timerDialog() {
        if (service == null) return;
        int[] minutes = {15, 30, 45, 60, 90, 120, 0};
        String[] labels = {"15 分钟", "30 分钟", "45 分钟", "1 小时", "1 小时 30 分钟", "2 小时", "关闭定时"};
        long remaining = Math.max(0, service.deadline - SystemClock.elapsedRealtime());
        String info = remaining == 0 ? "睡眠定时" : "睡眠定时 · 剩余 " + (remaining + 59999) / 60000 + " 分钟";
        new AlertDialog.Builder(this)
                .setTitle(info)
                .setItems(
                        labels,
                        (d, i) -> {
                            if (service != null) service.timer(minutes[i]);
                            toast(i == 6 ? "已关闭定时" : "将在 " + labels[i] + "后停止播放");
                        })
                .show();
    }

    private void regions() {
        if (!ready) return;
        List<String> codes = new ArrayList<>(catalog.regions.keySet());
        List<String> pinned =
                Arrays.asList(
                        "CN", "HK", "MO", "TW", "US", "GB", "JP", "KR", "FR", "DE", "CA", "AU");
        codes.sort(
                Comparator.comparingInt(
                        k -> pinned.contains(k) ? pinned.indexOf(k) : pinned.size()));
        codes.add(0, "");
        List<String> texts = new ArrayList<>();
        texts.add("全球    " + catalog.count);
        for (int i = 1; i < codes.size(); i++) {
            String key = codes.get(i);
            texts.add(
                    Station.country(key)
                            + "   "
                            + key
                            + "   ·   "
                            + catalog.regions.get(key)
                            + ("CN".equals(key) ? "    ›" : ""));
        }
        new AlertDialog.Builder(this)
                .setTitle("国家和地区")
                .setItems(
                        texts.toArray(new String[0]),
                        (d, i) -> {
                            String next = codes.get(i);
                            if ("CN".equals(next)) provinces();
                            else {
                                region = next;
                                province = "";
                                refresh();
                            }
                        })
                .show();
    }

    private void provinces() {
        ArrayList<String> areas = new ArrayList<>(catalog.provinces.keySet());
        areas.add(0, "");
        String[] choices = new String[areas.size()];
        choices[0] = "全部中国电台";
        for (int i = 1; i < areas.size(); i++)
            choices[i] = areas.get(i) + "   ·   " + catalog.provinces.get(areas.get(i));
        new AlertDialog.Builder(this)
                .setTitle("中国 · 选择地区")
                .setItems(
                        choices,
                        (d, i) -> {
                            region = "CN";
                            province = areas.get(i);
                            refresh();
                        })
                .show();
    }

    private void details(Station station) {
        if (station == null) return;
        boolean current =
                service != null
                        && service.station != null
                        && service.station.id().equals(station.id());
        int n = station.sources.length();
        List<String> options = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            Uri u = Uri.parse(station.url(i));
            options.add(
                    (current && i == service.source ? "●  " : "")
                            + (i == 0 ? "主线路" : "备用线路 " + i)
                            + "  ·  "
                            + station.quality(i)
                            + "\n"
                            + u.getHost()
                            + ("http".equalsIgnoreCase(u.getScheme()) ? "（非加密）" : ""));
        }
        options.add(library.liked(station) ? "取消收藏" : "加入收藏");
        if (station.code.isEmpty()) options.add("删除自建电台");
        new AlertDialog.Builder(this)
                .setTitle(station.name)
                .setItems(
                        options.toArray(new String[0]),
                        (d, i) -> {
                            if (i < n) play(station, i);
                            else if (i == n) like(station);
                            else
                                new AlertDialog.Builder(this)
                                        .setTitle("删除这座电台？")
                                        .setMessage("同时移除该台的收藏和收听记录。")
                                        .setNegativeButton("取消", null)
                                        .setPositiveButton(
                                                "删除",
                                                (dialog, b) -> {
                                                    if (selected != null
                                                            && station.id().equals(selected.id())
                                                            && service != null) service.forget();
                                                    if (selected != null
                                                            && station.id().equals(selected.id()))
                                                        selected = fallback;
                                                    library.remove(station);
                                                    refresh();
                                                })
                                        .show();
                        })
                .setNegativeButton("返回", null)
                .show();
    }

    private void addMenu() {
        new AlertDialog.Builder(this)
                .setTitle("电台管理")
                .setItems(
                        new String[] {"输入直播地址", "从文件导入 M3U / M3U8 列表", "电台列表更新", "关于波间与电台来源"},
                        (d, i) -> {
                            if (i == 0) manual();
                            if (i == 1) {
                                Intent intent =
                                        new Intent(Intent.ACTION_OPEN_DOCUMENT)
                                                .addCategory(Intent.CATEGORY_OPENABLE)
                                                .setType("*/*");
                                try {
                                    startActivityForResult(intent, OPEN_LIST);
                                } catch (ActivityNotFoundException e) {
                                    toast("没有可用的文件管理器");
                                }
                            }
                            if (i == 2) updateDialog();
                            if (i == 3) about();
                        })
                .show();
    }

    private void manual() {
        LinearLayout form = line(true);
        form.setPadding(dp(22), dp(12), dp(22), 0);
        EditText name = new EditText(this), url = new EditText(this);
        name.setHint("电台名称（可选）");
        name.setSingleLine(true);
        url.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        url.setHint("https://…  直播流地址");
        url.setSingleLine(true);
        add(form, name, MATCH_PARENT, 55);
        add(form, url, MATCH_PARENT, 55);
        AlertDialog dialog =
                new AlertDialog.Builder(this)
                        .setTitle("添加电台")
                        .setView(form)
                        .setNegativeButton("取消", null)
                        .setPositiveButton("保存", null)
                        .show();
        dialog.getButton(DialogInterface.BUTTON_POSITIVE)
                .setOnClickListener(
                        v -> {
                            Station item =
                                    Station.custom(
                                            name.getText().toString(), url.getText().toString());
                            if (item == null) {
                                url.setError("请输入有效的 HTTP 或 HTTPS 音频地址");
                                return;
                            }
                            library.add(Collections.singletonList(item));
                            switchTab(3);
                            dialog.dismiss();
                        });
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != OPEN_LIST || result != RESULT_OK || data == null || data.getData() == null)
            return;
        Uri uri = data.getData();
        if (!ContentResolver.SCHEME_CONTENT.equals(uri.getScheme())) {
            toast("请选择本地文件");
            return;
        }
        io.execute(
                () -> {
                    try (InputStream in = getContentResolver().openInputStream(uri)) {
                        if (in == null) throw new IOException();
                        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                        byte[] block = new byte[8192];
                        int n;
                        while ((n = in.read(block)) != -1) {
                            if (bytes.size() + n > 1024 * 1024) throw new IOException("列表超过 1 MB");
                            bytes.write(block, 0, n);
                        }
                        List<Station> items =
                                Library.parse(
                                        new StringReader(
                                                new String(
                                                        bytes.toByteArray(),
                                                        StandardCharsets.UTF_8)));
                        main.post(
                                () -> {
                                    if (closed || isFinishing()) return;
                                    if (items.isEmpty()) {
                                        toast("没有找到有效的网络直播地址");
                                        return;
                                    }
                                    new AlertDialog.Builder(this)
                                            .setTitle("导入 " + items.size() + " 个电台？")
                                            .setMessage("请确认列表来源可信。相同地址会合并，导入后不会自动播放。")
                                            .setPositiveButton(
                                                    "导入",
                                                    (d, b) -> {
                                                        library.add(items);
                                                        switchTab(3);
                                                    })
                                            .setNegativeButton("取消", null)
                                            .show();
                                });
                    } catch (Exception e) {
                        main.post(
                                () ->
                                        toast(
                                                e instanceof IOException && e.getMessage() != null
                                                        ? e.getMessage()
                                                        : "文件读取失败"));
                    }
                });
    }

    private void checkCatalog(boolean manual) {
        if (checking || !ready) {
            if (manual) toast(checking ? "正在检查更新…" : "电台列表正在加载");
            return;
        }
        if (!manual && !updates.due(System.currentTimeMillis())) return;
        checking = true;
        if (manual) toast("正在检查电台列表…");
        network.execute(() -> {
            try {
                boolean changed = updates.check(CatalogUpdates::download, manual);
                main.post(() -> {
                    if (closed) return;
                    if (changed) openCatalog(true);
                    else {
                        checking = false;
                        if (manual) toast("当前电台列表已是最新版本");
                    }
                });
            } catch (Exception e) {
                main.post(() -> {
                    checking = false;
                    if (manual) toast("未能获取或验证更新，继续使用当前电台列表");
                });
            }
        });
    }

    private void updateDialog() {
        long checked = updates.prefs.getLong("checked", 0);
        String when = checked == 0 ? "尚未成功检查" :
                java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT,
                        java.text.DateFormat.SHORT, Locale.CHINA).format(new Date(checked));
        String source = updates.cached() == null ? "随应用安装" : "在线更新";
        LinearLayout panel = line(true);
        panel.setPadding(dp(24), dp(14), dp(24), dp(4));
        TextView summary = label("当前列表  ·  " + source + "  ·  " + catalog.count + " 个电台\n"
                + "上次检查  ·  " + when + "\n\n"
                + "打开应用时每天最多自动检查一次。有新版时会从 GitHub 下载约 6 MB，可能使用移动流量。"
                + "更新不影响正在播放的节目。", 14, INK, false);
        summary.setSingleLine(false);
        summary.setMaxLines(16);
        summary.setLineSpacing(dp(3), 1f);
        panel.addView(summary);
        CheckBox toggle = new CheckBox(this);
        toggle.setText("自动更新电台列表");
        toggle.setChecked(updates.auto());
        toggle.setOnCheckedChangeListener((v, value) ->
                updates.prefs.edit().putBoolean("auto", value).apply());
        panel.addView(toggle);
        new AlertDialog.Builder(this)
                .setTitle("电台列表更新")
                .setView(panel)
                .setNegativeButton("关闭", null)
                .setPositiveButton("立即检查", (d, i) -> checkCatalog(true))
                .show();
    }

    private void about() {
        new AlertDialog.Builder(this)
                .setTitle("波间  /  AIR DIAL")
                .setMessage(
                        "免费网络收音机  ·  " + BuildConfig.VERSION_NAME + "\n\n"
                                + "电台目录来自 Radio Browser 社区。条目可能失效、标注错误或存在地区限制。长按电台可以查看线路。\n\n"
                                + "播放时设备会直接连接第三方电台，对方可获得 IP 地址。部分电台仅提供未加密的 HTTP"
                                + " 连接。收藏、历史和自建电台仅保存在本机。\n\n"
                                + "更新列表时会连接 GitHub，无需登录。可在「电台列表更新」中关闭自动更新。\n\n"
                                + "请遵守所在地法规和电台使用条款。目录数据不包含节目授权。")
                .setNeutralButton("电台列表更新", (d, i) -> updateDialog())
                .setPositiveButton("知道了", null)
                .show();
    }

    private void toast(String text) {
        if (!closed) Toast.makeText(this, text, Toast.LENGTH_SHORT).show();
    }

    private final class Row extends LinearLayout {
        final Cover cover = new Cover(MainActivity.this);
        final TextView name = label("", 16, INK, true), meta = label("", 12.5f, MUTED, false);
        final Icon likeIcon = new Icon(MainActivity.this, LIKE, MUTED, 21);
        final Icon wave = new Icon(MainActivity.this, WAVE, ACCENT, 18);
        Station station;

        Row() {
            super(MainActivity.this);
            setOrientation(HORIZONTAL);
            setGravity(Gravity.CENTER_VERTICAL);
            setPadding(dp(20), 0, dp(9), 0);
            setLayoutParams(new AbsListView.LayoutParams(MATCH_PARENT, dp(72)));
            add(this, cover, 49, 49);
            space(this, 14);
            LinearLayout text = line(true);
            text.setGravity(Gravity.CENTER_VERTICAL);
            add(text, name, MATCH_PARENT, 26);
            add(text, meta, MATCH_PARENT, 21);
            flex(this, text);
            add(this, wave, 30, 40);
            touch(likeIcon, "收藏电台", () -> like(station));
            likeIcon.setFocusable(false);
            add(this, likeIcon, 48, 48);
        }

        void bind(Station s) {
            station = s;
            boolean on = selected != null && selected.id().equals(s.id());
            name.setText(s.name);
            name.setTextColor(on ? ACCENT : INK);
            String detail = s.sources.length() > 1
                    ? getString(R.string.route_count, s.sources.length()) : s.format(0);
            meta.setText(getString(R.string.station_meta, s.region(), s.genre, detail));
            cover.seed = s.name.hashCode() & Integer.MAX_VALUE;
            if (s.name.equals("CNR-3 音乐之声")) cover.seed = 0;
            if (s.name.equals("北京交通广播")) cover.seed = 25;
            if (s.name.equals("FIP")) cover.seed = 14;
            if (s.name.equals("CNR-1 中国之声")) cover.seed = 21;
            if (s.name.equals("Jazz24")) cover.seed = 4;
            cover.invalidate();
            wave.setVisibility(on && service != null && service.playing() ? VISIBLE : GONE);
            boolean liked = library.liked(s);
            likeIcon.set(liked ? STARRED : LIKE, liked ? ACCENT : 0xff8a9a96);
            likeIcon.setContentDescription((liked ? "取消收藏" : "收藏") + s.name);
        }
    }

    private final class StationAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return rows.size();
        }

        @Override
        public Station getItem(int pos) {
            return rows.get(pos);
        }

        @Override
        public long getItemId(int pos) {
            return pos;
        }

        @Override
        public View getView(int pos, View view, ViewGroup parent) {
            Row row = view instanceof Row ? (Row) view : new Row();
            row.bind(getItem(pos));
            return row;
        }
    }
}
