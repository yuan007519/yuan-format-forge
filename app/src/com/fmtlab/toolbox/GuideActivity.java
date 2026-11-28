package com.fmtlab.toolbox;

import android.app.Activity;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.List;

/** 使用说明：正文放 res/raw/guide.txt，界面只负责排版和跳转 */
public class GuideActivity extends Activity {

    private ScrollView scroll;
    private final List<View> cards = new ArrayList<View>();
    private final List<TextView> chips = new ArrayList<TextView>();
    private int current = 0;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_guide);
        Ui.centerTabletContent(this);

        ((TextView) findViewById(R.id.tvTitle)).setText("使用说明");
        ((TextView) findViewById(R.id.tvSubtitle)).setText("细则在这，用到再看");
        findViewById(R.id.btnBack).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });

        scroll = (ScrollView) findViewById(R.id.guideScroll);
        LinearLayout host = (LinearLayout) findViewById(R.id.guideHost);
        LinearLayout toc = (LinearLayout) findViewById(R.id.guideToc);
        String[][] sections = load();

        int pad = Ui.dpi(this, 16);
        int gap = Ui.dpi(this, 12);
        for (int i = 0; i < sections.length; i++) {
            final ViewGroup card = new LinearLayout(this);
            ((LinearLayout) card).setOrientation(LinearLayout.VERTICAL);
            card.setBackgroundResource(R.drawable.bg_card);
            card.setElevation(Ui.dp(this, 1f));
            card.setPadding(pad, pad, pad, pad);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.topMargin = gap;
            card.setLayoutParams(lp);

            TextView title = new TextView(this, null, 0, R.style.CardText);
            title.setText(sections[i][0]);
            ((LinearLayout) card).addView(title);

            TextView body = new TextView(this, null, 0, R.style.BodyText);
            body.setText(sections[i][1]);
            LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            bp.topMargin = Ui.dpi(this, 8);
            body.setLayoutParams(bp);
            ((LinearLayout) card).addView(body);

            host.addView(card);
            cards.add(card);

            TextView chip = Ui.chip(this, sections[i][0]);
            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            cp.rightMargin = Ui.dpi(this, 8);
            chip.setLayoutParams(cp);
            Ui.styleChip(this, chip, i == 0);
            final int index = i;
            chip.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    jump(index);
                }
            });
            toc.addView(chip);
            chips.add(chip);
        }

        scroll.setOnScrollChangeListener(new View.OnScrollChangeListener() {
            @Override
            public void onScrollChange(View v, int sx, int sy, int ox, int oy) {
                markByScroll(sy + Ui.dpi(GuideActivity.this, 12));
            }
        });
    }

    private void jump(int index) {
        View card = cards.get(index);
        scroll.smoothScrollTo(0, Math.max(0, card.getTop()));
        markToc(index);
        ensureVisible(index);
    }

    /** 目录横向跟着走：亮起来的那个要露出来，不然不知道现在读到哪 */
    private void ensureVisible(int index) {
        HorizontalScrollView box = (HorizontalScrollView) findViewById(R.id.guideTocBox);
        TextView chip = chips.get(index);
        int pad = Ui.dpi(this, 16);
        int left = chip.getLeft() - pad;
        int right = chip.getRight() + pad;
        if (left < box.getScrollX()) {
            box.smoothScrollTo(Math.max(0, left), 0);
        } else if (right > box.getScrollX() + box.getWidth()) {
            box.smoothScrollTo(Math.max(0, right - box.getWidth()), 0);
        }
    }

    /** 目录高亮跟着内容走，滚到哪一节亮哪一个 */
    private void markByScroll(int y) {
        int on = 0;
        for (int i = 0; i < cards.size(); i++) {
            if (cards.get(i).getTop() <= y) on = i;
        }
        markToc(on);
        ensureVisible(on);
    }

    private void markToc(int index) {
        current = index;
        for (int i = 0; i < chips.size(); i++) {
            Ui.styleChip(this, chips.get(i), i == index);
        }
    }

    private String[][] load() {
        List<String[]> out = new ArrayList<String[]>();
        String title = null;
        StringBuilder body = new StringBuilder();
        InputStream in = null;
        try {
            in = getResources().openRawResource(R.raw.guide);
            BufferedReader br = new BufferedReader(new InputStreamReader(in, "UTF-8"));
            String line;
            while ((line = br.readLine()) != null) {
                if (line.startsWith("# ")) {
                    if (title != null) out.add(new String[]{title, body.toString().trim()});
                    title = line.substring(2).trim();
                    body = new StringBuilder();
                } else if (title != null) {
                    body.append(line).append('\n');
                }
            }
            if (title != null) out.add(new String[]{title, body.toString().trim()});
        } catch (Exception e) {
            return new String[][]{{"使用说明", "说明文字没读到。重装一次，或者到仓库里看 README。"}};
        } finally {
            try {
                if (in != null) in.close();
            } catch (Exception ignored) {
            }
        }
        return out.toArray(new String[0][]);
    }

    @Override
    public void onConfigurationChanged(android.content.res.Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        Ui.refreshTabletLayout(this);
        // 转屏后行宽变了，原来那个滚动位置对不上，按当前读到的那一节重新对齐
        if (scroll != null && !cards.isEmpty()) {
            final int index = current;
            scroll.postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (cards.isEmpty()) return;
                    scroll.scrollTo(0, Math.max(0, cards.get(index).getTop()));
                }
            }, 300);
        }
    }
}
