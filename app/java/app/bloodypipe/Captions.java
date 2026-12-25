package app.bloodypipe;

import android.content.Context;
import android.graphics.Color;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.BackgroundColorSpan;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.accessibility.CaptioningManager;
import android.view.accessibility.CaptioningManager.CaptionStyle;
import android.widget.TextView;

import androidx.media3.common.text.Cue;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** The subtitles' lines at the foot of the picture, written as the phone's caption settings say. */
final class Captions extends TextView {
    private final float dp = getResources().getDisplayMetrics().density;
    private final CaptioningManager settings;
    private final CaptioningManager.CaptioningChangeListener changed = new CaptioningManager.CaptioningChangeListener() {
        @Override public void onUserStyleChanged(CaptionStyle style) {
            style();
        }

        @Override public void onFontScaleChanged(float scale) {
            requestLayout();
        }
    };
    private List<Cue> cues = List.of();
    private int behind;

    public Captions(Context context, AttributeSet attributes) {
        super(context, attributes);
        settings = context.getSystemService(CaptioningManager.class);
        setGravity(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
    }

    /** Several at once stand one below the other; one that goes on into the next piece of the playlist comes twice. */
    void show(List<Cue> cues) {
        this.cues = cues;
        SpannableStringBuilder lines = new SpannableStringBuilder();
        Set<String> had = new HashSet<>();
        for (Cue cue : cues) {
            if (cue.text == null || !had.add(cue.text.toString())) continue;
            if (lines.length() > 0) lines.append('\n');
            lines.append(cue.text);
        }
        lines.setSpan(new BackgroundColorSpan(behind), 0, lines.length(), Spanned.SPAN_INCLUSIVE_INCLUSIVE);
        setText(lines);
    }

    /** Sized by the picture, never too small to read nor, however large the phone asks, so large that it covers it. */
    void fit(int width, int height) {
        float usual = Math.max(13 * dp, .06f * Math.min(height, width * 9 / 16f));
        float size = Math.min(usual * settings.getFontScale(), height * .1f);
        if (getTextSize() != size) setTextSize(TypedValue.COMPLEX_UNIT_PX, size);
    }

    private void style() {
        CaptionStyle style = settings.getUserStyle();
        setTextColor(style.hasForegroundColor() ? style.foregroundColor : Color.WHITE);
        behind = style.hasBackgroundColor() ? style.backgroundColor : 0xC0000000;
        setTypeface(style.getTypeface());
        int edge = style.hasEdgeType() ? style.edgeType : CaptionStyle.EDGE_TYPE_NONE;
        // An outline all round, the other edges to one side.
        float aside = edge == CaptionStyle.EDGE_TYPE_OUTLINE ? 0 : edge == CaptionStyle.EDGE_TYPE_DEPRESSED ? -dp : dp;
        if (edge == CaptionStyle.EDGE_TYPE_NONE) setShadowLayer(0, 0, 0, 0);
        else setShadowLayer(2 * dp, aside, aside, style.hasEdgeColor() ? style.edgeColor : Color.BLACK);
        show(cues);
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        settings.addCaptioningChangeListener(changed);
        // They may have changed while away.
        style();
    }

    @Override protected void onDetachedFromWindow() {
        settings.removeCaptioningChangeListener(changed);
        super.onDetachedFromWindow();
    }
}
