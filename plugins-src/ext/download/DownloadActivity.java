package com.github.tvbox.osc.mobile.ext.download;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.ShapeDrawable;
import android.graphics.drawable.shapes.OvalShape;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.github.tvbox.osc.mobile.MainActivity;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;

/** Native download manager screen. */
public final class DownloadActivity extends Activity {
    private static final int C_BG = 0xFF0B0D12;
    private static final int C_CARD = 0xFF161B24;
    private static final int C_CARD_STROKE = 0xFF252D3B;
    private static final int C_TRACK = 0xFF272F3D;
    private static final int C_TEXT = 0xFFF2F5FA;
    private static final int C_MUTED = 0xFF909AAD;
    private static final int C_ACCENT = 0xFF4C8DFF;
    private static final int C_ACCENT_DARK = 0xFF2F6AD9;
    private static final int C_ACCENT_TEXT = 0xFFA9C8FF;
    private static final int C_CHIP = 0xFF121722;
    private static final int C_CHIP_ON = 0xFF1A2D4A;
    private static final int C_CHIP_ON_STROKE = 0xFF31578F;
    private static final int C_DIVIDER = 0xFF1E2531;
    private static final int C_GREEN = 0xFF49D6A0;
    private static final int C_RED = 0xFFFF7C7C;
    private static final int C_AMBER = 0xFFF1B65A;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final LinkedHashMap<String, TaskRow> rows = new LinkedHashMap<String, TaskRow>();
    private List<DownloadTask> current = new ArrayList<DownloadTask>();
    private Typeface regular;
    private Typeface medium;

    private LinearLayout taskContainer;
    private LinearLayout emptyView;
    private TextView emptyTitle;
    private TextView emptyBody;
    private TextView emptyAll;
    private TextView subtitle;
    private TextView bulkButton;
    private TextView storagePath;
    private String lastStoragePath = "";
    private final TextView[] filters = new TextView[3];
    private int filter;
    private int bulkMode;
    private String renderedKey = "";

    private final Runnable tick = new Runnable() {
        public void run() {
            refresh();
            handler.postDelayed(this, 1000L);
        }
    };

    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        setTitle("下载管理");
        configureWindow();
        regular = Typeface.create("sans-serif", Typeface.NORMAL);
        medium = Typeface.create("sans-serif-medium", Typeface.NORMAL);
        DownloadCore.attach(getApplicationContext());
        setContentView(buildContent());
        applyFilterStyles();

        if (Build.VERSION.SDK_INT >= 23 && checkSelfPermission(
                android.Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            try {
                requestPermissions(new String[]{android.Manifest.permission.WRITE_EXTERNAL_STORAGE}, 1);
            } catch (Throwable ignored) {
            }
        }
    }

    private void configureWindow() {
        Window window = getWindow();
        window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
        window.clearFlags(WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS
                | WindowManager.LayoutParams.FLAG_TRANSLUCENT_NAVIGATION);
        window.setStatusBarColor(C_BG);
        window.setNavigationBarColor(C_BG);
        View decor = window.getDecorView();
        int flags = decor.getSystemUiVisibility();
        flags &= ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
        if (Build.VERSION.SDK_INT >= 26) flags &= ~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        decor.setSystemUiVisibility(flags);
    }

    protected void onResume() {
        super.onResume();
        handler.removeCallbacks(tick);
        handler.post(tick);
    }

    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(tick);
    }

    protected void onDestroy() {
        handler.removeCallbacks(tick);
        super.onDestroy();
    }

    private View buildContent() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(C_BG);
        root.setFitsSystemWindows(true);

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(20), dp(10), dp(20), 0);
        IconView back = new IconView(this, IconView.BACK);
        back.setContentDescription("返回");
        back.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                finish();
            }
        });
        header.addView(back, new LinearLayout.LayoutParams(dp(44), dp(44)));

        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams titlesLp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        titlesLp.setMarginStart(dp(4));
        TextView title = text("下载管理", 25f, C_TEXT, medium);
        titles.addView(title);
        subtitle = text("", 13f, C_MUTED, regular);
        subtitle.setSingleLine(true);
        subtitle.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subLp.topMargin = dp(3);
        titles.addView(subtitle, subLp);
        header.addView(titles, titlesLp);

        bulkButton = text("", 12f, C_ACCENT_TEXT, medium);
        bulkButton.setGravity(Gravity.CENTER);
        bulkButton.setSingleLine(true);
        bulkButton.setPadding(dp(13), dp(8), dp(13), dp(8));
        bulkButton.setMinHeight(dp(36));
        bulkButton.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (bulkMode == 1) {
                    DownloadCore.pauseAll();
                    Toast.makeText(DownloadActivity.this, "已暂停全部进行中的任务", Toast.LENGTH_SHORT).show();
                } else if (bulkMode == 2) {
                    DownloadCore.resumeAll();
                    Toast.makeText(DownloadActivity.this, "已继续全部可恢复的任务", Toast.LENGTH_SHORT).show();
                }
                refresh();
            }
        });
        LinearLayout.LayoutParams bulkLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bulkLp.setMarginStart(dp(8));
        header.addView(bulkButton, bulkLp);
        root.addView(header);

        LinearLayout filterRow = new LinearLayout(this);
        filterRow.setOrientation(LinearLayout.HORIZONTAL);
        filterRow.setPadding(dp(20), dp(18), dp(20), dp(2));
        String[] labels = {"全部", "未完成", "已完成"};
        for (int i = 0; i < labels.length; i++) {
            final int index = i;
            TextView chip = text(labels[i], 13f, C_MUTED, regular);
            chip.setGravity(Gravity.CENTER);
            chip.setSingleLine(true);
            chip.setEllipsize(TextUtils.TruncateAt.END);
            chip.setMinHeight(dp(38));
            chip.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    if (filter == index) return;
                    filter = index;
                    applyFilterStyles();
                    refresh();
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i > 0) lp.setMarginStart(dp(8));
            filterRow.addView(chip, lp);
            filters[i] = chip;
        }
        root.addView(filterRow);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.setClipToPadding(false);
        scroll.setPadding(dp(20), dp(14), dp(20), 0);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(0, 0, 0, dp(20));

        taskContainer = new LinearLayout(this);
        taskContainer.setOrientation(LinearLayout.VERTICAL);
        content.addView(taskContainer, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        emptyView = buildEmptyState();
        emptyView.setVisibility(View.GONE);
        content.addView(emptyView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        View divider = new View(this);
        divider.setBackgroundColor(C_DIVIDER);
        LinearLayout.LayoutParams divLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
        divLp.topMargin = dp(6);
        content.addView(divider, divLp);

        LinearLayout storage = new LinearLayout(this);
        storage.setOrientation(LinearLayout.HORIZONTAL);
        storage.setGravity(Gravity.CENTER_VERTICAL);
        storage.setPadding(0, dp(14), 0, dp(4));
        IconView folder = new IconView(this, IconView.FOLDER);
        folder.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        storage.addView(folder, new LinearLayout.LayoutParams(dp(18), dp(18)));
        LinearLayout storageText = new LinearLayout(this);
        storageText.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        stLp.setMarginStart(dp(9));
        TextView storageLabel = text("保存位置", 11f, C_MUTED, regular);
        storageText.addView(storageLabel);
        storagePath = text("", 12f, 0xFFB4BECE, regular);
        storagePath.setSingleLine(true);
        storagePath.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        LinearLayout.LayoutParams pathLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pathLp.topMargin = dp(2);
        storageText.addView(storagePath, pathLp);
        storage.addView(storageText, stLp);
        content.addView(storage);

        scroll.addView(content);
        LinearLayout.LayoutParams scrollLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        root.addView(scroll, scrollLp);
        return root;
    }

    private LinearLayout buildEmptyState() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setPadding(dp(12), dp(46), dp(12), dp(34));

        EmptyIllustration art = new EmptyIllustration(this);
        art.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        box.addView(art, new LinearLayout.LayoutParams(dp(104), dp(104)));

        emptyTitle = text("", 17f, C_TEXT, medium);
        emptyTitle.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        titleLp.topMargin = dp(14);
        box.addView(emptyTitle, titleLp);

        emptyBody = text("", 13f, C_MUTED, regular);
        emptyBody.setGravity(Gravity.CENTER);
        emptyBody.setLineSpacing(0, 1.25f);
        LinearLayout.LayoutParams bodyLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bodyLp.topMargin = dp(8);
        box.addView(emptyBody, bodyLp);

        emptyAll = text("查看全部任务", 13f, C_ACCENT_TEXT, medium);
        emptyAll.setGravity(Gravity.CENTER);
        emptyAll.setPadding(dp(14), dp(8), dp(14), dp(8));
        emptyAll.setBackground(rippleRound(Color.TRANSPARENT, dp(18), 0, 0, 0x22FFFFFF));
        emptyAll.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                filter = 0;
                applyFilterStyles();
                refresh();
            }
        });
        LinearLayout.LayoutParams allLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        allLp.topMargin = dp(8);
        box.addView(emptyAll, allLp);
        return box;
    }

    private void applyFilterStyles() {
        for (int i = 0; i < filters.length; i++) {
            TextView chip = filters[i];
            boolean on = i == filter;
            chip.setTextColor(on ? C_ACCENT_TEXT : C_MUTED);
            chip.setTypeface(on ? medium : regular);
            chip.setBackground(rippleRound(on ? C_CHIP_ON : C_CHIP, dp(19),
                    on ? C_CHIP_ON_STROKE : C_CARD_STROKE, dp(1), 0x22FFFFFF));
        }
    }

    private void refresh() {
        current = DownloadCore.listTasks();
        updateHeader();

        List<DownloadTask> shown = visibleTasks();
        StringBuilder key = new StringBuilder();
        key.append(filter);
        for (DownloadTask t : shown) key.append('|').append(t.id);
        boolean rebuild = !key.toString().equals(renderedKey);
        if (rebuild) {
            renderedKey = key.toString();
            taskContainer.removeAllViews();
            rows.clear();
            for (DownloadTask t : shown) {
                TaskRow row = new TaskRow(t.id);
                rows.put(t.id, row);
                taskContainer.addView(row);
            }
        }
        for (TaskRow row : rows.values()) {
            DownloadTask t = findTask(row.taskId);
            if (t != null) row.bind(t);
        }
        taskContainer.setVisibility(shown.isEmpty() ? View.GONE : View.VISIBLE);
        updateEmpty(shown.size());

        String path = basePathLabel();
        if (!path.equals(lastStoragePath)) {
            lastStoragePath = path;
            storagePath.setText(path);
        }
    }

    private void updateHeader() {
        int done = 0;
        int active = 0;
        int paused = 0;
        int failed = 0;
        int waiting = 0;
        for (DownloadTask t : current) {
            if (t.state == DownloadTask.DONE) done++;
            else if (t.state == DownloadTask.DOWNLOADING || t.state == DownloadTask.QUEUED) active++;
            else if (t.state == DownloadTask.PAUSED) paused++;
            else if (t.state == DownloadTask.FAILED) failed++;
            else if (t.state == DownloadTask.WAITING) waiting++;
        }
        int total = current.size();
        filters[0].setText("全部 " + total);
        filters[1].setText("未完成 " + (total - done));
        filters[2].setText("已完成 " + done);

        if (total == 0) subtitle.setText("离线保存，随时播放");
        else if (active > 0) subtitle.setText("正在下载 " + active + " 个 · 共 " + total + " 个任务");
        else if (waiting > 0) subtitle.setText("等待链接 " + waiting + " 个 · 共 " + total + " 个任务");
        else if (paused > 0) subtitle.setText("已暂停 " + paused + " 个 · 共 " + total + " 个任务");
        else if (failed > 0) subtitle.setText("失败 " + failed + " 个 · 共 " + total + " 个任务");
        else subtitle.setText("已完成 " + done + " 个");

        if (active > 0) {
            bulkMode = 1;
            bulkButton.setText("暂停全部");
            bulkButton.setBackground(rippleRound(0xFF232B3A, dp(18), C_CARD_STROKE, dp(1), 0x22FFFFFF));
            bulkButton.setTextColor(0xFFDCE4F2);
            bulkButton.setVisibility(View.VISIBLE);
        } else if (paused + failed > 0) {
            bulkMode = 2;
            bulkButton.setText("继续全部");
            bulkButton.setBackground(rippleRound(0xFF1B2D49, dp(18), C_CHIP_ON_STROKE, dp(1), 0x22FFFFFF));
            bulkButton.setTextColor(C_ACCENT_TEXT);
            bulkButton.setVisibility(View.VISIBLE);
        } else {
            bulkMode = 0;
            bulkButton.setVisibility(View.GONE);
        }
    }

    private void updateEmpty(int shownCount) {
        if (shownCount > 0) {
            emptyView.setVisibility(View.GONE);
            return;
        }
        emptyView.setVisibility(View.VISIBLE);
        boolean haveTasks = !current.isEmpty();
        if (!haveTasks) {
            emptyTitle.setText("还没有下载任务");
            emptyBody.setText("在视频播放页选择「下载」，\n离线视频会保存在这里。");
            emptyAll.setVisibility(View.GONE);
        } else if (filter == 1) {
            emptyTitle.setText("没有未完成的任务");
            emptyBody.setText("正在下载、已暂停或失败的视频会显示在这里。");
            emptyAll.setVisibility(View.VISIBLE);
        } else if (filter == 2) {
            emptyTitle.setText("还没有已完成的视频");
            emptyBody.setText("下载完成的视频会出现在这里，可直接播放。");
            emptyAll.setVisibility(View.VISIBLE);
        } else {
            emptyTitle.setText("没有下载任务");
            emptyBody.setText("在视频播放页选择「下载」即可开始离线保存。");
            emptyAll.setVisibility(View.GONE);
        }
    }

    private List<DownloadTask> visibleTasks() {
        List<DownloadTask> out = new ArrayList<DownloadTask>();
        for (DownloadTask t : current) {
            if (filter == 1 && t.state == DownloadTask.DONE) continue;
            if (filter == 2 && t.state != DownloadTask.DONE) continue;
            out.add(t);
        }
        Collections.sort(out, new Comparator<DownloadTask>() {
            public int compare(DownloadTask a, DownloadTask b) {
                int ra = rank(a.state);
                int rb = rank(b.state);
                if (ra != rb) return ra - rb;
                return Long.compare(b.created, a.created);
            }
        });
        return out;
    }

    private static int rank(int state) {
        if (state == DownloadTask.QUEUED || state == DownloadTask.DOWNLOADING) return 0;
        if (state == DownloadTask.WAITING) return 1;
        if (state == DownloadTask.PAUSED) return 2;
        if (state == DownloadTask.FAILED) return 3;
        return 4;
    }

    private DownloadTask findTask(String id) {
        for (DownloadTask t : current) {
            if (id.equals(t.id)) return t;
        }
        return null;
    }

    private static String basePathLabel() {
        String path = DownloadCore.baseDir().getAbsolutePath();
        try {
            String ext = Environment.getExternalStorageDirectory().getAbsolutePath();
            if (path.equals(ext)) return "内部存储";
            if (path.startsWith(ext + "/")) return "内部存储/" + path.substring(ext.length() + 1);
        } catch (Throwable ignored) {
        }
        return path;
    }

    private void performPrimary(String id) {
        DownloadTask t = findTask(id);
        if (t == null) return;
        if (t.state == DownloadTask.DONE) {
            playInKino(t);
            return;
        }
        if (t.state == DownloadTask.DOWNLOADING || t.state == DownloadTask.QUEUED) {
            DownloadCore.pause(t.id);
        } else {
            DownloadCore.resume(t.id);
        }
        refresh();
    }

    /** Hand a finished download to Kino's own player via the host's push entry. */
    private void playInKino(DownloadTask t) {
        if (t == null || t.path == null || t.path.isEmpty()) {
            Toast.makeText(this, "文件已丢失", Toast.LENGTH_SHORT).show();
            return;
        }
        final File f = new File(t.path);
        if (!f.isFile()) {
            Toast.makeText(this, "文件已丢失：" + t.path, Toast.LENGTH_LONG).show();
            return;
        }
        String content = DownloadCore.pushContent(t.title, f);
        if (content != null && content.length() > 0) {
            try {
                MainActivity.Companion.enqueuePush(content);
                finish();
                return;
            } catch (Throwable ignored) {
            }
        }
        if (!DownloadCore.playLocal(this, t)) {
            Toast.makeText(this, "没有可用的播放器", Toast.LENGTH_SHORT).show();
        }
    }

    private void showActions(final String id) {
        final DownloadTask t = findTask(id);
        if (t == null) return;
        final List<String> labels = new ArrayList<String>();
        final List<Integer> actions = new ArrayList<Integer>();
        labels.add("查看详情");
        actions.add(5);
        if (t.state == DownloadTask.DOWNLOADING || t.state == DownloadTask.QUEUED) {
            labels.add("暂停下载");
            actions.add(1);
        } else if (t.state == DownloadTask.PAUSED || t.state == DownloadTask.FAILED || t.state == DownloadTask.WAITING) {
            labels.add(t.state == DownloadTask.PAUSED ? "继续下载" : "重试下载");
            actions.add(2);
        } else if (t.state == DownloadTask.DONE) {
            labels.add("播放视频");
            actions.add(3);
        }
        labels.add("删除任务和文件");
        actions.add(4);
        labels.add("取消");
        actions.add(0);

        AlertDialog dialog = dialogBuilder()
                .setTitle(displayName(t))
                .setItems(labels.toArray(new String[0]), new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int which) {
                        int action = actions.get(which);
                        DownloadTask latest = findTask(id);
                        if (latest == null) return;
                        if (action == 5) showDetail(latest);
                        else if (action == 1) {
                            DownloadCore.pause(latest.id);
                            refresh();
                        } else if (action == 2) {
                            DownloadCore.resume(latest.id);
                            refresh();
                        } else if (action == 3) {
                            playInKino(latest);
                        } else if (action == 4) {
                            confirmDelete(latest);
                        }
                    }
                })
                .create();
        dialog.show();
        tintDialog(dialog);
    }

    private void confirmDelete(final DownloadTask t) {
        AlertDialog dialog = dialogBuilder()
                .setTitle("删除下载？")
                .setMessage("将移除「" + displayName(t) + "」的任务记录，并删除已下载的文件和未完成的分片。此操作无法撤销。")
                .setNegativeButton("取消", null)
                .setPositiveButton("删除", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int which) {
                        DownloadCore.remove(t.id);
                        refresh();
                    }
                })
                .create();
        dialog.show();
        tintDialog(dialog);
    }

    private void showDetail(final DownloadTask t) {
        StringBuilder sb = new StringBuilder();
        sb.append("状态：").append(t.stateLabel());
        if (t.state != DownloadTask.DONE) sb.append(" ").append(t.percent()).append("%");
        sb.append("\n");
        if (t.total > 0) sb.append("大小：").append(fmt(t.total)).append("\n");
        sb.append("已下载：").append(fmt(t.done)).append("\n");
        if (t.created > 0) {
            sb.append("添加时间：").append(new SimpleDateFormat("yyyy-MM-dd HH:mm",
                    Locale.getDefault()).format(new Date(t.created))).append("\n");
        }
        if (t.state == DownloadTask.FAILED && t.error != null && !t.error.isEmpty()) {
            sb.append("失败原因：").append(t.error).append("\n");
        }
        if (t.state == DownloadTask.WAITING) {
            sb.append("等待新链接：重播该视频会自动续上，或点「重试下载」\n");
        }
        sb.append("地址：").append(DownloadCore.redact(t.url)).append("\n");
        if (t.path != null) sb.append("文件：").append(t.path);

        AlertDialog.Builder builder = dialogBuilder()
                .setTitle(displayName(t))
                .setMessage(sb.toString());
        if (t.state == DownloadTask.DONE) {
            builder.setNegativeButton("关闭", null)
                    .setPositiveButton("播放", new DialogInterface.OnClickListener() {
                        public void onClick(DialogInterface d, int which) {
                            playInKino(findTask(t.id));
                        }
                    });
        } else {
            builder.setPositiveButton("关闭", null);
        }
        AlertDialog dialog = builder.create();
        dialog.show();
        tintDialog(dialog);
    }

    private AlertDialog.Builder dialogBuilder() {
        return new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert);
    }

    private static void tintDialog(AlertDialog dialog) {
        try {
            dialog.getButton(DialogInterface.BUTTON_POSITIVE).setTextColor(C_ACCENT_TEXT);
            dialog.getButton(DialogInterface.BUTTON_NEGATIVE).setTextColor(C_MUTED);
            dialog.getButton(DialogInterface.BUTTON_NEUTRAL).setTextColor(C_ACCENT_TEXT);
        } catch (Throwable ignored) {
        }
    }

    private static String displayName(DownloadTask t) {
        return t.title == null || t.title.trim().isEmpty() ? "未命名视频" : t.title;
    }

    private static int stateColor(int state) {
        if (state == DownloadTask.DONE) return C_GREEN;
        if (state == DownloadTask.FAILED) return C_RED;
        if (state == DownloadTask.WAITING) return C_AMBER;
        if (state == DownloadTask.PAUSED) return 0xFF9BA8BD;
        return 0xFF73A8FF;
    }

    private static int barColor(int state) {
        if (state == DownloadTask.DONE) return 0xFF35C891;
        if (state == DownloadTask.FAILED) return 0xFFE56D6D;
        if (state == DownloadTask.WAITING) return 0xFFD9A04A;
        if (state == DownloadTask.PAUSED) return 0xFF738199;
        return C_ACCENT;
    }

    private static String metaFor(DownloadTask t) {
        String type = formatOf(t);
        String suffix = type.isEmpty() ? "" : " · " + type;
        if (t.state == DownloadTask.DONE) {
            long size = t.total;
            return (size > 0 ? fmt(size) : "下载完成") + suffix;
        }
        if (t.state == DownloadTask.WAITING) return "重播原视频，自动续上下载";
        if (t.state == DownloadTask.FAILED) {
            return t.error != null && !t.error.isEmpty() ? t.error : "下载失败，点击重试";
        }
        if (t.total > 0) return fmt(t.done) + " / " + fmt(t.total) + suffix;
        if (t.done > 0) return "已下载 " + fmt(t.done) + suffix;
        return (t.state == DownloadTask.PAUSED ? "已暂停" : "准备中") + suffix;
    }

    private static String formatOf(DownloadTask t) {
        if (t.path != null) {
            int slash = Math.max(t.path.lastIndexOf('/'), t.path.lastIndexOf('\\'));
            int dot = t.path.lastIndexOf('.');
            if (dot > slash && dot < t.path.length() - 1 && t.path.length() - dot <= 6) {
                return t.path.substring(dot + 1).toUpperCase(Locale.ROOT);
            }
        }
        if ("hls".equals(t.kind)) return "HLS";
        if ("direct".equals(t.kind)) return "直链";
        return "";
    }

    private static String fmt(long bytes) {
        if (bytes < 0) return "";
        if (bytes < 1024) return bytes + " B";
        double v = bytes / 1024.0;
        String[] units = {"KB", "MB", "GB", "TB"};
        int i = 0;
        while (v >= 1024 && i < 3) {
            v /= 1024;
            i++;
        }
        return String.format(Locale.US, "%.1f %s", v, units[i]);
    }

    private int dp(float value) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value,
                getResources().getDisplayMetrics()));
    }

    private TextView text(String value, float sizeSp, int color, Typeface face) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp);
        view.setTextColor(color);
        view.setTypeface(face);
        view.setIncludeFontPadding(false);
        return view;
    }

    private Drawable roundRect(int fill, int radius, int strokeColor, int strokeWidth) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(radius);
        if (strokeWidth > 0) d.setStroke(strokeWidth, strokeColor);
        return d;
    }

    private Drawable rippleRound(int fill, int radius, int strokeColor, int strokeWidth, int rippleColor) {
        Drawable content = roundRect(fill, radius, strokeColor, strokeWidth);
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(Color.WHITE);
        mask.setCornerRadius(radius);
        return new RippleDrawable(ColorStateList.valueOf(rippleColor), content, mask);
    }

    private Drawable rippleCircle() {
        ShapeDrawable mask = new ShapeDrawable(new OvalShape());
        mask.getPaint().setColor(Color.WHITE);
        return new RippleDrawable(ColorStateList.valueOf(0x22FFFFFF), new ColorDrawable(Color.TRANSPARENT), mask);
    }

    private Drawable oval(int color) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(color);
        return d;
    }

    /** One task card. It updates in place so the one-second ticker does not reset the scroll position. */
    private final class TaskRow extends LinearLayout {
        final String taskId;
        final TextView title;
        final LinearLayout badge;
        final View dot;
        final TextView status;
        final TextView percent;
        final ProgressBarView bar;
        final TextView meta;
        final TextView detail;
        final TextView primary;
        int boundState = Integer.MIN_VALUE;

        TaskRow(String id) {
            super(DownloadActivity.this);
            taskId = id;
            setOrientation(VERTICAL);
            setPadding(dp(16), dp(15), dp(14), dp(14));
            setBackground(rippleRound(C_CARD, dp(18), C_CARD_STROKE, dp(1), 0x1FFFFFFF));
            setClickable(true);
            setFocusable(true);
            LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            cardLp.bottomMargin = dp(12);
            setLayoutParams(cardLp);
            setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    DownloadTask t = findTask(taskId);
                    if (t != null) showDetail(t);
                }
            });

            LinearLayout top = new LinearLayout(DownloadActivity.this);
            top.setOrientation(HORIZONTAL);
            top.setGravity(Gravity.TOP);
            title = text("", 16f, C_TEXT, medium);
            title.setMaxLines(2);
            title.setEllipsize(TextUtils.TruncateAt.END);
            title.setLineSpacing(0, 1.14f);
            top.addView(title, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            IconView more = new IconView(DownloadActivity.this, IconView.MORE);
            more.setContentDescription("更多操作");
            more.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    showActions(taskId);
                }
            });
            LinearLayout.LayoutParams moreLp = new LinearLayout.LayoutParams(dp(36), dp(36));
            moreLp.setMarginStart(dp(4));
            moreLp.topMargin = -dp(6);
            top.addView(more, moreLp);
            addView(top, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            LinearLayout statusRow = new LinearLayout(DownloadActivity.this);
            statusRow.setOrientation(HORIZONTAL);
            statusRow.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams statusRowLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            statusRowLp.topMargin = dp(10);
            addView(statusRow, statusRowLp);

            badge = new LinearLayout(DownloadActivity.this);
            badge.setOrientation(HORIZONTAL);
            badge.setGravity(Gravity.CENTER_VERTICAL);
            badge.setPadding(dp(8), dp(4), dp(9), dp(4));
            dot = new View(DownloadActivity.this);
            badge.addView(dot, new LinearLayout.LayoutParams(dp(6), dp(6)));
            status = text("", 12f, C_MUTED, medium);
            LinearLayout.LayoutParams statusLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            statusLp.setMarginStart(dp(5));
            badge.addView(status, statusLp);
            statusRow.addView(badge, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            statusRow.addView(new View(DownloadActivity.this), new LinearLayout.LayoutParams(0, 1, 1f));
            percent = text("", 12f, C_MUTED, medium);
            percent.setGravity(Gravity.END);
            statusRow.addView(percent, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            bar = new ProgressBarView(DownloadActivity.this);
            LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(6));
            barLp.topMargin = dp(11);
            addView(bar, barLp);

            LinearLayout bottom = new LinearLayout(DownloadActivity.this);
            bottom.setOrientation(HORIZONTAL);
            bottom.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams bottomLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            bottomLp.topMargin = dp(10);
            addView(bottom, bottomLp);
            meta = text("", 12f, C_MUTED, regular);
            meta.setSingleLine(true);
            meta.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams metaLp = new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            metaLp.setMarginEnd(dp(6));
            bottom.addView(meta, metaLp);

            detail = text("详情", 13f, 0xFFAFBCD2, regular);
            detail.setGravity(Gravity.CENTER);
            detail.setSingleLine(true);
            detail.setMinHeight(dp(36));
            detail.setPadding(dp(10), 0, dp(10), 0);
            detail.setBackground(rippleRound(Color.TRANSPARENT, dp(18), 0, 0, 0x22FFFFFF));
            detail.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    DownloadTask t = findTask(taskId);
                    if (t != null) showDetail(t);
                }
            });
            bottom.addView(detail, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            primary = text("", 13f, C_ACCENT_TEXT, medium);
            primary.setGravity(Gravity.CENTER);
            primary.setSingleLine(true);
            primary.setMinWidth(dp(70));
            primary.setMinHeight(dp(36));
            primary.setPadding(dp(16), 0, dp(16), 0);
            primary.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    performPrimary(taskId);
                }
            });
            LinearLayout.LayoutParams primaryLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            primaryLp.setMarginStart(dp(4));
            bottom.addView(primary, primaryLp);
        }

        void bind(final DownloadTask t) {
            title.setText(displayName(t));
            int color = stateColor(t.state);
            boolean showPct = t.state == DownloadTask.DONE || t.total > 0 || t.segTotal > 0;
            if (showPct) {
                percent.setText(t.percent() + "%");
                percent.setTextColor(t.state == DownloadTask.DONE ? C_GREEN : color);
                percent.setVisibility(View.VISIBLE);
            } else {
                percent.setVisibility(View.GONE);
            }
            bar.setProgress(t.percent(), barColor(t.state));
            meta.setText(metaFor(t));

            if (boundState != t.state) {
                boundState = t.state;
                int tint = (color & 0x00FFFFFF) | 0x24000000;
                badge.setBackground(roundRect(tint, dp(9), 0, 0));
                dot.setBackground(oval(color));
                status.setText(t.stateLabel());
                status.setTextColor(color);
                bindPrimary(t.state);
            }
        }

        private void bindPrimary(int state) {
            String label;
            int fill;
            int stroke;
            int fg;
            if (state == DownloadTask.DONE) {
                label = "播放";
                fill = C_ACCENT_DARK;
                stroke = 0;
                fg = Color.WHITE;
            } else if (state == DownloadTask.DOWNLOADING || state == DownloadTask.QUEUED) {
                label = "暂停";
                fill = 0xFF232B3A;
                stroke = 0xFF30394A;
                fg = 0xFFDCE4F2;
            } else if (state == DownloadTask.PAUSED) {
                label = "继续";
                fill = 0xFF1B2D49;
                stroke = C_CHIP_ON_STROKE;
                fg = C_ACCENT_TEXT;
            } else if (state == DownloadTask.WAITING) {
                label = "重试";
                fill = 0xFF1B2D49;
                stroke = C_CHIP_ON_STROKE;
                fg = C_ACCENT_TEXT;
            } else {
                label = "重试";
                fill = 0xFF3A2529;
                stroke = 0xFF5D353B;
                fg = 0xFFFFB2B2;
            }
            primary.setText(label);
            primary.setTextColor(fg);
            primary.setBackground(rippleRound(fill, dp(18), stroke, stroke == 0 ? 0 : dp(1), 0x2BFFFFFF));
        }
    }

    /** Rounded progress track, drawn without a ProgressBar theme. */
    private static final class ProgressBarView extends View {
        private final android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        private int percent;
        private int fillColor;

        ProgressBarView(DownloadActivity context) {
            super(context);
        }

        void setProgress(int value, int color) {
            value = Math.max(0, Math.min(100, value));
            if (value == percent && color == fillColor) return;
            percent = value;
            fillColor = color;
            invalidate();
        }

        protected void onDraw(Canvas canvas) {
            float h = getHeight();
            float w = getWidth();
            float r = h / 2f;
            paint.setColor(C_TRACK);
            rect.set(0, 0, w, h);
            canvas.drawRoundRect(rect, r, r, paint);
            if (percent > 0 && w > 0) {
                float fillWidth = Math.max(h, w * percent / 100f);
                if (fillWidth > w) fillWidth = w;
                paint.setColor(fillColor);
                rect.set(0, 0, fillWidth, h);
                canvas.drawRoundRect(rect, r, r, paint);
            }
        }
    }

    /** Small vector icons drawn in code so the plugin needs no resources or native icon font. */
    private static final class IconView extends View {
        static final int BACK = 0;
        static final int MORE = 1;
        static final int FOLDER = 2;

        private final int kind;
        private final android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Path path = new android.graphics.Path();

        IconView(DownloadActivity context, int kind) {
            super(context);
            this.kind = kind;
            setBackground(context.rippleCircle());
            setClickable(kind != FOLDER);
            setFocusable(kind != FOLDER);
        }

        protected void onDraw(Canvas canvas) {
            float cx = getWidth() / 2f;
            float cy = getHeight() / 2f;
            float d = getResources().getDisplayMetrics().density;
            paint.setColor(kind == FOLDER ? 0xFF6E7C93 : 0xFFDCE4F2);
            paint.setStrokeCap(android.graphics.Paint.Cap.ROUND);
            paint.setStrokeJoin(android.graphics.Paint.Join.ROUND);
            if (kind == BACK) {
                paint.setStyle(android.graphics.Paint.Style.STROKE);
                paint.setStrokeWidth(2f * d);
                path.reset();
                path.moveTo(cx + 3f * d, cy - 8f * d);
                path.lineTo(cx - 5f * d, cy);
                path.lineTo(cx + 3f * d, cy + 8f * d);
                canvas.drawPath(path, paint);
            } else if (kind == MORE) {
                paint.setStyle(android.graphics.Paint.Style.FILL);
                for (int i = -1; i <= 1; i++) {
                    canvas.drawCircle(cx + i * 5.5f * d, cy, 1.6f * d, paint);
                }
            } else {
                paint.setStyle(android.graphics.Paint.Style.STROKE);
                paint.setStrokeWidth(1.5f * d);
                path.reset();
                path.moveTo(cx - 7f * d, cy - 4f * d);
                path.lineTo(cx - 7f * d, cy + 5f * d);
                path.lineTo(cx + 7f * d, cy + 5f * d);
                path.lineTo(cx + 7f * d, cy - 4f * d);
                path.lineTo(cx - 1f * d, cy - 4f * d);
                path.lineTo(cx - 2.5f * d, cy - 6f * d);
                path.lineTo(cx - 6f * d, cy - 6f * d);
                path.close();
                canvas.drawPath(path, paint);
            }
        }
    }

    /** Empty-state art: a download arrow settling into a tray. */
    private static final class EmptyIllustration extends View {
        private final android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Path path = new android.graphics.Path();
        private final RectF rect = new RectF();

        EmptyIllustration(DownloadActivity context) {
            super(context);
        }

        protected void onDraw(Canvas canvas) {
            float w = getWidth();
            float h = getHeight();
            float d = getResources().getDisplayMetrics().density;
            float cx = w / 2f;
            float cy = h / 2f;
            paint.setStyle(android.graphics.Paint.Style.FILL);
            paint.setColor(0xFF151C28);
            canvas.drawCircle(cx, cy, Math.min(w, h) * 0.44f, paint);

            paint.setStyle(android.graphics.Paint.Style.STROKE);
            paint.setStrokeWidth(2.2f * d);
            paint.setStrokeCap(android.graphics.Paint.Cap.ROUND);
            paint.setStrokeJoin(android.graphics.Paint.Join.ROUND);
            paint.setColor(0xFF7095CF);
            path.reset();
            path.moveTo(cx, cy - 21f * d);
            path.lineTo(cx, cy + 2f * d);
            path.moveTo(cx - 8f * d, cy - 5f * d);
            path.lineTo(cx, cy + 3f * d);
            path.lineTo(cx + 8f * d, cy - 5f * d);
            canvas.drawPath(path, paint);

            paint.setColor(0xFF4C6C9C);
            path.reset();
            path.moveTo(cx - 23f * d, cy + 8f * d);
            path.lineTo(cx - 15f * d, cy + 19f * d);
            path.lineTo(cx + 15f * d, cy + 19f * d);
            path.lineTo(cx + 23f * d, cy + 8f * d);
            canvas.drawPath(path, paint);
        }
    }
}
