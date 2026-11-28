package com.fmtlab.toolbox.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * 把 PDF 页里零散的文字块收成行、再把相邻行并成段。
 *
 * 说明：原来一个词块一个文本框，转成 Word 以后满页都是碎框，复制出来一行一段。
 * 这里只做两件不改变阅读顺序的事：同一行合成一行、行距正常的连续行并成一段；
 * 分栏页先按栏切开再排，跨表格线、字号突变的地方一律不合并，宁可不合，不要合错。
 */
public final class PdfFlow {

    private PdfFlow() {}

    /** 行距上限：超过这个倍数认为是两段 */
    private static final float LINE_GAP_MAX = 0.9f;
    /** 行距下限：小于这个倍数认为是同一行的上下标或压字 */
    private static final float LINE_GAP_MIN = 0.05f;

    private static final Comparator<PdfLayout.TextEl> READ_ORDER = new Comparator<PdfLayout.TextEl>() {
        @Override
        public int compare(PdfLayout.TextEl a, PdfLayout.TextEl b) {
            if (Math.abs(a.y - b.y) > 2) return a.y < b.y ? -1 : 1;
            return a.x < b.x ? -1 : (a.x > b.x ? 1 : 0);
        }
    };

    public static void reflow(List<PdfLayout.PageEl> pages) {
        for (PdfLayout.PageEl page : pages) {
            try {
                List<PdfLayout.TextEl> merged = new ArrayList<PdfLayout.TextEl>();
                for (List<PdfLayout.TextEl> group : split(page)) {
                    Collections.sort(group, READ_ORDER);
                    merged.addAll(collect(page, group));
                }
                page.texts.clear();
                page.texts.addAll(merged);
            } catch (Exception ignored) {
                // 收行出问题就保持原样，不要影响转换本身
            }
        }
    }

    // ---------------------------------------------------------------- 分栏

    /** 先按纵向空白带切栏，每栏内部再各自成行成段 */
    private static List<List<PdfLayout.TextEl>> split(PdfLayout.PageEl page) {
        List<PdfLayout.TextEl> all = new ArrayList<PdfLayout.TextEl>(page.texts);
        Collections.sort(all, READ_ORDER);
        List<List<PdfLayout.TextEl>> groups = new ArrayList<List<PdfLayout.TextEl>>();
        List<float[]> bands = columns(all, page.w, page.h);
        if (bands.size() <= 1) {
            groups.add(all);
            return groups;
        }
        for (float[] b : bands) {
            List<PdfLayout.TextEl> g = new ArrayList<PdfLayout.TextEl>();
            for (PdfLayout.TextEl t : all) {
                if (t.x >= b[0] - 1 && t.x < b[1]) g.add(t);
            }
            if (!g.isEmpty()) groups.add(g);
        }
        return groups;
    }

    /** 找出纵向空白带，切出栏。找不到就返回整页一条 */
    private static List<float[]> columns(List<PdfLayout.TextEl> texts, float pageW, float pageH) {
        List<float[]> bands = new ArrayList<float[]>();
        bands.add(new float[]{0, pageW});
        if (texts.size() < 12) return bands;

        List<float[]> spans = new ArrayList<float[]>();
        for (PdfLayout.TextEl t : texts) {
            float est = estimateWidth(t.text, t.size);
            float right = t.width > 0 ? Math.min(t.x + t.width, t.x + Math.max(est, t.size)) : t.x + est;
            spans.add(new float[]{t.x, Math.max(t.x + 1, right)});
        }
        Collections.sort(spans, new Comparator<float[]>() {
            @Override
            public int compare(float[] a, float[] b) {
                return a[0] < b[0] ? -1 : (a[0] > b[0] ? 1 : 0);
            }
        });
        List<float[]> union = new ArrayList<float[]>();
        for (float[] s : spans) {
            if (union.isEmpty()) {
                union.add(new float[]{s[0], s[1]});
                continue;
            }
            float[] last = union.get(union.size() - 1);
            if (s[0] <= last[1] + 3) {
                if (s[1] > last[1]) last[1] = s[1];
            } else {
                union.add(new float[]{s[0], s[1]});
            }
        }
        if (union.size() < 2) return bands;

        float minGap = pageW * 0.03f;
        float left = union.get(0)[0], right = union.get(union.size() - 1)[1];
        List<Float> cuts = new ArrayList<Float>();
        for (int i = 1; i < union.size(); i++) {
            float gap = union.get(i)[0] - union.get(i - 1)[1];
            if (gap >= minGap) cuts.add((union.get(i)[0] + union.get(i - 1)[1]) / 2f);
        }
        if (cuts.isEmpty()) return bands;

        List<float[]> outBands = new ArrayList<float[]>();
        float start = left;
        for (Float c : cuts) {
            outBands.add(new float[]{start, c});
            start = c;
        }
        outBands.add(new float[]{start, right + 1});

        // 每一栏都要有足够内容，并且两栏在竖向上真的并排，才当分栏；
        // 只是一行被拉开一段距离的（比如中英文混排），不算
        List<float[]> ok = new ArrayList<float[]>();
        float total = texts.size();
        for (float[] b : outBands) {
            int n = 0;
            float lo = Float.MAX_VALUE, hi = -1;
            for (PdfLayout.TextEl t : texts) {
                if (t.x >= b[0] && t.x < b[1]) {
                    n++;
                    lo = Math.min(lo, t.y);
                    hi = Math.max(hi, t.y + t.size * 1.4f);
                }
            }
            if (n >= total * 0.15f) ok.add(new float[]{b[0], b[1], lo, hi});
        }
        if (ok.size() < 2) return bands;
        boolean overlap = false;
        for (int i = 0; i < ok.size() && !overlap; i++) {
            for (int j = i + 1; j < ok.size(); j++) {
                float lo = Math.max(ok.get(i)[2], ok.get(j)[2]);
                float hi = Math.min(ok.get(i)[3], ok.get(j)[3]);
                if (hi - lo >= pageH * 0.15f) {
                    overlap = true;
                    break;
                }
            }
        }
        if (!overlap) return bands;
        List<float[]> flat = new ArrayList<float[]>();
        for (float[] b : ok) flat.add(new float[]{b[0], b[1]});
        return flat;
    }

    /** 文字块大概占多宽：渲染估的宽和按字数估的宽，取小的那个，防止把空隙算太窄 */
    private static float blockWidth(PdfLayout.TextEl t) {
        float est = estimateWidth(t.text, t.size);
        return t.width > 0 ? Math.min(t.width, Math.max(est, t.size)) : Math.max(est, t.size * 0.5f);
    }

    /** 粗估一行文字占多宽：西文按半个字宽，其他按一个字宽 */
    private static float estimateWidth(String s, float size) {
        if (s == null) return size;
        float w = 0;
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch == '\n') continue;
            w += (ch < 128 ? 0.55f : 1f) * size;
        }
        return w;
    }

    // ---------------------------------------------------------------- 收行 + 并段

    private static final class Line {
        float x, y, right;
        float size;
        String text;
        String font;
        String color;
        int lastLen = 1;
        boolean bold, italic;
    }

    private static List<PdfLayout.TextEl> collect(PdfLayout.PageEl page, List<PdfLayout.TextEl> ordered) {
        List<Line> lines = new ArrayList<Line>();

        for (PdfLayout.TextEl t : ordered) {
            if (t.text == null || t.text.trim().isEmpty()) continue;
            Line line = null;
            for (Line l : lines) {
                float tol = Math.max(2f, Math.min(l.size, t.size) * 0.6f);
                if (Math.abs(l.y - t.y) <= tol) {
                    line = l;
                    break;
                }
            }
            if (line == null) {
                line = new Line();
                line.y = t.y;
                line.size = t.size;
                line.x = t.x;
                line.right = t.x + blockWidth(t);
                line.text = t.text;
                line.font = t.font;
                line.color = t.color;
                line.bold = t.bold;
                line.italic = t.italic;
                lines.add(line);
            } else {
                float gap = t.x - line.right;
                // 单字块之间那点缝是字间距，不是空格：只有明显断层才补空格
                boolean single = t.text.trim().length() <= 1 || line.lastLen <= 1;
                float th = single ? 1.0f : 0.32f;
                if (gap > Math.min(line.size, t.size) * th && !line.text.endsWith(" ")) line.text += " ";
                line.text += t.text;
                line.lastLen = t.text.trim().length();
                line.right = Math.max(line.right, t.x + blockWidth(t));
                line.x = Math.min(line.x, t.x);
                if (t.size > line.size) line.size = t.size;
            }
        }
        Collections.sort(lines, new Comparator<Line>() {
            @Override
            public int compare(Line a, Line b) {
                return a.y < b.y ? -1 : (a.y > b.y ? 1 : 0);
            }
        });

        List<PdfLayout.TextEl> out = new ArrayList<PdfLayout.TextEl>();
        Line cur = null;
        StringBuilder buf = new StringBuilder();
        int count = 0;
        float maxRight = 0;
        float lastY = 0;
        for (Line l : lines) {
            if (!crossed(page, l)) {
                if (cur == null) {
                    cur = l;
                    lastY = l.y;
                    buf.setLength(0);
                    buf.append(l.text.trim());
                    maxRight = l.right;
                    count = 1;
                    continue;
                }
                float dy = l.y - lastY;
                float base = Math.max(cur.size, l.size);
                boolean sameSize = Math.abs(cur.size - l.size) <= base * 0.22f;
                boolean indented = Math.abs(l.x - cur.x) <= base * 1.6f;
                if (sameSize && indented && dy > base * LINE_GAP_MIN && dy <= base * (1f + LINE_GAP_MAX) && count < 40) {
                    buf.append('\n').append(l.text.trim());
                    maxRight = Math.max(maxRight, l.right);
                    lastY = l.y;
                    count++;
                    continue;
                }
                out.add(cut(cur, buf.toString(), count, maxRight));
                cur = l;
                lastY = l.y;
                buf.setLength(0);
                buf.append(l.text.trim());
                maxRight = l.right;
                count = 1;
            } else {
                if (cur != null) {
                    out.add(cut(cur, buf.toString(), count, maxRight));
                    cur = null;
                    buf.setLength(0);
                    count = 0;
                }
                PdfLayout.TextEl single = new PdfLayout.TextEl();
                single.x = l.x;
                single.y = l.y;
                single.width = Math.max(1, l.right - l.x);
                single.size = l.size;
                single.text = l.text.trim();
                single.font = l.font;
                single.color = l.color;
                single.bold = l.bold;
                single.italic = l.italic;
                single.lines = 1;
                out.add(single);
            }
        }
        if (cur != null) out.add(cut(cur, buf.toString(), count, maxRight));
        return out;
    }

    private static PdfLayout.TextEl cut(Line first, String text, int count, float maxRight) {
        PdfLayout.TextEl t = new PdfLayout.TextEl();
        t.x = first.x;
        t.y = first.y;
        t.size = first.size;
        t.font = first.font;
        t.color = first.color;
        t.bold = first.bold;
        t.italic = first.italic;
        t.lines = Math.max(1, count);
        t.text = text;
        t.width = Math.max(1, maxRight - first.x);
        return t;
    }

    /** 一行是否被竖线从中间切断：只有线落在行内部才算，行首的装饰线不算 */
    private static boolean crossed(PdfLayout.PageEl page, Line line) {
        if (page.shapes.isEmpty()) return false;
        float from = line.x + Math.max(6f, line.size * 1.5f);
        float to = line.right - 2f;
        if (to <= from) return false;
        for (PdfLayout.ShapeEl s : page.shapes) {
            if (s.w <= 0 || s.h <= 0) continue;
            boolean vertical = s.w <= 2.5f && s.h > line.size * 1.5f;
            if (!vertical) continue;
            float sx = s.x;
            if (sx > from && sx < to) return true;
        }
        return false;
    }
}
