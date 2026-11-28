package com.fmtlab.toolbox.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * 从页面里认出由横竖线围起来的表格，把格子里的文字按位置归位。
 *
 * 只认“横竖线都成行成列”的那种规整表格：线太少、线长不够、格子太碎的一概不碰，
 * 认不出来就让原来的输出方式照常走，不猜。
 */
public final class PdfTable {

    private PdfTable() {}

    public static final class Table {
        public float x, y, w, h;
        public float[] xs;   // 竖向边界，长度 = 列数 + 1
        public float[] ys;   // 横向边界，长度 = 行数 + 1
        public List<List<String>> cells = new ArrayList<List<String>>();  // 按行存放，每格是若干行文字
        public float size = 9f;

        public int cols() { return Math.max(0, xs.length - 1); }

        public int rows() { return Math.max(0, ys.length - 1); }

        public List<String> cell(int r, int c) {
            int i = r * cols() + c;
            return i >= 0 && i < cells.size() ? cells.get(i) : new ArrayList<String>();
        }
    }

    /** 就地拆分：认出的表格文字和线从页面里拿出来，放进 page.tables */
    public static void extract(PdfLayout.PageEl page) {
        List<PdfLayout.ShapeEl> hs = new ArrayList<PdfLayout.ShapeEl>();
        List<PdfLayout.ShapeEl> vs = new ArrayList<PdfLayout.ShapeEl>();
        for (PdfLayout.ShapeEl s : page.shapes) {
            if (s.w >= 12 && s.h <= 2.6f) hs.add(s);
            else if (s.h >= 12 && s.w <= 2.6f) vs.add(s);
        }
        if (hs.size() < 2 || vs.size() < 2) return;

        float[] xb = edges(vs, true);
        float[] yb = edges(hs, false);
        if (xb == null || yb == null) return;

        float left = xb[0], right = xb[xb.length - 1];
        float top = yb[0], bottom = yb[yb.length - 1];
        if (right - left < 24 || bottom - top < 24) return;

        // 线要基本连成整张表，不能只是零散几条
        if (!covered(hs, left, right, true, 0.55f)) return;
        if (!covered(vs, top, bottom, false, 0.45f)) return;

        Table t = new Table();
        t.x = left;
        t.y = top;
        t.w = right - left;
        t.h = bottom - top;
        t.xs = xb;
        t.ys = yb;
        int cols = t.cols(), rows = t.rows();
        if (cols <= 0 || rows <= 0 || cols > 24 || rows > 80) return;
        if ((long) cols * rows > 1200) return;

        for (int i = 0; i < rows * cols; i++) t.cells.add(new ArrayList<String>());

        List<PdfLayout.TextEl> keep = new ArrayList<PdfLayout.TextEl>();
        for (PdfLayout.TextEl e : page.texts) {
            float cx = e.x + Math.max(1, e.width) / 2f;
            float cy = e.y + e.size * 0.6f;
            if (cx < left - 1 || cx > right + 1 || cy < top - 1 || cy > bottom + 1) {
                keep.add(e);
                continue;
            }
            int c = index(xb, cx);
            int r = index(yb, cy);
            if (r < 0 || c < 0) {
                keep.add(e);
                continue;
            }
            List<String> cell = t.cells.get(r * cols + c);
            for (String line : e.text.split("\n")) {
                String v = line.trim();
                if (v.isEmpty()) continue;
                cell.add(v);
                if (t.size <= 0 || e.size > t.size) t.size = Math.min(11f, e.size);
            }
        }
        page.texts.clear();
        page.texts.addAll(keep);

        for (PdfLayout.ShapeEl s : hs) page.shapes.remove(s);
        for (PdfLayout.ShapeEl s : vs) page.shapes.remove(s);
        page.tables.add(t);
    }

    /** 把线聚成边界；不成规矩就返回 null */
    private static float[] edges(List<PdfLayout.ShapeEl> lines, boolean vertical) {
        List<Float> vals = new ArrayList<Float>();
        for (PdfLayout.ShapeEl s : lines) {
            vals.add(vertical ? s.x + s.w / 2f : s.y + s.h / 2f);
        }
        Collections.sort(vals);
        List<Float> merged = new ArrayList<Float>();
        for (Float v : vals) {
            if (merged.isEmpty()) {
                merged.add(v);
            } else {
                float last = merged.get(merged.size() - 1);
                if (v - last <= 3f) continue;
                merged.add(v);
            }
        }
        if (merged.size() < 2) return null;
        float[] out = new float[merged.size()];
        for (int i = 0; i < out.length; i++) out[i] = merged.get(i);
        return out;
    }

    /** 这个点落在哪一格（按边界二分），越界返回 -1 */
    private static int index(float[] edges, float v) {
        if (v < edges[0] + 1 || v > edges[edges.length - 1] - 1) return -1;
        for (int i = 0; i < edges.length - 1; i++) {
            if (v >= edges[i] && v < edges[i + 1]) return i;
        }
        return -1;
    }

    /** 线是否基本铺满整张表，避免把零散的装饰线当表格 */
    private static boolean covered(List<PdfLayout.ShapeEl> lines, float from, float to,
                                   boolean horizontal, float minRatio) {
        List<float[]> spans = new ArrayList<float[]>();
        for (PdfLayout.ShapeEl s : lines) {
            if (horizontal) {
                float a = Math.max(from, s.x), b = Math.min(to, s.x + s.w);
                if (b > a) spans.add(new float[]{a, b});
            } else {
                float a = Math.max(from, s.y), b = Math.min(to, s.y + s.h);
                if (b > a) spans.add(new float[]{a, b});
            }
        }
        Collections.sort(spans, new Comparator<float[]>() {
            @Override
            public int compare(float[] p, float[] q) {
                return p[0] < q[0] ? -1 : (p[0] > q[0] ? 1 : 0);
            }
        });
        float start = -1, end = -1, best = 0;
        for (float[] s : spans) {
            if (start < 0) {
                start = s[0];
                end = s[1];
            } else if (s[0] <= end + 2) {
                end = Math.max(end, s[1]);
            } else {
                best = Math.max(best, end - start);
                start = s[0];
                end = s[1];
            }
        }
        if (start >= 0) best = Math.max(best, end - start);
        return best >= (to - from) * minRatio;
    }
}
