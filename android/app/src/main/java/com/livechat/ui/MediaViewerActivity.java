package com.livechat.ui;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.os.Bundle;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageButton;

import androidx.appcompat.app.AppCompatActivity;

import com.livechat.R;

import java.io.File;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MediaViewerActivity extends AppCompatActivity {
    public static final String EXTRA_IMAGE_PATH = "image_path";
    private final ExecutorService imageExecutor = Executors.newSingleThreadExecutor();
    private ZoomImageView imageView;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFF000000);
        imageView = new ZoomImageView(this);
        root.addView(imageView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));

        ImageButton back = new ImageButton(this);
        back.setImageResource(android.R.drawable.ic_menu_revert);
        back.setBackgroundColor(0x66000000);
        back.setContentDescription("Back");
        FrameLayout.LayoutParams backParams = new FrameLayout.LayoutParams(
                dp(48), dp(48), Gravity.TOP | Gravity.START);
        backParams.setMargins(dp(12), dp(24), 0, 0);
        root.addView(back, backParams);
        back.setOnClickListener(view -> finish());
        setContentView(root);

        String path = getIntent().getStringExtra(EXTRA_IMAGE_PATH);
        if (path == null || !new File(path).isFile()) {
            finish();
            return;
        }
        imageExecutor.execute(() -> {
            Bitmap bitmap = decodeForScreen(path);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (bitmap == null) {
                    finish();
                } else {
                    imageView.setImageBitmap(bitmap);
                    imageView.fitImage();
                }
            });
        });
    }

    private Bitmap decodeForScreen(String path) {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(path, bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;
        int width = getResources().getDisplayMetrics().widthPixels;
        int height = getResources().getDisplayMetrics().heightPixels;
        int sample = 1;
        while (bounds.outWidth / (sample * 2) > width
                || bounds.outHeight / (sample * 2) > height) sample *= 2;
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = sample;
        return BitmapFactory.decodeFile(path, options);
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    @Override
    protected void onDestroy() {
        imageExecutor.shutdownNow();
        super.onDestroy();
    }

    private static final class ZoomImageView extends androidx.appcompat.widget.AppCompatImageView {
        private final Matrix matrix = new Matrix();
        private final ScaleGestureDetector scaleDetector;
        private float lastX;
        private float lastY;
        private boolean dragging;

        ZoomImageView(MediaViewerActivity context) {
            super(context);
            setScaleType(ScaleType.MATRIX);
            scaleDetector = new ScaleGestureDetector(context,
                    new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                        @Override
                        public boolean onScale(ScaleGestureDetector detector) {
                            float factor = detector.getScaleFactor();
                            matrix.postScale(factor, factor,
                                    detector.getFocusX(), detector.getFocusY());
                            setImageMatrix(matrix);
                            return true;
                        }
                    });
        }

        void fitImage() {
            if (getDrawable() == null || getWidth() == 0 || getHeight() == 0) return;
            float scale = Math.min(getWidth() / (float) getDrawable().getIntrinsicWidth(),
                    getHeight() / (float) getDrawable().getIntrinsicHeight());
            float left = (getWidth() - getDrawable().getIntrinsicWidth() * scale) / 2f;
            float top = (getHeight() - getDrawable().getIntrinsicHeight() * scale) / 2f;
            matrix.setScale(scale, scale);
            matrix.postTranslate(left, top);
            setImageMatrix(matrix);
        }

        @Override
        protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
            super.onSizeChanged(width, height, oldWidth, oldHeight);
            fitImage();
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            scaleDetector.onTouchEvent(event);
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    lastX = event.getX();
                    lastY = event.getY();
                    dragging = true;
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (dragging && !scaleDetector.isInProgress()) {
                        matrix.postTranslate(event.getX() - lastX, event.getY() - lastY);
                        setImageMatrix(matrix);
                    }
                    lastX = event.getX();
                    lastY = event.getY();
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    dragging = false;
                    return true;
                default:
                    return true;
            }
        }
    }
}
