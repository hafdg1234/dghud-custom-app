package com.hudcustom.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;

public class PreviewView extends View {
    private Bitmap bitmap;
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);

    public PreviewView(Context context) {
        super(context);
    }

    public PreviewView(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    public void setBitmap(Bitmap bmp) {
        // 销毁旧的 bitmap 释放内存
        if (this.bitmap != null && !this.bitmap.isRecycled()) {
            this.bitmap.recycle();
        }
        this.bitmap = bmp;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (bitmap == null || bitmap.isRecycled()) return;
        float scale = Math.min(getWidth() / 480f, getHeight() / 240f);
        float w = 480 * scale;
        float h = 240 * scale;
        float left = (getWidth() - w) / 2f;
        float top = (getHeight() - h) / 2f;
        canvas.drawBitmap(bitmap, null, new RectF(left, top, left + w, top + h), paint);
    }
}
