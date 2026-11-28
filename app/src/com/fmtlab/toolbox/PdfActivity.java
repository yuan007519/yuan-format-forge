package com.fmtlab.toolbox;

import android.app.Activity;
import android.content.ClipData;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.pdf.PdfDocument;
import android.graphics.pdf.PdfRenderer;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import com.fmtlab.toolbox.core.PdfExport;
import com.fmtlab.toolbox.core.PdfPages;
import com.fmtlab.toolbox.core.PptxReader;
import com.fmtlab.toolbox.core.PptxWriter;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;

/** PDF 转图片 / 图片合成 PDF / PDF 转 PPTX / PPTX 转 PDF / PDF 转文本 */
public class PdfActivity extends Activity {

    private static final int REQ_PICK_PDF = 41;
    private static final int REQ_PICK_IMG = 42;
    private static final int REQ_TREE = 43;
    private static final int REQ_PICK_PPTX = 44;

    /** 任务状态在进程级仓库里用的 key */
    private static final String KEY = "pdf";

    private static final String[] MODE_LABELS = {"PDF 转图片", "图片 转 PDF", "PDF 转 PPTX", "PPTX 转 PDF", "PDF 转文本", "PDF 页面"};
    private static final String[] PAGE_LABELS = {"提取页", "删页", "转方向", "瘦身"};
    private static final String[] PAGE_ANGLES = {"90°", "180°", "270°"};
    private static final String[] FMT_LABELS = {"PNG", "JPG"};
    private static final String[] SCALE_LABELS = {"标准", "高清", "超清"};
    private static final String[] PAPER_LABELS = {"跟随图片", "A4 竖版", "A4 横版"};

    private TextView tvPdfInfo, tvImgInfo, tvPdfStatus, tvPptxInfo, tvPptxNote, tvRangeLabel;
    private EditText etPageRange;
    private LinearLayout pdfResultHost, cardPdfToImg, cardImgToPdf, cardPptxToPdf, pdfImgOptions, pdfTextOptions;
    private LinearLayout pdfPageOptions, pboAngleBox;
    private ProgressBar pbPdf;
    private Button btnPdfConvert, btnPdfSaveAll;
    private Ui.Chips modeChips, fmtChips, dpiChips, paperChips, pdfTextChips, pboChips, pboAngleChips;
    private static final String[] PDF_TEXT_OUT = {"TXT", "Markdown", "HTML", "DOCX"};

    /** 兼容保留：当前选中的第一个文件，队列执行一律以 Job 传入的 uri/name 为准 */
    private Uri pdfUri;
    private String pdfName = "";
    private Uri pptxUri;
    private String pptxName = "";

    /** 多选后的待处理队列（mode 0/2/3/4 走批量）；mode 1 仍用 pickImages 合成单个 PDF */
    private final List<Uri> pdfSel = new ArrayList<>();
    private final List<String> pdfNames = new ArrayList<>();
    private final List<Uri> pptxSel = new ArrayList<>();
    private final List<String> pptxNames = new ArrayList<>();
    private final List<Uri> pickImages = new ArrayList<>();
    private final List<File> results = new ArrayList<>();

    private QueueUi queueUi;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private ExecutorService exec;

    /** 单个文件处理完后的产出：文件 + 结果行说明 + 给队列行的备注 */
    private static class Out {
        final List<File> files = new ArrayList<File>();
        final List<String> metas = new ArrayList<String>();
        String note = "";
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_pdf);

        // 共享进程级单线程池：批量任务串行，页面重建/销毁都不会把它关掉
        exec = TaskHold.exec();

        ((TextView) findViewById(R.id.tvTitle)).setText("PDF 工具");
        ((TextView) findViewById(R.id.tvSubtitle)).setText("转图片 · 合 PDF · PPTX · 拆页");
        findViewById(R.id.btnBack).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });

        tvPdfInfo = (TextView) findViewById(R.id.tvPdfInfo);
        tvImgInfo = (TextView) findViewById(R.id.tvImgInfo);
        tvPdfStatus = (TextView) findViewById(R.id.tvPdfStatus);
        tvPptxInfo = (TextView) findViewById(R.id.tvPptxInfo);
        tvPptxNote = (TextView) findViewById(R.id.tvPptxNote);
        etPageRange = (EditText) findViewById(R.id.etPageRange);
        tvRangeLabel = (TextView) findViewById(R.id.tvRangeLabel);
        pdfResultHost = (LinearLayout) findViewById(R.id.pdfResultHost);
        cardPdfToImg = (LinearLayout) findViewById(R.id.cardPdfToImg);
        cardImgToPdf = (LinearLayout) findViewById(R.id.cardImgToPdf);
        cardPptxToPdf = (LinearLayout) findViewById(R.id.cardPptxToPdf);
        pdfImgOptions = (LinearLayout) findViewById(R.id.pdfImgOptions);
        pdfTextOptions = (LinearLayout) findViewById(R.id.pdfTextOptions);
        pdfPageOptions = (LinearLayout) findViewById(R.id.pdfPageOptions);
        pboAngleBox = (LinearLayout) findViewById(R.id.pboAngleBox);
        pbPdf = (ProgressBar) findViewById(R.id.pbPdf);
        btnPdfConvert = (Button) findViewById(R.id.btnPdfConvert);
        btnPdfSaveAll = (Button) findViewById(R.id.btnPdfSaveAll);

        modeChips = new Ui.Chips(this, (LinearLayout) findViewById(R.id.modeChips), MODE_LABELS, 0)
                .onChange(new Runnable() {
                    @Override
                    public void run() {
                        syncMode();
                    }
                });
        fmtChips = new Ui.Chips(this, (LinearLayout) findViewById(R.id.pdfFmtChips), FMT_LABELS, 0);
        dpiChips = new Ui.Chips(this, (LinearLayout) findViewById(R.id.dpiChips), SCALE_LABELS, 0);
        paperChips = new Ui.Chips(this, (LinearLayout) findViewById(R.id.paperChips), PAPER_LABELS, 1);
        pdfTextChips = new Ui.Chips(this, (LinearLayout) findViewById(R.id.pdfTextOutChips), PDF_TEXT_OUT, 0);
        pboChips = new Ui.Chips(this, (LinearLayout) findViewById(R.id.pboModeChips), PAGE_LABELS, 0)
                .onChange(new Runnable() {
                    @Override
                    public void run() {
                        refreshPageOp();
                    }
                });
        pboAngleChips = new Ui.Chips(this, (LinearLayout) findViewById(R.id.pboAngleChips), PAGE_ANGLES, 0);

        // 找到「包住所有卡片」的垂直容器、模式选择卡、底部操作卡（XML 里没给这三个加 id，按位置取）
        ViewGroup root = (ViewGroup) findViewById(android.R.id.content);
        // content → ScrollView → 外层垂直 LinearLayout（子 0 为顶栏 include，子 1 为卡片容器 body）
        View sv = root.getChildAt(0);
        if (sv instanceof ViewGroup && ((ViewGroup) sv).getChildCount() > 0) {
            ViewGroup outer = (ViewGroup) ((ViewGroup) sv).getChildAt(0);
            if (outer.getChildCount() > 1 && outer.getChildAt(1) instanceof LinearLayout) {
                body = (LinearLayout) outer.getChildAt(1);
            }
        }
        if (body == null) {
            ViewGroup outer = (ViewGroup) ((ViewGroup) root.getChildAt(0)).getChildAt(0);
            body = (LinearLayout) outer.getChildAt(1);
        }
        cardMode = body.getChildAt(0);
        cardPdfAction = (LinearLayout) body.getChildAt(body.getChildCount() - 1);

        // 队列面板插进操作卡最前面（按钮上方），双栏搬家时会跟着操作卡一起进右栏
        queueUi = new QueueUi(this, cardPdfAction);

        // 先把界面监听挂上，再恢复进程里还在跑/已跑完的任务状态
        TaskHold.attach(KEY, new TaskHold.Listener() {
            @Override
            public void onTaskChanged(String key) {
                renderState();
            }
        });
        restoreState();
        syncMode();

        findViewById(R.id.btnPickPdf).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Picker.launch(PdfActivity.this, REQ_PICK_PDF, true);
            }
        });

        findViewById(R.id.btnPickImagesPdf).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Picker.launch(PdfActivity.this, REQ_PICK_IMG, true);
            }
        });

        findViewById(R.id.btnPickPptx).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Picker.launch(PdfActivity.this, REQ_PICK_PPTX, true);
            }
        });

        btnPdfConvert.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                switch (modeChips.selected()) {
                    case 0: startBatch(0, pdfSel, pdfNames); break;
                    case 1: imagesToPdf(); break;
                    case 2: startBatch(2, pdfSel, pdfNames); break;
                    case 3: startBatch(3, pptxSel, pptxNames); break;
                    case 4: startBatch(4, pdfSel, pdfNames); break;
                    default: startBatch(5, pdfSel, pdfNames); break;
                }
            }
        });

        btnPdfSaveAll.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (results.isEmpty()) {
                    Ui.toast(PdfActivity.this, "还没有可保存的文件");
                    return;
                }
                try {
                    startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), REQ_TREE);
                } catch (Exception e) {
                    Ui.toast(PdfActivity.this, "无法打开文件夹选择器");
                }
            }
        });

        // 平板双栏：左栏选文件 + 选项，右栏进度 / 队列 / 结果；手机保持单列不动
        View[] leftViews = {cardMode, cardPdfToImg, cardPptxToPdf, cardImgToPdf};
        View[] rightViews = {cardPdfAction};
        Ui.twoPane(this, body, leftViews, rightViews);
        Ui.centerTabletContent(this);
    }

    private LinearLayout body;
    private View cardMode;
    private LinearLayout cardPdfAction;

    /** 从进程级仓库恢复：队列、状态文案、结果行、按钮与进度条状态 */
    private void restoreState() {
        TaskHold.State s = TaskHold.peek(KEY);
        if (s == null) {
            renderState();
            return;
        }
        // 恢复模式标签选中项（mode 形如 "pdf:0"）
        int m = modeOf(s.mode);
        if (m >= 0) modeChips.setSelected(m);
        // 把队列里记录的 uri/name 回填到本地已选列表与全局字段，并重画选择区文案
        backfillSelection(s);
        // 结果行静默重画：不再往历史记录里重复写
        results.clear();
        results.addAll(s.results);
        pdfResultHost.removeAllViews();
        for (File f : s.results) addRowQuiet(f);
        renderState();
    }

    /** 按 State.mode 把 jobs 里的 uri/name 回填到对应本地列表；mode 1 回填图片列表 */
    private void backfillSelection(TaskHold.State s) {
        switch (modeOf(s.mode)) {
            case 0: case 2: case 4: case 5:
                pdfSel.clear();
                pdfNames.clear();
                for (TaskHold.Job j : s.jobs) {
                    pdfSel.add(j.uri);
                    pdfNames.add(j.name);
                }
                pdfUri = pdfSel.isEmpty() ? null : pdfSel.get(0);
                pdfName = pdfNames.isEmpty() ? "" : pdfNames.get(0);
                tvPdfInfo.setText(buildPdfInfo(pdfSel, pdfNames));
                break;
            case 3:
                pptxSel.clear();
                pptxNames.clear();
                for (TaskHold.Job j : s.jobs) {
                    pptxSel.add(j.uri);
                    pptxNames.add(j.name);
                }
                pptxUri = pptxSel.isEmpty() ? null : pptxSel.get(0);
                pptxName = pptxNames.isEmpty() ? "" : pptxNames.get(0);
                tvPptxInfo.setText(buildPptxInfo(pptxSel, pptxNames));
                break;
            case 1:
                pickImages.clear();
                for (TaskHold.Job j : s.jobs) {
                    if (j.uri != null) pickImages.add(j.uri);
                }
                tvImgInfo.setText(buildImgInfo());
                break;
            default:
                break;
        }
    }

    /** 解析 State.mode（"pdf:0" → 0），解析不出来返回 -1 */
    private static int modeOf(String mode) {
        if (mode != null && mode.startsWith("pdf:")) {
            try {
                return Integer.parseInt(mode.substring(4));
            } catch (Exception ignored) {}
        }
        return -1;
    }

    /** 按仓库状态重画队列、状态栏、进度条、按钮 */
    private void renderState() {
        TaskHold.State s = TaskHold.peek(KEY);
        if (s == null) {
            queueUi.hide();
            pbPdf.setVisibility(View.GONE);
            btnPdfConvert.setEnabled(true);
            btnPdfSaveAll.setVisibility(results.isEmpty() ? View.GONE : View.VISIBLE);
            return;
        }
        // mode 1 的 jobs 只是已选素材记录，不是批量队列，不画队列行
        if (modeOf(s.mode) == 1) queueUi.hide();
        else queueUi.render(s);
        tvPdfStatus.setText(s.status == null || s.status.isEmpty() ? "转换结果会显示在这里" : s.status);
        pbPdf.setVisibility(s.busy ? View.VISIBLE : View.GONE);
        btnPdfConvert.setEnabled(!s.busy);
        btnPdfSaveAll.setVisibility(s.results.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private void syncMode() {
        int mode = modeChips.selected();
        boolean textMode = mode == 4;
        boolean pageMode = mode == 5;
        cardPdfToImg.setVisibility(mode == 0 || mode == 2 || textMode || pageMode ? View.VISIBLE : View.GONE);
        cardImgToPdf.setVisibility(mode == 1 ? View.VISIBLE : View.GONE);
        cardPptxToPdf.setVisibility(mode == 3 ? View.VISIBLE : View.GONE);
        pdfImgOptions.setVisibility(mode == 0 || mode == 2 ? View.VISIBLE : View.GONE);
        pdfTextOptions.setVisibility(textMode ? View.VISIBLE : View.GONE);
        pdfPageOptions.setVisibility(pageMode ? View.VISIBLE : View.GONE);
        tvPptxNote.setVisibility(mode == 2 ? View.VISIBLE : View.GONE);
        switch (mode) {
            case 0: btnPdfConvert.setText("开始导出图片"); break;
            case 1: btnPdfConvert.setText("开始生成 PDF"); break;
            case 2: btnPdfConvert.setText("开始生成 PPTX"); break;
            case 3: btnPdfConvert.setText("开始生成 PDF"); break;
            case 5: btnPdfConvert.setText("开始处理"); break;
            default: btnPdfConvert.setText("开始抽取文字"); break;
        }
        refreshPageOp();
    }

    /** PDF 页面模式下按子操作调整页码框与角度 chip；别的模式下保持原样 */
    private void refreshPageOp() {
        if (modeChips == null || pboChips == null) return;
        if (modeChips.selected() != 5) {
            tvRangeLabel.setText("页码范围（留空 = 全部）");
            tvRangeLabel.setVisibility(View.VISIBLE);
            etPageRange.setVisibility(View.VISIBLE);
            etPageRange.setHint("例如 1-3,5");
            if (pboAngleBox != null) pboAngleBox.setVisibility(View.GONE);
            return;
        }
        int sub = pboChips.selected();
        boolean needRange = sub == 0 || sub == 1;
        tvRangeLabel.setVisibility(needRange ? View.VISIBLE : View.GONE);
        etPageRange.setVisibility(needRange ? View.VISIBLE : View.GONE);
        tvRangeLabel.setText(sub == 1 ? "要删掉的页码" : "要留下的页码");
        etPageRange.setHint(sub == 1 ? "例如 2,5-7" : "例如 1-3,5，留空就是全部");
        if (pboAngleBox != null) pboAngleBox.setVisibility(sub == 2 ? View.VISIBLE : View.GONE);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null) return;
        if (requestCode == REQ_PICK_PDF) {
            List<Uri> uris = collectUris(data);
            pdfSel.clear();
            pdfNames.clear();
            for (Uri u : uris) {
                pdfSel.add(u);
                pdfNames.add(Ui.displayName(this, u));
            }
            pdfUri = pdfSel.isEmpty() ? null : pdfSel.get(0);
            pdfName = pdfNames.isEmpty() ? "" : pdfNames.get(0);
            // 重新选文件后清掉上一批已结束的队列与结果（任务在跑时不允许新选覆盖）
            TaskHold.State s = TaskHold.peek(KEY);
            if (s == null || !s.busy) {
                results.clear();
                pdfResultHost.removeAllViews();
                queueUi.hide();
                // 选择态也写进仓库，旋转/重建后能回填列表与文案
                recordSelection(modeChips.selected(), pdfSel, pdfNames);
            }
            tvPdfInfo.setText(buildPdfInfo(pdfSel, pdfNames));
        } else if (requestCode == REQ_PICK_PPTX) {
            List<Uri> uris = collectUris(data);
            pptxSel.clear();
            pptxNames.clear();
            for (Uri u : uris) {
                pptxSel.add(u);
                pptxNames.add(Ui.displayName(this, u));
            }
            pptxUri = pptxSel.isEmpty() ? null : pptxSel.get(0);
            pptxName = pptxNames.isEmpty() ? "" : pptxNames.get(0);
            TaskHold.State s = TaskHold.peek(KEY);
            if (s == null || !s.busy) {
                results.clear();
                pdfResultHost.removeAllViews();
                queueUi.hide();
                recordSelection(modeChips.selected(), pptxSel, pptxNames);
            }
            tvPptxInfo.setText(buildPptxInfo(pptxSel, pptxNames));
        } else if (requestCode == REQ_PICK_IMG) {
            pickImages.clear();
            if (data.getClipData() != null) {
                for (int i = 0; i < data.getClipData().getItemCount(); i++) {
                    pickImages.add(data.getClipData().getItemAt(i).getUri());
                }
            } else if (data.getData() != null) {
                pickImages.add(data.getData());
            }
            List<String> imgNames = new ArrayList<>();
            for (Uri u : pickImages) imgNames.add(Ui.displayName(this, u));
            TaskHold.State s = TaskHold.peek(KEY);
            if (s == null || !s.busy) {
                results.clear();
                pdfResultHost.removeAllViews();
                queueUi.hide();
                // mode 1 不进批量循环：jobs 仅记录已选素材，供旋转后恢复
                recordSelection(1, pickImages, imgNames);
            }
            tvImgInfo.setText(buildImgInfo());
        } else if (requestCode == REQ_TREE && data.getData() != null) {
            final Uri tree = data.getData();
            try {
                getContentResolver().takePersistableUriPermission(tree,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            } catch (Exception ignored) {}
            boolean ok = Ui.copyIntoTrees(this, tree, results, "application/octet-stream");
            Ui.toast(this, ok ? "已全部保存到所选文件夹" : "保存失败，换个文件夹试试");
        }
    }

    /** 优先读 ClipData（多选全部 uri），没有再退回单条 getData；选择顺序即队列顺序 */
    private List<Uri> collectUris(Intent data) {
        List<Uri> out = new ArrayList<>();
        ClipData cd = data.getClipData();
        if (cd != null) {
            for (int i = 0; i < cd.getItemCount(); i++) {
                Uri u = cd.getItemAt(i).getUri();
                if (u != null) out.add(u);
            }
        } else if (data.getData() != null) {
            out.add(data.getData());
        }
        return out;
    }

    /** 多选 PDF 的信息文案：已选 N 个：a.pdf、b.pdf（第 1 个 12 页） */
    private String buildPdfInfo(List<Uri> uris, List<String> names) {
        StringBuilder sb = new StringBuilder();
        sb.append("已选 ").append(uris.size()).append(" 个 PDF：");
        appendNames(sb, names);
        if (!uris.isEmpty()) {
            int pages = pageCount(uris.get(0));
            if (pages > 0) sb.append("（第 1 个 ").append(pages).append(" 页）");
            else sb.append("（第 1 个：系统打不开，可能加密或已损坏）");
            String note = Picker.mismatchNote(this, uris.get(0), names.get(0), Picker.PDF);
            if (note != null) sb.append('\n').append(note);
        }
        return sb.toString();
    }

    private String buildPptxInfo(List<Uri> uris, List<String> names) {
        StringBuilder sb = new StringBuilder();
        sb.append("已选 ").append(uris.size()).append(" 个 PPTX：");
        appendNames(sb, names);
        if (!uris.isEmpty() && !"pptx".equals(Ui.ext(names.get(0)))) {
            sb.append('\n').append("扩展名不是 .pptx，仍会按 PPTX 结构尝试解析");
        }
        return sb.toString();
    }

    private void appendNames(StringBuilder sb, List<String> names) {
        int n = Math.min(3, names.size());
        for (int i = 0; i < n; i++) {
            if (i > 0) sb.append("、");
            sb.append(names.get(i));
        }
        if (names.size() > 3) sb.append(" 等");
    }

    /** 把当前已选文件写进任务仓库（mode 1 仅作选择记录，不进批量循环） */
    private void recordSelection(int mode, List<Uri> uris, List<String> names) {
        TaskHold.State s = TaskHold.begin(KEY, "pdf:" + mode);
        for (int i = 0; i < uris.size(); i++) {
            s.jobs.add(new TaskHold.Job(names.get(i), uris.get(i)));
        }
    }

    /** 多选图片的信息文案，与选择回调里的格式一致 */
    private String buildImgInfo() {
        StringBuilder sb = new StringBuilder("已选择 " + pickImages.size() + " 个文件：");
        for (int i = 0; i < Math.min(3, pickImages.size()); i++) {
            if (i > 0) sb.append("、");
            sb.append(Ui.displayName(this, pickImages.get(i)));
        }
        if (pickImages.size() > 3) sb.append(" 等");
        return sb.toString();
    }

    private long sizeOf(Uri uri) {
        try {
            android.database.Cursor c = getContentResolver().query(uri, null, null, null, null);
            if (c != null) {
                try {
                    int idx = c.getColumnIndex(android.provider.OpenableColumns.SIZE);
                    if (idx >= 0 && c.moveToFirst()) return c.getLong(idx);
                } finally {
                    c.close();
                }
            }
        } catch (Exception ignored) {}
        return 0;
    }

    private int pageCount(Uri uri) {
        ParcelFileDescriptor pfd = null;
        PdfRenderer r = null;
        try {
            pfd = getContentResolver().openFileDescriptor(uri, "r");
            if (pfd == null) return 0;
            r = new PdfRenderer(pfd);
            return r.getPageCount();
        } catch (Exception e) {
            return 0;
        } finally {
            try { if (r != null) r.close(); } catch (Exception ignored) {}
            try { if (pfd != null) pfd.close(); } catch (Exception ignored) {}
        }
    }

    private Set<Integer> parsePages(String spec) {
        Set<Integer> set = new HashSet<>();
        if (spec == null || spec.trim().isEmpty()) return set;
        for (String part : spec.split("[,，]")) {
            String p = part.trim();
            if (p.isEmpty()) continue;
            if (p.contains("-")) {
                String[] ab = p.split("-");
                try {
                    int a = Integer.parseInt(ab[0].trim());
                    int b = Integer.parseInt(ab[1].trim());
                    if (a > b) { int t = a; a = b; b = t; }
                    for (int i = a; i <= b; i++) set.add(i);
                } catch (Exception ignored) {}
            } else {
                try { set.add(Integer.parseInt(p)); } catch (Exception ignored) {}
            }
        }
        return set;
    }

    private float renderScale() {
        return dpiChips.selected() == 0 ? 2f : (dpiChips.selected() == 1 ? 3f : 4f);
    }

    /**
     * 批量入口：把每个输入文件当成队列里的一项，在共享单线程池里串行处理。
     * 单项失败只标记该项并记录原因，继续处理后面的文件，整批不中断。
     */
    private void startBatch(final int mode, final List<Uri> uris, final List<String> names) {
        if (uris == null || uris.isEmpty()) {
            Ui.toast(this, mode == 3 ? "请先选择 PPTX 文件" : "请先选择 PDF 文件");
            return;
        }
        final TaskHold.State s = TaskHold.begin(KEY, "pdf:" + mode);
        s.busy = true;
        s.status = "准备处理…";
        for (int i = 0; i < uris.size(); i++) {
            s.jobs.add(new TaskHold.Job(names.get(i), uris.get(i)));
        }

        results.clear();
        pdfResultHost.removeAllViews();
        btnPdfSaveAll.setVisibility(View.GONE);
        queueUi.render(s);
        renderState();

        exec.execute(new Runnable() {
            @Override
            public void run() {
                for (int i = 0; i < s.jobs.size(); i++) {
                    final TaskHold.Job job = s.jobs.get(i);
                    s.cursor = i;
                    job.state = TaskHold.RUN;
                    s.status = "正在处理第 " + (i + 1) + "/" + s.jobs.size() + " 个：" + job.name;
                    TaskHold.notifyChanged(KEY);

                    final Out out = new Out();
                    try {
                        processOne(mode, job.uri, job.name, out);
                        if (out.files.isEmpty()) throw new Exception("没有产出文件");
                        job.state = TaskHold.OK;
                        s.ok++;
                        if (!out.note.isEmpty()) job.note = out.note;
                        job.outputs.addAll(out.files);
                        s.results.addAll(out.files);
                        results.addAll(out.files);
                        handler.post(new Runnable() {
                            @Override
                            public void run() {
                                for (int k = 0; k < out.files.size(); k++) {
                                    addRow(out.files.get(k), out.metas.get(k));
                                }
                            }
                        });
                    } catch (Throwable t) {
                        job.state = TaskHold.FAIL;
                        s.fail++;
                        job.note = shortNote(t);
                    }
                    TaskHold.notifyChanged(KEY);
                }
                s.cursor = -1;
                s.busy = false;
                s.finished = true;
                s.status = "共 " + s.jobs.size() + " 个：成功 " + s.ok + "、失败 " + s.fail;
                TaskHold.notifyChanged(KEY);
            }
        });
    }

    /** 按模式处理单个文件；产出填进 out，失败抛异常由队列统一记录 */
    private void processOne(int mode, Uri uri, String name, Out out) throws Throwable {
        switch (mode) {
            case 0: exportImagesOne(uri, name, out); break;
            case 2: pdfToPptxOne(uri, name, out); break;
            case 3: pptxToPdfOne(uri, name, out); break;
            case 4: pdfToTextOne(uri, name, out); break;
            case 5: pageOpOne(uri, name, out); break;
            default: throw new Exception("暂不支持的转换模式");
        }
    }

    /** 单个 PDF 的页面操作：提取页 / 删页 / 转方向 / 瘦身，原文件不动，另存新文件 */
    private void pageOpOne(final Uri uri, final String name, Out out) throws Throwable {
        final int sub = pboChips.selected();
        final String range = etPageRange.getText().toString();
        final int angleIdx = pboAngleChips.selected();

        byte[] src = readAll(uri);
        int pages = PdfPages.count(src);
        if (pages <= 0) throw new Exception("这个 PDF 读不出页面");

        int[] keep;
        int addRotate = 0;
        boolean drop = true;
        String suffix;
        if (sub == 0) {
            keep = PdfPages.parseRange(range, pages);
            suffix = "_提取";
        } else if (sub == 1) {
            int[] rm = PdfPages.parseRange(range, pages);
            keep = PdfPages.complement(rm, pages);
            if (keep.length == 0) throw new Exception("不能把所有页都删掉");
            suffix = "_删页";
        } else if (sub == 2) {
            keep = null;
            addRotate = angleIdx == 0 ? 90 : (angleIdx == 1 ? 180 : 270);
            drop = false;
            suffix = "_转" + addRotate;
        } else {
            keep = null;
            suffix = "_瘦身";
        }

        handler.post(new Runnable() {
            @Override
            public void run() {
                tvPdfStatus.setText("正在重写 PDF，页多的时候要等一会儿…");
            }
        });
        byte[] built = PdfPages.build(src, keep, addRotate, drop);
        File f = new File(Ui.outDir(this), uniqueName(Ui.baseName(name) + suffix + ".pdf"));
        FileOutputStream fos = new FileOutputStream(f);
        try {
            fos.write(built);
            fos.flush();
        } finally {
            fos.close();
        }
        out.files.add(f);
        out.metas.add(suffix.substring(1) + " · " + pages + " 页");
        out.note = sizeTalk(built.length, src.length);
    }

    /** 体积前后对比的一句话，瘦身变大时如实写明 */
    private static String sizeTalk(long after, long before) {
        if (after < before) return "小了 " + Ui.size(before - after);
        if (after > before) return "大了 " + Ui.size(after - before) + "（原文件本来就紧凑）";
        return "体积没变";
    }

    /** 整份读进内存，超过 256 MB 直接拒 */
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

    /** 单个 PDF → 逐页导出图片 */
    private void exportImagesOne(Uri uri, String name, Out out) throws Exception {
        final int fmt = fmtChips.selected();
        final float scale = renderScale();
        final Set<Integer> want = parsePages(etPageRange.getText().toString());

        ParcelFileDescriptor pfd = null;
        PdfRenderer renderer = null;
        try {
            pfd = getContentResolver().openFileDescriptor(uri, "r");
            if (pfd == null) throw new Exception("无法打开 PDF");
            renderer = new PdfRenderer(pfd);
            int total = renderer.getPageCount();
            final int pageTotal = total;
            for (int i = 0; i < total; i++) {
                final int pageNo = i + 1;
                if (!want.isEmpty() && !want.contains(pageNo)) continue;
                handler.post(new Runnable() {
                    @Override
                    public void run() {
                        tvPdfStatus.setText("正在渲染第 " + pageNo + "/" + pageTotal + " 页…");
                    }
                });
                PdfRenderer.Page page = renderer.openPage(i);
                try {
                    int w = Math.max(1, (int) (page.getWidth() * scale));
                    int h = Math.max(1, (int) (page.getHeight() * scale));
                    Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                    bmp.eraseColor(Color.WHITE);
                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                    String ext = FMT_LABELS[fmt].toLowerCase();
                    File f = new File(Ui.outDir(this),
                            uniqueName(Ui.baseName(name) + "_第" + pageNo + "页." + ext));
                    FileOutputStream fos = new FileOutputStream(f);
                    try {
                        bmp.compress(fmt == 0 ? Bitmap.CompressFormat.PNG : Bitmap.CompressFormat.JPEG, 92, fos);
                        fos.flush();
                    } finally {
                        fos.close();
                    }
                    bmp.recycle();
                    out.files.add(f);
                    out.metas.add("PDF 第 " + pageNo + " 页");
                } finally {
                    page.close();
                }
            }
        } finally {
            try { if (renderer != null) renderer.close(); } catch (Exception ignored) {}
            try { if (pfd != null) pfd.close(); } catch (Exception ignored) {}
        }
    }

    /** 单个 PDF → 图片版 PPTX：每页渲染成 JPEG，写成一个图片版 PPTX */
    private void pdfToPptxOne(Uri uri, String name, Out out) throws Exception {
        final float scale = renderScale();
        final Set<Integer> want = parsePages(etPageRange.getText().toString());

        ParcelFileDescriptor pfd = null;
        PdfRenderer renderer = null;
        try {
            pfd = getContentResolver().openFileDescriptor(uri, "r");
            if (pfd == null) throw new Exception("无法打开 PDF");
            renderer = new PdfRenderer(pfd);
            int total = renderer.getPageCount();
            if (total <= 0) throw new Exception("这个 PDF 没有页面");

            List<byte[]> jpegs = new ArrayList<>();
            int[] wpt = new int[total];
            int[] hpt = new int[total];
            int idx = 0;
            for (int i = 0; i < total; i++) {
                final int pageNo = i + 1;
                wpt[i] = 0;
                hpt[i] = 0;
                if (!want.isEmpty() && !want.contains(pageNo)) continue;
                handler.post(new Runnable() {
                    @Override
                    public void run() {
                        tvPdfStatus.setText("正在渲染第 " + pageNo + "/" + total + " 页…");
                    }
                });
                PdfRenderer.Page page = renderer.openPage(i);
                try {
                    int w = Math.max(1, (int) (page.getWidth() * scale));
                    int h = Math.max(1, (int) (page.getHeight() * scale));
                    Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                    bmp.eraseColor(Color.WHITE);
                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                    ByteArrayOutputStream bo = new ByteArrayOutputStream();
                    bmp.compress(Bitmap.CompressFormat.JPEG, 90, bo);
                    bmp.recycle();
                    jpegs.add(bo.toByteArray());
                    wpt[idx] = page.getWidth();
                    hpt[idx] = page.getHeight();
                    idx++;
                } finally {
                    page.close();
                }
            }
            if (jpegs.isEmpty()) throw new Exception("没有可转换的页面，请检查页码范围");

            handler.post(new Runnable() {
                @Override
                public void run() {
                    tvPdfStatus.setText("正在打包 PPTX（共 " + jpegs.size() + " 页）…");
                }
            });

            File f = new File(Ui.outDir(this), uniqueName(Ui.baseName(name) + ".pptx"));
            PptxWriter.fromImages(f, jpegs, wpt, hpt, Ui.baseName(name));
            out.files.add(f);
            out.metas.add("图片版 PPTX · " + jpegs.size() + " 张幻灯片");
        } finally {
            try { if (renderer != null) renderer.close(); } catch (Exception ignored) {}
            try { if (pfd != null) pfd.close(); } catch (Exception ignored) {}
        }
    }

    /** 单个 PPTX → PDF：有整页图片就还原图片，纯文字就重新排版 */
    private void pptxToPdfOne(Uri uri, String name, Out out) throws Throwable {
        byte[] data = Ui.readBytes(this, uri);
        handler.post(new Runnable() {
            @Override
            public void run() {
                tvPdfStatus.setText("正在解析幻灯片结构…");
            }
        });
        PptxReader.Deck deck = PptxReader.read(data);
        handler.post(new Runnable() {
            @Override
            public void run() {
                tvPdfStatus.setText("正在排版成 PDF（共 " + deck.slides.size() + " 页幻灯片）…");
            }
        });
        File f = new File(Ui.outDir(this), uniqueName(Ui.baseName(name) + ".pdf"));
        int pages = PdfExport.slidesToPdf(f, deck);
        out.files.add(f);
        out.metas.add(deck.slides.size() + " 页幻灯片 → " + pages + " 页 PDF");
    }

    /** 单个 PDF → TXT / Markdown / HTML / DOCX：抽文字层，不还原版式 */
    private void pdfToTextOne(Uri uri, String name, Out out) throws Throwable {
        final String label = pdfTextChips.label();
        final String outExt;
        if ("Markdown".equals(label)) outExt = "md";
        else if ("HTML".equals(label)) outExt = "html";
        else if ("DOCX".equals(label)) outExt = "docx";
        else outExt = "txt";

        byte[] data = Ui.readBytes(this, uri);
        com.fmtlab.toolbox.core.PdfText.Extracted info = null;
        try {
            info = com.fmtlab.toolbox.core.PdfText.extractInfo(data);
        } catch (Exception e) {
            // 没有文字层的扫描件：DOCX 仍然可以走图片版，其它格式才算失败
            if (!"docx".equals(outExt)) throw e;
        }
        final String text = info == null ? "" : info.text;
        final boolean imageWord = "docx".equals(outExt) && (info == null || !info.reliable());
        final File f;
        final int chars = text.length();
        final int pages;
        final String note;
        final String meta;
        if (imageWord) {
            f = new File(Ui.outDir(this), uniqueName(Ui.baseName(name) + "_图片版.docx"));
            File[] rendered = renderPagePngs(uri, 2.0f);
            List<File> files = new ArrayList<File>();
            List<int[]> sizes = new ArrayList<int[]>();
            for (File p : rendered) {
                Bitmap bm = BitmapFactory.decodeFile(p.getAbsolutePath());
                if (bm == null) continue;
                sizes.add(new int[]{bm.getWidth(), bm.getHeight()});
                files.add(p);
                bm.recycle();
            }
            if (files.isEmpty()) throw new Exception("无法渲染这个 PDF 的页面");
            com.fmtlab.toolbox.core.DocxWriter.writeImages(f, files, sizes, Ui.baseName(name));
            pages = files.size();
            note = info == null
                    ? "这个 PDF 没有文字层（扫描件），已按页嵌图导出，文字不可编辑"
                    : "字体缺少 Unicode 映射，已按页嵌图导出，文字不可编辑";
            meta = "DOCX 图片版 · " + pages + " 页";
        } else if ("docx".equals(outExt)) {
            File layout = null;
            int layoutPages = 0;
            try {
                List<com.fmtlab.toolbox.core.PdfLayout.PageEl> model =
                        com.fmtlab.toolbox.core.PdfLayout.read(data);
                if (!model.isEmpty()) {
                    layout = new File(Ui.outDir(this),
                            uniqueName(Ui.baseName(name) + "_版式.docx"));
                    com.fmtlab.toolbox.core.DocxWriter.writeLayout(layout, model, Ui.baseName(name));
                    layoutPages = model.size();
                }
            } catch (Throwable ignored) {
                layout = null;
            }
            if (layout != null && layout.length() > 0) {
                f = layout;
                pages = layoutPages;
                note = "已按 PDF 原始坐标还原文字、图片与表格，文字可编辑";
                meta = "DOCX 版式 · " + pages + " 页";
            } else {
                f = new File(Ui.outDir(this), uniqueName(Ui.baseName(name) + "_文本.docx"));
                note = com.fmtlab.toolbox.core.DocMatrix.write(
                        text.getBytes(java.nio.charset.Charset.forName("UTF-8")),
                        "txt", name, label, f)
                        + (info.reliable() ? "" : "；注意：字体缺少 Unicode 映射，部分文字可能不可读");
                pages = info.pages;
                meta = label + " · 抽取 " + chars + " 字符";
            }
        } else {
            f = new File(Ui.outDir(this), uniqueName(Ui.baseName(name) + "_文本." + outExt));
            note = com.fmtlab.toolbox.core.DocMatrix.write(
                    text.getBytes(java.nio.charset.Charset.forName("UTF-8")),
                    "txt", name, label, f)
                    + (info.reliable() ? "" : "；注意：字体缺少 Unicode 映射，部分文字可能不可读");
            pages = info.pages;
            meta = label + " · 抽取 " + chars + " 字符";
        }
        if (!f.exists() || f.length() == 0) throw new Exception("写出失败");
        out.files.add(f);
        out.metas.add(meta);
        out.note = note;
    }

    /** 把所有页渲染成缓存目录里的 PNG，供图片版 Word 使用 */
    private File[] renderPagePngs(Uri uri, float scale) throws Exception {
        ParcelFileDescriptor pfd = null;
        PdfRenderer renderer = null;
        try {
            pfd = getContentResolver().openFileDescriptor(uri, "r");
            if (pfd == null) throw new Exception("无法打开 PDF");
            renderer = new PdfRenderer(pfd);
            int total = renderer.getPageCount();
            File dir = new File(getCacheDir(), "pdfword");
            dir.mkdirs();
            File[] old = dir.listFiles();
            if (old != null) {
                for (File f : old) f.delete();
            }
            List<File> outs = new ArrayList<File>();
            for (int i = 0; i < total; i++) {
                PdfRenderer.Page page = renderer.openPage(i);
                try {
                    int w = Math.max(1, (int) (page.getWidth() * scale));
                    int h = Math.max(1, (int) (page.getHeight() * scale));
                    Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                    bmp.eraseColor(Color.WHITE);
                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                    File f = new File(dir, "page" + (i + 1) + ".png");
                    FileOutputStream fos = new FileOutputStream(f);
                    try {
                        bmp.compress(Bitmap.CompressFormat.PNG, 100, fos);
                        fos.flush();
                    } finally {
                        fos.close();
                    }
                    bmp.recycle();
                    outs.add(f);
                } finally {
                    page.close();
                }
            }
            return outs.toArray(new File[0]);
        } finally {
            if (renderer != null) {
                try { renderer.close(); } catch (Exception ignored) {}
            }
            if (pfd != null) {
                try { pfd.close(); } catch (Exception ignored) {}
            }
        }
    }

    /** 图片合成单个 PDF：本身就是多选合一，不进批量队列，行为保持原样 */
    private void imagesToPdf() {
        if (pickImages.isEmpty()) {
            Ui.toast(this, "请先选择图片");
            return;
        }
        // mode 1 不进批量循环：jobs 仅记录已选素材，状态用于恢复按钮/进度条与结果
        final TaskHold.State st = TaskHold.begin(KEY, "pdf:1");
        st.busy = true;
        for (Uri u : pickImages) st.jobs.add(new TaskHold.Job(Ui.displayName(this, u), u));
        final int paper = paperChips.selected();
        results.clear();
        pdfResultHost.removeAllViews();
        btnPdfSaveAll.setVisibility(View.GONE);
        pbPdf.setVisibility(View.VISIBLE);
        tvPdfStatus.setText("准备合成…");

        exec.execute(new Runnable() {
            @Override
            public void run() {
                PdfDocument doc = new PdfDocument();
                int ok = 0;
                try {
                    for (int i = 0; i < pickImages.size(); i++) {
                        final int idx = i + 1;
                        handler.post(new Runnable() {
                            @Override
                            public void run() {
                                tvPdfStatus.setText("正在处理第 " + idx + "/" + pickImages.size() + " 张…");
                            }
                        });
                        Bitmap bmp = decode(pickImages.get(i));
                        if (bmp == null) continue;
                        try {
                            int pw, ph;
                            if (paper == 0) {
                                pw = (int) (bmp.getWidth() * 0.75);
                                ph = (int) (bmp.getHeight() * 0.75);
                            } else if (paper == 1) {
                                pw = 595; ph = 842;
                            } else {
                                pw = 842; ph = 595;
                            }
                            PdfDocument.PageInfo info = new PdfDocument.PageInfo.Builder(pw, ph, idx).create();
                            PdfDocument.Page page = doc.startPage(info);
                            android.graphics.Canvas canvas = page.getCanvas();
                            canvas.drawColor(Color.WHITE);
                            Rect src = new Rect(0, 0, bmp.getWidth(), bmp.getHeight());
                            Rect dst;
                            if (paper == 0) {
                                dst = new Rect(0, 0, pw, ph);
                            } else {
                                int margin = 24;
                                int availW = pw - margin * 2;
                                int availH = ph - margin * 2;
                                double s = Math.min((double) availW / bmp.getWidth(), (double) availH / bmp.getHeight());
                                int dw = (int) (bmp.getWidth() * s);
                                int dh = (int) (bmp.getHeight() * s);
                                int left = (pw - dw) / 2;
                                int top = (ph - dh) / 2;
                                dst = new Rect(left, top, left + dw, top + dh);
                            }
                            Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
                            canvas.drawBitmap(bmp, src, dst, paint);
                            doc.finishPage(page);
                            ok++;
                        } finally {
                            bmp.recycle();
                        }
                    }
                    String name = uniqueName("合并文档_" + new java.text.SimpleDateFormat("yyyyMMdd_HHmmss",
                            java.util.Locale.US).format(new java.util.Date()) + ".pdf");
                    File out = new File(Ui.outDir(PdfActivity.this), name);
                    FileOutputStream fos = new FileOutputStream(out);
                    try {
                        doc.writeTo(fos);
                        fos.flush();
                    } finally {
                        fos.close();
                    }
                    results.add(out);
                    st.results.add(out);
                    final File fout = out;
                    final int pages = ok;
                    handler.post(new Runnable() {
                        @Override
                        public void run() {
                            addRow(fout, pages + " 页 · " + Ui.size(fout.length()));
                        }
                    });
                } catch (final Exception e) {
                    handler.post(new Runnable() {
                        @Override
                        public void run() {
                            tvPdfStatus.setText("合成失败：" + (e.getMessage() == null ? e.toString() : e.getMessage()));
                        }
                    });
                } finally {
                    doc.close();
                }
                final int done = ok;
                handler.post(new Runnable() {
                    @Override
                    public void run() {
                        pbPdf.setVisibility(View.GONE);
                        if (done > 0) {
                            tvPdfStatus.setText("完成：已生成 " + done + " 页的 PDF");
                            btnPdfSaveAll.setVisibility(View.VISIBLE);
                        } else {
                            tvPdfStatus.setText("合成失败，请检查图片格式");
                        }
                    }
                });
                // 同步仓库状态：结束处理、回写结果，通知界面刷新
                st.busy = false;
                st.finished = true;
                st.status = done > 0 ? "完成：已生成 " + done + " 页的 PDF" : "合成失败，请检查图片格式";
                TaskHold.notifyChanged(KEY);
            }
        });
    }

    private Bitmap decode(Uri uri) {
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            InputStream in = getContentResolver().openInputStream(uri);
            try {
                BitmapFactory.decodeStream(in, null, o);
            } finally {
                in.close();
            }
            int sample = 1;
            while (Math.max(o.outWidth, o.outHeight) / (sample * 2) > 2400) sample *= 2;
            BitmapFactory.Options o2 = new BitmapFactory.Options();
            o2.inSampleSize = sample;
            InputStream in2 = getContentResolver().openInputStream(uri);
            try {
                return BitmapFactory.decodeStream(in2, null, o2);
            } finally {
                in2.close();
            }
        } catch (Exception e) {
            return null;
        }
    }

    private String uniqueName(String name) {
        File dir = Ui.outDir(this);
        if (!new File(dir, name).exists()) return name;
        String base = Ui.baseName(name);
        String ext = Ui.ext(name);
        for (int i = 2; i < 1000; i++) {
            String n = base + "(" + i + ")." + ext;
            if (!new File(dir, n).exists()) return n;
        }
        return base + "_" + System.currentTimeMillis() + "." + ext;
    }

    private View.OnClickListener shareListener(final File f) {
        return new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                List<File> one = new ArrayList<>();
                one.add(f);
                Ui.shareFiles(PdfActivity.this, one, "PDF 工具输出");
            }
        };
    }

    private void addRow(final File f, String meta) {
        pdfResultHost.addView(Ui.resultRow(this, f, meta + " · " + Ui.size(f.length()), shareListener(f)));
    }

    /** 恢复界面时用的静默结果行：不再重复写历史记录 */
    private void addRowQuiet(final File f) {
        pdfResultHost.addView(Ui.resultRowQuiet(this, f, Ui.size(f.length()), shareListener(f)));
    }

    /** 失败原因截断到 40 字，避免队列行被长异常信息撑爆 */
    private static String shortNote(Throwable e) {
        String m = e.getMessage();
        if (m == null || m.isEmpty()) m = e.getClass().getSimpleName();
        return m.length() > 40 ? m.substring(0, 40) : m;
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        // 共享单线程池不能 shutdownNow，否则会杀掉别的页面正在跑的任务；状态留在 TaskHold 里
        TaskHold.detach(KEY);
        handler.removeCallbacksAndMessages(null);
    }

    @Override
    public void onConfigurationChanged(android.content.res.Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        // 1.6.1：旋转不再重建页面，这里只把平板居中列的宽度按新屏幕重算一次
        Ui.refreshTabletLayout(this);
    }
}
