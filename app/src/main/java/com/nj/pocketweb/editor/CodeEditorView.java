package com.nj.pocketweb.editor;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.Spanned;
import android.text.TextWatcher;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.AppCompatEditText;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Dependency-free code editor: monospace text, line-number gutter, regex syntax highlighting,
 * find-match highlighting, undo/redo and word-wrap/font-size controls.
 */
public class CodeEditorView extends AppCompatEditText {

    private static final int COLOR_COMMENT = Color.parseColor("#6A9955");
    private static final int COLOR_STRING = Color.parseColor("#CE9178");
    private static final int COLOR_KEYWORD = Color.parseColor("#569CD6");
    private static final int COLOR_NUMBER = Color.parseColor("#B5CEA8");
    private static final int COLOR_TAG = Color.parseColor("#4EC9B0");
    private static final int COLOR_MATCH = Color.parseColor("#3A5F8A");
    private static final int COLOR_MATCH_ACTIVE = Color.parseColor("#C97A16");

    private static final Pattern P_BLOCK_COMMENT = Pattern.compile("/\\*[\\s\\S]*?\\*/");
    private static final Pattern P_LINE_COMMENT = Pattern.compile("(?m)(//|#).*$");
    private static final Pattern P_STRING = Pattern.compile("\"([^\"\\\\\\n]|\\\\.)*\"|'([^'\\\\\\n]|\\\\.)*'");
    private static final Pattern P_KEYWORD = Pattern.compile(
            "\\b(if|else|elif|for|while|do|switch|case|break|continue|return|function|def|class|"
                    + "new|var|let|const|import|from|as|try|catch|finally|throw|public|private|"
                    + "protected|static|final|void|int|float|double|boolean|String|echo|foreach|"
                    + "require|include|async|await|export|default|true|false|null|None|True|False)\\b");
    private static final Pattern P_NUMBER = Pattern.compile("\\b\\d+(\\.\\d+)?\\b");
    private static final Pattern P_COLOR = Pattern.compile("#[0-9a-fA-F]{3,8}\\b|\\b(rgba?|hsla?)\\([^)]*\\)");
    private static final int COLOR_VALUE = Color.parseColor("#C586C0");
    private static final int MAX_HIGHLIGHT_CHARS = 60000;
    private static final Pattern P_TAG = Pattern.compile("</?[a-zA-Z][a-zA-Z0-9-]*");

    private static final int HISTORY_LIMIT = 80;

    private final Paint gutterBg = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint gutterText = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Handler handler = new Handler(Looper.getMainLooper());
    /** Plain-text mode skips the syntax pass entirely (fast on big files). */
    public void setHighlightingEnabled(boolean enabled) {
        highlightingEnabled = enabled;
        if (!enabled) {
            setText(getText());
        }
    }

    private final Runnable highlightTask = this::highlight;
    private final Runnable historyTask = this::pushHistory;

    private final Deque<String> undoStack = new ArrayDeque<>();
    private final Deque<String> redoStack = new ArrayDeque<>();

    private int gutterWidth;
    private boolean highlighting;
    private boolean highlightingEnabled = true;
    private boolean restoring;
    private float textSizeSp = 13f;
    private boolean wrap = true;
    private String language = "html";
    private ScaleGestureDetector scaleDetector;
    private GestureDetector tapDetector;
    private float zoomStartSize = 13f;
    private long lastZoomApply;
    private OnZoomListener zoomListener;

    public interface OnZoomListener {
        void onZoom(float textSizeSp);
    }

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
        setTypeface(Typeface.MONOSPACE);
        setTextSize(TypedValue.COMPLEX_UNIT_SP, textSizeSp);
        setLineSpacing(0f, 1.15f);
        setHorizontallyScrolling(false);
        setGravity(Gravity.TOP | Gravity.START);
        setPadding(dp(44), dp(8), dp(8), dp(24));
        setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);

        gutterBg.setColor(Color.parseColor("#252526"));
        gutterText.setColor(Color.parseColor("#858585"));
        gutterText.setTypeface(Typeface.MONOSPACE);
        gutterText.setTextAlign(Paint.Align.RIGHT);
        applyGutterTextSize();

        scaleDetector = new ScaleGestureDetector(getContext(), new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScaleBegin(ScaleGestureDetector detector) {
                zoomStartSize = textSizeSp;
                return true;
            }

            @Override
            public boolean onScale(ScaleGestureDetector detector) {
                // Applying the size re-lays out the whole editor, so throttle it.
                long now = System.currentTimeMillis();
                if (now - lastZoomApply < 70) {
                    return true;
                }
                lastZoomApply = now;
                setTextSizeSp(zoomStartSize * detector.getScaleFactor());
                return true;
            }

            @Override
            public void onScaleEnd(ScaleGestureDetector detector) {
                if (zoomListener != null) {
                    zoomListener.onZoom(textSizeSp);
                }
                return;
            }
        });
        tapDetector = new GestureDetector(getContext(), new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDoubleTap(MotionEvent e) {
                setTextSizeSp(textSizeSp > 15f ? 13f : 19f);
                if (zoomListener != null) {
                    zoomListener.onZoom(textSizeSp);
                }
                return true;
            }
        });

        addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                if (highlighting || restoring) {
                    return;
                }
                handler.removeCallbacks(highlightTask);
                if (highlightingEnabled) {
                    handler.postDelayed(highlightTask, 320);
                }
                handler.removeCallbacks(historyTask);
                handler.postDelayed(historyTask, 500);
            }
        });
    }

    public void setOnZoomListener(OnZoomListener listener) {
        this.zoomListener = listener;
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        scaleDetector.onTouchEvent(event);
        tapDetector.onTouchEvent(event);
        if (scaleDetector.isInProgress()) {
            return true;
        }
        return super.onTouchEvent(event);
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    private void applyGutterTextSize() {
        gutterText.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP,
                Math.max(9f, textSizeSp - 2f), getResources().getDisplayMetrics()));
    }

    // ---- appearance -------------------------------------------------------

    public float getTextSizeSp() {
        return textSizeSp;
    }

    public void setTextSizeSp(float sp) {
        textSizeSp = Math.max(9f, Math.min(26f, sp));
        setTextSize(TypedValue.COMPLEX_UNIT_SP, textSizeSp);
        applyGutterTextSize();
        requestLayout();
        invalidate();
    }

    public boolean isWrapEnabled() {
        return wrap;
    }

    public void setWrapEnabled(boolean enabled) {
        wrap = enabled;
        setHorizontallyScrolling(!enabled);
        requestLayout();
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

    public String getLanguage() {
        return language;
    }

    public void scheduleHighlight() {
        handler.removeCallbacks(highlightTask);
        handler.post(highlightTask);
    }

    @Override
    protected void onDetachedFromWindow() {
        handler.removeCallbacks(highlightTask);
        handler.removeCallbacks(historyTask);
        super.onDetachedFromWindow();
    }

    // ---- syntax highlighting ---------------------------------------------

    private void highlight() {
        Editable text = getText();
        if (text == null || text.length() == 0) {
            return;
        }
        // Big files make span rebuilding expensive; leave them plain rather than stutter.
        if (text.length() > MAX_HIGHLIGHT_CHARS) {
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
                if ("css".equals(language)) {
                    mark(text, P_COLOR, src, COLOR_VALUE);
                }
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
            int end = Math.min(m.end(), text.length());
            if (start >= end) {
                continue;
            }
            text.setSpan(new ForegroundColorSpan(color), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
    }

    /** Highlights every occurrence of {@code query}, with {@code activeIndex} in a second colour. */
    public void highlightMatches(String query, int activeIndex, int queryLength) {
        Editable text = getText();
        if (text == null) {
            return;
        }
        for (BackgroundColorSpan span : text.getSpans(0, text.length(), BackgroundColorSpan.class)) {
            text.removeSpan(span);
        }
        if (query == null || query.isEmpty()) {
            return;
        }
        String src = text.toString();
        int from = 0;
        while (true) {
            int i = src.indexOf(query, from);
            if (i < 0) {
                break;
            }
            int color = (i == activeIndex) ? COLOR_MATCH_ACTIVE : COLOR_MATCH;
            text.setSpan(new BackgroundColorSpan(color), i, Math.min(i + queryLength, text.length()),
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            from = i + Math.max(queryLength, 1);
        }
    }

    public void clearMatchHighlights() {
        Editable text = getText();
        if (text == null) {
            return;
        }
        for (BackgroundColorSpan span : text.getSpans(0, text.length(), BackgroundColorSpan.class)) {
            text.removeSpan(span);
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

    // ---- undo / redo ------------------------------------------------------

    private void pushHistory() {
        Editable text = getText();
        if (text == null) {
            return;
        }
        String now = text.toString();
        if (!undoStack.isEmpty() && undoStack.peek().equals(now)) {
            return;
        }
        undoStack.push(now);
        if (undoStack.size() > HISTORY_LIMIT) {
            undoStack.removeLast();
        }
        redoStack.clear();
    }

    public boolean canUndo() {
        return undoStack.size() > 1;
    }

    public boolean canRedo() {
        return !redoStack.isEmpty();
    }

    public boolean undo() {
        Editable text = getText();
        if (text == null) {
            return false;
        }
        pushHistory();
        if (undoStack.size() < 2) {
            return false;
        }
        String current = undoStack.pop();
        redoStack.push(current);
        applyHistory(undoStack.peek());
        return true;
    }

    public boolean redo() {
        if (redoStack.isEmpty()) {
            return false;
        }
        String next = redoStack.pop();
        undoStack.push(next);
        applyHistory(next);
        return true;
    }

    private void applyHistory(String value) {
        restoring = true;
        try {
            setText(value);
            setSelection(Math.min(getSelectionStart(), value.length()));
        } finally {
            restoring = false;
        }
        scheduleHighlight();
    }

    public void resetHistory(String initial) {
        undoStack.clear();
        redoStack.clear();
        undoStack.push(initial == null ? "" : initial);
    }

    // ---- drawing ----------------------------------------------------------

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
