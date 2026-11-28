package com.fmtlab.toolbox;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** APK 提取：列出能启动的应用，把安装包（含 split）导到输出目录 */
public class ApkActivity extends Activity {

    private static final class AppEntry {
        final String label;
        final String pkg;
        final String version;
        final long size;
        final Drawable icon;
        final List<String> paths = new ArrayList<>();
        boolean selected;
        CheckBox box;

        AppEntry(String label, String pkg, String version, long size, Drawable icon) {
            this.label = label;
            this.pkg = pkg;
            this.version = version;
            this.size = size;
            this.icon = icon;
        }
    }

    private final List<AppEntry> entries = new ArrayList<>();
    private LinearLayout listHost;
    private LinearLayout resultHost;
    private TextView tvLoading;
    private TextView tvStatus;
    private Button btnExport;
    private boolean loading;
    private boolean exporting;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_apk);
        Ui.centerTabletContent(this);

        ((TextView) findViewById(R.id.tvTitle)).setText("APK 提取");
        ((TextView) findViewById(R.id.tvSubtitle)).setText("导出已装应用的安装包，含 split");
        findViewById(R.id.btnBack).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });

        listHost = (LinearLayout) findViewById(R.id.apkListHost);
        resultHost = (LinearLayout) findViewById(R.id.apkResultHost);
        tvLoading = (TextView) findViewById(R.id.tvApkLoading);
        tvStatus = (TextView) findViewById(R.id.tvApkStatus);
        btnExport = (Button) findViewById(R.id.btnApkExport);

        btnExport.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                export();
            }
        });
        findViewById(R.id.btnApkReload).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                loadApps();
            }
        });

        loadApps();
    }

    private void loadApps() {
        if (loading || exporting) return;
        loading = true;
        entries.clear();
        listHost.removeAllViews();
        tvLoading.setVisibility(View.VISIBLE);
        tvLoading.setText("正在读取应用列表…");

        new Thread(new Runnable() {
            @Override
            public void run() {
                final List<AppEntry> found = new ArrayList<>();
                try {
                    PackageManager pm = getPackageManager();
                    Intent main = new Intent(Intent.ACTION_MAIN);
                    main.addCategory(Intent.CATEGORY_LAUNCHER);
                    List<ResolveInfo> list = pm.queryIntentActivities(main, 0);
                    Map<String, AppEntry> seen = new LinkedHashMap<>();
                    for (ResolveInfo ri : list) {
                        if (ri.activityInfo == null) continue;
                        ApplicationInfo ai = ri.activityInfo.applicationInfo;
                        if (ai == null) continue;
                        String pkg = ai.packageName;
                        if (seen.containsKey(pkg)) continue;
                        String label;
                        try {
                            label = ai.loadLabel(pm).toString();
                        } catch (Exception e) {
                            label = pkg;
                        }
                        String version = "";
                        try {
                            version = pm.getPackageInfo(pkg, 0).versionName;
                        } catch (Exception ignored) {}
                        List<String> paths = new ArrayList<>();
                        long size = 0;
                        if (!TextUtils.isEmpty(ai.sourceDir)) {
                            paths.add(ai.sourceDir);
                            size += new File(ai.sourceDir).length();
                        }
                        String[] splits = ai.splitSourceDirs;
                        if (splits != null) {
                            for (String s : splits) {
                                if (TextUtils.isEmpty(s)) continue;
                                paths.add(s);
                                size += new File(s).length();
                            }
                        }
                        Drawable icon = null;
                        try {
                            icon = ai.loadIcon(pm);
                        } catch (Exception ignored) {}
                        AppEntry e = new AppEntry(label == null ? pkg : label, pkg,
                                version == null ? "" : version, size, icon);
                        e.paths.addAll(paths);
                        seen.put(pkg, e);
                        found.add(e);
                    }
                    final Collator coll = Collator.getInstance(Locale.CHINA);
                    Collections.sort(found, new Comparator<AppEntry>() {
                        @Override
                        public int compare(AppEntry a, AppEntry b) {
                            return coll.compare(a.label, b.label);
                        }
                    });
                } catch (Exception ignored) {
                }
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing()) return;
                        loading = false;
                        entries.clear();
                        entries.addAll(found);
                        listHost.removeAllViews();
                        if (entries.isEmpty()) {
                        tvLoading.setVisibility(View.VISIBLE);
                            tvLoading.setText("没读到应用。系统可能限制读取应用列表。");
                            return;
                        }
                        tvLoading.setVisibility(View.GONE);
                        for (AppEntry e : entries) listHost.addView(buildRow(e));
                        tvStatus.setText("共 " + entries.size() + " 个能启动的应用，勾上后点导出。");
                    }
                });
            }
        }).start();
    }

    private View buildRow(final AppEntry e) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackgroundResource(R.drawable.bg_result);
        row.setPadding(Ui.dpi(this, 10), Ui.dpi(this, 9), Ui.dpi(this, 10), Ui.dpi(this, 9));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dpi(this, 8);
        row.setLayoutParams(lp);

        CheckBox box = new CheckBox(this);
        box.setChecked(e.selected);
        box.setClickable(false);
        box.setFocusable(false);
        e.box = box;
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.setMarginEnd(Ui.dpi(this, 4));
        box.setLayoutParams(blp);
        row.addView(box);

        if (e.icon != null) {
            ImageView icon = new ImageView(this);
            icon.setImageDrawable(e.icon);
            icon.setLayoutParams(new LinearLayout.LayoutParams(Ui.dpi(this, 34), Ui.dpi(this, 34)));
            LinearLayout.LayoutParams ilp = (LinearLayout.LayoutParams) icon.getLayoutParams();
            ilp.setMarginEnd(Ui.dpi(this, 10));
            row.addView(icon);
        }

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView name = new TextView(this);
        name.setText(e.label);
        name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        name.setTextColor(getColor(R.color.text_primary));
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        col.addView(name);

        String meta = e.pkg + (TextUtils.isEmpty(e.version) ? "" : " · " + e.version)
                + " · " + Ui.size(e.size);
        if (e.paths.size() > 1) meta += " · " + e.paths.size() + " 个分包";
        TextView sub = new TextView(this);
        sub.setText(meta);
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        sub.setTextColor(getColor(R.color.text_secondary));
        sub.setSingleLine(true);
        sub.setEllipsize(TextUtils.TruncateAt.END);
        col.addView(sub);
        row.addView(col);

        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                e.selected = !e.selected;
                if (e.box != null) e.box.setChecked(e.selected);
                int n = 0;
                for (AppEntry x : entries) if (x.selected) n++;
                tvStatus.setText(n == 0 ? "勾上要导的应用，再点下面的按钮。"
                        : "已选 " + n + " 个应用，点下面导出。");
            }
        });
        return row;
    }

    private void export() {
        if (exporting) return;
        List<AppEntry> sel = new ArrayList<>();
        for (AppEntry e : entries) if (e.selected) sel.add(e);
        if (sel.isEmpty()) {
            Ui.toast(this, "先勾上要导的应用");
            return;
        }
        exporting = true;
        btnExport.setEnabled(false);
        btnExport.setText("正在导出…");
        tvStatus.setText("开始导出 " + sel.size() + " 个应用");

        new Thread(new Runnable() {
            @Override
            public void run() {
                int ok = 0;
                int fail = 0;
                String lastError = null;
                for (int i = 0; i < sel.size(); i++) {
                    final AppEntry e = sel.get(i);
                    final int index = i + 1;
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            if (!isFinishing()) tvStatus.setText("正在导出 " + index + " / " + sel.size() + "：" + e.label);
                        }
                    });
                    for (int p = 0; p < e.paths.size(); p++) {
                        File src = new File(e.paths.get(p));
                        String base = safeName(e.label) + "_" + safeName(e.pkg);
                        if (p > 0) base += "_split" + p;
                        File dst = new File(Ui.outDir(ApkActivity.this), base + ".apk");
                        try {
                            dst = uniqueFile(dst);
                            copyFile(src, dst);
                            ok++;
                            final File out = dst;
                            final String meta = e.pkg + (p == 0 ? "" : " · 第 " + (p + 1) + " 个分包");
                            runOnUiThread(new Runnable() {
                                @Override
                                public void run() {
                                    if (isFinishing()) return;
                                    resultHost.addView(Ui.resultRow(ApkActivity.this, out, meta,
                                            new View.OnClickListener() {
                                                @Override
                                                public void onClick(View v) {
                                                    List<File> one = new ArrayList<>();
                                                    one.add(out);
                                                    Ui.shareFiles(ApkActivity.this, one, out.getName());
                                                }
                                            }));
                                }
                            });
                        } catch (Exception ex) {
                            fail++;
                            lastError = ex.getClass().getSimpleName() + (ex.getMessage() == null ? "" : " " + ex.getMessage());
                        }
                    }
                }
                final int okf = ok;
                final int failf = fail;
                final String err = lastError;
                final int total = sel.size();
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        exporting = false;
                        if (isFinishing()) return;
                        btnExport.setEnabled(true);
                        btnExport.setText("导出选中的 APK");
                        String msg = "导完 " + total + " 个应用：共 " + okf + " 个文件成功";
                        if (failf > 0) {
                            msg += "，" + failf + " 个失败。系统不让读安装包时常见这个结果（Android 11 以后的机型限制更严）。";
                            if (err != null) msg += " 最后一个错误：" + err;
                        }
                        tvStatus.setText(msg);
                    }
                });
            }
        }).start();
    }

    private static String safeName(String s) {
        if (s == null || s.isEmpty()) return "app";
        return s.replaceAll("[\\\\/:*?\"<>|\\s]+", "_");
    }

    private static File uniqueFile(File f) {
        if (!f.exists()) return f;
        String name = f.getName();
        int dot = name.lastIndexOf('.');
        String base = dot < 0 ? name : name.substring(0, dot);
        String ext = dot < 0 ? "" : name.substring(dot);
        for (int i = 2; i < 100; i++) {
            File other = new File(f.getParentFile(), base + " (" + i + ")" + ext);
            if (!other.exists()) return other;
        }
        return f;
    }

    private static void copyFile(File src, File dst) throws Exception {
        FileInputStream in = new FileInputStream(src);
        FileOutputStream out = new FileOutputStream(dst);
        try {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            out.flush();
        } finally {
            try { in.close(); } catch (Exception ignored) {}
            try { out.close(); } catch (Exception ignored) {}
        }
    }

    @Override
    public void onConfigurationChanged(android.content.res.Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        Ui.refreshTabletLayout(this);
    }
}
