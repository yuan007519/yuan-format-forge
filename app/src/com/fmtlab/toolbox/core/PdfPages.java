package com.fmtlab.toolbox.core;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * PDF 页面级操作：数页、选页、删页、旋转、丢未引用对象后重写。
 * 只处理 PDF 语法本身，不重新编码页面内容流，所以文字层、图片都原样保留。
 * 输出走经典 xref 表，老reader也能打开。
 */
public final class PdfPages {

    private static final Charset LATIN = Charset.forName("ISO-8859-1");
    private static final Pattern REF = Pattern.compile("(\\d+)\\s+(\\d+)\\s+R");

    private PdfPages() {}

    /** 一页的继承后属性 */
    public static final class Page {
        public int ref;
        public String mediaBox;
        public String cropBox;
        public String resources;
        public String rotate;
        public String contents;
        public String annots;
        public String group;
    }

    /** 页数；解析不出来返回 0 */
    public static int count(byte[] pdf) {
        try {
            return pages(pdf).size();
        } catch (Exception e) {
            return 0;
        }
    }

    /** 按页面树顺序列出所有页 */
    public static List<Page> pages(byte[] pdf) throws IOException {
        Map<String, byte[]> objs = PdfText.readObjects(pdf);
        if (objs.isEmpty()) throw new IOException("这个 PDF 读不出对象表，可能加密或文件损坏。");
        int root = catalogRef(objs);
        if (root <= 0) throw new IOException("没找到页面目录（Catalog），这个 PDF 结构不太规范。");
        String rootBody = new String(body(objs, root), LATIN);
        int pagesRef = refOf(value(rootBody, "Pages"));
        if (pagesRef <= 0) throw new IOException("Catalog 里没有页面树。");
        List<Page> out = new ArrayList<>();
        walk(objs, pagesRef, null, null, null, null, out, 0);
        return out;
    }

    private static final class Inherit {
    }

    private static void walk(Map<String, byte[]> objs, int node, String mediaBox, String resources,
                             String cropBox, String rotate, List<Page> out, int depth) {
        if (depth > 32 || node <= 0) return;
        byte[] bodyB = objs.get(String.valueOf(node));
        if (bodyB == null) return;
        String body = new String(bodyB, LATIN);
        String mb = firstNonNull(value(body, "MediaBox"), mediaBox);
        String rs = firstNonNull(value(body, "Resources"), resources);
        String cb = firstNonNull(value(body, "CropBox"), cropBox);
        String rt = firstNonNull(value(body, "Rotate"), rotate);

        String kids = value(body, "Kids");
        if (kids == null) {
            // 叶子页
            Page p = new Page();
            p.ref = node;
            p.mediaBox = mb;
            p.resources = rs;
            p.cropBox = cb;
            p.rotate = rt;
            p.contents = value(body, "Contents");
            p.annots = value(body, "Annots");
            p.group = value(body, "Group");
            out.add(p);
            return;
        }
        Matcher m = REF.matcher(kids);
        while (m.find()) {
            walk(objs, Integer.parseInt(m.group(1)), mb, rs, cb, rt, out, depth + 1);
        }
    }

    private static int catalogRef(Map<String, byte[]> objs) {
        // 先从 trailer 的 /Root 找，找不到再扫对象
        for (Map.Entry<String, byte[]> e : objs.entrySet()) {
            String b = new String(e.getValue(), LATIN);
            if (b.contains("/Catalog") && !b.contains("/Pages")) {
                return Integer.parseInt(e.getKey());
            }
        }
        for (Map.Entry<String, byte[]> e : objs.entrySet()) {
            String b = new String(e.getValue(), LATIN);
            if (b.contains("/Type") && b.contains("/Catalog")) return Integer.parseInt(e.getKey());
        }
        return -1;
    }

    private static byte[] body(Map<String, byte[]> objs, int num) {
        return objs.get(String.valueOf(num));
    }

    /**
     * 取页属性，按 keep 选页（下标从 0 开始），把选中的页重排成新文件。
     *
     * @param keep      要保留的页下标；空表示全留
     * @param addRotate 顺时针追加的角度，0/90/180/270
     * @param dropUnused 是否丢弃选页后不再被引用的对象（压缩体积）
     */
    public static byte[] build(byte[] pdf, int[] keep, int addRotate, boolean dropUnused) throws IOException {
        List<Page> pages = pages(pdf);
        if (pages.isEmpty()) throw new IOException("这个 PDF 里没解析出页面。");
        Map<String, byte[]> objs = PdfText.readObjects(pdf);

        int[] idx = keep == null || keep.length == 0 ? allIndexes(pages.size()) : keep;
        int maxNum = 0;
        for (String k : objs.keySet()) {
            try {
                maxNum = Math.max(maxNum, Integer.parseInt(k));
            } catch (NumberFormatException ignored) {}
        }
        int pagesNum = maxNum + 1;
        int catalogNum = maxNum + 2;

        Map<Integer, byte[]> out = new LinkedHashMap<>();
        // 新页对象
        List<Integer> kidRefs = new ArrayList<>();
        int cursor = maxNum + 3;
        for (int i : idx) {
            if (i < 0 || i >= pages.size()) continue;
            Page p = pages.get(i);
            int num = cursor++;
            kidRefs.add(num);
            StringBuilder sb = new StringBuilder("<< /Type /Page");
            sb.append(" /Parent ").append(pagesNum).append(" 0 R");
            if (p.mediaBox != null) sb.append(" /MediaBox ").append(p.mediaBox);
            if (p.cropBox != null) sb.append(" /CropBox ").append(p.cropBox);
            if (p.resources != null) sb.append(" /Resources ").append(p.resources);
            if (p.contents != null) sb.append(" /Contents ").append(p.contents);
            if (p.annots != null) sb.append(" /Annots ").append(p.annots);
            if (p.group != null) sb.append(" /Group ").append(p.group);
            int baseRot = parseInt(p.rotate);
            int rot = ((baseRot + addRotate) % 360 + 360) % 360;
            if (rot != 0) sb.append(" /Rotate ").append(rot);
            sb.append(" >>");
            out.put(num, sb.toString().getBytes(LATIN));
        }
        if (kidRefs.isEmpty()) throw new IOException("选出来 0 页，检查一下页码。");

        StringBuilder kids = new StringBuilder("<< /Type /Pages /Count ").append(kidRefs.size()).append(" /Kids [");
        for (int i = 0; i < kidRefs.size(); i++) {
            if (i > 0) kids.append(' ');
            kids.append(kidRefs.get(i)).append(" 0 R");
        }
        kids.append("] >>");
        out.put(pagesNum, kids.toString().getBytes(LATIN));
        out.put(catalogNum, ("<< /Type /Catalog /Pages " + pagesNum + " 0 R >>").getBytes(LATIN));

        // 原对象：dropUnused 时只保留从新根可达的
        if (dropUnused) {
            Set<Integer> reach = reachable(objs, out, catalogNum);
            for (Integer n : reach) {
                byte[] b = objs.get(String.valueOf(n));
                if (b != null && !out.containsKey(n)) out.put(n, b);
            }
        } else {
            for (Map.Entry<String, byte[]> e : objs.entrySet()) {
                int n;
                try {
                    n = Integer.parseInt(e.getKey());
                } catch (NumberFormatException ignored) {
                    continue;
                }
                if (!out.containsKey(n)) out.put(n, e.getValue());
            }
        }
        return write(out, catalogNum);
    }

    private static int[] allIndexes(int n) {
        int[] all = new int[n];
        for (int i = 0; i < n; i++) all[i] = i;
        return all;
    }

    /** 从新 Catalog 出发，收集所有被引用的对象号 */
    private static Set<Integer> reachable(Map<String, byte[]> src, Map<Integer, byte[]> extra, int root) {
        Set<Integer> seen = new LinkedHashSet<>();
        List<Integer> stack = new ArrayList<>();
        stack.add(root);
        while (!stack.isEmpty()) {
            int n = stack.remove(stack.size() - 1);
            if (!seen.add(n)) continue;
            byte[] b = extra.containsKey(n) ? extra.get(n) : src.get(String.valueOf(n));
            if (b == null) continue;
            Matcher m = REF.matcher(new String(b, LATIN));
            while (m.find()) {
                int r = Integer.parseInt(m.group(1));
                if (!seen.contains(r)) stack.add(r);
            }
        }
        seen.remove(root);
        return seen;
    }

    /** 按对象号顺序写出经典 xref 表 */
    private static byte[] write(Map<Integer, byte[]> objs, int root) throws IOException {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        bo.write("%PDF-1.4\n".getBytes(LATIN));
        bo.write(new byte[]{'%', (byte) 0xE2, (byte) 0xE3, (byte) 0xCF, (byte) 0xD3, '\n'});

        int max = 0;
        for (Integer k : objs.keySet()) max = Math.max(max, k);
        Map<Integer, Integer> offsets = new HashMap<>();
        for (int n = 1; n <= max; n++) {
            byte[] b = objs.get(n);
            if (b == null) continue;
            offsets.put(n, bo.size());
            bo.write((n + " 0 obj\n").getBytes(LATIN));
            bo.write(b);
            if (b.length > 0 && !endsWithSpaceOrNewline(b)) bo.write('\n');
            bo.write("endobj\n".getBytes(LATIN));
        }
        int xrefPos = bo.size();
        StringBuilder x = new StringBuilder();
        x.append("xref\n0 ").append(max + 1).append('\n');
        x.append("0000000000 65535 f \n");
        for (int n = 1; n <= max; n++) {
            Integer off = offsets.get(n);
            if (off == null) {
                x.append("0000000000 65535 f \n");
            } else {
                x.append(pad10(off)).append(" 00000 n \n");
            }
        }
        x.append("trailer\n<< /Size ").append(max + 1).append(" /Root ").append(root).append(" 0 R >>\n");
        x.append("startxref\n").append(xrefPos).append("\n%%EOF\n");
        bo.write(x.toString().getBytes(LATIN));
        return bo.toByteArray();
    }

    private static boolean endsWithSpaceOrNewline(byte[] b) {
        byte last = b[b.length - 1];
        return last == '\n' || last == '\r' || last == ' ' || last == '\t';
    }

    private static String pad10(int v) {
        String s = String.valueOf(v);
        StringBuilder sb = new StringBuilder();
        for (int i = s.length(); i < 10; i++) sb.append('0');
        return sb.append(s).toString();
    }

    // ---------------------------------------------------------------- 词典取值

    private static String firstNonNull(String a, String b) {
        return a == null ? b : a;
    }

    static String value(String body, String key) {
        int i = keyIndex(body, key);
        if (i < 0) return null;
        int p = i + key.length() + 1;
        while (p < body.length() && Character.isWhitespace(body.charAt(p))) p++;
        return readValue(body, p);
    }

    private static int keyIndex(String body, String key) {
        String pat = "/" + key;
        int from = 0;
        while (true) {
            int i = body.indexOf(pat, from);
            if (i < 0) return -1;
            int after = i + pat.length();
            if (after < body.length()) {
                char c = body.charAt(after);
                if (Character.isWhitespace(c) || c == '/' || c == '<' || c == '[' || c == '(' || c == '>') return i;
            }
            from = i + 1;
        }
    }

    static String readValue(String s, int p) {
        if (p >= s.length()) return null;
        char c = s.charAt(p);
        if (c == '<' && p + 1 < s.length() && s.charAt(p + 1) == '<') {
            int depth = 0;
            int i = p;
            while (i < s.length() - 1) {
                if (s.charAt(i) == '<' && s.charAt(i + 1) == '<') { depth++; i += 2; continue; }
                if (s.charAt(i) == '>' && s.charAt(i + 1) == '>') {
                    depth--;
                    i += 2;
                    if (depth == 0) return s.substring(p, i);
                    continue;
                }
                if (s.charAt(i) == '(') { i = skipLiteral(s, i) + 1; continue; }
                i++;
            }
            return null;
        }
        if (c == '[') {
            int depth = 0;
            int i = p;
            while (i < s.length()) {
                char ch = s.charAt(i);
                if (ch == '[') depth++;
                else if (ch == ']') {
                    depth--;
                    if (depth == 0) return s.substring(p, i + 1);
                } else if (ch == '(') { i = skipLiteral(s, i) + 1; continue; }
                i++;
            }
            return null;
        }
        if (c == '(') {
            int end = skipLiteral(s, p);
            return end < s.length() ? s.substring(p, end + 1) : null;
        }
        Matcher ref = REF.matcher(s);
        ref.region(p, s.length());
        if (ref.lookingAt()) return ref.group(0);
        int i = p;
        while (i < s.length()) {
            char ch = s.charAt(i);
            if (Character.isWhitespace(ch) || ch == '/' || ch == '<' || ch == '>' || ch == '[' || ch == ']' || ch == '(') break;
            i++;
        }
        if (i == p) return null;
        return s.substring(p, i);
    }

    /** 跳过 (...) 字符串，返回结束 ')' 的下标 */
    private static int skipLiteral(String s, int p) {
        int depth = 0;
        int i = p;
        while (i < s.length()) {
            char c = s.charAt(i);
            if (c == '\\') { i += 2; continue; }
            if (c == '(') depth++;
            else if (c == ')') {
                depth--;
                if (depth == 0) return i;
            }
            i++;
        }
        return s.length() - 1;
    }

    static int refOf(String v) {
        if (v == null) return -1;
        Matcher m = REF.matcher(v);
        if (m.find()) return Integer.parseInt(m.group(1));
        return -1;
    }

    private static int parseInt(String s) {
        if (s == null) return 0;
        try {
            return Integer.parseInt(s.trim());
        } catch (Exception e) {
            return 0;
        }
    }

    /** 把 "1-3,5,8-" 这类页码范围解析成 0 起的下标；输入总页数用于开区间 */
    public static int[] parseRange(String range, int total) throws IOException {
        List<Integer> out = new ArrayList<>();
        if (range == null || range.trim().isEmpty()) return allIndexes(total);
        String[] parts = range.split("[,，]");
        for (String part : parts) {
            String s = part.trim();
            if (s.isEmpty()) continue;
            if (s.contains("-") || s.contains("–")) {
                String[] two = s.split("[-–]", -1);
                int a = two.length > 0 && !two[0].trim().isEmpty() ? Integer.parseInt(two[0].trim()) : 1;
                int b = two.length > 1 && !two[1].trim().isEmpty() ? Integer.parseInt(two[1].trim()) : total;
                if (a > b) { int t = a; a = b; b = t; }
                for (int i = a; i <= b; i++) if (i >= 1 && i <= total) out.add(i - 1);
            } else {
                int i = Integer.parseInt(s);
                if (i >= 1 && i <= total) out.add(i - 1);
            }
        }
        if (out.isEmpty()) throw new IOException("页码对不上，这个 PDF 一共 " + total + " 页。");
        return toIntArray(out);
    }

    /** "1-3,5" 里去掉的页码（用于删页） */
    public static int[] complement(int[] remove, int total) {
        boolean[] hit = new boolean[total];
        for (int i : remove) if (i >= 0 && i < total) hit[i] = true;
        List<Integer> out = new ArrayList<>();
        for (int i = 0; i < total; i++) if (!hit[i]) out.add(i);
        return toIntArray(out);
    }

    private static int[] toIntArray(List<Integer> list) {
        int[] a = new int[list.size()];
        for (int i = 0; i < a.length; i++) a[i] = list.get(i);
        return a;
    }
}
