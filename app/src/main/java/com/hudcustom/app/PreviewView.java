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
        init();
    }

    public PreviewView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    private void init() {
        // 强制此 View 使用软件渲染，彻底避开老车机 GPU 的图层合成 bug
        setLayerType(View.LAYER_TYPE_SOFTWARE, null);
    }

    public void setBitmap(Bitmap bmp) {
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
        
        // 先把底色涂黑，防止残影
        canvas.drawColor(0xFF000000);
        canvas.drawBitmap(bitmap, null, new RectF(left, top, left + w, top + h), paint);
    }
}
