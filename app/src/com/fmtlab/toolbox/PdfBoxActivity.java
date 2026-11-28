package com.fmtlab.toolbox;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.fmtlab.toolbox.core.PdfPages;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/** PDF 工具箱：提取页、删页、转方向、瘦身 */
public class PdfBoxActivity extends Activity {

    private static final int REQ_PICK = 11;
    private static final String[] MODES = {"提取页", "删页", "转方向", "瘦身"};
    private static final String[] ANGLES = {"90°", "180°", "270°"};

    private Uri uri;
    private String name = "";
    private byte[] data;
    private int pageCount;
    private TextView tvFile;
    private TextView tvStatus;
    private EditText etRange;
    private TextView tvRangeLabel;
    private LinearLayout angleBox;
    private LinearLayout resultHost;
    private Button btnRun;
    private Ui.Chips modeChips;
    private Ui.Chips angleChips;
    private boolean busy;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_pdfbox);
        Ui.centerTabletContent(this);

        ((TextView) findViewById(R.id.tvTitle)).setText("PDF 工具箱");
        ((TextView) findViewById(R.id.tvSubtitle)).setText("挑页、删页、转个方向、瘦身");
        findViewById(R.id.btnBack).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });

        tvFile = (TextView) findViewById(R.id.tvPdfBoxFile);
        tvStatus = (TextView) findViewById(R.id.tvPdfBoxStatus);
        etRange = (EditText) findViewById(R.id.etPdfBoxRange);
        tvRangeLabel = (TextView) findViewById(R.id.tvPdfBoxRangeLabel);
        angleBox = (LinearLayout) findViewById(R.id.pdfBoxAngle);
        resultHost = (LinearLayout) findViewById(R.id.pdfBoxResult);
        btnRun = (Button) findViewById(R.id.btnPdfBoxRun);

        modeChips = new Ui.Chips(this, (LinearLayout) findViewById(R.id.pdfBoxMode), MODES, 0);
        modeChips.onChange(new Runnable() {
            @Override
            public void run() {
                refreshMode();
            }
        });
        angleChips = new Ui.Chips(this, angleBox, ANGLES, 0);

        findViewById(R.id.btnPdfBoxPick).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (busy) return;
                Picker.launch(PdfBoxActivity.this, REQ_PICK, false);
            }
        });
        btnRun.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                run();
            }
        });
        refreshMode();
    }

    private void refreshMode() {
        int mode = modeChips.selected();
        boolean needRange = mode == 0 || mode == 1;
        tvRangeLabel.setVisibility(needRange ? View.VISIBLE : View.GONE);
        etRange.setVisibility(needRange ? View.VISIBLE : View.GONE);
        angleBox.setVisibility(mode == 2 ? View.VISIBLE : View.GONE);
        etRange.setHint(mode == 1 ? "要删掉的页码，如 2,5-7" : "1-3,5，不填就是全部");
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_PICK || resultCode != RESULT_OK) return;
        Uri u = Picker.firstUri(data);
        if (u == null) return;
        String n = Ui.displayName(this, u);
        if (!"pdf".equals(Ui.ext(n))) {
            Ui.toast(this, "这个不是 PDF：" + n);
            return;
        }
        this.uri = u;
        this.name = n;
        tvFile.setText("正在读取 " + n + "…");
        tvStatus.setText("读取完就能选页码了。");
        loadAsync();
    }

    private void loadAsync() {
        final Uri u = uri;
        new Thread(new Runnable() {
            @Override
            public void run() {
                byte[] bytes = null;
                String error = null;
                try {
                    bytes = readAll(u);
                    PdfPages.count(bytes);
                } catch (Exception e) {
                    error = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                }
                final byte[] b = bytes;
                final String err = error;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing()) return;
                        if (b == null) {
                            tvFile.setText("读不出来：" + (err == null ? "未知原因" : err));
                            data = null;
                            pageCount = 0;
                            return;
                        }
                        data = b;
                        pageCount = PdfPages.count(b);
                        if (pageCount <= 0) {
                            tvFile.setText(name + " · " + Ui.size(b.length) + " · 没解析出页面");
                        } else {
                            tvFile.setText(name + " · " + Ui.size(b.length) + " · 共 " + pageCount + " 页");
                        }
                    }
                });
            }
        }).start();
    }

    private void run() {
        if (busy) return;
        if (data == null || pageCount <= 0) {
            Ui.toast(this, "先选一个能读出页面的 PDF");
            return;
        }
        int mode = modeChips.selected();
        int[] keep;
        int addRotate = 0;
        boolean drop = true;
        String suffix;
        try {
            if (mode == 0) {
                keep = PdfPages.parseRange(etRange.getText().toString(), pageCount);
                suffix = "_提取";
            } else if (mode == 1) {
                int[] rm = PdfPages.parseRange(etRange.getText().toString(), pageCount);
                keep = PdfPages.complement(rm, pageCount);
                if (keep.length == 0) {
                    Ui.toast(this, "不能把所有页都删掉");
                    return;
                }
                suffix = "_删页";
            } else if (mode == 2) {
                keep = null;
                int a = angleChips.selected();
                addRotate = a == 0 ? 90 : (a == 1 ? 180 : 270);
                drop = false;
                suffix = "_转" + addRotate;
            } else {
                keep = null;
                suffix = "_瘦身";
            }
        } catch (Exception e) {
            tvStatus.setText("页码有问题：" + (e.getMessage() == null ? "格式不对" : e.getMessage()));
            return;
        }

        busy = true;
        btnRun.setEnabled(false);
        btnRun.setText("正在处理…");
        tvStatus.setText("正在重写 PDF，页多的时候要等一会儿。");

        final int[] fk = keep;
        final int fr = addRotate;
        final boolean fd = drop;
        final String fs = suffix;
        final byte[] src = data;
        final String srcName = name;
        new Thread(new Runnable() {
            @Override
            public void run() {
                final File out;
                String err = null;
                try {
                    byte[] built = PdfPages.build(src, fk, fr, fd);
                    String base = Ui.baseName(srcName);
                    String fileName = base + fs + ".pdf";
                    File dir = Ui.outDir(PdfBoxActivity.this);
                    File f = new File(dir, fileName);
                    if (f.exists()) {
                        for (int i = 2; i < 1000; i++) {
                            File t = new File(dir, base + fs + "(" + i + ").pdf");
                            if (!t.exists()) { f = t; break; }
                        }
                    }
                    FileOutputStream fos = new FileOutputStream(f);
                    try {
                        fos.write(built);
                        fos.flush();
                    } finally {
                        fos.close();
                    }
                    out = f;
                } catch (Exception e) {
                    err = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                    final String msg = err;
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            if (isFinishing()) return;
                            busy = false;
                            btnRun.setEnabled(true);
                            btnRun.setText("开始处理");
                            tvStatus.setText("没成功：" + msg);
                        }
                    });
                    return;
                }
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing()) return;
                        busy = false;
                        btnRun.setEnabled(true);
                        btnRun.setText("开始处理");
                        tvStatus.setText(done(out.length(), src.length));
                        final File f = out;
                        resultHost.addView(Ui.resultRow(PdfBoxActivity.this, f,
                                fs.replace("_", "") + " · " + Ui.size(f.length()),
                                new View.OnClickListener() {
                                    @Override
                                    public void onClick(View v) {
                                        List<File> one = new ArrayList<>();
                                        one.add(f);
                                        Ui.shareFiles(PdfBoxActivity.this, one, f.getName());
                                    }
                                }));
                    }
                });
            }
        }).start();
    }

    private String done(long after, long before) {
        String head = "处理完了，" + Ui.size(before) + " → " + Ui.size(after);
        if (after < before) {
            return head + "，小了 " + Ui.size(before - after) + "。";
        }
        if (after > before) {
            return head + "，大了 " + Ui.size(after - before) + "（原文件本来就紧凑）。";
        }
        return head + "。";
    }

    private byte[] readAll(Uri u) throws IOException {
        InputStream in = getContentResolver().openInputStream(u);
        if (in == null) throw new IOException("打不开这个文件");
        try {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                bo.write(buf, 0, n);
                if (bo.size() > 256 * 1024 * 1024) throw new IOException("文件超过 256 MB，太大了");
            }
            return bo.toByteArray();
        } finally {
            try { in.close(); } catch (Exception ignored) {}
        }
    }

    @Override
    public void onConfigurationChanged(android.content.res.Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        Ui.refreshTabletLayout(this);
    }
}
