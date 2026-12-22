package com.pocketstack.ide;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.Spanned;
import android.text.TextWatcher;
import android.text.style.ForegroundColorSpan;
import android.util.AttributeSet;
import android.util.TypedValue;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.AppCompatEditText;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A dependency-free code editor: monospace text, a line-number gutter, and regex based
 * syntax highlighting. Sora Editor can be swapped in later (see docs/ARCHITECTURE.md) -
 * this class keeps the app buildable without a heavy external editor dependency.
 */
public class CodeEditorView extends AppCompatEditText {

    private static final int COLOR_COMMENT = Color.parseColor("#6A9955");
    private static final int COLOR_STRING = Color.parseColor("#CE9178");
    private static final int COLOR_KEYWORD = Color.parseColor("#569CD6");
    private static final int COLOR_NUMBER = Color.parseColor("#B5CEA8");
    private static final int COLOR_TAG = Color.parseColor("#4EC9B0");

    private static final Pattern P_BLOCK_COMMENT = Pattern.compile("/\\*[\\s\\S]*?\\*/");
    private static final Pattern P_LINE_COMMENT = Pattern.compile("(?m)(//|#).*$");
    private static final Pattern P_STRING = Pattern.compile("\"([^\"\\\\\\n]|\\\\.)*\"|'([^'\\\\\\n]|\\\\.)*'");
    private static final Pattern P_KEYWORD = Pattern.compile(
            "\\b(if|else|elif|for|while|do|switch|case|break|continue|return|function|def|class|"
                    + "new|var|let|const|import|from|as|try|catch|finally|throw|public|private|"
                    + "protected|static|final|void|int|float|double|boolean|String|echo|foreach|"
                    + "require|include|async|await|export|default|true|false|null|None|True|False)\\b");
    private static final Pattern P_NUMBER = Pattern.compile("\\b\\d+(\\.\\d+)?\\b");
    private static final Pattern P_TAG = Pattern.compile("</?[a-zA-Z][a-zA-Z0-9-]*");

    private final Paint gutterBg = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint gutterText = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable highlightTask = this::highlight;

    private int gutterWidth;
    private boolean highlighting;
    private String language = "html";

    public CodeEditorView(@NonNull Context context) {
        this(context, null);
    }

    public CodeEditorView(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    private void init() {
        setBackgroundColor(Color.parseColor("#1E1E1E"));
        setTextColor(Color.parseColor("#D4D4D4"));
        setHintTextColor(Color.parseColor("#6E6E6E"));
        setTypeface(android.graphics.Typeface.MONOSPACE);
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        setLineSpacing(0f, 1.15f);
        setHorizontallyScrolling(false);
        setGravity(android.view.Gravity.TOP | android.view.Gravity.START);
        setPadding(dp(44), dp(8), dp(8), dp(24));
        setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);

        gutterBg.setColor(Color.parseColor("#252526"));
        gutterText.setColor(Color.parseColor("#858585"));
        gutterText.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 11f,
                getResources().getDisplayMetrics()));
        gutterText.setTypeface(android.graphics.Typeface.MONOSPACE);
        gutterText.setTextAlign(Paint.Align.RIGHT);

        addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                if (highlighting) {
                    return;
                }
                handler.removeCallbacks(highlightTask);
                handler.postDelayed(highlightTask, 160);
            }
        });
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    public void setLanguageFromFile(String fileName) {
        String n = fileName == null ? "" : fileName.toLowerCase();
        if (n.endsWith(".php")) {
            language = "php";
        } else if (n.endsWith(".py")) {
            language = "python";
        } else if (n.endsWith(".js")) {
            language = "js";
        } else if (n.endsWith(".css")) {
            language = "css";
        } else if (n.endsWith(".json")) {
            language = "json";
        } else if (n.endsWith(".html") || n.endsWith(".htm")) {
            language = "html";
        } else {
            language = "text";
        }
        scheduleHighlight();
    }

    public void scheduleHighlight() {
        handler.removeCallbacks(highlightTask);
        handler.post(highlightTask);
    }

    @Override
    protected void onDetachedFromWindow() {
        handler.removeCallbacks(highlightTask);
        super.onDetachedFromWindow();
    }

    private void highlight() {
        Editable text = getText();
        if (text == null || text.length() == 0) {
            return;
        }
        highlighting = true;
        try {
            for (ForegroundColorSpan span : text.getSpans(0, text.length(), ForegroundColorSpan.class)) {
                text.removeSpan(span);
            }
            String src = text.toString();
            if (!"text".equals(language)) {
                mark(text, P_BLOCK_COMMENT, src, COLOR_COMMENT);
                if (!"css".equals(language)) {
                    mark(text, P_LINE_COMMENT, src, COLOR_COMMENT);
                }
                mark(text, P_STRING, src, COLOR_STRING);
                mark(text, P_KEYWORD, src, COLOR_KEYWORD);
                mark(text, P_NUMBER, src, COLOR_NUMBER);
                if ("html".equals(language)) {
                    mark(text, P_TAG, src, COLOR_TAG);
                }
            }
        } finally {
            highlighting = false;
        }
    }

    private void mark(Editable text, Pattern pattern, String src, int color) {
        Matcher m = pattern.matcher(src);
        while (m.find()) {
            int start = m.start();
            int end = m.end();
            if (start >= end || start >= text.length()) {
                continue;
            }
            end = Math.min(end, text.length());
            text.setSpan(new ForegroundColorSpan(color), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
    }

    /** Insert text at the caret, replacing any selection. */
    public void insertAtCursor(String snippet) {
        int start = Math.max(getSelectionStart(), 0);
        int end = Math.max(getSelectionEnd(), 0);
        if (start > end) {
            int t = start;
            start = end;
            end = t;
        }
        getText().replace(start, end, snippet);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int digits = String.valueOf(Math.max(getLineCount(), 1)).length();
        gutterWidth = (int) (gutterText.measureText("0000") * (digits / 4f) + dp(14));
        if (gutterWidth < dp(34)) {
            gutterWidth = dp(34);
        }
        if (getPaddingLeft() != gutterWidth) {
            setPadding(gutterWidth, getPaddingTop(), getPaddingRight(), getPaddingBottom());
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int scrollY = getScrollY();
        int lineHeight = getLineHeight();
        canvas.drawRect(0, scrollY, gutterWidth, scrollY + getHeight(), gutterBg);

        int lineCount = Math.max(getLineCount(), 1);
        int firstVisible = Math.max(scrollY / Math.max(lineHeight, 1), 0);
        int visibleCount = getHeight() / Math.max(lineHeight, 1) + 2;
        Paint.FontMetrics fm = gutterText.getFontMetrics();
        for (int i = firstVisible; i < Math.min(lineCount, firstVisible + visibleCount); i++) {
            float baseline = getPaddingTop() - scrollY + i * lineHeight - fm.ascent;
            canvas.drawText(String.valueOf(i + 1), gutterWidth - dp(6), baseline, gutterText);
        }
        super.onDraw(canvas);
    }
}
