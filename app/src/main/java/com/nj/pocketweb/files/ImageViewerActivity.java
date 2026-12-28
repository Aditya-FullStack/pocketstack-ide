package com.nj.pocketweb.files;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.os.Bundle;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;

import com.nj.pocketweb.R;

import java.io.File;

/** Opens images as images instead of dumping their bytes into the code editor. */
public class ImageViewerActivity extends AppCompatActivity {

    public static final String EXTRA_FILE = "image_path";

    private final Matrix matrix = new Matrix();
    private float scale = 1f;
    private float lastX;
    private float lastY;

    public static Intent intent(Context ctx, File file) {
        return new Intent(ctx, ImageViewerActivity.class)
                .putExtra(EXTRA_FILE, file.getAbsolutePath());
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        com.nj.pocketweb.settings.Settings.applyAccent(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_image);

        String path = getIntent().getStringExtra(EXTRA_FILE);
        if (path == null) {
            finish();
            return;
        }
        File file = new File(path);

        Toolbar toolbar = findViewById(R.id.toolbar);
        toolbar.setTitle(file.getName());
        toolbar.setNavigationOnClickListener(v -> finish());

        ImageView image = findViewById(R.id.image);
        TextView info = findViewById(R.id.image_info);

        Bitmap bitmap = decode(file, 2048);
        if (bitmap == null) {
            Toast.makeText(this, "Cannot decode this image", Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        image.setImageBitmap(bitmap);
        info.setText(file.getName() + "  \u00B7  " + bitmap.getWidth() + "x" + bitmap.getHeight()
                + "  \u00B7  " + (file.length() / 1024) + " KB  \u00B7  pinch to zoom, drag to move");

        ScaleGestureDetector scaleDetector = new ScaleGestureDetector(this,
                new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                    @Override
                    public boolean onScale(ScaleGestureDetector detector) {
                        scale *= detector.getScaleFactor();
                        scale = Math.max(0.4f, Math.min(scale, 8f));
                        matrix.setScale(scale, scale);
                        image.setImageMatrix(matrix);
                        return true;
                    }
                });

        image.setOnTouchListener((v, event) -> {
            scaleDetector.onTouchEvent(event);
            if (event.getActionMasked() == MotionEvent.ACTION_MOVE && event.getPointerCount() == 1) {
                float dx = event.getX() - lastX;
                float dy = event.getY() - lastY;
                matrix.postTranslate(dx, dy);
                image.setImageMatrix(matrix);
            }
            lastX = event.getX();
            lastY = event.getY();
            return true;
        });
    }

    private static Bitmap decode(File file, int maxSize) {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(file.getAbsolutePath(), bounds);
        int sample = 1;
        while (bounds.outWidth / sample > maxSize || bounds.outHeight / sample > maxSize) {
            sample *= 2;
        }
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = sample;
        return BitmapFactory.decodeFile(file.getAbsolutePath(), options);
    }
}
