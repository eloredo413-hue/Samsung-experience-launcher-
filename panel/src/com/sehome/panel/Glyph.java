package com.sehome.panel;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;

/** Simple line icons drawn on a 24x24 grid, so no artwork has to be bundled. */
final class Glyph extends Drawable {
    static final int WIFI = 0, SOUND = 1, VIBRATE = 2, MUTE = 3, BLUETOOTH = 4, ROTATE = 5,
            FLASH = 6, DATA = 7, AIRPLANE = 8, LOCATION = 9, DND = 10, POWER = 11, GEAR = 12,
            SUN = 13, EXPAND = 14, COLLAPSE = 15,
            HOTSPOT = 16, NFC = 17, SYNC = 18, BLUELIGHT = 19, CAST = 20, MORE = 21;

    private int type;
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);

    Glyph(int type, int color) {
        this.type = type;
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(1.6f);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        stroke.setStrokeJoin(Paint.Join.ROUND);
        fill.setStyle(Paint.Style.FILL);
        setColor(color);
    }

    void setColor(int color) {
        stroke.setColor(color);
        fill.setColor(color);
        invalidateSelf();
    }

    void setType(int type) {
        this.type = type;
        invalidateSelf();
    }

    @Override
    public void draw(Canvas c) {
        Rect b = getBounds();
        float s = Math.min(b.width(), b.height()) / 24f;
        c.save();
        c.translate(b.left + (b.width() - 24 * s) / 2f, b.top + (b.height() - 24 * s) / 2f);
        c.scale(s, s);
        Path p = new Path();
        switch (type) {
            case WIFI:
                for (float r = 4.5f; r < 15; r += 4.5f) {
                    c.drawArc(new RectF(12 - r, 20 - r, 12 + r, 20 + r), 225, 90, false, stroke);
                }
                c.drawCircle(12, 19.5f, 1.7f, fill);
                break;
            case SOUND:
                speaker(c, p);
                c.drawArc(new RectF(8, 8, 16, 16), -50, 100, false, stroke);
                c.drawArc(new RectF(5, 5, 19, 19), -50, 100, false, stroke);
                break;
            case MUTE:
                speaker(c, p);
                c.drawLine(15, 9, 21, 15, stroke);
                c.drawLine(21, 9, 15, 15, stroke);
                break;
            case VIBRATE:
                c.drawRoundRect(new RectF(8, 3, 16, 21), 1.5f, 1.5f, stroke);
                p.moveTo(4.5f, 8); p.lineTo(2.5f, 10); p.lineTo(4.5f, 12); p.lineTo(2.5f, 14); p.lineTo(4.5f, 16);
                p.moveTo(19.5f, 8); p.lineTo(21.5f, 10); p.lineTo(19.5f, 12); p.lineTo(21.5f, 14); p.lineTo(19.5f, 16);
                c.drawPath(p, stroke);
                break;
            case BLUETOOTH:
                p.moveTo(6.5f, 7); p.lineTo(17, 16.5f); p.lineTo(12, 21.5f); p.lineTo(12, 2.5f);
                p.lineTo(17, 7.5f); p.lineTo(6.5f, 17);
                c.drawPath(p, stroke);
                break;
            case ROTATE:
                // Phone tilted 45 degrees between two curved arrows (Samsung Experience style).
                c.save();
                c.rotate(45, 12, 12);
                c.drawRoundRect(new RectF(9, 5.5f, 15, 18.5f), 1.2f, 1.2f, stroke);
                c.restore();
                c.drawArc(new RectF(2.5f, 2.5f, 21.5f, 21.5f), 200, 60, false, stroke);
                c.drawArc(new RectF(2.5f, 2.5f, 21.5f, 21.5f), 20, 60, false, stroke);
                p.moveTo(9.2f, 1.5f); p.lineTo(12.3f, 3.2f); p.lineTo(9.6f, 5.6f);
                p.moveTo(14.8f, 22.5f); p.lineTo(11.7f, 20.8f); p.lineTo(14.4f, 18.4f);
                c.drawPath(p, stroke);
                break;
            case FLASH:
                p.moveTo(6.5f, 2.5f); p.lineTo(17.5f, 2.5f); p.lineTo(15.5f, 9); p.lineTo(8.5f, 9); p.close();
                c.drawPath(p, stroke);
                c.drawRoundRect(new RectF(8.5f, 9, 15.5f, 21.5f), 1.5f, 1.5f, stroke);
                c.drawLine(12, 12.5f, 12, 15.5f, stroke);
                break;
            case DATA:
                c.drawLine(8.5f, 20, 8.5f, 4.5f, stroke);
                p.moveTo(5, 8); p.lineTo(8.5f, 4.5f); p.lineTo(12, 8);
                c.drawLine(15.5f, 4, 15.5f, 19.5f, stroke);
                p.moveTo(12, 16); p.lineTo(15.5f, 19.5f); p.lineTo(19, 16);
                c.drawPath(p, stroke);
                break;
            case AIRPLANE:
                p.moveTo(12, 2);
                p.cubicTo(13, 2, 13.5f, 3, 13.5f, 4);
                p.lineTo(13.5f, 9); p.lineTo(21.5f, 13.5f); p.lineTo(21.5f, 15.5f); p.lineTo(13.5f, 13);
                p.lineTo(13.5f, 18); p.lineTo(16, 20); p.lineTo(16, 21.5f); p.lineTo(12, 20.5f);
                p.lineTo(8, 21.5f); p.lineTo(8, 20); p.lineTo(10.5f, 18); p.lineTo(10.5f, 13);
                p.lineTo(2.5f, 15.5f); p.lineTo(2.5f, 13.5f); p.lineTo(10.5f, 9); p.lineTo(10.5f, 4);
                p.cubicTo(10.5f, 3, 11, 2, 12, 2);
                p.close();
                c.drawPath(p, fill);
                break;
            case LOCATION:
                p.setFillType(Path.FillType.EVEN_ODD);
                p.moveTo(12, 22);
                p.cubicTo(8, 17.5f, 5, 13.5f, 5, 9.5f);
                p.arcTo(new RectF(5, 2.5f, 19, 16.5f), 180, 180, false);
                p.cubicTo(19, 13.5f, 16, 17.5f, 12, 22);
                p.close();
                p.addCircle(12, 9.5f, 2.6f, Path.Direction.CCW);
                c.drawPath(p, fill);
                break;
            case DND:
                c.drawCircle(12, 12, 9, stroke);
                stroke.setStrokeWidth(2.6f);
                c.drawLine(7.5f, 12, 16.5f, 12, stroke);
                stroke.setStrokeWidth(1.6f);
                break;
            case POWER:
                c.drawRoundRect(new RectF(7, 4.5f, 17, 21.5f), 1.5f, 1.5f, stroke);
                c.drawLine(10, 3, 14, 3, stroke);
                c.drawArc(new RectF(9.3f, 10.3f, 14.7f, 15.7f), 300, 280, false, stroke);
                p.moveTo(14.6f, 8.8f); p.lineTo(14.4f, 11.2f); p.lineTo(12.1f, 10.8f);
                c.drawPath(p, stroke);
                break;
            case GEAR:
                c.drawCircle(12, 12, 6.3f, stroke);
                c.drawCircle(12, 12, 2.4f, stroke);
                for (int i = 0; i < 8; i++) {
                    c.save();
                    c.rotate(i * 45f, 12, 12);
                    c.drawRoundRect(new RectF(10.4f, 1.8f, 13.6f, 6), 0.8f, 0.8f, fill);
                    c.restore();
                }
                break;
            case SUN:
                c.drawCircle(12, 12, 4.2f, fill);
                for (int i = 0; i < 8; i++) {
                    c.save();
                    c.rotate(i * 45f, 12, 12);
                    c.drawLine(12, 2.5f, 12, 4.8f, stroke);
                    c.restore();
                }
                break;
            case EXPAND:
                p.moveTo(6, 9); p.lineTo(12, 15); p.lineTo(18, 9);
                c.drawPath(p, stroke);
                break;
            case COLLAPSE:
                p.moveTo(6, 15); p.lineTo(12, 9); p.lineTo(18, 15);
                c.drawPath(p, stroke);
                break;
            case HOTSPOT:
                c.drawCircle(12, 12, 2, fill);
                c.drawArc(new RectF(7, 7, 17, 17), 135, 90, false, stroke);
                c.drawArc(new RectF(7, 7, 17, 17), -45, 90, false, stroke);
                c.drawArc(new RectF(3, 3, 21, 21), 135, 90, false, stroke);
                c.drawArc(new RectF(3, 3, 21, 21), -45, 90, false, stroke);
                c.drawLine(12, 14, 12, 21, stroke);
                break;
            case NFC:
                c.drawRoundRect(new RectF(4, 4, 20, 20), 3, 3, stroke);
                p.moveTo(8.5f, 16); p.lineTo(8.5f, 8); p.lineTo(15.5f, 16); p.lineTo(15.5f, 8);
                c.drawPath(p, stroke);
                break;
            case SYNC:
                c.drawArc(new RectF(4.5f, 4.5f, 19.5f, 19.5f), 200, 140, false, stroke);
                c.drawArc(new RectF(4.5f, 4.5f, 19.5f, 19.5f), 20, 140, false, stroke);
                p.moveTo(19.5f, 4.5f); p.lineTo(19, 9.5f); p.lineTo(14.5f, 8);
                p.moveTo(4.5f, 19.5f); p.lineTo(5, 14.5f); p.lineTo(9.5f, 16);
                c.drawPath(p, stroke);
                break;
            case BLUELIGHT:
                c.drawArc(new RectF(3, 7, 21, 25), 180, 180, false, stroke);
                c.drawLine(2, 16, 22, 16, stroke);
                for (int i = 0; i < 5; i++) {
                    c.save();
                    c.rotate(-60 + i * 30f, 12, 16);
                    c.drawLine(12, 3.5f, 12, 5.5f, stroke);
                    c.restore();
                }
                c.drawLine(6, 19.5f, 18, 19.5f, stroke);
                break;
            case CAST:
                c.drawRoundRect(new RectF(3, 4, 21, 17), 1.5f, 1.5f, stroke);
                c.drawLine(8, 20.5f, 16, 20.5f, stroke);
                c.drawArc(new RectF(8.5f, 8, 15.5f, 15), 200, 140, false, stroke);
                c.drawCircle(12, 13, 1.3f, fill);
                break;
            case MORE:
                c.drawCircle(12, 5, 1.8f, fill);
                c.drawCircle(12, 12, 1.8f, fill);
                c.drawCircle(12, 19, 1.8f, fill);
                break;
            default:
                break;
        }
        c.restore();
    }

    private void speaker(Canvas c, Path p) {
        p.moveTo(3.5f, 9); p.lineTo(7, 9); p.lineTo(12, 4.5f); p.lineTo(12, 19.5f); p.lineTo(7, 15);
        p.lineTo(3.5f, 15); p.close();
        c.drawPath(p, stroke);
        p.reset();
    }

    @Override public void setAlpha(int alpha) { stroke.setAlpha(alpha); fill.setAlpha(alpha); }
    @Override public void setColorFilter(ColorFilter cf) { stroke.setColorFilter(cf); fill.setColorFilter(cf); }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
