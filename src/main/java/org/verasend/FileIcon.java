package org.verasend;

import android.graphics.*;
import android.graphics.drawable.Drawable;
import java.util.Locale;

/** Document-shaped icon: folded page, type picture and extension label. */
class FileIcon extends Drawable {
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final String label, kind;
    private final int color;

    FileIcon(String fileName) {
        String n = fileName.toLowerCase(Locale.ROOT);
        String ext = n.lastIndexOf('.') < 0 ? "?" : n.substring(n.lastIndexOf('.') + 1);
        label = (ext.length() > 4 ? ext.substring(0, 4) : ext).toUpperCase(Locale.ROOT);
        if (ext.matches("apk|apks|xapk")) { kind = "app"; color = 0xFF16A34A; }
        else if (ext.equals("pdf")) { kind = "text"; color = 0xFFDC2626; }
        else if (ext.matches("jpg|jpeg|png|gif|webp|bmp|svg|heic")) { kind = "image"; color = 0xFF9333EA; }
        else if (ext.matches("mp3|m4a|wav|ogg|flac|aac|opus|amr")) { kind = "audio"; color = 0xFFDB2777; }
        else if (ext.matches("mp4|mkv|webm|avi|mov|3gp|flv")) { kind = "video"; color = 0xFFEA580C; }
        else if (ext.matches("epub|mobi|azw|azw3|kfx|fb2|djvu|cbz|cbr")) { kind = "book"; color = 0xFF0F766E; }
        else if (ext.matches("zip|rar|7z|tar|gz|bz2|xz|jar")) { kind = "zip"; color = 0xFFA16207; }
        else if (ext.matches("xls|xlsx|csv|ods")) { kind = "table"; color = 0xFF15803D; }
        else if (ext.matches("ppt|pptx|odp")) { kind = "video"; color = 0xFFC2410C; }
        else if (ext.matches("doc|docx|odt|rtf|txt|md|log")) { kind = "text"; color = 0xFF2563EB; }
        else if (ext.matches("json|xml|html|htm|css|js|sh|java|py|c|cpp|kt")) { kind = "code"; color = 0xFF334155; }
        else { kind = "other"; color = 0xFF64748B; }
    }

    @Override public void draw(Canvas c) {
        c.save();
        c.translate(getBounds().left, getBounds().top);
        c.scale(getBounds().width() / 48f, getBounds().height() / 48f);
        // page and folded corner
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFFF8FAFC);
        c.drawPath(shape(9, 3, 31, 3, 40, 12, 40, 45, 9, 45), p);
        p.setColor(0xFFCBD5E1);
        c.drawPath(shape(31, 3, 40, 12, 31, 12), p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1);
        p.setColor(0xFF94A3B8);
        c.drawPath(shape(9, 3, 31, 3, 40, 12, 40, 45, 9, 45), p);
        // type picture
        p.setColor(color);
        p.setStyle(Paint.Style.FILL);
        p.setStrokeWidth(2);
        switch (kind) {
            case "image":
                c.drawCircle(18, 12, 3, p);
                c.drawPath(shape(13, 26, 22, 16, 27, 21, 30, 18, 36, 26), p);
                break;
            case "video":
                c.drawPath(shape(19, 10, 33, 18, 19, 26), p);
                break;
            case "audio":
                c.drawCircle(19, 23, 4, p);
                c.drawRect(21, 9, 24, 23, p);
                c.drawRect(21, 9, 31, 13, p);
                break;
            case "zip":
                for (int i = 0; i < 6; i++) c.drawRect(i % 2 == 0 ? 21 : 24, 6 + i * 3.5f, i % 2 == 0 ? 24 : 27, 9.5f + i * 3.5f, p);
                break;
            case "table":
                p.setStyle(Paint.Style.STROKE);
                c.drawRect(14, 12, 35, 26, p);
                c.drawLine(14, 19, 35, 19, p);
                c.drawLine(24, 12, 24, 26, p);
                break;
            case "app":
                c.drawArc(new RectF(15, 11, 33, 29), 180, 180, true, p);
                c.drawRect(15, 22, 33, 27, p);
                c.drawLine(18, 9, 21, 14, p);
                c.drawLine(30, 9, 27, 14, p);
                break;
            case "book":
                c.drawPath(shape(13, 11, 23, 14, 23, 27, 13, 24), p);
                c.drawPath(shape(36, 11, 26, 14, 26, 27, 36, 24), p);
                break;
            case "code":
                p.setStyle(Paint.Style.STROKE);
                c.drawLine(20, 13, 14, 19, p);
                c.drawLine(14, 19, 20, 25, p);
                c.drawLine(29, 13, 35, 19, p);
                c.drawLine(35, 19, 29, 25, p);
                break;
            default:
                for (int y = 14; y <= 26; y += 4) c.drawRect(14, y, y == 26 ? 27 : 35, y + 2, p);
        }
        // extension label
        p.setStyle(Paint.Style.FILL);
        p.setColor(color);
        c.drawRoundRect(new RectF(5, 30, 37, 42), 3, 3, p);
        p.setColor(Color.WHITE);
        p.setTextSize(9);
        p.setTypeface(Typeface.DEFAULT_BOLD);
        p.setTextAlign(Paint.Align.CENTER);
        c.drawText(label, 21, 39.3f, p);
        c.restore();
    }

    private static Path shape(float... v) {
        Path path = new Path();
        path.moveTo(v[0], v[1]);
        for (int i = 2; i < v.length; i += 2) path.lineTo(v[i], v[i + 1]);
        path.close();
        return path;
    }

    @Override public void setAlpha(int alpha) { p.setAlpha(alpha); }
    @Override public void setColorFilter(ColorFilter f) { p.setColorFilter(f); }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
