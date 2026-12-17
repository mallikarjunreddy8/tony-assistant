package com.tony.assistant;

import android.content.ContentValues;
import android.content.Context;
import android.graphics.Typeface;
import android.graphics.pdf.PdfDocument;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Makes a simple A4 PDF from text (free, on the phone) and saves it in Downloads/Tony. */
final class Pdf {
    private Pdf() {}

    private static final int W = 595, H = 842, MARGIN = 56; // A4 in points

    /** Returns the saved file's Uri. */
    static Uri save(Context c, String title, String text) throws Exception {
        PdfDocument doc = new PdfDocument();
        TextPaint body = new TextPaint(TextPaint.ANTI_ALIAS_FLAG);
        body.setTextSize(12f);
        TextPaint head = new TextPaint(body);
        head.setTextSize(18f);
        head.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        int width = W - 2 * MARGIN;

        StaticLayout titleLayout = layout(title, head, width);
        StaticLayout all = layout(text, body, width);
        int line = 0, page = 1;
        while (line < all.getLineCount() || page == 1) {
            PdfDocument.Page p = doc.startPage(new PdfDocument.PageInfo.Builder(W, H, page).create());
            android.graphics.Canvas cv = p.getCanvas();
            float y = MARGIN;
            if (page == 1 && title != null && !title.isEmpty()) {
                cv.save(); cv.translate(MARGIN, y); titleLayout.draw(cv); cv.restore();
                y += titleLayout.getHeight() + 18;
            }
            // draw as many lines as fit on this page
            int first = line;
            float top = all.getLineTop(first);
            int last = first;
            while (last < all.getLineCount() && all.getLineBottom(last) - top <= H - MARGIN - y) last++;
            if (last > first) {
                cv.save();
                cv.translate(MARGIN, y - top);
                cv.clipRect(0, top, width, all.getLineBottom(last - 1));
                all.draw(cv);
                cv.restore();
            }
            doc.finishPage(p);
            line = last;
            page++;
            if (last == first) break; // nothing more fits / empty text
        }

        String name = (title == null || title.isEmpty() ? "Tony document" : title).replaceAll("[\\\\/:*?\"<>|]", " ").trim();
        if (name.length() > 60) name = name.substring(0, 60).trim();
        name += " " + new SimpleDateFormat("yyyy-MM-dd HH.mm", Locale.ROOT).format(new Date()) + ".pdf";

        Uri uri;
        if (Build.VERSION.SDK_INT >= 29) {
            ContentValues v = new ContentValues();
            v.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
            v.put(MediaStore.MediaColumns.MIME_TYPE, "application/pdf");
            v.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Tony");
            uri = c.getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
            if (uri == null) throw new Exception("could not create the file");
            try (OutputStream o = c.getContentResolver().openOutputStream(uri)) { doc.writeTo(o); }
        } else {
            File f = new File(c.getExternalFilesDir(null), name);
            try (FileOutputStream o = new FileOutputStream(f)) { doc.writeTo(o); }
            uri = Uri.fromFile(f);
        }
        doc.close();
        return uri;
    }

    private static StaticLayout layout(String s, TextPaint p, int width) {
        return StaticLayout.Builder.obtain(s == null ? "" : s, 0, s == null ? 0 : s.length(), p, width)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL).setLineSpacing(0, 1.25f).build();
    }
}
